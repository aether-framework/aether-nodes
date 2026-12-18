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

package de.splatgames.aether.nodes.ir.structure;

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
 * Adapts structuring-test instructions to generic CFG operations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StructInsts implements InstructionSet<StructInst> {

    /**
     * Shared stateless adapter.
     */
    @NotNull
    static final StructInsts INSTANCE = new StructInsts();

    /**
     * Creates the shared stateless adapter.
     */
    private StructInsts() {
    }

    /**
     * Returns one result for arithmetic instructions and zero for terminators.
     *
     * @param instruction the instruction to inspect
     * @return zero or one
     */
    @Override
    public int resultCount(@NotNull final StructInst instruction) {
        return switch (instruction) {
            case StructInst.Const _, StructInst.Add _, StructInst.Less _ -> 1;
            case StructInst.Jump _, StructInst.Branch _, StructInst.Switch _, StructInst.Return _, StructInst.Trap _ ->
                    0;
        };
    }

    /**
     * Returns ordinary operands without call arguments.
     *
     * @param instruction the instruction to inspect
     * @return immutable operands in evaluation order
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<ValueId> operands(@NotNull final StructInst instruction) {
        return switch (instruction) {
            case StructInst.Add(final ValueId left, final ValueId right) -> List.of(left, right);
            case StructInst.Less(final ValueId left, final ValueId right) -> List.of(left, right);
            case StructInst.Branch(final ValueId condition, _, _) -> List.of(condition);
            case StructInst.Switch(final ValueId selector, _) -> List.of(selector);
            case StructInst.Return(final ValueId value) -> List.of(value);
            case StructInst.Const _, StructInst.Jump _, StructInst.Trap _ -> List.of();
        };
    }

    /**
     * Identifies all five control-transfer instruction kinds.
     *
     * @param instruction the instruction to inspect
     * @return {@code true} for a terminator
     */
    @Override
    public boolean isTerminator(@NotNull final StructInst instruction) {
        return instruction instanceof StructInst.Jump
                || instruction instanceof StructInst.Branch
                || instruction instanceof StructInst.Switch
                || instruction instanceof StructInst.Return
                || instruction instanceof StructInst.Trap;
    }

    /**
     * Returns ordered block calls for branch-like terminators.
     *
     * @param instruction the instruction to inspect
     * @return immutable calls in successor-index order
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<BlockCall> successors(@NotNull final StructInst instruction) {
        return switch (instruction) {
            case StructInst.Jump(final BlockCall target) -> List.of(target);
            case StructInst.Branch(_, final BlockCall whenTrue, final BlockCall whenFalse) ->
                    List.of(whenTrue, whenFalse);
            case StructInst.Switch(_, final List<BlockCall> targets) -> List.copyOf(targets);
            case StructInst.Const _, StructInst.Add _, StructInst.Less _, StructInst.Return _, StructInst.Trap _ ->
                    List.of();
        };
    }

    /**
     * Maps ordinary operands and all call arguments.
     *
     * @param instruction the instruction to rebuild
     * @param mapping the value mapping
     * @return the original instruction when unchanged, otherwise a replacement
     */
    @NotNull
    @Override
    public StructInst mapValues(@NotNull final StructInst instruction,
            @NotNull final UnaryOperator<ValueId> mapping) {
        Objects.requireNonNull(instruction, "instruction");
        Objects.requireNonNull(mapping, "mapping");
        return switch (instruction) {
            case StructInst.Const _, StructInst.Trap _ -> instruction;
            case StructInst.Add(final ValueId left, final ValueId right) -> {
                final ValueId mappedLeft = Objects.requireNonNull(mapping.apply(left), "mapped left");
                final ValueId mappedRight = Objects.requireNonNull(mapping.apply(right), "mapped right");
                yield mappedLeft.equals(left) && mappedRight.equals(right)
                        ? instruction
                        : new StructInst.Add(mappedLeft, mappedRight);
            }
            case StructInst.Less(final ValueId left, final ValueId right) -> {
                final ValueId mappedLeft = Objects.requireNonNull(mapping.apply(left), "mapped left");
                final ValueId mappedRight = Objects.requireNonNull(mapping.apply(right), "mapped right");
                yield mappedLeft.equals(left) && mappedRight.equals(right)
                        ? instruction
                        : new StructInst.Less(mappedLeft, mappedRight);
            }
            case StructInst.Jump(final BlockCall target) -> {
                final BlockCall mapped = mapCall(target, mapping);
                yield mapped.equals(target) ? instruction : new StructInst.Jump(mapped);
            }
            case StructInst.Branch(final ValueId condition,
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
                        : new StructInst.Branch(mappedCondition, mappedTrue, mappedFalse);
            }
            case StructInst.Switch(final ValueId selector, final List<BlockCall> targets) -> {
                final ValueId mappedSelector = Objects.requireNonNull(mapping.apply(selector), "mapped selector");
                final ArrayList<BlockCall> mappedTargets = new ArrayList<>(targets.size());
                boolean changed = !mappedSelector.equals(selector);
                for (final BlockCall target : targets) {
                    final BlockCall mapped = mapCall(target, mapping);
                    mappedTargets.add(mapped);
                    changed |= !mapped.equals(target);
                }
                yield changed ? new StructInst.Switch(mappedSelector, mappedTargets) : instruction;
            }
            case StructInst.Return(final ValueId value) -> {
                final ValueId mapped = Objects.requireNonNull(mapping.apply(value), "mapped return");
                yield mapped.equals(value) ? instruction : new StructInst.Return(mapped);
            }
        };
    }

    /**
     * Rebuilds a terminator with compatible ordered calls.
     *
     * @param instruction the terminator to rebuild
     * @param successors replacement calls
     * @return a replacement terminator
     * @throws IllegalArgumentException if kind and call count are incompatible
     */
    @NotNull
    @Override
    public StructInst withSuccessors(@NotNull final StructInst instruction,
            @NotNull @Unmodifiable final List<BlockCall> successors) {
        final List<BlockCall> calls = List.copyOf(successors);
        return switch (instruction) {
            case StructInst.Jump _ -> {
                if (calls.size() != 1) {
                    throw new IllegalArgumentException("jump requires one successor");
                }
                yield new StructInst.Jump(calls.getFirst());
            }
            case StructInst.Branch(final ValueId condition, _, _) -> {
                if (calls.size() != 2) {
                    throw new IllegalArgumentException("branch requires two successors");
                }
                yield new StructInst.Branch(condition, calls.get(0), calls.get(1));
            }
            case StructInst.Switch(final ValueId selector, _) -> {
                if (calls.isEmpty()) {
                    throw new IllegalArgumentException("switch requires at least one successor");
                }
                yield new StructInst.Switch(selector, calls);
            }
            case StructInst.Const _, StructInst.Add _, StructInst.Less _, StructInst.Return _, StructInst.Trap _ ->
                    throw new IllegalArgumentException("instruction has no successors");
        };
    }

    /**
     * Maps every argument of one call.
     *
     * @param call the call to map
     * @param mapping the value mapping
     * @return the original call when unchanged, otherwise a replacement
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
