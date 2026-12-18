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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bottom-up and top-down attribute priming over trees and shared graphs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AttributeComputeTest {

    @Test
    @DisplayName("bottom-up priming computes children before parents exactly once")
    void bottomUpComputesChildrenBeforeParents() {
        final TestTrees.Node root = TestTrees.canonical();
        final AtomicInteger calls = new AtomicInteger();
        final AtomicBoolean childrenWereComputed = new AtomicBoolean(true);
        final AtomicReference<Attribute<TestTrees.Node, Integer>> reference = new AtomicReference<>();
        final Attribute<TestTrees.Node, Integer> sizes = Attribute.of("size", node -> {
            calls.incrementAndGet();
            int size = 1;
            for (final TestTrees.Node child : node.children()) {
                if (!reference.get().isComputed(child)) {
                    childrenWereComputed.set(false);
                }
                size += reference.get().get(child);
            }
            return size;
        });
        reference.set(sizes);

        sizes.computeBottomUp(root, TestTrees.SHAPE);
        final int callsAfterFirstRun = calls.get();
        sizes.computeBottomUp(root, TestTrees.SHAPE, Cancellation.NONE);

        assertAll(
                () -> assertThat(sizes.get(root)).isEqualTo(7),
                () -> assertThat(callsAfterFirstRun).isEqualTo(7),
                () -> assertThat(calls).hasValue(7),
                () -> assertThat(childrenWereComputed).isTrue(),
                () -> assertThat(Traversal.over(TestTrees.SHAPE).preorder(root))
                        .allMatch(sizes::isComputed));
    }

    @Test
    @DisplayName("top-down priming gives an inherited attribute literal depth values")
    void topDownComputesInheritedDepths() {
        final TestTrees.Node root = TestTrees.canonical();
        final ParentMap<TestTrees.Node> parents = Traversal.over(TestTrees.SHAPE).parents(root);
        final Attribute<TestTrees.Node, Integer> depths = Attribute.inherited(
                "depth", parents::parent, node -> 0, (parentDepth, child) -> parentDepth + 1);

        depths.computeTopDown(root, TestTrees.SHAPE);

        assertAll(
                () -> assertThat(depths.get(TestTrees.named(root, "A"))).isZero(),
                () -> assertThat(depths.get(TestTrees.named(root, "B"))).isEqualTo(1),
                () -> assertThat(depths.get(TestTrees.named(root, "C"))).isEqualTo(1),
                () -> assertThat(depths.get(TestTrees.named(root, "D"))).isEqualTo(2),
                () -> assertThat(depths.get(TestTrees.named(root, "E"))).isEqualTo(2),
                () -> assertThat(depths.get(TestTrees.named(root, "F"))).isEqualTo(2),
                () -> assertThat(depths.get(TestTrees.named(root, "G"))).isEqualTo(3));
    }

    @Test
    @DisplayName("shared nodes are traversed per occurrence but evaluated once")
    void sharedNodesAreEvaluatedOnce() {
        final TestTrees.Node child = TestTrees.leaf("child");
        final TestTrees.Node root = new TestTrees.Node("root", List.of(child, child));
        final AtomicInteger calls = new AtomicInteger();
        final AtomicReference<Attribute<TestTrees.Node, Integer>> reference = new AtomicReference<>();
        final Attribute<TestTrees.Node, Integer> sizes = Attribute.of("size", node -> {
            calls.incrementAndGet();
            int size = 1;
            for (final TestTrees.Node nested : node.children()) {
                size += reference.get().get(nested);
            }
            return size;
        });
        reference.set(sizes);

        sizes.computeBottomUp(root, TestTrees.SHAPE);

        assertAll(
                () -> assertThat(sizes.get(root)).isEqualTo(3),
                () -> assertThat(calls).hasValue(2));
    }

    @Test
    @DisplayName("priming overloads validate every reference argument")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void primingOverloadsRejectNullArguments() {
        final TestTrees.Node root = TestTrees.leaf("root");
        final Attribute<TestTrees.Node, Integer> attribute = Attribute.of("value", node -> 1);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> attribute.computeBottomUp(null, TestTrees.SHAPE)).withMessage("root"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> attribute.computeBottomUp(root, null)).withMessage("shape"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> attribute.computeBottomUp(root, TestTrees.SHAPE, null))
                        .withMessage("cancellation"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> attribute.computeTopDown(null, TestTrees.SHAPE)).withMessage("root"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> attribute.computeTopDown(root, null)).withMessage("shape"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> attribute.computeTopDown(root, TestTrees.SHAPE, null))
                        .withMessage("cancellation"));
    }

    @Test
    @DisplayName("a null child failure from traversal propagates unchanged")
    void nullChildFailurePropagates() {
        final TestTrees.Node root = TestTrees.leaf("root");
        final Attribute<TestTrees.Node, Integer> attribute = Attribute.of("value", node -> 1);
        final TreeShape<TestTrees.Node> shape = node -> Arrays.asList((TestTrees.Node) null);

        assertThatNullPointerException().isThrownBy(() -> attribute.computeBottomUp(root, shape))
                .withMessageContaining("returned a null child at index 0")
                .withMessageContaining(TestTrees.Node.class.getName());
    }
}
