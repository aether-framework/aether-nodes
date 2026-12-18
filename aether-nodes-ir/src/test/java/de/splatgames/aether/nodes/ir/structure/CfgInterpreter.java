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
import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.InstId;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Interprets test CFGs with parallel block-parameter binding and deterministic fuel.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CfgInterpreter {

    /**
     * Prevents construction of the interpreter utility.
     */
    private CfgInterpreter() {
    }

    /**
     * Runs a graph until return, trap or block-entry fuel exhaustion.
     *
     * @param cfg the complete verified graph
     * @param initial initial local values; absent locals read as zero
     * @param fuel maximum entered blocks
     * @return outcome and complete block-entry trace
     * @throws IllegalArgumentException if {@code fuel} is negative
     */
    @NotNull
    static Result run(@NotNull final Cfg<StructInst> cfg,
            @NotNull final Map<ValueId, Long> initial,
            final int fuel) {
        Objects.requireNonNull(cfg, "cfg");
        final Map<ValueId, Long> values = new HashMap<>(Objects.requireNonNull(initial, "initial"));
        if (fuel < 0) {
            throw new IllegalArgumentException("fuel must not be negative: " + fuel);
        }
        int remaining = fuel;
        BlockId block = cfg.entry();
        final ArrayList<BlockId> trace = new ArrayList<>();
        while (true) {
            if (remaining == 0) {
                return new Result(Outcome.fuel(), trace);
            }
            remaining--;
            trace.add(block);
            executeActions(cfg, block, values);
            final InstId terminator = Objects.requireNonNull(cfg.terminator(block), "terminator");
            final StructInst instruction = cfg.instruction(terminator);
            final BlockCall next;
            switch (instruction) {
                case StructInst.Jump(final BlockCall target) -> next = target;
                case StructInst.Branch(final ValueId condition,
                        final BlockCall whenTrue,
                        final BlockCall whenFalse) -> next = value(values, condition) != 0L ? whenTrue : whenFalse;
                case StructInst.Switch(final ValueId selector, final List<BlockCall> targets) -> {
                    final long selected = value(values, selector);
                    final int index = selected >= 0L && selected < targets.size()
                            ? (int) selected
                            : targets.size() - 1;
                    next = targets.get(index);
                }
                case StructInst.Return(final ValueId result) -> {
                    return new Result(Outcome.returned(value(values, result)), trace);
                }
                case StructInst.Trap _ -> {
                    return new Result(Outcome.trap(), trace);
                }
                case StructInst.Const _, StructInst.Add _, StructInst.Less _ ->
                        throw new IllegalStateException("block terminator is not a control instruction");
            }
            bind(cfg, next, values);
            block = next.target();
        }
    }

    /**
     * Executes every non-terminator instruction of one block.
     *
     * @param cfg the graph containing the block
     * @param block the entered block
     * @param values mutable local values
     */
    static void executeActions(@NotNull final Cfg<StructInst> cfg,
            @NotNull final BlockId block,
            @NotNull final Map<ValueId, Long> values) {
        final InstId terminator = Objects.requireNonNull(cfg.terminator(block), "terminator");
        for (final InstId instructionId : cfg.instructions(block)) {
            if (instructionId.equals(terminator)) {
                break;
            }
            final StructInst instruction = cfg.instruction(instructionId);
            final long result = switch (instruction) {
                case StructInst.Const(final long literal) -> literal;
                case StructInst.Add(final ValueId left, final ValueId right) ->
                        value(values, left) + value(values, right);
                case StructInst.Less(final ValueId left, final ValueId right) ->
                        value(values, left) < value(values, right) ? 1L : 0L;
                case StructInst.Jump _, StructInst.Branch _, StructInst.Switch _, StructInst.Return _,
                     StructInst.Trap _ -> throw new IllegalStateException("terminator appears before block end");
            };
            final List<ValueId> results = cfg.results(instructionId);
            if (results.size() != 1) {
                throw new IllegalStateException("test action does not produce exactly one value");
            }
            values.put(results.getFirst(), result);
        }
    }

    /**
     * Reads one local with zero as the deterministic absent-value default.
     *
     * @param values local storage
     * @param value the local to read
     * @return the stored value or zero
     */
    static long value(@NotNull final Map<ValueId, Long> values,
            @NotNull final ValueId value) {
        return values.getOrDefault(value, 0L);
    }

    /**
     * Binds call arguments to target parameters simultaneously.
     *
     * @param cfg the graph defining target parameters
     * @param call the selected block call
     * @param values mutable local storage
     */
    private static void bind(@NotNull final Cfg<StructInst> cfg,
            @NotNull final BlockCall call,
            @NotNull final Map<ValueId, Long> values) {
        final long[] arguments = new long[call.arguments().size()];
        for (int index = 0; index < arguments.length; index++) {
            arguments[index] = value(values, call.arguments().get(index));
        }
        final List<ValueId> parameters = cfg.parameters(call.target());
        for (int index = 0; index < arguments.length; index++) {
            values.put(parameters.get(index), arguments[index]);
        }
    }

    /**
     * Classifies interpreter termination.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum OutcomeKind {

        /**
         * A return instruction produced a value.
         */
        RETURN,

        /**
         * A trap instruction terminated execution.
         */
        TRAP,

        /**
         * Block-entry fuel was exhausted.
         */
        FUEL
    }

    /**
     * Stores termination kind and optional returned value.
     *
     * @param kind the termination classification
     * @param value the returned value, or zero for trap and fuel
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Outcome(@NotNull OutcomeKind kind, long value) {

        /**
         * Creates a returned-value outcome.
         *
         * @param value the returned value
         * @return the outcome
         */
        @NotNull
        private static Outcome returned(final long value) {
            return new Outcome(OutcomeKind.RETURN, value);
        }

        /**
         * Creates a trap outcome.
         *
         * @return the outcome
         */
        @NotNull
        private static Outcome trap() {
            return new Outcome(OutcomeKind.TRAP, 0L);
        }

        /**
         * Creates a fuel-exhaustion outcome.
         *
         * @return the outcome
         */
        @NotNull
        private static Outcome fuel() {
            return new Outcome(OutcomeKind.FUEL, 0L);
        }
    }

    /**
     * Stores an execution outcome and immutable complete block-entry trace.
     *
     * @param outcome the terminal outcome
     * @param trace block entries in execution order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Result(@NotNull Outcome outcome,
            @NotNull @Unmodifiable List<BlockId> trace) {

        /**
         * Copies and validates both result components.
         *
         * @throws NullPointerException if either component or a trace element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Result {
            Objects.requireNonNull(outcome, "outcome");
            trace = List.copyOf(Objects.requireNonNull(trace, "trace"));
        }
    }
}
