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

import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.graph.Dominators;
import de.splatgames.aether.nodes.ir.graph.GraphOrder;
import de.splatgames.aether.nodes.ir.graph.Loops;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ConcurrentModificationException;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/**
 * Creates ready-made identity-keyed analyses over a unit's mutable control-flow graph.
 *
 * <p>Each factory returns a new analysis instance and therefore a distinct cache key. Languages normally keep every
 * chosen instance in a {@code static final} field.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=analysisDeclaration :
 * static final Analysis<DemoFunction, Dominators> DOMINATORS =
 *         CfgAnalyses.dominators(DemoFunction::cfg);
 * }
 * <!-- @formatter:on -->
 *
 * <p>Two calls to {@link #dominators(Function)} produce two analyses and two cache entries even when supplied the same
 * function.
 *
 * <p>The CFG function is called exactly once per computation and must return a stable, non-null CFG for the unit.
 * Every algorithm receives the active cancellation token. A CFG version change during an algorithm call raises
 * {@link ConcurrentModificationException}; no result is cached.
 *
 * <h2>Performance</h2>
 * For {@code V = Cfg.blockCapacity()} and {@code E} edges, order takes {@code O(V + E)} time, forward dominators take
 * {@code O(V^2)} worst-case construction time with constant-time dominance tests, post-dominators take up to
 * {@code O(V * (V + E))}, and loops take {@code O(L * (V + E))} for {@code L} loops plus their forward-dominator
 * dependency. The block capacity includes removed block indexes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AnalysisSet#CFG_SHAPE
 */
public final class CfgAnalyses {

    /**
     * Shared immutable property declaration for every graph-shape analysis.
     */
    @NotNull
    private static final Set<AnalysisSet> CFG_SETS = Set.of(AnalysisSet.CFG_SHAPE);

    /**
     * Prevents construction of the static factory container.
     */
    private CfgAnalyses() {
    }

    /**
     * Creates a graph-order analysis named {@code order}.
     *
     * @param <U> unit type
     * @param cfgOf stable mapping from a unit to its CFG
     * @return a new identity-keyed analysis
     * @throws NullPointerException if {@code cfgOf} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static <U> Analysis<U, GraphOrder> order(@NotNull final Function<? super U, ? extends Cfg<?>> cfgOf) {
        return new OrderAnalysis<>(Objects.requireNonNull(cfgOf, "cfgOf"));
    }

    /**
     * Creates a forward-dominator analysis named {@code dominators}.
     *
     * @param <U> unit type
     * @param cfgOf stable mapping from a unit to its CFG
     * @return a new identity-keyed analysis
     * @throws NullPointerException if {@code cfgOf} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static <U> Analysis<U, Dominators> dominators(@NotNull final Function<? super U, ? extends Cfg<?>> cfgOf) {
        return new DominatorsAnalysis<>(Objects.requireNonNull(cfgOf, "cfgOf"));
    }

    /**
     * Creates a post-dominator analysis named {@code post-dominators}.
     *
     * @param <U> unit type
     * @param cfgOf stable mapping from a unit to its CFG
     * @return a new identity-keyed analysis
     * @throws NullPointerException if {@code cfgOf} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static <U> Analysis<U, Dominators> postDominators(
            @NotNull final Function<? super U, ? extends Cfg<?>> cfgOf) {
        return new PostDominatorsAnalysis<>(Objects.requireNonNull(cfgOf, "cfgOf"));
    }

    /**
     * Creates a natural-loop analysis named {@code loops} with a recorded forward-dominator dependency.
     *
     * <p>The supplied dominator analysis must describe forward dominance. Supplying an analysis returned by
     * {@link #postDominators(Function)} causes the underlying loop algorithm to reject the result.
     *
     * @param <U> unit type
     * @param cfgOf stable mapping from a unit to its CFG
     * @param dominators the forward-dominator analysis to read through the context
     * @return a new identity-keyed analysis
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static <U> Analysis<U, Loops> loops(@NotNull final Function<? super U, ? extends Cfg<?>> cfgOf,
            @NotNull final Analysis<U, Dominators> dominators) {
        return new LoopsAnalysis<>(
                Objects.requireNonNull(cfgOf, "cfgOf"),
                Objects.requireNonNull(dominators, "dominators"));
    }

    /**
     * Requires a non-null CFG from one user mapping.
     *
     * @param <U> unit type
     * @param cfgOf mapping to invoke exactly once
     * @param unit unit being analysed
     * @param analysis analysis name for a contract failure
     * @return the non-null CFG
     * @throws IllegalStateException if the mapping returns {@code null}
     */
    @NotNull
    private static <U> Cfg<?> requireCfg(@NotNull final Function<? super U, ? extends Cfg<?>> cfgOf,
            @NotNull final U unit,
            @NotNull final String analysis) {
        final Cfg<?> cfg = cfgOf.apply(unit);
        if (cfg == null) {
            throw new IllegalStateException("the CFG function of analysis " + analysis + " returned null");
        }
        return cfg;
    }

    /**
     * Rejects mutation observed around one live-view graph algorithm.
     *
     * @param cfg the inspected CFG
     * @param version version captured before the algorithm
     * @param analysis analysis name for the failure
     * @throws ConcurrentModificationException if the CFG version changed
     */
    private static void requireUnchanged(@NotNull final Cfg<?> cfg,
            final long version,
            @NotNull final String analysis) {
        if (cfg.version() != version) {
            throw new ConcurrentModificationException(
                    "the CFG of analysis " + analysis + " changed during the analysis");
        }
    }

    /**
     * Computes reverse postorder and postorder for one CFG.
     *
     * @param <U> unit type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class OrderAnalysis<U> implements Analysis<U, GraphOrder> {

        /**
         * Stable unit-to-CFG mapping.
         */
        @NotNull
        private final Function<? super U, ? extends Cfg<?>> cfgOf;

        /**
         * Creates one identity-keyed order analysis.
         *
         * @param cfgOf stable unit-to-CFG mapping
         */
        private OrderAnalysis(@NotNull final Function<? super U, ? extends Cfg<?>> cfgOf) {
            this.cfgOf = cfgOf;
        }

        /**
         * Returns the instrumentation and diagnostic name.
         *
         * @return {@code order}
         */
        @NotNull
        @Override
        public String name() {
            return "order";
        }

        /**
         * Computes graph order while guarding the CFG live view.
         *
         * @param context active analysis context
         * @param unit unit to inspect
         * @return the structural graph order
         */
        @NotNull
        @Override
        public GraphOrder compute(@NotNull final AnalysisContext<U> context,
                @NotNull final U unit) {
            final Cfg<?> cfg = requireCfg(this.cfgOf, unit, this.name());
            final long version = cfg.version();
            final GraphOrder result = GraphOrder.of(cfg.asGraph(), context.cancellation());
            requireUnchanged(cfg, version, this.name());
            return result;
        }

        /**
         * Declares that only CFG shape determines graph order.
         *
         * @return the shared singleton set
         */
        @NotNull
        @Unmodifiable
        @Override
        public Set<AnalysisSet> sets() {
            return CFG_SETS;
        }
    }

    /**
     * Computes forward dominators for one CFG.
     *
     * @param <U> unit type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class DominatorsAnalysis<U> implements Analysis<U, Dominators> {

        /**
         * Stable unit-to-CFG mapping.
         */
        @NotNull
        private final Function<? super U, ? extends Cfg<?>> cfgOf;

        /**
         * Creates one identity-keyed dominator analysis.
         *
         * @param cfgOf stable unit-to-CFG mapping
         */
        private DominatorsAnalysis(@NotNull final Function<? super U, ? extends Cfg<?>> cfgOf) {
            this.cfgOf = cfgOf;
        }

        /**
         * Returns the instrumentation and diagnostic name.
         *
         * @return {@code dominators}
         */
        @NotNull
        @Override
        public String name() {
            return "dominators";
        }

        /**
         * Computes forward dominators while guarding the CFG live view.
         *
         * @param context active analysis context
         * @param unit unit to inspect
         * @return the structural forward-dominator result
         */
        @NotNull
        @Override
        public Dominators compute(@NotNull final AnalysisContext<U> context,
                @NotNull final U unit) {
            final Cfg<?> cfg = requireCfg(this.cfgOf, unit, this.name());
            final long version = cfg.version();
            final Dominators result = Dominators.compute(cfg.asGraph(), context.cancellation());
            requireUnchanged(cfg, version, this.name());
            return result;
        }

        /**
         * Declares that only CFG shape determines forward dominators.
         *
         * @return the shared singleton set
         */
        @NotNull
        @Unmodifiable
        @Override
        public Set<AnalysisSet> sets() {
            return CFG_SETS;
        }
    }

    /**
     * Computes post-dominators for one CFG.
     *
     * @param <U> unit type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class PostDominatorsAnalysis<U> implements Analysis<U, Dominators> {

        /**
         * Stable unit-to-CFG mapping.
         */
        @NotNull
        private final Function<? super U, ? extends Cfg<?>> cfgOf;

        /**
         * Creates one identity-keyed post-dominator analysis.
         *
         * @param cfgOf stable unit-to-CFG mapping
         */
        private PostDominatorsAnalysis(@NotNull final Function<? super U, ? extends Cfg<?>> cfgOf) {
            this.cfgOf = cfgOf;
        }

        /**
         * Returns the instrumentation and diagnostic name.
         *
         * @return {@code post-dominators}
         */
        @NotNull
        @Override
        public String name() {
            return "post-dominators";
        }

        /**
         * Computes post-dominators while guarding the CFG live view.
         *
         * @param context active analysis context
         * @param unit unit to inspect
         * @return the structural post-dominator result
         */
        @NotNull
        @Override
        public Dominators compute(@NotNull final AnalysisContext<U> context,
                @NotNull final U unit) {
            final Cfg<?> cfg = requireCfg(this.cfgOf, unit, this.name());
            final long version = cfg.version();
            final Dominators result = Dominators.computePost(cfg.asGraph(), context.cancellation());
            requireUnchanged(cfg, version, this.name());
            return result;
        }

        /**
         * Declares that only CFG shape determines post-dominators.
         *
         * @return the shared singleton set
         */
        @NotNull
        @Unmodifiable
        @Override
        public Set<AnalysisSet> sets() {
            return CFG_SETS;
        }
    }

    /**
     * Computes natural loops after reading forward dominators through the context.
     *
     * @param <U> unit type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class LoopsAnalysis<U> implements Analysis<U, Loops> {

        /**
         * Stable unit-to-CFG mapping.
         */
        @NotNull
        private final Function<? super U, ? extends Cfg<?>> cfgOf;

        /**
         * Identity-keyed forward-dominator dependency.
         */
        @NotNull
        private final Analysis<U, Dominators> dominators;

        /**
         * Creates one identity-keyed loop analysis.
         *
         * @param cfgOf stable unit-to-CFG mapping
         * @param dominators forward-dominator dependency
         */
        private LoopsAnalysis(@NotNull final Function<? super U, ? extends Cfg<?>> cfgOf,
                @NotNull final Analysis<U, Dominators> dominators) {
            this.cfgOf = cfgOf;
            this.dominators = dominators;
        }

        /**
         * Returns the instrumentation and diagnostic name.
         *
         * @return {@code loops}
         */
        @NotNull
        @Override
        public String name() {
            return "loops";
        }

        /**
         * Computes natural loops from a recorded forward-dominator dependency.
         *
         * @param context active analysis context
         * @param unit unit to inspect
         * @return the structural loop forest
         */
        @NotNull
        @Override
        public Loops compute(@NotNull final AnalysisContext<U> context,
                @NotNull final U unit) {
            final Cfg<?> cfg = requireCfg(this.cfgOf, unit, this.name());
            final Dominators currentDominators = context.get(this.dominators, unit);
            final long version = cfg.version();
            final Loops result = Loops.compute(cfg.asGraph(), currentDominators, context.cancellation());
            requireUnchanged(cfg, version, this.name());
            return result;
        }

        /**
         * Declares that only CFG shape determines natural loops.
         *
         * @return the shared singleton set
         */
        @NotNull
        @Unmodifiable
        @Override
        public Set<AnalysisSet> sets() {
            return CFG_SETS;
        }
    }
}
