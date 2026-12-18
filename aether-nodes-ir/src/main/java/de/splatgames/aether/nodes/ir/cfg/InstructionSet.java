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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.function.UnaryOperator;

/**
 * Adapts a language's immutable instruction records to the generic control-flow graph.
 *
 * <p>Implementations expose result arity, value operands, terminator successors and two rebuilding operations. Methods
 * are pure functions of the instruction argument and never mutate a CFG. The framework calls {@link #resultCount},
 * {@link #isTerminator} and {@link #successors} once when installing an instruction and stores those observations.
 *
 * <h2>Value rewriting</h2>
 * {@link #mapValues} maps both ordinary operands and every block-call argument. It returns the same instruction
 * instance when no value changes; identity is how {@link Cfg#compactAliases()} avoids needless replacements. A
 * distinct but equal instance is legal and only costs replacement work. Mapping never changes result arity,
 * terminator status, successor count or successor targets.
 *
 * <p>{@link #withSuccessors} replaces a terminator's block calls with a list of the same size and target order. The
 * framework uses it when block parameters are removed. It is never called for a non-terminator.
 *
 * <h2>Example</h2>
 * A complete adapter can be implemented with a pattern switch over a sealed instruction model.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=instructionSet :
 * final InstructionSet<DemoInst> instructions = new InstructionSet<>() {
 *     @Override
 *     public int resultCount(@NotNull final DemoInst instruction) {
 *         return switch (instruction) {
 *             case DemoInst.Literal _, DemoInst.Add _ -> 1;
 *             case DemoInst.Jump _, DemoInst.Branch _, DemoInst.Return _ -> 0;
 *         };
 *     }
 *
 *     @NotNull
 *     @Unmodifiable
 *     @Override
 *     public List<ValueId> operands(@NotNull final DemoInst instruction) {
 *         return switch (instruction) {
 *             case DemoInst.Add(final ValueId left, final ValueId right) -> List.of(left, right);
 *             case DemoInst.Branch(final ValueId condition, _, _) -> List.of(condition);
 *             case DemoInst.Return(final ValueId value) -> List.of(value);
 *             case DemoInst.Literal _, DemoInst.Jump _ -> List.of();
 *         };
 *     }
 *
 *     @Override
 *     public boolean isTerminator(@NotNull final DemoInst instruction) {
 *         return instruction instanceof DemoInst.Jump
 *                 || instruction instanceof DemoInst.Branch
 *                 || instruction instanceof DemoInst.Return;
 *     }
 *
 *     @NotNull
 *     @Unmodifiable
 *     @Override
 *     public List<BlockCall> successors(@NotNull final DemoInst instruction) {
 *         return switch (instruction) {
 *             case DemoInst.Jump(final BlockCall target) -> List.of(target);
 *             case DemoInst.Branch(_, final BlockCall whenTrue, final BlockCall whenFalse) ->
 *                     List.of(whenTrue, whenFalse);
 *             case DemoInst.Literal _, DemoInst.Add _, DemoInst.Return _ -> List.of();
 *         };
 *     }
 *
 *     @NotNull
 *     @Override
 *     public DemoInst mapValues(@NotNull final DemoInst instruction,
 *             @NotNull final UnaryOperator<ValueId> mapping) {
 *         Objects.requireNonNull(instruction, "instruction");
 *         Objects.requireNonNull(mapping, "mapping");
 *         return switch (instruction) {
 *             case DemoInst.Literal _ -> instruction;
 *             case DemoInst.Add(final ValueId left, final ValueId right) -> {
 *                 final ValueId mappedLeft = Objects.requireNonNull(
 *                         mapping.apply(left),
 *                         "mapped left");
 *                 final ValueId mappedRight = Objects.requireNonNull(
 *                         mapping.apply(right),
 *                         "mapped right");
 *                 yield mappedLeft.equals(left) && mappedRight.equals(right)
 *                         ? instruction
 *                         : new DemoInst.Add(mappedLeft, mappedRight);
 *             }
 *             case DemoInst.Jump(final BlockCall target) -> {
 *                 final ArrayList<ValueId> arguments = new ArrayList<>(target.arguments().size());
 *                 boolean changed = false;
 *                 for (final ValueId argument : target.arguments()) {
 *                     final ValueId mapped = Objects.requireNonNull(
 *                             mapping.apply(argument),
 *                             "mapped argument");
 *                     arguments.add(mapped);
 *                     changed |= !mapped.equals(argument);
 *                 }
 *                 yield changed
 *                         ? new DemoInst.Jump(new BlockCall(target.target(), arguments))
 *                         : instruction;
 *             }
 *             case DemoInst.Branch(final ValueId condition,
 *                     final BlockCall whenTrue,
 *                     final BlockCall whenFalse) -> {
 *                 final ValueId mappedCondition = Objects.requireNonNull(
 *                         mapping.apply(condition),
 *                         "mapped condition");
 *                 final ArrayList<ValueId> trueArguments = new ArrayList<>(whenTrue.arguments().size());
 *                 boolean trueChanged = false;
 *                 for (final ValueId argument : whenTrue.arguments()) {
 *                     final ValueId mapped = Objects.requireNonNull(
 *                             mapping.apply(argument),
 *                             "mapped true argument");
 *                     trueArguments.add(mapped);
 *                     trueChanged |= !mapped.equals(argument);
 *                 }
 *                 final ArrayList<ValueId> falseArguments = new ArrayList<>(whenFalse.arguments().size());
 *                 boolean falseChanged = false;
 *                 for (final ValueId argument : whenFalse.arguments()) {
 *                     final ValueId mapped = Objects.requireNonNull(
 *                             mapping.apply(argument),
 *                             "mapped false argument");
 *                     falseArguments.add(mapped);
 *                     falseChanged |= !mapped.equals(argument);
 *                 }
 *                 yield mappedCondition.equals(condition) && !trueChanged && !falseChanged
 *                         ? instruction
 *                         : new DemoInst.Branch(
 *                                 mappedCondition,
 *                                 new BlockCall(whenTrue.target(), trueArguments),
 *                                 new BlockCall(whenFalse.target(), falseArguments));
 *             }
 *             case DemoInst.Return(final ValueId value) -> {
 *                 final ValueId mapped = Objects.requireNonNull(
 *                         mapping.apply(value),
 *                         "mapped return");
 *                 yield mapped.equals(value) ? instruction : new DemoInst.Return(mapped);
 *             }
 *         };
 *     }
 *
 *     @NotNull
 *     @Override
 *     public DemoInst withSuccessors(@NotNull final DemoInst instruction,
 *             @NotNull @Unmodifiable final List<BlockCall> successors) {
 *         final List<BlockCall> calls = List.copyOf(successors);
 *         return switch (instruction) {
 *             case DemoInst.Jump _ -> {
 *                 if (calls.size() != 1) {
 *                     throw new IllegalArgumentException("jump requires one successor");
 *                 }
 *                 yield new DemoInst.Jump(calls.getFirst());
 *             }
 *             case DemoInst.Branch(final ValueId condition, _, _) -> {
 *                 if (calls.size() != 2) {
 *                     throw new IllegalArgumentException("branch requires two successors");
 *                 }
 *                 yield new DemoInst.Branch(condition, calls.get(0), calls.get(1));
 *             }
 *             case DemoInst.Literal _, DemoInst.Add _, DemoInst.Return _ ->
 *                     throw new IllegalArgumentException("instruction has no successors");
 *         };
 *     }
 * };
 * return instructions.resultCount(new DemoInst.Literal(42));
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Implementations are normally stateless and thread-safe. Calls made on behalf of one CFG occur on that CFG's
 * confined thread.
 *
 * @param <I> the language-defined immutable instruction type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Cfg
 */
public interface InstructionSet<I> {

    /**
     * Returns the number of values produced by an instruction.
     *
     * @param instruction the instruction to inspect
     * @return a value in {@code [0, 255]}
     * @throws NullPointerException if {@code instruction} is {@code null}
     */
    @Range(from = 0, to = 255)
    int resultCount(@NotNull final I instruction);

    /**
     * Returns ordinary value operands in instruction order.
     *
     * <p>Block-call arguments are excluded because {@link #successors} exposes them. The result is unmodifiable and
     * contains no {@code null} element.
     *
     * @param instruction the instruction to inspect
     * @return the possibly empty ordered value operands
     * @throws NullPointerException if {@code instruction} is {@code null}
     */
    @NotNull
    @Unmodifiable
    List<ValueId> operands(@NotNull final I instruction);

    /**
     * Reports whether an instruction closes its block.
     *
     * @param instruction the instruction to inspect
     * @return {@code true} for a terminator
     * @throws NullPointerException if {@code instruction} is {@code null}
     */
    boolean isTerminator(@NotNull final I instruction);

    /**
     * Returns ordered branch calls for a terminator.
     *
     * <p>A return-like terminator and every non-terminator return an empty list. A non-empty list from a non-terminator
     * is rejected when the instruction is installed. The result is unmodifiable and contains no {@code null} element.
     *
     * @param instruction the instruction to inspect
     * @return the possibly empty ordered block calls
     * @throws NullPointerException if {@code instruction} is {@code null}
     */
    @NotNull
    @Unmodifiable
    List<BlockCall> successors(@NotNull final I instruction);

    /**
     * Rebuilds an instruction after mapping all value references.
     *
     * @param instruction the instruction to rebuild
     * @param mapping the mapping applied to ordinary operands and block-call arguments
     * @return {@code instruction} by identity when no value changes, otherwise a compatible replacement
     * @throws NullPointerException if either argument is {@code null} or the mapping returns {@code null}
     * @throws IllegalArgumentException if rebuilding cannot preserve the instruction's structural shape
     */
    @NotNull
    @ApiStatus.OverrideOnly
    I mapValues(@NotNull final I instruction,
            @NotNull final UnaryOperator<ValueId> mapping);

    /**
     * Rebuilds a terminator with replacement block calls.
     *
     * @param instruction the terminator to rebuild
     * @param successors the calls with the original size and target order
     * @return a compatible replacement terminator
     * @throws NullPointerException if either argument or a successor is {@code null}
     * @throws IllegalArgumentException if {@code instruction} is not a terminator or the calls are incompatible
     */
    @NotNull
    @ApiStatus.OverrideOnly
    I withSuccessors(@NotNull final I instruction,
            @NotNull @Unmodifiable final List<BlockCall> successors);
}
