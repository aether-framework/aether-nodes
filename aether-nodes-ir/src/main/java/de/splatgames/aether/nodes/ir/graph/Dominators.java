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

import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Arrays;
import java.util.Objects;

/**
 * Computes and queries a dominator tree, a post-dominator tree and their frontiers.
 *
 * <h2>Usage</h2>
 * Forward dominators describe which nodes lie on every path from the entry. Tree queries use dense node identifiers and
 * return {@code -1} when no covered node exists.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=dominatorTree :
 * final Dominators dominators = Dominators.compute(graph);
 * final int immediate = dominators.idom(3);
 * final boolean dominated = dominators.dominates(1, 3);
 * return immediate + dominators.depth(3) + (dominated ? 1 : 0);
 * }
 * <!-- @formatter:on -->
 *
 * Dominance frontiers are computed lazily for callers that need join points.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=dominanceFrontier :
 * final int[] frontier = dominators.frontier(3);
 * return frontier.length;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * {@link #compute(DirectedGraph)} covers nodes reachable from the graph entry and uses that entry as the root.
 * {@link #computePost(DirectedGraph)} adds a virtual exit at the original {@code graph.nodeCount()} index, covers the
 * forward-reachable nodes plus that exit, and uses the virtual exit as the root. Every use of "dominates" means
 * "post-dominates" when {@link #isPostDominators()} is {@code true}.
 *
 * <p>The immediate dominator is {@code -1} for the root and for an uncovered node. {@link #isReachable(int)}
 * distinguishes those cases. Dominance is reflexive for covered nodes and false if either argument is uncovered.
 * Children and frontier rows are ascending and returned as fresh arrays.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe apart from a benign lazy frontier cache. Two threads may build the frontier
 * table concurrently; every build has the same result, and one fully built table is published with a volatile write.
 *
 * <h2>Performance</h2>
 * Forward construction uses iterative reverse-postorder refinement with {@code O(nodeCount^2)} worst-case time.
 * Dominance tests take {@code O(1)} time. Post-dominator construction may take
 * {@code O(nodeCount * (nodeCount + edgeCount))} time while covering exitless regions; one virtual edge per exitless
 * loop is the normal case. Frontier construction takes {@code O(nodeCount + sum(frontier sizes))} time and may be
 * quadratic. Cancellable operations poll at least every 4,096 visited nodes or edges.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Loops
 */
@Debug.Renderer(text = "toString()")
public final class Dominators {

    /**
     * Defines the result index space, including a virtual exit for post-dominators.
     */
    private final int nodeCount;

    /**
     * Identifies the tree root.
     */
    private final int root;

    /**
     * Distinguishes post-dominance semantics from forward dominance semantics.
     */
    private final boolean postDominators;

    /**
     * Stores immediate dominators, with minus one for the root and uncovered nodes.
     */
    @NotNull
    private final int[] idom;

    /**
     * Stores the first child slot of each node and one terminal slot.
     */
    @NotNull
    private final int[] childStart;

    /**
     * Stores dominator-tree children in ascending node order.
     */
    @NotNull
    private final int[] childNode;

    /**
     * Stores tree depth, with minus one for uncovered nodes.
     */
    @NotNull
    private final int[] depth;

    /**
     * Stores inclusive preorder interval starts, with minus one for uncovered nodes.
     */
    @NotNull
    private final int[] enter;

    /**
     * Stores inclusive preorder interval ends, with minus one for uncovered nodes.
     */
    @NotNull
    private final int[] exit;

    /**
     * Stores immutable predecessor-row boundaries for lazy frontier construction.
     */
    @NotNull
    private final int[] predecessorStart;

    /**
     * Stores immutable predecessor sources for lazy frontier construction.
     */
    @NotNull
    private final int[] predecessorSource;

    /**
     * Publishes the derived frontier table after a complete build.
     */
    @Nullable
    private volatile int[][] frontiers;

    /**
     * Takes ownership of a complete dominator-tree representation.
     *
     * @param nodeCount the result node count
     * @param root the tree root
     * @param postDominators whether the tree describes post-dominance
     * @param idom immediate dominators by node
     * @param childStart child row boundaries
     * @param childNode flattened child nodes
     * @param depth depths by node
     * @param enter preorder interval starts
     * @param exit preorder interval ends
     * @param predecessorStart predecessor row boundaries for frontiers
     * @param predecessorSource flattened predecessor sources for frontiers
     */
    private Dominators(final int nodeCount,
            final int root,
            final boolean postDominators,
            @NotNull final int[] idom,
            @NotNull final int[] childStart,
            @NotNull final int[] childNode,
            @NotNull final int[] depth,
            @NotNull final int[] enter,
            @NotNull final int[] exit,
            @NotNull final int[] predecessorStart,
            @NotNull final int[] predecessorSource) {
        this.nodeCount = nodeCount;
        this.root = root;
        this.postDominators = postDominators;
        this.idom = idom;
        this.childStart = childStart;
        this.childNode = childNode;
        this.depth = depth;
        this.enter = enter;
        this.exit = exit;
        this.predecessorStart = predecessorStart;
        this.predecessorSource = predecessorSource;
    }

    /**
     * Computes forward dominators without cancellation.
     *
     * @param graph the stable graph to analyse
     * @return a new forward-dominator result
     * @throws NullPointerException if {@code graph} is {@code null}
     * @throws IllegalArgumentException if a graph invariant is violated
     * @throws IllegalStateException if refinement exceeds the convergence cap or an inconsistent predecessor relation
     *                               leaves a reachable node without an immediate dominator
     */
    @NotNull
    @Contract("_ -> new")
    public static Dominators compute(@NotNull final DirectedGraph graph) {
        return compute(graph, Cancellation.NONE);
    }

    /**
     * Computes forward dominators with bounded cancellation polling.
     *
     * @param graph the stable graph to analyse
     * @param cancellation the token polled during validation and every refinement pass
     * @return a new forward-dominator result
     * @throws NullPointerException if either argument is {@code null}
     * @throws IllegalArgumentException if a graph invariant is violated
     * @throws IllegalStateException if refinement exceeds the convergence cap or an inconsistent predecessor relation
     *                               leaves a reachable node without an immediate dominator
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    @Contract("_, _ -> new")
    public static Dominators compute(@NotNull final DirectedGraph graph,
            @NotNull final Cancellation cancellation) {
        GraphChecks.requireGraph(graph);
        Objects.requireNonNull(cancellation, "cancellation");
        final GraphOrder order = GraphOrder.of(graph, cancellation);
        final int edgeCount = GraphChecks.edgeCount(graph, cancellation);
        GraphChecks.validatePredecessors(graph, cancellation);
        final int[][] predecessors = copyPredecessors(graph, edgeCount, cancellation);
        return computeCore(
                graph,
                order,
                graph.entry(),
                false,
                predecessors[0],
                predecessors[1],
                cancellation);
    }

    /**
     * Computes post-dominators rooted at a virtual exit without cancellation.
     *
     * @param graph the stable forward graph to analyse
     * @return a new post-dominator result covering forward-reachable nodes and the virtual exit
     * @throws NullPointerException if {@code graph} is {@code null}
     * @throws IllegalArgumentException if a graph invariant is violated
     * @throws IllegalStateException if refinement exceeds the convergence cap or an inconsistent predecessor relation
     *                               leaves a reachable node without an immediate dominator
     */
    @NotNull
    @Contract("_ -> new")
    public static Dominators computePost(@NotNull final DirectedGraph graph) {
        return computePost(graph, Cancellation.NONE);
    }

    /**
     * Computes post-dominators rooted at a virtual exit with bounded cancellation polling.
     *
     * <p>Forward-reachable nodes that cannot reach a real exit receive deterministic virtual-exit edges. Nodes
     * unreachable from the forward entry remain uncovered.
     *
     * @param graph the stable forward graph to analyse
     * @param cancellation the token polled during reversal, coverage and refinement
     * @return a new post-dominator result covering forward-reachable nodes and the virtual exit
     * @throws NullPointerException if either argument is {@code null}
     * @throws IllegalArgumentException if a graph invariant is violated or no virtual-exit index can be represented
     * @throws IllegalStateException if refinement exceeds the convergence cap or an inconsistent predecessor relation
     *                               leaves a reachable node without an immediate dominator
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    @Contract("_, _ -> new")
    public static Dominators computePost(@NotNull final DirectedGraph graph,
            @NotNull final Cancellation cancellation) {
        GraphChecks.requireGraph(graph);
        Objects.requireNonNull(cancellation, "cancellation");
        final GraphOrder forwardOrder = GraphOrder.of(graph, cancellation);
        GraphChecks.edgeCount(graph, cancellation);
        GraphChecks.validatePredecessors(graph, cancellation);
        if (graph.nodeCount() == Integer.MAX_VALUE) {
            throw new IllegalArgumentException("nodeCount leaves no integer index for the virtual exit");
        }
        final DirectedGraph reversed = createPostGraph(graph, forwardOrder, cancellation);
        final GraphOrder reverseOrder = GraphOrder.of(reversed, cancellation);
        final int edgeCount = GraphChecks.edgeCount(reversed, cancellation);
        final int[][] predecessors = copyPredecessors(reversed, edgeCount, cancellation);
        return computeCore(
                reversed,
                reverseOrder,
                reversed.entry(),
                true,
                predecessors[0],
                predecessors[1],
                cancellation);
    }

    /**
     * Returns the number of node indices covered by the result space.
     *
     * @return the original graph node count, plus one for post-dominators
     */
    @Range(from = 1, to = Integer.MAX_VALUE)
    public int nodeCount() {
        return this.nodeCount;
    }

    /**
     * Returns the tree root.
     *
     * @return the graph entry for forward dominators or the virtual exit for post-dominators
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int root() {
        return this.root;
    }

    /**
     * Reports whether all dominance queries have post-dominance meaning.
     *
     * @return {@code true} for a result created by {@link #computePost(DirectedGraph)}
     */
    @Contract(pure = true)
    public boolean isPostDominators() {
        return this.postDominators;
    }

    /**
     * Reports whether a node belongs to the computed tree.
     *
     * @param node the node to test
     * @return {@code true} for a covered node, including the root
     * @throws IndexOutOfBoundsException if {@code node} is outside {@code [0, nodeCount())}
     */
    public boolean isReachable(final int node) {
        return this.enter[GraphChecks.requireNode(node, this.nodeCount)] >= 0;
    }

    /**
     * Returns a node's immediate dominator.
     *
     * @param node the covered or uncovered node to query
     * @return the immediate dominator, or {@code -1} for the root or an uncovered node
     * @throws IndexOutOfBoundsException if {@code node} is outside {@code [0, nodeCount())}
     */
    public int idom(final int node) {
        return this.idom[GraphChecks.requireNode(node, this.nodeCount)];
    }

    /**
     * Reports whether one node dominates another.
     *
     * @param a the prospective dominator
     * @param b the prospective dominated node
     * @return {@code true} when both are covered and every root-to-{@code b} path contains {@code a}
     * @throws IndexOutOfBoundsException if either node is outside {@code [0, nodeCount())}
     */
    public boolean dominates(final int a, final int b) {
        final int checkedA = GraphChecks.requireNode(a, this.nodeCount);
        final int checkedB = GraphChecks.requireNode(b, this.nodeCount);
        return this.enter[checkedA] >= 0
                && this.enter[checkedB] >= 0
                && this.enter[checkedA] <= this.enter[checkedB]
                && this.exit[checkedB] <= this.exit[checkedA];
    }

    /**
     * Reports whether one node dominates a distinct node.
     *
     * @param a the prospective strict dominator
     * @param b the prospective dominated node
     * @return {@code true} when {@code a != b} and {@link #dominates(int, int)} is true
     * @throws IndexOutOfBoundsException if either node is outside {@code [0, nodeCount())}
     */
    public boolean strictlyDominates(final int a, final int b) {
        final int checkedA = GraphChecks.requireNode(a, this.nodeCount);
        final int checkedB = GraphChecks.requireNode(b, this.nodeCount);
        return checkedA != checkedB && this.dominates(checkedA, checkedB);
    }

    /**
     * Returns the deepest node that dominates both arguments.
     *
     * @param a the first node
     * @param b the second node
     * @return the nearest common dominator, or {@code -1} if either node is uncovered
     * @throws IndexOutOfBoundsException if either node is outside {@code [0, nodeCount())}
     */
    public int nearestCommonDominator(final int a, final int b) {
        int first = GraphChecks.requireNode(a, this.nodeCount);
        int second = GraphChecks.requireNode(b, this.nodeCount);
        if (!this.isReachable(first) || !this.isReachable(second)) {
            return -1;
        }
        while (this.depth[first] > this.depth[second]) {
            first = this.idom[first];
        }
        while (this.depth[second] > this.depth[first]) {
            second = this.idom[second];
        }
        while (first != second) {
            first = this.idom[first];
            second = this.idom[second];
        }
        return first;
    }

    /**
     * Returns a node's direct dominator-tree children in ascending node order.
     *
     * @param node the covered or uncovered node to query
     * @return a fresh child array, empty for a leaf or uncovered node
     * @throws IndexOutOfBoundsException if {@code node} is outside {@code [0, nodeCount())}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public int[] children(final int node) {
        final int checked = GraphChecks.requireNode(node, this.nodeCount);
        return Arrays.copyOfRange(this.childNode, this.childStart[checked], this.childStart[checked + 1]);
    }

    /**
     * Returns a node's depth in the dominator tree.
     *
     * @param node the covered or uncovered node to query
     * @return zero for the root, the parent depth plus one for another covered node, or {@code -1} when uncovered
     * @throws IndexOutOfBoundsException if {@code node} is outside {@code [0, nodeCount())}
     */
    public int depth(final int node) {
        return this.depth[GraphChecks.requireNode(node, this.nodeCount)];
    }

    /**
     * Returns a node's dominance frontier in ascending order.
     *
     * <p>The first call computes every row without cancellation. Call
     * {@link #precomputeFrontiers(Cancellation)} first when the potentially quadratic work must be cancellable.
     *
     * @param node the covered or uncovered node to query
     * @return a fresh frontier array, empty for an uncovered node
     * @throws IndexOutOfBoundsException if {@code node} is outside {@code [0, nodeCount())}
     * @throws IllegalStateException if an internal frontier build completes without publishing its table
     */
    @NotNull
    @Contract("_ -> new")
    public int[] frontier(final int node) {
        final int checked = GraphChecks.requireNode(node, this.nodeCount);
        this.precomputeFrontiers(Cancellation.NONE);
        final int[][] published = this.frontiers;
        if (published == null) {
            throw new IllegalStateException("frontier table was not published");
        }
        return published[checked].clone();
    }

    /**
     * Computes and caches every dominance-frontier row under a cancellation token.
     *
     * <p>The operation is idempotent. Cancellation propagates and leaves the cache empty, so a later call restarts the
     * complete computation.
     *
     * @param cancellation the token polled at least every 4,096 examined predecessors or tree steps
     * @throws NullPointerException if {@code cancellation} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    public void precomputeFrontiers(@NotNull final Cancellation cancellation) {
        Objects.requireNonNull(cancellation, "cancellation");
        if (this.frontiers != null) {
            return;
        }
        cancellation.checkCancelled();
        final int[][] computed = this.buildFrontiers(cancellation);
        this.frontiers = computed;
    }

    /**
     * Compares every result input that can affect exposed tree or frontier queries structurally.
     *
     * <p>Equality requires the same predecessor relation because it determines the exposed frontier rows even when two
     * results have identical dominator-tree edges.
     *
     * @param object the candidate result
     * @return whether both results have equal tree and predecessor-relation inputs
     */
    @Override
    public boolean equals(@Nullable final Object object) {
        return this == object
                || (object instanceof Dominators other
                && this.nodeCount == other.nodeCount
                && this.root == other.root
                && this.postDominators == other.postDominators
                && Arrays.equals(this.idom, other.idom)
                && Arrays.equals(this.predecessorStart, other.predecessorStart)
                && Arrays.equals(this.predecessorSource, other.predecessorSource));
    }

    /**
     * Returns the structural hash corresponding to {@link #equals(Object)}.
     *
     * @return the structural hash code
     */
    @Override
    public int hashCode() {
        int result = Integer.hashCode(this.nodeCount);
        result = 31 * result + Integer.hashCode(this.root);
        result = 31 * result + Boolean.hashCode(this.postDominators);
        result = 31 * result + Arrays.hashCode(this.idom);
        result = 31 * result + Arrays.hashCode(this.predecessorStart);
        return 31 * result + Arrays.hashCode(this.predecessorSource);
    }

    /**
     * Returns a bounded summary without listing tree edges.
     *
     * @return the node count, root and post-dominator flag
     */
    @NotNull
    @Override
    public String toString() {
        return "Dominators[nodeCount=" + this.nodeCount + ", root=" + this.root
                + ", post=" + this.postDominators + "]";
    }

    /**
     * Runs bounded reverse-postorder refinement and builds tree query arrays.
     *
     * @param graph the graph whose predecessor rows drive refinement
     * @param order the root-reachable reverse postorder
     * @param root the tree root
     * @param postDominators whether the result has post-dominance semantics
     * @param predecessorStart immutable predecessor row boundaries for frontier construction
     * @param predecessorSource immutable predecessor sources for frontier construction
     * @param cancellation the cooperative cancellation token
     * @return a new complete result
     * @throws IllegalArgumentException if a predecessor row changes or reports an invalid node
     * @throws IllegalStateException if refinement exceeds its pass cap or leaves a reachable node uncovered
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    private static Dominators computeCore(@NotNull final DirectedGraph graph,
            @NotNull final GraphOrder order,
            final int root,
            final boolean postDominators,
            @NotNull final int[] predecessorStart,
            @NotNull final int[] predecessorSource,
            @NotNull final Cancellation cancellation) {
        final int nodeCount = graph.nodeCount();
        final int[] reversePostorder = order.reversePostorder();
        final int[] rpoIndex = new int[nodeCount];
        Arrays.fill(rpoIndex, -1);
        for (int index = 0; index < reversePostorder.length; index++) {
            if (index != 0 && index % GraphChecks.CHECK_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            rpoIndex[reversePostorder[index]] = index;
        }
        final int[] doms = new int[nodeCount];
        Arrays.fill(doms, -1);
        doms[root] = root;

        boolean changed = true;
        int pass = 0;
        while (changed) {
            if (pass >= nodeCount + 2L) {
                throw new IllegalStateException(
                        "the dominator computation did not converge; the graph changed during the computation");
            }
            pass++;
            cancellation.checkCancelled();
            changed = false;
            long work = 0L;
            for (int orderIndex = 1; orderIndex < reversePostorder.length; orderIndex++) {
                if (work != 0L && work % GraphChecks.CHECK_INTERVAL == 0L) {
                    cancellation.checkCancelled();
                }
                final int node = reversePostorder[orderIndex];
                final int predecessorCount = graph.predecessorCount(node);
                if (predecessorCount < 0) {
                    throw new IllegalArgumentException(
                            "predecessorCount of node " + node + " is negative: " + predecessorCount);
                }
                int newIdom = -1;
                for (int index = 0; index < predecessorCount; index++) {
                    if (work != 0L && work % GraphChecks.CHECK_INTERVAL == 0L) {
                        cancellation.checkCancelled();
                    }
                    final int predecessor = GraphChecks.requirePredecessor(
                            graph.predecessor(node, index), node, index, nodeCount);
                    work++;
                    if (rpoIndex[predecessor] < 0 || doms[predecessor] < 0) {
                        continue;
                    }
                    newIdom = newIdom < 0
                            ? predecessor
                            : intersect(predecessor, newIdom, doms, rpoIndex, cancellation);
                }
                if (newIdom >= 0 && doms[node] != newIdom) {
                    doms[node] = newIdom;
                    changed = true;
                }
                work++;
            }
        }

        for (final int node : reversePostorder) {
            if (node != root && doms[node] < 0) {
                throw new IllegalStateException("reachable node " + node + " has no immediate dominator");
            }
        }
        doms[root] = -1;
        return createResult(
                nodeCount,
                root,
                postDominators,
                doms,
                reversePostorder.length,
                predecessorStart,
                predecessorSource,
                cancellation);
    }

    /**
     * Intersects two defined dominator chains by reverse-postorder position.
     *
     * @param first the first covered node
     * @param second the second covered node
     * @param doms current immediate dominators with the root self-linked
     * @param rpoIndex reverse-postorder positions
     * @param cancellation the cooperative cancellation token
     * @return the deepest common node in the current trees
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    private static int intersect(final int first,
            final int second,
            @NotNull final int[] doms,
            @NotNull final int[] rpoIndex,
            @NotNull final Cancellation cancellation) {
        int finger1 = first;
        int finger2 = second;
        long work = 0L;
        cancellation.checkCancelled();
        while (finger1 != finger2) {
            while (rpoIndex[finger1] > rpoIndex[finger2]) {
                finger1 = doms[finger1];
                work++;
                if (work % GraphChecks.CHECK_INTERVAL == 0L) {
                    cancellation.checkCancelled();
                }
            }
            while (rpoIndex[finger2] > rpoIndex[finger1]) {
                finger2 = doms[finger2];
                work++;
                if (work % GraphChecks.CHECK_INTERVAL == 0L) {
                    cancellation.checkCancelled();
                }
            }
        }
        return finger1;
    }

    /**
     * Builds child rows, depths and inclusive preorder intervals iteratively.
     *
     * @param nodeCount the result node count
     * @param root the covered root
     * @param postDominators whether the result describes post-dominance
     * @param idom immediate dominators with root and uncovered sentinels
     * @param reachableCount the number of covered nodes
     * @param predecessorStart immutable predecessor row boundaries
     * @param predecessorSource immutable predecessor sources
     * @param cancellation the cooperative cancellation token
     * @return the complete query result
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    private static Dominators createResult(final int nodeCount,
            final int root,
            final boolean postDominators,
            @NotNull final int[] idom,
            final int reachableCount,
            @NotNull final int[] predecessorStart,
            @NotNull final int[] predecessorSource,
            @NotNull final Cancellation cancellation) {
        final int[] childStart = new int[nodeCount + 1];
        long work = 0L;
        cancellation.checkCancelled();
        for (int node = 0; node < nodeCount; node++) {
            if (work != 0L && work % GraphChecks.CHECK_INTERVAL == 0L) {
                cancellation.checkCancelled();
            }
            work++;
            final int parent = idom[node];
            if (parent >= 0) {
                childStart[parent + 1]++;
            }
        }
        for (int node = 0; node < nodeCount; node++) {
            if (work % GraphChecks.CHECK_INTERVAL == 0L) {
                cancellation.checkCancelled();
            }
            work++;
            childStart[node + 1] += childStart[node];
        }
        final int[] childNode = new int[Math.max(0, reachableCount - 1)];
        final int[] cursor = childStart.clone();
        for (int node = 0; node < nodeCount; node++) {
            if (work % GraphChecks.CHECK_INTERVAL == 0L) {
                cancellation.checkCancelled();
            }
            work++;
            final int parent = idom[node];
            if (parent >= 0) {
                childNode[cursor[parent]++] = node;
            }
        }

        final int[] depth = new int[nodeCount];
        final int[] enter = new int[nodeCount];
        final int[] exit = new int[nodeCount];
        Arrays.fill(depth, -1);
        Arrays.fill(enter, -1);
        Arrays.fill(exit, -1);
        final int[] nodeStack = new int[reachableCount];
        final int[] nextChild = new int[reachableCount];
        int stackSize = 1;
        int preorder = 1;
        work = 0L;
        nodeStack[0] = root;
        nextChild[0] = childStart[root];
        depth[root] = 0;
        enter[root] = 0;
        cancellation.checkCancelled();
        while (stackSize > 0) {
            if (work != 0L && work % GraphChecks.CHECK_INTERVAL == 0L) {
                cancellation.checkCancelled();
            }
            final int frame = stackSize - 1;
            final int node = nodeStack[frame];
            final int next = nextChild[frame];
            if (next < childStart[node + 1]) {
                nextChild[frame] = next + 1;
                final int child = childNode[next];
                depth[child] = depth[node] + 1;
                enter[child] = preorder++;
                nodeStack[stackSize] = child;
                nextChild[stackSize] = childStart[child];
                stackSize++;
            } else {
                exit[node] = preorder - 1;
                stackSize--;
            }
            work++;
        }
        return new Dominators(
                nodeCount,
                root,
                postDominators,
                idom,
                childStart,
                childNode,
                depth,
                enter,
                exit,
                predecessorStart,
                predecessorSource);
    }

    /**
     * Copies predecessor rows so lazy frontier computation is independent of caller mutation.
     *
     * @param graph the graph whose predecessor relation is copied
     * @param edgeCount the validated total edge count
     * @param cancellation the cooperative cancellation token
     * @return a pair containing row boundaries and flattened sources
     * @throws IllegalArgumentException if the graph changes while rows are copied
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    private static int[][] copyPredecessors(@NotNull final DirectedGraph graph,
            final int edgeCount,
            @NotNull final Cancellation cancellation) {
        final int nodeCount = graph.nodeCount();
        final int[] start = new int[nodeCount + 1];
        long work = 0L;
        cancellation.checkCancelled();
        for (int node = 0; node < nodeCount; node++) {
            if (work != 0L && work % GraphChecks.CHECK_INTERVAL == 0L) {
                cancellation.checkCancelled();
            }
            work++;
            final int count = graph.predecessorCount(node);
            if (count < 0 || (long) start[node] + count > edgeCount) {
                throw new IllegalArgumentException("the graph changed while predecessor rows were copied");
            }
            start[node + 1] = start[node] + count;
        }
        if (start[nodeCount] != edgeCount) {
            throw new IllegalArgumentException("the graph changed while predecessor rows were copied");
        }
        final int[] source = new int[edgeCount];
        for (int node = 0; node < nodeCount; node++) {
            if (work % GraphChecks.CHECK_INTERVAL == 0L) {
                cancellation.checkCancelled();
            }
            work++;
            final int count = start[node + 1] - start[node];
            for (int index = 0; index < count; index++) {
                if (work != 0L && work % GraphChecks.CHECK_INTERVAL == 0L) {
                    cancellation.checkCancelled();
                }
                source[start[node] + index] = GraphChecks.requirePredecessor(
                        graph.predecessor(node, index), node, index, nodeCount);
                work++;
            }
        }
        return new int[][]{start, source};
    }

    /**
     * Builds the reversed reachable graph with a deterministic virtual exit.
     *
     * @param graph the validated forward graph
     * @param forwardOrder forward reachability and reverse-postorder indices
     * @param cancellation the cooperative cancellation token
     * @return the immutable extended reverse graph
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    private static DirectedGraph createPostGraph(@NotNull final DirectedGraph graph,
            @NotNull final GraphOrder forwardOrder,
            @NotNull final Cancellation cancellation) {
        final int originalCount = graph.nodeCount();
        final int virtualExit = originalCount;
        final int[] reverseCounts = new int[originalCount];
        long work = 0L;
        cancellation.checkCancelled();
        for (int source = 0; source < originalCount; source++) {
            if (work != 0L && work % GraphChecks.CHECK_INTERVAL == 0L) {
                cancellation.checkCancelled();
            }
            work++;
            if (!forwardOrder.isReachable(source)) {
                continue;
            }
            final int count = graph.successorCount(source);
            for (int index = 0; index < count; index++) {
                if (work != 0L && work % GraphChecks.CHECK_INTERVAL == 0L) {
                    cancellation.checkCancelled();
                }
                final int target = GraphChecks.requireSuccessor(
                        graph.successor(source, index), source, index, originalCount);
                if (forwardOrder.isReachable(target)) {
                    reverseCounts[target]++;
                }
                work++;
            }
        }

        final int[][] successors = new int[originalCount + 1][];
        for (int node = 0; node < originalCount; node++) {
            if (work % GraphChecks.CHECK_INTERVAL == 0L) {
                cancellation.checkCancelled();
            }
            work++;
            successors[node] = new int[reverseCounts[node]];
        }
        final int[] cursor = new int[originalCount];
        for (int source = 0; source < originalCount; source++) {
            if (work % GraphChecks.CHECK_INTERVAL == 0L) {
                cancellation.checkCancelled();
            }
            work++;
            if (!forwardOrder.isReachable(source)) {
                continue;
            }
            final int count = graph.successorCount(source);
            for (int index = 0; index < count; index++) {
                final int target = GraphChecks.requireSuccessor(
                        graph.successor(source, index), source, index, originalCount);
                if (forwardOrder.isReachable(target)) {
                    successors[target][cursor[target]++] = source;
                }
                work++;
                if (work % GraphChecks.CHECK_INTERVAL == 0L) {
                    cancellation.checkCancelled();
                }
            }
        }

        final int[] virtualTargets = new int[forwardOrder.reachableCount()];
        int virtualTargetCount = 0;
        for (int node = 0; node < originalCount; node++) {
            if (work % GraphChecks.CHECK_INTERVAL == 0L) {
                cancellation.checkCancelled();
            }
            work++;
            if (forwardOrder.isReachable(node) && graph.successorCount(node) == 0) {
                virtualTargets[virtualTargetCount++] = node;
            }
        }
        final int[] forwardRpo = forwardOrder.reversePostorder();
        while (true) {
            cancellation.checkCancelled();
            final boolean[] covered = reverseReachable(
                    successors,
                    virtualExit,
                    virtualTargets,
                    virtualTargetCount,
                    cancellation);
            int uncovered = -1;
            for (int index = forwardRpo.length - 1; index >= 0; index--) {
                if (work % GraphChecks.CHECK_INTERVAL == 0L) {
                    cancellation.checkCancelled();
                }
                work++;
                final int node = forwardRpo[index];
                if (!covered[node]) {
                    uncovered = node;
                    break;
                }
            }
            if (uncovered < 0) {
                break;
            }
            virtualTargets[virtualTargetCount++] = uncovered;
        }
        successors[virtualExit] = Arrays.copyOf(virtualTargets, virtualTargetCount);
        return DirectedGraph.of(originalCount + 1, virtualExit, successors);
    }

    /**
     * Marks nodes reachable from the virtual exit in a partially built reverse graph.
     *
     * @param successors reverse rows for original nodes and a not-yet-populated virtual row
     * @param virtualExit the virtual root index
     * @param virtualTargets current virtual-exit targets
     * @param virtualTargetCount number of live virtual targets
     * @param cancellation the cooperative cancellation token
     * @return reachability over original nodes plus the virtual exit
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    private static boolean[] reverseReachable(@NotNull final int[][] successors,
            final int virtualExit,
            @NotNull final int[] virtualTargets,
            final int virtualTargetCount,
            @NotNull final Cancellation cancellation) {
        final boolean[] covered = new boolean[virtualExit + 1];
        final int[] stack = new int[virtualExit + 1];
        int size = 1;
        long work = 0L;
        stack[0] = virtualExit;
        covered[virtualExit] = true;
        while (size > 0) {
            if (work != 0L && work % GraphChecks.CHECK_INTERVAL == 0L) {
                cancellation.checkCancelled();
            }
            final int node = stack[--size];
            work++;
            final int count = node == virtualExit ? virtualTargetCount : successors[node].length;
            for (int index = 0; index < count; index++) {
                if (work != 0L && work % GraphChecks.CHECK_INTERVAL == 0L) {
                    cancellation.checkCancelled();
                }
                final int target = node == virtualExit ? virtualTargets[index] : successors[node][index];
                if (!covered[target]) {
                    covered[target] = true;
                    stack[size++] = target;
                }
                work++;
            }
        }
        return covered;
    }

    /**
     * Builds exact-sized ascending frontier rows in two deterministic passes.
     *
     * @param cancellation the cooperative cancellation token
     * @return the complete frontier table
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    private int[][] buildFrontiers(@NotNull final Cancellation cancellation) {
        final int[] counts = new int[this.nodeCount];
        this.walkFrontiers(cancellation, counts, null, null);
        final int[][] rows = new int[this.nodeCount][];
        for (int node = 0; node < this.nodeCount; node++) {
            if (node != 0 && node % GraphChecks.CHECK_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            rows[node] = new int[counts[node]];
        }
        final int[] positions = new int[this.nodeCount];
        this.walkFrontiers(cancellation, counts, rows, positions);
        return rows;
    }

    /**
     * Counts or fills frontier entries using a per-join-point deduplication stamp.
     *
     * @param cancellation the cooperative cancellation token
     * @param counts row counts populated during the counting pass
     * @param rows target rows, or {@code null} for the counting pass
     * @param positions mutable row positions, or {@code null} for the counting pass
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    private void walkFrontiers(@NotNull final Cancellation cancellation,
            @NotNull final int[] counts,
            @Nullable final int[][] rows,
            @Nullable final int[] positions) {
        final int[] lastAdded = new int[this.nodeCount];
        Arrays.fill(lastAdded, -1);
        long work = 0L;
        for (int join = 0; join < this.nodeCount; join++) {
            if (work != 0L && work % GraphChecks.CHECK_INTERVAL == 0L) {
                cancellation.checkCancelled();
            }
            work++;
            if (!this.isReachable(join)) {
                continue;
            }
            int reachablePredecessors = 0;
            for (int slot = this.predecessorStart[join]; slot < this.predecessorStart[join + 1]; slot++) {
                if (this.isReachable(this.predecessorSource[slot])) {
                    reachablePredecessors++;
                }
                work++;
                if (work % GraphChecks.CHECK_INTERVAL == 0L) {
                    cancellation.checkCancelled();
                }
            }
            if (join == this.root) {
                if (reachablePredecessors == 0) {
                    continue;
                }
                for (int slot = this.predecessorStart[join]; slot < this.predecessorStart[join + 1]; slot++) {
                    int runner = this.predecessorSource[slot];
                    if (!this.isReachable(runner)) {
                        continue;
                    }
                    while (true) {
                        if (lastAdded[runner] != join) {
                            lastAdded[runner] = join;
                            if (rows == null) {
                                counts[runner]++;
                            } else {
                                rows[runner][positions[runner]++] = join;
                            }
                        }
                        work++;
                        if (work % GraphChecks.CHECK_INTERVAL == 0L) {
                            cancellation.checkCancelled();
                        }
                        if (runner == this.root) {
                            break;
                        }
                        runner = this.idom[runner];
                    }
                }
            } else if (reachablePredecessors >= 2) {
                final int stop = this.idom[join];
                for (int slot = this.predecessorStart[join]; slot < this.predecessorStart[join + 1]; slot++) {
                    int runner = this.predecessorSource[slot];
                    if (!this.isReachable(runner)) {
                        continue;
                    }
                    while (runner != stop) {
                        if (lastAdded[runner] != join) {
                            lastAdded[runner] = join;
                            if (rows == null) {
                                counts[runner]++;
                            } else {
                                rows[runner][positions[runner]++] = join;
                            }
                        }
                        runner = this.idom[runner];
                        work++;
                        if (work % GraphChecks.CHECK_INTERVAL == 0L) {
                            cancellation.checkCancelled();
                        }
                    }
                }
            }
        }
    }
}
