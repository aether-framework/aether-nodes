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

package de.splatgames.aether.nodes.emit.sourcemap;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.emit.EmitCodes;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Contains JSR-45 SMAP text and the number of mappings omitted during resolution.
 *
 * <p>Unresolvable source spans leave their output lines unmapped and increment the count. A non-zero count can be
 * converted into locationless warning {@code AN0702}. The record is immutable and thread-safe.
 *
 * @param smap the complete deterministic SMAP text with LF line endings
 * @param omittedMappings the number of selected mappings without a source location
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SmapWriter#writeWithReport(String, de.splatgames.aether.nodes.emit.OutputSourceMap,
 *         de.splatgames.aether.nodes.source.SourceMap, SmapOptions)
 */
public record SmapResult(@NotNull String smap,
                         @Range(from = 0, to = Integer.MAX_VALUE) int omittedMappings) {

    /**
     * Validates and creates an SMAP export result.
     *
     * @throws NullPointerException if {@code smap} is {@code null}
     * @throws IllegalArgumentException if {@code omittedMappings} is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SmapResult {
        Objects.requireNonNull(smap, "smap");
        if (omittedMappings < 0) {
            throw new IllegalArgumentException("omittedMappings must not be negative: " + omittedMappings);
        }
    }

    /**
     * Converts a non-zero omission count to locationless warning {@code AN0702}.
     *
     * <p>This mirrors {@link SourceMapV3Result#toDiagnostic(String)} so both export result types report omitted
     * mappings identically.
     *
     * @param file the generated output path shown in the warning
     * @return the warning, or {@code null} when no mapping was omitted
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public Diagnostic toDiagnostic(@NotNull final String file) {
        Objects.requireNonNull(file, "file");
        if (this.omittedMappings == 0) {
            return null;
        }
        return Diagnostic.builder(
                EmitCodes.MAPPINGS_OMITTED,
                EmitCodes.MAPPINGS_OMITTED.template().bind(
                        Arg.count("mappings", this.omittedMappings, "mapping", "mappings"),
                        Arg.path("file", file)))
                .build();
    }
}
