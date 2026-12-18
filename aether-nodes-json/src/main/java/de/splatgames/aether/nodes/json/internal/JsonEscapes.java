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

package de.splatgames.aether.nodes.json.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Escapes JSON strings and bounds user-controlled text used in diagnostics.
 *
 * <p>Valid surrogate pairs are emitted unchanged. Unpaired surrogates are emitted as lower-case hexadecimal escapes so
 * UTF-8 conversion never replaces them. The capped overload stops immediately after crossing its cap, which keeps value
 * string forms bounded without scanning an arbitrarily large string.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class JsonEscapes {

    /**
     * Lower-case digits used by deterministic JSON escapes.
     */
    private static final char[] LOWER_HEX = "0123456789abcdef".toCharArray();

    /**
     * Upper-case digits used by code-point descriptions.
     */
    private static final char[] UPPER_HEX = "0123456789ABCDEF".toCharArray();

    /**
     * Prevents utility-class construction.
     */
    private JsonEscapes() {
    }

    /**
     * Appends one complete quoted JSON string.
     *
     * @param out the destination
     * @param value the UTF-16 content to escape
     * @throws NullPointerException if {@code out} or {@code value} is {@code null}
     */
    public static void appendQuoted(@NotNull final StringBuilder out, @NotNull final CharSequence value) {
        appendQuoted(out, value, Integer.MAX_VALUE);
    }

    /**
     * Appends a quoted JSON string until the destination crosses a caller-supplied cap.
     *
     * <p>The method may append one escape or surrogate pair beyond {@code cap}; it never resumes scanning after the
     * destination length exceeds the cap.
     *
     * @param out the destination
     * @param value the UTF-16 content to escape
     * @param cap the destination length after which work stops
     * @throws NullPointerException if {@code out} or {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code cap} is negative
     */
    public static void appendQuoted(@NotNull final StringBuilder out,
            @NotNull final CharSequence value,
            final int cap) {
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(value, "value");
        if (cap < 0) {
            throw new IllegalArgumentException("cap must be at least 0, but was " + cap);
        }
        out.append('"');
        int runStart = 0;
        int index = 0;
        while (index < value.length() && out.length() <= cap) {
            final char unit = value.charAt(index);
            final boolean pairedHigh = Character.isHighSurrogate(unit) && index + 1 < value.length()
                    && Character.isLowSurrogate(value.charAt(index + 1));
            final boolean needsEscape = unit == '"' || unit == '\\' || unit < 0x20
                    || Character.isLowSurrogate(unit) || Character.isHighSurrogate(unit) && !pairedHigh;
            if (!needsEscape) {
                index += pairedHigh ? 2 : 1;
                if ((long) out.length() + index - runStart > cap) {
                    out.append(value, runStart, index);
                    return;
                }
                continue;
            }
            if (runStart < index) {
                out.append(value, runStart, index);
                if (out.length() > cap) {
                    return;
                }
            }
            appendEscape(out, unit);
            index++;
            runStart = index;
        }
        if (out.length() > cap) {
            return;
        }
        if (runStart < index) {
            out.append(value, runStart, index);
        }
        if (index == value.length() && out.length() <= cap) {
            out.append('"');
        }
    }

    /**
     * Returns a quoted, bounded representation suitable for diagnostics.
     *
     * @param value the decoded name or other string
     * @return a JSON-quoted representation no longer than 64 UTF-16 units
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    public static String display(@NotNull final String value) {
        Objects.requireNonNull(value, "value");
        final StringBuilder quoted = new StringBuilder(Math.min(value.length() + 2, 68));
        appendQuoted(quoted, value, 64);
        return truncate(quoted.toString(), 64);
    }

    /**
     * Truncates text without splitting a valid UTF-16 surrogate pair.
     *
     * @param value the text to bound
     * @param max the maximum result length, at least four
     * @return {@code value} when short enough, otherwise a prefix followed by three ASCII dots
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code max} is less than four
     */
    @NotNull
    public static String truncate(@NotNull final String value, final int max) {
        Objects.requireNonNull(value, "value");
        if (max < 4) {
            throw new IllegalArgumentException("max must be at least 4, but was " + max);
        }
        if (value.length() <= max) {
            return value;
        }
        int end = max - 3;
        if (Character.isHighSurrogate(value.charAt(end - 1)) && Character.isLowSurrogate(value.charAt(end))) {
            end--;
        }
        return value.substring(0, end) + "...";
    }

    /**
     * Reports whether a code point is safe to wrap in diagnostic backticks.
     *
     * @param codePoint the code point to classify
     * @return {@code true} for visible ASCII other than the backtick
     */
    public static boolean isPrintableAscii(final int codePoint) {
        return codePoint >= 0x21 && codePoint <= 0x7e && codePoint != '`';
    }

    /**
     * Formats one Unicode code point as an upper-case {@code U+} value with at least four digits.
     *
     * @param codePoint the Unicode code point in the inclusive range {@code 0..0x10FFFF}
     * @return the deterministic diagnostic representation
     * @throws IllegalArgumentException if {@code codePoint} is outside the Unicode range
     */
    @NotNull
    public static String uPlus(final int codePoint) {
        if (!Character.isValidCodePoint(codePoint)) {
            throw new IllegalArgumentException("codePoint must be between 0 and 1114111, but was " + codePoint);
        }
        final int digits = codePoint <= 0xffff ? 4 : 5 + (codePoint > 0xfffff ? 1 : 0);
        final char[] result = new char[2 + digits];
        result[0] = 'U';
        result[1] = '+';
        int value = codePoint;
        for (int index = result.length - 1; index >= 2; index--) {
            result[index] = UPPER_HEX[value & 0xf];
            value >>>= 4;
        }
        return new String(result);
    }

    /**
     * Appends the shortest required escape for one UTF-16 unit.
     *
     * @param out the destination
     * @param unit the unit requiring an escape
     */
    private static void appendEscape(@NotNull final StringBuilder out, final char unit) {
        switch (unit) {
            case '"' -> out.append("\\\"");
            case '\\' -> out.append("\\\\");
            case '\b' -> out.append("\\b");
            case '\f' -> out.append("\\f");
            case '\n' -> out.append("\\n");
            case '\r' -> out.append("\\r");
            case '\t' -> out.append("\\t");
            default -> {
                out.append("\\u");
                out.append(LOWER_HEX[unit >>> 12]);
                out.append(LOWER_HEX[unit >>> 8 & 0xf]);
                out.append(LOWER_HEX[unit >>> 4 & 0xf]);
                out.append(LOWER_HEX[unit & 0xf]);
            }
        }
    }
}
