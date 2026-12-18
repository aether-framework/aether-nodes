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

package de.splatgames.aether.nodes.syntax.green.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Appends bounded, Java-style quoted text for concise debugger representations.
 *
 * <p>Truncation counts UTF-16 code units and never leaves the high half of a surrogate pair at the boundary. Control
 * characters are escaped without changing the underlying tree text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class TextExcerpt {

    /**
     * Stores lower-case digits used by four-unit Unicode escapes.
     */
    @NotNull
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    /**
     * Prevents construction of the formatting operation container.
     */
    private TextExcerpt() {
        throw new AssertionError("no instances");
    }

    /**
     * Appends a quoted and escaped prefix, followed by {@code ...} inside the quotes when truncated.
     *
     * @param out the destination, whose existing contents are retained
     * @param text the exact UTF-16 text to excerpt
     * @param maxUnits the maximum number of source UTF-16 units before escaping
     * @throws NullPointerException if {@code out} or {@code text} is {@code null}
     */
    public static void append(@NotNull final StringBuilder out, @NotNull final String text,
                              @Range(from = 0, to = Integer.MAX_VALUE) final int maxUnits) {
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(text, "text");
        int end = Math.min(text.length(), maxUnits);
        if (end < text.length() && end > 0 && Character.isHighSurrogate(text.charAt(end - 1))
                && Character.isLowSurrogate(text.charAt(end))) {
            end--;
        }
        out.append('"');
        for (int index = 0; index < end; index++) {
            appendEscaped(out, text.charAt(index));
        }
        if (end < text.length()) {
            out.append("...");
        }
        out.append('"');
    }

    /**
     * Appends one code unit in the compact escape vocabulary.
     *
     * @param out the destination
     * @param value the UTF-16 code unit
     */
    private static void appendEscaped(@NotNull final StringBuilder out, final char value) {
        switch (value) {
            case '\\' -> out.append("\\\\");
            case '"' -> out.append("\\\"");
            case '\n' -> out.append("\\n");
            case '\r' -> out.append("\\r");
            case '\t' -> out.append("\\t");
            case '\b' -> out.append("\\b");
            case '\f' -> out.append("\\f");
            default -> {
                if (value < 0x20 || value == 0x7F) {
                    out.append("\\u");
                    out.append(HEX[value >>> 12 & 0xF]);
                    out.append(HEX[value >>> 8 & 0xF]);
                    out.append(HEX[value >>> 4 & 0xF]);
                    out.append(HEX[value & 0xF]);
                } else {
                    out.append(value);
                }
            }
        }
    }
}
