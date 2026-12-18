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

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.ir.cfg.BlockCall;
import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.Edge;
import de.splatgames.aether.nodes.ir.cfg.InstId;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.List;

/**
 * Fuzzes bounded CFG decoding and cross-checks solver determinism and fixpoints.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DataflowFuzzTest {

    /**
     * Maximum number of decoded CFG blocks.
     */
    private static final int MAX_BLOCKS = 64;

    /**
     * Visit cap used by both analyses.
     */
    private static final long VISIT_LIMIT = 4_096L;

    /**
     * Sweep cap for the independent round-robin reference.
     */
    private static final int REFERENCE_SWEEPS = 4_096;

    @FuzzTest
    @DisplayName("bounded CFGs solve deterministically and agree with a round-robin fixpoint")
    void fuzzDataflow(@NotNull final byte[] data) {
        final Cfg<DfInst> cfg = decode(data);
        verifyAnalysis(cfg, new ReachingDefinitions());
        verifyAnalysis(cfg, new LivenessAnalysis());
    }

    /**
     * Runs one analysis twice, validates its stored equations and compares an independent iteration order.
     *
     * @param cfg the decoded CFG
     * @param analysis the finite bit-vector analysis
     */
    private static void verifyAnalysis(@NotNull final Cfg<DfInst> cfg,
            @NotNull final DataflowAnalysis<DfInst, DenseBits> analysis) {
        final DataflowOptions options = DataflowOptions.defaults().withMaxBlockVisits(VISIT_LIMIT);
        final DataflowResult<DenseBits> first = DataflowSolver.solve(cfg, analysis, options);
        final DataflowResult<DenseBits> second = DataflowSolver.solve(cfg, analysis, options);
        if (first.converged() != second.converged() || first.blockVisits() != second.blockVisits()) {
            throw new AssertionError("repeated solve metadata differed");
        }
        for (int index = 0; index < cfg.blockCapacity(); index++) {
            final BlockId block = new BlockId(index);
            if (first.isReachable(block) != second.isReachable(block)
                    || !first.atBlockStart(block).equals(second.atBlockStart(block))
                    || !first.atBlockEnd(block).equals(second.atBlockEnd(block))) {
                throw new AssertionError("repeated solve states differed");
            }
        }
        if (first.converged()) {
            verifyStoredFixpoint(cfg, analysis, first);
            verifyRoundRobin(cfg, analysis, first);
        }
    }

    /**
     * Re-evaluates every reachable block from stored neighbour states.
     *
     * @param cfg the decoded CFG
     * @param analysis the finite analysis
     * @param result the converged solver result
     */
    private static void verifyStoredFixpoint(@NotNull final Cfg<DfInst> cfg,
            @NotNull final DataflowAnalysis<DfInst, DenseBits> analysis,
            @NotNull final DataflowResult<DenseBits> result) {
        for (int index = 0; index < cfg.blockCapacity(); index++) {
            final BlockId block = new BlockId(index);
            if (!result.isReachable(block)) {
                continue;
            }
            if (analysis.direction() == Direction.FORWARD) {
                final DenseBits input = forwardInput(cfg, analysis, result, block);
                if (!input.equals(result.atBlockStart(block))) {
                    throw new AssertionError("stored forward block-start state was not a fixpoint");
                }
                final DenseBits output = transferForward(cfg, analysis, block, input);
                if (!output.equals(result.atBlockEnd(block))) {
                    throw new AssertionError("stored forward block-end state was not a fixpoint");
                }
            } else {
                final DenseBits output = backwardOutput(cfg, analysis, result, block);
                if (!output.equals(result.atBlockEnd(block))) {
                    throw new AssertionError("stored backward block-end state was not a fixpoint");
                }
                final DenseBits input = transferBackward(cfg, analysis, block, output);
                if (!input.equals(result.atBlockStart(block))) {
                    throw new AssertionError("stored backward block-start state was not a fixpoint");
                }
            }
        }
    }

    /**
     * Computes one forward joined input from converged result states.
     *
     * @param cfg the decoded CFG
     * @param analysis the forward analysis
     * @param result the converged result
     * @param block the target block
     * @return the state before the block-start hook
     */
    @NotNull
    private static DenseBits forwardInput(@NotNull final Cfg<DfInst> cfg,
            @NotNull final DataflowAnalysis<DfInst, DenseBits> analysis,
            @NotNull final DataflowResult<DenseBits> result,
            @NotNull final BlockId block) {
        DenseBits input = null;
        for (final Edge edge : cfg.predecessors(block)) {
            if (!result.isReachable(edge.from())) {
                continue;
            }
            final DenseBits contribution = analysis.edge(cfg, edge, result.atBlockEnd(edge.from()));
            input = input == null ? contribution : analysis.join(input, contribution);
        }
        if (block.equals(cfg.entry())) {
            input = input == null ? analysis.boundary() : analysis.join(analysis.boundary(), input);
        }
        return input == null ? analysis.bottom() : input;
    }

    /**
     * Applies the forward block-start hook and transfers to one live instruction row.
     *
     * @param cfg the decoded CFG
     * @param analysis the forward analysis
     * @param block the block to evaluate
     * @param input the state before the block-start hook
     * @return the block-end state
     */
    @NotNull
    private static DenseBits transferForward(@NotNull final Cfg<DfInst> cfg,
            @NotNull final DataflowAnalysis<DfInst, DenseBits> analysis,
            @NotNull final BlockId block,
            @NotNull final DenseBits input) {
        DenseBits state = analysis.atBlockStart(cfg, block, input);
        if (cfg.isLive(block)) {
            for (final InstId instruction : cfg.instructions(block)) {
                state = analysis.transfer(cfg, instruction, state);
            }
        }
        return state;
    }

    /**
     * Computes one backward joined output from converged result states.
     *
     * @param cfg the decoded CFG
     * @param analysis the backward analysis
     * @param result the converged result
     * @param block the source block
     * @return the block-end state
     */
    @NotNull
    private static DenseBits backwardOutput(@NotNull final Cfg<DfInst> cfg,
            @NotNull final DataflowAnalysis<DfInst, DenseBits> analysis,
            @NotNull final DataflowResult<DenseBits> result,
            @NotNull final BlockId block) {
        DenseBits output = null;
        final List<BlockCall> calls = cfg.successors(block);
        for (int successor = 0; successor < calls.size(); successor++) {
            final BlockId target = calls.get(successor).target();
            final Edge edge = new Edge(block, successor, target);
            final DenseBits contribution = analysis.edge(
                    cfg,
                    edge,
                    backwardEdgeStart(cfg, analysis, target, result.atBlockEnd(target)));
            output = output == null ? contribution : analysis.join(output, contribution);
        }
        return output == null ? analysis.boundary() : output;
    }

    /**
     * Applies reverse transfers and the block-start hook to one live instruction row.
     *
     * @param cfg the decoded CFG
     * @param analysis the backward analysis
     * @param block the block to evaluate
     * @param output the block-end state
     * @return the block-start state
     */
    @NotNull
    private static DenseBits transferBackward(@NotNull final Cfg<DfInst> cfg,
            @NotNull final DataflowAnalysis<DfInst, DenseBits> analysis,
            @NotNull final BlockId block,
            @NotNull final DenseBits output) {
        return analysis.atBlockStart(cfg, block, backwardEdgeStart(cfg, analysis, block, output));
    }

    /**
     * Computes the backward state after reverse transfers and before the block-start hook.
     *
     * @param cfg the decoded CFG
     * @param analysis the backward analysis
     * @param block the block to evaluate
     * @param output the block-end state
     * @return the state supplied to predecessor edge hooks
     */
    @NotNull
    private static DenseBits backwardEdgeStart(@NotNull final Cfg<DfInst> cfg,
            @NotNull final DataflowAnalysis<DfInst, DenseBits> analysis,
            @NotNull final BlockId block,
            @NotNull final DenseBits output) {
        DenseBits state = output;
        if (cfg.isLive(block)) {
            final List<InstId> instructions = cfg.instructions(block);
            for (int index = instructions.size() - 1; index >= 0; index--) {
                state = analysis.transfer(cfg, instructions.get(index), state);
            }
        }
        return state;
    }

    /**
     * Iterates blocks by numeric index until stable and compares the solver result.
     *
     * @param cfg the decoded CFG
     * @param analysis the finite analysis
     * @param expected the converged priority-worklist result
     */
    private static void verifyRoundRobin(@NotNull final Cfg<DfInst> cfg,
            @NotNull final DataflowAnalysis<DfInst, DenseBits> analysis,
            @NotNull final DataflowResult<DenseBits> expected) {
        final DenseBits[] starts = new DenseBits[cfg.blockCapacity()];
        final DenseBits[] ends = new DenseBits[cfg.blockCapacity()];
        for (int index = 0; index < cfg.blockCapacity(); index++) {
            starts[index] = analysis.bottom();
            ends[index] = analysis.bottom();
        }
        boolean stable = false;
        for (int sweep = 0; sweep < REFERENCE_SWEEPS && !stable; sweep++) {
            stable = true;
            for (int index = 0; index < cfg.blockCapacity(); index++) {
                final BlockId block = new BlockId(index);
                if (!expected.isReachable(block)) {
                    continue;
                }
                final DenseBits start;
                final DenseBits end;
                if (analysis.direction() == Direction.FORWARD) {
                    start = forwardReferenceInput(cfg, analysis, expected, block, ends);
                    end = transferForward(cfg, analysis, block, start);
                } else {
                    end = backwardReferenceOutput(cfg, analysis, block, ends);
                    start = transferBackward(cfg, analysis, block, end);
                }
                stable &= analysis.same(starts[index], start) && analysis.same(ends[index], end);
                starts[index] = start;
                ends[index] = end;
            }
        }
        if (!stable) {
            throw new AssertionError("round-robin reference did not converge within its sweep cap");
        }
        for (int index = 0; index < cfg.blockCapacity(); index++) {
            final BlockId block = new BlockId(index);
            if (!starts[index].equals(expected.atBlockStart(block))
                    || !ends[index].equals(expected.atBlockEnd(block))) {
                throw new AssertionError("priority worklist differed from round-robin reference");
            }
        }
    }

    /**
     * Computes a forward reference input from mutable round-robin end states.
     *
     * @param cfg the decoded CFG
     * @param analysis the forward analysis
     * @param reachability the result supplying fixed reachability
     * @param block the target block
     * @param ends current end states
     * @return the next state before the block-start hook
     */
    @NotNull
    private static DenseBits forwardReferenceInput(@NotNull final Cfg<DfInst> cfg,
            @NotNull final DataflowAnalysis<DfInst, DenseBits> analysis,
            @NotNull final DataflowResult<DenseBits> reachability,
            @NotNull final BlockId block,
            @NotNull final DenseBits[] ends) {
        DenseBits input = null;
        for (final Edge edge : cfg.predecessors(block)) {
            if (!reachability.isReachable(edge.from())) {
                continue;
            }
            final DenseBits contribution = analysis.edge(cfg, edge, ends[edge.from().index()]);
            input = input == null ? contribution : analysis.join(input, contribution);
        }
        if (block.equals(cfg.entry())) {
            input = input == null ? analysis.boundary() : analysis.join(analysis.boundary(), input);
        }
        return input == null ? analysis.bottom() : input;
    }

    /**
     * Computes a backward reference output from mutable round-robin end states.
     *
     * @param cfg the decoded CFG
     * @param analysis the backward analysis
     * @param block the source block
     * @param ends current block-end states
     * @return the next end state
     */
    @NotNull
    private static DenseBits backwardReferenceOutput(@NotNull final Cfg<DfInst> cfg,
            @NotNull final DataflowAnalysis<DfInst, DenseBits> analysis,
            @NotNull final BlockId block,
            @NotNull final DenseBits[] ends) {
        DenseBits output = null;
        final List<BlockCall> calls = cfg.successors(block);
        for (int successor = 0; successor < calls.size(); successor++) {
            final BlockId target = calls.get(successor).target();
            final DenseBits contribution = analysis.edge(
                    cfg,
                    new Edge(block, successor, target),
                    backwardEdgeStart(cfg, analysis, target, ends[target.index()]));
            output = output == null ? contribution : analysis.join(output, contribution);
        }
        return output == null ? analysis.boundary() : output;
    }

    /**
     * Decodes at most 64 blocks, including open blocks, block parameters, matched edge arguments and removed targets.
     *
     * @param data arbitrary fuzz input
     * @return a bounded CFG
     */
    @NotNull
    private static Cfg<DfInst> decode(@NotNull final byte[] data) {
        final Cursor cursor = new Cursor(data);
        final int blockCount = 1 + cursor.next() % MAX_BLOCKS;
        final Cfg<DfInst> cfg = Cfg.create(DfInsts.INSTANCE);
        for (int index = 1; index < blockCount; index++) {
            cfg.addBlock();
        }
        for (int index = 1; index < blockCount; index++) {
            if (cursor.next() % 11 == 0) {
                cfg.removeBlock(new BlockId(index));
            }
        }
        final ValueId value = cfg.result(cfg.append(cfg.entry(), new DfInst.Const(cursor.next())));
        for (int index = 0; index < blockCount; index++) {
            final BlockId block = new BlockId(index);
            if (!cfg.isLive(block)) {
                continue;
            }
            for (int parameter = 0; parameter < cursor.next() % 3; parameter++) {
                cfg.addParameter(block);
            }
        }
        for (int index = 0; index < blockCount; index++) {
            final BlockId block = new BlockId(index);
            if (!cfg.isLive(block)) {
                continue;
            }
            for (final ValueId parameter : cfg.parameters(block)) {
                cfg.append(block, new DfInst.Use(parameter));
            }
            if (index != 0 && cursor.next() % 3 == 0) {
                cfg.append(block, new DfInst.Use(value));
            }
            final int terminator = cursor.next() % 4;
            switch (terminator) {
                case 0 -> {
                    // An open block deliberately has no terminator.
                }
                case 1 -> cfg.append(block, new DfInst.Return(value));
                case 2 -> {
                    final BlockId target = new BlockId(cursor.next() % blockCount);
                    cfg.append(block, new DfInst.Jump(new BlockCall(target, argumentsFor(cfg, target, value))));
                }
                case 3 -> {
                    final BlockId first = new BlockId(cursor.next() % blockCount);
                    final BlockId second = cursor.next() % 3 == 0
                            ? first
                            : new BlockId(cursor.next() % blockCount);
                    cfg.append(block, new DfInst.Branch(
                            value,
                            new BlockCall(first, argumentsFor(cfg, first, value)),
                            new BlockCall(second, argumentsFor(cfg, second, value))));
                }
                default -> throw new AssertionError("unreachable terminator selector");
            }
        }
        return cfg;
    }

    /**
     * Builds one argument row matching a live target's parameter count.
     *
     * @param cfg the decoded CFG
     * @param target the selected successor target
     * @param value the source value passed to each target parameter
     * @return an immutable argument row, or an empty row for a removed target
     */
    @NotNull
    private static List<ValueId> argumentsFor(@NotNull final Cfg<DfInst> cfg,
            @NotNull final BlockId target,
            @NotNull final ValueId value) {
        if (!cfg.isLive(target)) {
            return List.of();
        }
        final List<ValueId> parameters = cfg.parameters(target);
        if (parameters.isEmpty()) {
            return List.of();
        }
        return java.util.Collections.nCopies(parameters.size(), value);
    }

    /**
     * Reads unsigned fuzz bytes and supplies zero after exhaustion.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Cursor {

        /**
         * Fuzz bytes being decoded.
         */
        @NotNull
        private final byte[] data;

        /**
         * Next unread byte index.
         */
        private int index;

        /**
         * Creates a cursor over one fuzz input.
         *
         * @param data the bytes to decode
         */
        private Cursor(@NotNull final byte[] data) {
            this.data = data;
        }

        /**
         * Returns the next unsigned byte or zero after exhaustion.
         *
         * @return a value in {@code [0, 255]}
         */
        private int next() {
            if (this.index >= this.data.length) {
                return 0;
            }
            return Byte.toUnsignedInt(this.data[this.index++]);
        }
    }
}
