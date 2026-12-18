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

package de.splatgames.aether.nodes.ir.graph;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.Arrays;
import java.util.BitSet;

/**
 * Fuzzes bounded graph decoding and cross-algorithm structural invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GraphAlgorithmsFuzzTest {

    @FuzzTest
    @DisplayName("decoded graphs produce deterministic ordered and internally consistent results")
    void fuzzGraph(@NotNull final byte[] data) {
        final DirectedGraph graph = decode(data);
        final GraphOrder order = GraphOrder.of(graph);
        final Dominators dominators = Dominators.compute(graph);
        final Dominators postDominators = Dominators.computePost(graph);
        final Loops loops = Loops.compute(graph, dominators);
        final StronglyConnectedComponents components = StronglyConnectedComponents.compute(graph);

        verifyDominatorTree(dominators);
        verifyDominatorTree(postDominators);
        verifyFrontiers(dominators);
        verifyFrontiers(postDominators);
        verifyForwardFrontiers(graph, dominators);
        verifyDominanceSamples(dominators, data);
        verifyLoops(loops);
        verifyComponents(graph, components);
        verifyStrictReverse(order.postorder(), order.reversePostorder());
        if (!dominators.equals(Dominators.compute(graph))
                || !postDominators.equals(Dominators.computePost(graph))
                || !loops.equals(Loops.compute(graph, dominators))
                || !components.equals(StronglyConnectedComponents.compute(graph))) {
            throw new AssertionError("repeated graph algorithms were not deterministic");
        }
    }

    /**
     * Decodes a compact bounded adjacency format into a valid immutable graph.
     *
     * <p>The first byte selects {@code 1..64} nodes, the second selects the entry, and each row then starts with a
     * degree byte followed by target bytes. Missing bytes produce empty rows.
     *
     * @param data arbitrary fuzz input
     * @return a valid bounded graph
     */
    @NotNull
    private static DirectedGraph decode(@NotNull final byte[] data) {
        final int nodeCount = data.length == 0 ? 1 : 1 + Byte.toUnsignedInt(data[0]) % 64;
        final int entry = data.length < 2 ? 0 : Byte.toUnsignedInt(data[1]) % nodeCount;
        final int[][] rows = new int[nodeCount][];
        int cursor = 2;
        for (int node = 0; node < nodeCount; node++) {
            if (cursor >= data.length) {
                rows[node] = new int[0];
                continue;
            }
            final int degree = Byte.toUnsignedInt(data[cursor++]) % (Math.min(nodeCount, 8) + 1);
            final int available = Math.min(degree, data.length - cursor);
            rows[node] = new int[available];
            for (int index = 0; index < available; index++) {
                rows[node][index] = Byte.toUnsignedInt(data[cursor++]) % nodeCount;
            }
        }
        return DirectedGraph.of(nodeCount, entry, rows);
    }

    /**
     * Verifies root termination, parent depth and reflexive dominance for every covered node.
     *
     * @param dominators the tree to verify
     */
    private static void verifyDominatorTree(@NotNull final Dominators dominators) {
        for (int node = 0; node < dominators.nodeCount(); node++) {
            if (!dominators.isReachable(node)) {
                if (dominators.idom(node) != -1 || dominators.depth(node) != -1) {
                    throw new AssertionError("uncovered node had tree data");
                }
                continue;
            }
            if (!dominators.dominates(node, node)) {
                throw new AssertionError("dominance was not reflexive");
            }
            int cursor = node;
            int steps = 0;
            while (cursor != dominators.root()) {
                final int parent = dominators.idom(cursor);
                if (parent < 0 || dominators.depth(parent) + 1 != dominators.depth(cursor)) {
                    throw new AssertionError("immediate-dominator chain was inconsistent");
                }
                cursor = parent;
                if (++steps >= dominators.nodeCount()) {
                    throw new AssertionError("immediate-dominator chain contained a cycle");
                }
            }
        }
    }

    /**
     * Forces both exact-size frontier passes and validates every published row's ordering invariant.
     *
     * @param dominators the forward or post-dominator result
     */
    private static void verifyFrontiers(@NotNull final Dominators dominators) {
        dominators.precomputeFrontiers(Cancellation.NONE);
        for (int node = 0; node < dominators.nodeCount(); node++) {
            requireAscending(dominators.frontier(node));
        }
    }

    /**
     * Checks forward frontier rows against the dominance-frontier definition and the decoded predecessor relation.
     *
     * @param graph the decoded forward graph
     * @param dominators its forward-dominator result
     */
    private static void verifyForwardFrontiers(@NotNull final DirectedGraph graph,
            @NotNull final Dominators dominators) {
        for (int candidate = 0; candidate < graph.nodeCount(); candidate++) {
            final int[] expectedWork = new int[graph.nodeCount()];
            int expectedSize = 0;
            if (dominators.isReachable(candidate)) {
                for (int join = 0; join < graph.nodeCount(); join++) {
                    if (!dominators.isReachable(join) || dominators.strictlyDominates(candidate, join)) {
                        continue;
                    }
                    final int predecessorCount = graph.predecessorCount(join);
                    for (int index = 0; index < predecessorCount; index++) {
                        final int predecessor = graph.predecessor(join, index);
                        if (dominators.isReachable(predecessor)
                                && dominators.dominates(candidate, predecessor)) {
                            expectedWork[expectedSize++] = join;
                            break;
                        }
                    }
                }
            }
            final int[] expected = Arrays.copyOf(expectedWork, expectedSize);
            final int[] actual = dominators.frontier(candidate);
            if (!Arrays.equals(actual, expected)) {
                throw new AssertionError("frontier did not match the dominance-frontier definition");
            }
        }
    }

    /**
     * Samples transitivity using fuzz bytes as deterministic node choices.
     *
     * @param dominators the forward tree
     * @param data the bytes supplying sample indices
     */
    private static void verifyDominanceSamples(@NotNull final Dominators dominators,
            @NotNull final byte[] data) {
        final int samples = Math.max(1, Math.min(32, data.length));
        for (int sample = 0; sample < samples; sample++) {
            final int first = data.length == 0
                    ? 0
                    : Byte.toUnsignedInt(data[sample % data.length]) % dominators.nodeCount();
            final int second = data.length == 0
                    ? 0
                    : Byte.toUnsignedInt(data[(sample + 1) % data.length]) % dominators.nodeCount();
            final int third = data.length == 0
                    ? 0
                    : Byte.toUnsignedInt(data[(sample + 2) % data.length]) % dominators.nodeCount();
            if (dominators.dominates(first, second)
                    && dominators.dominates(second, third)
                    && !dominators.dominates(first, third)) {
                throw new AssertionError("dominance was not transitive");
            }
        }
    }

    /**
     * Verifies body ordering, header membership and nested-or-disjoint bodies.
     *
     * @param loops the natural-loop result
     */
    private static void verifyLoops(@NotNull final Loops loops) {
        final BitSet[] bodies = new BitSet[loops.loopCount()];
        for (int loop = 0; loop < loops.loopCount(); loop++) {
            final int[] nodes = loops.nodes(loop);
            requireAscending(nodes);
            if (nodes.length == 0) {
                throw new AssertionError("loop body was empty");
            }
            bodies[loop] = new BitSet(loops.nodeCount());
            for (final int node : nodes) {
                bodies[loop].set(node);
            }
            if (!bodies[loop].get(loops.header(loop))) {
                throw new AssertionError("loop body omitted its header");
            }
        }
        for (int first = 0; first < bodies.length; first++) {
            for (int second = first + 1; second < bodies.length; second++) {
                final BitSet intersection = (BitSet) bodies[first].clone();
                intersection.and(bodies[second]);
                if (!intersection.isEmpty()
                        && !containsAll(bodies[first], bodies[second])
                        && !containsAll(bodies[second], bodies[first])) {
                    throw new AssertionError("loop bodies overlapped without containment");
                }
            }
        }
        requireAscending(loops.irreducibleEdges());
    }

    /**
     * Verifies that component rows form an ascending exact partition and respect edge order.
     *
     * @param graph the graph that was partitioned
     * @param components the partition result
     */
    private static void verifyComponents(@NotNull final DirectedGraph graph,
            @NotNull final StronglyConnectedComponents components) {
        final boolean[] seen = new boolean[graph.nodeCount()];
        for (int component = 0; component < components.componentCount(); component++) {
            final int[] members = components.members(component);
            requireAscending(members);
            if (members.length == 0) {
                throw new AssertionError("component was empty");
            }
            for (final int node : members) {
                if (seen[node] || components.componentOf(node) != component) {
                    throw new AssertionError("component rows did not partition nodes");
                }
                seen[node] = true;
            }
        }
        for (int source = 0; source < graph.nodeCount(); source++) {
            if (!seen[source]) {
                throw new AssertionError("component partition omitted a node");
            }
            final int count = graph.successorCount(source);
            for (int index = 0; index < count; index++) {
                final int target = graph.successor(source, index);
                if (components.componentOf(source) != components.componentOf(target)
                        && components.componentOf(source) <= components.componentOf(target)) {
                    throw new AssertionError("component numbering was not reverse topological");
                }
            }
        }
    }

    /**
     * Verifies that two order arrays are exact reverses.
     *
     * @param postorder the forward completion order
     * @param reversePostorder the claimed reverse
     */
    private static void verifyStrictReverse(@NotNull final int[] postorder,
            @NotNull final int[] reversePostorder) {
        if (postorder.length != reversePostorder.length) {
            throw new AssertionError("order lengths differed");
        }
        for (int index = 0; index < postorder.length; index++) {
            if (postorder[index] != reversePostorder[postorder.length - 1 - index]) {
                throw new AssertionError("reverse postorder was not the exact reverse");
            }
        }
    }

    /**
     * Reports whether one set contains another.
     *
     * @param outer the candidate superset
     * @param inner the candidate subset
     * @return whether every bit of {@code inner} occurs in {@code outer}
     */
    private static boolean containsAll(@NotNull final BitSet outer, @NotNull final BitSet inner) {
        final BitSet remainder = (BitSet) inner.clone();
        remainder.andNot(outer);
        return remainder.isEmpty();
    }

    /**
     * Rejects a non-strictly-ascending integer array.
     *
     * @param values the array to inspect
     */
    private static void requireAscending(@NotNull final int[] values) {
        for (int index = 1; index < values.length; index++) {
            if (values[index - 1] >= values[index]) {
                throw new AssertionError("integer output was not strictly ascending");
            }
        }
    }

    /**
     * Rejects a non-strictly-ascending long array.
     *
     * @param values the array to inspect
     */
    private static void requireAscending(@NotNull final long[] values) {
        for (int index = 1; index < values.length; index++) {
            if (values[index - 1] >= values[index]) {
                throw new AssertionError("long output was not strictly ascending");
            }
        }
    }
}
