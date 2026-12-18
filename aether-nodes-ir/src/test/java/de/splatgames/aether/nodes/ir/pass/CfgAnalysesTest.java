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

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.graph.Dominators;
import de.splatgames.aether.nodes.ir.graph.GraphOrder;
import de.splatgames.aether.nodes.ir.graph.Loops;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ConcurrentModificationException;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies ready-made CFG analyses, live-view checks and dependencies.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CfgAnalysesTest {

    @Test
    @DisplayName("all factory analyses expose stable names and the CFG shape set")
    void exposesNamesAndSets() {
        final Analysis<TestUnit, GraphOrder> order = CfgAnalyses.order(TestUnit::cfg);
        final Analysis<TestUnit, Dominators> dominators = CfgAnalyses.dominators(TestUnit::cfg);
        final Analysis<TestUnit, Dominators> postDominators = CfgAnalyses.postDominators(TestUnit::cfg);
        final Analysis<TestUnit, Loops> loops = CfgAnalyses.loops(TestUnit::cfg, dominators);

        assertAll(
                () -> assertThat(order.name()).isEqualTo("order"),
                () -> assertThat(dominators.name()).isEqualTo("dominators"),
                () -> assertThat(postDominators.name()).isEqualTo("post-dominators"),
                () -> assertThat(loops.name()).isEqualTo("loops"),
                () -> assertThat(order.sets()).containsExactly(AnalysisSet.CFG_SHAPE),
                () -> assertThat(dominators.sets()).containsExactly(AnalysisSet.CFG_SHAPE),
                () -> assertThat(postDominators.sets()).containsExactly(AnalysisSet.CFG_SHAPE),
                () -> assertThat(loops.sets()).containsExactly(AnalysisSet.CFG_SHAPE));
    }

    @Test
    @DisplayName("diamond analyses produce literal graph order and dominator values")
    void computesDiamondResults() {
        final TestUnit unit = TestUnit.diamond("diamond");
        final AnalysisCache<TestUnit> cache = AnalysisCache.create(TestUnit::id);
        final Analysis<TestUnit, GraphOrder> orderAnalysis = CfgAnalyses.order(TestUnit::cfg);
        final Analysis<TestUnit, Dominators> dominatorAnalysis = CfgAnalyses.dominators(TestUnit::cfg);
        final Analysis<TestUnit, Dominators> postAnalysis = CfgAnalyses.postDominators(TestUnit::cfg);
        final GraphOrder order = cache.get(orderAnalysis, unit);
        final Dominators dominators = cache.get(dominatorAnalysis, unit);
        final Dominators post = cache.get(postAnalysis, unit);

        assertAll(
                () -> assertThat(order.reversePostorder()).containsExactly(0, 2, 1, 3),
                () -> assertThat(new int[]{
                        dominators.idom(0),
                        dominators.idom(1),
                        dominators.idom(2),
                        dominators.idom(3)
                }).containsExactly(-1, 0, 0, 0),
                () -> assertThat(post.isPostDominators()).isTrue());
    }

    @Test
    @DisplayName("the loop analysis identifies one natural loop")
    void computesNaturalLoops() {
        final TestUnit unit = TestUnit.loop("loop");
        final Analysis<TestUnit, Dominators> dominators = CfgAnalyses.dominators(TestUnit::cfg);
        final Analysis<TestUnit, Loops> loops = CfgAnalyses.loops(TestUnit::cfg, dominators);
        final AnalysisCache<TestUnit> cache = AnalysisCache.create(TestUnit::id);

        final Loops result = cache.get(loops, unit);

        assertAll(
                () -> assertThat(result.loopCount()).isEqualTo(1),
                () -> assertThat(result.header(0)).isEqualTo(1),
                () -> assertThat(result.nodes(0)).containsExactly(1, 2));
    }

    @Test
    @DisplayName("dropping dominators transitively drops and recomputes loops")
    void recordsLoopDependency() {
        final AtomicInteger computations = new AtomicInteger();
        final Analysis<TestUnit, Dominators> dominators = countingDominators(computations);
        final Analysis<TestUnit, Loops> loops = CfgAnalyses.loops(TestUnit::cfg, dominators);
        final AnalysisCache<TestUnit> cache = AnalysisCache.create(TestUnit::id);
        final TestUnit unit = TestUnit.loop("loop");
        final Loops before = cache.get(loops, unit);

        cache.invalidate(unit, PreservedAnalyses.of(loops));
        final Loops cachedAfterInvalidation = cache.cached(loops, unit);
        final Loops after = cache.get(loops, unit);

        assertAll(
                () -> assertThat(cache.cached(dominators, unit)).isNotNull(),
                () -> assertThat(cachedAfterInvalidation).isNull(),
                () -> assertThat(after).isNotSameAs(before),
                () -> assertThat(computations).hasValue(2));
    }

    @Test
    @DisplayName("loops reject a post-dominator dependency")
    void rejectsPostDominatorsForLoops() {
        final Analysis<TestUnit, Dominators> post = CfgAnalyses.postDominators(TestUnit::cfg);
        final Analysis<TestUnit, Loops> loops = CfgAnalyses.loops(TestUnit::cfg, post);
        final AnalysisCache<TestUnit> cache = AnalysisCache.create(TestUnit::id);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> cache.get(loops, TestUnit.loop("loop")))
                .withMessageContaining("dominators must describe forward dominance");
    }

    @Test
    @DisplayName("a null CFG function result names the analysis")
    void rejectsNullCfg() {
        final Analysis<TestUnit, Dominators> analysis = CfgAnalyses.dominators(ignored -> null);

        assertThatIllegalStateException()
                .isThrownBy(() -> AnalysisCache.create(TestUnit::id)
                        .get(analysis, TestUnit.single("main")))
                .withMessage("the CFG function of analysis dominators returned null");
    }

    @Test
    @DisplayName("the CFG function is called exactly once per analysis computation")
    void invokesCfgFunctionOnce() {
        final AtomicInteger calls = new AtomicInteger();
        final Analysis<TestUnit, GraphOrder> analysis = CfgAnalyses.order(unit -> {
            calls.incrementAndGet();
            return unit.cfg();
        });

        AnalysisCache.create(TestUnit::id).get(analysis, TestUnit.single("main"));

        assertThat(calls).hasValue(1);
    }

    @Test
    @DisplayName("mutation observed during a graph algorithm raises ConcurrentModificationException")
    void detectsCfgMutationDuringAnalysis() {
        final TestUnit unit = TestUnit.diamond("diamond");
        final Analysis<TestUnit, GraphOrder> analysis = CfgAnalyses.order(TestUnit::cfg);
        final AnalysisCache<TestUnit> cache = AnalysisCache.create(TestUnit::id);
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation mutating = () -> {
            if (polls.incrementAndGet() == 2) {
                final BlockId added = unit.cfg().addBlock();
                unit.cfg().append(added, new PassInst.Return());
            }
            return false;
        };

        assertAll(
                () -> assertThatThrownBy(() -> cache.get(analysis, unit, mutating))
                        .isInstanceOf(ConcurrentModificationException.class)
                        .hasMessage("the CFG of analysis order changed during the analysis"),
                () -> assertThat(cache.cached(analysis, unit)).isNull());
    }

    @Test
    @DisplayName("cancellation reaches the graph algorithm after the cache entry check")
    void forwardsCancellation() {
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> polls.incrementAndGet() >= 2;
        final Analysis<TestUnit, GraphOrder> analysis = CfgAnalyses.order(TestUnit::cfg);
        final AnalysisCache<TestUnit> cache = AnalysisCache.create(TestUnit::id);

        assertAll(
                () -> assertThatThrownBy(() -> cache.get(analysis, TestUnit.diamond("diamond"), cancellation))
                        .isInstanceOf(CancelledException.class),
                () -> assertThat(polls.get()).isGreaterThanOrEqualTo(2),
                () -> assertThat(cache.cachedResults()).isZero());
    }

    @Test
    @DisplayName("an unreachable block retains the underlying minus-one dominator convention")
    void preservesUnderlyingUnreachableConvention() {
        final TestUnit unit = TestUnit.single("unreachable");
        final BlockId unreachable = unit.cfg().addBlock();
        unit.cfg().append(unreachable, new PassInst.Return());
        final Analysis<TestUnit, Dominators> analysis = CfgAnalyses.dominators(TestUnit::cfg);

        final Dominators dominators = AnalysisCache.create(TestUnit::id).get(analysis, unit);

        assertThat(dominators.idom(unreachable.index())).isEqualTo(-1);
    }

    /**
     * Creates a forward-dominator analysis with an external computation count.
     *
     * @param computations count destination
     * @return the counting structural analysis
     */
    @NotNull
    private static Analysis<TestUnit, Dominators> countingDominators(@NotNull final AtomicInteger computations) {
        return new Analysis<>() {
            /**
             * Returns the stable test name.
             *
             * @return the stable name
             */
            @NotNull
            @Override
            public String name() {
                return "dominators";
            }

            /**
             * Computes the test result.
             *
             * @param context active analysis context
             * @param unit current test unit
             * @return the computed result
             */
            @NotNull
            @Override
            public Dominators compute(@NotNull final AnalysisContext<TestUnit> context,
                    @NotNull final TestUnit unit) {
                computations.incrementAndGet();
                return Dominators.compute(unit.cfg().asGraph(), context.cancellation());
            }

            /**
             * Returns the test preservation sets.
             *
             * @return the declared sets
             */
            @NotNull
            @Override
            public Set<AnalysisSet> sets() {
                return Set.of(AnalysisSet.CFG_SHAPE);
            }
        };
    }
}
