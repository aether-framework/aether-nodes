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

package de.splatgames.aether.nodes.testkit.invariant;

import de.splatgames.aether.nodes.LanguageResult;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.source.SourceMap;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Couples diagnostics with the source lineage needed to validate their spans.
 *
 * <p>The value is immutable and thread-safe to the extent that its source map is not mutated. It provides the direct
 * bridge from a {@link LanguageResult} to {@link Invariants#diagnosticsWellFormed(java.util.function.Function)}.
 *
 * @param sources source lineage owning diagnostic spans
 * @param diagnostics immutable diagnostics to inspect
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Invariants#diagnosticsWellFormed(java.util.function.Function)
 */
public record DiagnosticsOutput(@NotNull SourceMap sources, @NotNull DiagnosticList diagnostics) {

    /**
     * Validates both required components.
     *
     * @throws NullPointerException if either component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public DiagnosticsOutput {
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(diagnostics, "diagnostics");
    }

    /**
     * Extracts source and diagnostic views from one completed language call.
     *
     * @param result completed language result
     * @return a new diagnostics output carrying the result's source map and diagnostics
     * @throws NullPointerException if {@code result} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static DiagnosticsOutput of(@NotNull final LanguageResult<?> result) {
        Objects.requireNonNull(result, "result");
        return new DiagnosticsOutput(result.sources(), result.diagnostics());
    }
}
