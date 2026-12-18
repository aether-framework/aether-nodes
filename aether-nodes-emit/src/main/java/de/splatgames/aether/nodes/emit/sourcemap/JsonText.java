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

package de.splatgames.aether.nodes.emit.sourcemap;

import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Quotes exactly the JSON strings needed by the Source Map v3 writer.
 *
 * <p>The JSON module maintains equivalent string escaping logic. Emission retains this small copy so source-map export
 * does not introduce a dependency on that optional module. Lone UTF-16 surrogates use lower-case {@code \\u} escapes;
 * valid pairs remain raw. U+007F, U+2028, U+2029 and slash remain raw to match standard JSON stringification.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class JsonText {

    /**
     * Lower-case hexadecimal alphabet for {@code \\u} escapes.
     */
    @NotNull
    private static final String HEX = "0123456789abcdef";

    /**
     * Prevents construction of the package utility.
     */
    private JsonText() {
        throw new AssertionError("no instances");
    }

    /**
     * Appends one JSON string including surrounding quotation marks.
     *
     * @param value the UTF-16 sequence to quote
     * @param out the destination builder
     * @throws NullPointerException if either argument is {@code null}
     */
    static void quote(@NotNull final CharSequence value, @NotNull final StringBuilder out) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(out, "out");
        out.append('"');
        for (int index = 0; index < value.length(); index++) {
            final char character = value.charAt(index);
            switch (character) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (character < 0x20
                            || (Character.isHighSurrogate(character)
                            && (index + 1 == value.length() || !Character.isLowSurrogate(value.charAt(index + 1))))
                            || (Character.isLowSurrogate(character)
                            && (index == 0 || !Character.isHighSurrogate(value.charAt(index - 1))))) {
                        appendUnicode(character, out);
                    } else {
                        out.append(character);
                    }
                }
            }
        }
        out.append('"');
    }

    /**
     * Appends one lower-case four-digit UTF-16 escape.
     *
     * @param character the code unit to escape
     * @param out the destination builder
     */
    private static void appendUnicode(final char character, @NotNull final StringBuilder out) {
        out.append("\\u")
                .append(HEX.charAt((character >>> 12) & 0xF))
                .append(HEX.charAt((character >>> 8) & 0xF))
                .append(HEX.charAt((character >>> 4) & 0xF))
                .append(HEX.charAt(character & 0xF));
    }
}
