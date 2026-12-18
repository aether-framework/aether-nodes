/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.aether.nodes.ir.pass;

import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Caches dependency-tracked analysis results by stable unit id and analysis identity.
 *
 * <h2>Usage</h2>
 * One cache normally lives for a batch compilation. The unit-id function returns a non-null, immutable and
 * structurally compared id. Reusing a mutable key whose hash changes makes an entry unreachable and causes a safe
 * recomputation. When an id is reused for a different unit object, callers invoke {@link #clear(Object)} first;
 * invalidation cannot distinguish the replacement from the original object.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=analysisCacheHit :
 * final AnalysisCache<DemoFunction> analyses = AnalysisCache.create(DemoFunction::name);
 * final Analysis<DemoFunction, Dominators> dominators =
 *         CfgAnalyses.dominators(DemoFunction::cfg);
 * final Dominators first = analyses.get(dominators, function);
 * final Dominators second = analyses.get(dominators, function);
 * return first == second;
 * }
 * <!-- @formatter:on -->
 *
 * <p>Passes invalidate after mutation and state only what remains exact. Dependencies are dropped transitively even
 * when a claim names a dependent result.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=passInvalidation :
 * final AnalysisCache<DemoFunction> analyses = AnalysisCache.create(DemoFunction::name);
 * final Analysis<DemoFunction, Dominators> dominators =
 *         CfgAnalyses.dominators(DemoFunction::cfg);
 * analyses.get(dominators, function);
 * analyses.invalidate(function, PreservedAnalyses.none());
 * return analyses.cached(dominators, function) == null;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Identity and dependencies</h2>
 * Analysis keys use identity. Equal but non-identical instances are computed and stored independently, which prevents
 * a user-defined equality method from making the unchecked result cast unsound. Analyses should therefore be held in
 * {@code static final} fields. Nested reads must go through {@link AnalysisContext#get(Analysis, Object)} so reverse
 * dependency edges can invalidate callers when a dependency is dropped.
 *
 * <h2>Thread safety</h2>
 * Distinct units may be used concurrently. All operations for one stable unit id are confined to one thread at a
 * time; concurrent access to the same unit is a contract violation and is not detected. {@link #clearAll()} is called
 * only when no computation is active. {@link #cachedResults()} and {@link #cachedUnits()} are weakly consistent under
 * concurrent work on distinct units.
 *
 * <h2>Performance</h2>
 * A hit and {@link #cached(Analysis, Object)} take constant expected time and a hit allocates nothing. A miss adds the
 * analysis cost and linear work in nested reads. Invalidation is constant for {@link PreservedAnalyses#all()};
 * otherwise it sorts the unit's cached analyses by insertion sequence, tests their declared sets and drains every
 * affected dependency edge iteratively. Its work depends on cached analyses, not on unit size. Clearing one unit
 * takes constant expected time; clearing all units visits the current map table.
 *
 * @param <U> unit type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Analysis
 * @see PreservedAnalyses
 */
@Debug.Renderer(text = "toString()")
public final class AnalysisCache<U> {

    /**
     * Maps stable unit ids to unit-confined cache state.
     */
    @NotNull
    private final ConcurrentHashMap<Object, UnitCache> units = new ConcurrentHashMap<>();

    /**
     * Produces stable structural ids for unit objects.
     */
    @NotNull
    private final Function<? super U, ?> unitId;

    /**
     * Receives cache-miss computation events.
     */
    @NotNull
    private final PassInstrumentation instrumentation;

    /**
     * Creates an empty cache around one unit-id function.
     *
     * @param unitId the function returning a stable non-null id for every unit
     * @param instrumentation the observer for cache-miss computations
     * @throws NullPointerException if an argument is {@code null}
     */
    private AnalysisCache(@NotNull final Function<? super U, ?> unitId,
            @NotNull final PassInstrumentation instrumentation) {
        this.unitId = Objects.requireNonNull(unitId, "unitId");
        this.instrumentation = Objects.requireNonNull(instrumentation, "instrumentation");
    }

    /**
     * Creates an empty cache without analysis instrumentation.
     *
     * @param <U> unit type
     * @param unitId the function returning a stable non-null id for every unit
     * @return a new empty cache
     * @throws NullPointerException if {@code unitId} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static <U> AnalysisCache<U> create(@NotNull final Function<? super U, ?> unitId) {
        return new AnalysisCache<>(unitId, NoInstrumentation.INSTANCE);
    }

    /**
     * Creates an empty cache with cache-miss analysis instrumentation.
     *
     * <p>Pass instrumentation is configured separately on {@link PassPipeline.Builder}. Pass the same observer to both
     * facilities when one observer should receive both event families.
     *
     * @param <U> unit type
     * @param unitId the function returning a stable non-null id for every unit
     * @param instrumentation the thread-safe observer
     * @return a new empty cache
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static <U> AnalysisCache<U> create(@NotNull final Function<? super U, ?> unitId,
            @NotNull final PassInstrumentation instrumentation) {
        return new AnalysisCache<>(unitId, instrumentation);
    }

    /**
     * Returns a cached result or computes it without cooperative cancellation.
     *
     * @param <R> result type
     * @param analysis the identity-keyed analysis
     * @param unit the unit to inspect
     * @return the cached or computed non-null result
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the unit id is null, the analysis returns null, or a cycle is detected
     */
    @NotNull
    public <R> R get(@NotNull final Analysis<U, R> analysis, @NotNull final U unit) {
        return this.get(analysis, unit, Cancellation.NONE);
    }

    /**
     * Returns a cached result or computes it with cooperative cancellation.
     *
     * <p>The token is checked on entry and exposed to the analysis. Nested reads inherit the same token. A failed
     * computation stores neither its result nor dependency edges; successful nested results remain cached.
     *
     * @param <R> result type
     * @param analysis the identity-keyed analysis
     * @param unit the unit to inspect
     * @param cancellation the token checked before lookup and by the analysis
     * @return the cached or computed non-null result
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the unit id is null, the analysis returns null, or a cycle is detected
     */
    @NotNull
    public <R> R get(@NotNull final Analysis<U, R> analysis,
            @NotNull final U unit,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(analysis, "analysis");
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        final Object key = this.requireKey(unit);
        return this.getWithKey(analysis, unit, key, cancellation);
    }

    /**
     * Returns a stored result without computing or recording a dependency.
     *
     * @param <R> result type
     * @param analysis the identity-keyed analysis
     * @param unit the unit whose table is inspected
     * @return the stored result, or {@code null} on a miss
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the unit-id function returns {@code null}
     */
    @Nullable
    @SuppressWarnings("unchecked") // Identity keying guarantees the stored producer has result type R.
    public <R> R cached(@NotNull final Analysis<U, R> analysis, @NotNull final U unit) {
        Objects.requireNonNull(analysis, "analysis");
        Objects.requireNonNull(unit, "unit");
        final Object key = this.requireKey(unit);
        final UnitCache cache = this.units.get(key);
        if (cache == null) {
            return null;
        }
        final CacheEntry entry = cache.entries.get(analysis);
        return entry == null ? null : (R) entry.result;
    }

    /**
     * Drops every unpreserved result and every transitive dependent for one unit.
     *
     * <p>The operation is linear in the caller-held cache state apart from ordering entries by insertion sequence. It
     * has no cancellation overload because its work is independent of unit size. An all-results claim validates the
     * unit id, then immediately returns without inspecting or changing the cache table.
     *
     * @param unit the mutated unit
     * @param preserved the pass's truthful preservation claim
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the unit id is null or an analysis of the unit is in progress
     */
    public void invalidate(@NotNull final U unit, @NotNull final PreservedAnalyses preserved) {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(preserved, "preserved");
        final Object key = this.requireKey(unit);
        if (preserved.preservesAll()) {
            return;
        }
        final UnitCache cache = this.units.get(key);
        if (cache == null) {
            return;
        }
        requireIdle(cache, key, "invalidate");
        final List<Map.Entry<Analysis<?, ?>, CacheEntry>> ordered = orderedEntries(cache);
        final ArrayDeque<Analysis<?, ?>> work = new ArrayDeque<>();
        for (final Map.Entry<Analysis<?, ?>, CacheEntry> item : ordered) {
            if (!preserved.preserves(item.getKey())) {
                work.addLast(item.getKey());
            }
        }
        this.drain(cache, work);
        if (cache.entries.isEmpty()) {
            this.units.remove(key, cache);
        }
    }

    /**
     * Removes the complete table for one stable unit id.
     *
     * <p>Callers use this operation before an existing id begins denoting a different unit object.
     *
     * @param unit the unit whose table is removed
     * @throws NullPointerException if {@code unit} is {@code null}
     * @throws IllegalStateException if the unit id is null or an analysis of the unit is in progress
     */
    public void clear(@NotNull final U unit) {
        Objects.requireNonNull(unit, "unit");
        final Object key = this.requireKey(unit);
        final UnitCache cache = this.units.get(key);
        if (cache == null) {
            return;
        }
        requireIdle(cache, key, "clear");
        this.units.remove(key, cache);
    }

    /**
     * Removes all unit tables.
     *
     * <p>The caller guarantees that no analysis computation is in progress. Concurrent readers may retain a detached
     * unit table until their operation completes.
     */
    public void clearAll() {
        this.units.clear();
    }

    /**
     * Counts all stored results across the current weakly consistent unit snapshot.
     *
     * @return the non-negative result count
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int cachedResults() {
        int count = 0;
        for (final UnitCache cache : this.units.values()) {
            count += cache.entries.size();
        }
        return count;
    }

    /**
     * Counts stable unit ids with at least one cached result.
     *
     * @return the non-negative current unit-table count
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int cachedUnits() {
        return this.units.size();
    }

    /**
     * Returns a bounded summary without exposing units, analyses or results.
     *
     * @return the current unit and result counts
     */
    @NotNull
    @Override
    public String toString() {
        return "AnalysisCache[units=" + this.cachedUnits() + ", results=" + this.cachedResults() + "]";
    }

    /**
     * Returns cached analysis keys in insertion order for preservation verification.
     *
     * @param unit the unit whose keys are copied
     * @return a mutable-independent ordered copy
     * @throws NullPointerException if {@code unit} is {@code null}
     * @throws IllegalStateException if the unit-id function returns {@code null}
     */
    @NotNull
    List<Analysis<U, ?>> cachedAnalyses(@NotNull final U unit) {
        Objects.requireNonNull(unit, "unit");
        final Object key = this.requireKey(unit);
        final UnitCache cache = this.units.get(key);
        if (cache == null) {
            return List.of();
        }
        final List<Map.Entry<Analysis<?, ?>, CacheEntry>> ordered = orderedEntries(cache);
        final ArrayList<Analysis<U, ?>> result = new ArrayList<>(ordered.size());
        for (final Map.Entry<Analysis<?, ?>, CacheEntry> item : ordered) {
            @SuppressWarnings("unchecked") // Every key in this cache was accepted as Analysis<U, ?>.
            final Analysis<U, ?> typed = (Analysis<U, ?>) item.getKey();
            result.add(typed);
        }
        return List.copyOf(result);
    }

    /**
     * Drops one analysis and all dependents from one unit table.
     *
     * @param unit the unit whose table is changed
     * @param analysis the identity-keyed root to drop
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the unit id is null or an analysis of the unit is in progress
     */
    void drop(@NotNull final U unit, @NotNull final Analysis<U, ?> analysis) {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(analysis, "analysis");
        final Object key = this.requireKey(unit);
        final UnitCache cache = this.units.get(key);
        if (cache == null) {
            return;
        }
        requireIdle(cache, key, "drop");
        final ArrayDeque<Analysis<?, ?>> work = new ArrayDeque<>();
        work.add(analysis);
        this.drain(cache, work);
        if (cache.entries.isEmpty()) {
            this.units.remove(key, cache);
        }
    }

    /**
     * Creates an empty cache with the same unit identity and no instrumentation.
     *
     * @return the independent scratch cache
     */
    @NotNull
    AnalysisCache<U> newScratch() {
        return new AnalysisCache<>(this.unitId, NoInstrumentation.INSTANCE);
    }

    /**
     * Computes the stable unit id for duplicate detection by a fan-out pass.
     *
     * @param unit the non-null unit
     * @return the non-null structural key
     * @throws NullPointerException if {@code unit} is {@code null}
     * @throws IllegalStateException if the unit-id function returns {@code null}
     */
    @NotNull
    Object keyOf(@NotNull final U unit) {
        Objects.requireNonNull(unit, "unit");
        return this.requireKey(unit);
    }

    /**
     * Reads an outer cache through erased unit types for nested pass contexts.
     *
     * @param analysis the identity-keyed analysis
     * @param unit the outer unit
     * @return the cached result or {@code null}
     */
    @Nullable
    @SuppressWarnings({"rawtypes", "unchecked"}) // The fan-out factory binds the outer unit and analysis types.
    Object cachedErased(@NotNull final Analysis<?, ?> analysis, @NotNull final Object unit) {
        return ((AnalysisCache) this).cached((Analysis) analysis, unit);
    }

    /**
     * Performs one lookup with a validated stable key.
     *
     * @param <R> result type
     * @param analysis the identity-keyed analysis
     * @param unit the unit to inspect
     * @param key the non-null validated unit key
     * @param cancellation the inherited cancellation token
     * @return the cached or computed result
     * @throws IllegalStateException if the analysis returns null or an identity cycle is detected
     */
    @NotNull
    @SuppressWarnings("unchecked") // Identity keying ties every stored result to this exact producer instance.
    private <R> R getWithKey(@NotNull final Analysis<U, R> analysis,
            @NotNull final U unit,
            @NotNull final Object key,
            @NotNull final Cancellation cancellation) {
        final UnitCache cache = this.units.computeIfAbsent(key, ignored -> new UnitCache());
        final CacheEntry cached = cache.entries.get(analysis);
        if (cached != null) {
            return (R) cached.result;
        }
        if (containsIdentity(cache.computing, analysis)) {
            throw new IllegalStateException("analysis cycle: " + cycle(cache.computing, analysis));
        }

        final String name;
        try {
            name = requireAnalysisName(analysis);
        } catch (final RuntimeException | Error failure) {
            if (cache.entries.isEmpty() && cache.computing.isEmpty()) {
                this.units.remove(key, cache);
            }
            throw failure;
        }
        cache.computing.addLast(analysis);
        final CacheAnalysisContext<U> context = new CacheAnalysisContext<>(
                this, key, analysis, cancellation);
        final Object result;
        final long nanos;
        try {
            this.instrumentation.beforeAnalysis(name, unit);
            final long started = System.nanoTime();
            result = analysis.compute(context, unit);
            nanos = System.nanoTime() - started;
            if (result == null) {
                throw new IllegalStateException("analysis " + name + " (" + implementationName(analysis)
                        + ") returned null");
            }
            final CacheEntry entry = new CacheEntry(result, cache.sequence++);
            cache.entries.put(analysis, entry);
            this.commitDependencies(cache, analysis, entry, context.dependencies());
        } finally {
            context.invalidate();
            cache.computing.removeLast();
            if (cache.entries.isEmpty() && cache.computing.isEmpty()) {
                this.units.remove(key, cache);
            }
        }
        this.instrumentation.afterAnalysis(name, unit, nanos);
        return (R) result;
    }

    /**
     * Computes a nested result after a context has validated the requested unit id.
     *
     * @param <R> result type
     * @param analysis the nested analysis
     * @param unit the unit whose key equals the active key
     * @param key the active stable key
     * @param cancellation the inherited token
     * @return the cached or computed nested result
     */
    @NotNull
    <R> R getNested(@NotNull final Analysis<U, R> analysis,
            @NotNull final U unit,
            @NotNull final Object key,
            @NotNull final Cancellation cancellation) {
        return this.getWithKey(analysis, unit, key, cancellation);
    }

    /**
     * Computes and validates a structural key for one unit.
     *
     * @param unit the unit passed to the public operation
     * @return the non-null key
     * @throws IllegalStateException if the unit-id function returns {@code null}
     */
    @NotNull
    Object requireKey(@NotNull final U unit) {
        final Object key = this.unitId.apply(unit);
        if (key == null) {
            throw new IllegalStateException("the unit-id function returned null for a unit of type "
                    + simpleTypeName(unit));
        }
        return key;
    }

    /**
     * Commits buffered dependency edges only after the caller result exists.
     *
     * @param cache the owning unit table
     * @param caller the analysis whose computation completed
     * @param callerEntry the new cache entry
     * @param dependencies successful nested reads in call order
     * @throws IllegalStateException if a completed nested analysis has no cache entry
     */
    private void commitDependencies(@NotNull final UnitCache cache,
            @NotNull final Analysis<?, ?> caller,
            @NotNull final CacheEntry callerEntry,
            @NotNull final List<Analysis<?, ?>> dependencies) {
        for (final Analysis<?, ?> dependency : dependencies) {
            final CacheEntry dependencyEntry = cache.entries.get(dependency);
            if (dependencyEntry == null) {
                throw new IllegalStateException("a completed nested analysis was not cached");
            }
            callerEntry.dependencies().add(dependency);
            dependencyEntry.dependents().add(caller);
        }
    }

    /**
     * Removes every reachable work item at most once and unlinks both edge directions.
     *
     * @param cache the unit table to mutate
     * @param work initial roots and subsequently discovered dependents
     */
    private void drain(@NotNull final UnitCache cache,
            @NotNull final ArrayDeque<Analysis<?, ?>> work) {
        while (!work.isEmpty()) {
            final Analysis<?, ?> analysis = work.removeFirst();
            final CacheEntry entry = cache.entries.remove(analysis);
            if (entry == null) {
                continue;
            }
            if (entry.dependencies != null) {
                for (final Analysis<?, ?> dependency : entry.dependencies) {
                    final CacheEntry dependencyEntry = cache.entries.get(dependency);
                    if (dependencyEntry != null && dependencyEntry.dependents != null) {
                        dependencyEntry.dependents.remove(analysis);
                    }
                }
            }
            if (entry.dependents != null) {
                for (final Analysis<?, ?> dependent : entry.dependents) {
                    final CacheEntry dependentEntry = cache.entries.get(dependent);
                    if (dependentEntry != null) {
                        if (dependentEntry.dependencies != null) {
                            dependentEntry.dependencies.remove(analysis);
                        }
                        work.addLast(dependent);
                    }
                }
            }
        }
    }

    /**
     * Copies identity-map entries and restores deterministic insertion order.
     *
     * @param cache the unit table to snapshot
     * @return entries sorted by monotone sequence
     */
    @NotNull
    private static List<Map.Entry<Analysis<?, ?>, CacheEntry>> orderedEntries(@NotNull final UnitCache cache) {
        final ArrayList<Map.Entry<Analysis<?, ?>, CacheEntry>> ordered =
                new ArrayList<>(cache.entries.entrySet());
        ordered.sort(Comparator.comparingInt(item -> item.getValue().sequence));
        return ordered;
    }

    /**
     * Rejects mutation while an analysis computation for the unit is active.
     *
     * @param cache the unit table to inspect
     * @param key the stable unit key used in the message
     * @param operation the attempted operation
     * @throws IllegalStateException if an analysis computation is active
     */
    private static void requireIdle(@NotNull final UnitCache cache,
            @NotNull final Object key,
            @NotNull final String operation) {
        if (!cache.computing.isEmpty()) {
            throw new IllegalStateException("cannot " + operation + " unit \"" + key + "\" while analysis "
                    + requireAnalysisName(cache.computing.getLast()) + " is being computed");
        }
    }

    /**
     * Tests a computation stack by identity without relying on user equality.
     *
     * @param computing analyses in call order
     * @param candidate candidate re-entry
     * @return {@code true} when the exact instance is active
     */
    @SuppressWarnings("ReferenceEquality") // Analysis instances are cache keys by documented identity semantics.
    private static boolean containsIdentity(@NotNull final ArrayDeque<Analysis<?, ?>> computing,
            @NotNull final Analysis<?, ?> candidate) {
        for (final Analysis<?, ?> active : computing) {
            if (active == candidate) {
                return true;
            }
        }
        return false;
    }

    /**
     * Renders the active stack followed by the repeated candidate.
     *
     * @param computing analyses in call order
     * @param candidate repeated analysis
     * @return a stable arrow-separated chain
     */
    @NotNull
    private static String cycle(@NotNull final ArrayDeque<Analysis<?, ?>> computing,
            @NotNull final Analysis<?, ?> candidate) {
        final StringBuilder result = new StringBuilder();
        for (final Analysis<?, ?> active : computing) {
            if (!result.isEmpty()) {
                result.append(" -> ");
            }
            result.append(requireAnalysisName(active));
        }
        return result.append(" -> ").append(requireAnalysisName(candidate)).toString();
    }

    /**
     * Reads and validates an analysis display name at a framework boundary.
     *
     * @param analysis the user implementation
     * @return the non-blank name
     * @throws IllegalStateException if the analysis returns a null or blank name
     */
    @NotNull
    private static String requireAnalysisName(@NotNull final Analysis<?, ?> analysis) {
        final String name = analysis.name();
        if (name == null) {
            throw new IllegalStateException("analysis of type " + implementationName(analysis)
                    + " returned a null name");
        }
        if (name.isBlank()) {
            throw new IllegalStateException("analysis name must not be blank");
        }
        return name;
    }

    /**
     * Returns a compact implementation name including its enclosing class when present.
     *
     * @param analysis the analysis implementation
     * @return the class name without its package prefix
     */
    @NotNull
    private static String implementationName(@NotNull final Analysis<?, ?> analysis) {
        final String binaryName = analysis.getClass().getName();
        final int packageEnd = binaryName.lastIndexOf('.');
        return packageEnd < 0 ? binaryName : binaryName.substring(packageEnd + 1);
    }

    /**
     * Returns a useful runtime type label for a unit-id contract failure.
     *
     * @param unit the unit whose type is rendered
     * @return a non-empty simple or binary class name
     */
    @NotNull
    private static String simpleTypeName(@NotNull final Object unit) {
        final String simple = unit.getClass().getSimpleName();
        return simple.isEmpty() ? unit.getClass().getName() : simple;
    }

    /**
     * Holds identity-keyed mutable state confined to one stable unit id.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class UnitCache {

        /**
         * Cached results by exact analysis instance.
         */
        @NotNull
        private final IdentityHashMap<Analysis<?, ?>, CacheEntry> entries = new IdentityHashMap<>();

        /**
         * Active computations in caller-to-callee order.
         */
        @NotNull
        private final ArrayDeque<Analysis<?, ?>> computing = new ArrayDeque<>();

        /**
         * Next insertion sequence used to recover deterministic order.
         */
        private int sequence;

        /**
         * Creates an empty unit table.
         */
        private UnitCache() {
        }
    }

    /**
     * Stores one result and lazily allocated dependency edges.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CacheEntry {

        /**
         * Non-null result returned by the exact analysis key.
         */
        @NotNull
        private final Object result;

        /**
         * Monotone insertion sequence within one unit table.
         */
        private final int sequence;

        /**
         * Analyses that read this result, allocated on the first edge.
         */
        @Nullable
        private Set<Analysis<?, ?>> dependents;

        /**
         * Analyses read while computing this result, allocated on the first edge.
         */
        @Nullable
        private Set<Analysis<?, ?>> dependencies;

        /**
         * Creates one result entry without dependency storage.
         *
         * @param result the non-null analysis result
         * @param sequence the insertion sequence
         */
        private CacheEntry(@NotNull final Object result, final int sequence) {
            this.result = result;
            this.sequence = sequence;
        }

        /**
         * Returns the mutable identity set of callers, allocating it lazily.
         *
         * @return the mutable dependent set
         */
        @NotNull
        private Set<Analysis<?, ?>> dependents() {
            if (this.dependents == null) {
                this.dependents = Collections.newSetFromMap(new IdentityHashMap<>());
            }
            return this.dependents;
        }

        /**
         * Returns the mutable identity set of callees, allocating it lazily.
         *
         * @return the mutable dependency set
         */
        @NotNull
        private Set<Analysis<?, ?>> dependencies() {
            if (this.dependencies == null) {
                this.dependencies = Collections.newSetFromMap(new IdentityHashMap<>());
            }
            return this.dependencies;
        }
    }
}
