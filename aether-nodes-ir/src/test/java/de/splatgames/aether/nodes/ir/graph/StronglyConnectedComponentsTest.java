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
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies complete iterative component partitioning and reverse-topological numbering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StronglyConnectedComponentsTest {

    @Test
    @DisplayName("component assignments match all reference graph fixtures")
    void computesLiteralFixtureComponents() {
        assertAll(
                () -> assertThat(assignments(StronglyConnectedComponents.compute(DominatorsTest.irreducible())))
                        .containsExactly(3, 1, 2, 0, 0),
                () -> assertThat(assignments(StronglyConnectedComponents.compute(DominatorsTest.nested())))
                        .containsExactly(2, 1, 1, 1, 0),
                () -> assertThat(assignments(StronglyConnectedComponents.compute(DominatorsTest.entrySelfEdge())))
                        .containsExactly(1, 0),
                () -> assertThat(assignments(StronglyConnectedComponents.compute(DominatorsTest.diamond())))
                        .containsExactly(3, 1, 2, 0),
                () -> assertThat(assignments(StronglyConnectedComponents.compute(DominatorsTest.unreachable())))
                        .containsExactly(1, 0, 2),
                () -> assertThat(assignments(StronglyConnectedComponents.compute(DominatorsTest.exitless())))
                        .containsExactly(1, 0, 0));
    }

    @Test
    @DisplayName("members are ascending and returned as fresh arrays")
    void exposesAscendingMembers() {
        final StronglyConnectedComponents components =
                StronglyConnectedComponents.compute(DominatorsTest.nested());
        final int[] members = components.members(1);

        members[0] = 99;

        assertAll(
                () -> assertThat(components.nodeCount()).isEqualTo(5),
                () -> assertThat(components.componentCount()).isEqualTo(3),
                () -> assertThat(components.members(0)).containsExactly(4),
                () -> assertThat(components.members(1)).containsExactly(1, 2, 3),
                () -> assertThat(components.members(2)).containsExactly(0));
    }

    @Test
    @DisplayName("component indices decrease along every condensation edge")
    void numbersComponentsInReverseTopologicalOrder() {
        final StronglyConnectedComponents components =
                StronglyConnectedComponents.compute(DominatorsTest.nested());

        assertThat(components.componentOf(0))
                .isGreaterThan(components.componentOf(1));
        assertThat(components.componentOf(1))
                .isGreaterThan(components.componentOf(4));
    }

    @Test
    @DisplayName("triviality distinguishes plain singleton self loop and multi-node cycle")
    void classifiesTrivialComponents() {
        final StronglyConnectedComponents plain = StronglyConnectedComponents.compute(
                DirectedGraph.of(1, 0, new int[][]{{}}));
        final StronglyConnectedComponents self = StronglyConnectedComponents.compute(
                DirectedGraph.of(1, 0, new int[][]{{0}}));
        final StronglyConnectedComponents cycle = StronglyConnectedComponents.compute(DominatorsTest.exitless());

        assertAll(
                () -> assertThat(plain.isTrivial(0)).isTrue(),
                () -> assertThat(self.isTrivial(0)).isFalse(),
                () -> assertThat(cycle.isTrivial(cycle.componentOf(1))).isFalse());
    }

    @Test
    @DisplayName("unreachable nodes and cycles are included in the partition")
    void coversUnreachableNodes() {
        final DirectedGraph graph = DirectedGraph.of(4, 0, new int[][]{{1}, {}, {3}, {2}});
        final StronglyConnectedComponents components = StronglyConnectedComponents.compute(graph);

        assertAll(
                () -> assertThat(components.componentOf(2)).isEqualTo(2),
                () -> assertThat(components.componentOf(3)).isEqualTo(2),
                () -> assertThat(components.members(2)).containsExactly(2, 3),
                () -> assertThat(components.isTrivial(2)).isFalse());
    }

    @Test
    @DisplayName("node and component queries reject both bounds")
    void rejectsInvalidIndices() {
        final StronglyConnectedComponents components =
                StronglyConnectedComponents.compute(DominatorsTest.nested());

        assertAll(
                () -> assertThatThrownBy(() -> components.componentOf(-1))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> components.componentOf(5))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> components.members(-1))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> components.isTrivial(3))
                        .isInstanceOf(IndexOutOfBoundsException.class));
    }

    @Test
    @DisplayName("cancellation and null arguments propagate before traversal")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void validatesOperationArguments() {
        assertAll(
                () -> assertThatThrownBy(() -> StronglyConnectedComponents.compute(
                        DominatorsTest.nested(), () -> true))
                        .isInstanceOf(CancelledException.class),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> StronglyConnectedComponents.compute(null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> StronglyConnectedComponents.compute(DominatorsTest.nested(), null)),
                () -> assertThat(StronglyConnectedComponents.compute(
                        DominatorsTest.nested(), Cancellation.NONE).componentCount()).isEqualTo(3));
    }

    @Test
    @DisplayName("results compare structurally and summaries stay bounded")
    void comparesStructurally() {
        final StronglyConnectedComponents first =
                StronglyConnectedComponents.compute(DominatorsTest.nested());
        final StronglyConnectedComponents second =
                StronglyConnectedComponents.compute(DominatorsTest.nested());
        final StronglyConnectedComponents other =
                StronglyConnectedComponents.compute(DominatorsTest.diamond());

        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()),
                () -> assertThat(first).isNotEqualTo(other),
                () -> assertThat(first)
                        .hasToString("StronglyConnectedComponents[nodeCount=5, componentCount=3]"));
    }

    /**
     * Reads every node assignment without deriving an expectation.
     *
     * @param components the result to inspect
     * @return component indices by node
     */
    @NotNull
    private static int[] assignments(@NotNull final StronglyConnectedComponents components) {
        final int[] result = new int[components.nodeCount()];
        for (int node = 0; node < result.length; node++) {
            result[node] = components.componentOf(node);
        }
        return result;
    }
}
