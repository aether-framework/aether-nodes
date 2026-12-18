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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies postorder reduction, child-result lists and null-result diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TreeFoldTest {

    @Test
    @DisplayName("fold renders the canonical structure from child results in order")
    void foldsCanonicalTree() {
        final String result = Traversal.over(TestTrees.SHAPE).fold(TestTrees.canonical(), (node, children) ->
                children.isEmpty() ? node.name() : node.name() + "(" + String.join(",", children) + ")");

        assertThat(result).isEqualTo("A(B(D,E),C(F(G)))");
    }

    @Test
    @DisplayName("a leaf receives one empty unmodifiable child-result list")
    void suppliesUnmodifiableLeafResults() {
        final AtomicBoolean called = new AtomicBoolean();

        final Integer result = Traversal.over(TestTrees.SHAPE).fold(TestTrees.leaf("leaf"), (node, children) -> {
            called.set(true);
            assertThat(children).isEmpty();
            assertThatThrownBy(() -> children.add(1)).isInstanceOf(UnsupportedOperationException.class);
            return 1;
        });

        assertAll(
                () -> assertThat(result).isEqualTo(1),
                () -> assertThat(called).isTrue());
    }

    @Test
    @DisplayName("a null result names the node preorder index and class")
    void rejectsNullResult() {
        final TestTrees.Node root = TestTrees.canonical();

        assertThatNullPointerException()
                .isThrownBy(() -> Traversal.over(TestTrees.SHAPE).fold(
                        root, (node, children) -> node.name().equals("E") ? null : node.name()))
                .withMessage("fold returned null for the node at preorder index 3 of type "
                        + TestTrees.Node.class.getName());
    }

    @Test
    @DisplayName("fold rejects null root and function")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullArguments() {
        final Traversal<TestTrees.Node> traversal = Traversal.over(TestTrees.SHAPE);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> traversal.fold(null, (node, children) -> node)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> traversal.fold(TestTrees.leaf("root"), null)));
    }
}
