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

package de.splatgames.aether.nodes.ir.structure;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ir.cfg.BlockCall;
import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import de.splatgames.aether.nodes.ir.graph.DirectedGraph;
import de.splatgames.aether.nodes.ir.graph.Dominators;
import de.splatgames.aether.nodes.ir.graph.GraphOrder;
import de.splatgames.aether.nodes.ir.graph.StronglyConnectedComponents;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.ConcurrentModificationException;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Owns the mutable derived graph used for structuring without changing the caller's CFG.
 *
 * <p>Reachable CFG blocks become block nodes. Edge-specific moves on multi-way terminators become helper nodes. The
 * reducibility phase may add dispatch and helper nodes or bounded copies of whole regions. Dense identifiers and array
 * order make every transformation deterministic.
 *
 * @param <I> the language-defined instruction type of the paired CFG
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExpandedGraph<I> {

    /**
     * Conservative maximum used by JDK growable array implementations.
     */
    private static final int MAX_NODES = Integer.MAX_VALUE - 8;

    /**
     * Number of proportional operations between cancellation polls.
     */
    private static final int CANCELLATION_MASK = 4_095;

    /**
     * Verified CFG whose reachable blocks the graph represents.
     */
    @NotNull
    private final Cfg<I> cfg;

    /**
     * Version that must remain stable throughout structuring.
     */
    private final long expectedVersion;

    /**
     * Checked wrapper shared by move temporary and dispatch allocations.
     */
    @NotNull
    private final CheckedLocals<I> locals;

    /**
     * Mutable dense node storage.
     */
    @NotNull
    private final List<Node> nodes;

    /**
     * Expanded node corresponding to each reachable block index, or {@code -1}.
     */
    @NotNull
    private final int[] blockNodes;

    /**
     * Dispatch selector allocated lazily on the first dispatch insertion.
     */
    @Nullable
    private ValueId dispatchLocal;

    /**
     * Additional block emissions introduced by successful region splitting.
     */
    private int splitBlocks;

    /**
     * Expanded nodes charged against the configured splitting budget.
     */
    private int splitSpent;

    /**
     * Stores a completed reachable-block expansion.
     *
     * @param cfg the verified unchanged CFG
     * @param expectedVersion the version captured after verification
     * @param locals the checked allocation wrapper
     * @param nodes the dense expanded nodes
     * @param blockNodes the reachable block-to-node mapping
     */
    private ExpandedGraph(@NotNull final Cfg<I> cfg,
            final long expectedVersion,
            @NotNull final CheckedLocals<I> locals,
            @NotNull final List<Node> nodes,
            @NotNull final int[] blockNodes) {
        this.cfg = cfg;
        this.expectedVersion = expectedVersion;
        this.locals = locals;
        this.nodes = nodes;
        this.blockNodes = blockNodes;
        this.dispatchLocal = null;
        this.splitBlocks = 0;
        this.splitSpent = 0;
    }

    /**
     * Expands reachable CFG blocks, edge moves and multi-way edge helpers.
     *
     * @param <I> the language-defined instruction type
     * @param cfg the verified unchanged CFG
     * @param allocator the caller's local allocator
     * @param expectedVersion the version captured after verification
     * @param cancellation the token polled while visiting blocks and edges
     * @return a mutable graph confined to the structuring call
     * @throws NullPointerException if an allocator result is {@code null}
     * @throws IllegalArgumentException if the allocator returns a CFG value or repeats a value
     * @throws ConcurrentModificationException if the CFG changes
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    static <I> ExpandedGraph<I> build(@NotNull final Cfg<I> cfg,
            @NotNull final LocalAllocator allocator,
            final long expectedVersion,
            @NotNull final Cancellation cancellation) {
        final int blockCapacity = cfg.blockCapacity();
        final boolean[] reachable = new boolean[blockCapacity];
        int[] stack = new int[Math.min(Math.max(blockCapacity, 1), 64)];
        int stackSize = 1;
        stack[0] = cfg.entry().index();
        reachable[cfg.entry().index()] = true;
        int work = 0;
        while (stackSize != 0) {
            if ((work++ & CANCELLATION_MASK) == 0) {
                cancellation.checkCancelled();
            }
            final int blockIndex = stack[--stackSize];
            final List<BlockCall> calls = cfg.successors(new BlockId(blockIndex));
            for (int successor = calls.size() - 1; successor >= 0; successor--) {
                final int target = calls.get(successor).target().index();
                if (reachable[target]) {
                    continue;
                }
                reachable[target] = true;
                if (stackSize == stack.length) {
                    stack = Arrays.copyOf(stack, Math.min(blockCapacity, stack.length * 2));
                }
                stack[stackSize++] = target;
            }
        }

        final ArrayList<Node> nodes = new ArrayList<>();
        final int[] blockNodes = new int[blockCapacity];
        Arrays.fill(blockNodes, -1);
        for (int blockIndex = 0; blockIndex < blockCapacity; blockIndex++) {
            if (reachable[blockIndex]) {
                blockNodes[blockIndex] = nodes.size();
                nodes.add(Node.block(new BlockId(blockIndex)));
            }
        }
        final CheckedLocals<I> checkedLocals = new CheckedLocals<>(cfg, allocator, expectedVersion);
        final ExpandedGraph<I> result = new ExpandedGraph<>(
                cfg,
                expectedVersion,
                checkedLocals,
                nodes,
                blockNodes);

        for (int blockIndex = 0; blockIndex < blockCapacity; blockIndex++) {
            if (!reachable[blockIndex]) {
                continue;
            }
            if ((work++ & CANCELLATION_MASK) == 0) {
                cancellation.checkCancelled();
            }
            final BlockId block = new BlockId(blockIndex);
            final Node source = result.nodes.get(result.blockNodes[blockIndex]);
            for (final BlockCall call : cfg.successors(block)) {
                final List<ValueId> parameters = cfg.parameters(call.target());
                final ArrayList<Move> simultaneous = new ArrayList<>(parameters.size());
                for (int position = 0; position < parameters.size(); position++) {
                    final ValueId target = parameters.get(position);
                    final ValueId argument = call.arguments().get(position);
                    if (!target.equals(argument)) {
                        simultaneous.add(new Move(target, argument));
                    }
                }
                final List<Move> moves = ParallelMoves.sequentialize(simultaneous, checkedLocals);
                source.edges.add(new Edge(result.blockNodes[call.target().index()], moves));
            }
        }

        final int blockNodeCount = result.nodes.size();
        for (int nodeIndex = 0; nodeIndex < blockNodeCount; nodeIndex++) {
            final Node source = result.nodes.get(nodeIndex);
            if (source.edges.size() < 3) {
                continue;
            }
            for (final Edge edge : source.edges) {
                if (edge.moves.isEmpty()) {
                    continue;
                }
                final int oldTarget = edge.target;
                final int helper = result.addNode(Node.helper(edge.moves, -1));
                result.nodes.get(helper).edges.add(new Edge(oldTarget, List.of()));
                edge.target = helper;
                edge.moves = List.of();
            }
        }
        result.requireUnchanged("expanded graph construction");
        return result;
    }

    /**
     * Makes every cyclic region single-entry through bounded splitting or dispatch.
     *
     * @param options the split budget and cancellation token
     * @throws IllegalStateException if region processing exceeds its bound or the final graph remains irreducible
     * @throws IllegalArgumentException if the allocator violates its freshness contract
     * @throws ConcurrentModificationException if the CFG changes
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    void makeReducible(@NotNull final StructureOptions options) {
        final Cancellation cancellation = options.cancellation();
        if (this.isReducible(cancellation)) {
            this.requireUnchanged("reducibility transformation");
            return;
        }
        final ArrayDeque<int[]> regions = new ArrayDeque<>();
        final int[] wholeGraph = new int[this.nodes.size()];
        for (int node = 0; node < wholeGraph.length; node++) {
            wholeGraph[node] = node;
        }
        regions.addLast(wholeGraph);
        int iterations = 0;
        while (!regions.isEmpty()) {
            cancellation.checkCancelled();
            iterations++;
            final long limit = 2L * this.nodes.size() + 16L;
            if (iterations > limit) {
                throw new IllegalStateException(
                        "structuring region worklist exceeded " + limit + " iterations; this indicates a defect");
            }
            final int[] region = normalized(regions.removeFirst(), cancellation);
            if (region.length == 0) {
                continue;
            }
            final RegionComponents components = this.components(region, cancellation);
            final boolean[] componentEntries = this.componentEntries(components, cancellation);
            for (int component = 0; component < components.value.componentCount(); component++) {
                if (components.value.isTrivial(component)) {
                    continue;
                }
                final int[] localMembers = components.value.members(component);
                final int[] members = new int[localMembers.length];
                for (int index = 0; index < localMembers.length; index++) {
                    members[index] = components.nodes[localMembers[index]];
                }
                final int[] entries = this.entries(members, componentEntries);
                if (entries.length == 0) {
                    throw new IllegalStateException(
                            "cyclic region beginning at node " + members[0]
                                    + " has no entry; this indicates a defect");
                }
                if (entries.length == 1) {
                    enqueueWithout(regions, members, entries[0]);
                    continue;
                }
                final long splitCost = (long) members.length * (entries.length - 1L);
                final int remainingBudget = options.maxAddedBlocks() - this.splitSpent;
                if (splitCost <= remainingBudget) {
                    final int[] copies = this.split(members, entries, (int) splitCost, cancellation);
                    if (copies.length != 0) {
                        regions.addLast(copies);
                    }
                } else {
                    final int[] child = this.insertDispatch(members, entries, cancellation);
                    if (child.length != 0) {
                        regions.addLast(child);
                    }
                }
            }
        }
        this.requireUnchanged("reducibility transformation");
        this.assertReducible(cancellation);
    }

    /**
     * Returns the paired CFG.
     *
     * @return the unchanged verified CFG
     */
    @NotNull
    Cfg<I> cfg() {
        return this.cfg;
    }

    /**
     * Returns the current dense node count.
     *
     * @return a positive node count
     */
    int nodeCount() {
        return this.nodes.size();
    }

    /**
     * Returns one mutable node confined to the structuring operation.
     *
     * @param node the dense expanded identifier
     * @return the requested node
     */
    @NotNull
    Node node(final int node) {
        return this.nodes.get(node);
    }

    /**
     * Returns the dispatch selector allocated for irreducible regions.
     *
     * @return the selector, or {@code null} when no dispatch was inserted
     */
    @Nullable
    ValueId dispatchLocal() {
        return this.dispatchLocal;
    }

    /**
     * Returns the number of added block emissions from region splitting.
     *
     * @return a non-negative count
     */
    int splitBlocks() {
        return this.splitBlocks;
    }

    /**
     * Builds an immutable graph snapshot in current dense-node order.
     *
     * @param cancellation the token polled while copying nodes and edges
     * @return a graph whose entry is the expanded node for CFG entry block zero
     * @throws NullPointerException if {@code cancellation} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    DirectedGraph asDirectedGraph(@NotNull final Cancellation cancellation) {
        Objects.requireNonNull(cancellation, "cancellation");
        final int[][] rows = new int[this.nodes.size()][];
        int work = 0;
        for (int source = 0; source < rows.length; source++) {
            if ((work++ & CANCELLATION_MASK) == 0) {
                cancellation.checkCancelled();
            }
            final List<Edge> edges = this.nodes.get(source).edges;
            rows[source] = new int[edges.size()];
            for (int successor = 0; successor < edges.size(); successor++) {
                if ((work++ & CANCELLATION_MASK) == 0) {
                    cancellation.checkCancelled();
                }
                rows[source][successor] = edges.get(successor).target;
            }
        }
        return DirectedGraph.of(rows.length, this.blockNodes[this.cfg.entry().index()], rows);
    }

    /**
     * Computes SCCs of one induced region with compact ascending local identifiers.
     *
     * @param region the sorted global node identifiers
     * @param cancellation the token forwarded to SCC construction
     * @return the component result paired with its local-to-global mapping
     */
    @NotNull
    private RegionComponents components(@NotNull final int[] region,
            @NotNull final Cancellation cancellation) {
        final int[] globalToLocal = new int[this.nodes.size()];
        fill(globalToLocal, -1, cancellation);
        for (int local = 0; local < region.length; local++) {
            globalToLocal[region[local]] = local;
        }
        final int[][] rows = new int[region.length][];
        for (int local = 0; local < region.length; local++) {
            final List<Edge> edges = this.nodes.get(region[local]).edges;
            int count = 0;
            for (final Edge edge : edges) {
                if (edge.target < globalToLocal.length && globalToLocal[edge.target] >= 0) {
                    count++;
                }
            }
            final int[] row = new int[count];
            int cursor = 0;
            for (final Edge edge : edges) {
                if (edge.target < globalToLocal.length && globalToLocal[edge.target] >= 0) {
                    row[cursor++] = globalToLocal[edge.target];
                }
            }
            rows[local] = row;
        }
        final DirectedGraph induced = DirectedGraph.of(region.length, 0, rows);
        final StronglyConnectedComponents value = StronglyConnectedComponents.compute(induced, cancellation);
        final int[] componentOfNode = new int[this.nodes.size()];
        fill(componentOfNode, -1, cancellation);
        for (int local = 0; local < region.length; local++) {
            componentOfNode[region[local]] = value.componentOf(local);
        }
        return new RegionComponents(region, value, componentOfNode);
    }

    /**
     * Marks every regional node with an incoming edge from a different component.
     *
     * <p>The scan deliberately covers the whole expanded graph: an entry can originate outside the current region.
     * Computing every component's entries together keeps one region iteration linear in its node and edge work.
     *
     * @param components the compact components of the current region
     * @param cancellation the token polled while scanning all edges
     * @return a node-indexed entry marker
     */
    @NotNull
    private boolean[] componentEntries(@NotNull final RegionComponents components,
            @NotNull final Cancellation cancellation) {
        final boolean[] entries = new boolean[this.nodes.size()];
        int work = 0;
        for (int source = 0; source < this.nodes.size(); source++) {
            final int sourceComponent = components.componentOf(source);
            for (final Edge edge : this.nodes.get(source).edges) {
                if ((work++ & CANCELLATION_MASK) == 0) {
                    cancellation.checkCancelled();
                }
                if (sourceComponent != components.componentOf(edge.target)) {
                    entries[edge.target] = true;
                }
            }
        }
        return entries;
    }

    /**
     * Collects the precomputed entry nodes of one component.
     *
     * @param members the sorted component members
     * @param componentEntries node-indexed markers for all regional components
     * @return sorted distinct entry nodes
     */
    @NotNull
    private int[] entries(@NotNull final int[] members,
            @NotNull final boolean[] componentEntries) {
        int count = 0;
        for (final int member : members) {
            if (componentEntries[member]) {
                count++;
            }
        }
        final int[] result = new int[count];
        int cursor = 0;
        for (final int member : members) {
            if (componentEntries[member]) {
                result[cursor++] = member;
            }
        }
        return result;
    }

    /**
     * Duplicates a complete multi-entry component when its exact node cost is affordable.
     *
     * @param members the sorted original component nodes
     * @param entries the sorted distinct component entries
     * @param cost the already checked additional-node cost
     * @param cancellation the token polled while copying and rerouting
     * @return the sorted union of original and copied nodes
     */
    @NotNull
    private int[] split(@NotNull final int[] members,
            @NotNull final int[] entries,
            final int cost,
            @NotNull final Cancellation cancellation) {
        if (cost == 0) {
            return members;
        }
        this.requireCapacity(cost);
        final int originalNodeCount = this.nodes.size();
        final boolean[] originalMember = new boolean[originalNodeCount];
        for (final int member : members) {
            originalMember[member] = true;
        }
        final int[][] mappings = new int[entries.length][];
        mappings[0] = new int[originalNodeCount];
        fill(mappings[0], -1, cancellation);
        for (final int member : members) {
            mappings[0][member] = member;
        }
        int addedBlocks = 0;
        int work = 0;
        for (int copy = 1; copy < entries.length; copy++) {
            final int[] mapping = new int[originalNodeCount];
            fill(mapping, -1, cancellation);
            for (final int member : members) {
                if ((work++ & CANCELLATION_MASK) == 0) {
                    cancellation.checkCancelled();
                }
                final Node original = this.nodes.get(member);
                mapping[member] = this.addNode(original.copyWithoutEdges());
                if (original.kind == NodeKind.BLOCK) {
                    addedBlocks++;
                }
            }
            for (final int member : members) {
                final Node copied = this.nodes.get(mapping[member]);
                for (final Edge edge : this.nodes.get(member).edges) {
                    final int target = edge.target < originalMember.length && originalMember[edge.target]
                            ? mapping[edge.target]
                            : edge.target;
                    copied.edges.add(new Edge(target, edge.moves));
                }
            }
            mappings[copy] = mapping;
        }

        for (int copy = 1; copy < entries.length; copy++) {
            final int entry = entries[copy];
            final int replacement = mappings[copy][entry];
            for (int source = 0; source < originalNodeCount; source++) {
                if (originalMember[source]) {
                    continue;
                }
                for (final Edge edge : this.nodes.get(source).edges) {
                    if ((work++ & CANCELLATION_MASK) == 0) {
                        cancellation.checkCancelled();
                    }
                    if (edge.target == entry) {
                        edge.target = replacement;
                    }
                }
            }
        }

        this.splitSpent += cost;
        this.splitBlocks += addedBlocks;
        final int[] union = new int[members.length * entries.length];
        int cursor = 0;
        for (final int member : members) {
            union[cursor++] = member;
        }
        for (int copy = 1; copy < entries.length; copy++) {
            for (final int member : members) {
                union[cursor++] = mappings[copy][member];
            }
        }
        sort(union, cancellation);
        return union;
    }

    /**
     * Inserts a shared selector and reroutes every entry edge through a dispatch-setting helper.
     *
     * @param members the sorted multi-entry component nodes
     * @param entries the sorted distinct component entries
     * @param cancellation the token polled while rerouting edges
     * @return the component nodes plus helper nodes whose sources were internal
     */
    @NotNull
    private int[] insertDispatch(@NotNull final int[] members,
            @NotNull final int[] entries,
            @NotNull final Cancellation cancellation) {
        if (this.dispatchLocal == null) {
            this.dispatchLocal = this.locals.newLocal();
        }
        final int dispatch = this.addNode(Node.dispatch());
        final int sourceLimit = this.nodes.size();
        final boolean[] inside = new boolean[sourceLimit];
        for (final int member : members) {
            inside[member] = true;
        }
        final int[] entryIndices = new int[sourceLimit];
        fill(entryIndices, -1, cancellation);
        for (int index = 0; index < entries.length; index++) {
            entryIndices[entries[index]] = index;
        }
        final ArrayList<Integer> internalHelpers = new ArrayList<>();
        int work = 0;
        for (int source = 0; source < sourceLimit; source++) {
            for (final Edge edge : this.nodes.get(source).edges) {
                if ((work++ & CANCELLATION_MASK) == 0) {
                    cancellation.checkCancelled();
                }
                final int dispatchIndex = edge.target < entryIndices.length
                        ? entryIndices[edge.target]
                        : -1;
                if (dispatchIndex < 0) {
                    continue;
                }
                final int helper = this.addNode(Node.helper(edge.moves, dispatchIndex));
                this.nodes.get(helper).edges.add(new Edge(dispatch, List.of()));
                edge.target = helper;
                edge.moves = List.of();
                if (inside[source]) {
                    internalHelpers.add(helper);
                }
            }
        }
        final Node dispatchNode = this.nodes.get(dispatch);
        for (final int entry : entries) {
            dispatchNode.edges.add(new Edge(entry, List.of()));
        }
        final int[] child = new int[members.length + internalHelpers.size()];
        System.arraycopy(members, 0, child, 0, members.length);
        for (int index = 0; index < internalHelpers.size(); index++) {
            child[members.length + index] = internalHelpers.get(index);
        }
        sort(child, cancellation);
        return child;
    }

    /**
     * Reports whether every retreating edge targets a dominator in the current expanded graph.
     *
     * @param cancellation the token forwarded to graph algorithms and edge scans
     * @return {@code true} when every expanded node is reachable and the graph is reducible
     * @throws IllegalStateException if an expanded node is unreachable
     */
    private boolean isReducible(@NotNull final Cancellation cancellation) {
        final DirectedGraph graph = this.asDirectedGraph(cancellation);
        final GraphOrder order = GraphOrder.of(graph, cancellation);
        if (order.reachableCount() != graph.nodeCount()) {
            throw new IllegalStateException(
                    "expanded graph contains an unreachable node after structuring; this indicates a defect");
        }
        final Dominators dominators = Dominators.compute(graph, cancellation);
        int work = 0;
        for (int source = 0; source < this.nodes.size(); source++) {
            for (final Edge edge : this.nodes.get(source).edges) {
                if ((work++ & CANCELLATION_MASK) == 0) {
                    cancellation.checkCancelled();
                }
                if (order.rpoIndex(edge.target) <= order.rpoIndex(source)
                        && !dominators.dominates(edge.target, source)) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Verifies the graph-wide reducibility condition after all fix-ups.
     *
     * @param cancellation the token forwarded to graph algorithms and edge scans
     * @throws IllegalStateException if a node is unreachable or a retreating edge is not a back edge
     */
    private void assertReducible(@NotNull final Cancellation cancellation) {
        final DirectedGraph graph = this.asDirectedGraph(cancellation);
        final GraphOrder order = GraphOrder.of(graph, cancellation);
        if (order.reachableCount() != graph.nodeCount()) {
            throw new IllegalStateException(
                    "expanded graph contains an unreachable node after structuring; this indicates a defect");
        }
        final Dominators dominators = Dominators.compute(graph, cancellation);
        int work = 0;
        for (int source = 0; source < this.nodes.size(); source++) {
            for (final Edge edge : this.nodes.get(source).edges) {
                if ((work++ & CANCELLATION_MASK) == 0) {
                    cancellation.checkCancelled();
                }
                if (order.rpoIndex(edge.target) <= order.rpoIndex(source)
                        && !dominators.dominates(edge.target, source)) {
                    throw new IllegalStateException(
                            "expanded edge " + source + " -> " + edge.target
                                    + " remains irreducible; this indicates a defect");
                }
            }
        }
    }

    /**
     * Allocates one dense expanded node with a hard capacity check.
     *
     * @param node the node to append
     * @return its dense identifier
     * @throws IllegalStateException if the node limit was reached
     */
    private int addNode(@NotNull final Node node) {
        this.requireCapacity(1);
        final int result = this.nodes.size();
        this.nodes.add(node);
        return result;
    }

    /**
     * Checks that a requested graph growth fits the conservative array limit.
     *
     * @param additional the non-negative number of nodes to add
     * @throws IllegalStateException if the requested size exceeds the limit
     */
    private void requireCapacity(final int additional) {
        if (additional < 0 || this.nodes.size() > MAX_NODES - additional) {
            throw new IllegalStateException(
                    "expanded graph would exceed " + MAX_NODES + " nodes; this indicates a defect");
        }
    }

    /**
     * Detects mutation of the paired CFG at deterministic phase boundaries.
     *
     * @param phase the operation named in the exception message
     * @throws ConcurrentModificationException if the CFG version changed
     */
    void requireUnchanged(@NotNull final String phase) {
        if (this.cfg.version() != this.expectedVersion) {
            throw new ConcurrentModificationException("CFG changed during " + phase);
        }
    }

    /**
     * Sorts and removes duplicate node identifiers from a region.
     *
     * @param region the region to normalize
     * @param cancellation the token polled while sorting and removing duplicates
     * @return a sorted region without duplicates
     */
    @NotNull
    private static int[] normalized(@NotNull final int[] region,
            @NotNull final Cancellation cancellation) {
        if (region.length < 2) {
            return region;
        }
        final int[] sorted = Arrays.copyOf(region, region.length);
        sort(sorted, cancellation);
        int size = 1;
        for (int index = 1; index < sorted.length; index++) {
            if ((index & CANCELLATION_MASK) == 0) {
                cancellation.checkCancelled();
            }
            if (sorted[index] != sorted[size - 1]) {
                sorted[size++] = sorted[index];
            }
        }
        return size == sorted.length ? sorted : Arrays.copyOf(sorted, size);
    }

    /**
     * Fills an array while periodically checking the configured cancellation token.
     *
     * @param values the array to overwrite
     * @param value the value stored in every array slot
     * @param cancellation the token polled between bounded groups of writes
     */
    private static void fill(@NotNull final int[] values,
            final int value,
            @NotNull final Cancellation cancellation) {
        for (int index = 0; index < values.length; index++) {
            if ((index & CANCELLATION_MASK) == 0) {
                cancellation.checkCancelled();
            }
            values[index] = value;
        }
    }

    /**
     * Sorts dense node identifiers in ascending order with bounded cancellation polling.
     *
     * @param values the array to sort in place
     * @param cancellation the token polled between bounded groups of comparisons and copies
     */
    private static void sort(@NotNull final int[] values, @NotNull final Cancellation cancellation) {
        if (values.length < 2) {
            return;
        }
        int[] source = values;
        int[] target = new int[values.length];
        boolean sourceIsValues = true;
        int width = 1;
        int work = 0;
        while (width < values.length) {
            for (int start = 0; start < values.length; start += 2 * width) {
                final int middle = Math.min(start + width, values.length);
                final int end = Math.min(start + 2 * width, values.length);
                int left = start;
                int right = middle;
                int output = start;
                while (left < middle && right < end) {
                    if ((work++ & CANCELLATION_MASK) == 0) {
                        cancellation.checkCancelled();
                    }
                    target[output++] = source[left] <= source[right] ? source[left++] : source[right++];
                }
                while (left < middle) {
                    if ((work++ & CANCELLATION_MASK) == 0) {
                        cancellation.checkCancelled();
                    }
                    target[output++] = source[left++];
                }
                while (right < end) {
                    if ((work++ & CANCELLATION_MASK) == 0) {
                        cancellation.checkCancelled();
                    }
                    target[output++] = source[right++];
                }
            }
            final int[] previous = source;
            source = target;
            target = previous;
            sourceIsValues = !sourceIsValues;
            if (width > values.length / 2) {
                break;
            }
            width *= 2;
        }
        if (!sourceIsValues) {
            for (int index = 0; index < values.length; index++) {
                if ((work++ & CANCELLATION_MASK) == 0) {
                    cancellation.checkCancelled();
                }
                values[index] = source[index];
            }
        }
    }

    /**
     * Enqueues all component nodes except its single-entry header.
     *
     * @param regions the destination worklist
     * @param members the sorted component members
     * @param omitted the header to exclude
     */
    private static void enqueueWithout(@NotNull final ArrayDeque<int[]> regions,
            @NotNull final int[] members,
            final int omitted) {
        if (members.length <= 1) {
            return;
        }
        final int[] child = new int[members.length - 1];
        int cursor = 0;
        for (final int member : members) {
            if (member != omitted) {
                child[cursor++] = member;
            }
        }
        if (cursor != 0) {
            regions.addLast(cursor == child.length ? child : Arrays.copyOf(child, cursor));
        }
    }

    /**
     * Classifies expanded graph nodes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum NodeKind {

        /**
         * A reachable CFG block or a split copy of one.
         */
        BLOCK,

        /**
         * A synthetic selector that branches by the shared dispatch local.
         */
        DISPATCH,

        /**
         * A synthetic edge node that performs moves or assigns a dispatch index.
         */
        HELPER
    }

    /**
     * Stores one mutable expanded node and its ordered outgoing edge occurrences.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Node {

        /**
         * Node classification.
         */
        @NotNull
        final NodeKind kind;

        /**
         * CFG block represented by a block node, otherwise {@code null}.
         */
        @Nullable
        final BlockId block;

        /**
         * Moves executed by a helper before its sole edge.
         */
        @NotNull
        @Unmodifiable
        final List<Move> moves;

        /**
         * Dispatch index assigned by a helper, or {@code -1}.
         */
        final int dispatchIndex;

        /**
         * Ordered edge occurrences.
         */
        @NotNull
        final ArrayList<Edge> edges;

        /**
         * Stores one node without outgoing edges.
         *
         * @param kind the node classification
         * @param block the represented block, or {@code null}
         * @param moves immutable helper moves
         * @param dispatchIndex helper dispatch index, or {@code -1}
         */
        private Node(@NotNull final NodeKind kind,
                @Nullable final BlockId block,
                @NotNull final List<Move> moves,
                final int dispatchIndex) {
            this.kind = kind;
            this.block = block;
            this.moves = List.copyOf(moves);
            this.dispatchIndex = dispatchIndex;
            this.edges = new ArrayList<>();
        }

        /**
         * Creates a reachable CFG block node.
         *
         * @param block the represented block
         * @return a new node without edges
         */
        @NotNull
        private static Node block(@NotNull final BlockId block) {
            return new Node(NodeKind.BLOCK, block, List.of(), -1);
        }

        /**
         * Creates a shared dispatch selector node.
         *
         * @return a new node without edges
         */
        @NotNull
        private static Node dispatch() {
            return new Node(NodeKind.DISPATCH, null, List.of(), -1);
        }

        /**
         * Creates an edge helper node.
         *
         * @param moves moves executed before its edge
         * @param dispatchIndex assigned selector index, or {@code -1}
         * @return a new node without edges
         */
        @NotNull
        private static Node helper(@NotNull final List<Move> moves,
                final int dispatchIndex) {
            return new Node(NodeKind.HELPER, null, moves, dispatchIndex);
        }

        /**
         * Copies node-local data while leaving the outgoing edge list empty.
         *
         * @return a new node ready for remapped copied edges
         */
        @NotNull
        private Node copyWithoutEdges() {
            return new Node(this.kind, this.block, this.moves, this.dispatchIndex);
        }
    }

    /**
     * Stores one mutable target and immutable sequential edge moves.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Edge {

        /**
         * Dense target node, changed when an edge is rerouted.
         */
        int target;

        /**
         * Moves performed immediately before taking the edge.
         */
        @NotNull
        @Unmodifiable
        List<Move> moves;

        /**
         * Stores one edge occurrence.
         *
         * @param target the dense target node
         * @param moves already sequentialized edge moves
         */
        private Edge(final int target, @NotNull final List<Move> moves) {
            this.target = target;
            this.moves = List.copyOf(moves);
        }
    }

    /**
     * Pairs compact SCC output with its ascending local-to-global node mapping.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RegionComponents {

        /**
         * Ascending global node ids indexed by compact local id.
         */
        @NotNull
        private final int[] nodes;

        /**
         * SCC result over compact local ids.
         */
        @NotNull
        private final StronglyConnectedComponents value;

        /**
         * Component index by global node, or {@code -1} outside the region.
         */
        @NotNull
        private final int[] componentOfNode;

        /**
         * Stores both component representations and the global lookup table.
         *
         * @param nodes ascending global node ids indexed by compact local id
         * @param value the SCC result over compact ids
         * @param componentOfNode component index by global node, or {@code -1} outside the region
         * @throws NullPointerException if an argument is {@code null}
         */
        private RegionComponents(@NotNull final int[] nodes,
                @NotNull final StronglyConnectedComponents value,
                @NotNull final int[] componentOfNode) {
            this.nodes = Objects.requireNonNull(nodes, "nodes");
            this.value = Objects.requireNonNull(value, "value");
            this.componentOfNode = Objects.requireNonNull(componentOfNode, "componentOfNode");
        }

        /**
         * Returns a global node's regional component index.
         *
         * @param node the global expanded node identifier
         * @return the component index, or {@code -1} outside this region
         */
        private int componentOf(final int node) {
            return this.componentOfNode[node];
        }
    }

    /**
     * Validates allocator freshness and detects allocator-driven CFG mutation.
     *
     * @param <I> the language-defined instruction type of the guarded CFG
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CheckedLocals<I> implements LocalAllocator {

        /**
         * CFG whose value space and version allocations must not change.
         */
        @NotNull
        private final Cfg<I> cfg;

        /**
         * Caller-supplied allocator.
         */
        @NotNull
        private final LocalAllocator delegate;

        /**
         * Version captured after verification.
         */
        private final long expectedVersion;

        /**
         * Exclusive upper bound of CFG values at the capture point.
         */
        private final int valueCapacity;

        /**
         * Local indices already returned during the operation.
         */
        @NotNull
        private final Set<Integer> allocated;

        /**
         * Captures the CFG value space and delegate.
         *
         * @param cfg the verified unchanged CFG
         * @param delegate the caller allocator
         * @param expectedVersion the version captured after verification
         */
        private CheckedLocals(@NotNull final Cfg<I> cfg,
                @NotNull final LocalAllocator delegate,
                final long expectedVersion) {
            this.cfg = cfg;
            this.delegate = delegate;
            this.expectedVersion = expectedVersion;
            this.valueCapacity = cfg.valueCapacity();
            this.allocated = new HashSet<>();
        }

        /**
         * Allocates and validates an untyped fresh local.
         *
         * @return the validated local
         * @throws NullPointerException if the delegate returns {@code null}
         * @throws IllegalArgumentException if it collides with the CFG or a prior allocation
         * @throws ConcurrentModificationException if the delegate mutates the CFG
         */
        @NotNull
        @Override
        public ValueId newLocal() {
            return this.checked(this.delegate.newLocal(), "newLocal result");
        }

        /**
         * Allocates and validates a fresh local with a type hint.
         *
         * @param value the local whose representation is copied
         * @return the validated local
         * @throws NullPointerException if {@code value} or the delegate result is {@code null}
         * @throws IllegalArgumentException if it collides with the CFG or a prior allocation
         * @throws ConcurrentModificationException if the delegate mutates the CFG
         */
        @NotNull
        @Override
        public ValueId newLocalLike(@NotNull final ValueId value) {
            Objects.requireNonNull(value, "value");
            return this.checked(this.delegate.newLocalLike(value), "newLocalLike result");
        }

        /**
         * Applies version, null, CFG-space and uniqueness checks in that order.
         *
         * @param value the delegate result
         * @param name the operation name for a null message
         * @return the validated value
         * @throws NullPointerException if {@code value} is {@code null}
         * @throws IllegalArgumentException if it is not fresh
         * @throws ConcurrentModificationException if the CFG changed
         */
        @NotNull
        private ValueId checked(@Nullable final ValueId value, @NotNull final String name) {
            if (this.cfg.version() != this.expectedVersion) {
                throw new ConcurrentModificationException("CFG changed during local allocation");
            }
            final ValueId checked = Objects.requireNonNull(value, name);
            if (checked.index() < this.valueCapacity) {
                throw new IllegalArgumentException("local allocator returned CFG value " + checked);
            }
            if (!this.allocated.add(checked.index())) {
                throw new IllegalArgumentException("local allocator returned repeated value " + checked);
            }
            return checked;
        }
    }
}
