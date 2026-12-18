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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.BitSet;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Cross-checks graph algorithms against independent seeded reference implementations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GraphAlgorithmsPropertyTest {

    /**
     * Makes every generated failure reproducible.
     */
    private static final long SEED = 0x5EED_C0DE_17AFL;

    @Test
    @DisplayName("five hundred seeded graphs agree with independent graph definitions")
    void agreesWithIndependentReferences() {
        final Random random = new Random(SEED);
        for (int iteration = 0; iteration < 500; iteration++) {
            final int caseIndex = iteration;
            final int nodeCount = 1 + random.nextInt(200);
            final int entry = random.nextInt(nodeCount);
            final int[][] rows = randomRows(random, nodeCount);
            final DirectedGraph graph = DirectedGraph.of(nodeCount, entry, rows);
            final Dominators dominators = Dominators.compute(graph);
            final Loops loops = Loops.compute(graph, dominators);
            final StronglyConnectedComponents components = StronglyConnectedComponents.compute(graph);

            assertThat(DominatorsTest.idoms(dominators))
                    .as("immediate dominators at iteration %s", iteration)
                    .containsExactly(naiveIdoms(graph));
            verifyFrontiers(graph, dominators, iteration);
            verifyLoopNesting(loops, iteration);
            verifyComponents(graph, components, iteration);

            final int[][] permutedRows = permuteRows(rows, random);
            final DirectedGraph permuted = DirectedGraph.of(nodeCount, entry, permutedRows);
            final Dominators permutedDominators = Dominators.compute(permuted);
            final Loops permutedLoops = Loops.compute(permuted, permutedDominators);
            assertAll(
                    () -> assertThat(permutedDominators)
                            .as("permuted dominators at iteration %s", caseIndex)
                            .isEqualTo(dominators),
                    () -> assertThat(permutedLoops.isReducible())
                            .as("permuted reducibility at iteration %s", caseIndex)
                            .isEqualTo(loops.isReducible()));
            verifySameLoopBodies(loops, permutedLoops, iteration);

            assertAll(
                    () -> assertThat(Dominators.compute(graph)).isEqualTo(dominators),
                    () -> assertThat(Loops.compute(graph, dominators)).isEqualTo(loops),
                    () -> assertThat(StronglyConnectedComponents.compute(graph)).isEqualTo(components));
        }
    }

    @Test
    @DisplayName("post-dominance matches path avoidance on seeded terminating graphs")
    void postDominanceMatchesPathDefinition() {
        final Random random = new Random(SEED ^ 0x504F_5354L);
        for (int iteration = 0; iteration < 100; iteration++) {
            final int nodeCount = 1 + random.nextInt(100);
            final int[][] rows = terminatingRows(random, nodeCount);
            final DirectedGraph graph = DirectedGraph.of(nodeCount, 0, rows);
            final Dominators post = Dominators.computePost(graph);
            for (int node = 0; node < nodeCount; node++) {
                for (int candidate = 0; candidate < nodeCount; candidate++) {
                    final boolean expected = node == candidate
                            || !canReachExitAvoiding(graph, node, candidate);
                    if (post.dominates(candidate, node) != expected) {
                        assertThat(post.dominates(candidate, node))
                                .as("post-dominance p=%s n=%s iteration=%s", candidate, node, iteration)
                                .isEqualTo(expected);
                    }
                }
                assertThat(post.dominates(post.root(), node)).isTrue();
            }
        }
    }

    @Test
    @DisplayName("post-dominators cover exactly the forward-reachable nodes on arbitrary graphs")
    void coversForwardReachableNodesOnArbitraryGraphs() {
        verifyPostDominanceCoverage(
                DirectedGraph.of(8, 0, new int[][]{{1, 2}, {3}, {4}, {}, {5}, {4}, {7}, {6}}),
                "cyclic multi-exit unreachable fixture");

        final Random random = new Random(SEED ^ 0x5649_5254_5541_4CL);
        for (int iteration = 0; iteration < 200; iteration++) {
            final int nodeCount = 1 + random.nextInt(64);
            final int entry = random.nextInt(nodeCount);
            final DirectedGraph graph = DirectedGraph.of(nodeCount, entry, randomRows(random, nodeCount));
            verifyPostDominanceCoverage(graph, "seeded arbitrary graph " + iteration);
        }
    }

    @Test
    @DisplayName("all graph algorithms reject an out-of-range successor with graph context")
    void rejectsInvalidSuccessorFromCustomGraph() {
        final DirectedGraph invalid = new DominatorsTest.InvalidSuccessorGraph();
        final DirectedGraph valid = DirectedGraph.of(2, 0, new int[][]{{1}, {}});
        final Dominators validDominators = Dominators.compute(valid);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> GraphOrder.of(invalid))
                        .withMessage("successor 2 of node 0 is outside [0, 2)"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Dominators.compute(invalid))
                        .withMessage("successor 2 of node 0 is outside [0, 2)"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Dominators.computePost(invalid))
                        .withMessage("successor 2 of node 0 is outside [0, 2)"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Loops.compute(invalid, validDominators))
                        .withMessage("successor 2 of node 0 is outside [0, 2)"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> StronglyConnectedComponents.compute(invalid))
                        .withMessage("successor 2 of node 0 is outside [0, 2)"));
    }

    @Test
    @DisplayName("single node graph exposes every root and empty-result sentinel")
    void handlesSingleNodeGraph() {
        final DirectedGraph graph = DirectedGraph.of(1, 0, new int[][]{{}});
        final GraphOrder order = GraphOrder.of(graph);
        final Dominators dominators = Dominators.compute(graph);
        final Dominators post = Dominators.computePost(graph);
        final Loops loops = Loops.compute(graph, dominators);
        final StronglyConnectedComponents components = StronglyConnectedComponents.compute(graph);

        assertAll(
                () -> assertThat(order.reversePostorder()).containsExactly(0),
                () -> assertThat(dominators.idom(0)).isEqualTo(-1),
                () -> assertThat(dominators.dominates(0, 0)).isTrue(),
                () -> assertThat(dominators.depth(0)).isZero(),
                () -> assertThat(dominators.children(0)).isEmpty(),
                () -> assertThat(dominators.frontier(0)).isEmpty(),
                () -> assertThat(post.idom(0)).isEqualTo(1),
                () -> assertThat(loops.loopCount()).isZero(),
                () -> assertThat(components.componentCount()).isEqualTo(1),
                () -> assertThat(components.isTrivial(0)).isTrue());
    }

    @Test
    @Tag("deep-nesting")
    @DisplayName("one hundred thousand node chains and loops complete iteratively")
    void handlesDeepGraphsIteratively() {
        final int nodeCount = 100_000;
        final int[][] chainRows = new int[nodeCount][];
        final int[][] loopRows = new int[nodeCount][];
        for (int node = 0; node < nodeCount - 1; node++) {
            chainRows[node] = new int[]{node + 1};
            loopRows[node] = new int[]{node + 1};
        }
        chainRows[nodeCount - 1] = new int[0];
        loopRows[nodeCount - 1] = new int[]{0};
        final DirectedGraph chain = DirectedGraph.of(nodeCount, 0, chainRows);
        final DirectedGraph loop = DirectedGraph.of(nodeCount, 0, loopRows);

        final GraphOrder chainOrder = GraphOrder.of(chain);
        final Dominators chainDominators = Dominators.compute(chain);
        final Dominators chainPost = Dominators.computePost(chain);
        final Loops chainLoops = Loops.compute(chain, chainDominators);
        final StronglyConnectedComponents chainComponents = StronglyConnectedComponents.compute(chain);
        final GraphOrder loopOrder = GraphOrder.of(loop);
        final Dominators loopDominators = Dominators.compute(loop);
        final Dominators loopPost = Dominators.computePost(loop);
        final Loops loopLoops = Loops.compute(loop, loopDominators);
        final StronglyConnectedComponents loopComponents = StronglyConnectedComponents.compute(loop);

        assertAll(
                () -> assertThat(chainOrder.reachableCount()).isEqualTo(nodeCount),
                () -> assertThat(chainDominators.idom(nodeCount - 1)).isEqualTo(nodeCount - 2),
                () -> assertThat(chainDominators.nearestCommonDominator(nodeCount - 2, nodeCount - 1))
                        .isEqualTo(nodeCount - 2),
                () -> assertThat(chainPost.idom(0)).isEqualTo(1),
                () -> assertThat(chainLoops.loopCount()).isZero(),
                () -> assertThat(chainComponents.componentCount()).isEqualTo(nodeCount),
                () -> assertThat(loopOrder.reachableCount()).isEqualTo(nodeCount),
                () -> assertThat(loopDominators.idom(nodeCount - 1)).isEqualTo(nodeCount - 2),
                () -> assertThat(loopPost.isReachable(0)).isTrue(),
                () -> assertThat(loopLoops.nodes(0)).hasSize(nodeCount),
                () -> assertThat(loopComponents.componentCount()).isEqualTo(1));
    }

    /**
     * Generates sparse arbitrary adjacency rows with parallel edges and self-edges.
     *
     * @param random the seeded source
     * @param nodeCount the graph size
     * @return generated successor rows
     */
    @NotNull
    private static int[][] randomRows(@NotNull final Random random, final int nodeCount) {
        final int[][] rows = new int[nodeCount][];
        final int maximumDegree = Math.min(nodeCount, 5);
        for (int node = 0; node < nodeCount; node++) {
            final int degree = random.nextInt(maximumDegree + 1);
            rows[node] = new int[degree];
            for (int index = 0; index < degree; index++) {
                rows[node][index] = random.nextInt(nodeCount);
            }
        }
        return rows;
    }

    /**
     * Generates an acyclic graph in which every node reaches the final exit.
     *
     * @param random the seeded source
     * @param nodeCount the graph size
     * @return generated forward-only successor rows
     */
    @NotNull
    private static int[][] terminatingRows(@NotNull final Random random, final int nodeCount) {
        final int[][] rows = new int[nodeCount][];
        for (int node = 0; node < nodeCount - 1; node++) {
            final int extra = random.nextInt(3);
            rows[node] = new int[1 + extra];
            rows[node][0] = node + 1;
            for (int index = 1; index < rows[node].length; index++) {
                rows[node][index] = node + 1 + random.nextInt(nodeCount - node - 1);
            }
        }
        rows[nodeCount - 1] = new int[0];
        return rows;
    }

    /**
     * Verifies post-dominator coverage and deterministic construction without reproducing virtual-exit selection.
     *
     * @param graph the forward graph
     * @param caseName the stable generated-case label
     */
    private static void verifyPostDominanceCoverage(@NotNull final DirectedGraph graph,
            @NotNull final String caseName) {
        final GraphOrder order = GraphOrder.of(graph);
        final Dominators first = Dominators.computePost(graph);
        final Dominators second = Dominators.computePost(graph);

        assertThat(first)
                .as("repeat post-dominator result for %s", caseName)
                .isEqualTo(second);
        for (int node = 0; node < graph.nodeCount(); node++) {
            final int checkedNode = node;
            assertThat(first.isReachable(checkedNode))
                    .as("post coverage node=%s for %s", checkedNode, caseName)
                    .isEqualTo(order.isReachable(checkedNode));
        }
    }

    /**
     * Independently solves the dominator-set equations and selects the deepest strict dominator.
     *
     * @param graph the graph to solve
     * @return immediate dominators with root and unreachable sentinels
     */
    @NotNull
    private static int[] naiveIdoms(@NotNull final DirectedGraph graph) {
        final int nodeCount = graph.nodeCount();
        final GraphOrder order = GraphOrder.of(graph);
        final BitSet reachable = new BitSet(nodeCount);
        for (final int node : order.reversePostorder()) {
            reachable.set(node);
        }
        final BitSet[] dominators = new BitSet[nodeCount];
        for (int node = 0; node < nodeCount; node++) {
            dominators[node] = new BitSet(nodeCount);
            if (node == graph.entry()) {
                dominators[node].set(node);
            } else if (reachable.get(node)) {
                dominators[node].or(reachable);
            }
        }

        boolean changed = true;
        while (changed) {
            changed = false;
            for (int node = 0; node < nodeCount; node++) {
                if (node == graph.entry() || !reachable.get(node)) {
                    continue;
                }
                final BitSet next = new BitSet(nodeCount);
                boolean first = true;
                final int count = graph.predecessorCount(node);
                for (int index = 0; index < count; index++) {
                    final int predecessor = graph.predecessor(node, index);
                    if (!reachable.get(predecessor)) {
                        continue;
                    }
                    if (first) {
                        next.or(dominators[predecessor]);
                        first = false;
                    } else {
                        next.and(dominators[predecessor]);
                    }
                }
                next.set(node);
                if (!next.equals(dominators[node])) {
                    dominators[node] = next;
                    changed = true;
                }
            }
        }

        final int[] result = new int[nodeCount];
        Arrays.fill(result, -1);
        for (int node = 0; node < nodeCount; node++) {
            if (node == graph.entry() || !reachable.get(node)) {
                continue;
            }
            final BitSet strict = (BitSet) dominators[node].clone();
            strict.clear(node);
            int immediate = -1;
            int deepestSize = -1;
            for (int candidate = strict.nextSetBit(0);
                    candidate >= 0;
                    candidate = strict.nextSetBit(candidate + 1)) {
                final int size = dominators[candidate].cardinality();
                if (size > deepestSize) {
                    immediate = candidate;
                    deepestSize = size;
                }
            }
            result[node] = immediate;
        }
        return result;
    }

    /**
     * Checks the frontier definition directly against graph predecessors.
     *
     * @param graph the graph to inspect
     * @param dominators the production result
     * @param iteration the generated-case index for failures
     */
    private static void verifyFrontiers(@NotNull final DirectedGraph graph,
            @NotNull final Dominators dominators,
            final int iteration) {
        for (int candidate = 0; candidate < graph.nodeCount(); candidate++) {
            final int[] actual = dominators.frontier(candidate);
            final int[] expectedWork = new int[graph.nodeCount()];
            int expectedSize = 0;
            if (dominators.isReachable(candidate)) {
                for (int join = 0; join < graph.nodeCount(); join++) {
                    if (!dominators.isReachable(join) || dominators.strictlyDominates(candidate, join)) {
                        continue;
                    }
                    final int count = graph.predecessorCount(join);
                    boolean included = false;
                    for (int index = 0; index < count; index++) {
                        final int predecessor = graph.predecessor(join, index);
                        if (dominators.isReachable(predecessor)
                                && dominators.dominates(candidate, predecessor)) {
                            included = true;
                            break;
                        }
                    }
                    if (included) {
                        expectedWork[expectedSize++] = join;
                    }
                }
            }
            final int[] expected = Arrays.copyOf(expectedWork, expectedSize);
            if (!Arrays.equals(actual, expected)) {
                assertThat(actual)
                        .as("frontier node=%s iteration=%s", candidate, iteration)
                        .containsExactly(expected);
            }
        }
    }

    /**
     * Verifies nested-or-disjoint bodies and node-indexed nesting queries.
     *
     * @param loops the production result
     * @param iteration the generated-case index for failures
     */
    private static void verifyLoopNesting(@NotNull final Loops loops, final int iteration) {
        final BitSet[] bodies = new BitSet[loops.loopCount()];
        for (int loop = 0; loop < loops.loopCount(); loop++) {
            bodies[loop] = toSet(loops.nodes(loop), loops.nodeCount());
            assertThat(bodies[loop].get(loops.header(loop)))
                    .as("header membership loop=%s iteration=%s", loop, iteration)
                    .isTrue();
        }
        for (int first = 0; first < bodies.length; first++) {
            for (int second = first + 1; second < bodies.length; second++) {
                final BitSet intersection = (BitSet) bodies[first].clone();
                intersection.and(bodies[second]);
                final boolean valid = intersection.isEmpty()
                        || containsAll(bodies[first], bodies[second])
                        || containsAll(bodies[second], bodies[first]);
                assertThat(valid)
                        .as("nested-or-disjoint loops %s/%s iteration=%s", first, second, iteration)
                        .isTrue();
            }
        }
        for (int node = 0; node < loops.nodeCount(); node++) {
            int expectedDepth = 0;
            int expectedInnermost = -1;
            int smallest = Integer.MAX_VALUE;
            for (int loop = 0; loop < bodies.length; loop++) {
                if (bodies[loop].get(node)) {
                    expectedDepth++;
                    if (bodies[loop].cardinality() < smallest) {
                        smallest = bodies[loop].cardinality();
                        expectedInnermost = loop;
                    }
                }
            }
            final int checkedNode = node;
            final int checkedDepth = expectedDepth;
            final int checkedInnermost = expectedInnermost;
            assertAll(
                    () -> assertThat(loops.depth(checkedNode)).isEqualTo(checkedDepth),
                    () -> assertThat(loops.innermostLoop(checkedNode)).isEqualTo(checkedInnermost));
        }
    }

    /**
     * Verifies a partition against independent reachability and edge order.
     *
     * @param graph the graph to inspect
     * @param components the production partition
     * @param iteration the generated-case index for failures
     */
    private static void verifyComponents(@NotNull final DirectedGraph graph,
            @NotNull final StronglyConnectedComponents components,
            final int iteration) {
        final boolean[][] reachable = transitiveClosure(graph);
        for (int first = 0; first < graph.nodeCount(); first++) {
            for (int second = 0; second < graph.nodeCount(); second++) {
                final boolean expectedSame = reachable[first][second] && reachable[second][first];
                final boolean actualSame = components.componentOf(first) == components.componentOf(second);
                if (actualSame != expectedSame) {
                    assertThat(actualSame)
                            .as("same component %s/%s iteration=%s", first, second, iteration)
                            .isEqualTo(expectedSame);
                }
            }
            final int count = graph.successorCount(first);
            for (int index = 0; index < count; index++) {
                final int second = graph.successor(first, index);
                if (components.componentOf(first) != components.componentOf(second)) {
                    assertThat(components.componentOf(first))
                            .as("reverse topological edge %s->%s iteration=%s", first, second, iteration)
                            .isGreaterThan(components.componentOf(second));
                }
            }
        }
    }

    /**
     * Computes reachability independently with one iterative search per source.
     *
     * @param graph the graph to inspect
     * @return source-by-target reachability
     */
    @NotNull
    private static boolean[][] transitiveClosure(@NotNull final DirectedGraph graph) {
        final int nodeCount = graph.nodeCount();
        final boolean[][] result = new boolean[nodeCount][nodeCount];
        final int[] stack = new int[nodeCount];
        for (int source = 0; source < nodeCount; source++) {
            int size = 1;
            stack[0] = source;
            result[source][source] = true;
            while (size > 0) {
                final int node = stack[--size];
                final int count = graph.successorCount(node);
                for (int index = 0; index < count; index++) {
                    final int target = graph.successor(node, index);
                    if (!result[source][target]) {
                        result[source][target] = true;
                        stack[size++] = target;
                    }
                }
            }
        }
        return result;
    }

    /**
     * Shuffles each adjacency row independently without changing graph shape.
     *
     * @param rows the source rows
     * @param random the seeded source
     * @return copied and permuted rows
     */
    @NotNull
    private static int[][] permuteRows(@NotNull final int[][] rows, @NotNull final Random random) {
        final int[][] result = new int[rows.length][];
        for (int node = 0; node < rows.length; node++) {
            result[node] = rows[node].clone();
            for (int index = result[node].length - 1; index > 0; index--) {
                final int other = random.nextInt(index + 1);
                final int temporary = result[node][index];
                result[node][index] = result[node][other];
                result[node][other] = temporary;
            }
        }
        return result;
    }

    /**
     * Verifies successor-order-independent natural-loop bodies by header.
     *
     * @param first the original result
     * @param second the permuted result
     * @param iteration the generated-case index for failures
     */
    private static void verifySameLoopBodies(@NotNull final Loops first,
            @NotNull final Loops second,
            final int iteration) {
        assertThat(second.loopCount())
                .as("permuted loop count iteration=%s", iteration)
                .isEqualTo(first.loopCount());
        for (int loop = 0; loop < first.loopCount(); loop++) {
            final int checkedLoop = loop;
            assertAll(
                    () -> assertThat(second.header(checkedLoop)).isEqualTo(first.header(checkedLoop)),
                    () -> assertThat(second.nodes(checkedLoop)).containsExactly(first.nodes(checkedLoop)));
        }
    }

    /**
     * Converts an ascending node array into a membership set.
     *
     * @param nodes the member nodes
     * @param nodeCount the bit-set range
     * @return the corresponding set
     */
    @NotNull
    private static BitSet toSet(@NotNull final int[] nodes, final int nodeCount) {
        final BitSet result = new BitSet(nodeCount);
        for (final int node : nodes) {
            result.set(node);
        }
        return result;
    }

    /**
     * Reports whether one bit set contains another.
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
     * Searches for a path to a real exit while excluding one node.
     *
     * @param graph the terminating graph
     * @param start the path start
     * @param avoided the node paths may not contain
     * @return whether an exit remains reachable
     */
    private static boolean canReachExitAvoiding(@NotNull final DirectedGraph graph,
            final int start,
            final int avoided) {
        if (start == avoided) {
            return false;
        }
        final boolean[] seen = new boolean[graph.nodeCount()];
        final int[] stack = new int[graph.nodeCount()];
        int size = 1;
        stack[0] = start;
        seen[start] = true;
        while (size > 0) {
            final int node = stack[--size];
            final int count = graph.successorCount(node);
            if (count == 0) {
                return true;
            }
            for (int index = 0; index < count; index++) {
                final int target = graph.successor(node, index);
                if (target != avoided && !seen[target]) {
                    seen[target] = true;
                    stack[size++] = target;
                }
            }
        }
        return false;
    }
}
