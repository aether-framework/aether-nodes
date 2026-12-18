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

import java.nio.charset.StandardCharsets;
import java.util.SplittableRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies strict WebAssembly-name UTF-8 encoding, decoding and malformed UTF-16 locations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NameEncoderTest {

    @Test
    @DisplayName("encoding matches literal UTF-8 scalar vectors")
    void encodesLiteralScalarTable() {
        assertAll(
                () -> assertEncoding("", bytes()),
                () -> assertEncoding("A", bytes(0x41)),
                () -> assertEncoding("é", bytes(0xC3, 0xA9)),
                () -> assertEncoding("€", bytes(0xE2, 0x82, 0xAC)),
                () -> assertEncoding("𝄞", bytes(0xF0, 0x9D, 0x84, 0x9E)),
                () -> assertEncoding("\u0000", bytes(0x00)),
                () -> assertEncoding("﻿", bytes(0xEF, 0xBB, 0xBF)),
                () -> assertEncoding("􏿿", bytes(0xF4, 0x8F, 0xBF, 0xBF)));
    }

    @Test
    @DisplayName("encoding equals the JDK encoder for seeded well-formed strings")
    void matchesJdkForWellFormedStrings() {
        final SplittableRandom random = new SplittableRandom(0x4E41_4D45L);
        for (int sample = 0; sample < 10_000; sample++) {
            final int sampleIndex = sample;
            final String value = validString(random, random.nextInt(80));
            final byte[] encoded = NameEncoder.encode(value);
            assertAll(
                    () -> assertThat(encoded)
                            .as("encoded sample %s", sampleIndex)
                            .containsExactly(value.getBytes(StandardCharsets.UTF_8)),
                    () -> assertThat(NameEncoder.encodedLength(value)).isEqualTo(encoded.length),
                    () -> assertThat(NameEncoder.decode(encoded, 0, encoded.length)).isEqualTo(value));
        }
    }

    @Test
    @DisplayName("unpaired surrogates are located and rejected with their UTF-16 index")
    void rejectsUnpairedSurrogates() {
        assertAll(
                () -> assertThat(NameEncoder.firstUnpairedSurrogate("a😀b")).isEqualTo(-1),
                () -> assertThat(NameEncoder.firstUnpairedSurrogate("\uD800a")).isZero(),
                () -> assertThat(NameEncoder.firstUnpairedSurrogate("a\uD800b")).isEqualTo(1),
                () -> assertThat(NameEncoder.firstUnpairedSurrogate("a\uD800")).isEqualTo(1),
                () -> assertThat(NameEncoder.firstUnpairedSurrogate("\uDC00a")).isZero(),
                () -> assertThat(NameEncoder.firstUnpairedSurrogate("a\uDC00b")).isEqualTo(1),
                () -> assertThat(NameEncoder.firstUnpairedSurrogate("a\uDC00")).isEqualTo(1),
                () -> assertThat(NameEncoder.firstUnpairedSurrogate("\uDC00\uD800")).isZero(),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> NameEncoder.encode("\uD800a"))
                        .withMessage("name contains an unpaired surrogate U+D800 at index 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> NameEncoder.encodedLength("a\uD800b"))
                        .withMessage("name contains an unpaired surrogate U+D800 at index 1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> NameEncoder.encode("a\uD800"))
                        .withMessage("name contains an unpaired surrogate U+D800 at index 1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> NameEncoder.encodedLength("\uDC00a"))
                        .withMessage("name contains an unpaired surrogate U+DC00 at index 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> NameEncoder.encodedLength("\uDC00\uD800"))
                        .withMessage("name contains an unpaired surrogate U+DC00 at index 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> NameEncoder.encode("\uDC00\uD800"))
                        .withMessage("name contains an unpaired surrogate U+DC00 at index 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> NameEncoder.encode("a\uDC00b"))
                        .withMessage("name contains an unpaired surrogate U+DC00 at index 1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> NameEncoder.encode("a\uDC00"))
                        .withMessage("name contains an unpaired surrogate U+DC00 at index 1"));
    }

    @Test
    @DisplayName("decoding rejects every tested malformed UTF-8 shape without replacement")
    void rejectsMalformedUtf8() {
        assertAll(
                () -> assertThat(NameEncoder.decode(bytes(0xC3, 0x28), 0, 2)).isNull(),
                () -> assertThat(NameEncoder.decode(bytes(0xED, 0xA0, 0x80), 0, 3)).isNull(),
                () -> assertThat(NameEncoder.decode(bytes(0xC0, 0x80), 0, 2)).isNull(),
                () -> assertThat(NameEncoder.decode(bytes(0xE0, 0x80, 0x80), 0, 3)).isNull(),
                () -> assertThat(NameEncoder.decode(bytes(0xF4, 0x90, 0x80, 0x80), 0, 4)).isNull(),
                () -> assertThat(NameEncoder.decode(bytes(0xE2, 0x82), 0, 2)).isNull());
    }

    @Test
    @DisplayName("decoding keeps NUL and a leading byte-order mark and honours its range")
    void decodesAcceptedBoundaryValuesAndRange() {
        final byte[] framed = bytes(0x55, 0xEF, 0xBB, 0xBF, 0x00, 0x66);

        assertAll(
                () -> assertThat(NameEncoder.decode(bytes(0xF4, 0x8F, 0xBF, 0xBF), 0, 4)).isEqualTo("􏿿"),
                () -> assertThat(NameEncoder.decode(bytes(0xEF, 0xBB, 0xBF), 0, 3)).isEqualTo("﻿"),
                () -> assertThat(NameEncoder.decode(bytes(0x00), 0, 1)).isEqualTo("\u0000"),
                () -> assertThat(NameEncoder.decode(framed, 1, 4)).isEqualTo("﻿\u0000"));
    }

    @Test
    @DisplayName("operations reject nulls and invalid ranges as API misuse")
    @SuppressWarnings("NullAway")
    void rejectsMisuse() {
        final byte[] bytes = new byte[2];

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> NameEncoder.firstUnpairedSurrogate(null))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> NameEncoder.encodedLength(null))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> NameEncoder.encode(null))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> NameEncoder.decode(null, 0, 0))
                        .withMessage("bytes"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> NameEncoder.decode(bytes, -1, 1)),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> NameEncoder.decode(bytes, 1, 2)));
    }

    /**
     * Asserts one literal UTF-8 encoding and its measured length.
     *
     * @param value the well-formed source string
     * @param expected the literal expected bytes
     */
    private static void assertEncoding(@NotNull final String value, @NotNull final byte[] expected) {
        assertAll(
                () -> assertThat(NameEncoder.encode(value)).containsExactly(expected),
                () -> assertThat(NameEncoder.encodedLength(value)).isEqualTo(expected.length));
    }

    /**
     * Creates a seeded well-formed UTF-16 string with ASCII, BMP and supplementary values.
     *
     * @param random the deterministic source
     * @param codePoints the number of scalar values
     * @return a well-formed string
     */
    @NotNull
    private static String validString(@NotNull final SplittableRandom random, final int codePoints) {
        final StringBuilder result = new StringBuilder(codePoints * 2);
        for (int index = 0; index < codePoints; index++) {
            int codePoint = random.nextInt(Character.MAX_CODE_POINT + 1);
            while (codePoint >= Character.MIN_SURROGATE && codePoint <= Character.MAX_SURROGATE) {
                codePoint = random.nextInt(Character.MAX_CODE_POINT + 1);
            }
            result.appendCodePoint(codePoint);
        }
        return result.toString();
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
