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
 * Captures deterministic depth-first postorder and reverse postorder from a graph entry.
 *
 * <h2>Usage</h2>
 * Successors are visited in their graph-defined index order. The resulting reverse postorder begins with the entry and
 * is suitable for forward iterative analyses.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=graphOrder :
 * final GraphOrder order = GraphOrder.of(graph);
 * final int[] reversePostorder = order.reversePostorder();
 * return reversePostorder.length + (order.isRetreating(3, 1) ? 1 : 0);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * Only nodes reachable from {@link DirectedGraph#entry()} appear in either order. Postorder lists a node when its
 * depth-first visit finishes; reverse postorder is the exact reverse. {@link #rpoIndex(int)} returns {@code -1} for an
 * unreachable node. A retreating-edge query compares the order only and does not verify that the queried edge exists.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Every returned array is a fresh copy.
 *
 * <h2>Performance</h2>
 * Construction takes {@code O(nodeCount + edgeCount)} time and {@code O(nodeCount)} extra memory. Traversal is
 * iterative, and the cancellable overload polls at least every 4,096 visited nodes or edges.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Dominators
 */
@Debug.Renderer(text = "toString()")
public final class GraphOrder {

    /**
     * Defines bounds for every node query.
     */
    private final int nodeCount;

    /**
     * Stores reachable nodes in depth-first completion order.
     */
    @NotNull
    private final int[] postorder;

    /**
     * Maps a node to its reverse-postorder position or minus one.
     */
    @NotNull
    private final int[] rpoIndex;

    /**
     * Takes ownership of arrays produced by one completed traversal.
     *
     * @param nodeCount the graph node count
     * @param postorder reachable nodes in completion order
     * @param rpoIndex reverse-postorder positions by node
     */
    private GraphOrder(final int nodeCount,
            @NotNull final int[] postorder,
            @NotNull final int[] rpoIndex) {
        this.nodeCount = nodeCount;
        this.postorder = postorder;
        this.rpoIndex = rpoIndex;
    }

    /**
     * Computes the entry-reachable depth-first orders without cancellation.
     *
     * <p>The operation is linear in the graph size and uses {@link Cancellation#NONE}.
     *
     * @param graph the stable graph to traverse
     * @return a new structural order result
     * @throws NullPointerException if {@code graph} is {@code null}
     * @throws IllegalArgumentException if a graph invariant is violated
     */
    @NotNull
    @Contract("_ -> new")
    public static GraphOrder of(@NotNull final DirectedGraph graph) {
        return of(graph, Cancellation.NONE);
    }

    /**
     * Computes the entry-reachable depth-first orders with bounded cancellation polling.
     *
     * @param graph the stable graph to traverse
     * @param cancellation the token polled at least every 4,096 visited nodes or edges
     * @return a new structural order result
     * @throws NullPointerException if either argument is {@code null}
     * @throws IllegalArgumentException if a graph invariant is violated
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    @Contract("_, _ -> new")
    public static GraphOrder of(@NotNull final DirectedGraph graph,
            @NotNull final Cancellation cancellation) {
        GraphChecks.requireGraph(graph);
        Objects.requireNonNull(cancellation, "cancellation");
        GraphChecks.validateSuccessors(graph, cancellation);

        final int nodeCount = graph.nodeCount();
        final boolean[] visited = new boolean[nodeCount];
        final int[] nodeStack = new int[nodeCount];
        final int[] nextSuccessor = new int[nodeCount];
        final int[] postorder = new int[nodeCount];
        int stackSize = 1;
        int postorderSize = 0;
        long work = 0L;
        final int entry = graph.entry();
        nodeStack[0] = entry;
        visited[entry] = true;
        cancellation.checkCancelled();

        while (stackSize > 0) {
            if (work != 0L && work % GraphChecks.CHECK_INTERVAL == 0L) {
                cancellation.checkCancelled();
            }
            final int frame = stackSize - 1;
            final int node = nodeStack[frame];
            final int successorCount = graph.successorCount(node);
            if (successorCount < 0) {
                throw new IllegalArgumentException(
                        "successorCount of node " + node + " is negative: " + successorCount);
            }
            final int successorIndex = nextSuccessor[frame];
            if (successorIndex < successorCount) {
                nextSuccessor[frame] = successorIndex + 1;
                final int successor = GraphChecks.requireSuccessor(
                        graph.successor(node, successorIndex), node, successorIndex, nodeCount);
                work++;
                if (!visited[successor]) {
                    visited[successor] = true;
                    nodeStack[stackSize] = successor;
                    nextSuccessor[stackSize] = 0;
                    stackSize++;
                }
            } else {
                stackSize--;
                postorder[postorderSize++] = node;
                work++;
            }
        }

        final int[] compactPostorder = Arrays.copyOf(postorder, postorderSize);
        final int[] rpoIndex = new int[nodeCount];
        Arrays.fill(rpoIndex, -1);
        for (int index = 0; index < postorderSize; index++) {
            if (index != 0 && index % GraphChecks.CHECK_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            rpoIndex[compactPostorder[postorderSize - 1 - index]] = index;
        }
        return new GraphOrder(nodeCount, compactPostorder, rpoIndex);
    }

    /**
     * Returns the graph node count used to define valid query indices.
     *
     * @return the graph node count
     */
    @Range(from = 1, to = Integer.MAX_VALUE)
    public int nodeCount() {
        return this.nodeCount;
    }

    /**
     * Returns the number of nodes reachable from the entry.
     *
     * @return the length of both exposed orders
     */
    @Range(from = 1, to = Integer.MAX_VALUE)
    public int reachableCount() {
        return this.postorder.length;
    }

    /**
     * Returns reachable nodes in reverse depth-first completion order.
     *
     * <p>The first element is the graph entry.
     *
     * @return a fresh reverse-postorder array
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public int[] reversePostorder() {
        final int length = this.postorder.length;
        final int[] result = new int[length];
        for (int index = 0; index < length; index++) {
            result[index] = this.postorder[length - 1 - index];
        }
        return result;
    }

    /**
     * Returns reachable nodes in depth-first completion order.
     *
     * @return a fresh postorder array
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public int[] postorder() {
        return this.postorder.clone();
    }

    /**
     * Returns a node's position in reverse postorder.
     *
     * <p>For a reachable node, its postorder index is
     * {@code reachableCount() - 1 - rpoIndex(node)}.
     *
     * @param node the node to locate
     * @return the zero-based reverse-postorder index, or {@code -1} when unreachable
     * @throws IndexOutOfBoundsException if {@code node} is outside {@code [0, nodeCount())}
     */
    public int rpoIndex(final int node) {
        return this.rpoIndex[GraphChecks.requireNode(node, this.nodeCount)];
    }

    /**
     * Reports whether a node is reachable from the graph entry.
     *
     * @param node the node to test
     * @return {@code true} when the node occurs in either exposed order
     * @throws IndexOutOfBoundsException if {@code node} is outside {@code [0, nodeCount())}
     */
    public boolean isReachable(final int node) {
        return this.rpoIndex(node) >= 0;
    }

    /**
     * Reports whether an ordered pair is retreating in this depth-first order.
     *
     * <p>The result is {@code false} when either endpoint is unreachable. A reachable self-edge is retreating. The
     * method does not verify that an edge from {@code from} to {@code to} exists. Every back edge is retreating; the
     * converse holds for every retreating edge only in a reducible graph.
     *
     * @param from the prospective source node
     * @param to the prospective target node
     * @return whether both endpoints are reachable and {@code rpoIndex(to) <= rpoIndex(from)}
     * @throws IndexOutOfBoundsException if either node is outside {@code [0, nodeCount())}
     */
    public boolean isRetreating(final int from, final int to) {
        final int fromIndex = this.rpoIndex(from);
        final int toIndex = this.rpoIndex(to);
        return fromIndex >= 0 && toIndex >= 0 && toIndex <= fromIndex;
    }

    /**
     * Compares graph size and the deterministic postorder structurally.
     *
     * @param object the candidate result
     * @return whether both results contain the same order over the same node range
     */
    @Override
    public boolean equals(@Nullable final Object object) {
        return this == object
                || (object instanceof GraphOrder other
                && this.nodeCount == other.nodeCount
                && Arrays.equals(this.postorder, other.postorder));
    }

    /**
     * Returns the structural hash corresponding to {@link #equals(Object)}.
     *
     * @return the structural hash code
     */
    @Override
    public int hashCode() {
        return 31 * Integer.hashCode(this.nodeCount) + Arrays.hashCode(this.postorder);
    }

    /**
     * Returns a bounded summary without listing nodes.
     *
     * @return the node and reachable counts
     */
    @NotNull
    @Override
    public String toString() {
        return "GraphOrder[nodeCount=" + this.nodeCount + ", reachable=" + this.postorder.length + "]";
    }
}
