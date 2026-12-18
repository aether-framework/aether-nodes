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

package de.splatgames.aether.nodes.runtime.capability;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.SplittableRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the fixed SplitMix64 and derived random-value algorithms.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GuestRandomTest {

    @Test
    @DisplayName("seed 42 produces the fixed SplitMix64 golden sequence")
    void seedFortyTwoProducesGoldenSequence() {
        final GuestRandom firstValues = GuestRandom.seeded(42L);
        final long[] actualFirst = new long[5];
        for (int index = 0; index < actualFirst.length; index++) {
            actualFirst[index] = firstValues.nextLong();
        }
        final GuestRandom thousandValues = GuestRandom.seeded(42L);
        final long[] thousandth = new long[1];
        final long[] xor = new long[1];
        for (int index = 0; index < 1_000; index++) {
            final long value = thousandValues.nextLong();
            xor[0] ^= value;
            if (index == 999) {
                thousandth[0] = value;
            }
        }

        assertAll(
                () -> assertThat(actualFirst).containsExactly(
                        -4_767_286_540_954_276_203L,
                        2_949_826_092_126_892_291L,
                        5_139_283_748_462_763_858L,
                        6_349_198_060_258_255_764L,
                        701_532_786_141_963_250L),
                () -> assertThat(thousandth[0]).isEqualTo(7_352_439_375_932_947_048L),
                () -> assertThat(xor[0]).isEqualTo(-1_292_075_782_372_070_915L));
    }

    @Test
    @DisplayName("seed zero uses the seed itself as the initial state")
    void seedZeroUsesSeedAsState() {
        final GuestRandom random = GuestRandom.seeded(0L);

        assertAll(
                () -> assertThat(random.nextLong()).isEqualTo(0xE220_A839_7B1D_CDAFL),
                () -> assertThat(random.nextLong()).isEqualTo(0x6E78_9E6A_A1B9_65F4L));
    }

    @Test
    @DisplayName("seeded output agrees with the independent JDK SplittableRandom sequence")
    void agreesWithSplittableRandom() {
        final GuestRandom actual = GuestRandom.seeded(42L);
        final SplittableRandom expected = new SplittableRandom(42L);

        for (int index = 0; index < 1_000; index++) {
            assertThat(actual.nextLong()).as("draw %s", index).isEqualTo(expected.nextLong());
        }
    }

    @Test
    @DisplayName("bounded integers follow the fixed multiply-and-reject sequence")
    void boundedIntegersFollowGoldenSequence() {
        final GuestRandom tens = GuestRandom.seeded(42L);
        final int[] actualTens = new int[10];
        for (int index = 0; index < actualTens.length; index++) {
            actualTens[index] = tens.nextInt(10);
        }
        final GuestRandom maximum = GuestRandom.seeded(42L);

        assertAll(
                () -> assertThat(actualTens).containsExactly(7, 1, 2, 3, 0, 8, 2, 8, 3, 6),
                () -> assertThat(maximum.nextInt(Integer.MAX_VALUE)).isEqualTo(1_592_498_450),
                () -> assertThat(maximum.nextInt(Integer.MAX_VALUE)).isEqualTo(343_404_953),
                () -> assertThat(maximum.nextInt(Integer.MAX_VALUE)).isEqualTo(598_291_371));
    }

    @Test
    @DisplayName("invalid bounds are rejected before drawing any bits")
    void invalidBoundsDoNotConsumeInput() {
        final long[] draws = new long[1];
        final GuestRandom counting = () -> {
            draws[0]++;
            return -1L;
        };

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> counting.nextInt(0))
                        .withMessage("bound must be positive: 0"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> counting.nextInt(-5))
                        .withMessage("bound must be positive: -5"),
                () -> assertThat(draws[0]).isZero());
    }

    @Test
    @DisplayName("a bound of one returns zero after exactly one draw")
    void boundOneConsumesOneDraw() {
        final long[] draws = new long[1];
        final GuestRandom counting = () -> {
            draws[0]++;
            return -1L;
        };

        assertAll(
                () -> assertThat(counting.nextInt(1)).isZero(),
                () -> assertThat(draws[0]).isEqualTo(1L));
    }

    @Test
    @DisplayName("a non-uniform source outside the rejection interval still maps within the bound")
    void mapsConstantHighBits() {
        final GuestRandom allBits = () -> -1L;

        assertThat(allBits.nextInt(10)).isEqualTo(9);
    }

    @Test
    @DisplayName("a rejected bounded draw consumes the next source value")
    void rejectedBoundedDrawUsesNextSourceValue() {
        final long[] source = {0L, -1L};
        final int[] draws = new int[1];
        final GuestRandom scripted = () -> source[draws[0]++];

        assertAll(
                () -> assertThat(scripted.nextInt(10)).isEqualTo(9),
                () -> assertThat(draws[0]).isEqualTo(2));
    }

    @Test
    @DisplayName("floating draws use 53 high bits and never produce one")
    void floatingDrawsUseHighBits() {
        final GuestRandom seeded = GuestRandom.seeded(42L);
        final GuestRandom zero = () -> 0L;
        final GuestRandom allBits = () -> -1L;

        assertAll(
                () -> assertThat(seeded.nextDouble()).isEqualTo(0.7415648787718233),
                () -> assertThat(seeded.nextDouble()).isEqualTo(0.1599103928769201),
                () -> assertThat(seeded.nextDouble()).isEqualTo(0.27860113025513866),
                () -> assertThat(zero.nextDouble()).isZero(),
                () -> assertThat(allBits.nextDouble()).isEqualTo(0.9999999999999999));
    }

    @Test
    @DisplayName("a seeded generator description never exposes state")
    void descriptionDoesNotExposeState() {
        final GuestRandom random = GuestRandom.seeded(42L);
        random.nextLong();

        assertThat(random.toString()).isEqualTo("GuestRandom.seeded").doesNotContain("42");
    }
}
