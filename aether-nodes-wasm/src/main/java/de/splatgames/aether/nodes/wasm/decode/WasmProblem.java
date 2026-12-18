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

package de.splatgames.aether.nodes.wasm.decode;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.wasm.WasmCodes;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Describes one locationless WebAssembly decoding or validation problem at a binary byte offset.
 *
 * <p>The supplied arguments must bind the selected code's message template exactly except for {@code offset}, which is
 * derived from the record component when that placeholder exists. Arguments are copied and cannot themselves use the
 * reserved name {@code offset}. Binary offsets are module-absolute byte offsets and are carried in the rendered
 * message;
 * no source span is invented. Instances are immutable and thread-safe.
 *
 * @param code the stable WebAssembly diagnostic code
 * @param offset the non-negative module-absolute byte offset
 * @param arguments the code-specific template arguments other than {@code offset}
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DecodeResult
 */
public record WasmProblem(@NotNull WasmCodes code,
        @Range(from = 0, to = Integer.MAX_VALUE) int offset,
        @NotNull @Unmodifiable List<Arg> arguments) {

    /**
     * Copies arguments and verifies that they bind the selected template exactly.
     *
     * @throws NullPointerException if {@code code}, {@code arguments} or an argument is {@code null}
     * @throws IllegalArgumentException if {@code offset} is negative, an argument is named {@code offset}, or arguments
     *         do not bind the template exactly
     */
    @SuppressWarnings("RequireJavadocComplete")
    public WasmProblem {
        Objects.requireNonNull(code, "code");
        if (offset < 0) {
            throw new IllegalArgumentException("WebAssembly problem offset must be non-negative: " + offset);
        }
        arguments = List.copyOf(arguments);
        for (final Arg argument : arguments) {
            if (argument.name().equals("offset")) {
                throw new IllegalArgumentException("the offset argument is derived from the problem offset");
            }
        }
        bind(code, offset, arguments);
    }

    /**
     * Returns the diagnostic code's default severity.
     *
     * @return the declared severity
     */
    @NotNull
    @Contract(pure = true)
    public Severity severity() {
        return code().defaultSeverity();
    }

    /**
     * Renders the bound template as plain English text.
     *
     * @return the deterministic message with code-like arguments in backticks
     */
    @NotNull
    @Contract(pure = true)
    public String message() {
        return bound().toPlainString();
    }

    /**
     * Converts this problem to a locationless framework diagnostic.
     *
     * @return a new diagnostic with the code, severity and bound message but no labels or span
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public Diagnostic toDiagnostic() {
        return Diagnostic.builder(code(), bound()).build();
    }

    /**
     * Returns the code id and rendered message.
     *
     * @return text in the form {@code AN0750: malformed module at byte 0: ...}
     */
    @NotNull
    @Override
    public String toString() {
        return code().id() + ": " + message();
    }

    /**
     * Binds this value's immutable components.
     *
     * @return a new formatted message
     */
    @NotNull
    private Message bound() {
        return bind(code(), offset(), arguments());
    }

    /**
     * Adds the derived offset only for templates that declare it and binds all arguments.
     *
     * @param code the selected diagnostic code
     * @param offset the module-absolute byte offset
     * @param arguments the copied code-specific arguments
     * @return a new validated formatted message
     * @throws IllegalArgumentException if the argument set does not match the template
     */
    @NotNull
    private static Message bind(@NotNull final WasmCodes code, final int offset,
                                @NotNull final List<Arg> arguments) {
        if (!code.template().parameterNames().contains("offset")) {
            return code.template().bind(arguments);
        }
        final List<Arg> complete = new ArrayList<>(arguments.size() + 1);
        complete.addAll(arguments);
        complete.add(Arg.number("offset", offset));
        return code.template().bind(complete);
    }
}
