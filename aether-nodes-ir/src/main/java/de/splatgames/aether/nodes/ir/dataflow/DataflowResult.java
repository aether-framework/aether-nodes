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

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.ir.IrCodes;
import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.InstId;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Captures immutable program-point states and convergence metadata from one dataflow solve.
 *
 * <h2>Reporting</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=dataflowNotConverged :
 * final Cfg<DemoInst> cfg = Cfg.create(INSTRUCTIONS);
 * cfg.append(cfg.entry(), new DemoInst.Jump(new BlockCall(cfg.entry(), List.of())));
 * final DataflowAnalysis<DemoInst, Integer> counter = new DataflowAnalysis<>() {
 *     @NotNull
 *     @Override
 *     public String name() {
 *         return "counter";
 *     }
 *
 *     @NotNull
 *     @Override
 *     public Direction direction() {
 *         return Direction.FORWARD;
 *     }
 *
 *     @NotNull
 *     @Override
 *     public Integer bottom() {
 *         return 0;
 *     }
 *
 *     @NotNull
 *     @Override
 *     public Integer boundary() {
 *         return 0;
 *     }
 *
 *     @NotNull
 *     @Override
 *     public Integer join(@NotNull final Integer left, @NotNull final Integer right) {
 *         return Math.max(left, right);
 *     }
 *
 *     @NotNull
 *     @Override
 *     public Integer transfer(@NotNull final Cfg<DemoInst> graph,
 *             @NotNull final InstId instruction,
 *             @NotNull final Integer state) {
 *         return state + 1;
 *     }
 * };
 * final DataflowResult<Integer> result = DataflowSolver.solve(
 *         cfg,
 *         counter,
 *         DataflowOptions.defaults().withMaxBlockVisits(3));
 * final Diagnostics diagnostics = Diagnostics.create();
 * final boolean reported = result.reportIfNotConverged(diagnostics, "counter", "demo");
 * diagnostics.finish();
 * return reported;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Program points</h2>
 * {@link #atBlockStart(BlockId)} is the public block-entry state: the joined incoming contribution before the
 * block-start hook in a forward analysis, and the post-hook state in a backward analysis. A backward edge hook
 * separately receives the pre-hook state so it can map block parameters to source arguments. {@link
 * #atBlockEnd(BlockId)} is the state after the final transfer in a forward analysis and the joined outgoing
 * contribution before the reverse instruction sweep in a backward analysis.
 *
 * <p>{@link #beforeInstruction(InstId)} always denotes the program point immediately before the instruction in program
 * order. Forward solving records before transfer; backward solving records after reverse transfer. Instruction states
 * are available only when requested through {@link DataflowOptions#withInstructionStates(boolean)}.
 *
 * <h2>Reachability and bounds</h2>
 * Unreachable blocks and reachable blocks not visited before a cap return the captured bottom value. Instructions not
 * visited likewise return bottom. Queries are bounded by the block and instruction capacities captured at solve time;
 * an identifier added later is out of range. A smaller identifier from another CFG cannot be distinguished and queries
 * the unrelated position at the same index.
 *
 * <p>The effective visit limit is always positive. Visits never exceed it, and a non-converged result has exactly the
 * limit as its visit count. {@link #reportIfNotConverged(Diagnostics, String, String)} emits {@code AN0553}; its return
 * reports the convergence condition rather than diagnostic-policy suppression. {@link Diagnostics#isEnabled} with
 * {@link IrCodes#DATAFLOW_NOT_CONVERGED} answers whether policy enables that warning.
 *
 * <h2>Thread safety</h2>
 * The result structure is immutable and thread-safe. Sharing it is safe when the analysis's lattice values are also
 * immutable or thread-safe.
 *
 * @param <L> the lattice state type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DataflowSolver
 */
@Debug.Renderer(text = "toString()")
public final class DataflowResult<L> {

    /**
     * Analysis name captured exactly once at solve start.
     */
    @NotNull
    private final String analysisName;

    /**
     * Direction captured exactly once at solve start.
     */
    @NotNull
    private final Direction direction;

    /**
     * Whether the worklist emptied before the visit limit.
     */
    private final boolean converged;

    /**
     * Number of completed block visits.
     */
    private final long blockVisits;

    /**
     * Effective positive visit limit.
     */
    private final long blockVisitLimit;

    /**
     * Bottom state substituted for uncomputed positions.
     */
    @NotNull
    private final L bottom;

    /**
     * Block-start states indexed by captured block id, with null for uncomputed positions.
     */
    @NotNull
    private final Object[] blockStart;

    /**
     * Block-end states indexed by captured block id, with null for uncomputed positions.
     */
    @NotNull
    private final Object[] blockEnd;

    /**
     * Entry reachability flags indexed by captured block id.
     */
    @NotNull
    private final boolean[] reachable;

    /**
     * Optional before-instruction states indexed by captured instruction id.
     */
    @Nullable
    private final Object[] beforeInstruction;

    /**
     * Takes ownership of arrays produced by a completed solver run.
     *
     * @param analysisName the captured analysis name
     * @param direction the captured analysis direction
     * @param converged whether the worklist emptied
     * @param blockVisits the completed visit count
     * @param blockVisitLimit the effective positive visit limit
     * @param bottom the captured bottom state
     * @param blockStart block-start states by id
     * @param blockEnd block-end states by id
     * @param reachable reachability by block id
     * @param beforeInstruction optional before-instruction states by id
     */
    DataflowResult(@NotNull final String analysisName,
            @NotNull final Direction direction,
            final boolean converged,
            final long blockVisits,
            final long blockVisitLimit,
            @NotNull final L bottom,
            @NotNull final Object[] blockStart,
            @NotNull final Object[] blockEnd,
            @NotNull final boolean[] reachable,
            @Nullable final Object[] beforeInstruction) {
        this.analysisName = analysisName;
        this.direction = direction;
        this.converged = converged;
        this.blockVisits = blockVisits;
        this.blockVisitLimit = blockVisitLimit;
        this.bottom = bottom;
        this.blockStart = blockStart;
        this.blockEnd = blockEnd;
        this.reachable = reachable;
        this.beforeInstruction = beforeInstruction;
    }

    /**
     * Returns the analysis name captured at solve start.
     *
     * @return the non-null stable name
     */
    @NotNull
    @Contract(pure = true)
    public String analysisName() {
        return this.analysisName;
    }

    /**
     * Returns the flow direction captured at solve start.
     *
     * @return the forward or backward direction
     */
    @NotNull
    @Contract(pure = true)
    public Direction direction() {
        return this.direction;
    }

    /**
     * Reports whether the worklist emptied before the visit limit.
     *
     * @return {@code true} for a completed fixpoint
     */
    @Contract(pure = true)
    public boolean converged() {
        return this.converged;
    }

    /**
     * Returns the number of completed block visits.
     *
     * @return a value no greater than {@link #blockVisitLimit()}
     */
    @Range(from = 0, to = Long.MAX_VALUE)
    @Contract(pure = true)
    public long blockVisits() {
        return this.blockVisits;
    }

    /**
     * Returns the effective positive visit limit used by the solve.
     *
     * @return the explicit or CFG-derived limit
     */
    @Range(from = 1, to = Long.MAX_VALUE)
    @Contract(pure = true)
    public long blockVisitLimit() {
        return this.blockVisitLimit;
    }

    /**
     * Reports whether before-instruction states were retained.
     *
     * @return {@code true} when {@link #beforeInstruction(InstId)} is available
     */
    @Contract(pure = true)
    public boolean instructionStates() {
        return this.beforeInstruction != null;
    }

    /**
     * Reports whether a block was reachable from the captured CFG entry.
     *
     * @param block the block identifier to query
     * @return whether the block was entry-reachable at solve time
     * @throws NullPointerException if {@code block} is {@code null}
     * @throws IndexOutOfBoundsException if its index is outside the captured block capacity
     */
    @Contract(pure = true)
    public boolean isReachable(@NotNull final BlockId block) {
        return this.reachable[this.requireBlock(block)];
    }

    /**
     * Returns the state at a block's start program point.
     *
     * @param block the block identifier to query
     * @return the computed state, or bottom when unreachable or unvisited
     * @throws NullPointerException if {@code block} is {@code null}
     * @throws IndexOutOfBoundsException if its index is outside the captured block capacity
     */
    @NotNull
    @Contract(pure = true)
    public L atBlockStart(@NotNull final BlockId block) {
        final Object state = this.blockStart[this.requireBlock(block)];
        // Solver arrays contain only L instances and null sentinels.
        @SuppressWarnings("unchecked") final L typed = state == null ? this.bottom : (L) state;
        return typed;
    }

    /**
     * Returns the state at a block's end program point.
     *
     * @param block the block identifier to query
     * @return the computed state, or bottom when unreachable or unvisited
     * @throws NullPointerException if {@code block} is {@code null}
     * @throws IndexOutOfBoundsException if its index is outside the captured block capacity
     */
    @NotNull
    @Contract(pure = true)
    public L atBlockEnd(@NotNull final BlockId block) {
        final Object state = this.blockEnd[this.requireBlock(block)];
        // Solver arrays contain only L instances and null sentinels.
        @SuppressWarnings("unchecked") final L typed = state == null ? this.bottom : (L) state;
        return typed;
    }

    /**
     * Returns the state immediately before an instruction in program order.
     *
     * <p>The option precondition is checked before the identifier and its range.
     *
     * @param instruction the instruction identifier to query
     * @return the retained state, or bottom when the instruction was not visited
     * @throws IllegalStateException if instruction states were not retained
     * @throws NullPointerException if {@code instruction} is {@code null} and states were retained
     * @throws IndexOutOfBoundsException if its index is outside the captured instruction capacity
     */
    @NotNull
    @Contract(pure = true)
    public L beforeInstruction(@NotNull final InstId instruction) {
        if (this.beforeInstruction == null) {
            throw new IllegalStateException(
                    "instruction states were not kept; use DataflowOptions.withInstructionStates(true)");
        }
        final int index = Objects.requireNonNull(instruction, "instruction").index();
        if (index >= this.beforeInstruction.length) {
            throw new IndexOutOfBoundsException(
                    "instruction index " + index + " outside [0, " + this.beforeInstruction.length + ")");
        }
        final Object state = this.beforeInstruction[index];
        // Solver arrays contain only L instances and null sentinels.
        @SuppressWarnings("unchecked") final L typed = state == null ? this.bottom : (L) state;
        return typed;
    }

    /**
     * Reports {@code AN0553} when the solve reached its visit limit.
     *
     * <p>The supplied analysis name is independent from {@link #analysisName()} so callers may render a contextual
     * display name. The return value is {@code true} whenever non-convergence caused a report attempt, including when
     * diagnostic policy suppresses the warning.
     *
     * @param diagnostics the open collector receiving the warning
     * @param analysis the analysis name rendered as code
     * @param unit the IR unit name rendered as code
     * @return {@code true} when the result did not converge; otherwise {@code false}
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if {@code diagnostics} is finished and a warning is reported
     */
    public boolean reportIfNotConverged(@NotNull final Diagnostics diagnostics,
            @NotNull final String analysis,
            @NotNull final String unit) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(analysis, "analysis");
        Objects.requireNonNull(unit, "unit");
        if (this.converged) {
            return false;
        }
        diagnostics.report(
                IrCodes.DATAFLOW_NOT_CONVERGED,
                null,
                Arg.code("analysis", analysis),
                Arg.number("limit", this.blockVisitLimit),
                Arg.code("unit", unit));
        return true;
    }

    /**
     * Returns a bounded summary without lattice-state dumps.
     *
     * @return the name, direction and convergence counters
     */
    @NotNull
    @Override
    public String toString() {
        return "DataflowResult[analysis=" + this.analysisName
                + ", direction=" + this.direction
                + ", converged=" + this.converged
                + ", blockVisits=" + this.blockVisits
                + ", limit=" + this.blockVisitLimit + "]";
    }

    /**
     * Validates a block identifier against the captured block capacity.
     *
     * @param block the non-null identifier to validate
     * @return its in-range dense index
     * @throws NullPointerException if {@code block} is {@code null}
     * @throws IndexOutOfBoundsException if its index is outside the captured block capacity
     */
    private int requireBlock(@NotNull final BlockId block) {
        final int index = Objects.requireNonNull(block, "block").index();
        if (index >= this.blockStart.length) {
            throw new IndexOutOfBoundsException(
                    "block index " + index + " outside [0, " + this.blockStart.length + ")");
        }
        return index;
    }
}
