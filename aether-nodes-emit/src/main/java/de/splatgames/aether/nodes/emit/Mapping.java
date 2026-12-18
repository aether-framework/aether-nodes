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

package de.splatgames.aether.nodes.emit;

import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Associates a half-open generated-text range with one source span.
 *
 * <p>The generated endpoints count UTF-16 code units. {@link #name()} is an optional Source Map v3 symbol name; an
 * empty string is a legal name. {@link #nesting()} records how many mapped regions were open before this region opened,
 * so zero identifies an outermost region. Empty mappings remain available for queries by source span but do not claim a
 * generated offset in lookup or export operations.
 *
 * <h2>Thread safety</h2>
 * The record is immutable and thread-safe.
 *
 * @param start the inclusive generated UTF-16 offset
 * @param end the exclusive generated UTF-16 offset
 * @param span the source span associated with the generated range
 * @param name the optional source-map symbol name
 * @param nesting the number of mapped regions already open when this mapping began
 * @author Erik Pförtner
 * @since 0.1.0
 * @see OutputSourceMap
 */
public record Mapping(@Range(from = 0, to = Integer.MAX_VALUE) int start,
                      @Range(from = 0, to = Integer.MAX_VALUE) int end,
                      @NotNull Span span,
                      @Nullable String name,
                      @Range(from = 0, to = 65_535) int nesting) {

    /**
     * Validates and creates a generated mapping.
     *
     * @throws NullPointerException if {@code span} is {@code null}
     * @throws IllegalArgumentException if the generated endpoints do not satisfy {@code 0 <= start <= end}, or if
     *         {@code nesting} lies outside {@code [0, 65535]}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Mapping {
        Objects.requireNonNull(span, "span");
        if (start < 0 || end < start) {
            throw new IllegalArgumentException(
                    "invalid generated range [" + start + ", " + end + "): requires 0 <= start <= end");
        }
        if (nesting < 0 || nesting > 65_535) {
            throw new IllegalArgumentException("nesting must be between 0 and 65535: " + nesting);
        }
    }

    /**
     * Returns the number of generated UTF-16 code units covered by the mapping.
     *
     * @return {@code end - start}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int length() {
        return this.end - this.start;
    }

    /**
     * Reports whether both generated endpoints are equal.
     *
     * @return {@code true} when the mapping covers no generated offset
     */
    @Contract(pure = true)
    public boolean isEmpty() {
        return this.start == this.end;
    }
}
