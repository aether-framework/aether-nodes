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

import de.splatgames.aether.nodes.ir.cfg.BlockCall;
import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.InstId;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;

/**
 * Interprets the loop instruction set independently of structuring and WebAssembly emission.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FlowInterpreter {

    /**
     * Prevents construction of the test interpreter.
     */
    private FlowInterpreter() {
    }

    /**
     * Represents normal return or exhaustion of the deterministic block-entry budget.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    sealed interface Outcome permits Returned, OutOfFuel {
    }

    /**
     * Carries one returned 64-bit value.
     *
     * @param value returned value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Returned(long value) implements Outcome {
    }

    /**
     * Marks deterministic budget exhaustion.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record OutOfFuel() implements Outcome {
    }

    /**
     * Executes a verified CFG using exactly the semantics specified by {@link SsaLoop.Inst}.
     *
     * @param cfg graph to execute without mutation
     * @param arguments entry-block arguments
     * @param blockFuel maximum entered blocks
     * @return returned value or out-of-fuel outcome
     */
    @NotNull
    static Outcome run(@NotNull final Cfg<SsaLoop.Inst> cfg, @NotNull final long[] arguments,
                       final long blockFuel) {
        Objects.requireNonNull(cfg, "cfg");
        Objects.requireNonNull(arguments, "arguments");
        final long[] values = new long[cfg.valueCapacity()];
        final List<ValueId> entryParameters = cfg.parameters(cfg.entry());
        if (arguments.length != entryParameters.size()) {
            throw new AssertionError(
                    "expected " + entryParameters.size() + " arguments, received " + arguments.length);
        }
        for (int index = 0; index < arguments.length; index++) {
            values[entryParameters.get(index).index()] = arguments[index];
        }
        BlockId block = cfg.entry();
        long remaining = blockFuel;
        while (true) {
            if (remaining-- <= 0L) {
                return new OutOfFuel();
            }
            BlockCall next = null;
            for (final InstId id : cfg.instructions(block)) {
                final SsaLoop.Inst instruction = cfg.instruction(id);
                switch (instruction) {
                    case SsaLoop.Const constant -> values[cfg.result(id).index()] = constant.value();
                    case SsaLoop.Add add -> values[cfg.result(id).index()] =
                            values[add.left().index()] + values[add.right().index()];
                    case SsaLoop.Less less -> values[cfg.result(id).index()] =
                            values[less.left().index()] < values[less.right().index()] ? 1L : 0L;
                    case SsaLoop.Undef _ -> values[cfg.result(id).index()] = 0L;
                    case SsaLoop.Jump jump -> next = jump.target();
                    case SsaLoop.Branch branch -> next = values[branch.condition().index()] != 0L
                            ? branch.then() : branch.otherwise();
                    case SsaLoop.Switch branch -> {
                        final long selector = values[branch.selector().index()];
                        final int last = branch.targets().size() - 1;
                        final int selected = Long.compareUnsigned(selector, last) < 0 ? (int) selector : last;
                        next = branch.targets().get(selected);
                    }
                    case SsaLoop.Return returned -> {
                        return new Returned(values[returned.value().index()]);
                    }
                }
            }
            if (next == null) {
                throw new AssertionError("block has no control transfer: " + block);
            }
            final List<ValueId> parameters = cfg.parameters(next.target());
            if (parameters.size() != next.arguments().size()) {
                throw new AssertionError("block call arity mismatch: " + next);
            }
            final long[] transferred = new long[parameters.size()];
            for (int index = 0; index < transferred.length; index++) {
                transferred[index] = values[next.arguments().get(index).index()];
            }
            for (int index = 0; index < transferred.length; index++) {
                values[parameters.get(index).index()] = transferred[index];
            }
            block = next.target();
        }
    }
}
