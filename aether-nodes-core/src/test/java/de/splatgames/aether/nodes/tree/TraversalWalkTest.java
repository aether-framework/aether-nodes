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
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies visitor control flow, callback ordering, shape access and exception propagation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TraversalWalkTest {

    @Test
    @DisplayName("stop at the root enters once without consulting children or leaving")
    void stopsAtRoot() {
        final TestTrees.Node root = TestTrees.canonical();
        final AtomicInteger childCalls = new AtomicInteger();
        final Traversal<TestTrees.Node> traversal = Traversal.over(node -> {
            childCalls.incrementAndGet();
            return node.children();
        });
        final RecordingVisitor visitor = new RecordingVisitor(null, "A");

        traversal.walk(root, visitor);

        assertAll(
                () -> assertThat(visitor.events).containsExactly("enter:A"),
                () -> assertThat(childCalls).hasValue(0));
    }

    @Test
    @DisplayName("skip children at the root still leaves without consulting the shape")
    void skipsRootChildren() {
        final TestTrees.Node root = TestTrees.canonical();
        final AtomicInteger childCalls = new AtomicInteger();
        final Traversal<TestTrees.Node> traversal = Traversal.over(node -> {
            childCalls.incrementAndGet();
            return node.children();
        });
        final RecordingVisitor visitor = new RecordingVisitor("A", null);

        traversal.walk(root, visitor);

        assertAll(
                () -> assertThat(visitor.events).containsExactly("enter:A", "leave:A"),
                () -> assertThat(childCalls).hasValue(0));
    }

    @Test
    @DisplayName("skipping a middle node leaves it and continues with its siblings")
    void skipsMiddleNode() {
        final TestTrees.Node root = TestTrees.canonical();
        final RecordingVisitor visitor = new RecordingVisitor("B", null);

        Traversal.over(TestTrees.SHAPE).walk(root, visitor);

        assertThat(visitor.events).containsExactly(
                "enter:A", "enter:B", "leave:B", "enter:C", "enter:F", "enter:G",
                "leave:G", "leave:F", "leave:C", "leave:A");
    }

    @Test
    @DisplayName("stopping deep omits leave for the stopped node and every ancestor")
    void stopsDeepWithoutLeavingAncestors() {
        final TestTrees.Node root = TestTrees.canonical();
        final RecordingVisitor visitor = new RecordingVisitor(null, "G");

        Traversal.over(TestTrees.SHAPE).walk(root, visitor);

        assertThat(visitor.events).containsExactly(
                "enter:A", "enter:B", "enter:D", "leave:D", "enter:E", "leave:E", "leave:B",
                "enter:C", "enter:F", "enter:G");
    }

    @Test
    @DisplayName("a null entry control names the visitor and node classes")
    void rejectsNullControl() {
        final TestTrees.Node root = TestTrees.leaf("root");
        final NullVisitor visitor = new NullVisitor();

        assertThatNullPointerException()
                .isThrownBy(() -> Traversal.over(TestTrees.SHAPE).walk(root, visitor))
                .withMessage("visitor " + visitor.getClass().getName()
                        + " returned null control for a node of type " + root.getClass().getName());
    }

    @Test
    @DisplayName("a leave exception propagates unchanged and expires the retained path")
    void propagatesLeaveFailureAndExpiresPath() {
        final TestTrees.Node root = TestTrees.leaf("root");
        final RuntimeException failure = new RuntimeException("leave failed");
        final AtomicReference<TreePath<TestTrees.Node>> retained = new AtomicReference<>();
        final FailingLeaveVisitor visitor = new FailingLeaveVisitor(retained, failure);

        assertThatThrownBy(() -> Traversal.over(TestTrees.SHAPE).walk(root, visitor)).isSameAs(failure);
        assertThatThrownBy(() -> retained.get().depth())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("the walk path is valid only during the visitor callback");
    }

    @Test
    @DisplayName("walk rejects null root and visitor")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullArguments() {
        final Traversal<TestTrees.Node> traversal = Traversal.over(TestTrees.SHAPE);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> traversal.walk(null, new RecordingVisitor(null, null))),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> traversal.walk(TestTrees.leaf("root"), null)));
    }

    /**
     * Records callbacks while optionally skipping or stopping at one fixture name.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RecordingVisitor implements TreeVisitor<TestTrees.Node> {

        /**
         * Receives callback literals in invocation order.
         */
        @NotNull
        private final List<String> events = new ArrayList<>();

        /**
         * Selects a node whose children are skipped.
         */
        @Nullable
        private final String skip;

        /**
         * Selects a node that stops the walk.
         */
        @Nullable
        private final String stop;

        /**
         * Configures optional control points.
         *
         * @param skip the name to skip, or null
         * @param stop the name to stop at, or null
         */
        private RecordingVisitor(@Nullable final String skip, @Nullable final String stop) {
            this.skip = skip;
            this.stop = stop;
        }

        /**
         * Records entry and selects configured control.
         *
         * @param node the entered node
         * @param path the current path
         * @return the configured control
         */
        @NotNull
        @Override
        public WalkControl enter(@NotNull final TestTrees.Node node,
                @NotNull final TreePath<TestTrees.Node> path) {
            this.events.add("enter:" + node.name());
            if (node.name().equals(this.stop)) {
                return WalkControl.STOP;
            }
            if (node.name().equals(this.skip)) {
                return WalkControl.SKIP_CHILDREN;
            }
            return WalkControl.CONTINUE;
        }

        /**
         * Records departure.
         *
         * @param node the left node
         * @param path the current path
         */
        @Override
        public void leave(@NotNull final TestTrees.Node node,
                @NotNull final TreePath<TestTrees.Node> path) {
            this.events.add("leave:" + node.name());
        }
    }

    /**
     * Deliberately violates the non-null control contract.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NullVisitor implements TreeVisitor<TestTrees.Node> {

        /**
         * Returns null for contract-failure testing.
         *
         * @param node the entered node
         * @param path the current path
         * @return {@code null}
         */
        @Nullable
        @Override
        public WalkControl enter(@NotNull final TestTrees.Node node,
                @NotNull final TreePath<TestTrees.Node> path) {
            return null;
        }
    }

    /**
     * Retains a path and throws one known exception from departure.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FailingLeaveVisitor implements TreeVisitor<TestTrees.Node> {

        /**
         * Receives the live callback path.
         */
        @NotNull
        private final AtomicReference<TreePath<TestTrees.Node>> retained;

        /**
         * Is thrown unchanged from leave.
         */
        @NotNull
        private final RuntimeException failure;

        /**
         * Configures path capture and failure identity.
         *
         * @param retained the path receiver
         * @param failure the exception to throw
         */
        private FailingLeaveVisitor(@NotNull final AtomicReference<TreePath<TestTrees.Node>> retained,
                @NotNull final RuntimeException failure) {
            this.retained = retained;
            this.failure = failure;
        }

        /**
         * Captures the live path and continues.
         *
         * @param node the entered node
         * @param path the current path
         * @return {@link WalkControl#CONTINUE}
         */
        @NotNull
        @Override
        public WalkControl enter(@NotNull final TestTrees.Node node,
                @NotNull final TreePath<TestTrees.Node> path) {
            this.retained.set(path);
            return WalkControl.CONTINUE;
        }

        /**
         * Throws the configured failure.
         *
         * @param node the left node
         * @param path the current path
         * @throws RuntimeException always, by configured identity
         */
        @Override
        public void leave(@NotNull final TestTrees.Node node,
                @NotNull final TreePath<TestTrees.Node> path) {
            throw this.failure;
        }
    }
}
