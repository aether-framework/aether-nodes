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

package de.splatgames.aether.nodes.control;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies cancellation-source races under bounded concurrent schedules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class CancellationSourceConcurrencyTest {

    @Test
    @DisplayName("eight concurrent cancellers produce one winner and run every listener once")
    void cancellationHasOneWinner() throws Exception {
        final ExecutorService executor = Executors.newFixedThreadPool(8);
        try {
            for (int round = 0; round < 2_000; round++) {
                final CancellationSource source = CancellationSource.create();
                final AtomicInteger listenerCalls = new AtomicInteger();
                for (int listener = 0; listener < 16; listener++) {
                    source.onCancel(listenerCalls::incrementAndGet);
                }
                final CountDownLatch start = new CountDownLatch(1);
                final List<Future<Boolean>> cancellations = new ArrayList<>(8);
                for (int caller = 0; caller < 8; caller++) {
                    cancellations.add(executor.submit(() -> {
                        await(start);
                        return source.cancel();
                    }));
                }

                start.countDown();
                int winners = 0;
                for (final Future<Boolean> cancellation : cancellations) {
                    if (cancellation.get()) {
                        winners++;
                    }
                }

                assertThat(winners).isEqualTo(1);
                assertThat(listenerCalls.get()).isEqualTo(16);
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("registration racing cancellation runs every listener exactly once")
    void registrationRaceDoesNotLoseOrDuplicateActions() throws Exception {
        final ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 5_000; round++) {
                final CancellationSource source = CancellationSource.create();
                final AtomicInteger calls = new AtomicInteger();
                final CountDownLatch start = new CountDownLatch(1);
                final Future<?> registration = executor.submit(() -> {
                    await(start);
                    for (int listener = 0; listener < 50; listener++) {
                        source.onCancel(calls::incrementAndGet);
                    }
                });
                final Future<?> cancellation = executor.submit(() -> {
                    await(start);
                    source.cancel();
                });

                start.countDown();
                registration.get();
                cancellation.get();

                assertThat(calls.get()).isEqualTo(50);
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("closing a registration racing cancellation runs its action zero or one times")
    void registrationCloseRaceRunsAtMostOnce() throws Exception {
        final ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 5_000; round++) {
                final CancellationSource source = CancellationSource.create();
                final AtomicInteger calls = new AtomicInteger();
                final CancellationSource.Registration registration = source.onCancel(calls::incrementAndGet);
                final CountDownLatch start = new CountDownLatch(1);
                final Future<?> closing = executor.submit(() -> {
                    await(start);
                    registration.close();
                });
                final Future<?> cancellation = executor.submit(() -> {
                    await(start);
                    source.cancel();
                });

                start.countDown();
                closing.get();
                cancellation.get();

                assertThat(calls.get()).isBetween(0, 1);
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("one hundred child closes racing parent cancellation leave no registrations or duplicate listeners")
    void childCloseRaceLeavesParentEmpty() throws Exception {
        final ExecutorService executor = Executors.newFixedThreadPool(8);
        try {
            for (int round = 0; round < 1_000; round++) {
                final CancellationSource parent = CancellationSource.create();
                final List<CancellationSource> children = new ArrayList<>(100);
                final AtomicIntegerArray calls = new AtomicIntegerArray(100);
                for (int index = 0; index < 100; index++) {
                    final int listenerIndex = index;
                    final CancellationSource child = CancellationSource.linkedTo(parent.token());
                    child.onCancel(() -> calls.incrementAndGet(listenerIndex));
                    children.add(child);
                }
                final CountDownLatch start = new CountDownLatch(1);
                final List<Future<?>> tasks = new ArrayList<>(101);
                for (final CancellationSource child : children) {
                    tasks.add(executor.submit(() -> {
                        await(start);
                        child.close();
                    }));
                }
                tasks.add(executor.submit(() -> {
                    await(start);
                    parent.cancel();
                }));

                start.countDown();
                for (final Future<?> task : tasks) {
                    task.get();
                }

                assertThat(parent.registrationCount()).isZero();
                for (int index = 0; index < 100; index++) {
                    assertThat(calls.get(index)).isBetween(0, 1);
                }
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("children closed before parent cancellation retain their own cancellation operation")
    void childrenClosedBeforeParentCancellationAreNotPropagated() throws Exception {
        final ExecutorService executor = Executors.newFixedThreadPool(8);
        try {
            final CancellationSource parent = CancellationSource.create();
            final List<CancellationSource> children = new ArrayList<>(100);
            final AtomicIntegerArray calls = new AtomicIntegerArray(100);
            for (int index = 0; index < 100; index++) {
                final int listenerIndex = index;
                final CancellationSource child = CancellationSource.linkedTo(parent.token());
                child.onCancel(() -> calls.incrementAndGet(listenerIndex));
                children.add(child);
            }
            final CountDownLatch closesFinished = new CountDownLatch(100);
            final List<Future<?>> closes = new ArrayList<>(100);
            for (final CancellationSource child : children) {
                closes.add(executor.submit(() -> {
                    child.close();
                    closesFinished.countDown();
                }));
            }
            final Future<Boolean> cancellation = executor.submit(() -> {
                await(closesFinished);
                return parent.cancel();
            });

            for (final Future<?> close : closes) {
                close.get();
            }
            assertThat(cancellation.get()).isTrue();
            assertThat(parent.registrationCount()).isZero();
            for (int index = 0; index < 100; index++) {
                final CancellationSource child = children.get(index);
                assertThat(child.isCancelled()).isTrue();
                assertThat(calls.get(index)).isZero();
                assertThat(child.cancel()).isTrue();
                assertThat(calls.get(index)).isEqualTo(1);
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("a lock-free reader observes cancellation after the cancelling task joins")
    void cancellationFlagIsVisibleToReader() throws Exception {
        final ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            final CancellationSource source = CancellationSource.create();
            final CountDownLatch start = new CountDownLatch(1);
            final Future<Boolean> reader = executor.submit(() -> {
                await(start);
                while (!source.token().isCancelled()) {
                    Thread.onSpinWait();
                }
                return true;
            });
            final Future<Boolean> cancellation = executor.submit(() -> {
                await(start);
                return source.cancel();
            });

            start.countDown();

            assertThat(cancellation.get()).isTrue();
            assertThat(reader.get()).isTrue();
            assertThat(source.token().isCancelled()).isTrue();
        } finally {
            executor.shutdownNow();
        }
    }

    /**
     * Awaits a deterministic race start and preserves interruption as a test failure.
     *
     * @param latch the shared start latch
     * @throws AssertionError if the worker is interrupted
     */
    private static void await(@NotNull final CountDownLatch latch) {
        try {
            latch.await();
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError("worker interrupted", interrupted);
        }
    }
}
