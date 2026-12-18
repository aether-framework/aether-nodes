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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

/**
 * Describes a directed graph whose nodes are dense integer identifiers.
 *
 * <h2>Usage</h2>
 * A language can map its own block identifiers to {@code 0..nodeCount()-1} and implement the interface, or build an
 * immutable adjacency graph once with {@link #of(int, int, int[][])}.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=directedGraph :
 * final DirectedGraph graph = DirectedGraph.of(5, 0, new int[][]{
 *         {1}, {2, 4}, {3}, {2, 1}, {}
 * });
 * return graph.nodeCount() + graph.successorCount(1);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * Nodes are numbered from zero through {@code nodeCount() - 1}; the graph has at least one node and {@link #entry()}
 * names one of them. Successor and predecessor entries preserve multiplicity, so two parallel edges occupy two
 * indices. The predecessor relation is exactly the inverse of the successor relation, including multiplicity.
 * Algorithms cheaply verify matching degree sums but do not compare both relations edge by edge; an implementation
 * that violates the inverse relation can therefore produce an incorrect result or cause dominator construction to
 * throw {@link IllegalStateException} when a reachable node has no matching predecessor.
 *
 * <p>Self-edges, predecessors of the entry and unreachable nodes are permitted. Values returned by an implementation
 * remain stable for the duration of an algorithm call. Violating a graph invariant makes algorithms throw
 * {@link IllegalArgumentException}; changing the graph during a dominator computation can instead make that operation
 * throw {@link IllegalStateException} after its bounded convergence check.
 *
 * <h2>Thread safety</h2>
 * Implementations need not be thread-safe. Each algorithm calls a graph from one thread. The graph returned by
 * {@link #of(int, int, int[][])} is immutable and thread-safe.
 *
 * <h2>Implementing</h2>
 * Count methods reject invalid nodes. Indexed methods reject an invalid node or an index outside the corresponding
 * count with {@link IndexOutOfBoundsException}. Algorithms may call count and indexed methods more than once.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see GraphOrder
 */
public interface DirectedGraph {

    /**
     * Returns the number of nodes and defines the exclusive upper bound of every node identifier.
     *
     * @return a value of at least one
     */
    @Range(from = 1, to = Integer.MAX_VALUE)
    int nodeCount();

    /**
     * Returns the node from which forward graph algorithms begin.
     *
     * @return a node in {@code [0, nodeCount())}
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    int entry();

    /**
     * Returns the number of outgoing edge occurrences of a node.
     *
     * @param node the node whose outgoing degree is requested
     * @return the outgoing degree, including parallel-edge multiplicity
     * @throws IndexOutOfBoundsException if {@code node} is outside {@code [0, nodeCount())}
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    int successorCount(final int node);

    /**
     * Returns one outgoing edge target in implementation-defined stable order.
     *
     * @param node the source node
     * @param index the edge index in {@code [0, successorCount(node))}
     * @return the target node
     * @throws IndexOutOfBoundsException if {@code node} or {@code index} is outside its valid range
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    int successor(final int node, final int index);

    /**
     * Returns the number of incoming edge occurrences of a node.
     *
     * @param node the node whose incoming degree is requested
     * @return the incoming degree, including parallel-edge multiplicity
     * @throws IndexOutOfBoundsException if {@code node} is outside {@code [0, nodeCount())}
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    int predecessorCount(final int node);

    /**
     * Returns one incoming edge source in implementation-defined stable order.
     *
     * @param node the target node
     * @param index the edge index in {@code [0, predecessorCount(node))}
     * @return the source node
     * @throws IndexOutOfBoundsException if {@code node} or {@code index} is outside its valid range
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    int predecessor(final int node, final int index);

    /**
     * Builds an immutable graph from successor rows.
     *
     * <p>Rows are copied. Predecessors are ordered by ascending source node and then by ascending successor index
     * within that source. Equality of the returned object remains identity equality.
     *
     * @param nodeCount the number of nodes
     * @param entry the entry node
     * @param successors successor targets for each source node, with multiplicity
     * @return a new immutable graph independent of the supplied arrays
     * @throws NullPointerException if {@code successors} or one of its rows is {@code null}
     * @throws IllegalArgumentException if {@code nodeCount} is less than one, {@code entry} or a target is outside the
     *         node range, the row count differs from {@code nodeCount}, or the total edge count exceeds
     *         {@link Integer#MAX_VALUE}
     */
    @NotNull
    @Contract("_, _, _ -> new")
    static DirectedGraph of(final int nodeCount,
            final int entry,
            @NotNull final int[][] successors) {
        return ArrayGraph.of(nodeCount, entry, successors);
    }
}
