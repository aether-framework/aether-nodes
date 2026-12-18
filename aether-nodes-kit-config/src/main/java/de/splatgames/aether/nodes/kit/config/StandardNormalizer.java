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

package de.splatgames.aether.nodes.kit.config;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Locale;
import java.util.Objects;

/**
 * Provides stable identities and deterministic names for the built-in key normalizers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
enum StandardNormalizer implements KeyNormalizer {

    /**
     * Preserves every segment exactly.
     */
    EXACT,

    /**
     * Maps ASCII upper-case letters and preserves every other UTF-16 unit.
     */
    ASCII_LOWER_CASE,

    /**
     * Applies Unicode lower-casing with the root locale.
     */
    LOWER_CASE_ROOT;

    /**
     * Applies the strategy represented by this constant.
     *
     * @param segment the segment to normalize
     * @return the normalized segment, preserving the input instance when the spelling is unchanged
     * @throws NullPointerException if {@code segment} is {@code null}
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String normalize(@NotNull final String segment) {
        Objects.requireNonNull(segment, "segment");
        return switch (this) {
            case EXACT -> segment;
            case ASCII_LOWER_CASE -> asciiLowerCase(segment);
            case LOWER_CASE_ROOT -> segment.toLowerCase(Locale.ROOT);
        };
    }

    /**
     * Returns the public factory expression identifying this strategy.
     *
     * @return a stable, deterministic normalizer name
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String toString() {
        return switch (this) {
            case EXACT -> "KeyNormalizer.exact()";
            case ASCII_LOWER_CASE -> "KeyNormalizer.asciiLowerCase()";
            case LOWER_CASE_ROOT -> "KeyNormalizer.lowerCaseRoot()";
        };
    }

    /**
     * Maps ASCII upper-case letters without invoking locale-sensitive Unicode rules.
     *
     * @param segment the non-null segment
     * @return the original string when unchanged, otherwise a string with ASCII upper-case letters lowered
     */
    @Contract(pure = true)
    @NotNull
    private static String asciiLowerCase(@NotNull final String segment) {
        for (int index = 0; index < segment.length(); index++) {
            final char character = segment.charAt(index);
            if (character >= 'A' && character <= 'Z') {
                return lowerAsciiFrom(segment, index);
            }
        }
        return segment;
    }

    /**
     * Copies a segment after the first known ASCII upper-case letter and lowers the remaining ASCII letters.
     *
     * @param segment the source segment
     * @param firstUpper the index of its first ASCII upper-case letter
     * @return a newly allocated lower-cased string
     */
    @Contract(value = "_, _ -> new", pure = true)
    @NotNull
    private static String lowerAsciiFrom(@NotNull final String segment, final int firstUpper) {
        final char[] result = segment.toCharArray();
        for (int index = firstUpper; index < result.length; index++) {
            final char character = result[index];
            if (character >= 'A' && character <= 'Z') {
                result[index] = (char) (character + ('a' - 'A'));
            }
        }
        return new String(result);
    }
}
