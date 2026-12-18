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
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies strong canonicalisation, retention and concurrent convergence.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class InternerTest {

    @Test
    @DisplayName("equal values resolve to the first canonical instance")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void internsEqualValuesToOneInstance() {
        final Interner<String> interner = Interner.create();
        final String first = new String("key");
        final String equal = new String("key");

        final String canonical = interner.intern(first);
        final String again = interner.intern(equal);

        assertAll(
                () -> assertThat(canonical).isSameAs(first),
                () -> assertThat(again).isSameAs(first),
                () -> assertThat(interner.size()).isEqualTo(1),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> interner.intern(null))
                        .withMessage("value"));
    }

    @Test
    @DisplayName("retention starts a new canonical epoch for removed values")
    void removesRejectedValues() {
        final Interner<String> interner = Interner.create();
        interner.intern(new String("key"));
        interner.retainIf(value -> false);
        final String replacement = new String("key");

        assertAll(
                () -> assertThat(interner.intern(replacement)).isSameAs(replacement),
                () -> assertThat(interner.size()).isEqualTo(1),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> interner.retainIf(null))
                        .withMessage("keep"));
    }

    @Test
    @DisplayName("a failing retention predicate preserves removals already completed")
    void propagatesRetentionPredicateFailure() {
        final Interner<String> interner = Interner.create();
        interner.intern("a");
        interner.intern("b");
        interner.intern("c");
        final AtomicInteger calls = new AtomicInteger();
        final RuntimeException failure = new RuntimeException("boom");

        assertThatThrownBy(() -> interner.retainIf(value -> {
            if (calls.incrementAndGet() == 2) {
                throw failure;
            }
            return false;
        })).isSameAs(failure);
        assertThat(interner.size()).isEqualTo(2);
    }

    @Test
    @DisplayName("clear removes every canonical value and the summary stays bounded")
    void clearsAndSummarizes() {
        final Interner<String> interner = Interner.create();
        interner.intern("a");
        interner.intern("b");

        assertThat(interner.toString()).isEqualTo("Interner[size=2]");
        interner.clear();
        assertAll(
                () -> assertThat(interner.size()).isZero(),
                () -> assertThat(interner.toString()).isEqualTo("Interner[size=0]"));
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("concurrent equal values converge on one instance for every equality class")
    void convergesAcrossThreads() throws Exception {
        final Interner<String> interner = Interner.create();
        final CountDownLatch start = new CountDownLatch(1);
        final ExecutorService executor = Executors.newFixedThreadPool(8);
        try {
            final List<Future<List<String>>> futures = new ArrayList<>();
            for (int thread = 0; thread < 8; thread++) {
                futures.add(executor.submit(() -> {
                    assertThat(start.await(60, TimeUnit.SECONDS)).isTrue();
                    final List<String> observed = new ArrayList<>();
                    for (int value = 0; value < 1_000; value++) {
                        observed.add(interner.intern(new String(Integer.toString(value))));
                    }
                    return observed;
                }));
            }
            start.countDown();
            executor.shutdown();
            assertThat(executor.awaitTermination(60, TimeUnit.SECONDS)).isTrue();
            final List<String> first = futures.getFirst().get(60, TimeUnit.SECONDS);
            for (final Future<List<String>> future : futures) {
                final List<String> observed = future.get(60, TimeUnit.SECONDS);
                for (int value = 0; value < 1_000; value++) {
                    assertThat(observed.get(value)).isSameAs(first.get(value));
                }
            }
            assertThat(interner.size()).isEqualTo(1_000);
        } finally {
            executor.shutdownNow();
        }
    }
}
