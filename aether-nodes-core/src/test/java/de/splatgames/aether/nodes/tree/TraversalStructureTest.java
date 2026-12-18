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

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies iterative structural equality short-circuiting and hash recurrence literals.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TraversalStructureTest {

    @Test
    @DisplayName("a shallow root mismatch performs one predicate call and no child lookup")
    void shortCircuitsBeforeChildren() {
        final AtomicInteger shallowCalls = new AtomicInteger();
        final AtomicInteger childCalls = new AtomicInteger();
        final TreeShape<TestTrees.Node> shape = node -> {
            childCalls.incrementAndGet();
            return node.children();
        };
        final Traversal<TestTrees.Node> traversal = Traversal.over(shape);

        final boolean equal = traversal.structurallyEqual(
                TestTrees.leaf("A"), TestTrees.leaf("B"), (left, right) -> {
                    shallowCalls.incrementAndGet();
                    return false;
                });

        assertAll(
                () -> assertThat(equal).isFalse(),
                () -> assertThat(shallowCalls).hasValue(1),
                () -> assertThat(childCalls).hasValue(0));
    }

    @Test
    @DisplayName("different root child counts stop before comparing children")
    void shortCircuitsOnChildCount() {
        final AtomicInteger shallowCalls = new AtomicInteger();
        final TestTrees.Node left = new TestTrees.Node("A", List.of(TestTrees.leaf("X")));
        final TestTrees.Node right = new TestTrees.Node("A", List.of());

        final boolean equal = Traversal.over(TestTrees.SHAPE).structurallyEqual(left, right, (a, b) -> {
            shallowCalls.incrementAndGet();
            return a.name().equals(b.name());
        });

        assertAll(
                () -> assertThat(equal).isFalse(),
                () -> assertThat(shallowCalls).hasValue(1));
    }

    @Test
    @DisplayName("comparing a tree with itself still invokes shallow comparison for every pair")
    void comparesIdenticalRootWithoutShortcut() {
        final TestTrees.Node root = TestTrees.canonical();
        final AtomicInteger shallowCalls = new AtomicInteger();

        final boolean equal = Traversal.over(TestTrees.SHAPE).structurallyEqual(root, root, (left, right) -> {
            shallowCalls.incrementAndGet();
            return left.name().equals(right.name());
        });

        assertAll(
                () -> assertThat(equal).isTrue(),
                () -> assertThat(shallowCalls).hasValue(7));
    }

    @Test
    @DisplayName("equal independent trees compare structurally by shallow data")
    void comparesIndependentTrees() {
        final TestTrees.Node first = TestTrees.canonical();
        final TestTrees.Node second = TestTrees.canonical();

        assertThat(Traversal.over(TestTrees.SHAPE).structurallyEqual(
                first, second, (left, right) -> left.name().equals(right.name()))).isTrue();
    }

    @Test
    @DisplayName("structural hashes match the canonical recurrence literals")
    void computesReferenceHashes() {
        final TestTrees.Node root = TestTrees.canonical();
        final Traversal<TestTrees.Node> traversal = Traversal.over(TestTrees.SHAPE);

        assertAll(
                () -> assertThat(traversal.structuralHash(
                        TestTrees.named(root, "G"), node -> node.name().charAt(0))).isEqualTo(71),
                () -> assertThat(traversal.structuralHash(
                        TestTrees.named(root, "C"), node -> node.name().charAt(0))).isEqualTo(4_318),
                () -> assertThat(traversal.structuralHash(
                        TestTrees.named(root, "B"), node -> node.name().charAt(0))).isEqualTo(65_603),
                () -> assertThat(traversal.structuralHash(
                        root, node -> node.name().charAt(0))).isEqualTo(2_100_476));
    }

    @Test
    @DisplayName("structural operations reject all null reference arguments")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullArguments() {
        final Traversal<TestTrees.Node> traversal = Traversal.over(TestTrees.SHAPE);
        final TestTrees.Node root = TestTrees.leaf("root");

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> traversal.structurallyEqual(null, root, (left, right) -> true)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> traversal.structurallyEqual(root, null, (left, right) -> true)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> traversal.structurallyEqual(root, root, null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> traversal.structuralHash(null, node -> 0)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> traversal.structuralHash(root, null)));
    }
}
