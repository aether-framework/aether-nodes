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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable adjacency construction, multiplicity and validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DirectedGraphTest {

    @Test
    @DisplayName("factory copies caller-owned adjacency rows")
    void copiesRows() {
        final int[][] successors = {{1}, {}};
        final DirectedGraph graph = DirectedGraph.of(2, 0, successors);

        successors[0][0] = 0;
        successors[1] = new int[]{1};

        assertAll(
                () -> assertThat(graph.successor(0, 0)).isEqualTo(1),
                () -> assertThat(graph.successorCount(1)).isZero(),
                () -> assertThat(graph.predecessor(1, 0)).isZero());
    }

    @Test
    @DisplayName("predecessors follow source and successor scan order")
    void ordersPredecessorsBySuccessorScan() {
        final DirectedGraph graph = DirectedGraph.of(3, 0, new int[][]{{1, 2}, {2}, {2}});

        assertAll(
                () -> assertThat(graph.predecessorCount(2)).isEqualTo(3),
                () -> assertThat(graph.predecessor(2, 0)).isZero(),
                () -> assertThat(graph.predecessor(2, 1)).isEqualTo(1),
                () -> assertThat(graph.predecessor(2, 2)).isEqualTo(2));
    }

    @Test
    @DisplayName("parallel edges retain multiplicity in both directions")
    void preservesParallelEdges() {
        final DirectedGraph graph = DirectedGraph.of(2, 0, new int[][]{{1, 1}, {}});

        assertAll(
                () -> assertThat(graph.successorCount(0)).isEqualTo(2),
                () -> assertThat(graph.predecessorCount(1)).isEqualTo(2),
                () -> assertThat(graph.predecessor(1, 0)).isZero(),
                () -> assertThat(graph.predecessor(1, 1)).isZero());
    }

    @Test
    @DisplayName("factory rejects invalid dimensions with stable messages")
    void rejectsInvalidDimensions() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> DirectedGraph.of(0, 0, new int[0][]))
                        .withMessage("nodeCount must be at least 1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> DirectedGraph.of(1, 1, new int[][]{{}}))
                        .withMessage("entry 1 is outside [0, 1)"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> DirectedGraph.of(1, -1, new int[][]{{}}))
                        .withMessage("entry -1 is outside [0, 1)"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> DirectedGraph.of(2, 0, new int[][]{{}}))
                        .withMessage("successors has length 1 but nodeCount is 2"));
    }

    @Test
    @DisplayName("factory rejects invalid targets with source-oriented messages")
    void rejectsInvalidTargets() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> DirectedGraph.of(1, 0, new int[][]{{-1}}))
                        .withMessage("successor -1 of node 0 is outside [0, 1)"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> DirectedGraph.of(1, 0, new int[][]{{1}}))
                        .withMessage("successor 1 of node 0 is outside [0, 1)"));
    }

    @Test
    @DisplayName("factory rejects null outer and row arrays with their positions")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullArrays() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> DirectedGraph.of(1, 0, null))
                        .withMessage("successors"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> DirectedGraph.of(1, 0, new int[][]{null}))
                        .withMessage("successors[0]"));
    }

    @Test
    @DisplayName("adjacency access checks node and row indices")
    void checksAccessIndices() {
        final DirectedGraph graph = DirectedGraph.of(2, 0, new int[][]{{1}, {}});

        assertAll(
                () -> assertThatThrownBy(() -> graph.successorCount(-1))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> graph.successor(0, 1))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> graph.predecessorCount(2))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> graph.predecessor(1, -1))
                        .isInstanceOf(IndexOutOfBoundsException.class));
    }

    @Test
    @DisplayName("graph summary is bounded and equality remains identity")
    void retainsIdentityEqualityAndBoundedSummary() {
        final DirectedGraph first = DirectedGraph.of(2, 0, new int[][]{{1}, {}});
        final DirectedGraph second = DirectedGraph.of(2, 0, new int[][]{{1}, {}});

        assertAll(
                () -> assertThat(first).isNotEqualTo(second),
                () -> assertThat(first).hasToString("DirectedGraph[nodeCount=2, entry=0, edgeCount=1]"));
    }
}
