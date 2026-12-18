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

package de.splatgames.aether.nodes.emit.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Encodes Java strings as strict UTF-8 without silently replacing lone surrogates.
 *
 * <p>The JDK convenience encoder replaces malformed UTF-16. Textual backends instead need an actionable contract
 * failure so they can report that the target cannot represent the guest value. Both operations are linear in the
 * UTF-16 length. The utility is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class StrictUtf8 {

    /**
     * Largest byte-array length the JVM can allocate through these helpers.
     */
    private static final int MAX_ARRAY_LENGTH = Integer.MAX_VALUE - 8;

    /**
     * Upper-case hexadecimal alphabet used in contract-failure messages.
     */
    @NotNull
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    /**
     * Prevents construction of the internal utility.
     */
    private StrictUtf8() {
        throw new AssertionError("no instances");
    }

    /**
     * Finds the first UTF-16 code unit that is not part of a well-formed surrogate pair.
     *
     * @param value the character sequence to inspect
     * @return the UTF-16 index of the first lone surrogate, or {@code -1} when all pairs are well formed
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @Contract(pure = true)
    public static int firstLoneSurrogate(@NotNull final CharSequence value) {
        Objects.requireNonNull(value, "value");
        for (int index = 0; index < value.length(); index++) {
            final char character = value.charAt(index);
            if (Character.isHighSurrogate(character)) {
                if (index + 1 >= value.length() || !Character.isLowSurrogate(value.charAt(index + 1))) {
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
     * Encodes a well-formed UTF-16 string as its exact UTF-8 byte sequence.
     *
     * <p>The returned bytes equal {@code value.getBytes(StandardCharsets.UTF_8)} for every accepted input. Unlike that
     * convenience operation, malformed UTF-16 is rejected rather than replaced. The implementation measures once and
     * writes once into an exactly sized array.
     *
     * @param value the string to encode
     * @return a new exact-size UTF-8 byte array
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code value} contains a lone surrogate or the result would exceed
     *         2,147,483,639 bytes
     */
    @NotNull
    @Contract(pure = true)
    public static byte[] encode(@NotNull final String value) {
        Objects.requireNonNull(value, "value");
        long byteLength = 0;
        for (int index = 0; index < value.length(); index++) {
            final char character = value.charAt(index);
            if (character < 0x80) {
                byteLength++;
            } else if (character < 0x800) {
                byteLength += 2;
            } else if (Character.isHighSurrogate(character)) {
                if (index + 1 >= value.length() || !Character.isLowSurrogate(value.charAt(index + 1))) {
                    throw loneSurrogate(character, index);
                }
                byteLength += 4;
                index++;
            } else if (Character.isLowSurrogate(character)) {
                throw loneSurrogate(character, index);
            } else {
                byteLength += 3;
            }
            if (byteLength > MAX_ARRAY_LENGTH) {
                throw new IllegalArgumentException("UTF-8 encoding would need " + byteLength
                        + " bytes, more than " + MAX_ARRAY_LENGTH);
            }
        }

        final byte[] result = new byte[(int) byteLength];
        int output = 0;
        for (int index = 0; index < value.length(); index++) {
            final char character = value.charAt(index);
            if (character < 0x80) {
                result[output++] = (byte) character;
            } else if (character < 0x800) {
                result[output++] = (byte) (0xC0 | character >>> 6);
                result[output++] = (byte) (0x80 | (character & 0x3F));
            } else if (Character.isHighSurrogate(character)) {
                final int codePoint = Character.toCodePoint(character, value.charAt(++index));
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
     * Creates the actionable failure for a malformed UTF-16 code unit.
     *
     * @param surrogate the rejected UTF-16 code unit
     * @param index its UTF-16 index
     * @return a fresh contract exception containing both values
     */
    @NotNull
    private static IllegalArgumentException loneSurrogate(final char surrogate, final int index) {
        final char[] digits = new char[4];
        for (int digit = 0; digit < digits.length; digit++) {
            final int shift = (digits.length - digit - 1) * 4;
            digits[digit] = HEX[surrogate >>> shift & 0xF];
        }
        return new IllegalArgumentException(
                "value contains a lone surrogate U+" + new String(digits) + " at index " + index);
    }
}
