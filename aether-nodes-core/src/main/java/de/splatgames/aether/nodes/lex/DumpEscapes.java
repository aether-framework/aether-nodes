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

package de.splatgames.aether.nodes.lex;

import org.jetbrains.annotations.NotNull;

import java.util.Locale;

/**
 * Escapes bounded token excerpts without depending on diagnostic rendering packages.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DumpEscapes {

    /**
     * Prevents construction of the stateless helper.
     */
    private DumpEscapes() {
        throw new AssertionError("no instances");
    }

    /**
     * Appends an escaped UTF-16 region, preserving valid surrogate pairs as literal code points.
     *
     * @param result the destination
     * @param text the source text
     * @param start the inclusive UTF-16 offset
     * @param end the exclusive UTF-16 offset
     */
    static void append(@NotNull final StringBuilder result, @NotNull final String text,
                       final int start, final int end) {
        int offset = start;
        while (offset < end) {
            final char current = text.charAt(offset);
            if (Character.isHighSurrogate(current) && offset + 1 < end
                    && Character.isLowSurrogate(text.charAt(offset + 1))) {
                result.append(current).append(text.charAt(offset + 1));
                offset += 2;
                continue;
            }
            if (Character.isSurrogate(current)) {
                appendHex(result, current);
                offset++;
                continue;
            }
            switch (current) {
                case '\\' -> result.append("\\\\");
                case '"' -> result.append("\\\"");
                case '\n' -> result.append("\\n");
                case '\r' -> result.append("\\r");
                case '\t' -> result.append("\\t");
                default -> {
                    if (requiresHexEscape(current)) {
                        appendHex(result, current);
                    } else {
                        result.append(current);
                    }
                }
            }
            offset++;
        }
    }

    /**
     * Reports whether one BMP code point must use the braced hexadecimal form.
     *
     * @param codePoint the non-surrogate BMP code point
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
     * @param result the destination
     * @param codePoint the code point to escape
     */
    private static void appendHex(@NotNull final StringBuilder result, final int codePoint) {
        final String hex = Integer.toHexString(codePoint).toUpperCase(Locale.ROOT);
        result.append("\\u{");
        result.append("0".repeat(Math.max(0, 4 - hex.length())));
        result.append(hex).append('}');
    }
}
