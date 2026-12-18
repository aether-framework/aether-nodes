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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.SplittableRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies WebAssembly LEB128 vectors, malformed forms and the independent integer grammar.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class Leb128Test {

    /**
     * Unsigned 64-bit upper bound used only by the independent reference decoder.
     */
    @NotNull
    private static final BigInteger TWO_64 = BigInteger.ONE.shiftLeft(64);

    @Test
    @DisplayName("unsigned writes match the golden vectors")
    void writesUnsignedGoldenVectors() {
        assertUnsigned(0, bytes(0x00));
        assertUnsigned(63, bytes(0x3F));
        assertUnsigned(64, bytes(0x40));
        assertUnsigned(127, bytes(0x7F));
        assertUnsigned(128, bytes(0x80, 0x01));
        assertUnsigned(255, bytes(0xFF, 0x01));
        assertUnsigned(16_383, bytes(0xFF, 0x7F));
        assertUnsigned(16_384, bytes(0x80, 0x80, 0x01));
        assertUnsigned(624_485, bytes(0xE5, 0x8E, 0x26));
        assertUnsigned(2_097_151, bytes(0xFF, 0xFF, 0x7F));
        assertUnsigned(2_097_152, bytes(0x80, 0x80, 0x80, 0x01));
        assertUnsigned(268_435_455, bytes(0xFF, 0xFF, 0xFF, 0x7F));
        assertUnsigned(268_435_456, bytes(0x80, 0x80, 0x80, 0x80, 0x01));
        assertUnsigned(Integer.MAX_VALUE, bytes(0xFF, 0xFF, 0xFF, 0xFF, 0x07));
        assertUnsigned(0xFFFF_FFFFL, bytes(0xFF, 0xFF, 0xFF, 0xFF, 0x0F));
        assertUnsigned(0x1_0000_0000L, bytes(0x80, 0x80, 0x80, 0x80, 0x10));
        assertUnsigned(Long.MAX_VALUE, bytes(0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0x7F));
        assertUnsigned(Long.MIN_VALUE, bytes(0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x01));
        assertUnsigned(-1L, bytes(0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0x01));
    }

    @Test
    @DisplayName("signed writes match the golden vectors")
    void writesSignedGoldenVectors() {
        assertSigned(0, bytes(0x00));
        assertSigned(1, bytes(0x01));
        assertSigned(-1, bytes(0x7F));
        assertSigned(63, bytes(0x3F));
        assertSigned(64, bytes(0xC0, 0x00));
        assertSigned(-64, bytes(0x40));
        assertSigned(-65, bytes(0xBF, 0x7F));
        assertSigned(127, bytes(0xFF, 0x00));
        assertSigned(-128, bytes(0x80, 0x7F));
        assertSigned(8_191, bytes(0xFF, 0x3F));
        assertSigned(-8_192, bytes(0x80, 0x40));
        assertSigned(8_192, bytes(0x80, 0xC0, 0x00));
        assertSigned(-8_193, bytes(0xFF, 0xBF, 0x7F));
        assertSigned(-123_456, bytes(0xC0, 0xBB, 0x78));
        assertSigned(Integer.MAX_VALUE, bytes(0xFF, 0xFF, 0xFF, 0xFF, 0x07));
        assertSigned(Integer.MIN_VALUE, bytes(0x80, 0x80, 0x80, 0x80, 0x78));
        assertSigned(0xFFFF_FFFFL, bytes(0xFF, 0xFF, 0xFF, 0xFF, 0x0F));
        assertSigned(-0x1_0000_0000L, bytes(0x80, 0x80, 0x80, 0x80, 0x70));
        assertSigned(Long.MAX_VALUE, bytes(0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0x00));
        assertSigned(Long.MIN_VALUE, bytes(0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x7F));
    }

    @Test
    @DisplayName("padded writes use exactly the requested valid length")
    void writesPaddedUnsignedValues() {
        final byte[] one = new byte[5];
        final byte[] zero = new byte[10];

        assertAll(
                () -> assertThat(Leb128.writeUnsignedPadded(1, 5, one, 0)).isEqualTo(5),
                () -> assertThat(one).containsExactly(bytes(0x81, 0x80, 0x80, 0x80, 0x00)),
                () -> assertThat(Leb128.writeUnsignedPadded(0, 10, zero, 0)).isEqualTo(10),
                () -> assertThat(zero).containsExactly(bytes(
                        0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x00)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Leb128.writeUnsignedPadded(128, 1, new byte[1], 0)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Leb128.writeUnsignedPadded(0, 11, new byte[11], 0)));
    }

    @Test
    @DisplayName("writers reject a short target before changing any byte")
    void rejectsShortTargetsAtomically() {
        final byte[] unsigned = bytes(0x55, 0x55);
        final byte[] signed = bytes(0x55, 0x55);
        final byte[] padded = bytes(0x55, 0x55);

        assertAll(
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> Leb128.writeUnsigned(624_485, unsigned, 0)),
                () -> assertThat(unsigned).containsExactly(0x55, 0x55),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> Leb128.writeSigned(-123_456, signed, 0)),
                () -> assertThat(signed).containsExactly(0x55, 0x55),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> Leb128.writeUnsignedPadded(1, 5, padded, 0)),
                () -> assertThat(padded).containsExactly(0x55, 0x55));
    }

    @Test
    @DisplayName("decoding distinguishes valid, padded, unused, excessive and truncated forms")
    void decodesBoundaryForms() {
        assertAll(
                () -> assertDecoded(bytes(0xFF, 0xFF, 0xFF, 0xFF, 0x0F), Leb128.Format.U32,
                        0xFFFF_FFFFL, 5, Leb128.Status.OK),
                () -> assertDecoded(bytes(0xFF, 0xFF, 0xFF, 0xFF, 0x0F), Leb128.Format.S33,
                        0xFFFF_FFFFL, 5, Leb128.Status.OK),
                () -> assertDecoded(bytes(0xFF, 0xFF, 0xFF, 0xFF, 0x0F), Leb128.Format.S32,
                        0, 5, Leb128.Status.UNUSED_BITS),
                () -> assertDecoded(bytes(0x81, 0x80, 0x80, 0x80, 0x00), Leb128.Format.U32,
                        1, 5, Leb128.Status.OK),
                () -> assertDecoded(bytes(0x81, 0x80, 0x80, 0x80, 0x10), Leb128.Format.U32,
                        0, 5, Leb128.Status.UNUSED_BITS),
                () -> assertDecoded(bytes(0x80, 0x80, 0x80, 0x80, 0x80, 0x00), Leb128.Format.U32,
                        0, 5, Leb128.Status.TOO_LONG),
                () -> assertDecoded(bytes(0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0x01),
                        Leb128.Format.U64, -1L, 10, Leb128.Status.OK),
                () -> assertDecoded(bytes(0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0x02),
                        Leb128.Format.U64, 0, 10, Leb128.Status.UNUSED_BITS),
                () -> assertDecoded(bytes(0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x00),
                        Leb128.Format.U64, 0, 10, Leb128.Status.TOO_LONG),
                () -> assertDecoded(bytes(0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x7F),
                        Leb128.Format.S64, Long.MIN_VALUE, 10, Leb128.Status.OK),
                () -> assertDecoded(bytes(0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0x00),
                        Leb128.Format.S64, Long.MAX_VALUE, 10, Leb128.Status.OK),
                () -> assertDecoded(bytes(0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x01),
                        Leb128.Format.S64, 0, 10, Leb128.Status.UNUSED_BITS),
                () -> assertDecoded(bytes(0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x40),
                        Leb128.Format.S64, 0, 10, Leb128.Status.UNUSED_BITS),
                () -> assertDecoded(bytes(0x80, 0x80, 0x80, 0x80, 0x70), Leb128.Format.S33,
                        -0x1_0000_0000L, 5, Leb128.Status.OK),
                () -> assertDecoded(bytes(0x80, 0x80, 0x80, 0x80, 0x10), Leb128.Format.S33,
                        0, 5, Leb128.Status.UNUSED_BITS),
                () -> assertDecoded(bytes(0xFF, 0xFF, 0xFF, 0xFF, 0x6F), Leb128.Format.S33,
                        0, 5, Leb128.Status.UNUSED_BITS),
                () -> assertDecoded(bytes(0x80, 0x80, 0x80, 0x80, 0x08), Leb128.Format.S32,
                        0, 5, Leb128.Status.UNUSED_BITS),
                () -> assertDecoded(bytes(0xFF, 0xFF, 0xFF, 0xFF, 0x07), Leb128.Format.S32,
                        Integer.MAX_VALUE, 5, Leb128.Status.OK),
                () -> assertDecoded(bytes(0xFF, 0xFF, 0xFF, 0xFF, 0x7F), Leb128.Format.S32,
                        -1, 5, Leb128.Status.OK),
                () -> assertDecoded(new byte[0], Leb128.Format.U32, 0, 0, Leb128.Status.TRUNCATED),
                () -> assertDecoded(bytes(0x80), Leb128.Format.U32, 0, 1, Leb128.Status.TRUNCATED),
                () -> assertDecoded(bytes(0x80, 0x80, 0x80, 0x80), Leb128.Format.U32,
                        0, 4, Leb128.Status.TRUNCATED));
    }

    @Test
    @DisplayName("decode honours non-zero offsets and an exclusive end before later bytes")
    void honoursRequestedRange() {
        final byte[] bytes = bytes(0x55, 0xE5, 0x8E, 0x26, 0x7F);

        assertAll(
                () -> assertThat(Leb128.decode(bytes, 1, 4, Leb128.Format.U32))
                        .isEqualTo(new Leb128.Decoded(624_485, 3, Leb128.Status.OK)),
                () -> assertThat(Leb128.decode(bytes, 1, 3, Leb128.Format.U32))
                        .isEqualTo(new Leb128.Decoded(0, 2, Leb128.Status.TRUNCATED)));
    }

    @Test
    @DisplayName("decode rejects invalid array ranges as API misuse")
    void rejectsInvalidRanges() {
        final byte[] bytes = new byte[2];

        assertAll(
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> Leb128.decode(bytes, 2, 1, Leb128.Format.U32)),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> Leb128.decode(bytes, 0, 3, Leb128.Format.U32)),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> Leb128.decode(bytes, -1, 1, Leb128.Format.U32)));
    }

    @Test
    @DisplayName("LEB128 operations reject null references as API misuse")
    @SuppressWarnings("NullAway")
    void rejectsNullReferences() {
        final byte[] target = new byte[10];

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Leb128.writeUnsigned(0, null, 0))
                        .withMessage("target"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Leb128.writeSigned(0, null, 0))
                        .withMessage("target"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Leb128.writeUnsignedPadded(0, 1, null, 0))
                        .withMessage("target"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Leb128.decode(null, 0, 0, Leb128.Format.U32))
                        .withMessage("bytes"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Leb128.decode(target, 0, 0, null))
                        .withMessage("format"));
    }

    @Test
    @DisplayName("decoded metadata rejects impossible lengths and an absent status")
    @SuppressWarnings("NullAway")
    void validatesDecodedMetadata() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Leb128.Decoded(0, -1, Leb128.Status.OK)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Leb128.Decoded(0, 11, Leb128.Status.OK)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Leb128.Decoded(0, 0, null))
                        .withMessage("status"));
    }

    @Test
    @DisplayName("decoded metadata hashes status by its declaration ordinal")
    void hashesStatusDeterministically() {
        final Leb128.Decoded decoded = new Leb128.Decoded(1, 1, Leb128.Status.OK);

        assertThat(decoded.hashCode()).isEqualTo(992);
    }

    @Test
    @DisplayName("decode matches the independent arbitrary-precision grammar")
    void decodesLikeTheSpecGrammar() {
        for (final Leb128.Format format : Leb128.Format.values()) {
            for (int first = 0; first <= 0xFF; first++) {
                assertMatchesReference(bytes(first), format);
            }
            for (int pair = 0; pair <= 0xFFFF; pair++) {
                assertMatchesReference(bytes(pair >>> 8, pair), format);
            }
        }

        final SplittableRandom random = new SplittableRandom(0x5EED_1EB1L);
        final Leb128.Format[] formats = Leb128.Format.values();
        for (int sample = 0; sample < 200_000; sample++) {
            final byte[] input = new byte[random.nextInt(12)];
            random.nextBytes(input);
            assertMatchesReference(input, formats[sample % formats.length]);
        }
    }

    @Test
    @DisplayName("minimal encodings round trip every format across seeded values")
    void encodesMinimallyAndDecodesBack() {
        final long[] boundaries = {
                127L, 128L, -127L, -128L,
                16_383L, 16_384L, -16_383L, -16_384L,
                2_097_151L, 2_097_152L, -2_097_151L, -2_097_152L,
                268_435_455L, 268_435_456L, -268_435_455L, -268_435_456L,
                34_359_738_367L, 34_359_738_368L, -34_359_738_367L, -34_359_738_368L,
                4_398_046_511_103L, 4_398_046_511_104L, -4_398_046_511_103L, -4_398_046_511_104L,
                562_949_953_421_311L, 562_949_953_421_312L,
                -562_949_953_421_311L, -562_949_953_421_312L,
                72_057_594_037_927_935L, 72_057_594_037_927_936L,
                -72_057_594_037_927_935L, -72_057_594_037_927_936L,
                Long.MAX_VALUE, -Long.MAX_VALUE, Long.MIN_VALUE
        };
        final SplittableRandom random = new SplittableRandom(0x1285_5EEDL);
        for (final Leb128.Format format : Leb128.Format.values()) {
            for (final long boundary : boundaries) {
                if (format.contains(boundary)) {
                    assertMinimalRoundTrip(format, boundary);
                }
            }
            for (int sample = 0; sample < 200_000; sample++) {
                assertMinimalRoundTrip(format, randomValue(random, format));
            }
        }
    }

    @Test
    @DisplayName("formats expose exact widths, byte bounds and value ranges")
    void exposesFormatContracts() {
        assertAll(
                () -> assertThat(Leb128.Format.U32.bits()).isEqualTo(32),
                () -> assertThat(Leb128.Format.U64.bits()).isEqualTo(64),
                () -> assertThat(Leb128.Format.S32.bits()).isEqualTo(32),
                () -> assertThat(Leb128.Format.S33.bits()).isEqualTo(33),
                () -> assertThat(Leb128.Format.S64.bits()).isEqualTo(64),
                () -> assertThat(Leb128.Format.U32.signed()).isFalse(),
                () -> assertThat(Leb128.Format.U64.signed()).isFalse(),
                () -> assertThat(Leb128.Format.S32.signed()).isTrue(),
                () -> assertThat(Leb128.Format.S33.signed()).isTrue(),
                () -> assertThat(Leb128.Format.S64.signed()).isTrue(),
                () -> assertThat(Leb128.Format.U32.maxBytes()).isEqualTo(5),
                () -> assertThat(Leb128.Format.U64.maxBytes()).isEqualTo(10),
                () -> assertThat(Leb128.Format.S32.maxBytes()).isEqualTo(5),
                () -> assertThat(Leb128.Format.S33.maxBytes()).isEqualTo(5),
                () -> assertThat(Leb128.Format.S64.maxBytes()).isEqualTo(10),
                () -> assertThat(Leb128.Format.U32.contains(0)).isTrue(),
                () -> assertThat(Leb128.Format.U32.contains(0xFFFF_FFFFL)).isTrue(),
                () -> assertThat(Leb128.Format.U32.contains(-1)).isFalse(),
                () -> assertThat(Leb128.Format.U32.contains(0x1_0000_0000L)).isFalse(),
                () -> assertThat(Leb128.Format.U64.contains(-1)).isTrue(),
                () -> assertThat(Leb128.Format.S32.contains(Integer.MIN_VALUE)).isTrue(),
                () -> assertThat(Leb128.Format.S32.contains(Integer.MAX_VALUE)).isTrue(),
                () -> assertThat(Leb128.Format.S32.contains((long) Integer.MIN_VALUE - 1)).isFalse(),
                () -> assertThat(Leb128.Format.S32.contains((long) Integer.MAX_VALUE + 1)).isFalse(),
                () -> assertThat(Leb128.Format.S33.contains(-0x1_0000_0000L)).isTrue(),
                () -> assertThat(Leb128.Format.S33.contains(0xFFFF_FFFFL)).isTrue(),
                () -> assertThat(Leb128.Format.S33.contains(-0x1_0000_0001L)).isFalse(),
                () -> assertThat(Leb128.Format.S33.contains(0x1_0000_0000L)).isFalse(),
                () -> assertThat(Leb128.Format.S64.contains(Long.MIN_VALUE)).isTrue(),
                () -> assertThat(Leb128.Format.S64.contains(Long.MAX_VALUE)).isTrue());
    }

    /**
     * Asserts one unsigned golden write and its reported length.
     *
     * @param value the value to encode
     * @param expected the literal expected bytes
     */
    private static void assertUnsigned(final long value, @NotNull final byte[] expected) {
        final byte[] actual = new byte[expected.length];
        final int length = Leb128.writeUnsigned(value, actual, 0);
        assertAll(
                () -> assertThat(length).isEqualTo(expected.length),
                () -> assertThat(Leb128.unsignedLength(value)).isEqualTo(expected.length),
                () -> assertThat(actual).containsExactly(expected));
    }

    /**
     * Asserts one signed golden write and its reported length.
     *
     * @param value the value to encode
     * @param expected the literal expected bytes
     */
    private static void assertSigned(final long value, @NotNull final byte[] expected) {
        final byte[] actual = new byte[expected.length];
        final int length = Leb128.writeSigned(value, actual, 0);
        assertAll(
                () -> assertThat(length).isEqualTo(expected.length),
                () -> assertThat(Leb128.signedLength(value)).isEqualTo(expected.length),
                () -> assertThat(actual).containsExactly(expected));
    }

    /**
     * Asserts one literal decoding outcome.
     *
     * @param bytes the encoded field
     * @param format the expected format
     * @param value the literal expected value
     * @param length the literal expected length
     * @param status the literal expected status
     */
    private static void assertDecoded(@NotNull final byte[] bytes, @NotNull final Leb128.Format format,
                                      final long value, final int length, @NotNull final Leb128.Status status) {
        assertThat(Leb128.decode(bytes, 0, bytes.length, format))
                .isEqualTo(new Leb128.Decoded(value, length, status));
    }

    /**
     * Compares production decoding with an arbitrary-precision transcription of the integer grammar.
     *
     * @param bytes the complete candidate field
     * @param format the selected format
     */
    private static void assertMatchesReference(@NotNull final byte[] bytes, @NotNull final Leb128.Format format) {
        final Leb128.Decoded actual = Leb128.decode(bytes, 0, bytes.length, format);
        final Leb128.Decoded expected = referenceDecode(bytes, format);
        if (!actual.equals(expected)) {
            throw new AssertionError("decode mismatch for " + format + ' ' + Arrays.toString(bytes)
                    + ": expected " + expected + " but was " + actual);
        }
    }

    /**
     * Decodes with arbitrary-precision arithmetic and range checks instead of machine shifts.
     *
     * @param bytes the complete candidate field
     * @param format the selected format
     * @return the independent decoding outcome
     */
    @NotNull
    private static Leb128.Decoded referenceDecode(@NotNull final byte[] bytes,
                                                   @NotNull final Leb128.Format format) {
        BigInteger magnitude = BigInteger.ZERO;
        int remaining = format.bits();
        for (int index = 0; index < bytes.length; index++) {
            final int current = bytes[index] & 0xFF;
            final BigInteger payload = BigInteger.valueOf(current & 0x7F).shiftLeft(index * 7);
            magnitude = magnitude.or(payload);
            if ((current & 0x80) != 0) {
                if (remaining <= 7) {
                    return new Leb128.Decoded(0, format.maxBytes(), Leb128.Status.TOO_LONG);
                }
                remaining -= 7;
                continue;
            }
            final int encodedBits = (index + 1) * 7;
            final BigInteger value = format.signed() && (current & 0x40) != 0
                    ? magnitude.subtract(BigInteger.ONE.shiftLeft(encodedBits))
                    : magnitude;
            if (!referenceContains(value, format)) {
                return new Leb128.Decoded(0, index + 1, Leb128.Status.UNUSED_BITS);
            }
            return new Leb128.Decoded(value.longValue(), index + 1, Leb128.Status.OK);
        }
        return new Leb128.Decoded(0, bytes.length, Leb128.Status.TRUNCATED);
    }

    /**
     * Checks a mathematical integer against one format's exact range.
     *
     * @param value the arbitrary-precision value
     * @param format the selected format
     * @return {@code true} when the value belongs to the range
     */
    private static boolean referenceContains(@NotNull final BigInteger value,
                                             @NotNull final Leb128.Format format) {
        return switch (format) {
            case U32 -> value.signum() >= 0
                    && value.compareTo(BigInteger.ONE.shiftLeft(32).subtract(BigInteger.ONE)) <= 0;
            case U64 -> value.signum() >= 0 && value.compareTo(TWO_64.subtract(BigInteger.ONE)) <= 0;
            case S32 -> value.compareTo(BigInteger.ONE.shiftLeft(31).negate()) >= 0
                    && value.compareTo(BigInteger.ONE.shiftLeft(31).subtract(BigInteger.ONE)) <= 0;
            case S33 -> value.compareTo(BigInteger.ONE.shiftLeft(32).negate()) >= 0
                    && value.compareTo(BigInteger.ONE.shiftLeft(32).subtract(BigInteger.ONE)) <= 0;
            case S64 -> value.compareTo(BigInteger.ONE.shiftLeft(63).negate()) >= 0
                    && value.compareTo(BigInteger.ONE.shiftLeft(63).subtract(BigInteger.ONE)) <= 0;
        };
    }

    /**
     * Verifies minimal writing and exact decoding for one accepted value.
     *
     * @param format the selected format
     * @param value the accepted raw value
     */
    private static void assertMinimalRoundTrip(@NotNull final Leb128.Format format, final long value) {
        final int length = format.signed() ? Leb128.signedLength(value) : Leb128.unsignedLength(value);
        final byte[] encoded = new byte[length];
        final int written;
        if (format.signed()) {
            written = Leb128.writeSigned(value, encoded, 0);
        } else {
            written = Leb128.writeUnsigned(value, encoded, 0);
        }
        final Leb128.Decoded decoded = Leb128.decode(encoded, 0, encoded.length, format);
        if (written != length || decoded.status() != Leb128.Status.OK || decoded.value() != value
                || decoded.length() != length) {
            throw new AssertionError("round trip failed for " + format + " value " + value);
        }
    }

    /**
     * Generates one uniformly distributed value accepted by the selected format.
     *
     * @param random the deterministic source
     * @param format the selected format
     * @return one accepted raw value
     */
    private static long randomValue(@NotNull final SplittableRandom random,
                                    @NotNull final Leb128.Format format) {
        return switch (format) {
            case U32 -> random.nextLong(0x1_0000_0000L);
            case U64, S64 -> random.nextLong();
            case S32 -> random.nextInt();
            case S33 -> random.nextLong(-0x1_0000_0000L, 0x1_0000_0000L);
        };
    }

    /**
     * Converts unsigned byte literals to a byte array.
     *
     * @param values values from zero through 255
     * @return a new byte array containing the low eight bits of each value
     */
    @NotNull
    private static byte[] bytes(final int @NotNull ... values) {
        final byte[] result = new byte[values.length];
        for (int index = 0; index < values.length; index++) {
            result[index] = (byte) values[index];
        }
        return result;
    }
}
