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

package de.splatgames.aether.nodes.ir.ssa;

import de.splatgames.aether.nodes.ir.cfg.BlockCall;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.CfgPrinter;
import de.splatgames.aether.nodes.ir.cfg.InstId;
import de.splatgames.aether.nodes.ir.cfg.InstructionSet;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * Adapts the SSA test instruction language and provides its canonical printer and undefined hook.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SsaInsts implements InstructionSet<SsaInst> {

    /**
     * Whether successor replacement deliberately violates the adapter contract.
     */
    private final boolean ignoresSuccessorReplacement;

    /**
     * Creates a conforming test adapter.
     */
    SsaInsts() {
        this(false);
    }

    /**
     * Creates a test adapter with optional successor-replacement violation.
     *
     * @param ignoresSuccessorReplacement whether {@link #withSuccessors} returns the unchanged instruction
     */
    SsaInsts(final boolean ignoresSuccessorReplacement) {
        this.ignoresSuccessorReplacement = ignoresSuccessorReplacement;
    }

    /**
     * Returns fixed result arity.
     *
     * @param instruction the instruction to inspect
     * @return one for value-producing records, otherwise zero
     */
    @Override
    public int resultCount(@NotNull final SsaInst instruction) {
        Objects.requireNonNull(instruction, "instruction");
        return switch (instruction) {
            case SsaInst.Const _, SsaInst.Add _, SsaInst.Sub _, SsaInst.Less _, SsaInst.Undef _ -> 1;
            case SsaInst.Jump _, SsaInst.Branch _, SsaInst.Switch _, SsaInst.Return _ -> 0;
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
    public List<ValueId> operands(@NotNull final SsaInst instruction) {
        Objects.requireNonNull(instruction, "instruction");
        return switch (instruction) {
            case SsaInst.Add(final ValueId left, final ValueId right) -> List.of(left, right);
            case SsaInst.Sub(final ValueId left, final ValueId right) -> List.of(left, right);
            case SsaInst.Less(final ValueId left, final ValueId right) -> List.of(left, right);
            case SsaInst.Branch(final ValueId condition, _, _) -> List.of(condition);
            case SsaInst.Return(final ValueId value) -> List.of(value);
            case SsaInst.Const _, SsaInst.Undef _, SsaInst.Jump _, SsaInst.Switch _ -> List.of();
        };
    }

    /**
     * Identifies control-transfer instructions.
     *
     * @param instruction the instruction to inspect
     * @return {@code true} for jump, branch, switch and return
     */
    @Override
    public boolean isTerminator(@NotNull final SsaInst instruction) {
        Objects.requireNonNull(instruction, "instruction");
        return instruction instanceof SsaInst.Jump
                || instruction instanceof SsaInst.Branch
                || instruction instanceof SsaInst.Switch
                || instruction instanceof SsaInst.Return;
    }

    /**
     * Returns ordered successor calls.
     *
     * @param instruction the instruction to inspect
     * @return the immutable ordered calls
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<BlockCall> successors(@NotNull final SsaInst instruction) {
        Objects.requireNonNull(instruction, "instruction");
        return switch (instruction) {
            case SsaInst.Jump(final BlockCall target) -> List.of(target);
            case SsaInst.Branch(_, final BlockCall whenTrue, final BlockCall whenFalse) ->
                    List.of(whenTrue, whenFalse);
            case SsaInst.Switch(final List<BlockCall> targets) -> targets;
            case SsaInst.Const _, SsaInst.Add _, SsaInst.Sub _, SsaInst.Less _, SsaInst.Undef _,
                    SsaInst.Return _ -> List.of();
        };
    }

    /**
     * Maps every ordinary operand and block-call argument.
     *
     * @param instruction the instruction to rebuild
     * @param mapping the value mapping
     * @return the same instance when no value changes
     */
    @NotNull
    @Override
    public SsaInst mapValues(@NotNull final SsaInst instruction,
            @NotNull final UnaryOperator<ValueId> mapping) {
        Objects.requireNonNull(instruction, "instruction");
        Objects.requireNonNull(mapping, "mapping");
        return switch (instruction) {
            case SsaInst.Const _, SsaInst.Undef _ -> instruction;
            case SsaInst.Add(final ValueId left, final ValueId right) ->
                    mapBinary(instruction, left, right, mapping, SsaInst.Add::new);
            case SsaInst.Sub(final ValueId left, final ValueId right) ->
                    mapBinary(instruction, left, right, mapping, SsaInst.Sub::new);
            case SsaInst.Less(final ValueId left, final ValueId right) ->
                    mapBinary(instruction, left, right, mapping, SsaInst.Less::new);
            case SsaInst.Jump(final BlockCall target) -> {
                final BlockCall mapped = mapCall(target, mapping);
                yield mapped.equals(target) ? instruction : new SsaInst.Jump(mapped);
            }
            case SsaInst.Branch(final ValueId condition,
                    final BlockCall whenTrue,
                    final BlockCall whenFalse) -> {
                final ValueId mappedCondition = Objects.requireNonNull(mapping.apply(condition), "mapped condition");
                final BlockCall mappedTrue = mapCall(whenTrue, mapping);
                final BlockCall mappedFalse = mapCall(whenFalse, mapping);
                yield mappedCondition.equals(condition)
                        && mappedTrue.equals(whenTrue)
                        && mappedFalse.equals(whenFalse)
                        ? instruction
                        : new SsaInst.Branch(mappedCondition, mappedTrue, mappedFalse);
            }
            case SsaInst.Switch(final List<BlockCall> targets) -> {
                final ArrayList<BlockCall> mapped = new ArrayList<>(targets.size());
                boolean changed = false;
                for (final BlockCall target : targets) {
                    final BlockCall mappedTarget = mapCall(target, mapping);
                    mapped.add(mappedTarget);
                    changed |= !mappedTarget.equals(target);
                }
                yield changed ? new SsaInst.Switch(mapped) : instruction;
            }
            case SsaInst.Return(final ValueId value) -> {
                final ValueId mapped = Objects.requireNonNull(mapping.apply(value), "mapped return");
                yield mapped.equals(value) ? instruction : new SsaInst.Return(mapped);
            }
        };
    }

    /**
     * Rebuilds a control-transfer instruction with replacement calls.
     *
     * @param instruction the terminator to rebuild
     * @param successors the replacement calls
     * @return the rebuilt terminator
     * @throws IllegalArgumentException if the instruction or call count is incompatible
     */
    @NotNull
    @Override
    public SsaInst withSuccessors(@NotNull final SsaInst instruction,
            @NotNull @Unmodifiable final List<BlockCall> successors) {
        Objects.requireNonNull(instruction, "instruction");
        final List<BlockCall> checked = List.copyOf(Objects.requireNonNull(successors, "successors"));
        if (this.ignoresSuccessorReplacement) {
            return instruction;
        }
        return switch (instruction) {
            case SsaInst.Jump _ -> {
                if (checked.size() != 1) {
                    throw new IllegalArgumentException("jump requires one successor");
                }
                yield new SsaInst.Jump(checked.getFirst());
            }
            case SsaInst.Branch(final ValueId condition, _, _) -> {
                if (checked.size() != 2) {
                    throw new IllegalArgumentException("branch requires two successors");
                }
                yield new SsaInst.Branch(condition, checked.get(0), checked.get(1));
            }
            case SsaInst.Switch _ -> new SsaInst.Switch(checked);
            case SsaInst.Const _, SsaInst.Add _, SsaInst.Sub _, SsaInst.Less _, SsaInst.Undef _,
                    SsaInst.Return _ -> throw new IllegalArgumentException("instruction has no replaceable successors");
        };
    }

    /**
     * Returns a hook that caches one entry-block undefined instruction per variable.
     *
     * @return a fresh stateful hook
     */
    @NotNull
    static SsaHooks<String, SsaInst> zeroHook() {
        final HashMap<String, ValueId> values = new HashMap<>();
        return (variable, block, cfg) -> {
            final ValueId cached = values.get(variable);
            if (cached != null) {
                return cached;
            }
            final List<InstId> entryInstructions = cfg.instructions(cfg.entry());
            final InstId instruction = entryInstructions.isEmpty()
                    ? cfg.append(cfg.entry(), new SsaInst.Undef())
                    : cfg.insertBefore(entryInstructions.getFirst(), new SsaInst.Undef());
            final ValueId value = cfg.result(instruction);
            values.put(variable, value);
            return value;
        };
    }

    /**
     * Prints one CFG in the test language's canonical syntax.
     *
     * @param cfg the CFG to print
     * @return the complete deterministic dump
     */
    @NotNull
    static String dump(@NotNull final Cfg<SsaInst> cfg) {
        return CfgPrinter.toString(cfg, SsaInsts::print);
    }

    /**
     * Appends one test instruction body.
     *
     * @param instruction the instruction to print
     * @param names the value-name mapping
     * @param out the destination buffer
     */
    static void print(@NotNull final SsaInst instruction,
            @NotNull final Function<ValueId, String> names,
            @NotNull final StringBuilder out) {
        switch (instruction) {
            case SsaInst.Const(final long value) -> out.append("const ").append(value);
            case SsaInst.Add(final ValueId left, final ValueId right) ->
                    out.append("add ").append(names.apply(left)).append(", ").append(names.apply(right));
            case SsaInst.Sub(final ValueId left, final ValueId right) ->
                    out.append("sub ").append(names.apply(left)).append(", ").append(names.apply(right));
            case SsaInst.Less(final ValueId left, final ValueId right) ->
                    out.append("less ").append(names.apply(left)).append(", ").append(names.apply(right));
            case SsaInst.Undef _ -> out.append("undef");
            case SsaInst.Jump(final BlockCall target) -> {
                out.append("jump ");
                appendCall(target, names, out);
            }
            case SsaInst.Branch(final ValueId condition,
                    final BlockCall whenTrue,
                    final BlockCall whenFalse) -> {
                out.append("branch ").append(names.apply(condition)).append(", ");
                appendCall(whenTrue, names, out);
                out.append(", ");
                appendCall(whenFalse, names, out);
            }
            case SsaInst.Switch(final List<BlockCall> targets) -> {
                out.append("switch ");
                for (int index = 0; index < targets.size(); index++) {
                    if (index != 0) {
                        out.append(", ");
                    }
                    appendCall(targets.get(index), names, out);
                }
            }
            case SsaInst.Return(final ValueId value) -> out.append("return ").append(names.apply(value));
        }
    }

    /**
     * Maps two operands and rebuilds only when one changes.
     *
     * @param original the original instruction
     * @param left the left operand
     * @param right the right operand
     * @param mapping the value mapping
     * @param factory the binary-instruction constructor
     * @return the original or rebuilt instruction
     */
    @NotNull
    private static SsaInst mapBinary(@NotNull final SsaInst original,
            @NotNull final ValueId left,
            @NotNull final ValueId right,
            @NotNull final UnaryOperator<ValueId> mapping,
            @NotNull final BinaryFactory factory) {
        final ValueId mappedLeft = Objects.requireNonNull(mapping.apply(left), "mapped left");
        final ValueId mappedRight = Objects.requireNonNull(mapping.apply(right), "mapped right");
        return mappedLeft.equals(left) && mappedRight.equals(right)
                ? original
                : factory.create(mappedLeft, mappedRight);
    }

    /**
     * Maps every argument of one call.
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

    /**
     * Appends a target and its comma-separated argument names.
     *
     * @param call the call to append
     * @param names the value-name mapping
     * @param out the destination buffer
     */
    private static void appendCall(@NotNull final BlockCall call,
            @NotNull final Function<ValueId, String> names,
            @NotNull final StringBuilder out) {
        out.append(call.target()).append('(');
        for (int index = 0; index < call.arguments().size(); index++) {
            if (index != 0) {
                out.append(", ");
            }
            out.append(names.apply(call.arguments().get(index)));
        }
        out.append(')');
    }

    /**
     * Constructs one immutable binary instruction.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface BinaryFactory {

        /**
         * Creates one binary instruction.
         *
         * @param left the left operand
         * @param right the right operand
         * @return the new instruction
         */
        @NotNull
        SsaInst create(@NotNull final ValueId left, @NotNull final ValueId right);
    }
}
