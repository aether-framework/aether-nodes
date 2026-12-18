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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Describes which cached analysis results remain exact after one pass mutates one unit.
 *
 * <p>A claim describes results, not mutations. {@link #all()} promises that every cached result remains equal to a
 * fresh computation, including analyses backed by side tables and analyses with no declared sets. Renumbering,
 * replacing a CFG or replacing the unit object commonly invalidates index-based results even when program meaning is
 * unchanged. {@link #none()} is always safe.
 *
 * <h2>Combining claims</h2>
 * {@link #and(PreservedAnalyses)} forms the union of two claims. It does not intersect them. Set claims combine so an
 * analysis depending on several declared properties is preserved only when all of those properties are covered.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=preservedAnalysesCombine :
 * final AnalysisSet types = AnalysisSet.named("types");
 * final AnalysisSet symbols = AnalysisSet.named("symbols");
 * final Analysis<Object, Integer> analysis = new Analysis<>() {
 *     @NotNull
 *     @Override
 *     public String name() {
 *         return "typed-symbols";
 *     }
 *
 *     @NotNull
 *     @Override
 *     public Integer compute(@NotNull final AnalysisContext<Object> context,
 *             @NotNull final Object unit) {
 *         return 1;
 *     }
 *
 *     @NotNull
 *     @Override
 *     public Set<AnalysisSet> sets() {
 *         return Set.of(types, symbols);
 *     }
 * };
 * final PreservedAnalyses preserved = PreservedAnalyses.ofSets(types)
 *         .and(PreservedAnalyses.ofSets(symbols));
 * return preserved.preserves(analysis);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Identity and thread safety</h2>
 * Explicit analyses are compared by identity, matching {@link AnalysisCache}. Claims themselves retain identity
 * equality; assertions use {@link #preserves(Analysis)} and {@link #preservesAll()}. Values are immutable and
 * thread-safe after construction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Pass#run(PassContext, Object)
 */
@Debug.Renderer(text = "toString()")
public final class PreservedAnalyses {

    /**
     * Maximum entries rendered from either claim category.
     */
    private static final int RENDER_LIMIT = 8;

    /**
     * Shared claim that keeps every result.
     */
    @NotNull
    private static final PreservedAnalyses ALL = new PreservedAnalyses(true, List.of(), Set.of());

    /**
     * Shared claim that keeps no result.
     */
    @NotNull
    private static final PreservedAnalyses NONE = new PreservedAnalyses(false, List.of(), Set.of());

    /**
     * Whether every analysis is preserved.
     */
    private final boolean all;

    /**
     * Identity membership for explicitly named analyses.
     */
    @NotNull
    private final Set<Analysis<?, ?>> analyses;

    /**
     * Explicit analyses retained in insertion order for deterministic rendering.
     */
    @NotNull
    private final List<Analysis<?, ?>> analysisOrder;

    /**
     * Structurally compared set claims retained in insertion order.
     */
    @NotNull
    private final Set<AnalysisSet> sets;

    /**
     * Creates one immutable claim from already ordered inputs.
     *
     * @param all whether every result is preserved
     * @param analyses explicit analyses in insertion order
     * @param sets declared properties in insertion order
     */
    private PreservedAnalyses(final boolean all,
            @NotNull final List<Analysis<?, ?>> analyses,
            @NotNull final Set<AnalysisSet> sets) {
        this.all = all;
        final Set<Analysis<?, ?>> identity = Collections.newSetFromMap(new IdentityHashMap<>());
        identity.addAll(analyses);
        this.analyses = identity;
        this.analysisOrder = List.copyOf(analyses);
        this.sets = Collections.unmodifiableSet(new LinkedHashSet<>(sets));
    }

    /**
     * Returns the shared claim that every cached result remains exact.
     *
     * @return the all-results singleton
     */
    @NotNull
    @Contract(pure = true)
    public static PreservedAnalyses all() {
        return ALL;
    }

    /**
     * Returns the shared conservative claim that no cached result survives.
     *
     * @return the no-results singleton
     */
    @NotNull
    @Contract(pure = true)
    public static PreservedAnalyses none() {
        return NONE;
    }

    /**
     * Preserves exactly the supplied analysis instances, plus nothing implied by a set.
     *
     * @param analyses the identity-compared analysis instances
     * @return an immutable claim, or {@link #none()} for no arguments
     * @throws NullPointerException if the array or an element is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static PreservedAnalyses of(@NotNull final Analysis<?, ?>... analyses) {
        Objects.requireNonNull(analyses, "analyses");
        if (analyses.length == 0) {
            return NONE;
        }
        final Set<Analysis<?, ?>> membership = Collections.newSetFromMap(new IdentityHashMap<>());
        final ArrayList<Analysis<?, ?>> ordered = new ArrayList<>(analyses.length);
        for (int index = 0; index < analyses.length; index++) {
            final Analysis<?, ?> analysis = Objects.requireNonNull(
                    analyses[index], "analyses[" + index + "] is null");
            if (membership.add(analysis)) {
                ordered.add(analysis);
            }
        }
        return new PreservedAnalyses(false, ordered, Set.of());
    }

    /**
     * Preserves analyses whose complete non-empty determining-set declaration is covered.
     *
     * @param sets the structurally compared property sets
     * @return an immutable claim, or {@link #none()} for no arguments
     * @throws NullPointerException if the array or an element is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static PreservedAnalyses ofSets(@NotNull final AnalysisSet... sets) {
        Objects.requireNonNull(sets, "sets");
        if (sets.length == 0) {
            return NONE;
        }
        final LinkedHashSet<AnalysisSet> ordered = new LinkedHashSet<>();
        for (int index = 0; index < sets.length; index++) {
            ordered.add(Objects.requireNonNull(sets[index], "sets[" + index + "] is null"));
        }
        return new PreservedAnalyses(false, List.of(), ordered);
    }

    /**
     * Forms the union of two claims rather than an intersection.
     *
     * <p>A conditional claim uses a conditional expression rather than combining the two alternatives. The method
     * returns an existing operand when the other operand adds no coverage.
     *
     * @param other the claim to add
     * @return a claim covering everything either operand covers
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public PreservedAnalyses and(@NotNull final PreservedAnalyses other) {
        Objects.requireNonNull(other, "other");
        if (this.all || other.all) {
            return ALL;
        }
        if (contains(this, other)) {
            return this;
        }
        if (contains(other, this)) {
            return other;
        }
        final ArrayList<Analysis<?, ?>> combinedAnalyses = new ArrayList<>(this.analysisOrder);
        for (final Analysis<?, ?> analysis : other.analysisOrder) {
            if (!this.analyses.contains(analysis)) {
                combinedAnalyses.add(analysis);
            }
        }
        final LinkedHashSet<AnalysisSet> combinedSets = new LinkedHashSet<>(this.sets);
        combinedSets.addAll(other.sets);
        return new PreservedAnalyses(false, combinedAnalyses, combinedSets);
    }

    /**
     * Tests whether one analysis result is covered by this claim.
     *
     * <p>An explicit analysis uses identity membership. A set-based match requires a non-empty declaration and every
     * declared set. Invalid declarations are reported as user-contract violations.
     *
     * @param analysis the analysis to test
     * @return {@code true} when the result may remain cached
     * @throws NullPointerException if {@code analysis} is {@code null}
     * @throws IllegalStateException if {@link Analysis#sets()} returns {@code null} or contains {@code null}
     */
    @Contract(pure = true)
    public boolean preserves(@NotNull final Analysis<?, ?> analysis) {
        Objects.requireNonNull(analysis, "analysis");
        if (this.all || this.analyses.contains(analysis)) {
            return true;
        }
        final Set<AnalysisSet> declared = analysis.sets();
        if (declared == null) {
            throw new IllegalStateException("analysis " + analysisName(analysis) + " returned null from sets()");
        }
        if (declared.isEmpty()) {
            return false;
        }
        boolean covered = true;
        int index = 0;
        for (final AnalysisSet set : declared) {
            if (set == null) {
                throw new IllegalStateException("analysis " + analysisName(analysis)
                        + " returned null at sets()[" + index + "]");
            }
            if (!this.sets.contains(set)) {
                covered = false;
            }
            index++;
        }
        return covered;
    }

    /**
     * Tests whether every analysis result is covered without consulting an analysis.
     *
     * @return {@code true} only for the all-results claim
     */
    @Contract(pure = true)
    public boolean preservesAll() {
        return this.all;
    }

    /**
     * Returns a bounded deterministic description of the claim.
     *
     * @return {@code PreservedAnalyses[all]}, {@code PreservedAnalyses[none]} or the bounded member lists
     */
    @NotNull
    @Override
    public String toString() {
        if (this.all) {
            return "PreservedAnalyses[all]";
        }
        if (this.analysisOrder.isEmpty() && this.sets.isEmpty()) {
            return "PreservedAnalyses[none]";
        }
        return "PreservedAnalyses[analyses=" + renderAnalyses(this.analysisOrder)
                + ", sets=" + renderSets(this.sets) + "]";
    }

    /**
     * Tests whether the first claim covers all explicit members of the second claim.
     *
     * @param first the candidate superset
     * @param second the candidate subset
     * @return {@code true} when the second adds no explicit coverage
     */
    private static boolean contains(@NotNull final PreservedAnalyses first,
            @NotNull final PreservedAnalyses second) {
        if (!first.sets.containsAll(second.sets)) {
            return false;
        }
        for (final Analysis<?, ?> analysis : second.analysisOrder) {
            if (!first.analyses.contains(analysis)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Renders explicit analysis names in insertion order with a fixed upper bound.
     *
     * @param analyses the ordered analyses
     * @return the bracketed bounded list
     */
    @NotNull
    private static String renderAnalyses(@NotNull final List<Analysis<?, ?>> analyses) {
        final ArrayList<String> names = new ArrayList<>(Math.min(analyses.size(), RENDER_LIMIT));
        for (int index = 0; index < analyses.size() && index < RENDER_LIMIT; index++) {
            names.add(analysisName(analyses.get(index)));
        }
        return render(names, analyses.size());
    }

    /**
     * Renders set names in insertion order with a fixed upper bound.
     *
     * @param sets the ordered set values
     * @return the bracketed bounded list
     */
    @NotNull
    private static String renderSets(@NotNull final Set<AnalysisSet> sets) {
        final ArrayList<String> names = new ArrayList<>(Math.min(sets.size(), RENDER_LIMIT));
        int index = 0;
        for (final AnalysisSet set : sets) {
            if (index >= RENDER_LIMIT) {
                break;
            }
            names.add(set.toString());
            index++;
        }
        return render(names, sets.size());
    }

    /**
     * Renders a bounded list and appends an ellipsis when entries were omitted.
     *
     * @param names the retained names
     * @param totalSize the complete source size
     * @return the bracketed list
     */
    @NotNull
    private static String render(@NotNull final List<String> names, final int totalSize) {
        final StringBuilder result = new StringBuilder("[");
        for (int index = 0; index < names.size(); index++) {
            if (index > 0) {
                result.append(", ");
            }
            result.append(names.get(index));
        }
        if (totalSize > RENDER_LIMIT) {
            if (!names.isEmpty()) {
                result.append(", ");
            }
            result.append("...");
        }
        return result.append(']').toString();
    }

    /**
     * Reads an analysis name for rendering a user-contract failure.
     *
     * @param analysis the analysis to describe
     * @return its non-null name, or its implementation class when the name is invalid
     */
    @NotNull
    private static String analysisName(@NotNull final Analysis<?, ?> analysis) {
        final String name = analysis.name();
        return name == null ? analysis.getClass().getName() : name;
    }
}
