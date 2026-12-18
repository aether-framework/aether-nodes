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

package de.splatgames.aether.nodes.analysis;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies dense indexed canonicalisation, bounds and concurrent assignment.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IndexedInternerTest {

    @Test
    @DisplayName("identifiers are dense, stable and preserve the first instance")
    void assignsDenseStableIdentifiers() {
        final IndexedInterner<String> interner = IndexedInterner.create();
        final String first = new String("first");
        final String equalFirst = new String("first");
        final int firstId = interner.idOf(first);
        final int secondId = interner.idOf("second");
        final int thirdId = interner.idOf("third");

        assertAll(
                () -> assertThat(firstId).isZero(),
                () -> assertThat(secondId).isEqualTo(1),
                () -> assertThat(thirdId).isEqualTo(2),
                () -> assertThat(interner.idOf(equalFirst)).isEqualTo(firstId),
                () -> assertThat(interner.valueOf(firstId)).isSameAs(first),
                () -> assertThat(interner.find(new String("first"))).isEqualTo(firstId),
                () -> assertThat(interner.find("unknown")).isEqualTo(-1),
                () -> assertThat(interner.size()).isEqualTo(3),
                () -> assertThat(interner.toString()).isEqualTo("IndexedInterner[size=3]"));
    }

    @Test
    @DisplayName("null lookup and interning values are rejected")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullValues() {
        final IndexedInterner<String> interner = IndexedInterner.create();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> interner.idOf(null))
                        .withMessage("value"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> interner.find(null))
                        .withMessage("value"));
    }

    @Test
    @DisplayName("value lookup reports empty, negative and upper-bound identifiers")
    void rejectsUnassignedIdentifiers() {
        final IndexedInterner<String> interner = IndexedInterner.create();

        assertThatThrownBy(() -> interner.valueOf(0))
                .isInstanceOf(IndexOutOfBoundsException.class)
                .hasMessage("id 0 is not assigned; the interner is empty");
        interner.idOf("only");
        assertAll(
                () -> assertThatThrownBy(() -> interner.valueOf(-1))
                        .isInstanceOf(IndexOutOfBoundsException.class)
                        .hasMessage("id -1 is not in 0..0"),
                () -> assertThatThrownBy(() -> interner.valueOf(interner.size()))
                        .isInstanceOf(IndexOutOfBoundsException.class)
                        .hasMessage("id 1 is not in 0..0"));
    }

    @Test
    @DisplayName("a bounded table rejects one value beyond capacity without changing state")
    void rejectsValuesBeyondCapacity() {
        final IndexedInterner<String> interner = IndexedInterner.withMaxSize(2);
        interner.idOf("a");
        interner.idOf("b");

        assertThatThrownBy(() -> interner.idOf("c"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("IndexedInterner is full: 2 values");
        assertAll(
                () -> assertThat(interner.size()).isEqualTo(2),
                () -> assertThat(interner.find("c")).isEqualTo(-1),
                () -> assertThat(interner.valueOf(0)).isEqualTo("a"),
                () -> assertThat(interner.valueOf(1)).isEqualTo("b"));
    }

    @Test
    @DisplayName("the bounded test factory validates its capacity")
    void validatesTestCapacity() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> IndexedInterner.withMaxSize(0))
                        .withMessage("maxSize must be in 1..2147483639: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> IndexedInterner.withMaxSize(IndexedInterner.MAX_SIZE + 1))
                        .withMessage("maxSize must be in 1..2147483639: 2147483640"));
    }

    @Test
    @DisplayName("backing-array growth preserves one thousand assigned values")
    void growsBeyondInitialCapacity() {
        final IndexedInterner<String> interner = IndexedInterner.create();
        for (int value = 0; value < 1_000; value++) {
            assertThat(interner.idOf("value-" + value)).isEqualTo(value);
        }
        for (int value = 0; value < 1_000; value++) {
            assertThat(interner.valueOf(value)).isEqualTo("value-" + value);
        }
        assertThat(interner.size()).isEqualTo(1_000);
    }

    @Test
    @DisplayName("a non-power-of-two capacity caps backing-array growth exactly at the limit")
    void capsBackingArrayGrowthAtConfiguredCapacity() {
        final IndexedInterner<String> interner = IndexedInterner.withMaxSize(20);
        for (int value = 0; value < 20; value++) {
            assertThat(interner.idOf("value-" + value)).isEqualTo(value);
        }

        assertThatThrownBy(() -> interner.idOf("overflow"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("IndexedInterner is full: 20 values");
        for (int value = 0; value < 20; value++) {
            assertThat(interner.valueOf(value)).isEqualTo("value-" + value);
        }
        assertAll(
                () -> assertThat(interner.size()).isEqualTo(20),
                () -> assertThat(interner.find("overflow")).isEqualTo(-1));
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("concurrent insertion assigns one dense id per equal value")
    void assignsDenseIdentifiersAcrossThreads() throws Exception {
        final IndexedInterner<String> interner = IndexedInterner.create();
        final CountDownLatch start = new CountDownLatch(1);
        final ExecutorService executor = Executors.newFixedThreadPool(8);
        try {
            final List<Future<int[]>> futures = new ArrayList<>();
            for (int thread = 0; thread < 8; thread++) {
                final int threadIndex = thread;
                futures.add(executor.submit(() -> {
                    assertThat(start.await(60, TimeUnit.SECONDS)).isTrue();
                    final int[] observed = new int[1_000];
                    for (int offset = 0; offset < 1_000; offset++) {
                        final int value = (offset + threadIndex * 137) % 1_000;
                        observed[value] = interner.idOf(new String(Integer.toString(value)));
                    }
                    return observed;
                }));
            }
            start.countDown();
            executor.shutdown();
            assertThat(executor.awaitTermination(60, TimeUnit.SECONDS)).isTrue();
            final int[] first = futures.getFirst().get(60, TimeUnit.SECONDS);
            for (final Future<int[]> future : futures) {
                assertThat(future.get(60, TimeUnit.SECONDS)).containsExactly(first);
            }
            final int[] sorted = first.clone();
            Arrays.sort(sorted);
            for (int id = 0; id < 1_000; id++) {
                final int currentId = id;
                assertAll(
                        () -> assertThat(sorted[currentId]).isEqualTo(currentId),
                        () -> assertThat(interner.valueOf(first[currentId]))
                                .isEqualTo(Integer.toString(currentId)));
            }
            assertThat(interner.size()).isEqualTo(1_000);
        } finally {
            executor.shutdownNow();
        }
    }
}
