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
 * Partitions every graph node into strongly connected components.
 *
 * <h2>Usage</h2>
 * Components include nodes unreachable from the graph entry and are numbered in reverse topological order.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=sccOrder :
 * final StronglyConnectedComponents components = StronglyConnectedComponents.compute(graph);
 * final int[] firstMembers = components.members(0);
 * return components.componentCount() + firstMembers.length;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * Search roots are tried in ascending node order and successors in graph-defined index order, making component
 * numbering deterministic for a stable graph. For every edge {@code u -> v} crossing components,
 * {@code componentOf(u) > componentOf(v)}. Members of each component are ascending and returned as fresh arrays.
 *
 * <p>A one-node component is trivial only when its node has no self-edge. A self-edge or a component containing at
 * least two nodes is non-trivial. Every node belongs to exactly one component, regardless of entry reachability.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * <h2>Performance</h2>
 * Construction takes {@code O(nodeCount + edgeCount)} time and {@code O(nodeCount)} memory. The search is iterative,
 * and the cancellable overload polls at least every 4,096 visited nodes or edges.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Loops
 */
@Debug.Renderer(text = "toString()")
public final class StronglyConnectedComponents {

    /**
     * Defines the valid node range.
     */
    private final int nodeCount;

    /**
     * Maps every node to a reverse-topological component index.
     */
    @NotNull
    private final int[] component;

    /**
     * Stores the first member slot of each component and one terminal slot.
     */
    @NotNull
    private final int[] memberStart;

    /**
     * Stores component members in ascending node order.
     */
    @NotNull
    private final int[] memberNode;

    /**
     * Marks multi-node components and singleton components with self-edges.
     */
    @NotNull
    private final boolean[] nonTrivial;

    /**
     * Takes ownership of a complete component partition.
     *
     * @param nodeCount the graph node count
     * @param component component indices by node
     * @param memberStart member row boundaries
     * @param memberNode flattened ascending members
     * @param nonTrivial non-triviality flags by component
     */
    private StronglyConnectedComponents(final int nodeCount,
            @NotNull final int[] component,
            @NotNull final int[] memberStart,
            @NotNull final int[] memberNode,
            @NotNull final boolean[] nonTrivial) {
        this.nodeCount = nodeCount;
        this.component = component;
        this.memberStart = memberStart;
        this.memberNode = memberNode;
        this.nonTrivial = nonTrivial;
    }

    /**
     * Computes the complete component partition without cancellation.
     *
     * @param graph the stable graph to partition
     * @return a new structural component result
     * @throws NullPointerException if {@code graph} is {@code null}
     * @throws IllegalArgumentException if a graph invariant is violated
     */
    @NotNull
    @Contract("_ -> new")
    public static StronglyConnectedComponents compute(@NotNull final DirectedGraph graph) {
        return compute(graph, Cancellation.NONE);
    }

    /**
     * Computes the complete component partition with bounded cancellation polling.
     *
     * @param graph the stable graph to partition
     * @param cancellation the token polled during validation and traversal
     * @return a new structural component result
     * @throws NullPointerException if either argument is {@code null}
     * @throws IllegalArgumentException if a graph invariant is violated
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    @Contract("_, _ -> new")
    public static StronglyConnectedComponents compute(@NotNull final DirectedGraph graph,
            @NotNull final Cancellation cancellation) {
        GraphChecks.requireGraph(graph);
        Objects.requireNonNull(cancellation, "cancellation");
        GraphChecks.validateSuccessors(graph, cancellation);
        final int nodeCount = graph.nodeCount();
        final int[] index = new int[nodeCount];
        final int[] low = new int[nodeCount];
        final int[] component = new int[nodeCount];
        final boolean[] onStack = new boolean[nodeCount];
        Arrays.fill(index, -1);
        Arrays.fill(component, -1);
        final int[] nodeStack = new int[nodeCount];
        int nodeStackSize = 0;
        final int[] frameNode = new int[nodeCount];
        final int[] frameNext = new int[nodeCount];
        int frameSize = 0;
        int nextIndex = 0;
        int componentCount = 0;
        long work = 0L;
        cancellation.checkCancelled();

        for (int root = 0; root < nodeCount; root++) {
            if (work != 0L && work % GraphChecks.CHECK_INTERVAL == 0L) {
                cancellation.checkCancelled();
            }
            work++;
            if (index[root] >= 0) {
                continue;
            }
            index[root] = nextIndex;
            low[root] = nextIndex++;
            onStack[root] = true;
            nodeStack[nodeStackSize++] = root;
            frameNode[frameSize] = root;
            frameNext[frameSize++] = 0;

            while (frameSize > 0) {
                if (work != 0L && work % GraphChecks.CHECK_INTERVAL == 0L) {
                    cancellation.checkCancelled();
                }
                final int frame = frameSize - 1;
                final int node = frameNode[frame];
                final int successorCount = graph.successorCount(node);
                if (successorCount < 0) {
                    throw new IllegalArgumentException(
                            "successorCount of node " + node + " is negative: " + successorCount);
                }
                final int successorIndex = frameNext[frame];
                if (successorIndex < successorCount) {
                    frameNext[frame] = successorIndex + 1;
                    final int successor = GraphChecks.requireSuccessor(
                            graph.successor(node, successorIndex), node, successorIndex, nodeCount);
                    work++;
                    if (index[successor] < 0) {
                        index[successor] = nextIndex;
                        low[successor] = nextIndex++;
                        onStack[successor] = true;
                        nodeStack[nodeStackSize++] = successor;
                        frameNode[frameSize] = successor;
                        frameNext[frameSize++] = 0;
                    } else if (onStack[successor]) {
                        low[node] = Math.min(low[node], index[successor]);
                    }
                } else {
                    frameSize--;
                    if (low[node] == index[node]) {
                        int member;
                        do {
                            if (work != 0L && work % GraphChecks.CHECK_INTERVAL == 0L) {
                                cancellation.checkCancelled();
                            }
                            member = nodeStack[--nodeStackSize];
                            onStack[member] = false;
                            component[member] = componentCount;
                            work++;
                        } while (member != node);
                        componentCount++;
                    }
                    if (frameSize > 0) {
                        final int parent = frameNode[frameSize - 1];
                        low[parent] = Math.min(low[parent], low[node]);
                    }
                    work++;
                }
            }
        }

        final int[] memberStart = new int[componentCount + 1];
        for (int node = 0; node < nodeCount; node++) {
            if (work % GraphChecks.CHECK_INTERVAL == 0L) {
                cancellation.checkCancelled();
            }
            work++;
            memberStart[component[node] + 1]++;
        }
        for (int value = 0; value < componentCount; value++) {
            if (work % GraphChecks.CHECK_INTERVAL == 0L) {
                cancellation.checkCancelled();
            }
            work++;
            memberStart[value + 1] += memberStart[value];
        }
        final int[] memberNode = new int[nodeCount];
        final int[] memberCursor = memberStart.clone();
        for (int node = 0; node < nodeCount; node++) {
            if (work % GraphChecks.CHECK_INTERVAL == 0L) {
                cancellation.checkCancelled();
            }
            work++;
            memberNode[memberCursor[component[node]]++] = node;
        }
        final boolean[] nonTrivial = new boolean[componentCount];
        for (int value = 0; value < componentCount; value++) {
            if (work % GraphChecks.CHECK_INTERVAL == 0L) {
                cancellation.checkCancelled();
            }
            work++;
            nonTrivial[value] = memberStart[value + 1] - memberStart[value] > 1;
        }
        for (int node = 0; node < nodeCount; node++) {
            if (work % GraphChecks.CHECK_INTERVAL == 0L) {
                cancellation.checkCancelled();
            }
            work++;
            if (nonTrivial[component[node]]) {
                continue;
            }
            final int count = graph.successorCount(node);
            for (int successorIndex = 0; successorIndex < count; successorIndex++) {
                final int successor = GraphChecks.requireSuccessor(
                        graph.successor(node, successorIndex), node, successorIndex, nodeCount);
                work++;
                if (successor == node) {
                    nonTrivial[component[node]] = true;
                    break;
                }
                if (work % GraphChecks.CHECK_INTERVAL == 0L) {
                    cancellation.checkCancelled();
                }
            }
        }
        return new StronglyConnectedComponents(nodeCount, component, memberStart, memberNode, nonTrivial);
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
     * Returns the number of components in the partition.
     *
     * @return at least one component
     */
    @Range(from = 1, to = Integer.MAX_VALUE)
    public int componentCount() {
        return this.nonTrivial.length;
    }

    /**
     * Returns the component containing a node.
     *
     * @param node the node to locate
     * @return a component index in {@code [0, componentCount())}
     * @throws IndexOutOfBoundsException if {@code node} is outside {@code [0, nodeCount())}
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int componentOf(final int node) {
        return this.component[GraphChecks.requireNode(node, this.nodeCount)];
    }

    /**
     * Returns one component's members in ascending node order.
     *
     * @param component the component index
     * @return a fresh non-empty member array
     * @throws IndexOutOfBoundsException if {@code component} is outside {@code [0, componentCount())}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public int[] members(final int component) {
        final int checked = Objects.checkIndex(component, this.nonTrivial.length);
        return Arrays.copyOfRange(this.memberNode, this.memberStart[checked], this.memberStart[checked + 1]);
    }

    /**
     * Reports whether a component is one node without a self-edge.
     *
     * @param component the component index
     * @return {@code true} only for an acyclic singleton component
     * @throws IndexOutOfBoundsException if {@code component} is outside {@code [0, componentCount())}
     */
    @Contract(pure = true)
    public boolean isTrivial(final int component) {
        return !this.nonTrivial[Objects.checkIndex(component, this.nonTrivial.length)];
    }

    /**
     * Compares the partition, member rows and triviality flags structurally.
     *
     * @param object the candidate result
     * @return whether both results expose the same complete partition
     */
    @Override
    public boolean equals(@Nullable final Object object) {
        return this == object
                || (object instanceof StronglyConnectedComponents other
                && this.nodeCount == other.nodeCount
                && Arrays.equals(this.component, other.component)
                && Arrays.equals(this.memberStart, other.memberStart)
                && Arrays.equals(this.memberNode, other.memberNode)
                && Arrays.equals(this.nonTrivial, other.nonTrivial));
    }

    /**
     * Returns the structural hash corresponding to {@link #equals(Object)}.
     *
     * @return the structural hash code
     */
    @Override
    public int hashCode() {
        int result = Integer.hashCode(this.nodeCount);
        result = 31 * result + Arrays.hashCode(this.component);
        result = 31 * result + Arrays.hashCode(this.memberStart);
        result = 31 * result + Arrays.hashCode(this.memberNode);
        return 31 * result + Arrays.hashCode(this.nonTrivial);
    }

    /**
     * Returns a bounded summary without listing components.
     *
     * @return the node and component counts
     */
    @NotNull
    @Override
    public String toString() {
        return "StronglyConnectedComponents[nodeCount=" + this.nodeCount
                + ", componentCount=" + this.nonTrivial.length + "]";
    }
}
