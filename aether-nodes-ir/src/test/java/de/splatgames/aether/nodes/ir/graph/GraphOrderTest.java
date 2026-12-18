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
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies iterative depth-first orders, reachability and retreating-edge queries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GraphOrderTest {

    @Test
    @DisplayName("postorders match all reference graph fixtures")
    void computesLiteralFixtureOrders() {
        assertAll(
                () -> assertThat(GraphOrder.of(irreducible()).postorder())
                        .containsExactly(4, 3, 1, 2, 0),
                () -> assertThat(GraphOrder.of(nested()).postorder())
                        .containsExactly(3, 2, 4, 1, 0),
                () -> assertThat(GraphOrder.of(entrySelfEdge()).postorder())
                        .containsExactly(1, 0),
                () -> assertThat(GraphOrder.of(diamond()).postorder())
                        .containsExactly(3, 1, 2, 0),
                () -> assertThat(GraphOrder.of(unreachable()).postorder())
                        .containsExactly(1, 0),
                () -> assertThat(GraphOrder.of(exitless()).postorder())
                        .containsExactly(2, 1, 0));
    }

    @Test
    @DisplayName("reverse postorder is the exact reverse with entry first")
    void reversesPostorder() {
        final GraphOrder order = GraphOrder.of(nested());

        assertAll(
                () -> assertThat(order.reversePostorder()).containsExactly(0, 1, 4, 2, 3),
                () -> assertThat(order.reversePostorder()[0]).isZero(),
                () -> assertThat(new int[]{
                        order.rpoIndex(0),
                        order.rpoIndex(1),
                        order.rpoIndex(2),
                        order.rpoIndex(3),
                        order.rpoIndex(4)
                }).containsExactly(0, 1, 3, 4, 2));
    }

    @Test
    @DisplayName("unreachable nodes have no order index")
    void representsReachability() {
        final GraphOrder order = GraphOrder.of(unreachable());

        assertAll(
                () -> assertThat(order.nodeCount()).isEqualTo(3),
                () -> assertThat(order.reachableCount()).isEqualTo(2),
                () -> assertThat(order.isReachable(0)).isTrue(),
                () -> assertThat(order.isReachable(1)).isTrue(),
                () -> assertThat(order.isReachable(2)).isFalse(),
                () -> assertThat(order.rpoIndex(2)).isEqualTo(-1));
    }

    @Test
    @DisplayName("returned order arrays are fresh copies")
    void copiesReturnedOrders() {
        final GraphOrder order = GraphOrder.of(nested());
        final int[] postorder = order.postorder();
        final int[] reversePostorder = order.reversePostorder();

        postorder[0] = 99;
        reversePostorder[0] = 99;

        assertAll(
                () -> assertThat(order.postorder()).containsExactly(3, 2, 4, 1, 0),
                () -> assertThat(order.reversePostorder()).containsExactly(0, 1, 4, 2, 3));
    }

    @Test
    @DisplayName("retreating queries handle back edges self edges and unreachable endpoints")
    void identifiesRetreatingPairs() {
        final GraphOrder nestedOrder = GraphOrder.of(nested());
        final GraphOrder irreducibleOrder = GraphOrder.of(irreducible());
        final GraphOrder selfOrder = GraphOrder.of(entrySelfEdge());
        final GraphOrder unreachableOrder = GraphOrder.of(unreachable());

        assertAll(
                () -> assertThat(nestedOrder.isRetreating(3, 1)).isTrue(),
                () -> assertThat(nestedOrder.isRetreating(3, 2)).isTrue(),
                () -> assertThat(irreducibleOrder.isRetreating(4, 3)).isTrue(),
                () -> assertThat(nestedOrder.isRetreating(1, 2)).isFalse(),
                () -> assertThat(selfOrder.isRetreating(0, 0)).isTrue(),
                () -> assertThat(unreachableOrder.isRetreating(2, 1)).isFalse(),
                () -> assertThat(unreachableOrder.isRetreating(1, 2)).isFalse());
    }

    @Test
    @DisplayName("retreating and index queries reject nodes outside the graph")
    void rejectsInvalidNodeIndices() {
        final GraphOrder order = GraphOrder.of(nested());

        assertAll(
                () -> assertThatThrownBy(() -> order.rpoIndex(-1))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> order.isReachable(5))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> order.isRetreating(-1, 0))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> order.isRetreating(0, 5))
                        .isInstanceOf(IndexOutOfBoundsException.class));
    }

    @Test
    @DisplayName("cancellation requested before or during validation aborts traversal")
    void observesCancellation() {
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation afterFirstPoll = () -> polls.incrementAndGet() >= 2;

        assertAll(
                () -> assertThatThrownBy(() -> GraphOrder.of(nested(), () -> true))
                        .isInstanceOf(CancelledException.class),
                () -> assertThatThrownBy(() -> GraphOrder.of(nested(), afterFirstPoll))
                        .isInstanceOf(CancelledException.class),
                () -> assertThat(GraphOrder.of(nested(), Cancellation.NONE).reachableCount()).isEqualTo(5));
    }

    @Test
    @DisplayName("results compare structurally and summaries stay bounded")
    void comparesStructurally() {
        final GraphOrder first = GraphOrder.of(nested());
        final GraphOrder second = GraphOrder.of(nested());
        final GraphOrder other = GraphOrder.of(diamond());

        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()),
                () -> assertThat(first).isNotEqualTo(other),
                () -> assertThat(first).hasToString("GraphOrder[nodeCount=5, reachable=5]"));
    }

    @Test
    @DisplayName("public factory arguments reject null")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullArguments() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> GraphOrder.of(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> GraphOrder.of(nested(), null)));
    }

    /**
     * Builds the irreducible reference fixture.
     *
     * @return the fixture graph
     */
    @NotNull
    private static DirectedGraph irreducible() {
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
    private static DirectedGraph entrySelfEdge() {
        return DirectedGraph.of(2, 0, new int[][]{{0, 1}, {}});
    }

    /**
     * Builds the diamond reference fixture.
     *
     * @return the fixture graph
     */
    @NotNull
    private static DirectedGraph diamond() {
        return DirectedGraph.of(4, 0, new int[][]{{1, 2}, {3}, {3}, {}});
    }

    /**
     * Builds the unreachable-node reference fixture.
     *
     * @return the fixture graph
     */
    @NotNull
    private static DirectedGraph unreachable() {
        return DirectedGraph.of(3, 0, new int[][]{{1}, {}, {1}});
    }

    /**
     * Builds the exitless reference fixture.
     *
     * @return the fixture graph
     */
    @NotNull
    private static DirectedGraph exitless() {
        return DirectedGraph.of(3, 0, new int[][]{{1}, {2}, {1}});
    }
}
