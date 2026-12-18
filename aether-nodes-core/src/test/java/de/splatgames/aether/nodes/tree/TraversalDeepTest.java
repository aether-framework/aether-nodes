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
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Proves that every tree-depth-sensitive operation avoids the Java call stack.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TraversalDeepTest {

    /**
     * Depth far above the recursive traversal boundary on a 256 KiB stack.
     */
    private static final int DEEP_EDGES = 100_000;

    @Test
    @Tag("deep-nesting")
    @DisplayName("one hundred thousand tree levels complete on a 256 KiB stack")
    void traversesOneHundredThousandLevelsIteratively() throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(
                null, TraversalDeepTest::verifyDeepOperations, "deep-traversal", 256L * 1024L);
        thread.setDaemon(true);
        thread.setUncaughtExceptionHandler((final Thread ignored, final Throwable throwable) -> failure.set(throwable));

        thread.start();
        final boolean completed = thread.join(Duration.ofSeconds(60));

        assertThat(completed).as("deep traversals completed within ten seconds").isTrue();
        assertThat(failure.get()).isNull();
    }

    /**
     * Runs every depth-sensitive operation over one fixture far deeper than the recursive boundary.
     */
    private static void verifyDeepOperations() {
        final int edges = DEEP_EDGES;
        final int nodes = edges + 1;
        final TestTrees.Node root = TestTrees.chain(edges);
        final Traversal<TestTrees.Node> traversal = Traversal.over(TestTrees.SHAPE);

        assertAll(
                () -> assertThat(count(traversal.preorder(root))).isEqualTo(nodes),
                () -> assertThat(count(traversal.postorder(root))).isEqualTo(nodes),
                () -> assertThat(count(traversal.levelOrder(root))).isEqualTo(nodes),
                () -> assertThat(count(traversal.descendants(root))).isEqualTo(edges),
                () -> assertThat(count(traversal.events(root))).isEqualTo(2L * nodes),
                () -> {
                    try (var stream = traversal.stream(root)) {
                        assertThat(stream.count()).isEqualTo(nodes);
                    }
                },
                () -> {
                    final AtomicInteger visits = new AtomicInteger();
                    traversal.walk(root, new CountingVisitor(visits));
                    assertThat(visits).hasValue(nodes);
                },
                () -> {
                    final int folded = traversal.fold(
                            root, (node, children) -> children.isEmpty() ? 1 : children.getFirst() + 1);
                    assertThat(folded).isEqualTo(nodes);
                },
                () -> assertThat(traversal.size(root)).isEqualTo(nodes),
                () -> assertThat(traversal.height(root)).isEqualTo(edges),
                () -> assertThat(traversal.parents(root)).hasToString("ParentMap[size=" + nodes + "]"),
                () -> assertThat(traversal.firstShared(root)).isNull(),
                () -> assertThat(traversal.structurallyEqual(root, root, (left, right) -> true)).isTrue(),
                () -> assertThat(traversal.structuralHash(root, node -> 0)).isZero(),
                () -> {
                    final TreeCursor<TestTrees.Node> cursor = traversal.cursor(root);
                    int depth = 0;
                    while (cursor.moveToFirstChild()) {
                        depth++;
                    }
                    assertThat(depth).isEqualTo(edges);
                });
    }

    /**
     * Counts an actual iterable without retaining its elements.
     *
     * @param values the sequence to consume
     * @return the number of elements produced
     */
    private static long count(@NotNull final Iterable<?> values) {
        long count = 0L;
        for (final Object ignored : values) {
            count++;
        }
        return count;
    }

    /**
     * Counts every visitor entry and continues into children.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CountingVisitor implements TreeVisitor<TestTrees.Node> {

        /**
         * Receives the entry count.
         */
        @NotNull
        private final AtomicInteger visits;

        /**
         * Retains the mutable test counter.
         *
         * @param visits the entry counter
         */
        private CountingVisitor(@NotNull final AtomicInteger visits) {
            this.visits = visits;
        }

        /**
         * Counts one entry and continues.
         *
         * @param node the entered node
         * @param path the current path
         * @return {@link WalkControl#CONTINUE}
         */
        @NotNull
        @Override
        public WalkControl enter(@NotNull final TestTrees.Node node,
                @NotNull final TreePath<TestTrees.Node> path) {
            this.visits.incrementAndGet();
            return WalkControl.CONTINUE;
        }
    }
}
