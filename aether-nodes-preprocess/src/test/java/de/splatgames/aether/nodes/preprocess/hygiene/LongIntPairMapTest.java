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

package de.splatgames.aether.nodes.preprocess.hygiene;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies primitive hygiene-table key storage and hash distribution.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LongIntPairMapTest {

    @Test
    @DisplayName("an empty map reports every key absent")
    void findsNothingWhenEmpty() {
        final LongIntPairMap map = new LongIntPairMap();

        assertAll(
                () -> assertThat(map.find(0L)).isEqualTo(-1),
                () -> assertThat(map.find(Long.MIN_VALUE)).isEqualTo(-1),
                () -> assertThat(map.size()).isZero());
    }

    @Test
    @DisplayName("put stores both values and rejects a duplicate key")
    void storesPairAndRejectsDuplicate() {
        final LongIntPairMap map = new LongIntPairMap();
        map.put(42L, 7, 9);
        final int slot = map.find(42L);

        assertAll(
                () -> assertThat(slot).isNotNegative(),
                () -> assertThat(map.first(slot)).isEqualTo(7),
                () -> assertThat(map.second(slot)).isEqualTo(9),
                () -> assertThat(map.size()).isEqualTo(1),
                () -> assertThatIllegalStateException().isThrownBy(() -> map.put(42L, 1, 2)));
    }

    @Test
    @DisplayName("negative values are rejected because the first value is the occupancy marker")
    void rejectsNegativeValues() {
        final LongIntPairMap map = new LongIntPairMap();

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> map.put(0L, -1, 0)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> map.put(0L, 0, -1)));
    }

    @Test
    @DisplayName("every long value including sentinel-like values is a valid key")
    void acceptsEveryLongKey() {
        final LongIntPairMap map = new LongIntPairMap();
        map.put(Long.MIN_VALUE, 1, 2);
        map.put(-1L, 3, 4);
        map.put(0L, 5, 6);

        assertAll(
                () -> assertPair(map, Long.MIN_VALUE, 1, 2),
                () -> assertPair(map, -1L, 3, 4),
                () -> assertPair(map, 0L, 5, 6));
    }

    @Test
    @DisplayName("growth preserves every inserted mapping")
    void preservesMappingsAcrossGrowth() {
        final LongIntPairMap map = new LongIntPairMap();
        for (int index = 0; index < 10_000; index++) {
            map.put(index * 17L, index, index + 1);
        }

        assertThat(map.size()).isEqualTo(10_000);
        for (int index = 0; index < 10_000; index++) {
            assertPair(map, index * 17L, index, index + 1);
        }
    }

    @Test
    @Timeout(60)
    @DisplayName("keys varying only in either 32-bit half retain bounded lookup work")
    void dispersesHighAndLowHalfKeys() {
        final LongIntPairMap highHalf = new LongIntPairMap();
        final LongIntPairMap lowHalf = new LongIntPairMap();
        for (int index = 0; index < 100_000; index++) {
            highHalf.put((long) index << 32, index, 0);
            lowHalf.put(index, index, 1);
        }

        long lookupWork = 0L;
        for (int index = 0; index < 100_000; index++) {
            assertPair(highHalf, (long) index << 32, index, 0);
            assertPair(lowHalf, index, index, 1);
            lookupWork += highHalf.lookupWork((long) index << 32);
            lookupWork += lowHalf.lookupWork(index);
        }
        final long measuredWork = lookupWork;

        assertAll(
                () -> assertThat(highHalf.size()).isEqualTo(100_000),
                () -> assertThat(lowHalf.size()).isEqualTo(100_000),
                () -> assertThat(measuredWork).as("occupied slots examined by 200,000 lookups")
                        .isLessThan(400_000L));
    }

    /**
     * Asserts both values stored for one key.
     *
     * @param map the map under test
     * @param key the expected key
     * @param first the expected first value
     * @param second the expected second value
     */
    private static void assertPair(@NotNull final LongIntPairMap map,
            final long key,
            final int first,
            final int second) {
        final int slot = map.find(key);
        assertAll(
                () -> assertThat(slot).isNotNegative(),
                () -> assertThat(map.first(slot)).isEqualTo(first),
                () -> assertThat(map.second(slot)).isEqualTo(second));
    }
}
