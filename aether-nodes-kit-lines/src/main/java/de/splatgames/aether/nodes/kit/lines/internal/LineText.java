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

package de.splatgames.aether.nodes.kit.lines.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Locale;
import java.util.Objects;

/**
 * Escapes bounded excerpts used by line-kit debug representations.
 *
 * <p>The helper preserves valid surrogate pairs as literal code points and escapes unpaired surrogates, controls,
 * invisible formatting characters, quotes and backslashes. It exists in an internal package so the root and shape
 * packages use one rendering vocabulary without exposing an application-facing text utility.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class LineText {

    /**
     * Prevents construction of the stateless helper.
     */
    private LineText() {
        throw new AssertionError("no instances");
    }

    /**
     * Appends an escaped UTF-16 region without splitting valid surrogate pairs.
     *
     * @param out the destination
     * @param text the source text
     * @param start the inclusive UTF-16 offset
     * @param end the exclusive UTF-16 offset
     * @throws NullPointerException if {@code out} or {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if {@code start} or {@code end} does not describe a range in {@code text}
     */
    public static void appendEscaped(@NotNull final StringBuilder out,
            @NotNull final String text,
            final int start,
            final int end
    ) {
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(text, "text");
        Objects.checkFromToIndex(start, end, text.length());

        int offset = start;
        while (offset < end) {
            final char current = text.charAt(offset);
            if (Character.isHighSurrogate(current)
                    && offset + 1 < end
                    && Character.isLowSurrogate(text.charAt(offset + 1))) {
                out.append(current).append(text.charAt(offset + 1));
                offset += 2;
                continue;
            }
            if (Character.isSurrogate(current)) {
                appendHex(out, current);
                offset++;
                continue;
            }
            switch (current) {
                case '\\' -> out.append("\\\\");
                case '"' -> out.append("\\\"");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (requiresHexEscape(current)) {
                        appendHex(out, current);
                    } else {
                        out.append(current);
                    }
                }
            }
            offset++;
        }
    }

    /**
     * Returns a quoted, escaped excerpt of at most {@code maxUnits} UTF-16 source units.
     *
     * <p>A truncation boundary between the halves of a valid surrogate pair moves left by one unit. Three dots are
     * appended inside the quotes when content is omitted.
     *
     * @param text the text to quote
     * @param maxUnits the maximum source units copied before escaping
     * @return a quoted one-line representation
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code maxUnits} is negative
     */
    @NotNull
    public static String quoted(@NotNull final String text, final int maxUnits) {
        Objects.requireNonNull(text, "text");
        if (maxUnits < 0) {
            throw new IllegalArgumentException("maxUnits must be non-negative: " + maxUnits);
        }

        int end = Math.min(text.length(), maxUnits);
        if (end > 0
                && end < text.length()
                && Character.isHighSurrogate(text.charAt(end - 1))
                && Character.isLowSurrogate(text.charAt(end))) {
            end--;
        }
        final StringBuilder result = new StringBuilder(end + 5);
        result.append('"');
        appendEscaped(result, text, 0, end);
        if (end < text.length()) {
            result.append("...");
        }
        return result.append('"').toString();
    }

    /**
     * Returns a raw, bounded excerpt for a structured diagnostic argument.
     *
     * <p>The result retains source text verbatim so diagnostic renderers receive the spelling the user wrote. At most
     * {@code maxUnits} UTF-16 source units are copied; a truncation boundary between valid-surrogate halves moves left
     * by one unit, and three dots are appended when content is omitted.
     *
     * @param text the complete source text
     * @param start the inclusive UTF-16 start offset
     * @param end the exclusive UTF-16 end offset
     * @param maxUnits the maximum source units copied before truncation
     * @return an unescaped bounded excerpt
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if {@code start} or {@code end} does not describe a range in {@code text}
     * @throws IllegalArgumentException if {@code maxUnits} is negative
     */
    @NotNull
    public static String rawExcerpt(@NotNull final String text,
            final int start,
            final int end,
            final int maxUnits
    ) {
        Objects.requireNonNull(text, "text");
        Objects.checkFromToIndex(start, end, text.length());
        if (maxUnits < 0) {
            throw new IllegalArgumentException("maxUnits must be non-negative: " + maxUnits);
        }

        final int boundedEnd = boundedEnd(text, start, end, maxUnits);
        return text.substring(start, boundedEnd) + (boundedEnd < end ? "..." : "");
    }

    /**
     * Returns an escaped, unquoted excerpt of one UTF-16 range.
     *
     * <p>At most {@code maxUnits} source units are copied before escaping. A truncation boundary between the halves of
     * a valid surrogate pair moves left by one unit, and three dots are appended when content is omitted.
     *
     * @param text the complete source text
     * @param start the inclusive UTF-16 start offset
     * @param end the exclusive UTF-16 end offset
     * @param maxUnits the maximum source units copied before escaping
     * @return an escaped one-line excerpt without surrounding quotes
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if {@code start} or {@code end} does not describe a range in {@code text}
     * @throws IllegalArgumentException if {@code maxUnits} is negative
     */
    @NotNull
    public static String excerpt(@NotNull final String text,
            final int start,
            final int end,
            final int maxUnits
    ) {
        Objects.requireNonNull(text, "text");
        Objects.checkFromToIndex(start, end, text.length());
        if (maxUnits < 0) {
            throw new IllegalArgumentException("maxUnits must be non-negative: " + maxUnits);
        }

        final int boundedEnd = boundedEnd(text, start, end, maxUnits);
        final StringBuilder result = new StringBuilder(Math.min(end - start, maxUnits) + 3);
        appendEscaped(result, text, start, boundedEnd);
        if (boundedEnd < end) {
            result.append("...");
        }
        return result.toString();
    }

    /**
     * Finds a surrogate-safe source-unit truncation boundary within a validated range.
     *
     * @param text the complete source text
     * @param start the inclusive source start
     * @param end the exclusive source end
     * @param maxUnits the maximum copied source units
     * @return the exclusive bounded end
     */
    private static int boundedEnd(@NotNull final String text,
            final int start,
            final int end,
            final int maxUnits
    ) {
        int result = start + Math.min(end - start, maxUnits);
        if (result > start
                && result < end
                && Character.isHighSurrogate(text.charAt(result - 1))
                && Character.isLowSurrogate(text.charAt(result))) {
            result--;
        }
        return result;
    }

    /**
     * Reports whether one non-surrogate BMP code point requires a visible hexadecimal escape.
     *
     * @param codePoint the BMP code point
     * @return {@code true} for controls and invisible format characters
     */
    private static boolean requiresHexEscape(final int codePoint) {
        return codePoint <= 0x001F
                || (codePoint >= 0x007F && codePoint <= 0x009F)
                || codePoint == 0x00AD
                || codePoint == 0x061C
                || (codePoint >= 0x200B && codePoint <= 0x200F)
                || (codePoint >= 0x2028 && codePoint <= 0x202E)
                || (codePoint >= 0x2060 && codePoint <= 0x2064)
                || (codePoint >= 0x2066 && codePoint <= 0x2069)
                || codePoint == 0xFEFF;
    }

    /**
     * Appends an upper-case braced Unicode escape with at least four hexadecimal digits.
     *
     * @param out the destination
     * @param codePoint the code point to escape
     */
    private static void appendHex(@NotNull final StringBuilder out, final int codePoint) {
        final String hex = Integer.toHexString(codePoint).toUpperCase(Locale.ROOT);
        out.append("\\u{");
        out.append("0".repeat(Math.max(0, 4 - hex.length())));
        out.append(hex).append('}');
    }
}
