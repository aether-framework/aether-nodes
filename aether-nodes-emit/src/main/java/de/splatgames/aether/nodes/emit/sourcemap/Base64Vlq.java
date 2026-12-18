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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Encodes and decodes signed 32-bit ECMA-426 Base64 VLQ values.
 *
 * <p>A successful decode packs the signed value in the high 32 bits and the index after the terminal digit in the low
 * 32 bits. {@link #value(long)} and {@link #nextIndex(long)} unpack it. Malformed input returns {@link #MALFORMED}
 * instead of throwing. The ECMA-426 negative-zero representation decodes as {@link Integer#MIN_VALUE}; encoding that
 * value produces {@code B}.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=vlqRoundTrip :
 * final StringBuilder encoded = new StringBuilder();
 * Base64Vlq.encode(-17, encoded);
 * final long decoded = Base64Vlq.decode(encoded, 0);
 * if (decoded == Base64Vlq.MALFORMED || Base64Vlq.nextIndex(decoded) != encoded.length()) {
 *     throw new IllegalStateException("encoded value did not round-trip");
 * }
 * return Base64Vlq.value(decoded);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Performance</h2>
 * Canonical values use at most seven digits. Decode accepts grammatical overlong zero continuation digits, so malformed
 * or overlong input takes time linear in the examined suffix without ever shifting a long by 64 or more bits.
 *
 * <h2>Thread safety</h2>
 * Every method is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SourceMapV3Writer
 */
public final class Base64Vlq {

    /**
     * Sentinel returned when no valid signed 32-bit value can be decoded.
     */
    public static final long MALFORMED = -1L;

    /**
     * RFC 4648 Base64 alphabet used by ECMA-426.
     */
    @NotNull
    private static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";

    /**
     * Prevents construction of the stateless codec.
     */
    private Base64Vlq() {
        throw new AssertionError("no instances");
    }

    /**
     * Appends the canonical Base64 VLQ spelling of one signed integer.
     *
     * @param value the complete Java {@code int} range
     * @param out the destination builder
     * @throws NullPointerException if {@code out} is {@code null}
     */
    public static void encode(final int value, @NotNull final StringBuilder out) {
        Objects.requireNonNull(out, "out");
        long unsigned;
        if (value == Integer.MIN_VALUE) {
            unsigned = 1L;
        } else if (value < 0) {
            unsigned = ((long) -value << 1) | 1L;
        } else {
            unsigned = (long) value << 1;
        }
        do {
            int digit = (int) (unsigned & 31L);
            unsigned >>>= 5;
            if (unsigned != 0L) {
                digit |= 32;
            }
            out.append(ALPHABET.charAt(digit));
        } while (unsigned != 0L);
    }

    /**
     * Decodes one Base64 VLQ value beginning at an index.
     *
     * <p>An index equal to the text length is valid to ask about but has no digit and returns {@link #MALFORMED}. An
     * invalid alphabet character, a missing terminal digit, unsigned overflow or signed-magnitude overflow also returns
     * the sentinel.
     *
     * @param text the encoded text, which may contain following values
     * @param index the first digit index in {@code [0, text.length()]}
     * @return packed value and next index, or {@link #MALFORMED}
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if {@code index} is negative or greater than {@code text.length()}
     */
    @Contract(pure = true)
    public static long decode(@NotNull final CharSequence text, final int index) {
        Objects.requireNonNull(text, "text");
        if (index < 0 || index > text.length()) {
            throw new IndexOutOfBoundsException("index " + index + " outside [0, " + text.length() + "]");
        }
        if (index == text.length()) {
            return MALFORMED;
        }

        long unsigned = 0L;
        int shift = 0;
        int cursor = index;
        while (cursor < text.length()) {
            final int digit = digit(text.charAt(cursor));
            if (digit < 0) {
                return MALFORMED;
            }
            final int payload = digit & 31;
            if (payload != 0) {
                if (shift >= 35) {
                    return MALFORMED;
                }
                unsigned |= (long) payload << shift;
                if (unsigned >= 0x1_0000_0000L) {
                    return MALFORMED;
                }
            }
            cursor++;
            if ((digit & 32) == 0) {
                final boolean negative = (unsigned & 1L) != 0L;
                final long magnitude = unsigned >>> 1;
                final int value;
                if (negative && magnitude == 0L) {
                    value = Integer.MIN_VALUE;
                } else if (magnitude >= 0x8000_0000L) {
                    return MALFORMED;
                } else {
                    value = negative ? -(int) magnitude : (int) magnitude;
                }
                return (long) value << 32 | (cursor & 0xFFFF_FFFFL);
            }
            if (shift < 35) {
                shift += 5;
            }
        }
        return MALFORMED;
    }

    /**
     * Unpacks the signed value from a successful decode.
     *
     * @param decoded a result from {@link #decode(CharSequence, int)}
     * @return the decoded value, or {@code -1} for {@link #MALFORMED}
     */
    @Contract(pure = true)
    public static int value(final long decoded) {
        return decoded == MALFORMED ? -1 : (int) (decoded >> 32);
    }

    /**
     * Unpacks the index after a successful decode.
     *
     * @param decoded a result from {@link #decode(CharSequence, int)}
     * @return the next input index, or {@code -1} for {@link #MALFORMED}
     */
    @Contract(pure = true)
    public static int nextIndex(final long decoded) {
        return decoded == MALFORMED ? -1 : (int) decoded;
    }

    /**
     * Converts one Base64 code unit to its six-bit digit.
     *
     * @param character the code unit to classify
     * @return a value from zero through 63, or {@code -1}
     */
    @Contract(pure = true)
    private static int digit(final char character) {
        if (character >= 'A' && character <= 'Z') {
            return character - 'A';
        }
        if (character >= 'a' && character <= 'z') {
            return character - 'a' + 26;
        }
        if (character >= '0' && character <= '9') {
            return character - '0' + 52;
        }
        if (character == '+') {
            return 62;
        }
        return character == '/' ? 63 : -1;
    }
}
