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

import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies forward immediate dominators, tree queries and bounded refinement.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DominatorsTest {

    @Test
    @DisplayName("immediate dominators match all reference graph fixtures")
    void computesLiteralFixtureDominators() {
        assertAll(
                () -> assertThat(idoms(Dominators.compute(irreducible())))
                        .containsExactly(-1, 0, 0, 0, 0),
                () -> assertThat(idoms(Dominators.compute(nested())))
                        .containsExactly(-1, 0, 1, 2, 1),
                () -> assertThat(idoms(Dominators.compute(entrySelfEdge())))
                        .containsExactly(-1, 0),
                () -> assertThat(idoms(Dominators.compute(diamond())))
                        .containsExactly(-1, 0, 0, 0),
                () -> assertThat(idoms(Dominators.compute(unreachable())))
                        .containsExactly(-1, 0, -1),
                () -> assertThat(idoms(Dominators.compute(exitless())))
                        .containsExactly(-1, 0, 1));
    }

    @Test
    @DisplayName("dominator tree exposes ascending children and exact depths")
    void exposesTreeChildrenAndDepths() {
        final Dominators dominators = Dominators.compute(nested());

        assertAll(
                () -> assertThat(dominators.children(0)).containsExactly(1),
                () -> assertThat(dominators.children(1)).containsExactly(2, 4),
                () -> assertThat(dominators.children(2)).containsExactly(3),
                () -> assertThat(dominators.children(3)).isEmpty(),
                () -> assertThat(depths(dominators)).containsExactly(0, 1, 2, 3, 2));
    }

    @Test
    @DisplayName("dominance is reflexive and follows the literal nested-loop tree")
    void answersDominanceQueries() {
        final Dominators dominators = Dominators.compute(nested());

        assertAll(
                () -> assertThat(dominators.dominates(0, 0)).isTrue(),
                () -> assertThat(dominators.dominates(0, 1)).isTrue(),
                () -> assertThat(dominators.dominates(0, 2)).isTrue(),
                () -> assertThat(dominators.dominates(0, 3)).isTrue(),
                () -> assertThat(dominators.dominates(0, 4)).isTrue(),
                () -> assertThat(dominators.dominates(1, 3)).isTrue(),
                () -> assertThat(dominators.dominates(2, 3)).isTrue(),
                () -> assertThat(dominators.dominates(2, 4)).isFalse(),
                () -> assertThat(dominators.strictlyDominates(2, 2)).isFalse(),
                () -> assertThat(dominators.strictlyDominates(2, 3)).isTrue());
    }

    @Test
    @DisplayName("nearest common dominator lifts nodes iteratively")
    void findsNearestCommonDominators() {
        final Dominators dominators = Dominators.compute(nested());

        assertAll(
                () -> assertThat(dominators.nearestCommonDominator(3, 4)).isEqualTo(1),
                () -> assertThat(dominators.nearestCommonDominator(2, 4)).isEqualTo(1),
                () -> assertThat(dominators.nearestCommonDominator(3, 3)).isEqualTo(3),
                () -> assertThat(dominators.nearestCommonDominator(0, 4)).isZero());
    }

    @Test
    @DisplayName("unreachable nodes preserve every documented sentinel")
    void representsUnreachableNodes() {
        final Dominators dominators = Dominators.compute(unreachable());

        assertAll(
                () -> assertThat(dominators.nodeCount()).isEqualTo(3),
                () -> assertThat(dominators.root()).isZero(),
                () -> assertThat(dominators.isPostDominators()).isFalse(),
                () -> assertThat(dominators.idom(2)).isEqualTo(-1),
                () -> assertThat(dominators.isReachable(2)).isFalse(),
                () -> assertThat(dominators.depth(2)).isEqualTo(-1),
                () -> assertThat(dominators.children(2)).isEmpty(),
                () -> assertThat(dominators.dominates(0, 2)).isFalse(),
                () -> assertThat(dominators.dominates(2, 0)).isFalse(),
                () -> assertThat(dominators.nearestCommonDominator(1, 2)).isEqualTo(-1));
    }

    @Test
    @DisplayName("every node query rejects both bounds")
    void rejectsInvalidNodeIndices() {
        final Dominators dominators = Dominators.compute(nested());

        assertAll(
                () -> assertThatThrownBy(() -> dominators.isReachable(-1))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> dominators.idom(5))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> dominators.dominates(-1, 0))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> dominators.dominates(0, 5))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> dominators.strictlyDominates(5, 0))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> dominators.strictlyDominates(-1, -1))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> dominators.strictlyDominates(5, 5))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> dominators.nearestCommonDominator(0, 5))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> dominators.children(-1))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> dominators.depth(5))
                        .isInstanceOf(IndexOutOfBoundsException.class));
    }

    @Test
    @DisplayName("degree-sum mismatch is rejected before refinement")
    void rejectsDegreeMismatch() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Dominators.compute(new DegreeMismatchGraph()))
                .withMessage("the graph reports 1 successor edges but 0 predecessor edges");
    }

    @Test
    @DisplayName("changing predecessor rows hit the convergence cap")
    void capsNonConvergingMutation() {
        assertThatIllegalStateException()
                .isThrownBy(() -> Dominators.compute(new OscillatingGraph()))
                .withMessage("the dominator computation did not converge; the graph changed during the computation");
    }

    @Test
    @DisplayName("cancellation requested before or during computation propagates")
    void observesCancellation() {
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation afterSeveralPolls = () -> polls.incrementAndGet() >= 4;

        assertAll(
                () -> assertThatThrownBy(() -> Dominators.compute(nested(), () -> true))
                        .isInstanceOf(CancelledException.class),
                () -> assertThatThrownBy(() -> Dominators.compute(nested(), afterSeveralPolls))
                        .isInstanceOf(CancelledException.class));
    }

    @Test
    @DisplayName("results and hashes are structural while summaries are bounded")
    void comparesStructurally() {
        final Dominators first = Dominators.compute(nested());
        final Dominators second = Dominators.compute(nested());
        final Dominators post = Dominators.computePost(nested());

        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()),
                () -> assertThat(first).isNotEqualTo(post),
                () -> assertThat(first).hasToString("Dominators[nodeCount=5, root=0, post=false]"));
    }

    @Test
    @DisplayName("structural equality distinguishes predecessor relations with different frontiers")
    void distinguishesPredecessorRelationsWithDifferentFrontiers() {
        final Dominators diamond = Dominators.compute(DirectedGraph.of(4, 0, new int[][]{{1, 2}, {3}, {3}, {}}));
        final Dominators fanOut = Dominators.compute(DirectedGraph.of(4, 0, new int[][]{{1, 2, 3}, {}, {}, {}}));

        assertAll(
                () -> assertThat(idoms(diamond)).containsExactly(-1, 0, 0, 0),
                () -> assertThat(idoms(fanOut)).containsExactly(-1, 0, 0, 0),
                () -> assertThat(diamond.frontier(1)).containsExactly(3),
                () -> assertThat(fanOut.frontier(1)).isEmpty(),
                () -> assertThat(diamond).isNotEqualTo(fanOut));
    }

    @Test
    @DisplayName("a degree-consistent inconsistent predecessor relation reports an absent immediate dominator")
    void rejectsInconsistentPredecessorRelationWithoutAnImmediateDominator() {
        assertThatIllegalStateException()
                .isThrownBy(() -> Dominators.compute(new InconsistentPredecessorGraph()))
                .withMessage("reachable node 1 has no immediate dominator");
    }

    @Test
    @DisplayName("returned children are fresh copies")
    void copiesReturnedChildren() {
        final Dominators dominators = Dominators.compute(nested());
        final int[] children = dominators.children(1);

        children[0] = 99;

        assertThat(dominators.children(1)).containsExactly(2, 4);
    }

    @Test
    @DisplayName("public compute arguments reject null")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullArguments() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> Dominators.compute(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> Dominators.compute(nested(), null)),
                () -> assertThatNullPointerException().isThrownBy(() -> Dominators.computePost(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> Dominators.computePost(nested(), null)));
    }

    /**
     * Reads the complete immediate-dominator relation without deriving an expectation.
     *
     * @param dominators the result to inspect
     * @return immediate dominators by node
     */
    @NotNull
    static int[] idoms(@NotNull final Dominators dominators) {
        final int[] result = new int[dominators.nodeCount()];
        for (int node = 0; node < result.length; node++) {
            result[node] = dominators.idom(node);
        }
        return result;
    }

    /**
     * Reads all tree depths without deriving an expectation.
     *
     * @param dominators the result to inspect
     * @return depths by node
     */
    @NotNull
    private static int[] depths(@NotNull final Dominators dominators) {
        final int[] result = new int[dominators.nodeCount()];
        for (int node = 0; node < result.length; node++) {
            result[node] = dominators.depth(node);
        }
        return result;
    }

    /**
     * Builds the irreducible reference fixture.
     *
     * @return the fixture graph
     */
    @NotNull
    static DirectedGraph irreducible() {
        return DirectedGraph.of(5, 0, new int[][]{{1, 2}, {3}, {4}, {4}, {3}});
    }

    /**
     * Builds the nested-loop reference fixture.
     *
     * @return the fixture graph
     */
    @NotNull
    static DirectedGraph nested() {
        return DirectedGraph.of(5, 0, new int[][]{{1}, {2, 4}, {3}, {2, 1}, {}});
    }

    /**
     * Builds the entry-self-edge reference fixture.
     *
     * @return the fixture graph
     */
    @NotNull
    static DirectedGraph entrySelfEdge() {
        return DirectedGraph.of(2, 0, new int[][]{{0, 1}, {}});
    }

    /**
     * Builds the diamond reference fixture.
     *
     * @return the fixture graph
     */
    @NotNull
    static DirectedGraph diamond() {
        return DirectedGraph.of(4, 0, new int[][]{{1, 2}, {3}, {3}, {}});
    }

    /**
     * Builds the unreachable-node reference fixture.
     *
     * @return the fixture graph
     */
    @NotNull
    static DirectedGraph unreachable() {
        return DirectedGraph.of(3, 0, new int[][]{{1}, {}, {1}});
    }

    /**
     * Builds the exitless reference fixture.
     *
     * @return the fixture graph
     */
    @NotNull
    static DirectedGraph exitless() {
        return DirectedGraph.of(3, 0, new int[][]{{1}, {2}, {1}});
    }

    /**
     * Reports matching edge totals while making node zero its own predecessor instead of node one's predecessor.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class InconsistentPredecessorGraph implements DirectedGraph {

        /**
         * Returns the two-node test range.
         *
         * @return two
         */
        @Override
        public int nodeCount() {
            return 2;
        }

        /**
         * Returns node zero as the entry.
         *
         * @return zero
         */
        @Override
        public int entry() {
            return 0;
        }

        /**
         * Reports one outgoing edge from node zero.
         *
         * @param node the source node
         * @return one for node zero and zero for node one
         */
        @Override
        public int successorCount(final int node) {
            Objects.checkIndex(node, 2);
            return node == 0 ? 1 : 0;
        }

        /**
         * Returns node one as the sole successor of node zero.
         *
         * @param node the source node
         * @param index the row index
         * @return node one
         * @throws IndexOutOfBoundsException if the node or row index is invalid
         */
        @Override
        public int successor(final int node, final int index) {
            if (node != 0 || index != 0) {
                throw new IndexOutOfBoundsException();
            }
            return 1;
        }

        /**
         * Places the sole nominal predecessor on the entry rather than on its successor.
         *
         * @param node the target node
         * @return one for node zero and zero for node one
         */
        @Override
        public int predecessorCount(final int node) {
            Objects.checkIndex(node, 2);
            return node == 0 ? 1 : 0;
        }

        /**
         * Returns node zero as the entry's inconsistent nominal predecessor.
         *
         * @param node the target node
         * @param index the row index
         * @return node zero
         * @throws IndexOutOfBoundsException if the node or row index is invalid
         */
        @Override
        public int predecessor(final int node, final int index) {
            if (node != 0 || index != 0) {
                throw new IndexOutOfBoundsException();
            }
            return 0;
        }
    }

    /**
     * Supplies inconsistent degree sums for validation testing.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class DegreeMismatchGraph implements DirectedGraph {

        /**
         * Returns the two-node test range.
         *
         * @return two
         */
        @Override
        public int nodeCount() {
            return 2;
        }

        /**
         * Returns node zero as the entry.
         *
         * @return zero
         */
        @Override
        public int entry() {
            return 0;
        }

        /**
         * Reports one outgoing edge from node zero.
         *
         * @param node the source node
         * @return one for node zero and zero for node one
         */
        @Override
        public int successorCount(final int node) {
            Objects.checkIndex(node, 2);
            return node == 0 ? 1 : 0;
        }

        /**
         * Returns the sole edge target.
         *
         * @param node the source node
         * @param index the row index
         * @return node one
         */
        @Override
        public int successor(final int node, final int index) {
            if (node != 0 || index != 0) {
                throw new IndexOutOfBoundsException();
            }
            return 1;
        }

        /**
         * Omits the sole predecessor deliberately.
         *
         * @param node the target node
         * @return zero
         */
        @Override
        public int predecessorCount(final int node) {
            Objects.checkIndex(node, 2);
            return 0;
        }

        /**
         * Rejects every predecessor lookup because all counts are zero.
         *
         * @param node the target node
         * @param index the row index
         * @return no value
         * @throws IndexOutOfBoundsException always
         */
        @Override
        public int predecessor(final int node, final int index) {
            throw new IndexOutOfBoundsException();
        }
    }

    /**
     * Reports one successor equal to the exclusive node bound.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class InvalidSuccessorGraph implements DirectedGraph {

        /**
         * Returns the two-node test range.
         *
         * @return two
         */
        @Override
        public int nodeCount() {
            return 2;
        }

        /**
         * Returns node zero as the entry.
         *
         * @return zero
         */
        @Override
        public int entry() {
            return 0;
        }

        /**
         * Reports one edge from node zero.
         *
         * @param node the source node
         * @return one for node zero and zero for node one
         */
        @Override
        public int successorCount(final int node) {
            Objects.checkIndex(node, 2);
            return node == 0 ? 1 : 0;
        }

        /**
         * Returns the invalid exclusive-bound target.
         *
         * @param node the source node
         * @param index the row index
         * @return two
         */
        @Override
        public int successor(final int node, final int index) {
            if (node != 0 || index != 0) {
                throw new IndexOutOfBoundsException();
            }
            return 2;
        }

        /**
         * Reports one nominal predecessor for node one.
         *
         * @param node the target node
         * @return one for node one and zero for node zero
         */
        @Override
        public int predecessorCount(final int node) {
            Objects.checkIndex(node, 2);
            return node == 1 ? 1 : 0;
        }

        /**
         * Returns node zero as the nominal predecessor of node one.
         *
         * @param node the target node
         * @param index the row index
         * @return zero
         */
        @Override
        public int predecessor(final int node, final int index) {
            if (node != 1 || index != 0) {
                throw new IndexOutOfBoundsException();
            }
            return 0;
        }
    }

    /**
     * Alternates one join's predecessor row so refinement never stabilizes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class OscillatingGraph implements DirectedGraph {

        /**
         * Counts completed reads of the oscillating two-entry row.
         */
        private int phase;

        /**
         * Returns the four-node test range.
         *
         * @return four
         */
        @Override
        public int nodeCount() {
            return 4;
        }

        /**
         * Returns node zero as the entry.
         *
         * @return zero
         */
        @Override
        public int entry() {
            return 0;
        }

        /**
         * Reports the fixed diamond successor degrees.
         *
         * @param node the source node
         * @return the outgoing degree
         */
        @Override
        public int successorCount(final int node) {
            Objects.checkIndex(node, 4);
            return switch (node) {
                case 0 -> 2;
                case 1, 2 -> 1;
                default -> 0;
            };
        }

        /**
         * Returns the fixed diamond successor relation.
         *
         * @param node the source node
         * @param index the row index
         * @return the edge target
         */
        @Override
        public int successor(final int node, final int index) {
            return switch (node) {
                case 0 -> index == 0 ? 1 : index == 1 ? 2 : throwIndex();
                case 1, 2 -> index == 0 ? 3 : throwIndex();
                default -> throwIndex();
            };
        }

        /**
         * Reports degree sums consistent with the successor relation.
         *
         * @param node the target node
         * @return the incoming degree
         */
        @Override
        public int predecessorCount(final int node) {
            Objects.checkIndex(node, 4);
            return switch (node) {
                case 1, 2 -> 1;
                case 3 -> 2;
                default -> 0;
            };
        }

        /**
         * Alternates the join row between two copies of node one and two copies of node two.
         *
         * @param node the target node
         * @param index the row index
         * @return the current predecessor
         */
        @Override
        public int predecessor(final int node, final int index) {
            if ((node == 1 || node == 2) && index == 0) {
                return 0;
            }
            if (node != 3 || index < 0 || index > 1) {
                throw new IndexOutOfBoundsException();
            }
            final int result = this.phase % 2 == 0 ? 1 : 2;
            if (index == 1) {
                this.phase++;
            }
            return result;
        }

        /**
         * Supplies an expression-compatible invalid-index failure.
         *
         * @return no value
         * @throws IndexOutOfBoundsException always
         */
        private static int throwIndex() {
            throw new IndexOutOfBoundsException();
        }
    }
}
