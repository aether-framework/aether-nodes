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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;

/**
 * Fuzzes traversal order, balancing, aggregate and structural invariants over bounded acyclic graphs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TraversalFuzzTest {

    @FuzzTest
    @DisplayName("tree and shared-graph traversals satisfy cross-algorithm invariants")
    void treeInvariants(@NotNull final FuzzedDataProvider data) {
        final Graph graph = Graph.generate(data);
        final FuzzNode root = graph.root();
        final Traversal<FuzzNode> traversal = Traversal.over(FuzzNode::children);
        final List<FuzzNode> preorder = toList(traversal.preorder(root));
        final List<FuzzNode> postorder = toList(traversal.postorder(root));
        final List<FuzzNode> levelOrder = toList(traversal.levelOrder(root));

        if (preorder.size() != traversal.size(root)) {
            throw new AssertionError("preorder and size disagree");
        }
        assertSameIdentityMultiset(preorder, postorder, "postorder");
        assertSameIdentityMultiset(preorder, levelOrder, "level order");
        if (!sameIdentitySequence(preorder, traversal.stream(root).toList())) {
            throw new AssertionError("stream does not match preorder");
        }
        verifyEvents(traversal.events(root), preorder);

        final int folded = traversal.fold(root, (node, childCounts) -> {
            int count = 1;
            for (final int childCount : childCounts) {
                count += childCount;
            }
            return count;
        });
        if (folded != preorder.size()) {
            throw new AssertionError("counting fold and preorder disagree");
        }
        if (traversal.height(root) > preorder.size() - 1) {
            throw new AssertionError("height exceeds occurrence count minus one");
        }

        final RecordingVisitor visitor = new RecordingVisitor();
        traversal.walk(root, visitor);
        if (!sameIdentitySequence(preorder, visitor.entries)) {
            throw new AssertionError("visitor entries do not match preorder");
        }

        final FuzzNode copy = graph.copyRoot();
        if (!traversal.structurallyEqual(root, copy, (left, right) -> left.id() == right.id())) {
            throw new AssertionError("generated graph and independent copy are not structurally equal");
        }
        final int hash = traversal.structuralHash(root, FuzzNode::id);
        final int copyHash = traversal.structuralHash(copy, FuzzNode::id);
        if (hash != copyHash) {
            throw new AssertionError("structurally equal graphs have different hashes");
        }

        final boolean hasShared = traversal.firstShared(root) != null;
        boolean parentsRejected = false;
        try {
            traversal.parents(root);
        } catch (final IllegalArgumentException ignored) {
            parentsRejected = true;
        }
        if (hasShared != parentsRejected) {
            throw new AssertionError("shared-node detection and parent-map acceptance disagree");
        }
    }

    /**
     * Materializes an actual traversal sequence for repeated invariant checks.
     *
     * @param values the generated sequence
     * @param <N> the element type
     * @return the values in actual order
     */
    @NotNull
    private static <N> List<N> toList(@NotNull final Iterable<N> values) {
        final List<N> result = new ArrayList<>();
        for (final N value : values) {
            result.add(value);
        }
        return result;
    }

    /**
     * Compares identity multiplicities without depending on output iteration order.
     *
     * @param expected the reference occurrence sequence
     * @param actual the candidate occurrence sequence
     * @param name the candidate name for failures
     */
    private static void assertSameIdentityMultiset(@NotNull final List<FuzzNode> expected,
            @NotNull final List<FuzzNode> actual,
            @NotNull final String name) {
        final IdentityHashMap<FuzzNode, Integer> counts = new IdentityHashMap<>();
        for (final FuzzNode node : expected) {
            counts.merge(node, 1, Integer::sum);
        }
        for (final FuzzNode node : actual) {
            counts.merge(node, -1, Integer::sum);
        }
        if (expected.size() != actual.size() || counts.values().stream().anyMatch(count -> count != 0)) {
            throw new AssertionError(name + " identity multiset differs from preorder");
        }
    }

    /**
     * Compares two sequences element by element using identity.
     *
     * @param expected the reference sequence
     * @param actual the candidate sequence
     * @return {@code true} when sizes and identities match at every index
     */
    private static boolean sameIdentitySequence(@NotNull final List<FuzzNode> expected,
            @NotNull final List<FuzzNode> actual) {
        if (expected.size() != actual.size()) {
            return false;
        }
        for (int index = 0; index < expected.size(); index++) {
            if (!sameIdentity(expected.get(index), actual.get(index))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Verifies balanced nesting and preorder entry identity.
     *
     * @param events the actual event sequence
     * @param preorder the expected entry sequence
     */
    private static void verifyEvents(@NotNull final Iterable<WalkEvent<FuzzNode>> events,
            @NotNull final List<FuzzNode> preorder) {
        final ArrayDeque<FuzzNode> stack = new ArrayDeque<>();
        final List<FuzzNode> entries = new ArrayList<>();
        int count = 0;
        for (final WalkEvent<FuzzNode> event : events) {
            count++;
            switch (event) {
                case WalkEvent.Enter<FuzzNode> enter -> {
                    stack.push(enter.node());
                    entries.add(enter.node());
                }
                case WalkEvent.Leave<FuzzNode> leave -> {
                    if (stack.isEmpty() || !sameIdentity(stack.pop(), leave.node())) {
                        throw new AssertionError("event sequence is not correctly nested");
                    }
                }
            }
        }
        if (!stack.isEmpty() || count != preorder.size() * 2 || !sameIdentitySequence(preorder, entries)) {
            throw new AssertionError("event counts or enter order disagree with preorder");
        }
    }

    /**
     * Compares node references by the identity relation under test.
     *
     * @param first the first node
     * @param second the second node
     * @return {@code true} only for the same object
     */
    // Identity is the traversal side-table equivalence relation.
    @SuppressWarnings("ReferenceEquality")
    private static boolean sameIdentity(@NotNull final FuzzNode first, @NotNull final FuzzNode second) {
        return first == second;
    }

    /**
     * Stores one generated shallow id and immutable child list.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FuzzNode {

        /**
         * Supplies deterministic shallow data and the generation index.
         */
        private final int id;

        /**
         * Holds children selected only from earlier generation indices.
         */
        @NotNull
        private final List<FuzzNode> children;

        /**
         * Creates one acyclic generated node.
         *
         * @param id the generation index
         * @param children children selected from earlier nodes
         */
        private FuzzNode(final int id, @NotNull final List<FuzzNode> children) {
            this.id = id;
            this.children = List.copyOf(children);
        }

        /**
         * Returns the shallow generation id.
         *
         * @return the zero-based generated id
         */
        private int id() {
            return this.id;
        }

        /**
         * Returns immutable children in generated order.
         *
         * @return the child list
         */
        @NotNull
        private List<FuzzNode> children() {
            return this.children;
        }
    }

    /**
     * Retains generation order so an independent acyclic copy can be built bottom-up.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Graph {

        /**
         * Stores generated nodes in dependency order.
         */
        @NotNull
        private final List<FuzzNode> nodes;

        /**
         * Takes ownership of one immutable generation sequence.
         *
         * @param nodes nodes in dependency order
         */
        private Graph(@NotNull final List<FuzzNode> nodes) {
            this.nodes = List.copyOf(nodes);
        }

        /**
         * Generates up to 512 nodes whose child edges point backward.
         *
         * @param data the fuzzer input
         * @return a bounded acyclic graph
         */
        @NotNull
        private static Graph generate(@NotNull final FuzzedDataProvider data) {
            final int count = data.consumeInt(1, 512);
            final List<FuzzNode> nodes = new ArrayList<>(count);
            final List<Integer> occurrenceCounts = new ArrayList<>(count);
            for (int id = 0; id < count; id++) {
                final int arity = id == 0 ? 0 : data.consumeInt(0, Math.min(4, id));
                final List<FuzzNode> children = new ArrayList<>(arity);
                int occurrences = 1;
                for (int child = 0; child < arity; child++) {
                    final int candidate = data.consumeInt(0, id - 1);
                    final int candidateOccurrences = occurrenceCounts.get(candidate);
                    if (occurrences + candidateOccurrences <= 512) {
                        children.add(nodes.get(candidate));
                        occurrences += candidateOccurrences;
                    }
                }
                nodes.add(new FuzzNode(id, children));
                occurrenceCounts.add(occurrences);
            }
            return new Graph(nodes);
        }

        /**
         * Returns the last generated node as the traversal root.
         *
         * @return the graph root
         */
        @NotNull
        private FuzzNode root() {
            return this.nodes.getLast();
        }

        /**
         * Rebuilds every node with independent identities and identical edges.
         *
         * @return the copied graph root
         */
        @NotNull
        private FuzzNode copyRoot() {
            final List<FuzzNode> copies = new ArrayList<>(this.nodes.size());
            for (final FuzzNode node : this.nodes) {
                final List<FuzzNode> children = new ArrayList<>(node.children().size());
                for (final FuzzNode child : node.children()) {
                    children.add(copies.get(child.id()));
                }
                copies.add(new FuzzNode(node.id(), children));
            }
            return copies.getLast();
        }
    }

    /**
     * Records visitor entries for preorder comparison.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RecordingVisitor implements TreeVisitor<FuzzNode> {

        /**
         * Holds entered nodes in callback order.
         */
        @NotNull
        private final List<FuzzNode> entries = new ArrayList<>();

        /**
         * Records and continues one entry.
         *
         * @param node the entered node
         * @param path the current path
         * @return {@link WalkControl#CONTINUE}
         */
        @NotNull
        @Override
        public WalkControl enter(@NotNull final FuzzNode node, @NotNull final TreePath<FuzzNode> path) {
            this.entries.add(node);
            return WalkControl.CONTINUE;
        }
    }
}
