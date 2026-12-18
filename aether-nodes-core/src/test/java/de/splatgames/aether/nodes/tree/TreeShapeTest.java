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
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies ordered child projection and shape-contract failure messages.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TreeShapeTest {

    @Test
    @DisplayName("a lambda shape exposes canonical children in document order")
    void exposesChildrenInOrder() {
        final TestTrees.Node root = TestTrees.canonical();

        assertThat(TestTrees.SHAPE.children(root)).extracting(TestTrees.Node::name).containsExactly("B", "C");
        assertThat(TestTrees.SHAPE.children(TestTrees.named(root, "D"))).isEmpty();
    }

    @Test
    @DisplayName("a null child list names the shape and node classes")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullChildList() {
        final TreeShape<TestTrees.Node> shape = new NullListShape();
        final TestTrees.Node root = TestTrees.leaf("root");

        assertThatNullPointerException()
                .isThrownBy(() -> Traversal.over(shape).preorder(root).iterator().next())
                .withMessage("shape " + shape.getClass().getName()
                        + " returned null children for a node of type " + root.getClass().getName());
    }

    @Test
    @DisplayName("a null child names its index and parent class when taken")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullChildElement() {
        final TestTrees.Node root = TestTrees.leaf("root");
        final TreeShape<TestTrees.Node> shape = new NullElementShape();
        final var iterator = Traversal.over(shape).preorder(root).iterator();
        iterator.next();
        iterator.next();
        iterator.next();

        assertThatNullPointerException()
                .isThrownBy(iterator::next)
                .withMessage("shape " + shape.getClass().getName()
                        + " returned a null child at index 2 of a node of type " + root.getClass().getName());
    }

    /**
     * Violates the child-list non-null contract for message testing.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NullListShape implements TreeShape<TestTrees.Node> {

        /**
         * Deliberately returns null.
         *
         * @param node the ignored node
         * @return {@code null}
         */
        @Nullable
        @Override
        public List<TestTrees.Node> children(@NotNull final TestTrees.Node node) {
            return null;
        }
    }

    /**
     * Places null at the third child position for lazy validation testing.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NullElementShape implements TreeShape<TestTrees.Node> {

        /**
         * Returns three leaves and a null third element only for the root.
         *
         * @param node the current node
         * @return the deliberately malformed root list or an empty leaf list
         */
        @NotNull
        @Override
        public List<TestTrees.Node> children(@NotNull final TestTrees.Node node) {
            if (!node.name().equals("root")) {
                return List.of();
            }
            final List<TestTrees.Node> children = new ArrayList<>();
            children.add(TestTrees.leaf("A"));
            children.add(TestTrees.leaf("B"));
            children.add(null);
            return children;
        }
    }
}
