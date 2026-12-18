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

package de.splatgames.aether.nodes.testkit.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Renders characters that can make two visually similar snapshot lines differ.
 *
 * <p>The escape vocabulary is stable and deliberately operates on UTF-16 units. Valid surrogate pairs remain readable,
 * while unpaired surrogates and formatting, separator and control units use fixed-width hexadecimal escapes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class VisibleText {

    /**
     * Upper-case hexadecimal digits used by the fixed-width escape writer.
     */
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    /**
     * Prevents utility-class instantiation.
     */
    private VisibleText() {
    }

    /**
     * Escapes invisible and syntax-significant UTF-16 units in encounter order.
     *
     * @param text the text to make visible
     * @return escaped text suitable for a one-line diagnostic
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String escape(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        final StringBuilder result = new StringBuilder(text.length());
        for (int index = 0; index < text.length(); index++) {
            final char unit = text.charAt(index);
            if (unit == '\\') {
                result.append("\\\\");
            } else if (unit == '"') {
                result.append("\\\"");
            } else if (unit == '\n') {
                result.append("\\n");
            } else if (unit == '\r') {
                result.append("\\r");
            } else if (unit == '\t') {
                result.append("\\t");
            } else if (Character.isHighSurrogate(unit) && index + 1 < text.length()
                    && Character.isLowSurrogate(text.charAt(index + 1))) {
                result.append(unit).append(text.charAt(index + 1));
                index++;
            } else if (Character.isSurrogate(unit) || isInvisibleUnit(unit)) {
                appendUnicodeEscape(result, unit);
            } else {
                result.append(unit);
            }
        }
        return result.toString();
    }

    /**
     * Tests whether a diff line needs a companion visible rendering.
     *
     * <p>Tabs, carriage returns, unpaired surrogates, control or formatting units and a trailing ordinary space are
     * invisible for this purpose. Valid surrogate pairs and ordinary internal spaces are not.
     *
     * @param line the logical line to inspect
     * @return {@code true} when visible rendering can reveal a hidden distinction
     * @throws NullPointerException if {@code line} is {@code null}
     */
    @Contract(pure = true)
    public static boolean hasInvisible(@NotNull final String line) {
        Objects.requireNonNull(line, "line");
        for (int index = 0; index < line.length(); index++) {
            final char unit = line.charAt(index);
            if (Character.isHighSurrogate(unit) && index + 1 < line.length()
                    && Character.isLowSurrogate(line.charAt(index + 1))) {
                index++;
            } else if (unit == '\t' || unit == '\r' || Character.isSurrogate(unit) || isInvisibleUnit(unit)) {
                return true;
            }
        }
        return !line.isEmpty() && line.charAt(line.length() - 1) == ' ';
    }

    /**
     * Appends one fixed-width braced Unicode escape.
     *
     * @param destination the destination builder
     * @param unit the UTF-16 unit to escape
     */
    private static void appendUnicodeEscape(@NotNull final StringBuilder destination, final char unit) {
        destination.append("\\u{");
        destination.append(HEX[(unit >>> 12) & 0x0F]);
        destination.append(HEX[(unit >>> 8) & 0x0F]);
        destination.append(HEX[(unit >>> 4) & 0x0F]);
        destination.append(HEX[unit & 0x0F]);
        destination.append('}');
    }

    /**
     * Recognizes control, separator and formatting units whose presence needs an explicit rendering.
     *
     * @param unit the UTF-16 unit to classify
     * @return {@code true} when the unit belongs to the invisible set
     */
    private static boolean isInvisibleUnit(final char unit) {
        return (unit <= 0x001F && unit != '\t' && unit != '\n' && unit != '\r')
                || (unit >= 0x007F && unit <= 0x00A0)
                || unit == 0x00AD
                || unit == 0x061C
                || unit == 0x1680
                || (unit >= 0x2000 && unit <= 0x200F)
                || (unit >= 0x2028 && unit <= 0x202F)
                || (unit >= 0x205F && unit <= 0x2064)
                || (unit >= 0x2066 && unit <= 0x2069)
                || unit == 0x3000
                || unit == 0xFEFF;
    }
}
