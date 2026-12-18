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
 * Fuzzes LLVM byte-string spelling against an independent decoder and declared-length parser.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LlvmIrLiteralsFuzzTest {

    @FuzzTest
    @DisplayName("LLVM C strings decode to strict UTF-8 and declare their exact byte length")
    void cStringDecodes(@NotNull final FuzzedDataProvider data) {
        final boolean nulTerminated = data.consumeBoolean();
        final String value = data.consumeRemainingAsString();
        final int malformed = StrictUtf8.firstLoneSurrogate(value);
        if (malformed >= 0) {
            try {
                LlvmIrLiterals.cString(value, nulTerminated);
                throw new AssertionError("LLVM string accepted a lone surrogate");
            } catch (final IllegalArgumentException expected) {
                return;
            }
        }

        final byte[] expected = value.getBytes(StandardCharsets.UTF_8);
        final Decoded decoded = decode(LlvmIrLiterals.cString(value, nulTerminated));
        final int expectedLength = expected.length + (nulTerminated ? 1 : 0);
        if (decoded.declaredLength() != expectedLength || decoded.bytes().length != expectedLength) {
            throw new AssertionError("LLVM string declared a different length from its payload");
        }
        final byte[] expectedWithTerminator = Arrays.copyOf(expected, expectedLength);
        if (!Arrays.equals(decoded.bytes(), expectedWithTerminator)) {
            throw new AssertionError("LLVM string bytes did not round-trip");
        }
    }

    /**
     * Parses the fixed typed-string shape and decodes LLVM's two-digit byte escapes.
     *
     * @param literal the generated typed constant
     * @return the declared size and decoded payload
     */
    @NotNull
    private static Decoded decode(@NotNull final String literal) {
        final int typeEnd = literal.indexOf(" x i8] c\"");
        if (!literal.startsWith("[") || typeEnd < 2 || !literal.endsWith("\"")) {
            throw new AssertionError("unexpected LLVM byte-string shape");
        }
        final int declaredLength = Integer.parseInt(literal.substring(1, typeEnd));
        final int payloadStart = typeEnd + " x i8] c\"".length();
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream(declaredLength);
        for (int index = payloadStart; index < literal.length() - 1; index++) {
            final char character = literal.charAt(index);
            if (character == '\\') {
                final int value = Integer.parseInt(literal, index + 1, index + 3, 16);
                bytes.write(value);
                index += 2;
            } else {
                bytes.write(character);
            }
        }
        return new Decoded(declaredLength, bytes.toByteArray());
    }

    /**
     * Carries an independently parsed LLVM byte-string payload without exposing mutable storage.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Decoded {

        /**
         * Array length parsed from the LLVM type.
         */
        private final int declaredLength;

        /**
         * Decoded payload owned by the oracle.
         */
        private final byte @NotNull [] bytes;

        /**
         * Copies one parsed payload into the oracle value.
         *
         * @param declaredLength the array length from the type
         * @param bytes the decoded bytes
         */
        private Decoded(final int declaredLength, @NotNull final byte @NotNull [] bytes) {
            this.declaredLength = declaredLength;
            this.bytes = bytes.clone();
        }

        /**
         * Returns the array length parsed from the type.
         *
         * @return the declared element count
         */
        private int declaredLength() {
            return this.declaredLength;
        }

        /**
         * Returns a copy so oracle comparisons cannot mutate stored state.
         *
         * @return a fresh payload copy
         */
        private byte @NotNull [] bytes() {
            return this.bytes.clone();
        }
    }
}
