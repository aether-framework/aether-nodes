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

package de.splatgames.aether.nodes.testkit.dump;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Escapes text with the deterministic vocabulary used by syntax and parse dumps.
 *
 * <h2>Vocabulary</h2>
 * Backslash, double quote, LF, CR and tab use their short backslash forms. Unsafe controls, formatting characters and
 * unpaired UTF-16 surrogates use an upper-case four-digit {@literal \}u{XXXX} form. Valid surrogate pairs and visible
 * characters remain literal. The brace form is deliberately not a Java Unicode escape, so escaped text can be pasted
 * into a Java text block without an earlier Unicode-translation pass changing it.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=escapeInvisible :
 * final String escaped = DumpText.escape("a​b");
 * return escaped;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * Escaping is not idempotent because a second call escapes the first call's backslashes. The result contains no raw
 * control character, raw line terminator or raw unpaired surrogate. The operation runs in linear time over UTF-16 code
 * units and allocates one result string.
 *
 * <h2>Thread safety</h2>
 * All operations are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.syntax.SyntaxDump
 */
public final class DumpText {

    /**
     * Upper-case digits used by the fixed-width Unicode escape form.
     */
    @NotNull
    private static final String HEX_DIGITS = "0123456789ABCDEF";

    /**
     * Prevents construction of the text-operation container.
     */
    private DumpText() {
        throw new AssertionError("no instances");
    }

    /**
     * Escapes one character sequence without interpreting Unicode code points.
     *
     * @param text the UTF-16 text to escape
     * @return a new deterministic escaped string
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static String escape(@NotNull final CharSequence text) {
        Objects.requireNonNull(text, "text");
        final StringBuilder result = new StringBuilder(text.length());
        appendEscaped(result, text);
        return new String(result);
    }

    /**
     * Appends escaped text directly to an existing dump destination.
     *
     * <p>Literal runs are appended in ranges so visible text is not copied one code unit at a time.
     *
     * @param out the destination retaining any existing contents
     * @param text the UTF-16 text to escape
     * @throws NullPointerException if either argument is {@code null}
     */
    @Contract(mutates = "param1")
    static void appendEscaped(@NotNull final StringBuilder out, @NotNull final CharSequence text) {
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(text, "text");
        int literalStart = 0;
        for (int index = 0; index < text.length(); index++) {
            final char unit = text.charAt(index);
            if (Character.isHighSurrogate(unit) && index + 1 < text.length()
                    && Character.isLowSurrogate(text.charAt(index + 1))) {
                index++;
                continue;
            }

            final String shortEscape = switch (unit) {
                case '\\' -> "\\\\";
                case '"' -> "\\\"";
                case '\n' -> "\\n";
                case '\r' -> "\\r";
                case '\t' -> "\\t";
                default -> null;
            };
            if (shortEscape != null) {
                out.append(text, literalStart, index).append(shortEscape);
                literalStart = index + 1;
            } else if (Character.isSurrogate(unit) || requiresUnicodeEscape(unit)) {
                out.append(text, literalStart, index);
                appendUnicodeEscape(out, unit);
                literalStart = index + 1;
            }
        }
        out.append(text, literalStart, text.length());
    }

    /**
     * Reports whether one non-surrogate code unit belongs to the dump's invisible-character set.
     *
     * @param unit the UTF-16 code unit
     * @return {@code true} when the unit uses the brace escape
     */
    @Contract(pure = true)
    private static boolean requiresUnicodeEscape(final char unit) {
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
     * Appends the fixed-width upper-case brace escape for one UTF-16 code unit.
     *
     * @param out the destination
     * @param unit the code unit represented by four hexadecimal digits
     */
    @Contract(mutates = "param1")
    private static void appendUnicodeEscape(@NotNull final StringBuilder out, final char unit) {
        out.append("\\u{")
                .append(HEX_DIGITS.charAt(unit >>> 12))
                .append(HEX_DIGITS.charAt(unit >>> 8 & 0xF))
                .append(HEX_DIGITS.charAt(unit >>> 4 & 0xF))
                .append(HEX_DIGITS.charAt(unit & 0xF))
                .append('}');
    }
}
