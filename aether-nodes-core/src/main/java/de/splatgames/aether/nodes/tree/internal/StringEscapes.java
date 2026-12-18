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

package de.splatgames.aether.nodes.tree.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Escapes string content for deterministic one-line tree and syntax dumps.
 *
 * <p>The algorithm scans UTF-16 code units. It uses short escapes for backslash, quote, line feed, carriage return and
 * tab; selected control and format units use upper-case braced hexadecimal notation. A valid surrogate pair is copied
 * literally, while each unpaired surrogate is escaped. Escaping is not idempotent because a second pass escapes the
 * backslashes introduced by the first pass. Operations are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class StringEscapes {

    /**
     * Supplies upper-case hexadecimal digits for four-unit escapes.
     */
    @NotNull
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    /**
     * Prevents instantiation of the stateless operation container.
     *
     * @throws AssertionError always
     */
    private StringEscapes() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the escaped form of text without surrounding quotes.
     *
     * @param text the UTF-16 content to escape
     * @return a newly allocated deterministic escaped string
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String escape(@NotNull final CharSequence text) {
        Objects.requireNonNull(text, "text");
        final StringBuilder result = new StringBuilder(text.length());
        appendEscaped(result, text);
        return result.toString();
    }

    /**
     * Appends escaped text without surrounding quotes.
     *
     * <p>Literal runs are appended as ranges rather than one code unit at a time.
     *
     * @param out the destination builder
     * @param text the UTF-16 content to escape
     * @throws NullPointerException if {@code out} or {@code text} is {@code null}
     */
    public static void appendEscaped(@NotNull final StringBuilder out, @NotNull final CharSequence text) {
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(text, "text");
        int literalStart = 0;
        for (int index = 0; index < text.length(); index++) {
            final char unit = text.charAt(index);
            final String shortEscape = shortEscape(unit);
            final boolean unicodeEscape = shortEscape == null && requiresUnicodeEscape(text, index, unit);
            if (shortEscape == null && !unicodeEscape) {
                continue;
            }
            if (literalStart < index) {
                out.append(text, literalStart, index);
            }
            if (shortEscape != null) {
                out.append(shortEscape);
            } else {
                appendUnicodeEscape(out, unit);
            }
            literalStart = index + 1;
        }
        if (literalStart < text.length()) {
            out.append(text, literalStart, text.length());
        }
    }

    /**
     * Appends escaped text enclosed by double quotes.
     *
     * @param out the destination builder
     * @param text the UTF-16 content to quote and escape
     * @throws NullPointerException if {@code out} or {@code text} is {@code null}
     */
    public static void appendQuoted(@NotNull final StringBuilder out, @NotNull final CharSequence text) {
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(text, "text");
        out.append('"');
        appendEscaped(out, text);
        out.append('"');
    }

    /**
     * Selects a two-character escape for common syntax-significant units.
     *
     * @param unit the current UTF-16 code unit
     * @return the short escape, or {@code null} when another rule applies
     */
    @Contract(pure = true)
    @Nullable
    private static String shortEscape(final char unit) {
        return switch (unit) {
            case '\\' -> "\\\\";
            case '"' -> "\\\"";
            case '\n' -> "\\n";
            case '\r' -> "\\r";
            case '\t' -> "\\t";
            default -> null;
        };
    }

    /**
     * Reports whether a code unit uses the four-digit escape form.
     *
     * @param text the whole input used to validate surrogate pairing
     * @param index the current code-unit index
     * @param unit the current code unit
     * @return {@code true} when the unit must not appear literally
     */
    @Contract(pure = true)
    private static boolean requiresUnicodeEscape(@NotNull final CharSequence text, final int index, final char unit) {
        if (Character.isHighSurrogate(unit)) {
            return index + 1 >= text.length() || !Character.isLowSurrogate(text.charAt(index + 1));
        }
        if (Character.isLowSurrogate(unit)) {
            return index == 0 || !Character.isHighSurrogate(text.charAt(index - 1));
        }
        return unit <= 0x0008
                || unit == 0x000B
                || unit == 0x000C
                || (unit >= 0x000E && unit <= 0x001F)
                || (unit >= 0x007F && unit <= 0x009F)
                || unit == 0x00AD
                || unit == 0x061C
                || (unit >= 0x200B && unit <= 0x200F)
                || unit == 0x2028
                || unit == 0x2029
                || (unit >= 0x202A && unit <= 0x202E)
                || (unit >= 0x2060 && unit <= 0x2064)
                || (unit >= 0x2066 && unit <= 0x2069)
                || unit == 0xFEFF;
    }

    /**
     * Writes one upper-case, zero-padded UTF-16 code-unit escape.
     *
     * @param out the destination builder
     * @param unit the unit to encode
     */
    private static void appendUnicodeEscape(@NotNull final StringBuilder out, final char unit) {
        out.append("\\u{");
        out.append(HEX[unit >>> 12 & 0xF]);
        out.append(HEX[unit >>> 8 & 0xF]);
        out.append(HEX[unit >>> 4 & 0xF]);
        out.append(HEX[unit & 0xF]);
        out.append('}');
    }

}
