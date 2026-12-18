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

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Spliterator;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies traversal orders, laziness, iterator contracts and aggregate operations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TraversalTest {

    @Test
    @DisplayName("all traversal orders match the canonical literal sequences")
    void traversesInDocumentedOrders() {
        final TestTrees.Node root = TestTrees.canonical();
        final Traversal<TestTrees.Node> traversal = Traversal.over(TestTrees.SHAPE);

        assertAll(
                () -> assertThat(names(traversal.preorder(root)))
                        .containsExactly("A", "B", "D", "E", "C", "F", "G"),
                () -> assertThat(names(traversal.postorder(root)))
                        .containsExactly("D", "E", "B", "G", "F", "C", "A"),
                () -> assertThat(names(traversal.levelOrder(root)))
                        .containsExactly("A", "B", "C", "D", "E", "F", "G"),
                () -> assertThat(names(traversal.descendants(root)))
                        .containsExactly("B", "D", "E", "C", "F", "G"),
                () -> assertThat(names(traversal.descendants(TestTrees.leaf("leaf")))).isEmpty());
    }

    @Test
    @DisplayName("event traversal is correctly nested and has two events per node")
    void emitsNestedEvents() {
        final TestTrees.Node root = TestTrees.canonical();
        final List<String> actual = new ArrayList<>();
        for (final WalkEvent<TestTrees.Node> event : Traversal.over(TestTrees.SHAPE).events(root)) {
            actual.add(eventName(event));
        }

        assertThat(actual).containsExactly(
                "enter:A", "enter:B", "enter:D", "leave:D", "enter:E", "leave:E", "leave:B",
                "enter:C", "enter:F", "enter:G", "leave:G", "leave:F", "leave:C", "leave:A");
    }

    @Test
    @DisplayName("iterables restart independently and interleaved iterators do not interfere")
    void createsIndependentIterators() {
        final TestTrees.Node root = TestTrees.canonical();
        final Iterable<TestTrees.Node> iterable = Traversal.over(TestTrees.SHAPE).preorder(root);
        final Iterator<TestTrees.Node> first = iterable.iterator();
        final Iterator<TestTrees.Node> second = iterable.iterator();

        assertAll(
                () -> assertThat(first.next().name()).isEqualTo("A"),
                () -> assertThat(first.next().name()).isEqualTo("B"),
                () -> assertThat(second.next().name()).isEqualTo("A"),
                () -> assertThat(first.next().name()).isEqualTo("D"),
                () -> assertThat(second.next().name()).isEqualTo("B"),
                () -> assertThat(names(iterable)).containsExactly("A", "B", "D", "E", "C", "F", "G"));
    }

    @Test
    @DisplayName("iterators reject remove and next after exhaustion")
    void followsIteratorFailureContract() {
        final Iterator<TestTrees.Node> iterator = Traversal.over(TestTrees.SHAPE)
                .preorder(TestTrees.leaf("only"))
                .iterator();
        iterator.next();

        assertAll(
                () -> assertThatThrownBy(iterator::remove)
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(iterator::next)
                        .isInstanceOf(NoSuchElementException.class));
    }

    @Test
    @DisplayName("preorder stream is sequential unsized and pulls only the first node")
    void streamsLazily() {
        final AtomicInteger childCalls = new AtomicInteger();
        final TestTrees.Node root = TestTrees.canonical();
        final TreeShape<TestTrees.Node> counting = node -> {
            childCalls.incrementAndGet();
            return node.children();
        };
        final Traversal<TestTrees.Node> traversal = Traversal.over(counting);
        final Stream<TestTrees.Node> inspected = traversal.stream(root);
        final Spliterator<TestTrees.Node> spliterator = inspected.spliterator();
        assertThat(spliterator.hasCharacteristics(Spliterator.ORDERED | Spliterator.NONNULL)).isTrue();
        assertThat(spliterator.hasCharacteristics(Spliterator.SIZED)).isFalse();
        inspected.close();

        final TestTrees.Node first;
        try (Stream<TestTrees.Node> stream = traversal.stream(root)) {
            first = stream.findFirst().orElseThrow();
        }

        assertAll(
                () -> assertThat(first).isSameAs(root),
                () -> assertThat(childCalls).hasValue(1));
    }

    @Test
    @DisplayName("find collect size and height preserve preorder and sentinel results")
    void computesAggregates() {
        final TestTrees.Node root = TestTrees.canonical();
        final Traversal<TestTrees.Node> traversal = Traversal.over(TestTrees.SHAPE);

        assertAll(
                () -> assertThat(traversal.find(root, node -> node.name().equals("E")))
                        .isSameAs(TestTrees.named(root, "E")),
                () -> assertThat(traversal.find(root, node -> node.name().equals("missing"))).isNull(),
                () -> assertThat(traversal.collect(root, TestTrees.Node.class))
                        .extracting(TestTrees.Node::name)
                        .containsExactly("A", "B", "D", "E", "C", "F", "G"),
                () -> assertThat(traversal.collect(root, String.class)).isEmpty(),
                () -> assertThat(traversal.size(root)).isEqualTo(7),
                () -> assertThat(traversal.height(root)).isEqualTo(3),
                () -> assertThat(traversal.height(TestTrees.leaf("leaf"))).isZero());
    }

    @Test
    @DisplayName("configuration factories preserve shape identity and always return new instances")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void configuresTraversal() {
        final Traversal<TestTrees.Node> traversal = Traversal.over(TestTrees.SHAPE);
        final Traversal<TestTrees.Node> copy = traversal.withCancellation(
                de.splatgames.aether.nodes.control.Cancellation.NONE);

        assertAll(
                () -> assertThat(traversal.shape()).isSameAs(TestTrees.SHAPE),
                () -> assertThat(copy).isNotSameAs(traversal),
                () -> assertThat(copy.shape()).isSameAs(TestTrees.SHAPE),
                () -> assertThat(traversal)
                        .hasToString("Traversal[shape=" + TestTrees.SHAPE.getClass().getName() + "]"),
                () -> assertThatNullPointerException().isThrownBy(() -> Traversal.over(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> traversal.withCancellation(null)));
    }

    @Test
    @DisplayName("tree-operation reference arguments reject null")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullOperationArguments() {
        final Traversal<TestTrees.Node> traversal = Traversal.over(TestTrees.SHAPE);
        final TestTrees.Node root = TestTrees.leaf("root");

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> traversal.preorder(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> traversal.postorder(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> traversal.levelOrder(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> traversal.descendants(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> traversal.events(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> traversal.stream(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> traversal.cursor(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> traversal.find(null, node -> true)),
                () -> assertThatNullPointerException().isThrownBy(() -> traversal.find(root, null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> traversal.collect(null, TestTrees.Node.class)),
                () -> assertThatNullPointerException().isThrownBy(() -> traversal.collect(root, null)),
                () -> assertThatNullPointerException().isThrownBy(() -> traversal.size(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> traversal.height(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> traversal.parents(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> traversal.firstShared(null)));
    }

    /**
     * Collects fixture names from an iterable without computing an expected order.
     *
     * @param nodes the actual node sequence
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

    /**
     * Renders one event to a compact literal used by nesting expectations.
     *
     * @param event the actual event
     * @return the case name and shallow fixture name
     */
    @NotNull
    private static String eventName(@NotNull final WalkEvent<TestTrees.Node> event) {
        return switch (event) {
            case WalkEvent.Enter<TestTrees.Node> enter -> "enter:" + enter.node().name();
            case WalkEvent.Leave<TestTrees.Node> leave -> "leave:" + leave.node().name();
        };
    }
}
