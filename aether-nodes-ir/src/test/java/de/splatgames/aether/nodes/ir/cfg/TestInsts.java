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

package de.splatgames.aether.nodes.ir.cfg;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * Adapts the shared test instruction language and builds canonical fixtures.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TestInsts implements InstructionSet<TestInst> {

    /**
     * Returns the fixed result arity of a test instruction.
     *
     * @param instruction the instruction to inspect
     * @return one for constants and binary operations, otherwise zero
     */
    @Override
    public int resultCount(@NotNull final TestInst instruction) {
        Objects.requireNonNull(instruction, "instruction");
        return switch (instruction) {
            case TestInst.Const _, TestInst.Add _, TestInst.Less _ -> 1;
            case TestInst.Jump _, TestInst.Branch _, TestInst.Switch _, TestInst.Return _ -> 0;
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
    public List<ValueId> operands(@NotNull final TestInst instruction) {
        Objects.requireNonNull(instruction, "instruction");
        return switch (instruction) {
            case TestInst.Add(final ValueId left, final ValueId right) -> List.of(left, right);
            case TestInst.Less(final ValueId left, final ValueId right) -> List.of(left, right);
            case TestInst.Branch(final ValueId condition, _, _) -> List.of(condition);
            case TestInst.Return(final ValueId value) -> List.of(value);
            case TestInst.Const _, TestInst.Jump _, TestInst.Switch _ -> List.of();
        };
    }

    /**
     * Identifies the four control-transfer records.
     *
     * @param instruction the instruction to inspect
     * @return {@code true} for jump, branch, switch and return
     */
    @Override
    public boolean isTerminator(@NotNull final TestInst instruction) {
        Objects.requireNonNull(instruction, "instruction");
        return instruction instanceof TestInst.Jump
                || instruction instanceof TestInst.Branch
                || instruction instanceof TestInst.Switch
                || instruction instanceof TestInst.Return;
    }

    /**
     * Returns ordered calls for jump, branch and switch instructions.
     *
     * @param instruction the instruction to inspect
     * @return the immutable ordered calls
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<BlockCall> successors(@NotNull final TestInst instruction) {
        Objects.requireNonNull(instruction, "instruction");
        return switch (instruction) {
            case TestInst.Jump(final BlockCall target) -> List.of(target);
            case TestInst.Branch(_, final BlockCall whenTrue, final BlockCall whenFalse) ->
                    List.of(whenTrue, whenFalse);
            case TestInst.Switch(final List<BlockCall> targets) -> targets;
            case TestInst.Const _, TestInst.Add _, TestInst.Less _, TestInst.Return _ -> List.of();
        };
    }

    /**
     * Maps every ordinary operand and block-call argument.
     *
     * @param instruction the instruction to rebuild
     * @param mapping the value mapping
     * @return the same instance when every mapped value is unchanged
     */
    @NotNull
    @Override
    public TestInst mapValues(@NotNull final TestInst instruction,
            @NotNull final UnaryOperator<ValueId> mapping) {
        Objects.requireNonNull(instruction, "instruction");
        Objects.requireNonNull(mapping, "mapping");
        return switch (instruction) {
            case TestInst.Const _ -> instruction;
            case TestInst.Add(final ValueId left, final ValueId right) -> {
                final ValueId mappedLeft = Objects.requireNonNull(mapping.apply(left), "mapped left");
                final ValueId mappedRight = Objects.requireNonNull(mapping.apply(right), "mapped right");
                yield mappedLeft.equals(left) && mappedRight.equals(right)
                        ? instruction
                        : new TestInst.Add(mappedLeft, mappedRight);
            }
            case TestInst.Less(final ValueId left, final ValueId right) -> {
                final ValueId mappedLeft = Objects.requireNonNull(mapping.apply(left), "mapped left");
                final ValueId mappedRight = Objects.requireNonNull(mapping.apply(right), "mapped right");
                yield mappedLeft.equals(left) && mappedRight.equals(right)
                        ? instruction
                        : new TestInst.Less(mappedLeft, mappedRight);
            }
            case TestInst.Jump(final BlockCall target) -> {
                final BlockCall mapped = mapCall(target, mapping);
                yield mapped.equals(target) ? instruction : new TestInst.Jump(mapped);
            }
            case TestInst.Branch(final ValueId condition,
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
                        : new TestInst.Branch(mappedCondition, mappedTrue, mappedFalse);
            }
            case TestInst.Switch(final List<BlockCall> targets) -> {
                final ArrayList<BlockCall> mapped = new ArrayList<>(targets.size());
                boolean changed = false;
                for (final BlockCall target : targets) {
                    final BlockCall mappedTarget = mapCall(target, mapping);
                    mapped.add(mappedTarget);
                    changed |= !mappedTarget.equals(target);
                }
                yield changed ? new TestInst.Switch(mapped) : instruction;
            }
            case TestInst.Return(final ValueId value) -> {
                final ValueId mapped = Objects.requireNonNull(mapping.apply(value), "mapped return");
                yield mapped.equals(value) ? instruction : new TestInst.Return(mapped);
            }
        };
    }

    /**
     * Rebuilds jump, branch and switch records with replacement calls.
     *
     * @param instruction the terminator to rebuild
     * @param successors the compatible replacement calls
     * @return a rebuilt jump or branch
     * @throws IllegalArgumentException if the instruction or call count is incompatible
     */
    @NotNull
    @Override
    public TestInst withSuccessors(@NotNull final TestInst instruction,
            @NotNull @Unmodifiable final List<BlockCall> successors) {
        Objects.requireNonNull(instruction, "instruction");
        final List<BlockCall> checked = List.copyOf(Objects.requireNonNull(successors, "successors"));
        return switch (instruction) {
            case TestInst.Jump _ -> {
                if (checked.size() != 1) {
                    throw new IllegalArgumentException("jump requires one successor");
                }
                yield new TestInst.Jump(checked.getFirst());
            }
            case TestInst.Branch(final ValueId condition, _, _) -> {
                if (checked.size() != 2) {
                    throw new IllegalArgumentException("branch requires two successors");
                }
                yield new TestInst.Branch(condition, checked.get(0), checked.get(1));
            }
            case TestInst.Switch _ -> new TestInst.Switch(checked);
            case TestInst.Const _, TestInst.Add _, TestInst.Less _, TestInst.Return _ ->
                    throw new IllegalArgumentException("instruction has no replaceable successors");
        };
    }

    /**
     * Builds the four-block canonical loop with literal stable identifiers.
     *
     * @return a complete valid CFG
     */
    @NotNull
    static Cfg<TestInst> loop() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final BlockId entry = cfg.entry();
        final BlockId header = cfg.addBlock();
        final BlockId body = cfg.addBlock();
        final BlockId exit = cfg.addBlock();
        final ValueId counter = cfg.addParameter(header);
        final ValueId result = cfg.addParameter(exit);
        final ValueId limit = cfg.result(cfg.append(entry, new TestInst.Const(10)));
        final ValueId initial = cfg.result(cfg.append(entry, new TestInst.Const(0)));
        cfg.append(entry, new TestInst.Jump(new BlockCall(header, List.of(initial))));
        final ValueId condition = cfg.result(cfg.append(header, new TestInst.Less(counter, limit)));
        cfg.append(header, new TestInst.Branch(
                condition,
                new BlockCall(body, List.of()),
                new BlockCall(exit, List.of(counter))));
        final ValueId one = cfg.result(cfg.append(body, new TestInst.Const(1)));
        final ValueId next = cfg.result(cfg.append(body, new TestInst.Add(counter, one)));
        cfg.append(body, new TestInst.Jump(new BlockCall(header, List.of(next))));
        cfg.append(exit, new TestInst.Return(result));
        return cfg;
    }

    /**
     * Prints the shared instruction language in the canonical golden syntax.
     *
     * @param instruction the instruction to print
     * @param names the value-name function
     * @param out the destination body buffer
     */
    static void print(@NotNull final TestInst instruction,
            @NotNull final Function<ValueId, String> names,
            @NotNull final StringBuilder out) {
        switch (instruction) {
            case TestInst.Const(final long value) -> out.append("const ").append(value);
            case TestInst.Add(final ValueId left, final ValueId right) ->
                    out.append("add ").append(names.apply(left)).append(", ").append(names.apply(right));
            case TestInst.Less(final ValueId left, final ValueId right) ->
                    out.append("less ").append(names.apply(left)).append(", ").append(names.apply(right));
            case TestInst.Jump(final BlockCall target) -> {
                out.append("jump ");
                appendCall(target, names, out);
            }
            case TestInst.Branch(final ValueId condition,
                    final BlockCall whenTrue,
                    final BlockCall whenFalse) -> {
                out.append("branch ").append(names.apply(condition)).append(", ");
                appendCall(whenTrue, names, out);
                out.append(", ");
                appendCall(whenFalse, names, out);
            }
            case TestInst.Switch(final List<BlockCall> targets) -> {
                out.append("switch ");
                for (int index = 0; index < targets.size(); index++) {
                    if (index != 0) {
                        out.append(", ");
                    }
                    appendCall(targets.get(index), names, out);
                }
            }
            case TestInst.Return(final ValueId value) -> out.append("return ").append(names.apply(value));
        }
    }

    /**
     * Maps every argument of one block call while preserving identity when unchanged.
     *
     * @param call the call to map
     * @param mapping the value mapping
     * @return the original or rebuilt call
     */
    @NotNull
    private static BlockCall mapCall(@NotNull final BlockCall call,
            @NotNull final UnaryOperator<ValueId> mapping) {
        final ArrayList<ValueId> mapped = new ArrayList<>(call.arguments().size());
        boolean changed = false;
        for (final ValueId argument : call.arguments()) {
            final ValueId value = Objects.requireNonNull(mapping.apply(argument), "mapped argument");
            mapped.add(value);
            changed |= !value.equals(argument);
        }
        return changed ? new BlockCall(call.target(), mapped) : call;
    }

    /**
     * Appends one target and its comma-separated argument names.
     *
     * @param call the block call to append
     * @param names the value-name function
     * @param out the destination body buffer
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
}
