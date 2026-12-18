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

package de.splatgames.aether.nodes.wasm.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Converts WebAssembly names between well-formed UTF-16 strings and strict UTF-8 bytes.
 *
 * <p>The encoder rejects unpaired surrogates rather than applying the JDK convenience encoder's replacement. It is the
 * WebAssembly-local counterpart of {@code emit.internal.StrictUtf8}; the two implementations intentionally use the
 * same scalar encoding rules because a module may not depend on another module's internals. Encoding and length
 * measurement are linear in the caller-held string. Decoding is linear in the requested byte range. The utility is
 * stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class NameEncoder {

    /**
     * Upper-case hexadecimal alphabet used in contract-failure messages.
     */
    @NotNull
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    /**
     * Prevents construction of the encoding utility.
     */
    private NameEncoder() {
        throw new AssertionError("no instances");
    }

    /**
     * Finds the first UTF-16 code unit that is not part of a well-formed surrogate pair.
     *
     * @param name the character sequence to inspect
     * @return the UTF-16 index of the first unpaired surrogate, or {@code -1} when all pairs are well formed
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Contract(pure = true)
    public static int firstUnpairedSurrogate(@NotNull final CharSequence name) {
        Objects.requireNonNull(name, "name");
        for (int index = 0; index < name.length(); index++) {
            final char character = name.charAt(index);
            if (Character.isHighSurrogate(character)) {
                if (index + 1 >= name.length() || !Character.isLowSurrogate(name.charAt(index + 1))) {
                    return index;
                }
                index++;
            } else if (Character.isLowSurrogate(character)) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Measures the strict UTF-8 representation of a WebAssembly name.
     *
     * @param name the well-formed UTF-16 name
     * @return the exact encoded byte length
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} contains an unpaired surrogate
     */
    @Contract(pure = true)
    public static long encodedLength(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        long byteLength = 0;
        for (int index = 0; index < name.length(); index++) {
            final char character = name.charAt(index);
            if (character < 0x80) {
                byteLength++;
            } else if (character < 0x800) {
                byteLength += 2;
            } else if (Character.isHighSurrogate(character)) {
                if (index + 1 >= name.length() || !Character.isLowSurrogate(name.charAt(index + 1))) {
                    throw unpairedSurrogate(character, index);
                }
                byteLength += 4;
                index++;
            } else if (Character.isLowSurrogate(character)) {
                throw unpairedSurrogate(character, index);
            } else {
                byteLength += 3;
            }
        }
        return byteLength;
    }

    /**
     * Encodes a WebAssembly name as strict UTF-8 scalar values.
     *
     * <p>The result equals {@code name.getBytes(StandardCharsets.UTF_8)} for every accepted input. A new exact-size
     * array is returned, including for an empty name.
     *
     * @param name the well-formed UTF-16 name
     * @return a new exact-size byte array
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} contains an unpaired surrogate or needs more than
     *         2,147,483,639 encoded bytes
     */
    @NotNull
    public static byte[] encode(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        final long byteLength = encodedLength(name);
        if (byteLength > ByteSink.MAX_SIZE) {
            throw new IllegalArgumentException(
                    "name UTF-8 encoding would need " + byteLength + " bytes, more than " + ByteSink.MAX_SIZE);
        }
        final byte[] result = new byte[(int) byteLength];
        int output = 0;
        for (int index = 0; index < name.length(); index++) {
            final char character = name.charAt(index);
            if (character < 0x80) {
                result[output++] = (byte) character;
            } else if (character < 0x800) {
                result[output++] = (byte) (0xC0 | character >>> 6);
                result[output++] = (byte) (0x80 | (character & 0x3F));
            } else if (Character.isHighSurrogate(character)) {
                final int codePoint = Character.toCodePoint(character, name.charAt(++index));
                result[output++] = (byte) (0xF0 | codePoint >>> 18);
                result[output++] = (byte) (0x80 | (codePoint >>> 12 & 0x3F));
                result[output++] = (byte) (0x80 | (codePoint >>> 6 & 0x3F));
                result[output++] = (byte) (0x80 | (codePoint & 0x3F));
            } else {
                result[output++] = (byte) (0xE0 | character >>> 12);
                result[output++] = (byte) (0x80 | (character >>> 6 & 0x3F));
                result[output++] = (byte) (0x80 | (character & 0x3F));
            }
        }
        return result;
    }

    /**
     * Decodes a strict UTF-8 byte range as a WebAssembly name.
     *
     * <p>Malformed, overlong, surrogate or out-of-range UTF-8 returns {@code null}. A leading UTF-8 byte-order mark is
     * retained as U+FEFF, and U+0000 is accepted. A name of ASCII characters only is converted directly; any other name
     * uses a fresh decoder because charset decoders are not thread-safe.
     *
     * @param bytes the bytes containing the encoded name
     * @param offset the first byte to decode
     * @param length the number of bytes to decode
     * @return the decoded name, or {@code null} when the byte content is not strict UTF-8
     * @throws NullPointerException if {@code bytes} is {@code null}
     * @throws IndexOutOfBoundsException if the requested range is outside {@code bytes}
     */
    @Nullable
    public static String decode(@NotNull final byte @NotNull [] bytes, final int offset, final int length) {
        Objects.requireNonNull(bytes, "bytes");
        Objects.checkFromIndexSize(offset, length, bytes.length);
        if (isAscii(bytes, offset, length)) {
            return new String(bytes, offset, length, StandardCharsets.ISO_8859_1);
        }
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes, offset, length))
                    .toString();
        } catch (final CharacterCodingException _) {
            return null;
        }
    }

    /**
     * Reports whether a byte range holds ASCII characters only.
     *
     * @param bytes the bytes containing the range
     * @param offset the first byte of the range
     * @param length the number of bytes in the range
     * @return {@code true} if no byte of the range is above 127
     */
    private static boolean isAscii(@NotNull final byte @NotNull [] bytes, final int offset, final int length) {
        for (int index = offset; index < offset + length; index++) {
            if (bytes[index] < 0) {
                return false;
            }
        }
        return true;
    }

    /**
     * Creates the actionable failure for malformed UTF-16.
     *
     * @param surrogate the rejected UTF-16 code unit
     * @param index its UTF-16 index
     * @return a fresh exception containing the code unit and index
     */
    @NotNull
    private static IllegalArgumentException unpairedSurrogate(final char surrogate, final int index) {
        final char[] digits = new char[4];
        for (int digit = 0; digit < digits.length; digit++) {
            final int shift = (digits.length - digit - 1) * 4;
            digits[digit] = HEX[surrogate >>> shift & 0xF];
        }
        return new IllegalArgumentException(
                "name contains an unpaired surrogate U+" + new String(digits) + " at index " + index);
    }
}
