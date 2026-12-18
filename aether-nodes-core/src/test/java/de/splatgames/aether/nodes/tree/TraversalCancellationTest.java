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

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies one uniform 1,024-visit cancellation interval across every traversal algorithm.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TraversalCancellationTest {

    @Test
    @DisplayName("a cancelled token is not polled for a tree below 1024 visits")
    void completesBelowFirstPoll() {
        try (CancellationSource source = CancellationSource.create()) {
            source.cancel();
            final Traversal<TestTrees.Node> traversal = Traversal.over(TestTrees.SHAPE)
                    .withCancellation(source.token());

            assertAll(
                    () -> assertThat(traversal.size(TestTrees.chain(99))).isEqualTo(100),
                    () -> assertThat(traversal.height(TestTrees.chain(99))).isEqualTo(99));
        }
    }

    @Test
    @DisplayName("all single-tree algorithms abort before consulting node 1024 children")
    void cancelsAllSingleTreeAlgorithmsAtSameVisit() {
        assertCancels("preorder", 1_023, traversal -> consume(traversal.preorder(TestTrees.chain(3_000))));
        assertCancels("postorder", 1_023, traversal -> consume(traversal.postorder(TestTrees.chain(3_000))));
        assertCancels("levelOrder", 1_023, traversal -> consume(traversal.levelOrder(TestTrees.chain(3_000))));
        assertCancels("descendants", 1_023, traversal -> consume(traversal.descendants(TestTrees.chain(3_000))));
        assertCancels("events", 1_023, traversal -> consume(traversal.events(TestTrees.chain(3_000))));
        assertCancels("stream", 1_023, traversal -> {
            try (var stream = traversal.stream(TestTrees.chain(3_000))) {
                stream.forEach(ignored -> {
                });
            }
        });
        assertCancels("walk", 1_023,
                traversal -> traversal.walk(TestTrees.chain(3_000), new ContinueVisitor()));
        assertCancels("fold", 1_023,
                traversal -> traversal.fold(TestTrees.chain(3_000), (node, children) -> 1));
        assertCancels("size", 1_023, traversal -> traversal.size(TestTrees.chain(3_000)));
        assertCancels("height", 1_023, traversal -> traversal.height(TestTrees.chain(3_000)));
        assertCancels("parents", 1_023, traversal -> traversal.parents(TestTrees.chain(3_000)));
        assertCancels("firstShared", 1_023, traversal -> traversal.firstShared(TestTrees.chain(3_000)));
        assertCancels("structuralHash", 1_023,
                traversal -> traversal.structuralHash(TestTrees.chain(3_000), node -> 1));
    }

    @Test
    @DisplayName("structural equality counts one pair per visit and consults both shapes before the poll")
    void cancelsStructuralEqualityByPairs() {
        assertCancels("structurallyEqual", 2_046, traversal -> {
            final TestTrees.Node first = TestTrees.chain(3_000);
            final TestTrees.Node second = TestTrees.chain(3_000);
            traversal.structurallyEqual(first, second, (left, right) -> true);
        });
    }

    @Test
    @DisplayName("walk and fold poll cancellation while unwinding a deep chain")
    void cancelDuringUnwind() {
        assertWalkCancelsDuringUnwind();
        assertFoldCancelsDuringUnwind();
    }

    /**
     * Cancels from the deepest entry and verifies that leave callbacks remain bounded.
     */
    private static void assertWalkCancelsDuringUnwind() {
        final AtomicInteger leaves = new AtomicInteger();
        try (CancellationSource source = CancellationSource.create()) {
            final Traversal<TestTrees.Node> traversal = Traversal.over(TestTrees.SHAPE)
                    .withCancellation(source.token());

            final CancellingLeafVisitor visitor = new CancellingLeafVisitor(source, leaves);

            assertThatThrownBy(() -> traversal.walk(TestTrees.chain(3_000), visitor))
                    .isInstanceOf(CancelledException.class);
            assertThat(leaves).hasValueLessThanOrEqualTo(1_023);
        }
    }

    /**
     * Cancels from the first postorder application and verifies that applications remain bounded.
     */
    private static void assertFoldCancelsDuringUnwind() {
        final AtomicInteger applications = new AtomicInteger();
        try (CancellationSource source = CancellationSource.create()) {
            final Traversal<TestTrees.Node> traversal = Traversal.over(TestTrees.SHAPE)
                    .withCancellation(source.token());

            assertThatThrownBy(() -> traversal.fold(TestTrees.chain(3_000), (node, children) -> {
                if (applications.getAndIncrement() == 0) {
                    source.cancel();
                }
                return 1;
            }))
                    .isInstanceOf(CancelledException.class);
            assertThat(applications).hasValueLessThanOrEqualTo(1_023);
        }
    }

    @Test
    @DisplayName("frame completion paths poll cancellation after a deep descent")
    void cancelsDuringFrameCompletion() {
        assertCancelsAfterDeepDescent("preorder", traversal -> consume(traversal.preorder(TestTrees.chain(3_000))));
        assertCancelsAfterDeepDescent("postorder", traversal -> consume(traversal.postorder(TestTrees.chain(3_000))));
        assertCancelsAfterDeepDescent("events", traversal -> consume(traversal.events(TestTrees.chain(3_000))));
        assertCancelsAfterDeepDescent("height", traversal -> traversal.height(TestTrees.chain(3_000)));
        assertCancelsAfterDeepDescent("parents", traversal -> traversal.parents(TestTrees.chain(3_000)));
        assertCancelsAfterDeepDescent("firstShared", traversal -> traversal.firstShared(TestTrees.chain(3_000)));
    }

    @Test
    @DisplayName("Cancellation.NONE yields the same values as the default traversal")
    void noneMatchesDefaultBehavior() {
        final TestTrees.Node root = TestTrees.canonical();
        final Traversal<TestTrees.Node> defaultTraversal = Traversal.over(TestTrees.SHAPE);
        final Traversal<TestTrees.Node> explicitNone = defaultTraversal.withCancellation(Cancellation.NONE);

        assertAll(
                () -> assertThat(names(explicitNone.preorder(root)))
                        .containsExactlyElementsOf(names(defaultTraversal.preorder(root))),
                () -> assertThat(explicitNone.size(root)).isEqualTo(defaultTraversal.size(root)),
                () -> assertThat(explicitNone.height(root)).isEqualTo(defaultTraversal.height(root)),
                () -> assertThat(explicitNone.structuralHash(root, node -> node.name().charAt(0)))
                        .isEqualTo(defaultTraversal.structuralHash(root, node -> node.name().charAt(0))));
    }

    /**
     * Runs one operation with an already-cancelled token and checks the shape-call boundary.
     *
     * @param name the operation name used in assertion descriptions
     * @param expectedChildCalls the child-list calls completed before cancellation
     * @param operation the operation expected to traverse beyond the first interval
     */
    private static void assertCancels(@NotNull final String name,
            final int expectedChildCalls,
            @NotNull final Consumer<Traversal<TestTrees.Node>> operation) {
        final CountingShape shape = new CountingShape();
        try (CancellationSource source = CancellationSource.create()) {
            source.cancel();
            final Traversal<TestTrees.Node> traversal = Traversal.over(shape).withCancellation(source.token());

            assertThatThrownBy(() -> operation.accept(traversal))
                    .as(name)
                    .isInstanceOf(CancelledException.class);
            assertThat(shape.calls).as(name + " child calls").hasValue(expectedChildCalls);
        }
    }

    /**
     * Cancels when the deepest leaf's children are consulted and requires a later completion poll.
     *
     * @param name the operation name used in assertion descriptions
     * @param operation the operation expected to complete frames after the cancellation request
     */
    private static void assertCancelsAfterDeepDescent(@NotNull final String name,
            @NotNull final Consumer<Traversal<TestTrees.Node>> operation) {
        try (CancellationSource source = CancellationSource.create()) {
            final Traversal<TestTrees.Node> traversal = Traversal.over(new CancellingLeafShape(source))
                    .withCancellation(source.token());

            assertThatThrownBy(() -> operation.accept(traversal))
                    .as(name)
                    .isInstanceOf(CancelledException.class);
        }
    }

    /**
     * Exhausts an iterable for its traversal side effects.
     *
     * @param values the values to consume
     */
    private static void consume(@NotNull final Iterable<?> values) {
        for (final Object ignored : values) {
        }
    }

    /**
     * Collects fixture names from one actual traversal.
     *
     * @param nodes the node sequence
     * @return names in actual order
     */
    @NotNull
    private static List<String> names(@NotNull final Iterable<TestTrees.Node> nodes) {
        final List<String> result = new ArrayList<>();
        for (final TestTrees.Node node : nodes) {
            result.add(node.name());
        }
        return result;
    }

    /**
     * Counts every child-list consultation while preserving fixture children.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CountingShape implements TreeShape<TestTrees.Node> {

        /**
         * Receives the total call count.
         */
        @NotNull
        private final AtomicInteger calls = new AtomicInteger();

        /**
         * Counts and returns fixture children.
         *
         * @param node the current node
         * @return its immutable children
         */
        @NotNull
        @Override
        public List<TestTrees.Node> children(@NotNull final TestTrees.Node node) {
            this.calls.incrementAndGet();
            return node.children();
        }
    }

    /**
     * Delegates fixture children and requests cancellation when a leaf completes the descent.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CancellingLeafShape implements TreeShape<TestTrees.Node> {

        /**
         * Receives the cancellation request at the leaf.
         */
        @NotNull
        private final CancellationSource source;

        /**
         * Creates a shape that cancels when it supplies a leaf's child list.
         *
         * @param source the source to cancel at the deepest leaf
         */
        private CancellingLeafShape(@NotNull final CancellationSource source) {
            this.source = source;
        }

        /**
         * Returns fixture children and cancels at the leaf.
         *
         * @param node the node whose children are requested
         * @return its immutable fixture children
         */
        @NotNull
        @Override
        public List<TestTrees.Node> children(@NotNull final TestTrees.Node node) {
            if (node.children().isEmpty()) {
                this.source.cancel();
            }
            return node.children();
        }
    }

    /**
     * Cancels from a chain leaf and counts subsequent leave callbacks.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CancellingLeafVisitor implements TreeVisitor<TestTrees.Node> {

        /**
         * Receives the cancellation request at the leaf.
         */
        @NotNull
        private final CancellationSource source;

        /**
         * Counts leave callbacks after the source becomes cancelled.
         */
        @NotNull
        private final AtomicInteger leaves;

        /**
         * Creates a visitor that cancels once and records completed nodes.
         *
         * @param source the source to cancel at the leaf
         * @param leaves the leave-callback counter
         */
        private CancellingLeafVisitor(@NotNull final CancellationSource source,
                @NotNull final AtomicInteger leaves) {
            this.source = source;
            this.leaves = leaves;
        }

        /**
         * Cancels once the chain descent reaches its leaf.
         *
         * @param node the entered fixture node
         * @param path the live walk path
         * @return {@link WalkControl#CONTINUE}
         */
        @NotNull
        @Override
        public WalkControl enter(@NotNull final TestTrees.Node node,
                @NotNull final TreePath<TestTrees.Node> path) {
            if (node.children().isEmpty()) {
                this.source.cancel();
            }
            return WalkControl.CONTINUE;
        }

        /**
         * Counts each completed node after cancellation has been requested.
         *
         * @param node the left fixture node
         * @param path the live walk path
         */
        @Override
        public void leave(@NotNull final TestTrees.Node node, @NotNull final TreePath<TestTrees.Node> path) {
            this.leaves.incrementAndGet();
        }
    }

    /**
     * Continues every visitor entry without adding work.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ContinueVisitor implements TreeVisitor<TestTrees.Node> {

        /**
         * Continues into every child list.
         *
         * @param node the entered node
         * @param path the current path
         * @return {@link WalkControl#CONTINUE}
         */
        @NotNull
        @Override
        public WalkControl enter(@NotNull final TestTrees.Node node,
                @NotNull final TreePath<TestTrees.Node> path) {
            return WalkControl.CONTINUE;
        }
    }
}
