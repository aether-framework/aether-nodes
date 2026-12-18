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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.emit.internal.StrictUtf8;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Fuzzes strict UTF-8 C strings against an independent literal decoder.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CLiteralsFuzzTest {

    @FuzzTest
    @DisplayName("C string spellings decode to strict UTF-8 without trigraph or line hazards")
    void stringDecodes(@NotNull final FuzzedDataProvider data) {
        final String value = data.consumeRemainingAsString();
        final int loneSurrogate = StrictUtf8.firstLoneSurrogate(value);
        if (loneSurrogate >= 0) {
            try {
                CLiterals.string(value);
                throw new AssertionError("a lone surrogate was accepted");
            } catch (final IllegalArgumentException expected) {
                return;
            }
        }

        final String literal = CLiterals.string(value);
        final byte[] expected = value.getBytes(StandardCharsets.UTF_8);
        final byte[] decoded = CStringDecoder.decode(literal);
        if (!Arrays.equals(decoded, expected)) {
            throw new AssertionError("C string spelling did not decode to its UTF-8 bytes");
        }
        if (literal.contains("??") || literal.indexOf('\n') >= 0 || literal.indexOf('\r') >= 0) {
            throw new AssertionError("C string spelling contains a translation-phase hazard");
        }
        if (literal.chars().anyMatch(character -> character > 0x7F)) {
            throw new AssertionError("C string spelling is not ASCII-only");
        }
        assertPieceLengths(literal);
    }

    /**
     * Verifies the raw escaped-content length of every adjacent literal piece.
     *
     * @param literal the emitted adjacent string expression
     */
    private static void assertPieceLengths(@NotNull final String literal) {
        int index = 0;
        while (index < literal.length()) {
            if (literal.charAt(index++) != '"') {
                throw new AssertionError("piece does not begin with a quote");
            }
            int length = 0;
            boolean closed = false;
            while (index < literal.length()) {
                final char character = literal.charAt(index++);
                if (character == '"') {
                    closed = true;
                    break;
                }
                length++;
                if (character == '\\') {
                    if (index >= literal.length()) {
                        throw new AssertionError("piece ends after a backslash");
                    }
                    final char escaped = literal.charAt(index++);
                    length++;
                    if (escaped >= '0' && escaped <= '7') {
                        index += 2;
                        length += 2;
                    }
                }
            }
            if (!closed || length > CLiterals.PIECE_LENGTH) {
                throw new AssertionError("piece exceeds the escaped-content limit");
            }
            if (index < literal.length()) {
                index++;
            }
        }
    }
}
