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

package de.splatgames.aether.nodes.emit.literal;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

/**
 * Fuzzes JavaScript string escaping against an independent restricted-grammar decoder.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsLiteralsFuzzTest {

    @FuzzTest
    @DisplayName("JavaScript string spellings round-trip and contain no script or line hazards")
    void stringRoundTrips(@NotNull final FuzzedDataProvider data) {
        final boolean asciiOnly = data.consumeBoolean();
        final String value = data.consumeRemainingAsString();
        final String literal = JsLiterals.string(value, asciiOnly);

        if (!decode(literal).equals(value)) {
            throw new AssertionError("JavaScript string spelling did not round-trip");
        }
        if (literal.contains("</") || literal.contains("<!--")) {
            throw new AssertionError("JavaScript string contains an HTML script hazard");
        }
        if (literal.indexOf('\n') >= 0 || literal.indexOf('\r') >= 0
                || literal.indexOf(' ') >= 0 || literal.indexOf(' ') >= 0) {
            throw new AssertionError("JavaScript string contains a raw line terminator");
        }
        if (literal.matches(".*\\\\0[0-9].*")) {
            throw new AssertionError("JavaScript string contains an ambiguous zero escape");
        }
        if (asciiOnly && !isAscii(literal)) {
            throw new AssertionError("ASCII-only JavaScript spelling contains a non-ASCII unit");
        }
    }

    /**
     * Decodes the restricted JavaScript escape vocabulary emitted by production code.
     *
     * @param literal one complete double-quoted literal
     * @return the represented UTF-16 value
     */
    @NotNull
    private static String decode(@NotNull final String literal) {
        if (literal.length() < 2 || literal.charAt(0) != '"' || literal.charAt(literal.length() - 1) != '"') {
            throw new AssertionError("invalid generated JavaScript literal delimiters");
        }
        final StringBuilder result = new StringBuilder(literal.length());
        for (int index = 1; index < literal.length() - 1; index++) {
            final char character = literal.charAt(index);
            if (character != '\\') {
                result.append(character);
                continue;
            }
            final char escape = literal.charAt(++index);
            switch (escape) {
                case 'b' -> result.append('\b');
                case 't' -> result.append('\t');
                case 'n' -> result.append('\n');
                case 'v' -> result.append('\u000B');
                case 'f' -> result.append('\f');
                case 'r' -> result.append('\r');
                case '"' -> result.append('"');
                case '\'' -> result.append('\'');
                case '/' -> result.append('/');
                case '\\' -> result.append('\\');
                case 'x' -> {
                    final int codeUnit = Integer.parseInt(literal, index + 1, index + 3, 16);
                    result.append((char) codeUnit);
                    index += 2;
                }
                case 'u' -> {
                    final int codeUnit = Integer.parseInt(literal, index + 1, index + 5, 16);
                    result.append((char) codeUnit);
                    index += 4;
                }
                default -> throw new AssertionError("unexpected JavaScript escape: " + escape);
            }
        }
        return result.toString();
    }

    /**
     * Tests that every UTF-16 unit is ASCII.
     *
     * @param text the generated text
     * @return whether every unit is below U+0080
     */
    private static boolean isAscii(@NotNull final String text) {
        for (int index = 0; index < text.length(); index++) {
            if (text.charAt(index) >= 0x80) {
                return false;
            }
        }
        return true;
    }
}
