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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies virtual-exit construction and post-dominance semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PostDominatorsTest {

    @Test
    @DisplayName("immediate post-dominators match all reference graph fixtures")
    void computesLiteralFixturePostDominators() {
        assertAll(
                () -> assertThat(DominatorsTest.idoms(Dominators.computePost(DominatorsTest.irreducible())))
                        .containsExactly(4, 3, 4, 4, 5, -1),
                () -> assertThat(DominatorsTest.idoms(Dominators.computePost(DominatorsTest.nested())))
                        .containsExactly(1, 4, 3, 1, 5, -1),
                () -> assertThat(DominatorsTest.idoms(Dominators.computePost(DominatorsTest.entrySelfEdge())))
                        .containsExactly(1, 2, -1),
                () -> assertThat(DominatorsTest.idoms(Dominators.computePost(DominatorsTest.diamond())))
                        .containsExactly(3, 3, 3, 4, -1),
                () -> assertThat(DominatorsTest.idoms(Dominators.computePost(DominatorsTest.unreachable())))
                        .containsExactly(1, 3, -1, -1),
                () -> assertThat(DominatorsTest.idoms(Dominators.computePost(DominatorsTest.exitless())))
                        .containsExactly(1, 2, 3, -1));
    }

    @Test
    @DisplayName("post-dominator index space adds and roots at the virtual exit")
    void exposesVirtualExitIndexSpace() {
        final Dominators dominators = Dominators.computePost(DominatorsTest.nested());

        assertAll(
                () -> assertThat(dominators.nodeCount()).isEqualTo(6),
                () -> assertThat(dominators.root()).isEqualTo(5),
                () -> assertThat(dominators.isPostDominators()).isTrue(),
                () -> assertThat(dominators.isReachable(5)).isTrue(),
                () -> assertThat(dominators.idom(5)).isEqualTo(-1),
                () -> assertThat(dominators.dominates(5, 0)).isTrue(),
                () -> assertThat(dominators).hasToString("Dominators[nodeCount=6, root=5, post=true]"));
    }

    @Test
    @DisplayName("exitless cycles receive deterministic virtual-exit coverage")
    void coversExitlessCyclesDeterministically() {
        final Dominators first = Dominators.computePost(DominatorsTest.exitless());
        final Dominators second = Dominators.computePost(DominatorsTest.exitless());

        assertAll(
                () -> assertThat(first.isReachable(0)).isTrue(),
                () -> assertThat(first.isReachable(1)).isTrue(),
                () -> assertThat(first.isReachable(2)).isTrue(),
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()));
    }

    @Test
    @DisplayName("forward-unreachable nodes remain uncovered by reverse traversal")
    void leavesForwardUnreachableNodesUncovered() {
        final Dominators dominators = Dominators.computePost(DominatorsTest.unreachable());

        assertAll(
                () -> assertThat(dominators.isReachable(2)).isFalse(),
                () -> assertThat(dominators.idom(2)).isEqualTo(-1),
                () -> assertThat(dominators.depth(2)).isEqualTo(-1),
                () -> assertThat(dominators.dominates(3, 2)).isFalse());
    }

    @Test
    @DisplayName("dominance queries on a post result mean post-dominance")
    void answersPostDominanceQueries() {
        final Dominators dominators = Dominators.computePost(DominatorsTest.nested());

        assertAll(
                () -> assertThat(dominators.dominates(4, 0)).isTrue(),
                () -> assertThat(dominators.dominates(4, 1)).isTrue(),
                () -> assertThat(dominators.dominates(4, 2)).isTrue(),
                () -> assertThat(dominators.dominates(4, 3)).isTrue(),
                () -> assertThat(dominators.dominates(4, 4)).isTrue(),
                () -> assertThat(dominators.dominates(1, 0)).isTrue(),
                () -> assertThat(dominators.dominates(1, 3)).isTrue(),
                () -> assertThat(dominators.dominates(1, 4)).isFalse());
    }

    @Test
    @DisplayName("a single entry exit is attached directly to the virtual exit")
    void handlesEntryAsOnlyExit() {
        final Dominators dominators = Dominators.computePost(DirectedGraph.of(1, 0, new int[][]{{}}));

        assertAll(
                () -> assertThat(DominatorsTest.idoms(dominators)).containsExactly(1, -1),
                () -> assertThat(dominators.dominates(1, 0)).isTrue(),
                () -> assertThat(dominators.depth(0)).isEqualTo(1));
    }

    @Test
    @DisplayName("virtual-exit selection uses the highest forward reverse-postorder nodes")
    void selectsHighestForwardReversePostorderNodesForMultipleExitlessRegions() {
        final DirectedGraph graph = DirectedGraph.of(
                6,
                0,
                new int[][]{{1, 2}, {3}, {4}, {1}, {5}, {4}});

        assertThat(DominatorsTest.idoms(Dominators.computePost(graph))).containsExactly(6, 3, 4, 6, 5, 6, -1);
    }

    @Test
    @DisplayName("cancellation during virtual-exit coverage propagates")
    void observesCancellationDuringVirtualExitCoverage() {
        final int nodeCount = 20_000;
        final int[][] rows = new int[nodeCount][];
        for (int node = 0; node < nodeCount; node++) {
            rows[node] = new int[]{(node + 1) % nodeCount};
        }
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> polls.incrementAndGet() >= 60;
        final DirectedGraph graph = DirectedGraph.of(nodeCount, 0, rows);

        assertThatThrownBy(() -> Dominators.computePost(graph, cancellation))
                .isInstanceOf(CancelledException.class);
        assertThat(polls.get()).isEqualTo(60);
    }
}
