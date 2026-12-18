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
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Proves that framework-owned attribute walks do not consume the Java call stack.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AttributeDeepTest {

    @Test
    @Tag("deep-nesting")
    @DisplayName("one hundred thousand attribute levels complete on a 256 KiB stack")
    void deepAttributesRemainIterative() throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(
                null, AttributeDeepTest::verifyDeepOperations, "deep-attributes", 256L * 1024L);
        thread.setUncaughtExceptionHandler((final Thread ignored, final Throwable throwable) -> failure.set(throwable));

        thread.start();
        thread.join();

        assertThat(failure.get()).isNull();
    }

    /**
     * Runs priming, inherited resolution and bounded circular drivers over deep fixtures.
     */
    private static void verifyDeepOperations() {
        final int edges = 100_000;
        final TestTrees.Node root = TestTrees.chain(edges);
        final TestTrees.Node deepest = TestTrees.named(root, Integer.toString(edges));
        final ParentMap<TestTrees.Node> parents = Traversal.over(TestTrees.SHAPE).parents(root);
        final AtomicReference<Attribute<TestTrees.Node, Integer>> sizeReference = new AtomicReference<>();
        final Attribute<TestTrees.Node, Integer> sizes = Attribute.of("size", node ->
                node.children().isEmpty() ? 1 : sizeReference.get().get(node.children().getFirst()) + 1);
        sizeReference.set(sizes);
        sizes.computeBottomUp(root, TestTrees.SHAPE);

        final Attribute<TestTrees.Node, Integer> primedDepth = Attribute.inherited(
                "primedDepth", parents::parent, node -> 0, (parentDepth, child) -> parentDepth + 1);
        primedDepth.computeTopDown(root, TestTrees.SHAPE);

        final Attribute<TestTrees.Node, Integer> coldDepth = Attribute.inherited(
                "coldDepth", parents::parent, node -> 0, (parentDepth, child) -> parentDepth + 1);
        final int coldValue = coldDepth.get(deepest);

        final TestTrees.Node circularRoot = TestTrees.chain(10_000);
        final AtomicInteger circularCalls = new AtomicInteger();
        final Attribute<TestTrees.Node, Integer> circular = Attribute.circular("stable", 0, (self, node) -> {
            circularCalls.incrementAndGet();
            return Math.max(1, self.get(node));
        });
        circular.computeBottomUp(circularRoot, TestTrees.SHAPE);

        assertAll(
                () -> assertThat(sizes.get(root)).isEqualTo(edges + 1),
                () -> assertThat(primedDepth.get(deepest)).isEqualTo(edges),
                () -> assertThat(coldValue).isEqualTo(edges),
                () -> assertThat(coldDepth.isComputed(root)).isTrue(),
                () -> assertThat(circularCalls).hasValue(20_002));
    }
}
