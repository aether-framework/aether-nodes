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

package de.splatgames.aether.nodes.ir.cfg;

import de.splatgames.aether.nodes.ir.graph.DirectedGraph;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

/**
 * Adapts one CFG's cached edge tables as a live dense directed graph.
 *
 * <p>Accessors are constant time after a predecessor row's first lazy sort. The adapter deliberately inherits identity
 * equality. Its owner remains confined to one thread and must not change during a graph algorithm call.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CfgGraph implements DirectedGraph {

    /**
     * Supplies the live block and edge tables.
     */
    @NotNull
    private final Cfg<?> cfg;

    /**
     * Creates a live adapter over one CFG.
     *
     * @param cfg the graph whose tables remain authoritative
     */
    CfgGraph(@NotNull final Cfg<?> cfg) {
        this.cfg = cfg;
    }

    /**
     * Returns the complete block index-space size, including removed blocks.
     *
     * @return a value of at least one
     */
    @Override
    @Range(from = 1, to = Integer.MAX_VALUE)
    public int nodeCount() {
        return this.cfg.graphNodeCount();
    }

    /**
     * Returns the permanent entry-block index.
     *
     * @return zero
     */
    @Override
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int entry() {
        return 0;
    }

    /**
     * Returns the cached outgoing degree of one block.
     *
     * @param node the source block index
     * @return the outgoing edge count, or zero for a removed or open block
     * @throws IndexOutOfBoundsException if {@code node} is outside the block index space
     */
    @Override
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int successorCount(final int node) {
        return this.cfg.graphSuccessorCount(node);
    }

    /**
     * Returns one cached outgoing edge target.
     *
     * @param node the source block index
     * @param index the successor position
     * @return the target block index
     * @throws IndexOutOfBoundsException if either index is outside its range
     */
    @Override
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int successor(final int node, final int index) {
        return this.cfg.graphSuccessor(node, index);
    }

    /**
     * Returns the incoming degree after ensuring canonical row order.
     *
     * @param node the target block index
     * @return the incoming edge count including parallel edges
     * @throws IndexOutOfBoundsException if {@code node} is outside the block index space
     */
    @Override
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int predecessorCount(final int node) {
        return this.cfg.graphPredecessorCount(node);
    }

    /**
     * Returns one predecessor source in canonical row order.
     *
     * @param node the target block index
     * @param index the predecessor position
     * @return the source block index
     * @throws IndexOutOfBoundsException if either index is outside its range
     */
    @Override
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int predecessor(final int node, final int index) {
        return this.cfg.graphPredecessor(node, index);
    }

    /**
     * Returns a bounded summary of the current live view.
     *
     * @return the node and edge counts
     */
    @NotNull
    @Override
    public String toString() {
        return "CfgGraph[nodeCount=" + this.cfg.graphNodeCount() + ", edgeCount=" + this.cfg.graphEdgeCount() + "]";
    }
}
