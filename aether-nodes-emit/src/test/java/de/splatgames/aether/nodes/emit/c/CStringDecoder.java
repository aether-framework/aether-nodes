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

package de.splatgames.aether.nodes.emit.c;

import org.jetbrains.annotations.NotNull;

import java.io.ByteArrayOutputStream;

/**
 * Independently decodes the deliberately narrow adjacent-string grammar produced by the C helpers.
 *
 * <p>The decoder exists only as a fuzz oracle; it accepts printable ASCII, the seven named escapes and exactly
 * three-digit octal escapes. It shares no table or production code with the emitter.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CStringDecoder {

    /**
     * Prevents construction of the test decoder.
     */
    private CStringDecoder() {
        throw new AssertionError("no instances");
    }

    /**
     * Decodes one or more quoted pieces separated by one ASCII space.
     *
     * @param literal the emitted adjacent C string literals
     * @return the represented bytes without C's terminating NUL
     * @throws AssertionError if the text is outside the expected emitter grammar
     */
    static byte @NotNull [] decode(@NotNull final String literal) {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int index = 0;
        while (index < literal.length()) {
            if (literal.charAt(index++) != '"') {
                throw new AssertionError("C string piece does not start with a quote");
            }
            boolean closed = false;
            while (index < literal.length()) {
                final char character = literal.charAt(index++);
                if (character == '"') {
                    closed = true;
                    break;
                }
                if (character != '\\') {
                    if (character < 0x20 || character > 0x7E) {
                        throw new AssertionError("C string contains non-ASCII literal content");
                    }
                    bytes.write(character);
                    continue;
                }
                if (index >= literal.length()) {
                    throw new AssertionError("C string ends after a backslash");
                }
                final char escape = literal.charAt(index++);
                switch (escape) {
                    case 't' -> bytes.write('\t');
                    case 'n' -> bytes.write('\n');
                    case 'r' -> bytes.write('\r');
                    case '"', '\'', '\\', '?' -> bytes.write(escape);
                    default -> {
                        if (escape < '0' || escape > '7' || index + 1 >= literal.length()) {
                            throw new AssertionError("C string contains an unsupported escape");
                        }
                        final char second = literal.charAt(index++);
                        final char third = literal.charAt(index++);
                        if (second < '0' || second > '7' || third < '0' || third > '7') {
                            throw new AssertionError("C string contains a short octal escape");
                        }
                        bytes.write((escape - '0') * 64 + (second - '0') * 8 + third - '0');
                    }
                }
            }
            if (!closed) {
                throw new AssertionError("C string piece has no closing quote");
            }
            if (index < literal.length()) {
                if (literal.charAt(index++) != ' ') {
                    throw new AssertionError("C string pieces are not separated by one space");
                }
            }
        }
        return bytes.toByteArray();
    }
}
