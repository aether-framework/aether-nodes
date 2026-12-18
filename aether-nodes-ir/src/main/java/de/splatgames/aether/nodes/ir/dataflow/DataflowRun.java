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

package de.splatgames.aether.nodes.ir.dataflow;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ir.cfg.BlockCall;
import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.Edge;
import de.splatgames.aether.nodes.ir.cfg.InstId;
import de.splatgames.aether.nodes.ir.graph.GraphOrder;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Objects;

/**
 * Owns the mutable, single-use state of one bounded dataflow fixpoint computation.
 *
 * <p>Topology and instruction rows are flattened before iteration, avoiding per-visit row construction. Each visit
 * constructs the {@link BlockId} required by the block-start hook. Dense reverse-postorder priorities feed a
 * duplicate-suppressing heap, preserving deterministic ordering without scanning the whole graph. Instances are
 * confined to the calling thread.
 *
 * @param <I> the language-defined CFG instruction type
 * @param <L> the lattice state type
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DataflowRun<I, L> {

    /**
     * Number of block visits between cancellation polls in the fixpoint loop.
     */
    private static final long CANCELLATION_INTERVAL = 1_024L;

    /**
     * CFG whose captured topology is analysed.
     */
    @NotNull
    private final Cfg<I> cfg;

    /**
     * User-supplied monotone transfer hooks.
     */
    @NotNull
    private final DataflowAnalysis<I, L> analysis;

    /**
     * Immutable options controlling this run.
     */
    @NotNull
    private final DataflowOptions options;

    /**
     * CFG version captured before any user hook runs.
     */
    private final long expectedVersion;

    /**
     * Block capacity captured before any user hook runs.
     */
    private final int blockCapacity;

    /**
     * Instruction capacity captured before any user hook runs.
     */
    private final int instructionCapacity;

    /**
     * Analysis name captured exactly once.
     */
    @NotNull
    private final String analysisName;

    /**
     * Direction captured exactly once.
     */
    @NotNull
    private final Direction direction;

    /**
     * Bottom state captured exactly once.
     */
    @NotNull
    private final L bottom;

    /**
     * Boundary state captured exactly once.
     */
    @NotNull
    private final L boundary;

    /**
     * Effective positive visit limit for the captured block capacity.
     */
    private final long blockVisitLimit;

    /**
     * Cancellation token cached from the immutable options.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Captures the fixed inputs and the four once-per-solve analysis properties.
     *
     * @param cfg the CFG that must remain unchanged
     * @param analysis the monotone analysis hooks
     * @param options the immutable solve options
     * @throws NullPointerException if an argument or captured analysis property is {@code null}
     * @throws ConcurrentModificationException if an initial analysis property hook mutates the CFG
     */
    DataflowRun(@NotNull final Cfg<I> cfg,
            @NotNull final DataflowAnalysis<I, L> analysis,
            @NotNull final DataflowOptions options) {
        this.cfg = Objects.requireNonNull(cfg, "cfg");
        this.analysis = Objects.requireNonNull(analysis, "analysis");
        this.options = Objects.requireNonNull(options, "options");
        this.expectedVersion = cfg.version();
        this.blockCapacity = cfg.blockCapacity();
        this.instructionCapacity = cfg.instructionCapacity();
        this.analysisName = Objects.requireNonNull(
                analysis.name(),
                "dataflow analysis name() returned null");
        this.direction = Objects.requireNonNull(
                analysis.direction(),
                "dataflow analysis " + this.analysisName + " direction() returned null");
        this.bottom = Objects.requireNonNull(
                analysis.bottom(),
                "dataflow analysis " + this.analysisName + " bottom() returned null");
        this.boundary = Objects.requireNonNull(
                analysis.boundary(),
                "dataflow analysis " + this.analysisName + " boundary() returned null");
        this.blockVisitLimit = options.maxBlockVisitsFor(this.blockCapacity);
        this.cancellation = options.cancellation();
        this.requireUnchanged();
    }

    /**
     * Computes the fixpoint or returns the latest states at the visit limit.
     *
     * @return an immutable result owning the completed state arrays
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     * @throws ConcurrentModificationException if an analysis hook mutates the CFG
     * @throws NullPointerException if an analysis hook returns {@code null}
     * @throws IllegalArgumentException if the CFG graph view violates graph invariants
     */
    @NotNull
    DataflowResult<L> solve() {
        this.cancellation.checkCancelled();
        final GraphOrder order = GraphOrder.of(this.cfg.asGraph(), this.cancellation);
        final int reachableCount = order.reachableCount();
        final int[] priorityOf = new int[this.blockCapacity];
        final int[] blockOfPriority = new int[reachableCount];
        final boolean[] reachable = new boolean[this.blockCapacity];
        Arrays.fill(priorityOf, -1);
        final int[] reversePostorder = order.reversePostorder();
        for (int rpo = 0; rpo < reachableCount; rpo++) {
            final int block = reversePostorder[rpo];
            final int priority = this.direction == Direction.FORWARD ? rpo : reachableCount - 1 - rpo;
            priorityOf[block] = priority;
            blockOfPriority[priority] = block;
            reachable[block] = true;
        }

        final int[] flowOffsets = this.buildFlowOffsets(reachable);
        final Edge[] flowEdges = this.buildFlowEdges(reachable, flowOffsets);
        final int[] neighbourOffsets = this.buildNeighbourOffsets(reachable);
        final int[] neighbours = this.buildNeighbours(reachable, neighbourOffsets);
        final int[] instructionOffsets = this.buildInstructionOffsets(reachable);
        final InstId[] instructions = this.buildInstructions(reachable, instructionOffsets);
        final boolean[] widensAt = this.findWideningPoints(order, flowOffsets, flowEdges);

        final Object[] blockStart = new Object[this.blockCapacity];
        final Object[] blockEnd = new Object[this.blockCapacity];
        final boolean[] visited = new boolean[this.blockCapacity];
        final int[] headerVisits = new int[this.blockCapacity];
        final Object[] beforeInstruction = this.options.instructionStates()
                ? new Object[this.instructionCapacity]
                : null;
        final Object[] backwardEdgeStart = this.direction == Direction.BACKWARD
                ? new Object[this.blockCapacity]
                : null;
        final BlockWorklist worklist = new BlockWorklist(reachableCount);
        for (int priority = 0; priority < reachableCount; priority++) {
            worklist.push(priority);
        }

        long blockVisits = 0L;
        boolean converged = true;
        while (!worklist.isEmpty()) {
            if (blockVisits == this.blockVisitLimit) {
                converged = false;
                break;
            }
            blockVisits++;
            if (blockVisits % CANCELLATION_INTERVAL == 0L) {
                this.cancellation.checkCancelled();
            }
            final int priority = worklist.pop();
            final int block = blockOfPriority[priority];
            final boolean changed;
            if (this.direction == Direction.FORWARD) {
                changed = this.visitForward(
                        block,
                        flowOffsets,
                        flowEdges,
                        instructionOffsets,
                        instructions,
                        widensAt,
                        headerVisits,
                        visited,
                        blockStart,
                        blockEnd,
                        beforeInstruction,
                        priorityOf);
            } else {
                changed = this.visitBackward(
                        block,
                        flowOffsets,
                        flowEdges,
                        instructionOffsets,
                        instructions,
                        widensAt,
                        headerVisits,
                        visited,
                        blockStart,
                        blockEnd,
                        beforeInstruction,
                        Objects.requireNonNull(backwardEdgeStart, "backwardEdgeStart"));
            }
            if (changed) {
                for (int index = neighbourOffsets[block]; index < neighbourOffsets[block + 1]; index++) {
                    final int neighbour = neighbours[index];
                    final int neighbourPriority = priorityOf[neighbour];
                    if (neighbourPriority >= 0) {
                        worklist.push(neighbourPriority);
                    }
                }
            }
        }

        this.requireUnchanged();
        return new DataflowResult<>(
                this.analysisName,
                this.direction,
                converged,
                blockVisits,
                this.blockVisitLimit,
                this.bottom,
                blockStart,
                blockEnd,
                reachable,
                beforeInstruction);
    }

    /**
     * Visits one block in forward direction and stores its newest program-point states.
     *
     * @param block the dense block index
     * @param flowOffsets incoming-edge CSR offsets
     * @param flowEdges incoming edges grouped by target
     * @param instructionOffsets instruction CSR offsets
     * @param instructions instructions grouped in program order
     * @param widensAt widening-point flags
     * @param headerVisits saturating widening-point visit counts
     * @param visited prior-visit flags
     * @param blockStart mutable block-start states
     * @param blockEnd mutable block-end states
     * @param beforeInstruction optional mutable instruction states
     * @param priorityOf reachability and priority mapping
     * @return whether the forward fixpoint variable changed
     */
    private boolean visitForward(final int block,
            @NotNull final int[] flowOffsets,
            @NotNull final Edge[] flowEdges,
            @NotNull final int[] instructionOffsets,
            @NotNull final InstId[] instructions,
            @NotNull final boolean[] widensAt,
            @NotNull final int[] headerVisits,
            @NotNull final boolean[] visited,
            @NotNull final Object[] blockStart,
            @NotNull final Object[] blockEnd,
            @Nullable final Object[] beforeInstruction,
            @NotNull final int[] priorityOf) {
        final BlockId blockId = new BlockId(block);
        L input = null;
        for (int index = flowOffsets[block]; index < flowOffsets[block + 1]; index++) {
            final Edge edge = flowEdges[index];
            final int predecessor = edge.from().index();
            if (priorityOf[predecessor] < 0 || !visited[predecessor]) {
                continue;
            }
            final L contribution = this.requireHook(
                    this.analysis.edge(this.cfg, edge, this.state(blockEnd[predecessor])),
                    "edge",
                    edge);
            input = input == null
                    ? contribution
                    : this.requireHook(this.analysis.join(input, contribution), "join", blockId);
        }
        if (block == this.cfg.entry().index()) {
            input = input == null
                    ? this.boundary
                    : this.requireHook(this.analysis.join(this.boundary, input), "join", blockId);
        }
        if (input == null) {
            input = this.bottom;
        }
        if (widensAt[block] && this.advanceHeaderVisit(headerVisits, block)) {
            input = this.requireHook(
                    this.analysis.widen(this.state(blockStart[block]), input),
                    "widen",
                    blockId);
        }
        L state = this.requireHook(
                this.analysis.atBlockStart(this.cfg, blockId, input),
                "atBlockStart",
                blockId);
        for (int index = instructionOffsets[block]; index < instructionOffsets[block + 1]; index++) {
            final InstId instruction = instructions[index];
            if (beforeInstruction != null) {
                beforeInstruction[instruction.index()] = state;
            }
            state = this.requireHook(
                    this.analysis.transfer(this.cfg, instruction, state),
                    "transfer",
                    instruction);
        }
        final boolean changed = !visited[block]
                || !this.analysis.same(state, this.state(blockEnd[block]));
        blockStart[block] = input;
        blockEnd[block] = state;
        visited[block] = true;
        return changed;
    }

    /**
     * Visits one block in backward direction and stores its newest program-point states.
     *
     * @param block the dense block index
     * @param flowOffsets outgoing-edge CSR offsets
     * @param flowEdges outgoing edges grouped by source
     * @param instructionOffsets instruction CSR offsets
     * @param instructions instructions grouped in program order
     * @param widensAt widening-point flags
     * @param headerVisits saturating widening-point visit counts
     * @param visited prior-visit flags
     * @param blockStart mutable block-start states
     * @param blockEnd mutable block-end states
     * @param beforeInstruction optional mutable instruction states
     * @param backwardEdgeStart states before the block-start hook for edge-specific parameter mapping
     * @return whether the backward fixpoint variable changed
     */
    private boolean visitBackward(final int block,
            @NotNull final int[] flowOffsets,
            @NotNull final Edge[] flowEdges,
            @NotNull final int[] instructionOffsets,
            @NotNull final InstId[] instructions,
            @NotNull final boolean[] widensAt,
            @NotNull final int[] headerVisits,
            @NotNull final boolean[] visited,
            @NotNull final Object[] blockStart,
            @NotNull final Object[] blockEnd,
            @Nullable final Object[] beforeInstruction,
            @NotNull final Object[] backwardEdgeStart) {
        final BlockId blockId = new BlockId(block);
        L output = null;
        for (int index = flowOffsets[block]; index < flowOffsets[block + 1]; index++) {
            final Edge edge = flowEdges[index];
            final Object targetState = backwardEdgeStart[edge.to().index()];
            final L contribution = this.requireHook(
                    this.analysis.edge(
                            this.cfg,
                            edge,
                            targetState == null ? this.bottom : this.state(targetState)),
                    "edge",
                    edge);
            output = output == null
                    ? contribution
                    : this.requireHook(this.analysis.join(output, contribution), "join", blockId);
        }
        if (output == null) {
            output = this.boundary;
        }
        if (widensAt[block] && this.advanceHeaderVisit(headerVisits, block)) {
            output = this.requireHook(
                    this.analysis.widen(this.state(blockEnd[block]), output),
                    "widen",
                    blockId);
        }
        L state = output;
        for (int index = instructionOffsets[block + 1] - 1; index >= instructionOffsets[block]; index--) {
            final InstId instruction = instructions[index];
            state = this.requireHook(
                    this.analysis.transfer(this.cfg, instruction, state),
                    "transfer",
                    instruction);
            if (beforeInstruction != null) {
                beforeInstruction[instruction.index()] = state;
            }
        }
        final L edgeStart = state;
        state = this.requireHook(
                this.analysis.atBlockStart(this.cfg, blockId, edgeStart),
                "atBlockStart",
                blockId);
        final boolean changed = !visited[block]
                || !this.analysis.same(edgeStart, this.state(backwardEdgeStart[block]))
                || !this.analysis.same(state, this.state(blockStart[block]));
        blockEnd[block] = output;
        backwardEdgeStart[block] = edgeStart;
        blockStart[block] = state;
        visited[block] = true;
        return changed;
    }

    /**
     * Counts direction-specific contribution edges per reachable block.
     *
     * @param reachable entry-reachability flags
     * @return CSR offsets of length {@code blockCapacity + 1}
     */
    @NotNull
    private int[] buildFlowOffsets(@NotNull final boolean[] reachable) {
        final int[] offsets = new int[this.blockCapacity + 1];
        for (int block = 0; block < this.blockCapacity; block++) {
            int count = 0;
            if (reachable[block]) {
                final BlockId blockId = new BlockId(block);
                count = this.direction == Direction.FORWARD
                        ? this.cfg.predecessors(blockId).size()
                        : this.cfg.successors(blockId).size();
            }
            offsets[block + 1] = Math.addExact(offsets[block], count);
        }
        return offsets;
    }

    /**
     * Flattens direction-specific contribution edges once before iteration.
     *
     * @param reachable entry-reachability flags
     * @param offsets precomputed edge offsets
     * @return incoming edges for forward flow or outgoing edges for backward flow
     */
    @NotNull
    private Edge[] buildFlowEdges(@NotNull final boolean[] reachable,
            @NotNull final int[] offsets) {
        final Edge[] edges = new Edge[offsets[this.blockCapacity]];
        for (int block = 0; block < this.blockCapacity; block++) {
            if (!reachable[block]) {
                continue;
            }
            final BlockId blockId = new BlockId(block);
            int destination = offsets[block];
            if (this.direction == Direction.FORWARD) {
                for (final Edge edge : this.cfg.predecessors(blockId)) {
                    edges[destination++] = edge;
                }
            } else {
                final List<BlockCall> calls = this.cfg.successors(blockId);
                for (int successor = 0; successor < calls.size(); successor++) {
                    edges[destination++] = new Edge(blockId, successor, calls.get(successor).target());
                }
            }
        }
        return edges;
    }

    /**
     * Counts blocks to schedule after a direction-specific fixpoint variable changes.
     *
     * @param reachable entry-reachability flags
     * @return CSR offsets of length {@code blockCapacity + 1}
     */
    @NotNull
    private int[] buildNeighbourOffsets(@NotNull final boolean[] reachable) {
        final int[] offsets = new int[this.blockCapacity + 1];
        for (int block = 0; block < this.blockCapacity; block++) {
            int count = 0;
            if (reachable[block]) {
                final BlockId blockId = new BlockId(block);
                count = this.direction == Direction.FORWARD
                        ? this.cfg.successors(blockId).size()
                        : this.cfg.predecessors(blockId).size();
            }
            offsets[block + 1] = Math.addExact(offsets[block], count);
        }
        return offsets;
    }

    /**
     * Flattens direction-specific scheduling neighbours once before iteration.
     *
     * @param reachable entry-reachability flags
     * @param offsets precomputed neighbour offsets
     * @return target blocks for forward flow or source blocks for backward flow
     */
    @NotNull
    private int[] buildNeighbours(@NotNull final boolean[] reachable,
            @NotNull final int[] offsets) {
        final int[] neighbours = new int[offsets[this.blockCapacity]];
        for (int block = 0; block < this.blockCapacity; block++) {
            if (!reachable[block]) {
                continue;
            }
            final BlockId blockId = new BlockId(block);
            int destination = offsets[block];
            if (this.direction == Direction.FORWARD) {
                for (final BlockCall call : this.cfg.successors(blockId)) {
                    neighbours[destination++] = call.target().index();
                }
            } else {
                for (final Edge edge : this.cfg.predecessors(blockId)) {
                    neighbours[destination++] = edge.from().index();
                }
            }
        }
        return neighbours;
    }

    /**
     * Counts live instructions per reachable block without querying removed blocks.
     *
     * @param reachable entry-reachability flags
     * @return CSR offsets of length {@code blockCapacity + 1}
     */
    @NotNull
    private int[] buildInstructionOffsets(@NotNull final boolean[] reachable) {
        final int[] offsets = new int[this.blockCapacity + 1];
        for (int block = 0; block < this.blockCapacity; block++) {
            int count = 0;
            final BlockId blockId = new BlockId(block);
            if (reachable[block] && this.cfg.isLive(blockId)) {
                count = this.cfg.instructions(blockId).size();
            }
            offsets[block + 1] = Math.addExact(offsets[block], count);
        }
        return offsets;
    }

    /**
     * Flattens instruction rows in program order without querying removed blocks.
     *
     * @param reachable entry-reachability flags
     * @param offsets precomputed instruction offsets
     * @return reachable live instructions grouped by block
     */
    @NotNull
    private InstId[] buildInstructions(@NotNull final boolean[] reachable,
            @NotNull final int[] offsets) {
        final InstId[] instructions = new InstId[offsets[this.blockCapacity]];
        for (int block = 0; block < this.blockCapacity; block++) {
            final BlockId blockId = new BlockId(block);
            if (!reachable[block] || !this.cfg.isLive(blockId)) {
                continue;
            }
            int destination = offsets[block];
            for (final InstId instruction : this.cfg.instructions(blockId)) {
                instructions[destination++] = instruction;
            }
        }
        return instructions;
    }

    /**
     * Marks blocks incident to a retreating edge in the active flow direction.
     *
     * @param order deterministic graph order
     * @param offsets direction-specific contribution-edge offsets
     * @param edges direction-specific contribution edges
     * @return widening-point flags indexed by block id
     */
    @NotNull
    private boolean[] findWideningPoints(@NotNull final GraphOrder order,
            @NotNull final int[] offsets,
            @NotNull final Edge[] edges) {
        final boolean[] result = new boolean[this.blockCapacity];
        for (int block = 0; block < this.blockCapacity; block++) {
            for (int index = offsets[block]; index < offsets[block + 1]; index++) {
                final Edge edge = edges[index];
                if (order.isRetreating(edge.from().index(), edge.to().index())) {
                    result[block] = true;
                    break;
                }
            }
        }
        return result;
    }

    /**
     * Advances one saturating header counter and decides whether widening applies.
     *
     * @param headerVisits mutable per-block counts
     * @param block the widening-point block
     * @return whether the count before this visit reached the configured threshold
     */
    private boolean advanceHeaderVisit(@NotNull final int[] headerVisits, final int block) {
        final int prior = headerVisits[block];
        if (prior < Integer.MAX_VALUE) {
            headerVisits[block] = prior + 1;
        }
        return prior >= this.options.widenAfter();
    }

    /**
     * Casts one non-null state stored in a solver-owned object array.
     *
     * @param state the state written by the same analysis instance
     * @return the state as the run's lattice type
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private L state(@NotNull final Object state) {
        return (L) state;
    }

    /**
     * Rejects a null value returned by an analysis hook with actionable context.
     *
     * @param value the hook result
     * @param hook the hook name
     * @param point the block, edge or instruction described only when the hook returned {@code null}
     * @return the non-null hook result
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    private L requireHook(@Nullable final L value,
            @NotNull final String hook,
            @NotNull final Object point) {
        if (value == null) {
            throw new NullPointerException(
                    "dataflow analysis " + this.analysisName + " " + hook + "() returned null at " + point);
        }
        return value;
    }

    /**
     * Rejects any CFG mutation observed since construction.
     *
     * @throws ConcurrentModificationException if the captured version changed
     */
    private void requireUnchanged() {
        if (this.cfg.version() != this.expectedVersion) {
            throw new ConcurrentModificationException("CFG changed during dataflow analysis: " + this.cfg);
        }
    }
}
