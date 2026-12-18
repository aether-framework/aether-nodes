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

package de.splatgames.aether.nodes.benchmarks.ir;

import de.splatgames.aether.nodes.ir.cfg.BlockCall;
import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.InstId;
import de.splatgames.aether.nodes.ir.cfg.InstructionSet;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import de.splatgames.aether.nodes.ir.dataflow.DataflowAnalysis;
import de.splatgames.aether.nodes.ir.dataflow.DataflowResult;
import de.splatgames.aether.nodes.ir.dataflow.DataflowSolver;
import de.splatgames.aether.nodes.ir.dataflow.DenseBits;
import de.splatgames.aether.nodes.ir.dataflow.Direction;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.UnaryOperator;

/**
 * Measures backward dense-bit liveness over a deterministic chain of diamonds.
 *
 * <p>The measured shape has 50,000 blocks and 256 entry values. Each diamond selects values independently for its two
 * arms so the backward solver repeatedly unions bit vectors. CFG construction happens once per trial; measured
 * invocations run only the dataflow solve and read the entry live-in cardinality.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class LivenessBenchmark {

    /**
     * Number of distinct values in the measured bit-vector domain.
     */
    private static final int VALUE_COUNT = 256;

    /**
     * Number of CFG blocks in the measured shape.
     */
    private static final int BLOCK_COUNT = 50_000;

    /**
     * Stateless benchmark instruction adapter.
     */
    @NotNull
    private static final BenchmarkInstructions INSTRUCTIONS = new BenchmarkInstructions();

    /**
     * Stateless backward liveness hooks.
     */
    @NotNull
    private static final Liveness LIVENESS = new Liveness();

    /**
     * Value count selected for this benchmark state.
     */
    private final int valueCount;

    /**
     * Block count selected for this benchmark state.
     */
    private final int blockCount;

    /**
     * Immutable-shape CFG built once for the trial.
     */
    @NotNull
    private Cfg<BenchmarkInst> cfg = Cfg.create(INSTRUCTIONS);

    /**
     * Creates the full JMH benchmark state.
     */
    public LivenessBenchmark() {
        this(VALUE_COUNT, BLOCK_COUNT);
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Creates bounded state for the package-local smoke test.
     *
     * @param valueCount the positive value count
     * @param blockCount the block count, at least five and two less than a multiple of three
     * @throws IllegalArgumentException if a count is outside its required range
     */
    LivenessBenchmark(final int valueCount, final int blockCount) {
        if (valueCount < 1) {
            throw new IllegalArgumentException("valueCount must be at least 1: " + valueCount);
        }
        if (blockCount < 5 || (blockCount - 2) % 3 != 0) {
            throw new IllegalArgumentException(
                    "blockCount must be at least 5 and satisfy (blockCount - 2) % 3 == 0: " + blockCount);
        }
        this.valueCount = valueCount;
        this.blockCount = blockCount;
    }

    /**
     * Builds the deterministic diamond chain once per JMH trial.
     */
    @Setup(Level.Trial)
    public void setUp() {
        this.cfg = build(this.valueCount, this.blockCount);
    }

    /**
     * Solves liveness and consumes the entry live-in cardinality.
     *
     * @return the positive number of live entry values
     */
    @Benchmark
    public int solve() {
        return this.solveResult().atBlockStart(this.cfg.entry()).cardinality();
    }

    /**
     * Solves the prepared graph for the package-local smoke test.
     *
     * @return the immutable liveness result
     */
    @NotNull
    DataflowResult<DenseBits> solveResult() {
        return DataflowSolver.solve(this.cfg, LIVENESS);
    }

    /**
     * Returns the prepared graph for structural smoke-test verification.
     *
     * @return the current benchmark CFG
     */
    @NotNull
    Cfg<BenchmarkInst> cfg() {
        return this.cfg;
    }

    /**
     * Builds one exact-size diamond chain.
     *
     * @param valueCount the positive number of entry values
     * @param blockCount the validated exact block count
     * @return the closed deterministic CFG
     */
    @NotNull
    private static Cfg<BenchmarkInst> build(final int valueCount, final int blockCount) {
        final Cfg<BenchmarkInst> cfg = Cfg.create(INSTRUCTIONS);
        final ArrayList<ValueId> values = new ArrayList<>(valueCount);
        for (int index = 0; index < valueCount; index++) {
            values.add(cfg.addParameter(cfg.entry()));
        }
        BlockId head = cfg.entry();
        final int diamonds = (blockCount - 2) / 3;
        for (int diamond = 0; diamond < diamonds; diamond++) {
            final BlockId left = cfg.addBlock();
            final BlockId right = cfg.addBlock();
            final BlockId join = cfg.addBlock();
            final ValueId condition = values.get(diamond % valueCount);
            cfg.append(head, new BenchmarkInst.Branch(
                    condition,
                    new BlockCall(left, List.of()),
                    new BlockCall(right, List.of())));
            cfg.append(left, new BenchmarkInst.Use(values.get((diamond * 17 + 1) % valueCount)));
            cfg.append(left, new BenchmarkInst.Jump(new BlockCall(join, List.of())));
            cfg.append(right, new BenchmarkInst.Use(values.get((diamond * 31 + 3) % valueCount)));
            cfg.append(right, new BenchmarkInst.Jump(new BlockCall(join, List.of())));
            head = join;
        }
        final BlockId exit = cfg.addBlock();
        cfg.append(head, new BenchmarkInst.Jump(new BlockCall(exit, List.of())));
        cfg.append(exit, new BenchmarkInst.Return(values.getFirst()));
        return cfg;
    }

    /**
     * Defines the allocation-light instruction records used only by the benchmark.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    sealed interface BenchmarkInst permits BenchmarkInst.Use, BenchmarkInst.Jump,
            BenchmarkInst.Branch, BenchmarkInst.Return {

        /**
         * Consumes one value.
         *
         * @param value the consumed value
         * @author Erik Pförtner
         * @since 0.1.0
         */
        record Use(@NotNull ValueId value) implements BenchmarkInst {
        }

        /**
         * Transfers control to one block.
         *
         * @param target the target call
         * @author Erik Pförtner
         * @since 0.1.0
         */
        record Jump(@NotNull BlockCall target) implements BenchmarkInst {
        }

        /**
         * Transfers control through one of two arms.
         *
         * @param condition the branch condition
         * @param whenTrue the first target
         * @param whenFalse the second target
         * @author Erik Pförtner
         * @since 0.1.0
         */
        record Branch(@NotNull ValueId condition,
                @NotNull BlockCall whenTrue,
                @NotNull BlockCall whenFalse) implements BenchmarkInst {
        }

        /**
         * Returns one value.
         *
         * @param value the returned value
         * @author Erik Pförtner
         * @since 0.1.0
         */
        record Return(@NotNull ValueId value) implements BenchmarkInst {
        }
    }

    /**
     * Adapts benchmark instructions to CFG storage.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class BenchmarkInstructions implements InstructionSet<BenchmarkInst> {

        /**
         * Returns zero because benchmark instructions produce no values.
         *
         * @param instruction the instruction to inspect
         * @return zero
         */
        @Override
        public int resultCount(@NotNull final BenchmarkInst instruction) {
            return 0;
        }

        /**
         * Returns ordinary operands without block-call arguments.
         *
         * @param instruction the instruction to inspect
         * @return the immutable ordered operand list
         */
        @NotNull
        @Unmodifiable
        @Override
        public List<ValueId> operands(@NotNull final BenchmarkInst instruction) {
            return switch (instruction) {
                case BenchmarkInst.Use(final ValueId value) -> List.of(value);
                case BenchmarkInst.Return(final ValueId value) -> List.of(value);
                case BenchmarkInst.Branch(final ValueId condition, _, _) -> List.of(condition);
                case BenchmarkInst.Jump _ -> List.of();
            };
        }

        /**
         * Identifies benchmark control-transfer instructions.
         *
         * @param instruction the instruction to inspect
         * @return whether the instruction terminates a block
         */
        @Override
        public boolean isTerminator(@NotNull final BenchmarkInst instruction) {
            return !(instruction instanceof BenchmarkInst.Use);
        }

        /**
         * Returns ordered successor calls.
         *
         * @param instruction the instruction to inspect
         * @return the immutable successor list
         */
        @NotNull
        @Unmodifiable
        @Override
        public List<BlockCall> successors(@NotNull final BenchmarkInst instruction) {
            return switch (instruction) {
                case BenchmarkInst.Jump(final BlockCall target) -> List.of(target);
                case BenchmarkInst.Branch(_, final BlockCall whenTrue, final BlockCall whenFalse) ->
                        List.of(whenTrue, whenFalse);
                case BenchmarkInst.Use _, BenchmarkInst.Return _ -> List.of();
            };
        }

        /**
         * Rewrites all value occurrences.
         *
         * @param instruction the instruction to rewrite
         * @param mapping the value mapping
         * @return the original or rewritten instruction
         * @throws NullPointerException if {@code mapping} is {@code null}
         */
        @NotNull
        @Override
        public BenchmarkInst mapValues(@NotNull final BenchmarkInst instruction,
                @NotNull final UnaryOperator<ValueId> mapping) {
            Objects.requireNonNull(mapping, "mapping");
            return switch (instruction) {
                case BenchmarkInst.Use(final ValueId value) ->
                        new BenchmarkInst.Use(Objects.requireNonNull(mapping.apply(value), "mapped use"));
                case BenchmarkInst.Jump _ -> instruction;
                case BenchmarkInst.Branch(final ValueId condition,
                        final BlockCall whenTrue,
                        final BlockCall whenFalse) -> new BenchmarkInst.Branch(
                        Objects.requireNonNull(mapping.apply(condition), "mapped condition"),
                        mapCall(whenTrue, mapping),
                        mapCall(whenFalse, mapping));
                case BenchmarkInst.Return(final ValueId value) ->
                        new BenchmarkInst.Return(Objects.requireNonNull(mapping.apply(value), "mapped return"));
            };
        }

        /**
         * Replaces ordered successor calls.
         *
         * @param instruction the terminator to rewrite
         * @param successors the replacement calls
         * @return the rewritten terminator
         * @throws IllegalArgumentException if the instruction or call count is incompatible
         */
        @NotNull
        @Override
        public BenchmarkInst withSuccessors(@NotNull final BenchmarkInst instruction,
                @NotNull @Unmodifiable final List<BlockCall> successors) {
            final List<BlockCall> calls = List.copyOf(successors);
            return switch (instruction) {
                case BenchmarkInst.Jump _ -> {
                    if (calls.size() != 1) {
                        throw new IllegalArgumentException("jump requires one successor");
                    }
                    yield new BenchmarkInst.Jump(calls.getFirst());
                }
                case BenchmarkInst.Branch(final ValueId condition, _, _) -> {
                    if (calls.size() != 2) {
                        throw new IllegalArgumentException("branch requires two successors");
                    }
                    yield new BenchmarkInst.Branch(condition, calls.get(0), calls.get(1));
                }
                case BenchmarkInst.Use _, BenchmarkInst.Return _ ->
                        throw new IllegalArgumentException("instruction has no successors");
            };
        }

        /**
         * Rewrites one block call's argument values.
         *
         * @param call the call to rewrite
         * @param mapping the value mapping
         * @return the original call because benchmark calls carry no arguments
         * @throws NullPointerException if {@code mapping} is {@code null}
         */
        @NotNull
        private static BlockCall mapCall(@NotNull final BlockCall call,
                @NotNull final UnaryOperator<ValueId> mapping) {
            Objects.requireNonNull(mapping, "mapping");
            return call;
        }
    }

    /**
     * Implements backward liveness over benchmark values.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Liveness implements DataflowAnalysis<BenchmarkInst, DenseBits> {

        /**
         * Returns the benchmark analysis name.
         *
         * @return the stable analysis name
         */
        @NotNull
        @Override
        public String name() {
            return "benchmark-liveness";
        }

        /**
         * Selects backward propagation.
         *
         * @return {@link Direction#BACKWARD}
         */
        @NotNull
        @Override
        public Direction direction() {
            return Direction.BACKWARD;
        }

        /**
         * Returns the empty bottom state.
         *
         * @return the empty state
         */
        @NotNull
        @Override
        public DenseBits bottom() {
            return DenseBits.empty();
        }

        /**
         * Returns the empty function-exit state.
         *
         * @return the empty state
         */
        @NotNull
        @Override
        public DenseBits boundary() {
            return DenseBits.empty();
        }

        /**
         * Unions live-value sets.
         *
         * @param a the first set
         * @param b the second set
         * @return their union
         */
        @NotNull
        @Override
        public DenseBits join(@NotNull final DenseBits a, @NotNull final DenseBits b) {
            return a.union(b);
        }

        /**
         * Generates ordinary instruction operands.
         *
         * @param cfg the benchmark CFG
         * @param instruction the visited instruction
         * @param state the live-out state
         * @return the live-in state
         */
        @NotNull
        @Override
        public DenseBits transfer(@NotNull final Cfg<BenchmarkInst> cfg,
                @NotNull final InstId instruction,
                @NotNull final DenseBits state) {
            DenseBits result = state;
            for (final ValueId operand : cfg.instructionSet().operands(cfg.instruction(instruction))) {
                result = result.with(operand.index());
            }
            return result;
        }

        /**
         * Keeps entry parameters as function live-ins and removes parameters of ordinary blocks.
         *
         * @param cfg the benchmark CFG
         * @param block the entered block
         * @param state the state before block-parameter definitions
         * @return the function live-in or parameter-killed state
         */
        @NotNull
        @Override
        public DenseBits atBlockStart(@NotNull final Cfg<BenchmarkInst> cfg,
                @NotNull final BlockId block,
                @NotNull final DenseBits state) {
            if (block.equals(cfg.entry())) {
                return state;
            }
            DenseBits result = state;
            for (final ValueId parameter : cfg.parameters(block)) {
                result = result.without(parameter.index());
            }
            return result;
        }
    }
}
