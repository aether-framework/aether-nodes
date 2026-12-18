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
import java.util.Comparator;
import java.util.Objects;

/**
 * Describes natural loops, their nesting forest and a reducibility verdict.
 *
 * <h2>Usage</h2>
 * Loop discovery reuses forward dominators computed for the same stable graph. Loops are numbered by ascending header,
 * and a node query can move directly to the smallest containing loop.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=loopNesting :
 * final Loops loops = Loops.compute(graph, dominators);
 * final int innerHeader = loops.header(1);
 * final int outer = loops.parent(1);
 * return loops.loopCount() + innerHeader + outer + loops.depth(3);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * A natural-loop header dominates every source of a back edge entering it. Bodies from multiple back edges to the same
 * header are merged. Loop nodes are ascending and include the header; parents form a strict containment forest.
 * {@link #depth(int)} counts containing loops, while {@link #innermostLoop(int)} returns the smallest one.
 *
 * <p>A graph is reducible exactly when every retreating edge between reachable nodes is a back edge. Irreducible edges
 * are packed as {@code ((long) from << 32) | to}, sorted, deduplicated and returned as a fresh array. The verdict is
 * independent of successor order. The particular reported edge set depends on the successor order used by depth-first
 * traversal, so a different order can report a different non-empty set for the same irreducible graph shape.
 *
 * <p>The supplied dominators must have been computed from the same graph instance or an identical stable graph.
 * Node-count, root and post-dominator mismatches are rejected, but equal dimensions cannot prove graph identity.
 * Unreachable cycles do not form natural loops.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Every returned array is a fresh copy.
 *
 * <h2>Performance</h2>
 * Construction takes {@code O(loopCount * (nodeCount + edgeCount))} worst-case time and uses iterative worklists.
 * The cancellable overload polls at least every 4,096 examined edges or worklist steps.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Dominators
 */
@Debug.Renderer(text = "toString()")
public final class Loops {

    /**
     * Defines the valid node range.
     */
    private final int nodeCount;

    /**
     * Stores loop headers in strictly ascending order.
     */
    @NotNull
    private final int[] headers;

    /**
     * Stores parent loop indices or minus one.
     */
    @NotNull
    private final int[] parents;

    /**
     * Stores the first body slot of each loop and one terminal slot.
     */
    @NotNull
    private final int[] loopStart;

    /**
     * Stores loop bodies in ascending node order.
     */
    @NotNull
    private final int[] loopNodes;

    /**
     * Stores the smallest containing loop for each node or minus one.
     */
    @NotNull
    private final int[] innermost;

    /**
     * Stores the number of containing loops for each node.
     */
    @NotNull
    private final int[] depth;

    /**
     * Stores sorted, deduplicated retreating edges that are not back edges.
     */
    @NotNull
    private final long[] irreducible;

    /**
     * Takes ownership of a complete natural-loop representation.
     *
     * @param nodeCount the graph node count
     * @param headers ascending loop headers
     * @param parents parent loop indices
     * @param loopStart loop body boundaries
     * @param loopNodes flattened ascending loop bodies
     * @param innermost smallest containing loop by node
     * @param depth containing-loop counts by node
     * @param irreducible packed irreducible edges
     */
    private Loops(final int nodeCount,
            @NotNull final int[] headers,
            @NotNull final int[] parents,
            @NotNull final int[] loopStart,
            @NotNull final int[] loopNodes,
            @NotNull final int[] innermost,
            @NotNull final int[] depth,
            @NotNull final long[] irreducible) {
        this.nodeCount = nodeCount;
        this.headers = headers;
        this.parents = parents;
        this.loopStart = loopStart;
        this.loopNodes = loopNodes;
        this.innermost = innermost;
        this.depth = depth;
        this.irreducible = irreducible;
    }

    /**
     * Computes natural loops and reducibility without cancellation.
     *
     * @param graph the stable graph to inspect
     * @param dominators forward dominators computed from the same graph
     * @return a new natural-loop result
     * @throws NullPointerException if either argument is {@code null}
     * @throws IllegalArgumentException if graph invariants or dominator dimensions do not match
     */
    @NotNull
    @Contract("_, _ -> new")
    public static Loops compute(@NotNull final DirectedGraph graph,
            @NotNull final Dominators dominators) {
        return compute(graph, dominators, Cancellation.NONE);
    }

    /**
     * Computes natural loops and reducibility with bounded cancellation polling.
     *
     * @param graph the stable graph to inspect
     * @param dominators forward dominators computed from the same graph
     * @param cancellation the token polled during edge scans and backward worklists
     * @return a new natural-loop result
     * @throws NullPointerException if any argument is {@code null}
     * @throws IllegalArgumentException if graph invariants or dominator dimensions do not match
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static Loops compute(@NotNull final DirectedGraph graph,
            @NotNull final Dominators dominators,
            @NotNull final Cancellation cancellation) {
        GraphChecks.requireGraph(graph);
        Objects.requireNonNull(dominators, "dominators");
        Objects.requireNonNull(cancellation, "cancellation");
        if (dominators.isPostDominators()) {
            throw new IllegalArgumentException("dominators must describe forward dominance");
        }
        if (dominators.nodeCount() != graph.nodeCount()) {
            throw new IllegalArgumentException("dominator nodeCount " + dominators.nodeCount()
                    + " does not match graph nodeCount " + graph.nodeCount());
        }
        if (dominators.root() != graph.entry()) {
            throw new IllegalArgumentException("dominator root " + dominators.root()
                    + " does not match graph entry " + graph.entry());
        }

        final GraphOrder order = GraphOrder.of(graph, cancellation);
        final int edgeCount = GraphChecks.edgeCount(graph, cancellation);
        GraphChecks.validatePredecessors(graph, cancellation);
        final int nodeCount = graph.nodeCount();
        final boolean[] isHeader = new boolean[nodeCount];
        final long[] irreducibleWork = new long[edgeCount];
        int irreducibleCount = 0;
        long work = 0L;
        for (int source = 0; source < nodeCount; source++) {
            if (work != 0L && work % GraphChecks.CHECK_INTERVAL == 0L) {
                cancellation.checkCancelled();
            }
            work++;
            if (!order.isReachable(source)) {
                continue;
            }
            final int count = graph.successorCount(source);
            for (int index = 0; index < count; index++) {
                if (work != 0L && work % GraphChecks.CHECK_INTERVAL == 0L) {
                    cancellation.checkCancelled();
                }
                final int target = GraphChecks.requireSuccessor(
                        graph.successor(source, index), source, index, nodeCount);
                if (order.isReachable(target)) {
                    final boolean backEdge = dominators.dominates(target, source);
                    if (backEdge) {
                        isHeader[target] = true;
                    } else if (order.isRetreating(source, target)) {
                        irreducibleWork[irreducibleCount++] = ((long) source << 32) | target;
                    }
                }
                work++;
            }
        }

        int loopCount = 0;
        for (int node = 0; node < nodeCount; node++) {
            if (work % GraphChecks.CHECK_INTERVAL == 0L) {
                cancellation.checkCancelled();
            }
            work++;
            if (isHeader[node]) {
                loopCount++;
            }
        }
        final int[] headers = new int[loopCount];
        int headerCursor = 0;
        for (int node = 0; node < nodeCount; node++) {
            if (work % GraphChecks.CHECK_INTERVAL == 0L) {
                cancellation.checkCancelled();
            }
            work++;
            if (isHeader[node]) {
                headers[headerCursor++] = node;
            }
        }

        final int[][] bodies = new int[loopCount][];
        final int[] stamp = new int[nodeCount];
        Arrays.fill(stamp, -1);
        final int[] stack = new int[nodeCount];
        final int[] depth = new int[nodeCount];
        for (int loop = 0; loop < loopCount; loop++) {
            final int header = headers[loop];
            stamp[header] = loop;
            int bodySize = 1;
            int stackSize = 0;
            for (int source = 0; source < nodeCount; source++) {
                if (work % GraphChecks.CHECK_INTERVAL == 0L) {
                    cancellation.checkCancelled();
                }
                work++;
                if (!order.isReachable(source)) {
                    continue;
                }
                final int count = graph.successorCount(source);
                for (int index = 0; index < count; index++) {
                    final int target = GraphChecks.requireSuccessor(
                            graph.successor(source, index), source, index, nodeCount);
                    if (target == header && dominators.dominates(header, source) && source != header
                            && stamp[source] != loop) {
                        stamp[source] = loop;
                        bodySize++;
                        stack[stackSize++] = source;
                    }
                    work++;
                    if (work % GraphChecks.CHECK_INTERVAL == 0L) {
                        cancellation.checkCancelled();
                    }
                }
            }
            while (stackSize > 0) {
                if (work % GraphChecks.CHECK_INTERVAL == 0L) {
                    cancellation.checkCancelled();
                }
                work++;
                final int node = stack[--stackSize];
                final int count = graph.predecessorCount(node);
                for (int index = 0; index < count; index++) {
                    final int predecessor = GraphChecks.requirePredecessor(
                            graph.predecessor(node, index), node, index, nodeCount);
                    if (order.isReachable(predecessor) && stamp[predecessor] != loop) {
                        stamp[predecessor] = loop;
                        bodySize++;
                        stack[stackSize++] = predecessor;
                    }
                    work++;
                    if (work % GraphChecks.CHECK_INTERVAL == 0L) {
                        cancellation.checkCancelled();
                    }
                }
            }
            final int[] body = new int[bodySize];
            int bodyCursor = 0;
            for (int node = 0; node < nodeCount; node++) {
                if (work % GraphChecks.CHECK_INTERVAL == 0L) {
                    cancellation.checkCancelled();
                }
                work++;
                if (stamp[node] == loop) {
                    body[bodyCursor++] = node;
                    depth[node]++;
                }
            }
            bodies[loop] = body;
        }

        final Integer[] nestingOrder = new Integer[loopCount];
        for (int loop = 0; loop < loopCount; loop++) {
            if (work % GraphChecks.CHECK_INTERVAL == 0L) {
                cancellation.checkCancelled();
            }
            work++;
            nestingOrder[loop] = loop;
        }
        Arrays.sort(
                nestingOrder,
                Comparator.<Integer>comparingInt(loop -> bodies[loop].length)
                        .reversed()
                        .thenComparingInt(loop -> headers[loop]));
        cancellation.checkCancelled();
        final int[] parents = new int[loopCount];
        Arrays.fill(parents, -1);
        final int[] innermost = new int[nodeCount];
        Arrays.fill(innermost, -1);
        for (final int loop : nestingOrder) {
            parents[loop] = innermost[headers[loop]];
            for (final int node : bodies[loop]) {
                if (work % GraphChecks.CHECK_INTERVAL == 0L) {
                    cancellation.checkCancelled();
                }
                work++;
                innermost[node] = loop;
            }
        }

        Arrays.sort(irreducibleWork, 0, irreducibleCount);
        int uniqueCount = 0;
        for (int index = 0; index < irreducibleCount; index++) {
            if (work % GraphChecks.CHECK_INTERVAL == 0L) {
                cancellation.checkCancelled();
            }
            work++;
            if (index == 0 || irreducibleWork[index] != irreducibleWork[index - 1]) {
                irreducibleWork[uniqueCount++] = irreducibleWork[index];
            }
        }
        final long[] irreducible = Arrays.copyOf(irreducibleWork, uniqueCount);
        final int[] loopStart = new int[loopCount + 1];
        for (int loop = 0; loop < loopCount; loop++) {
            if (work % GraphChecks.CHECK_INTERVAL == 0L) {
                cancellation.checkCancelled();
            }
            work++;
            loopStart[loop + 1] = loopStart[loop] + bodies[loop].length;
        }
        final int[] loopNodes = new int[loopStart[loopCount]];
        for (int loop = 0; loop < loopCount; loop++) {
            for (int index = 0; index < bodies[loop].length; index++) {
                if (work % GraphChecks.CHECK_INTERVAL == 0L) {
                    cancellation.checkCancelled();
                }
                work++;
                loopNodes[loopStart[loop] + index] = bodies[loop][index];
            }
        }
        return new Loops(nodeCount, headers, parents, loopStart, loopNodes, innermost, depth, irreducible);
    }

    /**
     * Returns the graph node count used by node queries.
     *
     * @return the graph node count
     */
    @Range(from = 1, to = Integer.MAX_VALUE)
    public int nodeCount() {
        return this.nodeCount;
    }

    /**
     * Returns the number of natural loops.
     *
     * @return the length of the ascending header sequence
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int loopCount() {
        return this.headers.length;
    }

    /**
     * Returns a loop's header.
     *
     * @param loop the loop index
     * @return the header node; headers increase strictly with {@code loop}
     * @throws IndexOutOfBoundsException if {@code loop} is outside {@code [0, loopCount())}
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int header(final int loop) {
        return this.headers[Objects.checkIndex(loop, this.headers.length)];
    }

    /**
     * Returns the immediately containing loop.
     *
     * @param loop the loop index
     * @return the parent loop index, or {@code -1} for a top-level loop
     * @throws IndexOutOfBoundsException if {@code loop} is outside {@code [0, loopCount())}
     */
    public int parent(final int loop) {
        return this.parents[Objects.checkIndex(loop, this.parents.length)];
    }

    /**
     * Returns a loop's body in ascending node order.
     *
     * @param loop the loop index
     * @return a fresh body array that includes {@link #header(int)}
     * @throws IndexOutOfBoundsException if {@code loop} is outside {@code [0, loopCount())}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public int[] nodes(final int loop) {
        final int checked = Objects.checkIndex(loop, this.headers.length);
        return Arrays.copyOfRange(this.loopNodes, this.loopStart[checked], this.loopStart[checked + 1]);
    }

    /**
     * Returns the smallest natural loop containing a node.
     *
     * @param node the node to query
     * @return the innermost loop index, or {@code -1} outside every natural loop
     * @throws IndexOutOfBoundsException if {@code node} is outside {@code [0, nodeCount())}
     */
    public int innermostLoop(final int node) {
        return this.innermost[GraphChecks.requireNode(node, this.nodeCount)];
    }

    /**
     * Returns the number of natural-loop bodies containing a node.
     *
     * @param node the node to query
     * @return zero outside every natural loop, otherwise the nesting depth
     * @throws IndexOutOfBoundsException if {@code node} is outside {@code [0, nodeCount())}
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int depth(final int node) {
        return this.depth[GraphChecks.requireNode(node, this.nodeCount)];
    }

    /**
     * Reports whether every reachable retreating edge is a back edge.
     *
     * @return {@code true} exactly when {@link #irreducibleEdges()} is empty
     */
    @Contract(pure = true)
    public boolean isReducible() {
        return this.irreducible.length == 0;
    }

    /**
     * Returns sorted retreating edges whose targets do not dominate their sources.
     *
     * @return a fresh array of packed, deduplicated edge pairs
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public long[] irreducibleEdges() {
        return this.irreducible.clone();
    }

    /**
     * Compares every exposed natural-loop and reducibility property structurally.
     *
     * @param object the candidate result
     * @return whether both results contain the same loop forest and irreducible edges
     */
    @Override
    public boolean equals(@Nullable final Object object) {
        return this == object
                || (object instanceof Loops other
                && this.nodeCount == other.nodeCount
                && Arrays.equals(this.headers, other.headers)
                && Arrays.equals(this.parents, other.parents)
                && Arrays.equals(this.loopStart, other.loopStart)
                && Arrays.equals(this.loopNodes, other.loopNodes)
                && Arrays.equals(this.innermost, other.innermost)
                && Arrays.equals(this.depth, other.depth)
                && Arrays.equals(this.irreducible, other.irreducible));
    }

    /**
     * Returns the structural hash corresponding to {@link #equals(Object)}.
     *
     * @return the structural hash code
     */
    @Override
    public int hashCode() {
        int result = Integer.hashCode(this.nodeCount);
        result = 31 * result + Arrays.hashCode(this.headers);
        result = 31 * result + Arrays.hashCode(this.parents);
        result = 31 * result + Arrays.hashCode(this.loopStart);
        result = 31 * result + Arrays.hashCode(this.loopNodes);
        result = 31 * result + Arrays.hashCode(this.innermost);
        result = 31 * result + Arrays.hashCode(this.depth);
        return 31 * result + Arrays.hashCode(this.irreducible);
    }

    /**
     * Returns a bounded summary without listing loops or edges.
     *
     * @return the node count, loop count and reducibility verdict
     */
    @NotNull
    @Override
    public String toString() {
        return "Loops[nodeCount=" + this.nodeCount + ", loopCount=" + this.headers.length
                + ", reducible=" + this.isReducible() + "]";
    }
}
