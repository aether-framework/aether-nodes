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

import java.util.IdentityHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies iterative inherited-value resolution, parent cycles and re-entrant equations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AttributeInheritedTest {

    @Test
    @DisplayName("a cold deepest access resolves and caches the complete qualified path")
    void coldAccessResolvesCompletePath() {
        final TestTrees.Node root = TestTrees.canonical();
        final TestTrees.Node deepest = TestTrees.named(root, "G");
        final ParentMap<TestTrees.Node> parents = Traversal.over(TestTrees.SHAPE).parents(root);
        final AtomicInteger parentCalls = new AtomicInteger();
        final AtomicInteger rootCalls = new AtomicInteger();
        final Attribute<TestTrees.Node, String> paths = Attribute.inherited(
                "path",
                node -> {
                    parentCalls.incrementAndGet();
                    return parents.parent(node);
                },
                node -> {
                    rootCalls.incrementAndGet();
                    return node.name();
                },
                (parentPath, child) -> parentPath + "/" + child.name());

        final String value = paths.get(deepest);
        final int callsAfterFirstRead = parentCalls.get();
        final String repeated = paths.get(deepest);

        assertAll(
                () -> assertThat(value).isEqualTo("A/C/F/G"),
                () -> assertThat(repeated).isEqualTo("A/C/F/G"),
                () -> assertThat(parentCalls).hasValue(4),
                () -> assertThat(callsAfterFirstRead).isEqualTo(4),
                () -> assertThat(rootCalls).hasValue(1),
                () -> assertThat(paths.isComputed(root)).isTrue(),
                () -> assertThat(paths.isComputed(TestTrees.named(root, "C"))).isTrue(),
                () -> assertThat(paths.isComputed(TestTrees.named(root, "F"))).isTrue(),
                () -> assertThat(paths.isComputed(deepest)).isTrue());
    }

    @Test
    @DisplayName("top-down priming consults each parent once and makes all later reads cache hits")
    void topDownPrimingConsultsEachParentOnce() {
        final TestTrees.Node root = TestTrees.canonical();
        final ParentMap<TestTrees.Node> parents = Traversal.over(TestTrees.SHAPE).parents(root);
        final AtomicInteger parentCalls = new AtomicInteger();
        final Attribute<TestTrees.Node, Integer> depths = Attribute.inherited(
                "depth",
                node -> {
                    parentCalls.incrementAndGet();
                    return parents.parent(node);
                },
                node -> 0,
                (parentDepth, child) -> parentDepth + 1);

        depths.computeTopDown(root, TestTrees.SHAPE);
        for (final TestTrees.Node node : Traversal.over(TestTrees.SHAPE).preorder(root)) {
            depths.get(node);
        }

        assertThat(parentCalls).hasValue(7);
    }

    @Test
    @DisplayName("a two-node cyclic parent relation reports the repeated identity chain")
    void cyclicParentRelationReportsChain() {
        final TestTrees.Node first = TestTrees.leaf("first");
        final TestTrees.Node second = TestTrees.leaf("second");
        final IdentityHashMap<TestTrees.Node, TestTrees.Node> parents = new IdentityHashMap<>();
        parents.put(first, second);
        parents.put(second, first);
        final Attribute<TestTrees.Node, Integer> attribute = Attribute.inherited(
                "depth", parents::get, node -> 0, (parentDepth, child) -> parentDepth + 1);

        final AttributeCycleException failure = assertThrows(
                AttributeCycleException.class, () -> attribute.get(first));

        assertAll(
                () -> assertThat(failure.code()).isSameAs(TreeCodes.ATTRIBUTE_CYCLE),
                () -> assertThat(failure.chain()).containsExactly(first, second, first),
                () -> assertThat(attribute.isComputed(first)).isFalse(),
                () -> assertThat(attribute.isComputed(second)).isFalse());
    }

    @Test
    @DisplayName("a self-parent relation reports the node twice")
    void selfParentReportsNodeTwice() {
        final TestTrees.Node node = TestTrees.leaf("self");
        final Attribute<TestTrees.Node, Integer> attribute = Attribute.inherited(
                "depth", current -> current, current -> 0, (parentDepth, child) -> parentDepth + 1);

        final AttributeCycleException failure = assertThrows(
                AttributeCycleException.class, () -> attribute.get(node));

        assertThat(failure.chain()).containsExactly(node, node);
    }

    @Test
    @DisplayName("re-entering the child during propagation reports a cycle")
    void propagationCannotReenterCurrentChild() {
        final TestTrees.Node root = TestTrees.leaf("root");
        final TestTrees.Node child = TestTrees.leaf("child");
        final AtomicReference<Attribute<TestTrees.Node, Integer>> reference = new AtomicReference<>();
        final Attribute<TestTrees.Node, Integer> attribute = Attribute.inherited(
                "depth",
                node -> node.name().equals("root") ? null : root,
                node -> 0,
                (parentDepth, current) -> reference.get().get(current));
        reference.set(attribute);

        final AttributeCycleException failure = assertThrows(
                AttributeCycleException.class, () -> attribute.get(child));

        assertThat(failure.chain()).containsExactly(child, child);
    }

    @Test
    @DisplayName("re-entering a cached ancestor during propagation returns normally")
    void propagationCanReadCachedAncestor() {
        final TestTrees.Node root = TestTrees.leaf("root");
        final TestTrees.Node child = TestTrees.leaf("child");
        final AtomicReference<Attribute<TestTrees.Node, Integer>> reference = new AtomicReference<>();
        final Attribute<TestTrees.Node, Integer> attribute = Attribute.inherited(
                "depth",
                node -> node.name().equals("root") ? null : root,
                node -> 0,
                (parentDepth, current) -> reference.get().get(root) + 1);
        reference.set(attribute);

        assertAll(
                () -> assertThat(attribute.get(child)).isEqualTo(1),
                () -> assertThat(attribute.get(root)).isZero());
    }

    @Test
    @DisplayName("a null propagation result names the attribute and child class")
    void nullPropagationResultIsRejected() {
        final TestTrees.Node root = TestTrees.leaf("root");
        final TestTrees.Node child = TestTrees.leaf("child");
        final Attribute<TestTrees.Node, Integer> attribute = Attribute.inherited(
                "missing",
                node -> node.name().equals("root") ? null : root,
                node -> 0,
                (parentDepth, current) -> null);

        assertThatNullPointerException().isThrownBy(() -> attribute.get(child))
                .withMessage("attribute missing returned null for a node of type " + TestTrees.Node.class.getName());

        assertAll(
                () -> assertThat(attribute.isComputed(root)).isTrue(),
                () -> assertThat(attribute.isComputed(child)).isFalse());
    }

    @Test
    @DisplayName("a null root equation result names the attribute and root class")
    void nullRootResultIsRejected() {
        final TestTrees.Node root = TestTrees.leaf("root");
        final Attribute<TestTrees.Node, Integer> attribute = Attribute.inherited(
                "missingRoot", node -> null, node -> null, (parentDepth, child) -> parentDepth + 1);

        assertThatNullPointerException().isThrownBy(() -> attribute.get(root))
                .withMessage("attribute missingRoot returned null for a node of type "
                        + TestTrees.Node.class.getName());

        assertThat(attribute.isComputed(root)).isFalse();
    }

    @Test
    @DisplayName("a parent outside the primed tree is resolved and cached")
    void foreignParentIsResolved() {
        final TestTrees.Node root = TestTrees.leaf("root");
        final TestTrees.Node foreign = TestTrees.leaf("foreign");
        final Attribute<TestTrees.Node, String> attribute = Attribute.inherited(
                "path",
                node -> node.name().equals("root") ? foreign : null,
                TestTrees.Node::name,
                (parentName, child) -> parentName + "/" + child.name());

        attribute.computeTopDown(root, TestTrees.SHAPE);

        assertAll(
                () -> assertThat(attribute.get(root)).isEqualTo("foreign/root"),
                () -> assertThat(attribute.isComputed(foreign)).isTrue());
    }
}
