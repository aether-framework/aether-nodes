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

package de.splatgames.aether.nodes.driver.cli;

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Holds a flat argument stream, parallel provenance values, and diagnostics from expansion.
 *
 * <p>The two lists have equal sizes and are defensively copied. Values are immutable and thread-safe.
 *
 * @param arguments expanded argument text in encounter order
 * @param origins origin parallel to each argument
 * @param diagnostics expansion diagnostics in encounter order
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ArgumentFileExpander
 */
public record ExpandedArguments(@NotNull @Unmodifiable List<String> arguments,
        @NotNull @Unmodifiable List<ValueOrigin> origins,
        @NotNull DiagnosticList diagnostics) {

    /**
     * Copies the argument and origin lists and validates their parallel shape.
     *
     * @throws NullPointerException if a component or list element is {@code null}
     * @throws IllegalArgumentException if {@code arguments} and {@code origins} have different sizes
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ExpandedArguments {
        arguments = List.copyOf(Objects.requireNonNull(arguments, "arguments"));
        origins = List.copyOf(Objects.requireNonNull(origins, "origins"));
        Objects.requireNonNull(diagnostics, "diagnostics");
        if (arguments.size() != origins.size()) {
            throw new IllegalArgumentException(
                    "expanded arguments and origins must have equal sizes: "
                            + arguments.size() + " != " + origins.size());
        }
    }

    /**
     * Wraps a caller-expanded argument stream with command-line origins and no diagnostics.
     *
     * @param arguments argument text in encounter order
     * @return immutable expanded arguments
     * @throws NullPointerException if {@code arguments} or an element is {@code null}
     */
    @NotNull
    public static ExpandedArguments of(@NotNull final List<String> arguments) {
        final List<String> copied = List.copyOf(Objects.requireNonNull(arguments, "arguments"));
        final List<ValueOrigin> origins = new ArrayList<>(copied.size());
        for (int index = 0; index < copied.size(); index++) {
            origins.add(new ValueOrigin.CommandLine(index));
        }
        return new ExpandedArguments(copied, origins, DiagnosticList.empty());
    }
}
