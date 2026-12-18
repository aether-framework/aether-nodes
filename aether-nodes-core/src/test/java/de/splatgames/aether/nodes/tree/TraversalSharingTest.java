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

package de.splatgames.aether.nodes.tree;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies occurrence counting and terminating identity-reuse detection for graphs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TraversalSharingTest {

    @Test
    @DisplayName("a repeated child is visited and counted twice but detected by identity")
    void detectsRepeatedChild() {
        final TestTrees.Node child = TestTrees.leaf("X");
        final TestTrees.Node root = new TestTrees.Node("Add", List.of(child, child));
        final Traversal<TestTrees.Node> traversal = Traversal.over(TestTrees.SHAPE);

        assertAll(
                () -> assertThat(traversal.preorder(root))
                        .extracting(TestTrees.Node::name)
                        .containsExactly("Add", "X", "X"),
                () -> assertThat(traversal.size(root)).isEqualTo(3),
                () -> assertThat(traversal.firstShared(root)).isSameAs(child),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> traversal.parents(root))
                        .withMessage("node of type " + child.getClass().getName()
                                + " is reachable twice; a parent map needs a tree, not a shared graph"));
    }

    @Test
    @DisplayName("size counts every occurrence in a multi-level sharing graph")
    void countsOccurrencesInMultiLevelSharingGraph() {
        final Traversal<TestTrees.Node> traversal = Traversal.over(TestTrees.SHAPE);

        assertThat(traversal.size(TestTrees.sharingDag(10))).isEqualTo(2_047);
    }

    @Test
    @DisplayName("identity reuse detection terminates on a self cycle before following it again")
    void detectsSelfCycle() {
        final CyclicNode node = new CyclicNode();
        node.linkToSelf();
        final Traversal<CyclicNode> traversal = Traversal.over(CyclicNode::children);

        assertAll(
                () -> assertThat(traversal.firstShared(node)).isSameAs(node),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> traversal.parents(node))
                        .withMessage("node of type " + node.getClass().getName()
                                + " is reachable twice; a parent map needs a tree, not a shared graph"));
    }

    @Test
    @DisplayName("a proper tree has no shared identity and produces a complete parent map")
    void acceptsProperTree() {
        final TestTrees.Node root = TestTrees.canonical();
        final Traversal<TestTrees.Node> traversal = Traversal.over(TestTrees.SHAPE);

        assertAll(
                () -> assertThat(traversal.firstShared(root)).isNull(),
                () -> assertThat(traversal.parents(root)).hasToString("ParentMap[size=7]"));
    }

    @Test
    @DisplayName("size and height increments reject overflow before wraparound")
    void guardsTraversalCountOverflowBeforeWraparound() {
        assertAll(
                () -> assertThat(Traversal.checkedSizeIncrement(Integer.MAX_VALUE - 1))
                        .isEqualTo(Integer.MAX_VALUE),
                () -> org.assertj.core.api.Assertions.assertThatIllegalStateException()
                        .isThrownBy(() -> Traversal.checkedSizeIncrement(Integer.MAX_VALUE))
                        .withMessage("the tree has more than 2147483647 nodes; "
                                + "a shared subtree is counted once per occurrence"),
                () -> assertThat(Traversal.checkedHeightIncrement(Integer.MAX_VALUE - 1))
                        .isEqualTo(Integer.MAX_VALUE),
                () -> org.assertj.core.api.Assertions.assertThatIllegalStateException()
                        .isThrownBy(() -> Traversal.checkedHeightIncrement(Integer.MAX_VALUE))
                        .withMessage("the tree height exceeds 2147483647"));
    }

    /**
     * Provides a minimal mutable fixture solely for constructing a self cycle.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CyclicNode {

        /**
         * Starts empty and is replaced once with the self edge.
         */
        @NotNull
        private List<CyclicNode> children = List.of();

        /**
         * Creates an initially leaf-shaped fixture.
         */
        private CyclicNode() {
        }

        /**
         * Installs the one deliberate self edge.
         */
        private void linkToSelf() {
            this.children = List.of(this);
        }

        /**
         * Returns the current self-cycle fixture children.
         *
         * @return the immutable child list
         */
        @NotNull
        private List<CyclicNode> children() {
            return this.children;
        }
    }
}
