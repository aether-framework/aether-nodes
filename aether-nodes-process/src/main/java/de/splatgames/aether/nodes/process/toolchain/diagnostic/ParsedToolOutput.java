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

package de.splatgames.aether.nodes.process.toolchain.diagnostic;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Holds parsed tool diagnostics and the count of output lines that could not be interpreted.
 *
 * <p>Diagnostics preserve tool order. The value is immutable and thread-safe.
 *
 * @param diagnostics parsed top-level diagnostics in tool order
 * @param unparsedLines number of non-blank output lines not accepted by the selected parser
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DiagnosticParser
 */
public record ParsedToolOutput(@NotNull @Unmodifiable List<ToolDiagnostic> diagnostics,
        @Range(from = 0, to = Integer.MAX_VALUE) int unparsedLines) {

    /**
     * Shared empty result.
     */
    @NotNull
    private static final ParsedToolOutput EMPTY = new ParsedToolOutput(List.of(), 0);

    /**
     * Snapshots diagnostics and rejects a negative unparsed-line count.
     *
     * @throws NullPointerException if {@code diagnostics} or an element is {@code null}
     * @throws IllegalArgumentException if {@code unparsedLines} is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ParsedToolOutput {
        diagnostics = List.copyOf(Objects.requireNonNull(diagnostics, "diagnostics"));
        if (unparsedLines < 0) {
            throw new IllegalArgumentException("unparsedLines must not be negative: " + unparsedLines);
        }
    }

    /**
     * Returns the shared result for empty output.
     *
     * @return an empty diagnostic list and zero unparsed lines
     */
    @NotNull
    @Contract(pure = true)
    public static ParsedToolOutput empty() {
        return EMPTY;
    }
}
