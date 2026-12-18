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
import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.InstId;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import org.jetbrains.annotations.NotNull;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Interprets finished SSA test CFGs for differential semantic checks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SsaInterpreter {

    /**
     * Prevents construction of the static test utility.
     */
    private SsaInterpreter() {
    }

    /**
     * Evaluates one finished CFG from its entry block.
     *
     * @param cfg the structurally valid finished CFG
     * @return the value carried by the first executed return
     * @throws NullPointerException if {@code cfg} is {@code null}
     * @throws IllegalStateException if a value is unavailable, a switch has no target, or the step limit is exceeded
     */
    static long evaluate(@NotNull final Cfg<SsaInst> cfg) {
        Objects.requireNonNull(cfg, "cfg");
        final Map<ValueId, Long> values = new HashMap<>();
        BlockId block = cfg.entry();
        int steps = 0;
        while (true) {
            final List<InstId> instructions = cfg.instructions(block);
            boolean transferred = false;
            for (final InstId instructionId : instructions) {
                steps++;
                if (steps > StructuredProgram.STEP_LIMIT) {
                    throw new IllegalStateException(
                            "SSA interpreter exceeded " + StructuredProgram.STEP_LIMIT + " steps");
                }
                final SsaInst instruction = cfg.instruction(instructionId);
                switch (instruction) {
                    case SsaInst.Const(final long value) -> values.put(cfg.result(instructionId), value);
                    case SsaInst.Undef _ -> values.put(cfg.result(instructionId), 0L);
                    case SsaInst.Add(final ValueId left, final ValueId right) -> values.put(
                            cfg.result(instructionId),
                            require(values, left) + require(values, right));
                    case SsaInst.Sub(final ValueId left, final ValueId right) -> values.put(
                            cfg.result(instructionId),
                            require(values, left) - require(values, right));
                    case SsaInst.Less(final ValueId left, final ValueId right) -> values.put(
                            cfg.result(instructionId),
                            require(values, left) < require(values, right) ? 1L : 0L);
                    case SsaInst.Jump(final BlockCall target) -> {
                        bind(cfg, values, target);
                        block = target.target();
                        transferred = true;
                    }
                    case SsaInst.Branch(final ValueId condition,
                            final BlockCall whenTrue,
                            final BlockCall whenFalse) -> {
                        final BlockCall target = require(values, condition) != 0L ? whenTrue : whenFalse;
                        bind(cfg, values, target);
                        block = target.target();
                        transferred = true;
                    }
                    case SsaInst.Switch(final List<BlockCall> targets) -> {
                        if (targets.isEmpty()) {
                            throw new IllegalStateException("switch has no target");
                        }
                        final BlockCall target = targets.getFirst();
                        bind(cfg, values, target);
                        block = target.target();
                        transferred = true;
                    }
                    case SsaInst.Return(final ValueId value) -> {
                        return require(values, value);
                    }
                }
                if (transferred) {
                    break;
                }
            }
            if (!transferred) {
                throw new IllegalStateException(block + " completed without a control transfer");
            }
        }
    }

    /**
     * Binds a target block's parameters from call arguments without overwrite hazards.
     *
     * @param cfg the interpreted CFG
     * @param values the evaluated SSA values
     * @param call the selected target call
     */
    private static void bind(@NotNull final Cfg<SsaInst> cfg,
            @NotNull final Map<ValueId, Long> values,
            @NotNull final BlockCall call) {
        final List<ValueId> parameters = cfg.parameters(call.target());
        final long[] arguments = new long[call.arguments().size()];
        for (int index = 0; index < arguments.length; index++) {
            arguments[index] = require(values, call.arguments().get(index));
        }
        for (int index = 0; index < parameters.size(); index++) {
            values.put(parameters.get(index), arguments[index]);
        }
    }

    /**
     * Returns one evaluated SSA value.
     *
     * @param values the evaluated value map
     * @param value the required value id
     * @return the evaluated long
     * @throws IllegalStateException if no value is available
     */
    private static long require(@NotNull final Map<ValueId, Long> values, @NotNull final ValueId value) {
        final Long result = values.get(value);
        if (result == null) {
            throw new IllegalStateException("value was not evaluated: " + value);
        }
        return result;
    }
}
