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

package de.splatgames.aether.nodes.ir.graph;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies natural-loop bodies, nesting and irreducible retreating edges.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LoopsTest {

    @Test
    @DisplayName("nested fixture exposes literal loop forest and node depths")
    void computesNestedLoopForest() {
        final DirectedGraph graph = DominatorsTest.nested();
        final Loops loops = Loops.compute(graph, Dominators.compute(graph));

        assertAll(
                () -> assertThat(loops.nodeCount()).isEqualTo(5),
                () -> assertThat(loops.loopCount()).isEqualTo(2),
                () -> assertThat(loops.header(0)).isEqualTo(1),
                () -> assertThat(loops.header(1)).isEqualTo(2),
                () -> assertThat(loops.parent(0)).isEqualTo(-1),
                () -> assertThat(loops.parent(1)).isZero(),
                () -> assertThat(loops.nodes(0)).containsExactly(1, 2, 3),
                () -> assertThat(loops.nodes(1)).containsExactly(2, 3),
                () -> assertThat(innermost(loops)).containsExactly(-1, 0, 1, 1, -1),
                () -> assertThat(depths(loops)).containsExactly(0, 1, 2, 2, 0),
                () -> assertThat(loops.isReducible()).isTrue(),
                () -> assertThat(loops.irreducibleEdges()).isEmpty());
    }

    @Test
    @DisplayName("entry self edge forms a one-node natural loop")
    void formsEntrySelfLoop() {
        final DirectedGraph graph = DominatorsTest.entrySelfEdge();
        final Loops loops = Loops.compute(graph, Dominators.compute(graph));

        assertAll(
                () -> assertThat(loops.loopCount()).isEqualTo(1),
                () -> assertThat(loops.header(0)).isZero(),
                () -> assertThat(loops.nodes(0)).containsExactly(0),
                () -> assertThat(loops.innermostLoop(0)).isZero(),
                () -> assertThat(loops.depth(0)).isEqualTo(1),
                () -> assertThat(loops.isReducible()).isTrue());
    }

    @Test
    @DisplayName("irreducible fixture has no natural loop and one packed edge")
    void identifiesIrreducibleFixture() {
        final DirectedGraph graph = DominatorsTest.irreducible();
        final Loops loops = Loops.compute(graph, Dominators.compute(graph));

        assertAll(
                () -> assertThat(loops.loopCount()).isZero(),
                () -> assertThat(loops.isReducible()).isFalse(),
                () -> assertThat(loops.irreducibleEdges()).containsExactly(17_179_869_187L));
    }

    @Test
    @DisplayName("irreducible edge arrays are fresh copies")
    void copiesIrreducibleEdges() {
        final DirectedGraph graph = DominatorsTest.irreducible();
        final Loops loops = Loops.compute(graph, Dominators.compute(graph));
        final long[] edges = loops.irreducibleEdges();

        edges[0] = 0L;

        assertThat(loops.irreducibleEdges()).containsExactly(17_179_869_187L);
    }

    @Test
    @DisplayName("permuting successors preserves irreducibility but may change reported edges")
    void preservesVerdictAcrossSuccessorPermutation() {
        final DirectedGraph graph = DirectedGraph.of(5, 0, new int[][]{{2, 1}, {3}, {4}, {4}, {3}});
        final Loops loops = Loops.compute(graph, Dominators.compute(graph));

        assertAll(
                () -> assertThat(loops.isReducible()).isFalse(),
                () -> assertThat(loops.irreducibleEdges()).isNotEmpty());
    }

    @Test
    @DisplayName("multiple back edges to one header merge into one loop")
    void mergesBodiesByHeader() {
        final DirectedGraph graph = DirectedGraph.of(4, 0, new int[][]{{1}, {2, 3}, {1}, {1}});
        final Loops loops = Loops.compute(graph, Dominators.compute(graph));

        assertAll(
                () -> assertThat(loops.loopCount()).isEqualTo(1),
                () -> assertThat(loops.header(0)).isEqualTo(1),
                () -> assertThat(loops.nodes(0)).containsExactly(1, 2, 3));
    }

    @Test
    @DisplayName("equal-size disjoint loops remain top-level siblings")
    void keepsDisjointLoopsTopLevel() {
        final DirectedGraph graph = DirectedGraph.of(5, 0, new int[][]{{1, 3}, {2}, {1}, {4}, {3}});
        final Loops loops = Loops.compute(graph, Dominators.compute(graph));

        assertAll(
                () -> assertThat(loops.loopCount()).isEqualTo(2),
                () -> assertThat(loops.nodes(0)).containsExactly(1, 2),
                () -> assertThat(loops.nodes(1)).containsExactly(3, 4),
                () -> assertThat(loops.parent(0)).isEqualTo(-1),
                () -> assertThat(loops.parent(1)).isEqualTo(-1));
    }

    @Test
    @DisplayName("three nested headers form a strict parent chain")
    void computesThreeLevelNesting() {
        final DirectedGraph graph = DirectedGraph.of(
                5,
                0,
                new int[][]{{1}, {2}, {3}, {3, 2, 1, 4}, {}});
        final Loops loops = Loops.compute(graph, Dominators.compute(graph));

        assertAll(
                () -> assertThat(new int[]{loops.header(0), loops.header(1), loops.header(2)})
                        .containsExactly(1, 2, 3),
                () -> assertThat(new int[]{loops.parent(0), loops.parent(1), loops.parent(2)})
                        .containsExactly(-1, 0, 1),
                () -> assertThat(loops.depth(3)).isEqualTo(3),
                () -> assertThat(loops.innermostLoop(3)).isEqualTo(2));
    }

    @Test
    @DisplayName("cycle unreachable from entry contributes no natural loop")
    void ignoresUnreachableCycle() {
        final DirectedGraph graph = DirectedGraph.of(4, 0, new int[][]{{1}, {}, {3}, {2}});
        final Loops loops = Loops.compute(graph, Dominators.compute(graph));

        assertAll(
                () -> assertThat(loops.loopCount()).isZero(),
                () -> assertThat(loops.innermostLoop(2)).isEqualTo(-1),
                () -> assertThat(loops.depth(3)).isZero());
    }

    @Test
    @DisplayName("degree-sum mismatch is rejected before loop discovery")
    void rejectsDegreeMismatch() {
        final DirectedGraph valid = DirectedGraph.of(2, 0, new int[][]{{1}, {}});
        final Dominators dominators = Dominators.compute(valid);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> Loops.compute(new DominatorsTest.DegreeMismatchGraph(), dominators))
                .withMessage("the graph reports 1 successor edges but 0 predecessor edges");
    }

    @Test
    @DisplayName("post-dominator and graph dimension mismatches are rejected")
    void rejectsMismatchedDominators() {
        final DirectedGraph nested = DominatorsTest.nested();
        final Dominators forward = Dominators.compute(nested);
        final DirectedGraph smaller = DominatorsTest.diamond();
        final DirectedGraph otherEntry = DirectedGraph.of(
                5,
                1,
                new int[][]{{1}, {2, 4}, {3}, {2, 1}, {}});

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Loops.compute(nested, Dominators.computePost(nested)))
                        .withMessage("dominators must describe forward dominance"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Loops.compute(smaller, forward))
                        .withMessage("dominator nodeCount 5 does not match graph nodeCount 4"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Loops.compute(otherEntry, forward))
                        .withMessage("dominator root 0 does not match graph entry 1"));
    }

    @Test
    @DisplayName("loop and node queries reject bounds and copy arrays")
    void checksIndicesAndCopiesArrays() {
        final DirectedGraph graph = DominatorsTest.nested();
        final Loops loops = Loops.compute(graph, Dominators.compute(graph));
        final int[] nodes = loops.nodes(0);
        final long[] edges = loops.irreducibleEdges();

        nodes[0] = 99;

        assertAll(
                () -> assertThat(loops.nodes(0)).containsExactly(1, 2, 3),
                () -> assertThat(edges).isEmpty(),
                () -> assertThatThrownBy(() -> loops.header(-1))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> loops.parent(2))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> loops.nodes(2))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> loops.innermostLoop(-1))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> loops.depth(5))
                        .isInstanceOf(IndexOutOfBoundsException.class));
    }

    @Test
    @DisplayName("cancellation and null arguments propagate before analysis")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void validatesOperationArguments() {
        final DirectedGraph graph = DominatorsTest.nested();
        final Dominators dominators = Dominators.compute(graph);

        assertAll(
                () -> assertThatThrownBy(() -> Loops.compute(graph, dominators, () -> true))
                        .isInstanceOf(CancelledException.class),
                () -> assertThatNullPointerException().isThrownBy(() -> Loops.compute(null, dominators)),
                () -> assertThatNullPointerException().isThrownBy(() -> Loops.compute(graph, null)),
                () -> assertThatNullPointerException().isThrownBy(() -> Loops.compute(graph, dominators, null)),
                () -> assertThat(Loops.compute(graph, dominators, Cancellation.NONE).loopCount()).isEqualTo(2));
    }

    @Test
    @DisplayName("results compare structurally and summaries stay bounded")
    void comparesStructurally() {
        final DirectedGraph graph = DominatorsTest.nested();
        final Dominators dominators = Dominators.compute(graph);
        final Loops first = Loops.compute(graph, dominators);
        final Loops second = Loops.compute(graph, dominators);
        final DirectedGraph otherGraph = DominatorsTest.diamond();
        final Loops other = Loops.compute(otherGraph, Dominators.compute(otherGraph));

        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()),
                () -> assertThat(first).isNotEqualTo(other),
                () -> assertThat(first).hasToString("Loops[nodeCount=5, loopCount=2, reducible=true]"));
    }

    /**
     * Reads every innermost-loop value without deriving an expectation.
     *
     * @param loops the result to inspect
     * @return innermost-loop indices by node
     */
    @NotNull
    private static int[] innermost(@NotNull final Loops loops) {
        final int[] result = new int[loops.nodeCount()];
        for (int node = 0; node < result.length; node++) {
            result[node] = loops.innermostLoop(node);
        }
        return result;
    }

    /**
     * Reads every loop-depth value without deriving an expectation.
     *
     * @param loops the result to inspect
     * @return loop depths by node
     */
    @NotNull
    private static int[] depths(@NotNull final Loops loops) {
        final int[] result = new int[loops.nodeCount()];
        for (int node = 0; node < result.length; node++) {
            result[node] = loops.depth(node);
        }
        return result;
    }
}
