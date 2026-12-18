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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded cancellation and resumable partial caches during attribute priming.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AttributeCancellationTest {

    @Test
    @DisplayName("top-down priming observes cancellation within one traversal polling interval")
    void topDownObservesCancellationAndResumes() {
        final int edges = 2_048;
        final TestTrees.Node root = TestTrees.chain(edges);
        final AtomicInteger evaluations = new AtomicInteger();
        final Attribute<TestTrees.Node, Integer> attribute = Attribute.of(
                "value", node -> evaluations.incrementAndGet());
        final Cancellation cancelled = () -> true;

        assertThatThrownBy(() -> attribute.computeTopDown(root, TestTrees.SHAPE, cancelled))
                .isInstanceOf(CancelledException.class);

        final int computedBeforeResume = computedCount(attribute, root);
        final int evaluationsBeforeResume = evaluations.get();
        attribute.computeTopDown(root, TestTrees.SHAPE, Cancellation.NONE);

        assertAll(
                () -> assertThat(computedBeforeResume).isBetween(1, 1_024),
                () -> assertThat(evaluationsBeforeResume).isEqualTo(computedBeforeResume),
                () -> assertThat(computedCount(attribute, root)).isEqualTo(edges + 1),
                () -> assertThat(evaluations).hasValue(edges + 1));
    }

    @Test
    @DisplayName("cancellation requested by an equation stops at the next bounded traversal poll")
    void equationRequestedCancellationStopsAtNextPoll() {
        final TestTrees.Node root = TestTrees.chain(2_048);
        final AtomicBoolean requested = new AtomicBoolean();
        final AtomicInteger evaluations = new AtomicInteger();
        final Attribute<TestTrees.Node, Integer> attribute = Attribute.of("value", node -> {
            final int count = evaluations.incrementAndGet();
            if (count == 100) {
                requested.set(true);
            }
            return count;
        });
        final Cancellation cancellation = requested::get;

        assertThatThrownBy(() -> attribute.computeTopDown(root, TestTrees.SHAPE, cancellation))
                .isInstanceOf(CancelledException.class);

        final int[] index = {0};
        for (final TestTrees.Node node : Traversal.over(TestTrees.SHAPE).preorder(root)) {
            final int position = index[0]++;
            final boolean expected = position < 1_023;
            if (attribute.isComputed(node) != expected) {
                throw new AssertionError("partial cache is not the expected preorder prefix at index " + position);
            }
        }

        assertAll(
                () -> assertThat(evaluations).hasValue(1_023),
                () -> assertThat(computedCount(attribute, root)).isEqualTo(1_023));
    }

    @Test
    @DisplayName("bottom-up cancellation keeps every value completed before the abort")
    void bottomUpKeepsCompletedValuesAndResumes() {
        final int edges = 2_048;
        final TestTrees.Node root = TestTrees.chain(edges);
        final AtomicInteger evaluations = new AtomicInteger();
        final Attribute<TestTrees.Node, Integer> attribute = Attribute.of(
                "value", node -> evaluations.incrementAndGet());
        final Cancellation cancelled = () -> true;

        assertThatThrownBy(() -> attribute.computeBottomUp(root, TestTrees.SHAPE, cancelled))
                .isInstanceOf(CancelledException.class);

        final int computedBeforeResume = computedCount(attribute, root);
        final int evaluationsBeforeResume = evaluations.get();
        attribute.computeBottomUp(root, TestTrees.SHAPE, Cancellation.NONE);

        assertAll(
                () -> assertThat(evaluationsBeforeResume).isEqualTo(computedBeforeResume),
                () -> assertThat(computedCount(attribute, root)).isEqualTo(edges + 1),
                () -> assertThat(evaluations).hasValue(edges + 1));
    }

    @Test
    @DisplayName("bottom-up circular iteration polls cancellation between approximation evaluations")
    void bottomUpCircularIterationPollsCancellation() {
        final TestTrees.Node root = TestTrees.leaf("root");
        final AtomicInteger evaluations = new AtomicInteger();
        final Attribute<TestTrees.Node, Integer> attribute = Attribute.<TestTrees.Node, Integer>circular(
                "counter", 0, (self, node) -> self.get(node) + evaluations.incrementAndGet())
                .withMaxIterations(3);
        final Cancellation cancellation = () -> evaluations.get() >= 1;

        assertThatThrownBy(() -> attribute.computeBottomUp(root, TestTrees.SHAPE, cancellation))
                .isInstanceOf(CancelledException.class);

        assertAll(
                () -> assertThat(evaluations).hasValue(1),
                () -> assertThat(attribute.isComputed(root)).isFalse());
    }

    /**
     * Counts final-cache entries over one acyclic fixture without mutating the attribute.
     *
     * @param attribute the partially or fully primed attribute
     * @param root the fixture root
     * @return the number of computed node identities
     */
    private static int computedCount(
            @org.jetbrains.annotations.NotNull final Attribute<TestTrees.Node, Integer> attribute,
            @org.jetbrains.annotations.NotNull final TestTrees.Node root) {
        int count = 0;
        for (final TestTrees.Node node : Traversal.over(TestTrees.SHAPE).preorder(root)) {
            if (attribute.isComputed(node)) {
                count++;
            }
        }
        return count;
    }
}
