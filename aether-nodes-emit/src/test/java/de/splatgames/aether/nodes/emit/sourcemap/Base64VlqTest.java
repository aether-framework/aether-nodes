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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies ECMA-426 Base64 VLQ vectors, malformed inputs and full-range round trips.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class Base64VlqTest {

    @Test
    @DisplayName("verified signed integer vectors encode and decode exactly")
    void matchesVerifiedVectors() {
        final List<Vector> vectors = List.of(
                new Vector(0, "A"),
                new Vector(1, "C"),
                new Vector(-1, "D"),
                new Vector(2, "E"),
                new Vector(15, "e"),
                new Vector(-15, "f"),
                new Vector(16, "gB"),
                new Vector(-16, "hB"),
                new Vector(17, "iB"),
                new Vector(-10, "V"),
                new Vector(31, "+B"),
                new Vector(32, "gC"),
                new Vector(1_023, "+/B"),
                new Vector(1_024, "ggC"),
                new Vector(65_535, "+//D"),
                new Vector(-65_535, "///D"),
                new Vector(Integer.MAX_VALUE, "+/////D"),
                new Vector(-Integer.MAX_VALUE, "//////D"),
                new Vector(Integer.MIN_VALUE, "B"),
                new Vector(123_456_789, "qxmvrH"));

        for (final Vector vector : vectors) {
            final StringBuilder encoded = new StringBuilder();
            Base64Vlq.encode(vector.value(), encoded);
            final long decoded = Base64Vlq.decode(vector.encoded(), 0);
            assertAll(
                    () -> assertThat(encoded.toString()).isEqualTo(vector.encoded()),
                    () -> assertThat(decoded).isNotEqualTo(Base64Vlq.MALFORMED),
                    () -> assertThat(Base64Vlq.value(decoded)).isEqualTo(vector.value()),
                    () -> assertThat(Base64Vlq.nextIndex(decoded)).isEqualTo(vector.encoded().length()));
        }
    }

    @Test
    @DisplayName("concatenated values advance by their terminal digit")
    void decodesConcatenatedValues() {
        final String text = "AAgBC";
        final long first = Base64Vlq.decode(text, 0);
        final long second = Base64Vlq.decode(text, Base64Vlq.nextIndex(first));
        final long third = Base64Vlq.decode(text, Base64Vlq.nextIndex(second));
        final long fourth = Base64Vlq.decode(text, Base64Vlq.nextIndex(third));

        assertAll(
                () -> assertThat(Base64Vlq.value(first)).isZero(),
                () -> assertThat(Base64Vlq.nextIndex(first)).isEqualTo(1),
                () -> assertThat(Base64Vlq.value(second)).isZero(),
                () -> assertThat(Base64Vlq.nextIndex(second)).isEqualTo(2),
                () -> assertThat(Base64Vlq.value(third)).isEqualTo(16),
                () -> assertThat(Base64Vlq.nextIndex(third)).isEqualTo(4),
                () -> assertThat(Base64Vlq.value(fourth)).isEqualTo(1),
                () -> assertThat(Base64Vlq.nextIndex(fourth)).isEqualTo(5));
    }

    @Test
    @DisplayName("overlong zero forms are accepted without shift wrapping")
    void acceptsOverlongZero() {
        final long shortForm = Base64Vlq.decode("gA", 0);
        final long longForm = Base64Vlq.decode("gggggggggggggA", 0);

        assertAll(
                () -> assertThat(Base64Vlq.value(shortForm)).isZero(),
                () -> assertThat(Base64Vlq.nextIndex(shortForm)).isEqualTo(2),
                () -> assertThat(Base64Vlq.value(longForm)).isZero(),
                () -> assertThat(Base64Vlq.nextIndex(longForm)).isEqualTo(14));
    }

    @Test
    @DisplayName("malformed digits overflow and missing terminals return the sentinel")
    void rejectsMalformedTextAsValue() {
        assertAll(
                () -> assertThat(Base64Vlq.decode("//////H", 0)).isEqualTo(Base64Vlq.MALFORMED),
                () -> assertThat(Base64Vlq.decode("g", 0)).isEqualTo(Base64Vlq.MALFORMED),
                () -> assertThat(Base64Vlq.decode("*", 0)).isEqualTo(Base64Vlq.MALFORMED),
                () -> assertThat(Base64Vlq.decode("A", 1)).isEqualTo(Base64Vlq.MALFORMED),
                () -> assertThat(Base64Vlq.value(Base64Vlq.MALFORMED)).isEqualTo(-1),
                () -> assertThat(Base64Vlq.nextIndex(Base64Vlq.MALFORMED)).isEqualTo(-1));
    }

    @Test
    @DisplayName("null destinations and out-of-range start indices are rejected")
    void validatesArguments() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Base64Vlq.encode(0, null))
                        .withMessage("out"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Base64Vlq.decode(null, 0))
                        .withMessage("text"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> Base64Vlq.decode("A", -1)),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> Base64Vlq.decode("A", 2)));
    }

    @Test
    @DisplayName("one hundred thousand seeded integers round trip canonically")
    void roundTripsSeededIntegers() {
        final Random random = new Random(0x5EEDL);
        final int[] edges = {
                Integer.MIN_VALUE, Integer.MAX_VALUE, 0, 1, -1, 15, -15, 16, -16
        };
        for (final int value : edges) {
            assertRoundTrip(value);
        }
        for (int index = 0; index < 100_000; index++) {
            assertRoundTrip(random.nextInt());
        }
    }

    /**
     * Checks canonical encoding and decoding of one integer.
     *
     * @param value the integer to round trip
     */
    private static void assertRoundTrip(final int value) {
        final StringBuilder encoded = new StringBuilder();
        Base64Vlq.encode(value, encoded);
        final long decoded = Base64Vlq.decode(encoded, 0);
        assertAll(
                () -> assertThat(Base64Vlq.value(decoded)).isEqualTo(value),
                () -> assertThat(Base64Vlq.nextIndex(decoded)).isEqualTo(encoded.length()));
    }

    /**
     * Pairs a signed integer with its canonical spelling.
     *
     * @param value the signed value
     * @param encoded the canonical digits
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Vector(int value, @NotNull String encoded) {
    }
}
