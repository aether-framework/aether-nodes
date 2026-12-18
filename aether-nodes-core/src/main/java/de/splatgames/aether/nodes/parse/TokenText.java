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

package de.splatgames.aether.nodes.parse;

import de.splatgames.aether.nodes.kind.SyntaxKind;
import org.jetbrains.annotations.NotNull;

import java.util.Locale;
import java.util.Objects;

/**
 * Produces deterministic escaped token excerpts for event dumps and parser messages.
 *
 * <p>Valid surrogate pairs remain literal. Controls, invisible format characters and unpaired surrogates use an
 * upper-case braced hexadecimal escape with at least four digits. Excerpt limits count UTF-16 units but never split a
 * valid pair.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TokenText {

    /**
     * Maximum token-text units used by a found-token description.
     */
    private static final int DESCRIPTION_LIMIT = 32;

    /**
     * Prevents construction of the stateless text helper.
     */
    private TokenText() {
        throw new AssertionError("no instances");
    }

    /**
     * Appends a quoted escaped excerpt and places an ellipsis inside the quotes when truncated.
     *
     * @param out the destination
     * @param text the complete token or glued-token spelling
     * @param limit the non-negative maximum UTF-16 units before escaping
     * @throws NullPointerException if {@code out} or {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code limit} is negative
     */
    static void appendQuoted(@NotNull final StringBuilder out, @NotNull final String text, final int limit) {
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(text, "text");
        if (limit < 0) {
            throw new IllegalArgumentException("limit must be non-negative: " + limit);
        }
        final boolean truncated = text.length() > limit;
        int end = truncated ? limit : text.length();
        if (truncated && end > 0 && Character.isHighSurrogate(text.charAt(end - 1))
                && Character.isLowSurrogate(text.charAt(end))) {
            end--;
        }
        out.append('"');
        appendEscaped(out, text, 0, end);
        if (truncated) {
            out.append("...");
        }
        out.append('"');
    }

    /**
     * Returns the stable phrase used for a found-token message argument.
     *
     * <p>EOF, fixed-text kinds and empty spellings use {@link SyntaxKind#display()}. Other spellings are quoted and
     * escaped with a 32-unit excerpt limit.
     *
     * @param kind the observed token kind
     * @param text the token's exact spelling
     * @return a display phrase suitable for a text-typed diagnostic argument
     * @throws NullPointerException if {@code kind} or {@code text} is {@code null}
     */
    @NotNull
    static String describe(@NotNull final SyntaxKind kind, @NotNull final String text) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(text, "text");
        if (kind.isEof() || kind.fixedText() != null || text.isEmpty()) {
            return kind.display();
        }
        final StringBuilder result = new StringBuilder(Math.min(text.length(), DESCRIPTION_LIMIT) + 8);
        appendQuoted(result, text, DESCRIPTION_LIMIT);
        return '`' + result.substring(1, result.length() - 1) + '`';
    }

    /**
     * Appends one escaped UTF-16 region while preserving valid surrogate pairs.
     *
     * @param out the destination
     * @param text the complete source string
     * @param start the inclusive UTF-16 offset
     * @param end the exclusive UTF-16 offset
     */
    private static void appendEscaped(@NotNull final StringBuilder out, @NotNull final String text,
                                      final int start, final int end) {
        int offset = start;
        while (offset < end) {
            final char current = text.charAt(offset);
            if (Character.isHighSurrogate(current) && offset + 1 < end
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
     * Reports whether a non-surrogate BMP code point must use a hexadecimal escape.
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
     * Appends an upper-case braced escape with at least four digits.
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
