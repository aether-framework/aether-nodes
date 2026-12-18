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
import de.splatgames.aether.nodes.emit.internal.StrictUtf8;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Fuzzes WebAssembly text strings and identifiers against an independent text-string decoder.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WatLiteralsFuzzTest {

    @FuzzTest
    @DisplayName("WebAssembly strings decode to their UTF-8 or raw bytes and identifiers have valid shapes")
    void stringDecodes(@NotNull final FuzzedDataProvider data) {
        if (data.consumeBoolean()) {
            final String value = data.consumeRemainingAsString();
            final int malformed = StrictUtf8.firstLoneSurrogate(value);
            if (malformed >= 0) {
                try {
                    WatLiterals.string(value);
                    throw new AssertionError("WebAssembly name string accepted a lone surrogate");
                } catch (final IllegalArgumentException expected) {
                    return;
                }
            }
            final byte[] expected = value.getBytes(StandardCharsets.UTF_8);
            if (!Arrays.equals(decode(WatLiterals.string(value)), expected)) {
                throw new AssertionError("WebAssembly name string bytes did not round-trip");
            }
            if (!value.isEmpty()) {
                final String identifier = WatLiterals.identifier(value);
                if (identifier.length() < 2 || identifier.charAt(0) != '$') {
                    throw new AssertionError("WebAssembly identifier has no name after its prefix");
                }
                if (identifier.charAt(1) == '"') {
                    if (!Arrays.equals(decode(identifier.substring(1)), expected)) {
                        throw new AssertionError("quoted WebAssembly identifier did not round-trip");
                    }
                } else if (!isPlainIdentifier(identifier.substring(1)) || !identifier.substring(1).equals(value)) {
                    throw new AssertionError("plain WebAssembly identifier is not a valid unchanged Tid");
                }
            }
        } else {
            final byte[] bytes = data.consumeRemainingAsBytes();
            if (!Arrays.equals(decode(WatLiterals.string(bytes)), bytes)) {
                throw new AssertionError("WebAssembly raw byte string did not round-trip");
            }
        }
    }

    /**
     * Tests the WebAssembly {@code Tidchar+} grammar independently of the production implementation.
     *
     * @param name the unprefixed identifier name
     * @return whether every character is an ASCII {@code Tidchar}
     */
    private static boolean isPlainIdentifier(@NotNull final String name) {
        if (name.isEmpty()) {
            return false;
        }
        for (int index = 0; index < name.length(); index++) {
            final char character = name.charAt(index);
            if (!((character >= '0' && character <= '9')
                    || (character >= 'A' && character <= 'Z')
                    || (character >= 'a' && character <= 'z')
                    || "!#$%&'*+-./:<=>?@\\^_`|~".indexOf(character) >= 0)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Decodes the generated subset of WebAssembly text string syntax to exact bytes.
     *
     * @param literal one complete quoted text string
     * @return the decoded byte sequence
     */
    private static byte @NotNull [] decode(@NotNull final String literal) {
        if (literal.length() < 2 || literal.charAt(0) != '"' || literal.charAt(literal.length() - 1) != '"') {
            throw new AssertionError("invalid generated WebAssembly string delimiters");
        }
        final ByteArrayOutputStream result = new ByteArrayOutputStream(literal.length());
        for (int index = 1; index < literal.length() - 1;) {
            final int codePoint = literal.codePointAt(index);
            if (codePoint != '\\') {
                appendUtf8(result, codePoint);
                index += Character.charCount(codePoint);
                continue;
            }
            final char escape = literal.charAt(index + 1);
            switch (escape) {
                case 't' -> result.write('\t');
                case 'n' -> result.write('\n');
                case 'r' -> result.write('\r');
                case '"' -> result.write('"');
                case '\'' -> result.write('\'');
                case '\\' -> result.write('\\');
                case 'u' -> {
                    if (literal.charAt(index + 2) != '{') {
                        throw new AssertionError("malformed WebAssembly Unicode escape");
                    }
                    final int closing = literal.indexOf('}', index + 3);
                    final int escapedCodePoint = Integer.parseInt(literal, index + 3, closing, 16);
                    appendUtf8(result, escapedCodePoint);
                    index = closing + 1;
                    continue;
                }
                default -> {
                    final int rawByte = Integer.parseInt(literal, index + 1, index + 3, 16);
                    result.write(rawByte);
                    index += 3;
                    continue;
                }
            }
            index += 2;
        }
        return result.toByteArray();
    }

    /**
     * Encodes one independently decoded scalar value as UTF-8.
     *
     * @param out the byte destination
     * @param codePoint the Unicode scalar value
     */
    private static void appendUtf8(@NotNull final ByteArrayOutputStream out, final int codePoint) {
        final byte[] encoded = new String(Character.toChars(codePoint)).getBytes(StandardCharsets.UTF_8);
        out.writeBytes(encoded);
    }
}
