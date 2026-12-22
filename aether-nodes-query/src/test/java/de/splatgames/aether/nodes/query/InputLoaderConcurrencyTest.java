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

package de.splatgames.aether.nodes.query;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.pipeline.query.InputDef;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic loader claim sharing, failure handover and cancellation retry behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class InputLoaderConcurrencyTest {

    /**
     * Maximum bound for every test wait.
     */
    private static final long TIMEOUT_SECONDS = 60L;

    @Test
    @DisplayName("concurrent readers share one loader call and receive the same value instance")
    void concurrentReadersShareOneLoad() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicInteger loads = new AtomicInteger();
        final Object value = new Object();
        final InputDef<String, Object> input = InputDef.<String, Object>builder("input")
                .loader(key -> {
                    loads.incrementAndGet();
                    entered.countDown();
                    await(release);
                    return value;
                }).build();
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot snapshot = engine.snapshot();
             ExecutorService executor = Executors.newFixedThreadPool(2)) {
            final Future<Object> first = executor.submit(() -> snapshot.inputOrNull(input, "k"));
            assertThat(entered.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).as("loader did not start").isTrue();
            final Future<Object> second = executor.submit(() -> snapshot.inputOrNull(input, "k"));
            try {
                awaitWaiting(engine, 1);
            } finally {
                release.countDown();
            }

            assertAll(
                    () -> assertThat(first.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isSameAs(value),
                    () -> assertThat(second.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isSameAs(value),
                    () -> assertThat(loads).hasValue(1));
        } finally {
            release.countDown();
        }
    }

    @Test
    @DisplayName("a loader failure is handed to a parked reader by identity and the next read retries")
    void loaderFailureHandedToWaiter() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final IllegalStateException failure = new IllegalStateException("disk");
        final AtomicInteger loads = new AtomicInteger();
        final AtomicBoolean fail = new AtomicBoolean(true);
        final InputDef<String, Integer> input = InputDef.<String, Integer>builder("input")
                .loader(key -> {
                    loads.incrementAndGet();
                    if (fail.getAndSet(false)) {
                        entered.countDown();
                        await(release);
                        throw failure;
                    }
                    return 7;
                }).build();
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot snapshot = engine.snapshot();
             ExecutorService executor = Executors.newFixedThreadPool(2)) {
            final Future<Integer> first = executor.submit(() -> snapshot.inputOrNull(input, "k"));
            assertThat(entered.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).as("loader did not start").isTrue();
            final Future<Integer> second = executor.submit(() -> snapshot.inputOrNull(input, "k"));
            try {
                awaitWaiting(engine, 1);
            } finally {
                release.countDown();
            }

            assertAll(
                    () -> assertThat(failure(first)).isSameAs(failure),
                    () -> assertThat(failure(second)).isSameAs(failure),
                    () -> assertThat(snapshot.inputOrNull(input, "k")).isEqualTo(7),
                    () -> assertThat(loads).hasValue(2));
        } finally {
            release.countDown();
        }
    }

    @Test
    @DisplayName("an uncancelled waiter retries a cancelled loader while a cancelled waiter reports its own reason")
    void cancelledLoaderLetsWaiterRetry() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicInteger loads = new AtomicInteger();
        final InputDef<String, Integer> input = InputDef.<String, Integer>builder("input")
                .loader(key -> {
                    final int call = loads.incrementAndGet();
                    if (call == 1) {
                        entered.countDown();
                        await(release);
                        throw CancelledException.shared();
                    }
                    return 7;
                }).build();
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot snapshot = engine.snapshot();
             ExecutorService executor = Executors.newFixedThreadPool(2)) {
            final Future<Integer> owner = executor.submit(() -> snapshot.inputOrNull(input, "k"));
            assertThat(entered.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).as("loader did not start").isTrue();
            final Future<Integer> waiter = executor.submit(() -> snapshot.inputOrNull(input, "k"));
            try {
                awaitWaiting(engine, 1);
            } finally {
                release.countDown();
            }

            assertAll(
                    () -> assertThat(failure(owner)).isSameAs(CancelledException.shared()),
                    () -> assertThat(waiter.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo(7),
                    () -> assertThat(loads).hasValue(2));
        } finally {
            release.countDown();
        }

        final CountDownLatch secondEntered = new CountDownLatch(1);
        final CountDownLatch secondRelease = new CountDownLatch(1);
        final InputDef<String, Integer> blocked = InputDef.<String, Integer>builder("blocked")
                .loader(key -> {
                    secondEntered.countDown();
                    await(secondRelease);
                    return 1;
                }).build();
        final CancellationSource request = CancellationSource.create();
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot ownerSnapshot = engine.snapshot();
             Snapshot waiterSnapshot = engine.snapshot(request.token());
             ExecutorService executor = Executors.newFixedThreadPool(2)) {
            final Future<Integer> owner = executor.submit(() -> ownerSnapshot.inputOrNull(blocked, "k"));
            assertThat(secondEntered.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).as("loader did not start").isTrue();
            final Future<Integer> waiter = executor.submit(() -> waiterSnapshot.inputOrNull(blocked, "k"));
            awaitWaiting(engine, 1);
            request.cancel();
            final Throwable waiterFailure = failure(waiter);
            secondRelease.countDown();

            assertAll(
                    () -> assertThat(waiterFailure).isSameAs(QueryCancelledException.of(CancelReason.REQUESTED)),
                    () -> assertThat(owner.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo(1));
        } finally {
            secondRelease.countDown();
        }
    }

    @Test
    @DisplayName("deep verification executes its provider before that provider waits on an active load")
    void verifierDoesNotWaitOnLoad() throws Exception {
        final CountDownLatch loadEntered = new CountDownLatch(1);
        final CountDownLatch releaseLoad = new CountDownLatch(1);
        final AtomicReference<CountDownLatch> providerEntered =
                new AtomicReference<>(new CountDownLatch(0));
        final AtomicBoolean block = new AtomicBoolean();
        final AtomicInteger loads = new AtomicInteger();
        final InputDef<String, Integer> input = InputDef.<String, Integer>builder("input")
                .loader(key -> {
                    loads.incrementAndGet();
                    if (block.get()) {
                        loadEntered.countDown();
                        await(releaseLoad);
                    }
                    return 3;
                }).build();
        final QueryDef<String, Integer> query = QueryDef.of("query", (context, key) -> {
            providerEntered.get().countDown();
            return context.input(input, key);
        });
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            try (Snapshot snapshot = engine.snapshot()) {
                snapshot.get(query, "k");
            }
            engine.update(writer -> writer.reload(input, "k"));
            block.set(true);
            final CountDownLatch verificationEntered = new CountDownLatch(1);
            providerEntered.set(verificationEntered);
            try (Snapshot snapshot = engine.snapshot();
                 ExecutorService executor = Executors.newFixedThreadPool(2)) {
                final Future<Integer> loader = executor.submit(() -> snapshot.inputOrNull(input, "k"));
                assertThat(loadEntered.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).as("loader did not block").isTrue();
                final Future<Integer> verifier = executor.submit(() -> snapshot.get(query, "k"));
                assertThat(verificationEntered.await(TIMEOUT_SECONDS, TimeUnit.SECONDS))
                        .as("provider did not execute before waiting").isTrue();
                try {
                    awaitWaiting(engine, 1);
                } finally {
                    releaseLoad.countDown();
                }

                assertAll(
                        () -> assertThat(loader.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo(3),
                        () -> assertThat(verifier.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo(3),
                        () -> assertThat(loads).hasValue(2));
            }
        } finally {
            releaseLoad.countDown();
        }
    }

    /**
     * Waits with a deadline until the runtime reports an exact waiter count.
     *
     * @param engine the observed engine
     * @param expected the expected waiter count
     * @throws InterruptedException if the test thread is interrupted
     */
    private static void awaitWaiting(@NotNull final IncrementalQueryEngine engine, final int expected)
            throws InterruptedException {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
        while (engine.waitingTasks() != expected && System.nanoTime() < deadline) {
            Thread.sleep(1L);
        }
        assertThat(engine.waitingTasks()).as("waiter did not park").isEqualTo(expected);
    }

    /**
     * Returns the exact throwable produced by a failed future within the test deadline.
     *
     * @param future the future expected to fail
     * @return its exact task throwable
     * @throws Exception if waiting itself fails unexpectedly
     */
    @NotNull
    private static Throwable failure(@NotNull final Future<?> future) throws Exception {
        try {
            future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            throw new AssertionError("future completed successfully");
        } catch (final ExecutionException failure) {
            return failure.getCause();
        }
    }

    /**
     * Awaits a test latch with a hard bound inside loader code.
     *
     * @param latch the latch to await
     */
    private static void await(@NotNull final CountDownLatch latch) {
        try {
            if (!latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                throw new AssertionError("timed out waiting for test latch");
            }
        } catch (final InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new AssertionError("test loader interrupted", failure);
        }
    }
}
