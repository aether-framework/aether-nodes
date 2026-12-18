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

package de.splatgames.aether.nodes.json;

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.DiagnosticException;
import de.splatgames.aether.nodes.source.SourceLimits;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.io.Serial;
import java.util.List;
import java.util.Objects;

/**
 * Converts one JSON syntax failure to the framework's diagnostic exception boundary.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=parseOrThrow :
 * try {
 *     Json.parse("[1,]");
 *     return "valid";
 * } catch (final JsonSyntaxException exception) {
 *     final JsonError error = exception.error();
 *     return error.code().id() + " at " + error.offset();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <p>The inherited eager message uses a synthetic {@code <json>} source and one-based line and code-point column. The
 * exception retains its structured {@link JsonError} and one diagnostic. Each failed
 * {@link JsonParseResult#valueOrThrow()} call creates a new ordinary stack-capturing exception. Retained state is
 * immutable and safe to read from multiple threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DiagnosticException
 */
public final class JsonSyntaxException extends DiagnosticException {

    /**
     * Serialization id for the stable exception shape.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Structured JSON failure retained beside the generic diagnostic list.
     */
    @NotNull
    @SuppressWarnings("serial")
    private final JsonError error;

    /**
     * Creates one package-owned syntax boundary from decoded source text.
     *
     * @param error the structured first error
     * @param text the exact input or decoded prefix associated with the error
     * @throws NullPointerException if {@code error} or {@code text} is {@code null}
     */
    JsonSyntaxException(@NotNull final JsonError error, @NotNull final String text) {
        this(Objects.requireNonNull(error, "error"), locate(error, Objects.requireNonNull(text, "text")));
    }

    /**
     * Enters the superclass after constructing the matching source map and diagnostics.
     *
     * @param error the structured non-null error
     * @param located the prepared source map and one-item list
     */
    private JsonSyntaxException(@NotNull final JsonError error, @NotNull final Located located) {
        super(located.diagnostics(), located.sources());
        this.error = error;
    }

    /**
     * Returns the structured JSON failure.
     *
     * @return the same immutable error on every call
     */
    @NotNull
    @Contract(pure = true)
    public JsonError error() {
        return this.error;
    }

    /**
     * Builds a one-unit source lineage with limits large enough for any Java string.
     *
     * @param error the structured failure
     * @param text the exact text retained by the parse result
     * @return the prepared immutable diagnostic batch and source map
     */
    @NotNull
    private static Located locate(@NotNull final JsonError error, @NotNull final String text) {
        final int capacity = Math.max(1, text.length());
        final SourceLimits limits = SourceLimits.defaults()
                .withMaxUnits(1)
                .withMaxUnitLength(capacity)
                .withMaxTotalLength(capacity);
        final SourceMap sources = SourceMap.create(limits);
        final SourceUnit unit = sources.addRoot(SourceText.of("<json>", text));
        final DiagnosticList diagnostics = DiagnosticList.of(List.of(error.toDiagnostic(unit)));
        return new Located(diagnostics, sources);
    }

    /**
     * Carries superclass constructor inputs built before superclass invocation.
     *
     * @param diagnostics the one-item immutable list
     * @param sources the matching one-unit source map
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Located(@NotNull DiagnosticList diagnostics, @NotNull SourceMap sources) {

        /**
         * Rejects null prepared state.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Located {
            Objects.requireNonNull(diagnostics, "diagnostics");
            Objects.requireNonNull(sources, "sources");
        }
    }
}
