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
import de.splatgames.aether.nodes.ir.ssa.SsaBuilder;
import de.splatgames.aether.nodes.ir.ssa.SsaHooks;
import de.splatgames.aether.nodes.ir.ssa.SsaStatistics;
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
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.UnaryOperator;

/**
 * Measures complete on-demand SSA construction over a deterministic chain of diamonds.
 *
 * <p>The measured shape contains 10,000 variable keys and 50,000 blocks. Each diamond reads two variables and assigns
 * two variables independently in both arms, forcing two merge parameters at its join. Variable-index sequences are
 * prepared once per trial so measured invocations include CFG and SSA allocation but no random generation or program
 * description allocation.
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
public class SsaConstructionBenchmark {

    /**
     * Number of distinct variable keys in the measured shape.
     */
    private static final int VARIABLE_COUNT = 10_000;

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
     * Number of variable keys used by this benchmark state.
     */
    private final int variableCount;

    /**
     * Number of CFG blocks built by this benchmark state.
     */
    private final int blockCount;

    /**
     * First assigned variable per diamond.
     */
    @NotNull
    private int[] assignedFirst = new int[0];

    /**
     * Second assigned variable per diamond.
     */
    @NotNull
    private int[] assignedSecond = new int[0];

    /**
     * First read variable per diamond.
     */
    @NotNull
    private int[] readFirst = new int[0];

    /**
     * Second read variable per diamond.
     */
    @NotNull
    private int[] readSecond = new int[0];

    /**
     * Creates state for the JMH harness.
     */
    public SsaConstructionBenchmark() {
        this(VARIABLE_COUNT, BLOCK_COUNT);
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Creates bounded state for the package-local smoke test.
     *
     * @param variableCount the positive variable count
     * @param blockCount the block count, at least four and divisible by four
     * @throws IllegalArgumentException if a count is outside its required range
     */
    SsaConstructionBenchmark(final int variableCount, final int blockCount) {
        validateShape(variableCount, blockCount);
        this.variableCount = variableCount;
        this.blockCount = blockCount;
    }

    /**
     * Computes deterministic variable-index sequences once per trial.
     */
    @Setup(Level.Trial)
    public void setUp() {
        final IndexPlan plan = indexPlan(this.variableCount, this.blockCount);
        this.assignedFirst = plan.assignedFirst;
        this.assignedSecond = plan.assignedSecond;
        this.readFirst = plan.readFirst;
        this.readSecond = plan.readSecond;
    }

    /**
     * Constructs and finishes the complete measured SSA graph.
     *
     * @return the positive sum of construction counters
     */
    @Benchmark
    public int construct() {
        final BuildResult result = build(
                this.variableCount,
                this.blockCount,
                this.assignedFirst,
                this.assignedSecond,
                this.readFirst,
                this.readSecond);
        final SsaStatistics statistics = result.statistics;
        return statistics.parametersCreated()
                + statistics.parametersRemoved()
                + statistics.undefinedReads();
    }

    /**
     * Builds a smaller deterministic shape for package-local smoke tests.
     *
     * @param variables the positive variable count
     * @param blocks the block count, at least four and divisible by four
     * @return the finished graph and construction counters
     * @throws IllegalArgumentException if a count is outside its required range
     */
    @NotNull
    static BuildResult build(final int variables, final int blocks) {
        final IndexPlan plan = indexPlan(variables, blocks);
        return build(
                variables,
                blocks,
                plan.assignedFirst,
                plan.assignedSecond,
                plan.readFirst,
                plan.readSecond);
    }

    /**
     * Builds one chain of diamonds from precomputed variable indices.
     *
     * @param variables the positive variable count
     * @param blocks the block count divisible by four
     * @param assignedFirst first assigned variables
     * @param assignedSecond second assigned variables
     * @param readFirst first read variables
     * @param readSecond second read variables
     * @return the finished graph and construction counters
     */
    @NotNull
    private static BuildResult build(final int variables,
            final int blocks,
            @NotNull final int[] assignedFirst,
            @NotNull final int[] assignedSecond,
            @NotNull final int[] readFirst,
            @NotNull final int[] readSecond) {
        final int diamonds = blocks / 4;
        final Cfg<BenchmarkInst> cfg = Cfg.create(INSTRUCTIONS);
        final SsaBuilder<Integer, BenchmarkInst> ssa = SsaBuilder.create(cfg, zeroHook());
        BlockId head = cfg.entry();
        for (int variable = 0; variable < variables; variable++) {
            final ValueId initial = cfg.result(cfg.append(head, new BenchmarkInst.Const(variable)));
            ssa.define(variable, head, initial);
        }
        ssa.seal(head);
        ValueId returned = new ValueId(0);
        for (int diamond = 0; diamond < diamonds; diamond++) {
            final BlockId left = cfg.addBlock();
            final BlockId right = cfg.addBlock();
            final BlockId join = cfg.addBlock();
            final ValueId condition = cfg.result(cfg.append(head, new BenchmarkInst.Const(1)));
            cfg.append(head, new BenchmarkInst.Branch(
                    condition,
                    new BlockCall(left, List.of()),
                    new BlockCall(right, List.of())));
            ssa.seal(left);
            ssa.seal(right);

            lowerArm(
                    cfg,
                    ssa,
                    left,
                    join,
                    assignedFirst[diamond],
                    assignedSecond[diamond],
                    readFirst[diamond],
                    readSecond[diamond],
                    1L);
            lowerArm(
                    cfg,
                    ssa,
                    right,
                    join,
                    assignedFirst[diamond],
                    assignedSecond[diamond],
                    readFirst[diamond],
                    readSecond[diamond],
                    2L);
            ssa.seal(join);
            returned = ssa.use(assignedFirst[diamond], join);
            ssa.use(assignedSecond[diamond], join);
            if (diamond + 1 < diamonds) {
                final BlockId nextHead = cfg.addBlock();
                cfg.append(join, new BenchmarkInst.Jump(new BlockCall(nextHead, List.of())));
                ssa.seal(nextHead);
                head = nextHead;
            } else {
                cfg.append(join, new BenchmarkInst.Return(returned));
            }
        }
        final SsaStatistics statistics = ssa.finish();
        return new BuildResult(cfg, statistics);
    }

    /**
     * Emits one diamond arm that reads and assigns two variables.
     *
     * @param cfg the graph under construction
     * @param ssa its active SSA builder
     * @param block the arm block
     * @param join the target join block
     * @param assignedFirst first assigned variable
     * @param assignedSecond second assigned variable
     * @param readFirst first read variable
     * @param readSecond second read variable
     * @param delta arm-specific constant
     */
    private static void lowerArm(@NotNull final Cfg<BenchmarkInst> cfg,
            @NotNull final SsaBuilder<Integer, BenchmarkInst> ssa,
            @NotNull final BlockId block,
            @NotNull final BlockId join,
            final int assignedFirst,
            final int assignedSecond,
            final int readFirst,
            final int readSecond,
            final long delta) {
        final ValueId first = ssa.use(readFirst, block);
        final ValueId second = ssa.use(readSecond, block);
        final ValueId increment = cfg.result(cfg.append(block, new BenchmarkInst.Const(delta)));
        final ValueId firstResult = cfg.result(cfg.append(block, new BenchmarkInst.Add(first, increment)));
        final ValueId secondResult = cfg.result(cfg.append(block, new BenchmarkInst.Add(second, increment)));
        ssa.define(assignedFirst, block, firstResult);
        ssa.define(assignedSecond, block, secondResult);
        cfg.append(block, new BenchmarkInst.Jump(new BlockCall(join, List.of())));
    }

    /**
     * Computes immutable variable-index arrays for one valid shape.
     *
     * @param variables the positive variable count
     * @param blocks the block count, at least four and divisible by four
     * @return the deterministic index plan
     * @throws IllegalArgumentException if a count is invalid
     */
    @NotNull
    private static IndexPlan indexPlan(final int variables, final int blocks) {
        validateShape(variables, blocks);
        final int diamonds = blocks / 4;
        final int[] assignedFirst = new int[diamonds];
        final int[] assignedSecond = new int[diamonds];
        final int[] readFirst = new int[diamonds];
        final int[] readSecond = new int[diamonds];
        for (int index = 0; index < diamonds; index++) {
            assignedFirst[index] = Math.floorMod(index * 17, variables);
            assignedSecond[index] = Math.floorMod(index * 17 + 1, variables);
            final int readIndex = Math.max(0, index - 1);
            readFirst[index] = Math.floorMod(readIndex * 17, variables);
            readSecond[index] = Math.floorMod(readIndex * 17 + 1, variables);
        }
        return new IndexPlan(assignedFirst, assignedSecond, readFirst, readSecond);
    }

    /**
     * Validates one benchmark shape without allocating its index arrays.
     *
     * @param variables the variable count
     * @param blocks the block count
     * @throws IllegalArgumentException if a count is outside its required range
     */
    private static void validateShape(final int variables, final int blocks) {
        if (variables <= 0) {
            throw new IllegalArgumentException("variables must be positive: " + variables);
        }
        if (blocks < 4 || blocks % 4 != 0) {
            throw new IllegalArgumentException("blocks must be at least four and divisible by four: " + blocks);
        }
    }

    /**
     * Creates a hook that caches one dominating zero per variable.
     *
     * @return a fresh stateful hook
     */
    @NotNull
    private static SsaHooks<Integer, BenchmarkInst> zeroHook() {
        final HashMap<Integer, ValueId> values = new HashMap<>();
        return (variable, block, cfg) -> {
            final ValueId cached = values.get(variable);
            if (cached != null) {
                return cached;
            }
            final List<InstId> instructions = cfg.instructions(cfg.entry());
            final InstId instruction = instructions.isEmpty()
                    ? cfg.append(cfg.entry(), new BenchmarkInst.Const(0))
                    : cfg.insertBefore(instructions.getFirst(), new BenchmarkInst.Const(0));
            final ValueId result = cfg.result(instruction);
            values.put(variable, result);
            return result;
        };
    }

    /**
     * Carries one finished benchmark graph and its counters.
     *
     * @param cfg the finished graph
     * @param statistics the construction counters
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record BuildResult(@NotNull Cfg<BenchmarkInst> cfg, @NotNull SsaStatistics statistics) {
    }

    /**
     * Carries deterministic variable-index sequences.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class IndexPlan {

        /**
         * First assigned variables.
         */
        @NotNull
        private final int[] assignedFirst;

        /**
         * Second assigned variables.
         */
        @NotNull
        private final int[] assignedSecond;

        /**
         * First read variables.
         */
        @NotNull
        private final int[] readFirst;

        /**
         * Second read variables.
         */
        @NotNull
        private final int[] readSecond;

        /**
         * Stores four equally sized arrays.
         *
         * @param assignedFirst first assigned variables
         * @param assignedSecond second assigned variables
         * @param readFirst first read variables
         * @param readSecond second read variables
         */
        private IndexPlan(@NotNull final int[] assignedFirst,
                @NotNull final int[] assignedSecond,
                @NotNull final int[] readFirst,
                @NotNull final int[] readSecond) {
            this.assignedFirst = assignedFirst;
            this.assignedSecond = assignedSecond;
            this.readFirst = readFirst;
            this.readSecond = readSecond;
        }
    }

    /**
     * Defines the minimal immutable instruction language used by the benchmark.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    sealed interface BenchmarkInst permits BenchmarkInst.Const, BenchmarkInst.Add, BenchmarkInst.Jump,
            BenchmarkInst.Branch, BenchmarkInst.Return {

        /**
         * Produces one constant.
         *
         * @param value the literal value
         * @author Erik Pförtner
         * @since 0.1.0
         */
        record Const(long value) implements BenchmarkInst {
        }

        /**
         * Adds two values.
         *
         * @param left the left operand
         * @param right the right operand
         * @author Erik Pförtner
         * @since 0.1.0
         */
        record Add(@NotNull ValueId left, @NotNull ValueId right) implements BenchmarkInst {
        }

        /**
         * Transfers through one block call.
         *
         * @param target the target call
         * @author Erik Pförtner
         * @since 0.1.0
         */
        record Jump(@NotNull BlockCall target) implements BenchmarkInst {
        }

        /**
         * Transfers through one of two calls.
         *
         * @param condition the branch condition
         * @param whenTrue the true call
         * @param whenFalse the false call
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
     * Adapts immutable benchmark instructions to CFG operations.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class BenchmarkInstructions implements InstructionSet<BenchmarkInst> {

        /**
         * Returns fixed result arity.
         *
         * @param instruction the instruction to inspect
         * @return one for constants and additions, otherwise zero
         */
        @Override
        public int resultCount(@NotNull final BenchmarkInst instruction) {
            return instruction instanceof BenchmarkInst.Const || instruction instanceof BenchmarkInst.Add ? 1 : 0;
        }

        /**
         * Returns ordinary value operands.
         *
         * @param instruction the instruction to inspect
         * @return the immutable operands
         */
        @NotNull
        @Unmodifiable
        @Override
        public List<ValueId> operands(@NotNull final BenchmarkInst instruction) {
            return switch (instruction) {
                case BenchmarkInst.Add(final ValueId left, final ValueId right) -> List.of(left, right);
                case BenchmarkInst.Branch(final ValueId condition, _, _) -> List.of(condition);
                case BenchmarkInst.Return(final ValueId value) -> List.of(value);
                case BenchmarkInst.Const _, BenchmarkInst.Jump _ -> List.of();
            };
        }

        /**
         * Identifies control-transfer instructions.
         *
         * @param instruction the instruction to inspect
         * @return {@code true} for jump, branch and return
         */
        @Override
        public boolean isTerminator(@NotNull final BenchmarkInst instruction) {
            return instruction instanceof BenchmarkInst.Jump
                    || instruction instanceof BenchmarkInst.Branch
                    || instruction instanceof BenchmarkInst.Return;
        }

        /**
         * Returns ordered successor calls.
         *
         * @param instruction the instruction to inspect
         * @return the immutable calls
         */
        @NotNull
        @Unmodifiable
        @Override
        public List<BlockCall> successors(@NotNull final BenchmarkInst instruction) {
            return switch (instruction) {
                case BenchmarkInst.Jump(final BlockCall target) -> List.of(target);
                case BenchmarkInst.Branch(_, final BlockCall whenTrue, final BlockCall whenFalse) ->
                        List.of(whenTrue, whenFalse);
                case BenchmarkInst.Const _, BenchmarkInst.Add _, BenchmarkInst.Return _ -> List.of();
            };
        }

        /**
         * Maps ordinary operands and block-call arguments.
         *
         * @param instruction the instruction to map
         * @param mapping the value mapping
         * @return the original or rebuilt instruction
         * @throws NullPointerException if {@code instruction}, {@code mapping}, or a mapped value is {@code null}
         */
        @NotNull
        @Override
        public BenchmarkInst mapValues(@NotNull final BenchmarkInst instruction,
                @NotNull final UnaryOperator<ValueId> mapping) {
            Objects.requireNonNull(instruction, "instruction");
            Objects.requireNonNull(mapping, "mapping");
            return switch (instruction) {
                case BenchmarkInst.Const _ -> instruction;
                case BenchmarkInst.Add(final ValueId left, final ValueId right) -> {
                    final ValueId mappedLeft = Objects.requireNonNull(mapping.apply(left), "mapped left");
                    final ValueId mappedRight = Objects.requireNonNull(mapping.apply(right), "mapped right");
                    yield mappedLeft.equals(left) && mappedRight.equals(right)
                            ? instruction
                            : new BenchmarkInst.Add(mappedLeft, mappedRight);
                }
                case BenchmarkInst.Jump(final BlockCall target) -> {
                    final BlockCall mapped = mapCall(target, mapping);
                    yield mapped.equals(target) ? instruction : new BenchmarkInst.Jump(mapped);
                }
                case BenchmarkInst.Branch(final ValueId condition,
                        final BlockCall whenTrue,
                        final BlockCall whenFalse) -> {
                    final ValueId mappedCondition = Objects.requireNonNull(
                            mapping.apply(condition),
                            "mapped condition");
                    final BlockCall mappedTrue = mapCall(whenTrue, mapping);
                    final BlockCall mappedFalse = mapCall(whenFalse, mapping);
                    yield mappedCondition.equals(condition)
                            && mappedTrue.equals(whenTrue)
                            && mappedFalse.equals(whenFalse)
                            ? instruction
                            : new BenchmarkInst.Branch(mappedCondition, mappedTrue, mappedFalse);
                }
                case BenchmarkInst.Return(final ValueId value) -> {
                    final ValueId mapped = Objects.requireNonNull(mapping.apply(value), "mapped return");
                    yield mapped.equals(value) ? instruction : new BenchmarkInst.Return(mapped);
                }
            };
        }

        /**
         * Rebuilds a terminator with replacement calls.
         *
         * @param instruction the terminator to rebuild
         * @param successors the replacement calls
         * @return the rebuilt terminator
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
                case BenchmarkInst.Const _, BenchmarkInst.Add _, BenchmarkInst.Return _ ->
                        throw new IllegalArgumentException("instruction has no successors");
            };
        }

        /**
         * Maps all arguments of one block call.
         *
         * @param call the call to map
         * @param mapping the value mapping
         * @return the original or rebuilt call
         */
        @NotNull
        private static BlockCall mapCall(@NotNull final BlockCall call,
                @NotNull final UnaryOperator<ValueId> mapping) {
            final ArrayList<ValueId> arguments = new ArrayList<>(call.arguments().size());
            boolean changed = false;
            for (final ValueId argument : call.arguments()) {
                final ValueId mapped = Objects.requireNonNull(mapping.apply(argument), "mapped argument");
                arguments.add(mapped);
                changed |= !mapped.equals(argument);
            }
            return changed ? new BlockCall(call.target(), arguments) : call;
        }
    }
}
