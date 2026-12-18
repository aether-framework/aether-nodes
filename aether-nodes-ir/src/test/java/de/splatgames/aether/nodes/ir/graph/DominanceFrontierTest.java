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

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies ascending dominance frontiers, root handling and cancellable lazy publication.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DominanceFrontierTest {

    @Test
    @DisplayName("frontiers match all reference graph fixtures")
    void computesLiteralFixtureFrontiers() {
        assertAll(
                () -> assertThat(frontiers(Dominators.compute(DominatorsTest.irreducible())))
                        .isDeepEqualTo(new int[][]{{}, {3}, {4}, {4}, {3}}),
                () -> assertThat(frontiers(Dominators.compute(DominatorsTest.nested())))
                        .isDeepEqualTo(new int[][]{{}, {1}, {1, 2}, {1, 2}, {}}),
                () -> assertThat(frontiers(Dominators.compute(DominatorsTest.entrySelfEdge())))
                        .isDeepEqualTo(new int[][]{{0}, {}}),
                () -> assertThat(frontiers(Dominators.compute(DominatorsTest.diamond())))
                        .isDeepEqualTo(new int[][]{{}, {3}, {3}, {}}),
                () -> assertThat(frontiers(Dominators.compute(DominatorsTest.unreachable())))
                        .isDeepEqualTo(new int[][]{{}, {}, {}}),
                () -> assertThat(frontiers(Dominators.compute(DominatorsTest.exitless())))
                        .isDeepEqualTo(new int[][]{{}, {1}, {1}}));
    }

    @Test
    @DisplayName("entry self edge places the root in its own frontier")
    void includesRootForEntrySelfEdge() {
        final Dominators dominators = Dominators.compute(DominatorsTest.entrySelfEdge());

        assertThat(dominators.frontier(0)).containsExactly(0);
    }

    @Test
    @DisplayName("diamond branches share one join frontier")
    void computesDiamondJoin() {
        final Dominators dominators = Dominators.compute(DominatorsTest.diamond());

        assertAll(
                () -> assertThat(dominators.frontier(0)).isEmpty(),
                () -> assertThat(dominators.frontier(1)).containsExactly(3),
                () -> assertThat(dominators.frontier(2)).containsExactly(3),
                () -> assertThat(dominators.frontier(3)).isEmpty());
    }

    @Test
    @DisplayName("single predecessors and parallel edges create no spurious frontier")
    void ignoresNonJoiningPredecessorShapes() {
        final Dominators chain = Dominators.compute(
                DirectedGraph.of(3, 0, new int[][]{{1}, {2}, {}}));
        final Dominators parallel = Dominators.compute(
                DirectedGraph.of(2, 0, new int[][]{{1, 1}, {}}));

        assertAll(
                () -> assertThat(frontiers(chain)).isDeepEqualTo(new int[][]{{}, {}, {}}),
                () -> assertThat(frontiers(parallel)).isDeepEqualTo(new int[][]{{}, {}}));
    }

    @Test
    @DisplayName("parallel paths keep frontier rows ascending and deduplicated")
    void deduplicatesJoinEntries() {
        final DirectedGraph graph = DirectedGraph.of(4, 0, new int[][]{{1, 2}, {3, 3}, {3}, {}});
        final Dominators dominators = Dominators.compute(graph);

        assertAll(
                () -> assertThat(dominators.frontier(1)).containsExactly(3),
                () -> assertThat(dominators.frontier(2)).containsExactly(3));
    }

    @Test
    @DisplayName("lazy and explicit frontier construction return equal fresh arrays")
    void precomputesIdempotentlyAndCopiesRows() {
        final Dominators lazy = Dominators.compute(DominatorsTest.nested());
        final int[] before = lazy.frontier(3);
        final Dominators eager = Dominators.compute(DominatorsTest.nested());

        eager.precomputeFrontiers(Cancellation.NONE);
        eager.precomputeFrontiers(Cancellation.NONE);
        final int[] after = eager.frontier(3);
        before[0] = 99;
        after[0] = 99;

        assertAll(
                () -> assertThat(eager.frontier(3)).containsExactly(1, 2),
                () -> assertThat(lazy.frontier(3)).containsExactly(1, 2));
    }

    @Test
    @DisplayName("a completed frontier cache ignores later cancellation on repeated construction")
    void ignoresCancellationAfterFrontiersAreCached() {
        final Dominators dominators = Dominators.compute(DominatorsTest.nested());

        dominators.precomputeFrontiers(Cancellation.NONE);

        assertThatCode(() -> dominators.precomputeFrontiers(() -> true)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("cancelled frontier construction publishes nothing and can be retried")
    void leavesCacheEmptyAfterCancellation() {
        final Dominators dominators = Dominators.compute(wideJoin(5_000));
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> polls.incrementAndGet() >= 2;

        assertThatThrownBy(() -> dominators.precomputeFrontiers(cancellation))
                .isInstanceOf(CancelledException.class);
        dominators.precomputeFrontiers(Cancellation.NONE);

        assertAll(
                () -> assertThat(dominators.frontier(1)).containsExactly(5_001),
                () -> assertThat(dominators.frontier(5_000)).containsExactly(5_001));
    }

    @Test
    @DisplayName("post-dominance frontier exposes diamond control dependence")
    void computesPostDominanceFrontier() {
        final Dominators dominators = Dominators.computePost(DominatorsTest.diamond());

        assertThat(frontiers(dominators)).isDeepEqualTo(new int[][]{{}, {0}, {0}, {}, {}});
    }

    @Test
    @DisplayName("frontier arguments reject invalid nodes and null cancellation")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsInvalidArguments() {
        final Dominators dominators = Dominators.compute(DominatorsTest.nested());

        assertAll(
                () -> assertThatThrownBy(() -> dominators.frontier(-1))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> dominators.frontier(5))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> dominators.precomputeFrontiers(null))
                        .withMessage("cancellation"));
    }

    /**
     * Reads every frontier row without deriving an expectation.
     *
     * @param dominators the result to inspect
     * @return frontier rows by node
     */
    @NotNull
    private static int[][] frontiers(@NotNull final Dominators dominators) {
        final int[][] result = new int[dominators.nodeCount()][];
        for (int node = 0; node < result.length; node++) {
            result[node] = dominators.frontier(node);
        }
        return result;
    }

    /**
     * Builds a wide acyclic join whose frontier walk exceeds one polling interval.
     *
     * @param branchCount the number of independent branch nodes
     * @return the generated graph
     */
    @NotNull
    private static DirectedGraph wideJoin(final int branchCount) {
        final int join = branchCount + 1;
        final int[][] successors = new int[join + 1][];
        successors[0] = new int[branchCount];
        for (int branch = 1; branch <= branchCount; branch++) {
            successors[0][branch - 1] = branch;
            successors[branch] = new int[]{join};
        }
        successors[join] = new int[0];
        return DirectedGraph.of(successors.length, 0, successors);
    }
}
