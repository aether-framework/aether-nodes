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

package de.splatgames.aether.nodes.analysis.graph;

import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.analysis.Namespace;
import de.splatgames.aether.nodes.analysis.Symbol;
import de.splatgames.aether.nodes.analysis.internal.SymbolContracts;
import de.splatgames.aether.nodes.control.BudgetDimension;
import de.splatgames.aether.nodes.control.BudgetExceededException;
import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Executes path-policy resolution and reachability with explicit frame stacks.
 *
 * <p>Search memoises only cut-free frames and disables memoisation when visibility can observe the complete path. A
 * product-graph cycle is cut only while its pair is active; this
 * preserves path-dependent resolution semantics. Some cyclic product graphs enumerate exponentially many simple paths,
 * so every run is bounded by a step counter.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ResolutionMachine {

    /**
     * Operation label attached to step-limit aborts.
     */
    @NotNull
    private static final String LIMIT_LABEL = "scope graph resolution";

    /**
     * Prevents construction of the static machine container.
     */
    private ResolutionMachine() {
    }

    /**
     * Resolves one exact key with optional path retention and visibility filtering.
     *
     * @param <S> the symbol type
     * @param <L> the label enum
     * @param store the frozen graph store
     * @param from the validated start scope
     * @param name the exact lookup name
     * @param namespace the lookup namespace
     * @param context the normalized lookup context
     * @param policy the validated resolution policy
     * @param visibility the optional path-sensitive policy
     * @param cancellation the cancellation token
     * @param maxSteps the positive machine-step limit
     * @param retainPaths whether winner paths must be materialized later
     * @return ordered, declaration-distinct winners and the first denial
     */
    @NotNull
    static <S extends Symbol, L extends Enum<L>> SearchResult<S, L> search(@NotNull final GraphStore<S, L> store,
            final int from,
            @NotNull final Name name,
            @NotNull final Namespace namespace,
            final int context,
            @NotNull final ResolutionPolicy<L> policy,
            @Nullable final PathVisibility<? super S, L> visibility,
            @NotNull final Cancellation cancellation,
            final long maxSteps,
            final boolean retainPaths) {
        final SearchRunner<S, L> runner = new SearchRunner<>(
                store, name, namespace, context, policy, visibility, cancellation, maxSteps,
                retainPaths || visibility != null);
        return runner.run(from);
    }

    /**
     * Discovers declaration keys from each reachable live product-graph pair.
     *
     * @param <S> the symbol type
     * @param <L> the label enum
     * @param store the frozen graph store
     * @param from the validated start scope
     * @param namespace the namespace to list
     * @param requiredContext the normalized context, or {@code null} for all contexts
     * @param policy the validated policy
     * @param cancellation the cancellation token
     * @param maxSteps the positive machine-step limit
     * @return keys in first-discovery traversal order
     */
    @NotNull
    @Unmodifiable
    static <S extends Symbol, L extends Enum<L>> List<Key> reachableKeys(@NotNull final GraphStore<S, L> store,
            final int from,
            @NotNull final Namespace namespace,
            @Nullable final Integer requiredContext,
            @NotNull final ResolutionPolicy<L> policy,
            @NotNull final Cancellation cancellation,
            final long maxSteps) {
        return new ReachabilityRunner<>(
                store, namespace, requiredContext, policy, cancellation, maxSteps).run(from);
    }

    /**
     * Counts followed live edges and enforces cancellation and the per-run limit.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class StepCounter {

        /**
         * Cancellation token polled at entry and every 4,096 steps.
         */
        @NotNull
        private final Cancellation cancellation;

        /**
         * Maximum permitted machine-step count.
         */
        private final long limit;

        /**
         * Count including the start frame.
         */
        private long steps;

        /**
         * Starts one machine run at step one and performs the entry cancellation check.
         *
         * @param cancellation the token to poll
         * @param limit the positive step limit
         */
        private StepCounter(@NotNull final Cancellation cancellation, final long limit) {
            this.cancellation = cancellation;
            this.limit = limit;
            this.steps = 1L;
            cancellation.checkCancelled();
        }

        /**
         * Charges one followed live edge.
         *
         * @throws BudgetExceededException if following the edge would exceed the configured limit
         */
        private void followedEdge() {
            if (this.steps >= this.limit) {
                throw new BudgetExceededException(BudgetDimension.STEPS, this.limit, LIMIT_LABEL);
            }
            this.steps++;
            if ((this.steps & 4_095L) == 0L) {
                this.cancellation.checkCancelled();
            }
        }
    }

    /**
     * Runs exact-key path resolution with per-call active and memo tables.
     *
     * @param <S> the symbol type
     * @param <L> the label enum
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SearchRunner<S extends Symbol, L extends Enum<L>> {

        /**
         * Frozen graph store.
         */
        @NotNull
        private final GraphStore<S, L> store;

        /**
         * Exact lookup name.
         */
        @NotNull
        private final Name name;

        /**
         * Lookup namespace.
         */
        @NotNull
        private final Namespace namespace;

        /**
         * Normalized lookup context.
         */
        private final int context;

        /**
         * Compiled path and shadowing policy.
         */
        @NotNull
        private final ResolutionPolicy<L> policy;

        /**
         * Optional path-sensitive visibility callback.
         */
        @Nullable
        private final PathVisibility<? super S, L> visibility;

        /**
         * Step and cancellation counter.
         */
        @NotNull
        private final StepCounter counter;

        /**
         * Whether hits retain persistent relative paths.
         */
        private final boolean retainPaths;

        /**
         * Active product-graph pairs mapped to their zero-based frame depth.
         */
        @NotNull
        private final Map<Long, Integer> activeDepth;

        /**
         * Cut-free frame results shared inside this run.
         */
        @NotNull
        private final Map<Long, List<Hit<L>>> memo;

        /**
         * First denial in whole-run traversal order.
         */
        @Nullable
        private Denied<S> firstDenied;

        /**
         * Captures one exact-key run.
         *
         * @param store the frozen store
         * @param name the lookup name
         * @param namespace the lookup namespace
         * @param context the normalized context
         * @param policy the compiled policy
         * @param visibility the optional path policy
         * @param cancellation the cancellation token
         * @param maxSteps the positive step limit
         * @param retainPaths whether paths are retained
         */
        private SearchRunner(@NotNull final GraphStore<S, L> store,
                @NotNull final Name name,
                @NotNull final Namespace namespace,
                final int context,
                @NotNull final ResolutionPolicy<L> policy,
                @Nullable final PathVisibility<? super S, L> visibility,
                @NotNull final Cancellation cancellation,
                final long maxSteps,
                final boolean retainPaths) {
            this.store = store;
            this.name = name;
            this.namespace = namespace;
            this.context = context;
            this.policy = policy;
            this.visibility = visibility;
            this.counter = new StepCounter(cancellation, maxSteps);
            this.retainPaths = retainPaths;
            this.activeDepth = new HashMap<>();
            this.memo = new HashMap<>();
            this.firstDenied = null;
        }

        /**
         * Executes the explicit-stack form of the recursive resolution specification.
         *
         * @param from the validated start scope
         * @return the root frame's winners and the first denial
         * @throws IllegalStateException if the machine exhausts its stack without completing the root frame
         */
        @NotNull
        private SearchResult<S, L> run(final int from) {
            final List<SearchFrame<L>> stack = new ArrayList<>();
            final SearchFrame<L> root = new SearchFrame<>(from, ResolutionPolicy.START_STATE, null, 0);
            stack.add(root);
            this.activeDepth.put(this.pair(from, ResolutionPolicy.START_STATE), root.depth);

            machine:
            while (!stack.isEmpty()) {
                final SearchFrame<L> frame = stack.getLast();
                if (frame.tier >= this.policy.tierCount()) {
                    final SearchResult<S, L> finished = this.complete(stack, List.of());
                    if (finished != null) {
                        return finished;
                    }
                    continue;
                }
                if (!frame.declarationsDone) {
                    frame.declarationsDone = true;
                    this.collectDeclarations(frame, stack);
                }
                while (frame.labelIndex < this.policy.tierSize(frame.tier)) {
                    if (!frame.labelReady) {
                        frame.label = this.policy.tierLabelOrdinal(frame.tier, frame.labelIndex);
                        frame.nextState = this.policy.step(frame.state, frame.label);
                        if (frame.nextState == ResolutionPolicy.DEAD_STATE) {
                            frame.labelIndex++;
                            continue;
                        }
                        frame.targetIndex = this.store.targetStart(frame.scope, frame.label);
                        frame.targetEnd = this.store.targetEnd(frame.scope, frame.label);
                        frame.labelReady = true;
                    }
                    while (frame.targetIndex < frame.targetEnd) {
                        final int edge = frame.targetIndex++;
                        this.counter.followedEdge();
                        final int target = this.store.edgeTarget(edge);
                        final long childPair = this.pair(target, frame.nextState);
                        final ResolutionStep<L> step = this.retainPaths
                                ? new ResolutionStep<>(
                                        this.store.scopeId(frame.scope),
                                        this.store.label(frame.label),
                                        this.store.scopeId(target))
                                : null;
                        final Integer cutDepth = this.activeDepth.get(childPair);
                        if (cutDepth != null) {
                            frame.minimumCutDepth = Math.min(frame.minimumCutDepth, cutDepth);
                            continue;
                        }
                        final List<Hit<L>> cached = this.visibility == null ? this.memo.get(childPair) : null;
                        if (cached != null) {
                            append(frame.hits, cached, step);
                            continue;
                        }
                        final SearchFrame<L> child = new SearchFrame<>(
                                target, frame.nextState, step, stack.size());
                        stack.add(child);
                        this.activeDepth.put(childPair, child.depth);
                        continue machine;
                    }
                    frame.labelIndex++;
                    frame.labelReady = false;
                }
                if (!frame.hits.isEmpty()) {
                    final SearchResult<S, L> finished = this.complete(stack, deduplicate(frame.hits));
                    if (finished != null) {
                        return finished;
                    }
                    continue;
                }
                frame.tier++;
                frame.declarationsDone = false;
                frame.labelIndex = 0;
            }
            throw new IllegalStateException("scope graph resolution machine ended without a root result");
        }

        /**
         * Adds accessible exact declarations from the current frame's declarations tier.
         *
         * @param frame the current frame
         * @param stack the root-to-current frame chain
         * @throws IllegalStateException if the visibility callback returns an empty denial
         */
        private void collectDeclarations(@NotNull final SearchFrame<L> frame,
                @NotNull final List<SearchFrame<L>> stack) {
            if (frame.tier != this.policy.declarationsTier() || !this.policy.accepting(frame.state)) {
                return;
            }
            final int[] matches = this.store.declarations().matching(
                    frame.scope, this.name, this.namespace, this.context);
            List<ResolutionStep<L>> fullPath = null;
            for (final int declaration : matches) {
                if (this.visibility == null) {
                    frame.hits.add(new Hit<>(declaration, null));
                    continue;
                }
                if (fullPath == null) {
                    fullPath = materializeActivePath(stack);
                }
                final S symbol = this.store.declarations().symbol(declaration);
                final String denial = this.visibility.denial(symbol, fullPath);
                if (denial == null) {
                    frame.hits.add(new Hit<>(declaration, null));
                } else {
                    if (denial.isEmpty()) {
                        throw new IllegalStateException(
                                "visibility " + SymbolContracts.describe(this.visibility)
                                        + " returned an empty denial for " + this.name.text());
                    }
                    if (this.firstDenied == null) {
                        this.firstDenied = new Denied<>(symbol, denial);
                    }
                }
            }
        }

        /**
         * Pops one completed frame, memoises it when legal and appends it to its parent.
         *
         * @param stack the root-to-current frame stack
         * @param result the completed frame result
         * @return a final search result when the root completed, otherwise {@code null}
         */
        @Nullable
        private SearchResult<S, L> complete(@NotNull final List<SearchFrame<L>> stack,
                @NotNull final List<Hit<L>> result) {
            final SearchFrame<L> frame = stack.removeLast();
            final long framePair = this.pair(frame.scope, frame.state);
            this.activeDepth.remove(framePair);
            if (this.visibility == null && frame.minimumCutDepth == Integer.MAX_VALUE) {
                this.memo.put(framePair, result);
            }
            if (stack.isEmpty()) {
                return new SearchResult<>(result, this.firstDenied);
            }
            final SearchFrame<L> parent = stack.getLast();
            parent.minimumCutDepth = Math.min(parent.minimumCutDepth, frame.minimumCutDepth);
            append(parent.hits, result, frame.incoming);
            return null;
        }

        /**
         * Encodes one product-graph pair without integer overflow.
         *
         * @param scope the scope index
         * @param state the automaton state
         * @return the unique pair key
         */
        private long pair(final int scope, final int state) {
            return (long) scope * this.policy.stateCount() + state;
        }
    }

    /**
     * Walks each reachable product-graph pair once and records declaration keys in pre-order.
     *
     * @param <S> the symbol type
     * @param <L> the label enum
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ReachabilityRunner<S extends Symbol, L extends Enum<L>> {

        /**
         * Frozen graph store.
         */
        @NotNull
        private final GraphStore<S, L> store;

        /**
         * Namespace whose declaration keys are discovered.
         */
        @NotNull
        private final Namespace namespace;

        /**
         * Optional normalized context filter.
         */
        @Nullable
        private final Integer requiredContext;

        /**
         * Compiled traversal policy.
         */
        @NotNull
        private final ResolutionPolicy<L> policy;

        /**
         * Step and cancellation counter.
         */
        @NotNull
        private final StepCounter counter;

        /**
         * Visited product-graph pairs.
         */
        @NotNull
        private final Set<Long> visited;

        /**
         * Contexts seen under each direct comparable name key.
         */
        @NotNull
        private final Map<Name, Set<Integer>> seenKeys;

        /**
         * Keys in first-discovery order.
         */
        @NotNull
        private final List<Key> keys;

        /**
         * Captures one reachability run.
         *
         * @param store the graph store
         * @param namespace the requested namespace
         * @param requiredContext the optional context filter
         * @param policy the compiled policy
         * @param cancellation the token to poll
         * @param maxSteps the positive step limit
         */
        private ReachabilityRunner(@NotNull final GraphStore<S, L> store,
                @NotNull final Namespace namespace,
                @Nullable final Integer requiredContext,
                @NotNull final ResolutionPolicy<L> policy,
                @NotNull final Cancellation cancellation,
                final long maxSteps) {
            this.store = store;
            this.namespace = namespace;
            this.requiredContext = requiredContext;
            this.policy = policy;
            this.counter = new StepCounter(cancellation, maxSteps);
            this.visited = new HashSet<>();
            this.seenKeys = new HashMap<>();
            this.keys = new ArrayList<>();
        }

        /**
         * Executes deterministic DFS pre-order without recursion.
         *
         * @param from the validated start scope
         * @return immutable keys in first-discovery order
         */
        @NotNull
        private List<Key> run(final int from) {
            final List<ReachFrame> stack = new ArrayList<>();
            stack.add(new ReachFrame(from, ResolutionPolicy.START_STATE));
            this.visited.add(this.pair(from, ResolutionPolicy.START_STATE));

            machine:
            while (!stack.isEmpty()) {
                final ReachFrame frame = stack.getLast();
                if (frame.tier >= this.policy.tierCount()) {
                    stack.removeLast();
                    continue;
                }
                if (!frame.declarationsDone) {
                    frame.declarationsDone = true;
                    this.collectKeys(frame);
                }
                while (frame.labelIndex < this.policy.tierSize(frame.tier)) {
                    if (!frame.labelReady) {
                        frame.label = this.policy.tierLabelOrdinal(frame.tier, frame.labelIndex);
                        frame.nextState = this.policy.step(frame.state, frame.label);
                        if (frame.nextState == ResolutionPolicy.DEAD_STATE) {
                            frame.labelIndex++;
                            continue;
                        }
                        frame.targetIndex = this.store.targetStart(frame.scope, frame.label);
                        frame.targetEnd = this.store.targetEnd(frame.scope, frame.label);
                        frame.labelReady = true;
                    }
                    while (frame.targetIndex < frame.targetEnd) {
                        final int target = this.store.edgeTarget(frame.targetIndex++);
                        this.counter.followedEdge();
                        final long pair = this.pair(target, frame.nextState);
                        if (this.visited.add(pair)) {
                            stack.add(new ReachFrame(target, frame.nextState));
                            continue machine;
                        }
                    }
                    frame.labelIndex++;
                    frame.labelReady = false;
                }
                frame.tier++;
                frame.declarationsDone = false;
                frame.labelIndex = 0;
            }
            return List.copyOf(this.keys);
        }

        /**
         * Records declarations when the current tier and automaton state expose them.
         *
         * @param frame the current reachability frame
         */
        private void collectKeys(@NotNull final ReachFrame frame) {
            if (frame.tier != this.policy.declarationsTier() || !this.policy.accepting(frame.state)) {
                return;
            }
            final DeclarationIndex<S> declarations = this.store.declarations();
            for (int declaration = declarations.start(frame.scope);
                 declaration < declarations.end(frame.scope);
                 declaration++) {
                if (!SymbolContracts.sameNamespace(declarations.namespace(declaration), this.namespace)) {
                    continue;
                }
                final int context = declarations.context(declaration);
                if (this.requiredContext != null && context != this.requiredContext) {
                    continue;
                }
                final Name name = declarations.name(declaration);
                if (this.seenKeys.computeIfAbsent(name, ignored -> new HashSet<>()).add(context)) {
                    this.keys.add(new Key(name, context));
                }
            }
        }

        /**
         * Encodes one visited product-graph pair.
         *
         * @param scope the scope index
         * @param state the automaton state
         * @return the unique pair key
         */
        private long pair(final int scope, final int state) {
            return (long) scope * this.policy.stateCount() + state;
        }
    }

    /**
     * Appends child hits to a parent and prepends the followed edge when paths are retained.
     *
     * @param <L> the label enum
     * @param destination the parent tier result
     * @param source the child result
     * @param step the followed edge, or {@code null} in identifier-only mode
     */
    private static <L extends Enum<L>> void append(@NotNull final List<Hit<L>> destination,
            @NotNull final List<Hit<L>> source,
            @Nullable final ResolutionStep<L> step) {
        for (final Hit<L> hit : source) {
            final PathNode<L> path = step == null ? null : new PathNode<>(step, hit.path);
            destination.add(new Hit<>(hit.declaration, path));
        }
    }

    /**
     * Removes repeated declaration indices while retaining first occurrence and first path.
     *
     * @param <L> the label enum
     * @param hits the tier result in traversal order
     * @return an immutable declaration-distinct result
     */
    @NotNull
    private static <L extends Enum<L>> List<Hit<L>> deduplicate(@NotNull final List<Hit<L>> hits) {
        final Set<Integer> seen = new HashSet<>();
        final List<Hit<L>> result = new ArrayList<>(hits.size());
        for (final Hit<L> hit : hits) {
            if (seen.add(hit.declaration)) {
                result.add(hit);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Materializes the active frame chain into a start-to-current-scope path snapshot.
     *
     * @param <L> the label enum
     * @param stack the root-to-current frame stack
     * @return an unmodifiable path snapshot
     */
    @NotNull
    private static <L extends Enum<L>> List<ResolutionStep<L>> materializeActivePath(
            @NotNull final List<SearchFrame<L>> stack) {
        final List<ResolutionStep<L>> result = new ArrayList<>(Math.max(0, stack.size() - 1));
        for (int index = 1; index < stack.size(); index++) {
            result.add(stack.get(index).incomingOrFail());
        }
        return List.copyOf(result);
    }

    /**
     * Holds one unresolved exact-key machine frame.
     *
     * @param <L> the label enum
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SearchFrame<L extends Enum<L>> {

        /**
         * Scope index.
         */
        private final int scope;

        /**
         * Automaton state.
         */
        private final int state;

        /**
         * Edge followed from the parent, absent at the root or in identifier-only mode.
         */
        @Nullable
        private final ResolutionStep<L> incoming;

        /**
         * Zero-based position in the active frame chain.
         */
        private final int depth;

        /**
         * Current shadowing tier.
         */
        private int tier;

        /**
         * Whether declarations were processed for the current tier.
         */
        private boolean declarationsDone;

        /**
         * Current index within the tier's labels.
         */
        private int labelIndex;

        /**
         * Current label ordinal.
         */
        private int label;

        /**
         * Successor automaton state for the current label.
         */
        private int nextState;

        /**
         * Current target edge index.
         */
        private int targetIndex;

        /**
         * Exclusive current target edge end.
         */
        private int targetEnd;

        /**
         * Whether current label range coordinates are ready.
         */
        private boolean labelReady;

        /**
         * Minimum active-frame depth reached by a cut, or {@link Integer#MAX_VALUE} without a cut.
         */
        private int minimumCutDepth;

        /**
         * Accumulated hits of the current tier.
         */
        @NotNull
        private final List<Hit<L>> hits;

        /**
         * Creates a fresh frame at tier zero.
         *
         * @param scope the scope index
         * @param state the automaton state
         * @param incoming the parent edge, or {@code null}
         * @param depth the zero-based active-frame depth
         */
        private SearchFrame(final int scope,
                final int state,
                @Nullable final ResolutionStep<L> incoming,
                final int depth) {
            this.scope = scope;
            this.state = state;
            this.incoming = incoming;
            this.depth = depth;
            this.tier = 0;
            this.declarationsDone = false;
            this.labelIndex = 0;
            this.label = 0;
            this.nextState = ResolutionPolicy.DEAD_STATE;
            this.targetIndex = 0;
            this.targetEnd = 0;
            this.labelReady = false;
            this.minimumCutDepth = Integer.MAX_VALUE;
            this.hits = new ArrayList<>();
        }

        /**
         * Returns the non-null incoming edge of a non-root path-retaining frame.
         *
         * @return the incoming edge
         * @throws NullPointerException if called in identifier-only mode
         */
        @NotNull
        private ResolutionStep<L> incomingOrFail() {
            if (this.incoming == null) {
                throw new NullPointerException("incoming");
            }
            return this.incoming;
        }
    }

    /**
     * Holds one unfinished reachability frame.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ReachFrame {

        /**
         * Scope index.
         */
        private final int scope;

        /**
         * Automaton state.
         */
        private final int state;

        /**
         * Current shadowing tier.
         */
        private int tier;

        /**
         * Whether declarations were recorded for the current tier.
         */
        private boolean declarationsDone;

        /**
         * Current tier-label index.
         */
        private int labelIndex;

        /**
         * Current label ordinal.
         */
        private int label;

        /**
         * Current successor automaton state.
         */
        private int nextState;

        /**
         * Current target edge index.
         */
        private int targetIndex;

        /**
         * Exclusive target edge end.
         */
        private int targetEnd;

        /**
         * Whether the current label range is initialized.
         */
        private boolean labelReady;

        /**
         * Creates a frame at tier zero.
         *
         * @param scope the scope index
         * @param state the automaton state
         */
        private ReachFrame(final int scope, final int state) {
            this.scope = scope;
            this.state = state;
            this.tier = 0;
            this.declarationsDone = false;
            this.labelIndex = 0;
            this.label = 0;
            this.nextState = ResolutionPolicy.DEAD_STATE;
            this.targetIndex = 0;
            this.targetEnd = 0;
            this.labelReady = false;
        }
    }

    /**
     * Stores a declaration identity and optional persistent relative path.
     *
     * @param <L> the label enum
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Hit<L extends Enum<L>> {

        /**
         * Stable declaration index.
         */
        private final int declaration;

        /**
         * Persistent first-to-last path, absent in identifier-only mode.
         */
        @Nullable
        private final PathNode<L> path;

        /**
         * Captures one machine hit.
         *
         * @param declaration the declaration index
         * @param path the optional persistent path
         */
        private Hit(final int declaration, @Nullable final PathNode<L> path) {
            this.declaration = declaration;
            this.path = path;
        }

        /**
         * Returns the stable declaration index.
         *
         * @return the declaration index
         */
        int declaration() {
            return this.declaration;
        }

        /**
         * Materializes the retained path.
         *
         * @return an unmodifiable start-to-declaration path, empty in identifier-only or local mode
         */
        @NotNull
        @Unmodifiable
        List<ResolutionStep<L>> materializePath() {
            final List<ResolutionStep<L>> result = new ArrayList<>();
            for (PathNode<L> current = this.path; current != null; current = current.next) {
                result.add(current.step);
            }
            return List.copyOf(result);
        }
    }

    /**
     * Stores one persistent path suffix shared by memoised hits.
     *
     * @param <L> the label enum
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class PathNode<L extends Enum<L>> {

        /**
         * First step of the suffix.
         */
        @NotNull
        private final ResolutionStep<L> step;

        /**
         * Remaining suffix, or {@code null}.
         */
        @Nullable
        private final PathNode<L> next;

        /**
         * Prepends one step to a suffix.
         *
         * @param step the prepended step
         * @param next the shared remaining suffix
         */
        private PathNode(@NotNull final ResolutionStep<L> step, @Nullable final PathNode<L> next) {
            this.step = step;
            this.next = next;
        }
    }

    /**
     * Stores the first path-visibility denial of a machine run.
     *
     * @param <S> the symbol type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Denied<S extends Symbol> {

        /**
         * First denied symbol.
         */
        @NotNull
        private final S symbol;

        /**
         * First non-empty denial phrase.
         */
        @NotNull
        private final String reason;

        /**
         * Captures one denial.
         *
         * @param symbol the denied symbol
         * @param reason the non-empty reason
         */
        private Denied(@NotNull final S symbol, @NotNull final String reason) {
            this.symbol = symbol;
            this.reason = reason;
        }

        /**
         * Returns the denied symbol.
         *
         * @return the first denied symbol
         */
        @NotNull
        S symbol() {
            return this.symbol;
        }

        /**
         * Returns the denial phrase.
         *
         * @return the first non-empty reason
         */
        @NotNull
        String reason() {
            return this.reason;
        }
    }

    /**
     * Returns ordered declaration hits and the first whole-run denial.
     *
     * @param <S> the symbol type
     * @param <L> the label enum
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class SearchResult<S extends Symbol, L extends Enum<L>> {

        /**
         * Ordered declaration-distinct hits.
         */
        @NotNull
        private final List<Hit<L>> hits;

        /**
         * First denial, or {@code null}.
         */
        @Nullable
        private final Denied<S> denied;

        /**
         * Captures one completed run.
         *
         * @param hits ordered hits
         * @param denied first denial, or {@code null}
         */
        private SearchResult(@NotNull final List<Hit<L>> hits,
                @Nullable final Denied<S> denied) {
            this.hits = hits;
            this.denied = denied;
        }

        /**
         * Returns the ordered declaration-distinct hits.
         *
         * @return the immutable hit list
         */
        @NotNull
        List<Hit<L>> hits() {
            return this.hits;
        }

        /**
         * Returns the first denial.
         *
         * @return the first denial, or {@code null}
         */
        @Nullable
        Denied<S> denied() {
            return this.denied;
        }
    }

    /**
     * Identifies a discovered declaration key by exact name and normalized context.
     *
     * @param name the exact declaration name
     * @param context the normalized syntax context
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Key(@NotNull Name name, int context) {
    }
}
