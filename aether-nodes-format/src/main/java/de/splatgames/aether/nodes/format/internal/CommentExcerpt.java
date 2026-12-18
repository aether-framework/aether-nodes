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

package de.splatgames.aether.nodes.format.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Produces a bounded, one-line comment excerpt for formatter diagnostics.
 *
 * <p>The escape vocabulary is duplicated by {@code tree.internal.StringEscapes}, {@code lex.DumpEscapes} and
 * {@code parse.TokenText} in {@code aether-nodes-core}. The format module cannot reuse those package-private or
 * internal
 * implementations without crossing a module-internal boundary, so the table remains local and is pinned by the same
 * literal tests. Operations are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class CommentExcerpt {

    /**
     * Maximum number of source UTF-16 units considered before escaping.
     */
    public static final int MAX_UNITS = 40;

    /**
     * Upper-case digits used by the zero-padded UTF-16 escape form.
     */
    @NotNull
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    /**
     * Prevents instantiation of the stateless operation container.
     *
     * @throws AssertionError always
     */
    private CommentExcerpt() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns an escaped excerpt without quotes or backticks.
     *
     * <p>At most the first {@value #MAX_UNITS} UTF-16 units are considered. A cut between the halves of a valid
     * surrogate pair moves one unit earlier. When any input was cut, three literal periods follow the escaped prefix.
     * Backslash, quote, LF, CR and tab use short escapes. Other C0 controls, C1 controls, selected invisible format
     * characters and every unpaired surrogate use upper-case, four-digit {@code \\u{XXXX}} notation. Valid surrogate
     * pairs and all remaining units stay literal.
     *
     * @param text the comment text to excerpt
     * @return a newly allocated deterministic escaped excerpt
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String of(@NotNull final CharSequence text) {
        Objects.requireNonNull(text, "text");
        int end = Math.min(text.length(), MAX_UNITS);
        if (end < text.length() && end > 0
                && Character.isHighSurrogate(text.charAt(end - 1))
                && Character.isLowSurrogate(text.charAt(end))) {
            end--;
        }
        final StringBuilder result = new StringBuilder(end + 16);
        appendEscaped(result, text, end);
        if (end < text.length()) {
            result.append("...");
        }
        return result.toString();
    }

    /**
     * Appends escaped units from the bounded prefix.
     *
     * @param out the result builder
     * @param text the complete comment text
     * @param end the exclusive prefix end
     */
    private static void appendEscaped(@NotNull final StringBuilder out, @NotNull final CharSequence text,
                                      final int end) {
        int literalStart = 0;
        for (int index = 0; index < end; index++) {
            final char unit = text.charAt(index);
            final String shortEscape = shortEscape(unit);
            final boolean unicodeEscape = shortEscape == null && requiresUnicodeEscape(text, index, end, unit);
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
        if (literalStart < end) {
            out.append(text, literalStart, end);
        }
    }

    /**
     * Selects the short escape for a common syntax-significant unit.
     *
     * @param unit the current UTF-16 unit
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
     * Reports whether one unit requires the upper-case Unicode escape form.
     *
     * @param text the complete input used to inspect neighbouring surrogate units
     * @param index the current prefix index
     * @param end the exclusive prefix end
     * @param unit the current UTF-16 unit
     * @return {@code true} when the unit must not appear literally
     */
    @Contract(pure = true)
    private static boolean requiresUnicodeEscape(@NotNull final CharSequence text, final int index, final int end,
                                                 final char unit) {
        if (Character.isHighSurrogate(unit)) {
            return index + 1 >= end || !Character.isLowSurrogate(text.charAt(index + 1));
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
     * @param out the result builder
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
