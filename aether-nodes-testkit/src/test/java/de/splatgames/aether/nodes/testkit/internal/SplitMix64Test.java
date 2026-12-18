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

package de.splatgames.aether.nodes.testkit.internal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the frozen SplitMix64 sequence and bounded-draw contract.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SplitMix64Test {

    @Test
    @DisplayName("seed 42 produces the frozen first five reference values")
    void seedFortyTwoSequence() {
        final SplitMix64 random = SplitMix64.of(42L);

        assertThat(new long[]{
                random.nextLong(),
                random.nextLong(),
                random.nextLong(),
                random.nextLong(),
                random.nextLong()
        }).containsExactly(
                -4_767_286_540_954_276_203L,
                2_949_826_092_126_892_291L,
                5_139_283_748_462_763_858L,
                6_349_198_060_258_255_764L,
                701_532_786_141_963_250L);
    }

    @Test
    @DisplayName("seed zero produces the frozen first three reference values")
    void seedZeroSequence() {
        final SplitMix64 random = SplitMix64.of(0L);

        assertThat(new long[]{random.nextLong(), random.nextLong(), random.nextLong()})
                .containsExactly(
                        -2_152_535_657_050_944_081L,
                        7_960_286_522_194_355_700L,
                        4_876_170_194_715_456_79L);
    }

    @Test
    @DisplayName("bounded draws preserve the frozen seed 42 sequence")
    void boundedSequence() {
        final SplitMix64 random = SplitMix64.of(42L);
        final int[] values = new int[10];
        for (int index = 0; index < values.length; index++) {
            values[index] = random.nextInt(10);
        }

        assertThat(values).containsExactly(7, 1, 2, 3, 0, 8, 2, 8, 3, 6);
    }

    @Test
    @DisplayName("bound one returns zero and consumes exactly one complete draw")
    void boundOneConsumesOneDraw() {
        final SplitMix64 random = SplitMix64.of(42L);

        final int value = random.nextInt(1);
        final long following = random.nextLong();

        assertAll(
                () -> assertThat(value).isZero(),
                () -> assertThat(following).isEqualTo(2_949_826_092_126_892_291L));
    }

    @Test
    @DisplayName("non-positive bounds are rejected")
    void rejectsInvalidBounds() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> SplitMix64.of(0L).nextInt(0)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> SplitMix64.of(0L).nextInt(-1)));
    }

    @Test
    @DisplayName("maximum bounds remain in range across one hundred thousand draws")
    void maximumBoundRemainsInRange() {
        final SplitMix64 random = SplitMix64.of(17L);
        for (int index = 0; index < 100_000; index++) {
            assertThat(random.nextInt(Integer.MAX_VALUE)).isBetween(0, Integer.MAX_VALUE - 1);
        }
    }

    @Test
    @DisplayName("equal seeds are deterministic and the first thousand values do not repeat")
    void equalSeedsAreDeterministic() {
        final SplitMix64 left = SplitMix64.of(91L);
        final SplitMix64 right = SplitMix64.of(91L);
        final Set<Long> values = new HashSet<>();
        for (int index = 0; index < 1_000; index++) {
            final long leftValue = left.nextLong();
            assertAll(
                    () -> assertThat(leftValue).isEqualTo(right.nextLong()),
                    () -> assertThat(values.add(leftValue)).isTrue());
        }
    }

    @Test
    @DisplayName("boolean draws use the sign bit and rendering exposes the current hexadecimal state")
    void booleanAndRendering() {
        final SplitMix64 random = SplitMix64.of(42L);

        assertAll(
                () -> assertThat(random.nextBoolean()).isTrue(),
                () -> assertThat(random.toString()).isEqualTo("SplitMix64[state=0x9e3779b97f4a7c3f]"));
    }
}
