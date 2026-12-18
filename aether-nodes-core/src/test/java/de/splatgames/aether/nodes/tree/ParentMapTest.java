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

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies identity membership, parent positions and nearest-first ancestor iteration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParentMapTest {

    @Test
    @DisplayName("root has no parent child index or ancestors")
    void exposesRootSentinels() {
        final TestTrees.Node root = TestTrees.canonical();
        final ParentMap<TestTrees.Node> parents = Traversal.over(TestTrees.SHAPE).parents(root);

        assertAll(
                () -> assertThat(parents.root()).isSameAs(root),
                () -> assertThat(parents.contains(root)).isTrue(),
                () -> assertThat(parents.parent(root)).isNull(),
                () -> assertThat(parents.indexInParent(root)).isEqualTo(-1),
                () -> assertThat(names(parents.ancestors(root))).isEmpty(),
                () -> assertThat(parents).hasToString("ParentMap[size=7]"));
    }

    @Test
    @DisplayName("parent and child index lookups preserve canonical document positions")
    void exposesParentsAndIndices() {
        final TestTrees.Node root = TestTrees.canonical();
        final ParentMap<TestTrees.Node> parents = Traversal.over(TestTrees.SHAPE).parents(root);
        final TestTrees.Node e = TestTrees.named(root, "E");
        final TestTrees.Node g = TestTrees.named(root, "G");

        assertAll(
                () -> assertThat(parents.parent(e).name()).isEqualTo("B"),
                () -> assertThat(parents.indexInParent(e)).isEqualTo(1),
                () -> assertThat(parents.parent(g).name()).isEqualTo("F"),
                () -> assertThat(parents.indexInParent(g)).isZero(),
                () -> assertThat(names(parents.ancestors(g))).containsExactly("F", "C", "A"));
    }

    @Test
    @DisplayName("ancestor iterable restarts independently and rejects removal")
    void reiteratesAncestorsWithoutMutation() {
        final TestTrees.Node root = TestTrees.canonical();
        final ParentMap<TestTrees.Node> parents = Traversal.over(TestTrees.SHAPE).parents(root);
        final Iterable<TestTrees.Node> ancestors = parents.ancestors(TestTrees.named(root, "G"));
        final Iterator<TestTrees.Node> iterator = ancestors.iterator();

        assertAll(
                () -> assertThat(iterator.next().name()).isEqualTo("F"),
                () -> assertThatThrownBy(iterator::remove).isInstanceOf(UnsupportedOperationException.class),
                () -> assertThat(names(ancestors)).containsExactly("F", "C", "A"));
    }

    @Test
    @DisplayName("foreign and equal-but-distinct nodes are absent by identity")
    void rejectsForeignIdentity() {
        final TestTrees.Node root = TestTrees.canonical();
        final ParentMap<TestTrees.Node> parents = Traversal.over(TestTrees.SHAPE).parents(root);
        final TestTrees.Node foreign = TestTrees.leaf("foreign");
        final TestTrees.Node equalToD = TestTrees.leaf("D");
        final String message = "node of type " + foreign.getClass().getName()
                + " does not belong to this parent map";
        final Iterable<TestTrees.Node> deferred = parents.ancestors(foreign);

        assertAll(
                () -> assertThat(parents.contains(foreign)).isFalse(),
                () -> assertThat(parents.contains(equalToD)).isFalse(),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> parents.parent(foreign))
                        .withMessage(message),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> parents.indexInParent(foreign))
                        .withMessage(message),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(deferred::iterator)
                        .withMessage(message));
    }

    @Test
    @DisplayName("public node arguments reject null immediately")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullArguments() {
        final ParentMap<TestTrees.Node> parents = Traversal.over(TestTrees.SHAPE).parents(TestTrees.canonical());

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> parents.contains(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> parents.parent(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> parents.indexInParent(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> parents.ancestors(null)));
    }

    /**
     * Collects actual ancestor names without constructing an expected sequence.
     *
     * @param nodes the ancestor sequence
     * @return names in actual iteration order
     */
    @NotNull
    private static List<String> names(@NotNull final Iterable<TestTrees.Node> nodes) {
        final List<String> result = new ArrayList<>();
        for (final TestTrees.Node node : nodes) {
            result.add(node.name());
        }
        return result;
    }
}
