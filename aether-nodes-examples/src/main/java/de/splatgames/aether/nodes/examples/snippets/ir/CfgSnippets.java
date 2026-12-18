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

package de.splatgames.aether.nodes.examples.snippets.ir;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.ir.cfg.BlockCall;
import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.CfgPrinter;
import de.splatgames.aether.nodes.ir.cfg.CfgProblem;
import de.splatgames.aether.nodes.ir.cfg.CfgVerifier;
import de.splatgames.aether.nodes.ir.cfg.InstructionPrinter;
import de.splatgames.aether.nodes.ir.cfg.InstructionSet;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.UnaryOperator;

/**
 * Supplies complete CFG examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CfgSnippets {

    /**
     * Adapts the example instruction records used by CFG snippets.
     */
    @NotNull
    private static final DemoInstructions INSTRUCTIONS = new DemoInstructions();

    /**
     * Prevents construction of the snippet container.
     */
    private CfgSnippets() {
    }

    /**
     * Implements all instruction-adapter operations and reads one result count.
     *
     * @return {@code 1}
     */
    public static int instructionSet() {
        // @formatter:off
        // @start region="instructionSet"
        final InstructionSet<DemoInst> instructions = new InstructionSet<>() {
            @Override
            public int resultCount(@NotNull final DemoInst instruction) {
                return switch (instruction) {
                    case DemoInst.Literal _, DemoInst.Add _ -> 1;
                    case DemoInst.Jump _, DemoInst.Branch _, DemoInst.Return _ -> 0;
                };
            }

            @NotNull
            @Unmodifiable
            @Override
            public List<ValueId> operands(@NotNull final DemoInst instruction) {
                return switch (instruction) {
                    case DemoInst.Add(final ValueId left, final ValueId right) -> List.of(left, right);
                    case DemoInst.Branch(final ValueId condition, _, _) -> List.of(condition);
                    case DemoInst.Return(final ValueId value) -> List.of(value);
                    case DemoInst.Literal _, DemoInst.Jump _ -> List.of();
                };
            }

            @Override
            public boolean isTerminator(@NotNull final DemoInst instruction) {
                return instruction instanceof DemoInst.Jump
                        || instruction instanceof DemoInst.Branch
                        || instruction instanceof DemoInst.Return;
            }

            @NotNull
            @Unmodifiable
            @Override
            public List<BlockCall> successors(@NotNull final DemoInst instruction) {
                return switch (instruction) {
                    case DemoInst.Jump(final BlockCall target) -> List.of(target);
                    case DemoInst.Branch(_, final BlockCall whenTrue, final BlockCall whenFalse) ->
                            List.of(whenTrue, whenFalse);
                    case DemoInst.Literal _, DemoInst.Add _, DemoInst.Return _ -> List.of();
                };
            }

            @NotNull
            @Override
            public DemoInst mapValues(@NotNull final DemoInst instruction,
                    @NotNull final UnaryOperator<ValueId> mapping) {
                Objects.requireNonNull(instruction, "instruction");
                Objects.requireNonNull(mapping, "mapping");
                return switch (instruction) {
                    case DemoInst.Literal _ -> instruction;
                    case DemoInst.Add(final ValueId left, final ValueId right) -> {
                        final ValueId mappedLeft = Objects.requireNonNull(
                                mapping.apply(left),
                                "mapped left");
                        final ValueId mappedRight = Objects.requireNonNull(
                                mapping.apply(right),
                                "mapped right");
                        yield mappedLeft.equals(left) && mappedRight.equals(right)
                                ? instruction
                                : new DemoInst.Add(mappedLeft, mappedRight);
                    }
                    case DemoInst.Jump(final BlockCall target) -> {
                        final ArrayList<ValueId> arguments = new ArrayList<>(target.arguments().size());
                        boolean changed = false;
                        for (final ValueId argument : target.arguments()) {
                            final ValueId mapped = Objects.requireNonNull(
                                    mapping.apply(argument),
                                    "mapped argument");
                            arguments.add(mapped);
                            changed |= !mapped.equals(argument);
                        }
                        yield changed
                                ? new DemoInst.Jump(new BlockCall(target.target(), arguments))
                                : instruction;
                    }
                    case DemoInst.Branch(final ValueId condition,
                            final BlockCall whenTrue,
                            final BlockCall whenFalse) -> {
                        final ValueId mappedCondition = Objects.requireNonNull(
                                mapping.apply(condition),
                                "mapped condition");
                        final ArrayList<ValueId> trueArguments = new ArrayList<>(whenTrue.arguments().size());
                        boolean trueChanged = false;
                        for (final ValueId argument : whenTrue.arguments()) {
                            final ValueId mapped = Objects.requireNonNull(
                                    mapping.apply(argument),
                                    "mapped true argument");
                            trueArguments.add(mapped);
                            trueChanged |= !mapped.equals(argument);
                        }
                        final ArrayList<ValueId> falseArguments = new ArrayList<>(whenFalse.arguments().size());
                        boolean falseChanged = false;
                        for (final ValueId argument : whenFalse.arguments()) {
                            final ValueId mapped = Objects.requireNonNull(
                                    mapping.apply(argument),
                                    "mapped false argument");
                            falseArguments.add(mapped);
                            falseChanged |= !mapped.equals(argument);
                        }
                        yield mappedCondition.equals(condition) && !trueChanged && !falseChanged
                                ? instruction
                                : new DemoInst.Branch(
                                        mappedCondition,
                                        new BlockCall(whenTrue.target(), trueArguments),
                                        new BlockCall(whenFalse.target(), falseArguments));
                    }
                    case DemoInst.Return(final ValueId value) -> {
                        final ValueId mapped = Objects.requireNonNull(
                                mapping.apply(value),
                                "mapped return");
                        yield mapped.equals(value) ? instruction : new DemoInst.Return(mapped);
                    }
                };
            }

            @NotNull
            @Override
            public DemoInst withSuccessors(@NotNull final DemoInst instruction,
                    @NotNull @Unmodifiable final List<BlockCall> successors) {
                final List<BlockCall> calls = List.copyOf(successors);
                return switch (instruction) {
                    case DemoInst.Jump _ -> {
                        if (calls.size() != 1) {
                            throw new IllegalArgumentException("jump requires one successor");
                        }
                        yield new DemoInst.Jump(calls.getFirst());
                    }
                    case DemoInst.Branch(final ValueId condition, _, _) -> {
                        if (calls.size() != 2) {
                            throw new IllegalArgumentException("branch requires two successors");
                        }
                        yield new DemoInst.Branch(condition, calls.get(0), calls.get(1));
                    }
                    case DemoInst.Literal _, DemoInst.Add _, DemoInst.Return _ ->
                            throw new IllegalArgumentException("instruction has no successors");
                };
            }
        };
        return instructions.resultCount(new DemoInst.Literal(42));
        // @end
        // @formatter:on
    }

    /**
     * Builds two blocks with one block argument and reads structural collections.
     *
     * @return {@code 3}
     */
    public static int cfgBuild() {
        // @formatter:off
        // @start region="cfgBuild"
        final Cfg<DemoInst> cfg = Cfg.create(INSTRUCTIONS);
        final BlockId exit = cfg.addBlock();
        final ValueId exitValue = cfg.addParameter(exit);
        final ValueId literal = cfg.result(cfg.append(cfg.entry(), new DemoInst.Literal(7)));
        cfg.append(cfg.entry(), new DemoInst.Jump(new BlockCall(exit, List.of(literal))));
        cfg.append(exit, new DemoInst.Return(exitValue));
        return cfg.blocks().size() + cfg.predecessors(exit).size();
        // @end
        // @formatter:on
    }

    /**
     * Verifies an intentionally open entry block and reads its problem kind.
     *
     * @return {@code MISSING_TERMINATOR}
     */
    @NotNull
    public static String cfgVerify() {
        // @formatter:off
        // @start region="cfgVerify"
        final Cfg<DemoInst> cfg = Cfg.create(INSTRUCTIONS);
        final List<CfgProblem> problems = CfgVerifier.verify(cfg);
        return problems.getFirst().kind().name();
        // @end
        // @formatter:on
    }

    /**
     * Reports one verifier problem through a diagnostics collector.
     *
     * @return {@code 1}
     */
    public static int cfgReport() {
        // @formatter:off
        // @start region="cfgReport"
        final Cfg<DemoInst> cfg = Cfg.create(INSTRUCTIONS);
        final Diagnostics diagnostics = Diagnostics.create();
        final int count = CfgVerifier.report(cfg, "demo", diagnostics);
        diagnostics.finish();
        return count;
        // @end
        // @formatter:on
    }

    /**
     * Prints a complete one-block CFG with a language-specific lambda.
     *
     * @return the exact two-instruction dump
     */
    @NotNull
    public static String cfgPrint() {
        final Cfg<DemoInst> cfg = Cfg.create(INSTRUCTIONS);
        final ValueId value = cfg.result(cfg.append(cfg.entry(), new DemoInst.Literal(7)));
        cfg.append(cfg.entry(), new DemoInst.Return(value));
        // @formatter:off
        // @start region="cfgPrint"
        final InstructionPrinter<DemoInst> printer = (instruction, names, out) -> {
            switch (instruction) {
                case DemoInst.Literal(final long literal) -> out.append("literal ").append(literal);
                case DemoInst.Add(final ValueId left, final ValueId right) ->
                        out.append("add ").append(names.apply(left)).append(", ").append(names.apply(right));
                case DemoInst.Jump(final BlockCall target) -> out.append("jump ").append(target.target());
                case DemoInst.Branch(final ValueId condition, _, _) ->
                        out.append("branch ").append(names.apply(condition));
                case DemoInst.Return(final ValueId returned) ->
                        out.append("return ").append(names.apply(returned));
            }
        };
        return CfgPrinter.toString(cfg, printer);
        // @end
        // @formatter:on
    }

    /**
     * Resolves and compacts one temporary value alias.
     *
     * @return {@code %1:false}
     */
    @NotNull
    public static String cfgAlias() {
        final Cfg<DemoInst> cfg = Cfg.create(INSTRUCTIONS);
        final ValueId oldValue = cfg.addParameter(cfg.entry());
        final ValueId replacement = cfg.addParameter(cfg.entry());
        // @formatter:off
        // @start region="cfgAlias"
        cfg.alias(oldValue, replacement);
        final ValueId resolved = cfg.resolve(oldValue);
        cfg.compactAliases();
        return resolved + ":" + cfg.hasAliases();
        // @end
        // @formatter:on
    }

    /**
     * Creates one two-argument block call and reads it back.
     *
     * @return {@code bb3:2}
     */
    @NotNull
    public static String blockCall() {
        // @formatter:off
        // @start region="blockCall"
        final BlockCall call = new BlockCall(
                new BlockId(3),
                List.of(new ValueId(4), new ValueId(5)));
        return call.target() + ":" + call.arguments().size();
        // @end
        // @formatter:on
    }
}

/**
 * Defines the five immutable instruction records used by CFG snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
sealed interface DemoInst permits DemoInst.Literal, DemoInst.Add, DemoInst.Jump, DemoInst.Branch, DemoInst.Return {

    /**
     * Produces one literal value.
     *
     * @param value the literal payload
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Literal(long value) implements DemoInst {
    }

    /**
     * Produces the sum of two operands.
     *
     * @param left the left operand
     * @param right the right operand
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Add(@NotNull ValueId left, @NotNull ValueId right) implements DemoInst {
    }

    /**
     * Transfers control through one block call.
     *
     * @param target the target call
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Jump(@NotNull BlockCall target) implements DemoInst {
    }

    /**
     * Transfers control through one of two ordered block calls.
     *
     * @param condition the branch condition
     * @param whenTrue the true target call
     * @param whenFalse the false target call
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Branch(@NotNull ValueId condition,
            @NotNull BlockCall whenTrue,
            @NotNull BlockCall whenFalse) implements DemoInst {
    }

    /**
     * Returns one value from the function.
     *
     * @param value the returned value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Return(@NotNull ValueId value) implements DemoInst {
    }
}

/**
 * Adapts the immutable demo instruction hierarchy to CFG operations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DemoInstructions implements InstructionSet<DemoInst> {

    /**
     * Returns fixed result arity.
     *
     * @param instruction the instruction to inspect
     * @return one for value producers, otherwise zero
     */
    @Override
    public int resultCount(@NotNull final DemoInst instruction) {
        return switch (instruction) {
            case DemoInst.Literal _, DemoInst.Add _ -> 1;
            case DemoInst.Jump _, DemoInst.Branch _, DemoInst.Return _ -> 0;
        };
    }

    /**
     * Returns ordinary operands without block-call arguments.
     *
     * @param instruction the instruction to inspect
     * @return the immutable ordered operands
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<ValueId> operands(@NotNull final DemoInst instruction) {
        return switch (instruction) {
            case DemoInst.Add(final ValueId left, final ValueId right) -> List.of(left, right);
            case DemoInst.Branch(final ValueId condition, _, _) -> List.of(condition);
            case DemoInst.Return(final ValueId value) -> List.of(value);
            case DemoInst.Literal _, DemoInst.Jump _ -> List.of();
        };
    }

    /**
     * Identifies control-transfer instructions.
     *
     * @param instruction the instruction to inspect
     * @return {@code true} for jump, branch and return
     */
    @Override
    public boolean isTerminator(@NotNull final DemoInst instruction) {
        return instruction instanceof DemoInst.Jump
                || instruction instanceof DemoInst.Branch
                || instruction instanceof DemoInst.Return;
    }

    /**
     * Returns ordered block calls.
     *
     * @param instruction the instruction to inspect
     * @return the immutable ordered calls
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<BlockCall> successors(@NotNull final DemoInst instruction) {
        return switch (instruction) {
            case DemoInst.Jump(final BlockCall target) -> List.of(target);
            case DemoInst.Branch(_, final BlockCall whenTrue, final BlockCall whenFalse) ->
                    List.of(whenTrue, whenFalse);
            case DemoInst.Literal _, DemoInst.Add _, DemoInst.Return _ -> List.of();
        };
    }

    /**
     * Maps every ordinary operand and block-call argument.
     *
     * @param instruction the instruction to rebuild
     * @param mapping the value mapping
     * @return the original or mapped instruction
     */
    @NotNull
    @Override
    public DemoInst mapValues(@NotNull final DemoInst instruction,
            @NotNull final UnaryOperator<ValueId> mapping) {
        return map(instruction, mapping);
    }

    /**
     * Rebuilds a terminator with replacement calls.
     *
     * @param instruction the terminator to rebuild
     * @param successors the compatible replacement calls
     * @return the rebuilt terminator
     */
    @NotNull
    @Override
    public DemoInst withSuccessors(@NotNull final DemoInst instruction,
            @NotNull @Unmodifiable final List<BlockCall> successors) {
        return withCalls(instruction, successors);
    }

    /**
     * Maps one demo instruction and preserves identity when unchanged.
     *
     * @param instruction the instruction to map
     * @param mapping the value mapping
     * @return the original or rebuilt instruction
     * @throws NullPointerException if either argument is {@code null}
     */
    @NotNull
    static DemoInst map(@NotNull final DemoInst instruction,
            @NotNull final UnaryOperator<ValueId> mapping) {
        Objects.requireNonNull(instruction, "instruction");
        Objects.requireNonNull(mapping, "mapping");
        return switch (instruction) {
            case DemoInst.Literal _ -> instruction;
            case DemoInst.Add(final ValueId left, final ValueId right) -> {
                final ValueId mappedLeft = Objects.requireNonNull(mapping.apply(left), "mapped left");
                final ValueId mappedRight = Objects.requireNonNull(mapping.apply(right), "mapped right");
                yield mappedLeft.equals(left) && mappedRight.equals(right)
                        ? instruction
                        : new DemoInst.Add(mappedLeft, mappedRight);
            }
            case DemoInst.Jump(final BlockCall target) -> {
                final BlockCall mapped = mapCall(target, mapping);
                yield mapped.equals(target) ? instruction : new DemoInst.Jump(mapped);
            }
            case DemoInst.Branch(final ValueId condition,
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
                        : new DemoInst.Branch(mappedCondition, mappedTrue, mappedFalse);
            }
            case DemoInst.Return(final ValueId value) -> {
                final ValueId mapped = Objects.requireNonNull(mapping.apply(value), "mapped return");
                yield mapped.equals(value) ? instruction : new DemoInst.Return(mapped);
            }
        };
    }

    /**
     * Rebuilds one jump or branch with checked replacement calls.
     *
     * @param instruction the terminator to rebuild
     * @param successors the replacement calls
     * @return the rebuilt terminator
     * @throws IllegalArgumentException if the instruction or call count is incompatible
     */
    @NotNull
    static DemoInst withCalls(@NotNull final DemoInst instruction,
            @NotNull @Unmodifiable final List<BlockCall> successors) {
        final List<BlockCall> calls = List.copyOf(successors);
        return switch (instruction) {
            case DemoInst.Jump _ -> {
                if (calls.size() != 1) {
                    throw new IllegalArgumentException("jump requires one successor");
                }
                yield new DemoInst.Jump(calls.getFirst());
            }
            case DemoInst.Branch(final ValueId condition, _, _) -> {
                if (calls.size() != 2) {
                    throw new IllegalArgumentException("branch requires two successors");
                }
                yield new DemoInst.Branch(condition, calls.get(0), calls.get(1));
            }
            case DemoInst.Literal _, DemoInst.Add _, DemoInst.Return _ ->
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
