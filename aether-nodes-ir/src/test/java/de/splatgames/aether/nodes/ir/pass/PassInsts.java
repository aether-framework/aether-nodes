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

package de.splatgames.aether.nodes.ir.pass;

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
 * Adapts {@link PassInst} values to mutable CFG operations in tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PassInsts implements InstructionSet<PassInst> {

    /**
     * Shared stateless adapter.
     */
    @NotNull
    static final PassInsts INSTANCE = new PassInsts();

    /**
     * Prevents redundant stateless adapter instances.
     */
    private PassInsts() {
    }

    /**
     * Reports that no test instruction produces an SSA value.
     *
     * @param instruction instruction to inspect
     * @return zero
     */
    @Override
    public int resultCount(@NotNull final PassInst instruction) {
        return 0;
    }

    /**
     * Reports that test instructions have no ordinary operands.
     *
     * @param instruction instruction to inspect
     * @return the empty list
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<ValueId> operands(@NotNull final PassInst instruction) {
        return List.of();
    }

    /**
     * Identifies all control-transfer variants.
     *
     * @param instruction instruction to inspect
     * @return {@code true} except for {@link PassInst.Nop}
     */
    @Override
    public boolean isTerminator(@NotNull final PassInst instruction) {
        return !(instruction instanceof PassInst.Nop);
    }

    /**
     * Returns ordered successor calls for branches and jumps.
     *
     * @param instruction instruction to inspect
     * @return immutable ordered calls
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<BlockCall> successors(@NotNull final PassInst instruction) {
        return switch (instruction) {
            case PassInst.Jump(final BlockCall target) -> List.of(target);
            case PassInst.Branch(final BlockCall whenTrue, final BlockCall whenFalse) ->
                    List.of(whenTrue, whenFalse);
            case PassInst.Nop _, PassInst.Return _ -> List.of();
        };
    }

    /**
     * Maps block-call arguments, of which test CFGs normally have none.
     *
     * @param instruction instruction to rebuild
     * @param mapping value mapping
     * @return the original or rebuilt instruction
     */
    @NotNull
    @Override
    public PassInst mapValues(@NotNull final PassInst instruction,
            @NotNull final UnaryOperator<ValueId> mapping) {
        Objects.requireNonNull(instruction, "instruction");
        Objects.requireNonNull(mapping, "mapping");
        return switch (instruction) {
            case PassInst.Jump(final BlockCall target) -> new PassInst.Jump(mapCall(target, mapping));
            case PassInst.Branch(final BlockCall whenTrue, final BlockCall whenFalse) ->
                    new PassInst.Branch(mapCall(whenTrue, mapping), mapCall(whenFalse, mapping));
            case PassInst.Nop _, PassInst.Return _ -> instruction;
        };
    }

    /**
     * Rebuilds a terminator with compatible replacement calls.
     *
     * @param instruction terminator to rebuild
     * @param successors replacement calls
     * @return rebuilt terminator
     */
    @NotNull
    @Override
    public PassInst withSuccessors(@NotNull final PassInst instruction,
            @NotNull @Unmodifiable final List<BlockCall> successors) {
        final List<BlockCall> calls = List.copyOf(successors);
        return switch (instruction) {
            case PassInst.Jump _ -> {
                if (calls.size() != 1) {
                    throw new IllegalArgumentException("jump requires one successor");
                }
                yield new PassInst.Jump(calls.getFirst());
            }
            case PassInst.Branch _ -> {
                if (calls.size() != 2) {
                    throw new IllegalArgumentException("branch requires two successors");
                }
                yield new PassInst.Branch(calls.get(0), calls.get(1));
            }
            case PassInst.Nop _, PassInst.Return _ ->
                    throw new IllegalArgumentException("instruction has no successors");
        };
    }

    /**
     * Maps the arguments of one block call.
     *
     * @param call call to rebuild
     * @param mapping value mapping
     * @return original or rebuilt call
     */
    @NotNull
    private static BlockCall mapCall(@NotNull final BlockCall call,
            @NotNull final UnaryOperator<ValueId> mapping) {
        final ArrayList<ValueId> arguments = new ArrayList<>(call.arguments().size());
        for (final ValueId argument : call.arguments()) {
            arguments.add(Objects.requireNonNull(mapping.apply(argument), "mapped argument"));
        }
        return arguments.equals(call.arguments()) ? call : new BlockCall(call.target(), arguments);
    }
}
