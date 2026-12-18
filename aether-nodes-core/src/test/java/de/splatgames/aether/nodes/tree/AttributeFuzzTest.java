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
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Fuzzes memoization, cycle reports, circular convergence and reset over bounded generated graphs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AttributeFuzzTest {

    @FuzzTest
    @DisplayName("attribute implementations agree with independent bounded graph invariants")
    void attributeInvariants(@NotNull final FuzzedDataProvider data) {
        final Graph graph = Graph.generate(data);
        verifySynthesized(graph, false);
        verifySynthesized(graph, true);
        verifyDependencyCycle(graph);
        verifyCircularDeterminism(graph);
    }

    /**
     * Compares a primed size attribute with generation-order dynamic programming.
     *
     * @param graph the generated acyclic child graph
     * @param valueKeyed whether to exercise value rather than identity memoization
     */
    private static void verifySynthesized(@NotNull final Graph graph, final boolean valueKeyed) {
        final IdentityHashMap<FuzzNode, Integer> calls = new IdentityHashMap<>();
        final AtomicReference<Attribute<FuzzNode, Integer>> reference = new AtomicReference<>();
        final java.util.function.Function<FuzzNode, Integer> equation = node -> {
            calls.merge(node, 1, Integer::sum);
            int size = 1;
            for (final FuzzNode child : node.children()) {
                size += reference.get().get(child);
            }
            return size;
        };
        final Attribute<FuzzNode, Integer> attribute = valueKeyed
                ? Attribute.byValue("size", equation)
                : Attribute.of("size", equation);
        reference.set(attribute);
        attribute.computeBottomUp(graph.root(), FuzzNode::children);

        final int[] expected = new int[graph.nodes().size()];
        for (final FuzzNode node : graph.nodes()) {
            int size = 1;
            for (final FuzzNode child : node.children()) {
                size += expected[child.id()];
            }
            expected[node.id()] = size;
            if (attribute.get(node) != size) {
                throw new AssertionError("attribute size disagrees with independent dynamic program");
            }
            if (calls.getOrDefault(node, 0) > 1) {
                throw new AssertionError("equation ran more than once for one distinct key");
            }
        }
        attribute.reset();
        for (final FuzzNode node : graph.nodes()) {
            if (attribute.isComputed(node)) {
                throw new AssertionError("reset retained a computed value");
            }
        }
    }

    /**
     * Checks either a terminal dependency value or the structure of a detected cycle.
     *
     * @param graph the generated graph and arbitrary dependency relation
     */
    private static void verifyDependencyCycle(@NotNull final Graph graph) {
        final AtomicReference<Attribute<FuzzNode, Integer>> reference = new AtomicReference<>();
        final Attribute<FuzzNode, Integer> attribute = Attribute.of("dependency", node -> {
            final FuzzNode dependency = graph.dependency(node);
            return dependency == null ? node.id() : reference.get().get(dependency);
        });
        reference.set(attribute);
        final Integer terminalId = dependencyTerminalId(graph);
        try {
            final int value = attribute.get(graph.root());
            if (terminalId == null) {
                throw new AssertionError("cyclic dependency relation produced a terminal value");
            }
            if (value != terminalId) {
                throw new AssertionError("terminal dependency value disagrees with the independent relation walk");
            }
        } catch (final AttributeCycleException exception) {
            if (terminalId != null) {
                throw new AssertionError("acyclic dependency relation reported a cycle");
            }
            if (exception.code() != TreeCodes.ATTRIBUTE_CYCLE || exception.chain().isEmpty()) {
                throw new AssertionError("dependency cycle did not report AN0310 with a chain");
            }
            final List<Object> chain = exception.chain();
            if (!sameIdentity(chain.getFirst(), chain.getLast())) {
                throw new AssertionError("dependency cycle chain does not close on the repeated key");
            }
            for (final Object member : chain) {
                if (!graph.nodes().contains(member)) {
                    throw new AssertionError("dependency cycle contains a node outside the graph");
                }
            }
        }
    }

    /**
     * Compares two independently created circular attributes over the same bounded relation.
     *
     * @param graph the generated graph and arbitrary dependency relation
     */
    private static void verifyCircularDeterminism(@NotNull final Graph graph) {
        final Attribute<FuzzNode, Integer> first = circularMaximum(graph);
        final Attribute<FuzzNode, Integer> second = circularMaximum(graph);
        for (final FuzzNode node : graph.nodes()) {
            final int firstValue = first.get(node);
            final int secondValue = second.get(node);
            if (firstValue != secondValue) {
                throw new AssertionError("independent circular runs disagree");
            }
        }
    }

    /**
     * Builds a monotone bounded maximum equation over one generated dependency relation.
     *
     * @param graph the generated graph
     * @return a new circular attribute
     */
    @NotNull
    private static Attribute<FuzzNode, Integer> circularMaximum(@NotNull final Graph graph) {
        return Attribute.circular("maximum", 0, (self, node) -> {
            final FuzzNode dependency = graph.dependency(node);
            return dependency == null ? node.id() : Math.max(node.id(), self.get(dependency));
        });
    }

    /**
     * Finds the terminal id of an acyclic dependency path or identifies a reachable dependency cycle.
     *
     * @param graph the generated graph and arbitrary dependency relation
     * @return the terminal node id, or {@code null} when the root reaches a cycle
     */
    @Nullable
    private static Integer dependencyTerminalId(@NotNull final Graph graph) {
        final IdentityHashMap<FuzzNode, Boolean> visited = new IdentityHashMap<>();
        FuzzNode current = graph.root();
        while (true) {
            if (visited.put(current, Boolean.TRUE) != null) {
                return null;
            }
            final FuzzNode dependency = graph.dependency(current);
            if (dependency == null) {
                return current.id();
            }
            current = dependency;
        }
    }

    /**
     * Compares graph keys by the identity relation under test.
     *
     * @param first the first key
     * @param second the second key
     * @return {@code true} only for the same object
     */
    @SuppressWarnings("ReferenceEquality")
    private static boolean sameIdentity(@NotNull final Object first, @NotNull final Object second) {
        return first == second;
    }

    /**
     * Stores one generated id and immutable backward child edges.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FuzzNode {

        /**
         * Supplies a stable generation index and shallow seed value.
         */
        private final int id;

        /**
         * Holds child edges to lower generation indices.
         */
        @NotNull
        private final List<FuzzNode> children;

        /**
         * Creates one acyclic generated node.
         *
         * @param id the generation index
         * @param children the backward child edges
         */
        private FuzzNode(final int id, @NotNull final List<FuzzNode> children) {
            this.id = id;
            this.children = List.copyOf(children);
        }

        /**
         * Returns the stable generation index.
         *
         * @return the zero-based id
         */
        private int id() {
            return this.id;
        }

        /**
         * Returns immutable child edges in generated order.
         *
         * @return the child list
         */
        @NotNull
        private List<FuzzNode> children() {
            return this.children;
        }

        /**
         * Compares generated nodes by their id and immutable child structure.
         *
         * @param other the candidate generated node
         * @return {@code true} when both id and child structure match
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return other instanceof final FuzzNode node
                    && this.id == node.id
                    && this.children.equals(node.children);
        }

        /**
         * Returns a hash consistent with generated-node structural equality.
         *
         * @return the structural hash
         */
        @Override
        public int hashCode() {
            return 31 * Integer.hashCode(this.id) + this.children.hashCode();
        }

    }

    /**
     * Retains a bounded acyclic child graph and an arbitrary functional dependency graph.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Graph {

        /**
         * Holds nodes in child dependency order.
         */
        @NotNull
        private final List<FuzzNode> nodes;

        /**
         * Holds one optional arbitrary dependency per generation index.
         */
        @NotNull
        private final FuzzNode[] dependencies;

        /**
         * Creates an immutable graph wrapper around generated arrays.
         *
         * @param nodes nodes in generation order
         * @param dependencies optional dependency edges by node id
         */
        private Graph(@NotNull final List<FuzzNode> nodes, @NotNull final FuzzNode[] dependencies) {
            this.nodes = List.copyOf(nodes);
            this.dependencies = dependencies.clone();
        }

        /**
         * Generates at most 64 nodes, four backward children each and arbitrary dependency edges.
         *
         * @param data the deterministic fuzz input
         * @return a bounded graph
         */
        @NotNull
        private static Graph generate(@NotNull final FuzzedDataProvider data) {
            final int count = data.consumeInt(1, 64);
            final List<FuzzNode> nodes = new ArrayList<>(count);
            for (int id = 0; id < count; id++) {
                final int arity = id == 0 ? 0 : data.consumeInt(0, Math.min(4, id));
                final List<FuzzNode> children = new ArrayList<>(arity);
                for (int child = 0; child < arity; child++) {
                    children.add(nodes.get(data.consumeInt(0, id - 1)));
                }
                nodes.add(new FuzzNode(id, children));
            }
            final FuzzNode[] dependencies = new FuzzNode[count];
            for (int id = 0; id < count; id++) {
                if (data.consumeBoolean()) {
                    dependencies[id] = nodes.get(data.consumeInt(0, count - 1));
                }
            }
            return new Graph(nodes, dependencies);
        }

        /**
         * Returns all nodes in generation order.
         *
         * @return the immutable node list
         */
        @NotNull
        private List<FuzzNode> nodes() {
            return this.nodes;
        }

        /**
         * Returns the last generated node used as the traversal root.
         *
         * @return the root node
         */
        @NotNull
        private FuzzNode root() {
            return this.nodes.getLast();
        }

        /**
         * Returns the optional arbitrary dependency of one graph node.
         *
         * @param node the generated node
         * @return the dependency, or {@code null} for a terminal equation
         */
        @org.jetbrains.annotations.Nullable
        private FuzzNode dependency(@NotNull final FuzzNode node) {
            return this.dependencies[node.id()];
        }
    }
}
