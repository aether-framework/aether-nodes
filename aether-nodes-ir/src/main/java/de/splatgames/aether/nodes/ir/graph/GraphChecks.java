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
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Centralizes validation and polling rules shared by graph algorithms.
 *
 * <p>Keeping the messages and the 4,096-unit polling interval in one place prevents one algorithm from silently
 * accepting a graph rejected by another.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class GraphChecks {

    /**
     * Bounds the amount of graph work between cooperative cancellation polls.
     */
    static final int CHECK_INTERVAL = 4_096;

    /**
     * Prevents construction of the validation namespace.
     */
    private GraphChecks() {
        throw new AssertionError("no instances");
    }

    /**
     * Validates the node range and entry without traversing adjacency rows.
     *
     * @param graph the graph to validate
     * @throws NullPointerException if {@code graph} is {@code null}
     * @throws IllegalArgumentException if the node count or entry is invalid
     */
    static void requireGraph(@NotNull final DirectedGraph graph) {
        Objects.requireNonNull(graph, "graph");
        final int nodeCount = graph.nodeCount();
        if (nodeCount < 1) {
            throw new IllegalArgumentException("nodeCount must be at least 1");
        }
        final int entry = graph.entry();
        if (entry < 0 || entry >= nodeCount) {
            throw new IllegalArgumentException("entry " + entry + " is outside [0, " + nodeCount + ")");
        }
    }

    /**
     * Counts edges and verifies matching outgoing and incoming degree sums without cancellation.
     *
     * @param graph the graph whose degree sums are compared
     * @return the common edge count
     * @throws NullPointerException if {@code graph} is {@code null}
     * @throws IllegalArgumentException if a degree is negative, a sum overflows, or the sums differ
     */
    static int edgeCount(@NotNull final DirectedGraph graph) {
        return edgeCount(graph, Cancellation.NONE);
    }

    /**
     * Counts edges and verifies matching degree sums with bounded cancellation polling.
     *
     * @param graph the graph whose degree sums are compared
     * @param cancellation the token polled while rows are counted
     * @return the common edge count
     * @throws NullPointerException if either argument is {@code null}
     * @throws IllegalArgumentException if a degree is negative, a sum overflows, or the sums differ
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    static int edgeCount(@NotNull final DirectedGraph graph,
            @NotNull final Cancellation cancellation) {
        requireGraph(graph);
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        final int nodeCount = graph.nodeCount();
        long successors = 0L;
        long predecessors = 0L;
        for (int node = 0; node < nodeCount; node++) {
            if (node != 0 && node % CHECK_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            final int successorCount = graph.successorCount(node);
            if (successorCount < 0) {
                throw new IllegalArgumentException("successorCount of node " + node + " is negative: "
                        + successorCount);
            }
            successors += successorCount;
            if (successors > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("the graph has more than " + Integer.MAX_VALUE + " edges");
            }
            final int predecessorCount = graph.predecessorCount(node);
            if (predecessorCount < 0) {
                throw new IllegalArgumentException("predecessorCount of node " + node + " is negative: "
                        + predecessorCount);
            }
            predecessors += predecessorCount;
            if (predecessors > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("the graph has more than " + Integer.MAX_VALUE
                        + " predecessor edges");
            }
        }
        if (successors != predecessors) {
            throw new IllegalArgumentException("the graph reports " + successors + " successor edges but "
                    + predecessors + " predecessor edges");
        }
        return (int) successors;
    }

    /**
     * Checks one node against an explicit result index space.
     *
     * @param node the candidate node
     * @param nodeCount the exclusive upper bound
     * @return {@code node} for expression use
     * @throws IndexOutOfBoundsException if the node is outside the range
     */
    static int requireNode(final int node, final int nodeCount) {
        return Objects.checkIndex(node, nodeCount);
    }

    /**
     * Validates one successor value with a stable graph-oriented message.
     *
     * @param value the reported target
     * @param node the source node
     * @param index the source-row index retained for debugging
     * @param nodeCount the exclusive node bound
     * @return {@code value} when valid
     * @throws IllegalArgumentException if the value is outside the node range
     */
    static int requireSuccessor(final int value, final int node, final int index, final int nodeCount) {
        if (value < 0 || value >= nodeCount) {
            throw new IllegalArgumentException(
                    "successor " + value + " of node " + node + " is outside [0, " + nodeCount + ")");
        }
        return value;
    }

    /**
     * Validates one predecessor value with a stable graph-oriented message.
     *
     * @param value the reported source
     * @param node the target node
     * @param index the target-row index retained for debugging
     * @param nodeCount the exclusive node bound
     * @return {@code value} when valid
     * @throws IllegalArgumentException if the value is outside the node range
     */
    static int requirePredecessor(final int value, final int node, final int index, final int nodeCount) {
        if (value < 0 || value >= nodeCount) {
            throw new IllegalArgumentException(
                    "predecessor " + value + " of node " + node + " is outside [0, " + nodeCount + ")");
        }
        return value;
    }

    /**
     * Validates every successor row, including rows unreachable from the entry.
     *
     * @param graph the graph to inspect
     * @param cancellation the token polled at bounded intervals
     * @throws NullPointerException if either argument is {@code null}
     * @throws IllegalArgumentException if a count is negative or a target is invalid
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    static void validateSuccessors(@NotNull final DirectedGraph graph,
            @NotNull final Cancellation cancellation) {
        requireGraph(graph);
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        final int nodeCount = graph.nodeCount();
        long work = 0L;
        for (int node = 0; node < nodeCount; node++) {
            if (work != 0L && work % CHECK_INTERVAL == 0L) {
                cancellation.checkCancelled();
            }
            work++;
            final int count = graph.successorCount(node);
            if (count < 0) {
                throw new IllegalArgumentException("successorCount of node " + node + " is negative: " + count);
            }
            for (int index = 0; index < count; index++) {
                if (work != 0L && work % CHECK_INTERVAL == 0L) {
                    cancellation.checkCancelled();
                }
                requireSuccessor(graph.successor(node, index), node, index, nodeCount);
                work++;
            }
        }
    }

    /**
     * Validates every predecessor row, including rows unreachable from the entry.
     *
     * @param graph the graph to inspect
     * @param cancellation the token polled at bounded intervals
     * @throws NullPointerException if either argument is {@code null}
     * @throws IllegalArgumentException if a count is negative or a source is invalid
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    static void validatePredecessors(@NotNull final DirectedGraph graph,
            @NotNull final Cancellation cancellation) {
        requireGraph(graph);
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        final int nodeCount = graph.nodeCount();
        long work = 0L;
        for (int node = 0; node < nodeCount; node++) {
            if (work != 0L && work % CHECK_INTERVAL == 0L) {
                cancellation.checkCancelled();
            }
            work++;
            final int count = graph.predecessorCount(node);
            if (count < 0) {
                throw new IllegalArgumentException("predecessorCount of node " + node + " is negative: " + count);
            }
            for (int index = 0; index < count; index++) {
                if (work != 0L && work % CHECK_INTERVAL == 0L) {
                    cancellation.checkCancelled();
                }
                requirePredecessor(graph.predecessor(node, index), node, index, nodeCount);
                work++;
            }
        }
    }
}
