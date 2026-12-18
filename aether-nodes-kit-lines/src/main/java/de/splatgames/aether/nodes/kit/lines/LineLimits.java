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

package de.splatgames.aether.nodes.kit.lines;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

/**
 * Bounds the text length and physical-piece count of one logical line.
 *
 * <p>The length limit counts UTF-16 code units in the assembled logical text, including inserted joiners. The piece
 * limit counts the head and every joined physical line; skipped lines do not count. A limit violation is reported as a
 * diagnostic rather than silently truncating source text.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @param maxLogicalLineLength the maximum logical-text length in UTF-16 code units
 * @param maxPiecesPerLine the maximum number of physical pieces in one logical line
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LineLimits(@Range(from = 1, to = Integer.MAX_VALUE) int maxLogicalLineLength,
        @Range(from = 1, to = Integer.MAX_VALUE) int maxPiecesPerLine
) {

    /**
     * The default maximum logical-text length, one mebi-unit of UTF-16 text.
     */
    public static final int DEFAULT_MAX_LOGICAL_LINE_LENGTH = 1_048_576;

    /**
     * The default maximum number of physical pieces joined into one logical line.
     */
    public static final int DEFAULT_MAX_PIECES_PER_LINE = 65_536;

    /**
     * Shared immutable default limits.
     */
    @NotNull
    private static final LineLimits DEFAULTS = new LineLimits(
            DEFAULT_MAX_LOGICAL_LINE_LENGTH,
            DEFAULT_MAX_PIECES_PER_LINE);

    /**
     * Validates that both limits are positive.
     *
     * @throws IllegalArgumentException if either component is less than one
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LineLimits {
        if (maxLogicalLineLength < 1) {
            throw new IllegalArgumentException(
                    "maxLogicalLineLength must be at least 1: " + maxLogicalLineLength);
        }
        if (maxPiecesPerLine < 1) {
            throw new IllegalArgumentException("maxPiecesPerLine must be at least 1: " + maxPiecesPerLine);
        }
    }

    /**
     * Returns the shared limits used by the convenience configuration.
     *
     * @return limits of {@value #DEFAULT_MAX_LOGICAL_LINE_LENGTH} UTF-16 units and
     *         {@value #DEFAULT_MAX_PIECES_PER_LINE} pieces
     */
    @Contract(pure = true)
    @NotNull
    public static LineLimits defaults() {
        return DEFAULTS;
    }
}
