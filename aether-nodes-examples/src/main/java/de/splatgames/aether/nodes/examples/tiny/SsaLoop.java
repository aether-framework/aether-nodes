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

package de.splatgames.aether.nodes.examples.tiny;

import de.splatgames.aether.nodes.analysis.lattice.Flat;
import de.splatgames.aether.nodes.analysis.lattice.JoinSemilattice;
import de.splatgames.aether.nodes.analysis.lattice.Lattices;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.ir.cfg.BlockCall;
import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.CfgPrinter;
import de.splatgames.aether.nodes.ir.cfg.CfgVerifier;
import de.splatgames.aether.nodes.ir.cfg.Edge;
import de.splatgames.aether.nodes.ir.cfg.InstId;
import de.splatgames.aether.nodes.ir.cfg.InstructionPrinter;
import de.splatgames.aether.nodes.ir.cfg.InstructionSet;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import de.splatgames.aether.nodes.ir.dataflow.DataflowAnalysis;
import de.splatgames.aether.nodes.ir.dataflow.DataflowOptions;
import de.splatgames.aether.nodes.ir.dataflow.DataflowResult;
import de.splatgames.aether.nodes.ir.dataflow.DataflowSolver;
import de.splatgames.aether.nodes.ir.dataflow.Direction;
import de.splatgames.aether.nodes.ir.graph.Dominators;
import de.splatgames.aether.nodes.ir.pass.Analysis;
import de.splatgames.aether.nodes.ir.pass.AnalysisCache;
import de.splatgames.aether.nodes.ir.pass.AnalysisSet;
import de.splatgames.aether.nodes.ir.pass.CfgAnalyses;
import de.splatgames.aether.nodes.ir.pass.Pass;
import de.splatgames.aether.nodes.ir.pass.PassContext;
import de.splatgames.aether.nodes.ir.pass.PassPipeline;
import de.splatgames.aether.nodes.ir.pass.PreservedAnalyses;
import de.splatgames.aether.nodes.ir.ssa.SsaBuilder;
import de.splatgames.aether.nodes.ir.ssa.SsaHooks;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * Demonstrates SSA construction, forward dataflow and analysis-preserving mutation on one loop instruction set.
 *
 * <h2>Instruction semantics</h2>
 * Values are wrapping signed 64-bit integers. {@link Undef} produces zero and {@link Less} produces one exactly when
 * its left operand is signed-less-than its right. {@link Branch} takes successor zero for a nonzero condition. A {@link
 * Switch} with {@code n} targets selects target {@code i} when the selector interpreted as unsigned is less than
 * {@code n - 1}; every other selector takes the last target. The list is never empty.
 *
 * <p>{@link de.splatgames.aether.nodes.examples.snippets.ir.SsaSnippets} contains a smaller documentation walkthrough
 * without comparison, undefined-value and switch instructions. The overlap is intentional so this instruction set can
 * also drive {@link WasmFromStructure} and its semantic round trip.
 *
 * <h2>Thread safety</h2>
 * Instructions and analysis declarations are immutable and thread-safe. Returned CFGs are mutable and confined to the
 * caller; {@link #optimize(IrFunction, Diagnostics)} mutates its argument and is not safe to call concurrently on the
 * same function.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WasmFromStructure
 */
public final class SsaLoop {

    // @formatter:off
    // @start region="tinySsaInstructions"
    /**
     * Shared instruction adapter for SSA construction, interpretation and structuring.
     */
    @NotNull
    public static final InstructionSet<Inst> INSTRUCTIONS = new LoopInstructions();
    // @end
    // @formatter:on

    /**
     * Shared dominator analysis keyed by identity in every analysis cache.
     */
    @NotNull
    public static final Analysis<IrFunction, Dominators> DOMINATORS = CfgAnalyses.dominators(IrFunction::cfg);

    // @formatter:off
    // @start region="tinyLoopPrinter"
    /**
     * Text printer covering every instruction in the loop example.
     */
    @NotNull
    private static final InstructionPrinter<Inst> LOOP_PRINTER = (instruction, valueName, out) -> {
        switch (instruction) {
            case Const constant -> out.append("const ").append(constant.value());
            case Add add -> out.append("add ").append(valueName.apply(add.left()))
                    .append(", ").append(valueName.apply(add.right()));
            case Less less -> out.append("less ").append(valueName.apply(less.left()))
                    .append(", ").append(valueName.apply(less.right()));
            case Undef _ -> out.append("undef");
            case Jump jump -> out.append("jump ").append(formatCall(jump.target(), valueName));
            case Branch branch -> out.append("branch ").append(valueName.apply(branch.condition()))
                    .append(", ").append(formatCall(branch.then(), valueName))
                    .append(", ").append(formatCall(branch.otherwise(), valueName));
            case Switch select -> {
                final StringJoiner targets = new StringJoiner(", ");
                select.targets().forEach(target -> targets.add(formatCall(target, valueName)));
                out.append("switch ").append(valueName.apply(select.selector()))
                        .append(", ").append(targets.toString());
            }
            case Return result -> out.append("return ").append(valueName.apply(result.value()));
        }
    };

    /**
     * Prints one loop CFG with stable block and value names.
     *
     * @param cfg CFG to print
     * @return LF-terminated textual CFG
     * @throws NullPointerException if {@code cfg} is {@code null}
     */
    @NotNull
    public static String dump(@NotNull final Cfg<Inst> cfg) {
        return CfgPrinter.toString(Objects.requireNonNull(cfg, "cfg"), LOOP_PRINTER);
    }
    // @end
    // @formatter:on

    /**
     * Prevents construction of the program container.
     */
    private SsaLoop() {
    }

    /**
     * Represents one immutable loop-language instruction.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public sealed interface Inst permits Const, Add, Less, Undef, Jump, Branch, Switch, Return {
    }

    /**
     * Produces one signed 64-bit constant.
     *
     * @param value constant value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Const(long value) implements Inst {
    }

    /**
     * Produces the wrapping sum of two values.
     *
     * @param left left operand
     * @param right right operand
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Add(@NotNull ValueId left, @NotNull ValueId right) implements Inst {

        /**
         * Rejects missing operands.
         *
         * @throws NullPointerException if an operand is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Add {
            Objects.requireNonNull(left, "left");
            Objects.requireNonNull(right, "right");
        }
    }

    /**
     * Produces one when the left value is signed-less-than the right value, otherwise zero.
     *
     * @param left left operand
     * @param right right operand
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Less(@NotNull ValueId left, @NotNull ValueId right) implements Inst {

        /**
         * Rejects missing operands.
         *
         * @throws NullPointerException if an operand is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Less {
            Objects.requireNonNull(left, "left");
            Objects.requireNonNull(right, "right");
        }
    }

    /**
     * Produces the defined undefined-value placeholder zero.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Undef() implements Inst {
    }

    /**
     * Transfers control through one block call.
     *
     * @param target target call
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Jump(@NotNull BlockCall target) implements Inst {

        /**
         * Rejects a missing target.
         *
         * @throws NullPointerException if {@code target} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Jump {
            Objects.requireNonNull(target, "target");
        }
    }

    /**
     * Transfers through the true or false target according to a nonzero condition.
     *
     * @param condition branch condition
     * @param then true target at successor index zero
     * @param otherwise false target at successor index one
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Branch(@NotNull ValueId condition, @NotNull BlockCall then,
                         @NotNull BlockCall otherwise) implements Inst {

        /**
         * Rejects missing branch components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Branch {
            Objects.requireNonNull(condition, "condition");
            Objects.requireNonNull(then, "then");
            Objects.requireNonNull(otherwise, "otherwise");
        }
    }

    /**
     * Transfers according to an unsigned selector with the last target as default.
     *
     * @param selector unsigned selector bits
     * @param targets immutable non-empty target list
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Switch(@NotNull ValueId selector, @NotNull @Unmodifiable List<BlockCall> targets) implements Inst {

        /**
         * Defensively copies targets and requires at least one target.
         *
         * @throws NullPointerException if {@code selector}, {@code targets} or an element is {@code null}
         * @throws IllegalArgumentException if {@code targets} is empty
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Switch {
            Objects.requireNonNull(selector, "selector");
            targets = List.copyOf(targets);
            if (targets.isEmpty()) {
                throw new IllegalArgumentException("switch requires at least one target");
            }
        }
    }

    /**
     * Returns one function value.
     *
     * @param value returned value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Return(@NotNull ValueId value) implements Inst {

        /**
         * Rejects a missing return value.
         *
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Return {
            Objects.requireNonNull(value, "value");
        }
    }

    /**
     * Pairs a stable analysis-cache name with one mutable CFG.
     *
     * @param name stable function name
     * @param cfg mutable control-flow graph
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record IrFunction(@NotNull String name, @NotNull Cfg<Inst> cfg) {

        /**
         * Rejects missing function components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public IrFunction {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(cfg, "cfg");
        }
    }

    /**
     * Builds {@code i = 0; while (i < 10) { i = i + 1; } return i;} in SSA form.
     *
     * <p>The late-sealed loop header acquires exactly one block parameter. Every undefined variable would receive one
     * cached entry-block {@link Undef} value, inserted before an existing entry instruction when necessary.
     *
     * @return a new mutable, verified-shape CFG on every call
     */
    @NotNull
    // @formatter:off
    // @start region="tinySsaLoop"
    public static Cfg<Inst> buildLoop() {
        final Cfg<Inst> cfg = Cfg.create(INSTRUCTIONS);
        final SsaBuilder<String, Inst> ssa = SsaBuilder.create(cfg, undefinedHook());
        final BlockId header = cfg.addBlock();
        final BlockId body = cfg.addBlock();
        final BlockId exit = cfg.addBlock();
        final ValueId limit = cfg.result(cfg.append(cfg.entry(), new Const(10L)));
        final ValueId initial = cfg.result(cfg.append(cfg.entry(), new Const(0L)));
        ssa.define("counter", cfg.entry(), initial);
        cfg.append(cfg.entry(), new Jump(new BlockCall(header, List.of())));
        ssa.seal(cfg.entry());

        final ValueId counter = ssa.use("counter", header);
        final ValueId condition = cfg.result(cfg.append(header, new Less(counter, limit)));
        cfg.append(header, new Branch(
                condition,
                new BlockCall(body, List.of()),
                new BlockCall(exit, List.of())));

        ssa.seal(body);
        final ValueId one = cfg.result(cfg.append(body, new Const(1L)));
        final ValueId next = cfg.result(cfg.append(body, new Add(counter, one)));
        ssa.define("counter", body, next);
        cfg.append(body, new Jump(new BlockCall(header, List.of())));
        ssa.seal(header);
        ssa.seal(exit);
        cfg.append(exit, new Return(ssa.use("counter", exit)));
        ssa.finish();
        return cfg;
    }
    // @end
    // @formatter:on

    /**
     * Formats one successor call with mapped SSA argument names.
     *
     * @param call successor call
     * @param valueName stable CFG value-name mapping
     * @return target block and comma-separated arguments
     * @throws NullPointerException if an argument or mapped name is {@code null}
     */
    @NotNull
    private static String formatCall(@NotNull final BlockCall call,
                                     @NotNull final Function<ValueId, String> valueName) {
        final StringJoiner arguments = new StringJoiner(", ", call.target() + "(", ")");
        for (final ValueId argument : call.arguments()) {
            arguments.add(Objects.requireNonNull(valueName.apply(argument), "mapped value name"));
        }
        return arguments.toString();
    }

    /**
     * Runs constant folding with verifier and preserved-analysis checks.
     *
     * <p>The dominator result is computed before the pass. Replacing an instruction preserves CFG shape, so the same
     * cached result instance remains available afterwards when the pass contract is correct.
     *
     * @param function mutable function to optimize
     * @param diagnostics open collector receiving non-convergence, verifier and preservation diagnostics
     * @return whether the original dominator result remains cached by identity
     * @throws NullPointerException if an argument is {@code null}
     */
    public static boolean optimize(@NotNull final IrFunction function, @NotNull final Diagnostics diagnostics) {
        Objects.requireNonNull(function, "function");
        Objects.requireNonNull(diagnostics, "diagnostics");
        // @formatter:off
        // @start region="tinyPassPipeline"
        final AnalysisCache<IrFunction> analyses = AnalysisCache.create(IrFunction::name);
        final Dominators before = analyses.get(DOMINATORS, function);
        final PassPipeline<IrFunction> pipeline = PassPipeline.<IrFunction>builder()
                .add(new FoldConstants())
                .verifyAfterEachPass((unit, out) -> CfgVerifier.report(unit.cfg(), unit.name(), out))
                .verifyPreserved(true)
                .build();
        pipeline.run(function, analyses, diagnostics);
        return analyses.cached(DOMINATORS, function) == before;
        // @end
        // @formatter:on
    }

    /**
     * Creates one stateful undefined-value hook for a fresh CFG.
     *
     * @return hook caching one entry-block zero per variable name
     */
    @NotNull
    private static SsaHooks<String, Inst> undefinedHook() {
        final Map<String, ValueId> undefined = new HashMap<>();
        return (variable, block, cfg) -> {
            final ValueId cached = undefined.get(variable);
            if (cached != null) {
                return cached;
            }
            final Undef zero = new Undef();
            final List<InstId> entryInstructions = cfg.instructions(cfg.entry());
            final InstId instruction = entryInstructions.isEmpty()
                    ? cfg.append(cfg.entry(), zero)
                    : cfg.insertBefore(entryInstructions.getFirst(), zero);
            final ValueId value = cfg.result(instruction);
            undefined.put(variable, value);
            return value;
        };
    }

    /**
     * Implements forward pointwise constant propagation over CFG values.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record ConstProp() implements DataflowAnalysis<Inst, Map<ValueId, Flat<Long>>> {

        /**
         * Pointwise join with omitted keys representing bottom.
         */
        @NotNull
        private static final JoinSemilattice<Map<ValueId, Flat<Long>>> LATTICE =
                Lattices.pointwise(Flat.lattice());

        /**
         * Returns the stable analysis name.
         *
         * @return {@code tiny-constant-propagation}
         */
        @NotNull
        @Override
        public String name() {
            return "tiny-constant-propagation";
        }

        /**
         * Selects program-order propagation.
         *
         * @return forward direction
         */
        @NotNull
        @Override
        public Direction direction() {
            return Direction.FORWARD;
        }

        /**
         * Returns the empty pointwise map as least fact.
         *
         * @return immutable empty map
         */
        @NotNull
        @Override
        public Map<ValueId, Flat<Long>> bottom() {
            return Map.of();
        }

        /**
         * Returns no initial value facts before entry parameters are marked unknown.
         *
         * @return immutable empty map
         */
        @NotNull
        @Override
        public Map<ValueId, Flat<Long>> boundary() {
            return Map.of();
        }

        /**
         * Joins value facts independently by CFG value.
         *
         * @param a first contribution
         * @param b second contribution
         * @return canonical immutable joined map
         */
        @NotNull
        @Override
        public Map<ValueId, Flat<Long>> join(@NotNull final Map<ValueId, Flat<Long>> a,
                                             @NotNull final Map<ValueId, Flat<Long>> b) {
            return LATTICE.join(a, b);
        }

        /**
         * Records constants and folds additions in the abstract state.
         *
         * @param cfg analysed CFG
         * @param instruction current instruction
         * @param state incoming state
         * @return immutable outgoing value facts
         * @throws IllegalStateException if a terminator-classification invariant is violated
         */
        // @formatter:off
        // @start region="tinyConstPropTransfer"
        @NotNull
        @Override
        public Map<ValueId, Flat<Long>> transfer(@NotNull final Cfg<Inst> cfg,
                                                 @NotNull final InstId instruction,
                                                 @NotNull final Map<ValueId, Flat<Long>> state) {
            final Inst value = cfg.instruction(instruction);
            if (value instanceof Jump || value instanceof Branch
                    || value instanceof Switch || value instanceof Return) {
                return state;
            }
            final ValueId result = cfg.result(instruction);
            final Flat<Long> fact = switch (value) {
                case Const constant -> Flat.known(constant.value());
                case Undef _ -> Flat.known(0L);
                case Add add -> add(fact(state, add.left()), fact(state, add.right()));
                case Less _ -> Flat.top();
                default -> throw new IllegalStateException("unexpected value instruction " + value);
            };
            return withFact(state, result, fact);
        }
        // @end
        // @formatter:on

        /**
         * Marks entry parameters as unknown values.
         *
         * @param cfg analysed CFG
         * @param block block whose start is crossed
         * @param state incoming state
         * @return state with unknown entry parameters
         */
        @NotNull
        @Override
        public Map<ValueId, Flat<Long>> atBlockStart(@NotNull final Cfg<Inst> cfg,
                                                     @NotNull final BlockId block,
                                                     @NotNull final Map<ValueId, Flat<Long>> state) {
            if (!block.equals(cfg.entry())) {
                return state;
            }
            Map<ValueId, Flat<Long>> result = state;
            for (final ValueId parameter : cfg.parameters(block)) {
                result = withFact(result, parameter, Flat.top());
            }
            return result;
        }

        /**
         * Binds target parameters to source argument facts for one edge occurrence.
         *
         * @param cfg analysed CFG
         * @param edge exact edge occurrence
         * @param state source block facts
         * @return immutable state with target parameter facts
         */
        // @formatter:off
        // @start region="tinyConstPropEdge"
        @NotNull
        @Override
        public Map<ValueId, Flat<Long>> edge(@NotNull final Cfg<Inst> cfg, @NotNull final Edge edge,
                                             @NotNull final Map<ValueId, Flat<Long>> state) {
            final Inst terminator = cfg.instruction(cfg.terminator(edge.from()));
            final BlockCall call = INSTRUCTIONS.successors(terminator).get(edge.successorIndex());
            final List<ValueId> parameters = cfg.parameters(edge.to());
            Map<ValueId, Flat<Long>> result = state;
            for (int index = 0; index < parameters.size(); index++) {
                result = withFact(result, parameters.get(index), fact(state, call.arguments().get(index)));
            }
            return result;
        }
        // @end
        // @formatter:on

        /**
         * Reads a value fact, treating an omitted key as bottom.
         *
         * @param state pointwise state
         * @param value value to read
         * @return stored fact or bottom
         */
        @NotNull
        private static Flat<Long> fact(@NotNull final Map<ValueId, Flat<Long>> state,
                                       @NotNull final ValueId value) {
            return state.getOrDefault(value, Flat.bottom());
        }

        /**
         * Computes an abstract wrapping sum.
         *
         * @param left left fact
         * @param right right fact
         * @return known sum, top conflict or bottom absence
         */
        @NotNull
        private static Flat<Long> add(@NotNull final Flat<Long> left, @NotNull final Flat<Long> right) {
            if (left instanceof Flat.Known<Long> knownLeft && right instanceof Flat.Known<Long> knownRight) {
                return Flat.known(knownLeft.value() + knownRight.value());
            }
            if (left instanceof Flat.Top<Long> || right instanceof Flat.Top<Long>) {
                return Flat.top();
            }
            return Flat.bottom();
        }

        /**
         * Replaces one pointwise fact while preserving the canonical omission of bottom.
         *
         * @param state existing facts
         * @param value value to update
         * @param fact replacement fact
         * @return immutable updated map
         */
        @NotNull
        private static Map<ValueId, Flat<Long>> withFact(@NotNull final Map<ValueId, Flat<Long>> state,
                                                         @NotNull final ValueId value,
                                                         @NotNull final Flat<Long> fact) {
            final Map<ValueId, Flat<Long>> copy = new HashMap<>(state);
            if (fact instanceof Flat.Bottom<Long>) {
                copy.remove(value);
            } else {
                copy.put(value, fact);
            }
            return Map.copyOf(copy);
        }
    }

    /**
     * Replaces reachable additions of two known values by constants.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record FoldConstants() implements Pass<IrFunction> {

        /**
         * Returns the stable pass name.
         *
         * @return {@code tiny-fold-constants}
         */
        @NotNull
        @Override
        public String name() {
            return "tiny-fold-constants";
        }

        /**
         * Solves constant propagation and replaces foldable additions without changing CFG shape.
         *
         * @param context active pass context
         * @param function mutable function
         * @return CFG-shape preservation after replacements, otherwise all analyses preserved
         */
        @NotNull
        @Override
        public PreservedAnalyses run(@NotNull final PassContext<IrFunction> context,
                                     @NotNull final IrFunction function) {
            // @formatter:off
            // @start region="tinyFoldSolve"
            final DataflowOptions options = DataflowOptions.defaults()
                    .withCancellation(context.cancellation())
                    .withInstructionStates(true);
            final DataflowResult<Map<ValueId, Flat<Long>>> result =
                    DataflowSolver.solve(function.cfg(), new ConstProp(), options);
            result.reportIfNotConverged(context.diagnostics(), "constant propagation", function.name());
            // @end
            // @formatter:on
            boolean changed = false;
            for (final BlockId block : function.cfg().blocks()) {
                if (!result.isReachable(block)) {
                    continue;
                }
                for (final InstId instruction : function.cfg().instructions(block)) {
                    if (function.cfg().instruction(instruction) instanceof Add add) {
                        final Map<ValueId, Flat<Long>> facts = result.beforeInstruction(instruction);
                        final Flat<Long> left = facts.get(add.left());
                        final Flat<Long> right = facts.get(add.right());
                        if (left instanceof Flat.Known<Long> knownLeft
                                && right instanceof Flat.Known<Long> knownRight) {
                            function.cfg().replace(instruction, new Const(knownLeft.value() + knownRight.value()));
                            changed = true;
                        }
                    }
                }
            }
            // @formatter:off
            // @start region="tinyFoldPreserved"
            return changed
                    ? PreservedAnalyses.ofSets(AnalysisSet.CFG_SHAPE)
                    : PreservedAnalyses.all();
            // @end
            // @formatter:on
        }
    }

    /**
     * Adapts loop instruction records to CFG operations.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class LoopInstructions implements InstructionSet<Inst> {

        /**
         * Creates the stateless shared adapter.
         */
        private LoopInstructions() {
        }

        /**
         * Returns one result for value producers and none for terminators.
         *
         * @param instruction instruction to inspect
         * @return zero or one
         * @throws NullPointerException if {@code instruction} is {@code null}
         */
        @Override
        public int resultCount(@NotNull final Inst instruction) {
            Objects.requireNonNull(instruction, "instruction");
            return switch (instruction) {
                case Const _, Add _, Less _, Undef _ -> 1;
                case Jump _, Branch _, Switch _, Return _ -> 0;
            };
        }

        /**
         * Returns ordinary operands without block-call arguments.
         *
         * @param instruction instruction to inspect
         * @return immutable ordered operands
         * @throws NullPointerException if {@code instruction} is {@code null}
         */
        @NotNull
        @Unmodifiable
        @Override
        public List<ValueId> operands(@NotNull final Inst instruction) {
            Objects.requireNonNull(instruction, "instruction");
            return switch (instruction) {
                case Add add -> List.of(add.left(), add.right());
                case Less less -> List.of(less.left(), less.right());
                case Branch branch -> List.of(branch.condition());
                case Switch branch -> List.of(branch.selector());
                case Return returned -> List.of(returned.value());
                case Const _, Undef _, Jump _ -> List.of();
            };
        }

        /**
         * Identifies jump, branch, switch and return instructions as terminators.
         *
         * @param instruction instruction to inspect
         * @return whether the instruction closes its block
         * @throws NullPointerException if {@code instruction} is {@code null}
         */
        @Override
        public boolean isTerminator(@NotNull final Inst instruction) {
            Objects.requireNonNull(instruction, "instruction");
            return instruction instanceof Jump || instruction instanceof Branch
                    || instruction instanceof Switch || instruction instanceof Return;
        }

        /**
         * Returns ordered block calls for control-transfer terminators.
         *
         * @param instruction instruction to inspect
         * @return immutable ordered successors
         * @throws NullPointerException if {@code instruction} is {@code null}
         */
        @NotNull
        @Unmodifiable
        @Override
        public List<BlockCall> successors(@NotNull final Inst instruction) {
            Objects.requireNonNull(instruction, "instruction");
            return switch (instruction) {
                case Jump jump -> List.of(jump.target());
                case Branch branch -> List.of(branch.then(), branch.otherwise());
                case Switch branch -> branch.targets();
                case Const _, Add _, Less _, Undef _, Return _ -> List.of();
            };
        }

        /**
         * Maps every value operand and block-call argument while preserving identity when unchanged.
         *
         * @param instruction instruction to rebuild
         * @param mapping value mapping
         * @return original instruction or compatible replacement
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Override
        public Inst mapValues(@NotNull final Inst instruction,
                              @NotNull final UnaryOperator<ValueId> mapping) {
            Objects.requireNonNull(instruction, "instruction");
            Objects.requireNonNull(mapping, "mapping");
            return switch (instruction) {
                case Const _, Undef _ -> instruction;
                case Add add -> mapBinary(add, mapping, true);
                case Less less -> mapBinary(less, mapping, false);
                case Jump jump -> {
                    final BlockCall target = mapCall(jump.target(), mapping);
                    yield target.equals(jump.target()) ? instruction : new Jump(target);
                }
                case Branch branch -> {
                    final ValueId condition = mapped(mapping, branch.condition());
                    final BlockCall then = mapCall(branch.then(), mapping);
                    final BlockCall otherwise = mapCall(branch.otherwise(), mapping);
                    yield condition.equals(branch.condition()) && then.equals(branch.then())
                            && otherwise.equals(branch.otherwise())
                            ? instruction : new Branch(condition, then, otherwise);
                }
                case Switch branch -> {
                    final ValueId selector = mapped(mapping, branch.selector());
                    final List<BlockCall> targets = mapCalls(branch.targets(), mapping);
                    yield selector.equals(branch.selector()) && targets == branch.targets()
                            ? instruction : new Switch(selector, targets);
                }
                case Return returned -> {
                    final ValueId value = mapped(mapping, returned.value());
                    yield value.equals(returned.value()) ? instruction : new Return(value);
                }
            };
        }

        /**
         * Rebuilds one control-transfer instruction with checked replacement calls.
         *
         * @param instruction terminator to rebuild
         * @param successors compatible replacement calls
         * @return rebuilt terminator
         * @throws NullPointerException if an argument or successor is {@code null}
         * @throws IllegalArgumentException if the instruction or call count is incompatible
         */
        @NotNull
        @Override
        public Inst withSuccessors(@NotNull final Inst instruction,
                                   @NotNull @Unmodifiable final List<BlockCall> successors) {
            Objects.requireNonNull(instruction, "instruction");
            final List<BlockCall> calls = List.copyOf(successors);
            return switch (instruction) {
                case Jump _ -> {
                    if (calls.size() != 1) {
                        throw new IllegalArgumentException("jump requires one successor");
                    }
                    yield new Jump(calls.getFirst());
                }
                case Branch branch -> {
                    if (calls.size() != 2) {
                        throw new IllegalArgumentException("branch requires two successors");
                    }
                    yield new Branch(branch.condition(), calls.get(0), calls.get(1));
                }
                case Switch branch -> {
                    if (calls.size() != branch.targets().size()) {
                        throw new IllegalArgumentException(
                                "switch requires " + branch.targets().size() + " successors");
                    }
                    yield new Switch(branch.selector(), calls);
                }
                case Const _, Add _, Less _, Undef _, Return _ ->
                        throw new IllegalArgumentException("instruction has no successors");
            };
        }

        /**
         * Maps an addition or comparison's two operands.
         *
         * @param instruction original binary instruction
         * @param mapping value mapping
         * @param addition whether the replacement remains an addition
         * @return original or rebuilt instruction
         */
        @NotNull
        private static Inst mapBinary(@NotNull final Inst instruction,
                                      @NotNull final UnaryOperator<ValueId> mapping,
                                      final boolean addition) {
            final ValueId oldLeft = addition ? ((Add) instruction).left() : ((Less) instruction).left();
            final ValueId oldRight = addition ? ((Add) instruction).right() : ((Less) instruction).right();
            final ValueId left = mapped(mapping, oldLeft);
            final ValueId right = mapped(mapping, oldRight);
            if (left.equals(oldLeft) && right.equals(oldRight)) {
                return instruction;
            }
            return addition ? new Add(left, right) : new Less(left, right);
        }

        /**
         * Maps every call and returns the original list by identity when nothing changes.
         *
         * @param calls original calls
         * @param mapping value mapping
         * @return original or immutable rebuilt call list
         */
        @NotNull
        private static List<BlockCall> mapCalls(@NotNull final List<BlockCall> calls,
                                                @NotNull final UnaryOperator<ValueId> mapping) {
            final ArrayList<BlockCall> mapped = new ArrayList<>(calls.size());
            boolean changed = false;
            for (final BlockCall call : calls) {
                final BlockCall replacement = mapCall(call, mapping);
                mapped.add(replacement);
                changed |= replacement != call;
            }
            return changed ? List.copyOf(mapped) : calls;
        }

        /**
         * Maps all arguments of one block call.
         *
         * @param call original block call
         * @param mapping value mapping
         * @return original or rebuilt call
         */
        @NotNull
        private static BlockCall mapCall(@NotNull final BlockCall call,
                                         @NotNull final UnaryOperator<ValueId> mapping) {
            final ArrayList<ValueId> arguments = new ArrayList<>(call.arguments().size());
            boolean changed = false;
            for (final ValueId argument : call.arguments()) {
                final ValueId value = mapped(mapping, argument);
                arguments.add(value);
                changed |= !value.equals(argument);
            }
            return changed ? new BlockCall(call.target(), arguments) : call;
        }

        /**
         * Applies one value mapping and rejects a broken mapper result.
         *
         * @param mapping value mapping
         * @param value original value
         * @return non-null mapped value
         */
        @NotNull
        private static ValueId mapped(@NotNull final UnaryOperator<ValueId> mapping,
                                      @NotNull final ValueId value) {
            return Objects.requireNonNull(mapping.apply(value), "mapped value");
        }
    }
}
