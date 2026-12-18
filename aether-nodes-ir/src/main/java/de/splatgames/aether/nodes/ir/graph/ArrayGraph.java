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
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Stores immutable successor and predecessor relations in compressed row form.
 *
 * <p>The factory validates and copies caller-owned rows, then derives predecessors in successor-scan order. The class
 * deliberately inherits identity equality because graph equality is not part of the public model.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ArrayGraph implements DirectedGraph {

    /**
     * Defines the valid dense node range.
     */
    private final int nodeCount;

    /**
     * Selects the root of forward traversals.
     */
    private final int entry;

    /**
     * Stores the first successor slot of each node and one terminal slot.
     */
    @NotNull
    private final int[] successorStart;

    /**
     * Stores successor targets by source row.
     */
    @NotNull
    private final int[] successorTarget;

    /**
     * Stores the first predecessor slot of each node and one terminal slot.
     */
    @NotNull
    private final int[] predecessorStart;

    /**
     * Stores predecessor sources in successor-scan order.
     */
    @NotNull
    private final int[] predecessorSource;

    /**
     * Takes ownership of validated compressed rows.
     *
     * @param nodeCount the number of nodes
     * @param entry the entry node
     * @param successorStart successor row boundaries
     * @param successorTarget flattened successor targets
     * @param predecessorStart predecessor row boundaries
     * @param predecessorSource flattened predecessor sources
     */
    private ArrayGraph(final int nodeCount,
            final int entry,
            @NotNull final int[] successorStart,
            @NotNull final int[] successorTarget,
            @NotNull final int[] predecessorStart,
            @NotNull final int[] predecessorSource) {
        this.nodeCount = nodeCount;
        this.entry = entry;
        this.successorStart = successorStart;
        this.successorTarget = successorTarget;
        this.predecessorStart = predecessorStart;
        this.predecessorSource = predecessorSource;
    }

    /**
     * Validates adjacency rows and derives the immutable compressed representation.
     *
     * @param nodeCount the number of nodes
     * @param entry the entry node
     * @param successors caller-owned successor rows
     * @return a new immutable graph
     * @throws NullPointerException if the outer array or a row is {@code null}
     * @throws IllegalArgumentException if the graph shape or an edge target is invalid
     */
    @NotNull
    static DirectedGraph of(final int nodeCount,
            final int entry,
            @NotNull final int[][] successors) {
        Objects.requireNonNull(successors, "successors");
        if (nodeCount < 1) {
            throw new IllegalArgumentException("nodeCount must be at least 1");
        }
        if (entry < 0 || entry >= nodeCount) {
            throw new IllegalArgumentException("entry " + entry + " is outside [0, " + nodeCount + ")");
        }
        if (successors.length != nodeCount) {
            throw new IllegalArgumentException(
                    "successors has length " + successors.length + " but nodeCount is " + nodeCount);
        }

        final int[] successorStart = new int[nodeCount + 1];
        final int[] predecessorCounts = new int[nodeCount];
        long edgeCount = 0L;
        for (int source = 0; source < nodeCount; source++) {
            final int[] row = Objects.requireNonNull(successors[source], "successors[" + source + "]");
            edgeCount += row.length;
            if (edgeCount > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("the graph has more than " + Integer.MAX_VALUE + " edges");
            }
            successorStart[source + 1] = (int) edgeCount;
            for (int index = 0; index < row.length; index++) {
                final int target = row[index];
                if (target < 0 || target >= nodeCount) {
                    throw new IllegalArgumentException(
                            "successor " + target + " of node " + source + " is outside [0, " + nodeCount + ")");
                }
                predecessorCounts[target]++;
            }
        }

        final int[] successorTarget = new int[(int) edgeCount];
        for (int source = 0; source < nodeCount; source++) {
            final int[] row = successors[source];
            System.arraycopy(row, 0, successorTarget, successorStart[source], row.length);
        }

        final int[] predecessorStart = new int[nodeCount + 1];
        for (int node = 0; node < nodeCount; node++) {
            predecessorStart[node + 1] = predecessorStart[node] + predecessorCounts[node];
        }
        final int[] predecessorSource = new int[(int) edgeCount];
        final int[] predecessorCursor = predecessorStart.clone();
        for (int source = 0; source < nodeCount; source++) {
            final int rowEnd = successorStart[source + 1];
            for (int slot = successorStart[source]; slot < rowEnd; slot++) {
                final int target = successorTarget[slot];
                predecessorSource[predecessorCursor[target]++] = source;
            }
        }
        return new ArrayGraph(
                nodeCount,
                entry,
                successorStart,
                successorTarget,
                predecessorStart,
                predecessorSource);
    }

    /**
     * Returns the immutable graph's node count.
     *
     * @return the dense node count
     */
    @Override
    @Range(from = 1, to = Integer.MAX_VALUE)
    public int nodeCount() {
        return this.nodeCount;
    }

    /**
     * Returns the configured traversal entry.
     *
     * @return the entry node
     */
    @Override
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int entry() {
        return this.entry;
    }

    /**
     * Returns an outgoing row's length after checking the node.
     *
     * @param node the source node
     * @return the outgoing edge count
     * @throws IndexOutOfBoundsException if {@code node} is outside the graph
     */
    @Override
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int successorCount(final int node) {
        Objects.checkIndex(node, this.nodeCount);
        return this.successorStart[node + 1] - this.successorStart[node];
    }

    /**
     * Returns one checked successor target.
     *
     * @param node the source node
     * @param index the row-relative edge index
     * @return the target node
     * @throws IndexOutOfBoundsException if either index is outside its range
     */
    @Override
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int successor(final int node, final int index) {
        Objects.checkIndex(node, this.nodeCount);
        final int rowStart = this.successorStart[node];
        final int rowLength = this.successorStart[node + 1] - rowStart;
        return this.successorTarget[rowStart + Objects.checkIndex(index, rowLength)];
    }

    /**
     * Returns an incoming row's length after checking the node.
     *
     * @param node the target node
     * @return the incoming edge count
     * @throws IndexOutOfBoundsException if {@code node} is outside the graph
     */
    @Override
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int predecessorCount(final int node) {
        Objects.checkIndex(node, this.nodeCount);
        return this.predecessorStart[node + 1] - this.predecessorStart[node];
    }

    /**
     * Returns one checked predecessor source.
     *
     * @param node the target node
     * @param index the row-relative edge index
     * @return the source node
     * @throws IndexOutOfBoundsException if either index is outside its range
     */
    @Override
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int predecessor(final int node, final int index) {
        Objects.checkIndex(node, this.nodeCount);
        final int rowStart = this.predecessorStart[node];
        final int rowLength = this.predecessorStart[node + 1] - rowStart;
        return this.predecessorSource[rowStart + Objects.checkIndex(index, rowLength)];
    }

    /**
     * Returns a bounded summary without exposing adjacency storage.
     *
     * @return the node, entry and edge counts
     */
    @NotNull
    @Override
    public String toString() {
        return "DirectedGraph[nodeCount=" + this.nodeCount + ", entry=" + this.entry
                + ", edgeCount=" + this.successorTarget.length + "]";
    }
}
