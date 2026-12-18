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

import java.util.function.Function;

/**
 * Appends the language-specific body of one instruction to a CFG dump.
 *
 * <p>The implementation writes no indentation, result assignment or line terminator; {@link CfgPrinter} supplies all
 * three. A line break appended here becomes part of the dump and is not sanitized. The supplied name function maps a
 * value through pending aliases and returns its {@link ValueId#toString()} form. Block targets are conventionally
 * rendered through {@link BlockId#toString()} so instruction bodies and block headers use the same vocabulary.
 *
 * <p>Implementations are pure with respect to the instruction and do not mutate the CFG being printed. They may be
 * stateless and thread-safe; a call itself occurs on the CFG's confined thread.
 *
 * @param <I> the language-defined immutable instruction type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CfgPrinter
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface InstructionPrinter<I> {

    /**
     * Appends one instruction body without layout owned by the CFG printer.
     *
     * @param instruction the language-defined instruction
     * @param names the alias-resolving value-name function
     * @param out the body buffer to append to
     * @throws NullPointerException if an argument is {@code null}
     */
    void print(@NotNull final I instruction,
            @NotNull final Function<ValueId, String> names,
            @NotNull final StringBuilder out);
}
