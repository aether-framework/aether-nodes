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

package de.splatgames.aether.nodes.kit.config.internal;

import de.splatgames.aether.nodes.kit.config.value.BooleanValue;
import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import de.splatgames.aether.nodes.kit.config.value.DeferredValue;
import de.splatgames.aether.nodes.kit.config.value.FloatValue;
import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import de.splatgames.aether.nodes.kit.config.value.ListValue;
import de.splatgames.aether.nodes.kit.config.value.NullValue;
import de.splatgames.aether.nodes.kit.config.value.StringValue;
import de.splatgames.aether.nodes.kit.config.value.TableValue;
import de.splatgames.aether.nodes.kit.config.value.UnknownValue;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Produces bounded, one-line value descriptions for configuration diagnostics.
 *
 * <p>String content is quoted and escapes characters that could hide, reorder, or split diagnostic text. Container
 * descriptions inspect only their size and never walk nested content.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ValueText {

    /**
     * Maximum original UTF-16 units retained from a string.
     */
    private static final int MAX_STRING_UNITS = 40;

    /**
     * Upper-case hexadecimal digits used without locale-sensitive formatting.
     */
    @NotNull
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    /**
     * Prevents instantiation of the text helper.
     */
    private ValueText() {
    }

    /**
     * Describes one value without recursively rendering containers.
     *
     * @param value the value to describe
     * @return a deterministic one-line description
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @Contract(pure = true)
    @NotNull
    public static String describe(@NotNull final ConfigValue value) {
        Objects.requireNonNull(value, "value");
        if (value == NullValue.INSTANCE) {
            return "null";
        }
        if (value instanceof final BooleanValue booleanValue) {
            return Boolean.toString(booleanValue.value());
        }
        if (value instanceof final IntegerValue integerValue) {
            return Long.toString(integerValue.value());
        }
        if (value instanceof final FloatValue floatValue) {
            return Double.toString(floatValue.value());
        }
        if (value instanceof final StringValue stringValue) {
            return quoted(stringValue.value());
        }
        if (value instanceof final ListValue list) {
            return "a list of " + list.elements().size() + (list.elements().size() == 1 ? " element" : " elements");
        }
        if (value instanceof final TableValue table) {
            return "a table of " + table.entries().size() + (table.entries().size() == 1 ? " entry" : " entries");
        }
        if (value instanceof UnknownValue) {
            return "an unknown value";
        }
        if (value instanceof DeferredValue) {
            return "a deferred value";
        }
        return "a value of type " + value.typeName();
    }

    /**
     * Quotes and escapes a bounded prefix without cutting a surrogate pair.
     *
     * @param value the string payload
     * @return quoted one-line text
     */
    @Contract(pure = true)
    @NotNull
    private static String quoted(@NotNull final String value) {
        int end = Math.min(value.length(), MAX_STRING_UNITS);
        if (end < value.length() && end > 0
                && Character.isHighSurrogate(value.charAt(end - 1))
                && Character.isLowSurrogate(value.charAt(end))) {
            end--;
        }
        final StringBuilder result = new StringBuilder(end + 8);
        result.append('"');
        for (int index = 0; index < end; index++) {
            final char character = value.charAt(index);
            if (character == '\\' || character == '"') {
                result.append('\\').append(character);
            } else if (mustEscape(character)) {
                appendUnicodeEscape(result, character);
            } else {
                result.append(character);
            }
        }
        if (end < value.length()) {
            result.append("...");
        }
        return result.append('"').toString();
    }

    /**
     * Reports whether a UTF-16 unit could disrupt one-line diagnostic text.
     *
     * @param character the unit to classify
     * @return {@code true} for ISO controls, line separators, and bidi controls
     */
    @Contract(pure = true)
    private static boolean mustEscape(final char character) {
        return Character.isISOControl(character)
                || character == 0x061C
                || character == 0x200E
                || character == 0x200F
                || (character >= 0x2028 && character <= 0x202E)
                || (character >= 0x2066 && character <= 0x2069);
    }

    /**
     * Appends an upper-case four-digit backslash-u escape.
     *
     * @param result the destination
     * @param character the UTF-16 unit to encode
     */
    private static void appendUnicodeEscape(@NotNull final StringBuilder result, final char character) {
        result.append('\\').append('u');
        result.append(HEX[character >>> 12]);
        result.append(HEX[character >>> 8 & 0xF]);
        result.append(HEX[character >>> 4 & 0xF]);
        result.append(HEX[character & 0xF]);
    }
}
