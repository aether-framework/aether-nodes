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

import de.splatgames.aether.nodes.ir.cfg.BlockCall;
import de.splatgames.aether.nodes.ir.cfg.InstructionSet;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.UnaryOperator;

/**
 * Adapts {@link DfInst} records to CFG storage operations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DfInsts implements InstructionSet<DfInst> {

    /**
     * Shared stateless adapter for test CFGs.
     */
    @NotNull
    static final DfInsts INSTANCE = new DfInsts();

    /**
     * Creates the stateless adapter.
     */
    private DfInsts() {
    }

    /**
     * Returns the fixed result arity of a test instruction.
     *
     * @param instruction the instruction to inspect
     * @return one for constants and additions, otherwise zero
     */
    @Override
    public int resultCount(@NotNull final DfInst instruction) {
        return switch (instruction) {
            case DfInst.Const _, DfInst.Add _ -> 1;
            case DfInst.Use _, DfInst.Jump _, DfInst.Branch _, DfInst.Return _ -> 0;
        };
    }

    /**
     * Returns ordinary operands, excluding block-call arguments handled per edge.
     *
     * @param instruction the instruction to inspect
     * @return the immutable operand list
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<ValueId> operands(@NotNull final DfInst instruction) {
        return switch (instruction) {
            case DfInst.Add(final ValueId left, final ValueId right) -> List.of(left, right);
            case DfInst.Use(final ValueId value) -> List.of(value);
            case DfInst.Return(final ValueId value) -> List.of(value);
            case DfInst.Branch(final ValueId condition, _, _) -> List.of(condition);
            case DfInst.Const _, DfInst.Jump _ -> List.of();
        };
    }

    /**
     * Identifies the control-transfer records.
     *
     * @param instruction the instruction to inspect
     * @return whether the instruction terminates a block
     */
    @Override
    public boolean isTerminator(@NotNull final DfInst instruction) {
        return instruction instanceof DfInst.Jump
                || instruction instanceof DfInst.Branch
                || instruction instanceof DfInst.Return;
    }

    /**
     * Returns ordered control-flow successors.
     *
     * @param instruction the instruction to inspect
     * @return one jump target, two branch targets or no targets
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<BlockCall> successors(@NotNull final DfInst instruction) {
        return switch (instruction) {
            case DfInst.Jump(final BlockCall target) -> List.of(target);
            case DfInst.Branch(_, final BlockCall whenTrue, final BlockCall whenFalse) ->
                    List.of(whenTrue, whenFalse);
            case DfInst.Const _, DfInst.Add _, DfInst.Use _, DfInst.Return _ -> List.of();
        };
    }

    /**
     * Rewrites every value occurrence while preserving unchanged instruction identities.
     *
     * @param instruction the instruction to rewrite
     * @param mapping the non-null value mapping
     * @return the original or rewritten instruction
     */
    @NotNull
    @Override
    public DfInst mapValues(@NotNull final DfInst instruction,
            @NotNull final UnaryOperator<ValueId> mapping) {
        Objects.requireNonNull(instruction, "instruction");
        Objects.requireNonNull(mapping, "mapping");
        return switch (instruction) {
            case DfInst.Const _ -> instruction;
            case DfInst.Add(final ValueId left, final ValueId right) -> {
                final ValueId mappedLeft = Objects.requireNonNull(mapping.apply(left), "mapped left");
                final ValueId mappedRight = Objects.requireNonNull(mapping.apply(right), "mapped right");
                yield mappedLeft.equals(left) && mappedRight.equals(right)
                        ? instruction
                        : new DfInst.Add(mappedLeft, mappedRight);
            }
            case DfInst.Use(final ValueId value) -> {
                final ValueId mapped = Objects.requireNonNull(mapping.apply(value), "mapped use");
                yield mapped.equals(value) ? instruction : new DfInst.Use(mapped);
            }
            case DfInst.Jump(final BlockCall target) -> {
                final BlockCall mapped = mapCall(target, mapping);
                yield mapped.equals(target) ? instruction : new DfInst.Jump(mapped);
            }
            case DfInst.Branch(final ValueId condition,
                    final BlockCall whenTrue,
                    final BlockCall whenFalse) -> {
                final ValueId mappedCondition = Objects.requireNonNull(
                        mapping.apply(condition), "mapped condition");
                final BlockCall mappedTrue = mapCall(whenTrue, mapping);
                final BlockCall mappedFalse = mapCall(whenFalse, mapping);
                yield mappedCondition.equals(condition)
                        && mappedTrue.equals(whenTrue)
                        && mappedFalse.equals(whenFalse)
                        ? instruction
                        : new DfInst.Branch(mappedCondition, mappedTrue, mappedFalse);
            }
            case DfInst.Return(final ValueId value) -> {
                final ValueId mapped = Objects.requireNonNull(mapping.apply(value), "mapped return");
                yield mapped.equals(value) ? instruction : new DfInst.Return(mapped);
            }
        };
    }

    /**
     * Replaces the ordered successor calls of a terminator.
     *
     * @param instruction the instruction to rewrite
     * @param successors the replacement calls
     * @return the rewritten terminator
     * @throws IllegalArgumentException if the instruction or successor count is incompatible
     */
    @NotNull
    @Override
    public DfInst withSuccessors(@NotNull final DfInst instruction,
            @NotNull @Unmodifiable final List<BlockCall> successors) {
        final List<BlockCall> calls = List.copyOf(successors);
        return switch (instruction) {
            case DfInst.Jump _ -> {
                if (calls.size() != 1) {
                    throw new IllegalArgumentException("jump requires one successor");
                }
                yield new DfInst.Jump(calls.getFirst());
            }
            case DfInst.Branch(final ValueId condition, _, _) -> {
                if (calls.size() != 2) {
                    throw new IllegalArgumentException("branch requires two successors");
                }
                yield new DfInst.Branch(condition, calls.get(0), calls.get(1));
            }
            case DfInst.Const _, DfInst.Add _, DfInst.Use _, DfInst.Return _ ->
                    throw new IllegalArgumentException("instruction has no successors");
        };
    }

    /**
     * Rewrites all argument values of one block call.
     *
     * @param call the call to rewrite
     * @param mapping the value mapping
     * @return the original or rewritten call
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
