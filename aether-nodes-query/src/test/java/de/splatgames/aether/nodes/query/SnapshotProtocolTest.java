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

import de.splatgames.aether.nodes.pipeline.query.InputDef;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies writer preference, cancellation, closure and bounded uninterruptible gate waits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class SnapshotProtocolTest {

    /**
     * Maximum wait for every thread, latch and state poll in this test class.
     */
    private static final Duration TEST_TIMEOUT = Duration.ofSeconds(60);

    @Test
    @DisplayName("timed update on a held snapshot cancels the revision and returns false")
    void timesOutBehindHeldSnapshot() {
        final AtomicBoolean callback = new AtomicBoolean();
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(engine.tryUpdate(writer -> callback.set(true), Duration.ofMillis(50))).isFalse();
                assertAll(
                        () -> assertThat(callback).isFalse(),
                        () -> assertThat(engine.revision()).isEqualTo(1L),
                        () -> assertThat(snapshot.cancelReason()).isEqualTo(CancelReason.NEW_REVISION));
            }
        }
    }

    @Test
    @DisplayName("timed updates validate zero-wait and saturating-duration behavior")
    void handlesTimedUpdateBoundaries() {
        final AtomicLong callbacks = new AtomicLong();
        final InputDef<String, Integer> input = InputDef.of("input");
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            assertThat(engine.tryUpdate(writer -> {
                callbacks.incrementAndGet();
                writer.set(input, "k", 1);
            }, Duration.ZERO)).isTrue();
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(engine.tryUpdate(writer -> callbacks.incrementAndGet(), Duration.ZERO)).isFalse();
                assertThat(snapshot.cancelReason()).isEqualTo(CancelReason.NEW_REVISION);
            }
            assertThat(engine.tryUpdate(
                    writer -> callbacks.incrementAndGet(), Duration.ofSeconds(Long.MAX_VALUE))).isTrue();

            assertAll(
                    () -> assertThat(callbacks).hasValue(2L),
                    () -> assertThat(engine.revision()).isEqualTo(2L));
        }
    }

    @Test
    @DisplayName("provider polling observes a waiting writer and releases its snapshot")
    void cancelsLongRunningProvider() throws InterruptedException {
        final CountDownLatch entered = new CountDownLatch(1);
        final AtomicReference<Throwable> observed = new AtomicReference<>();
        final QueryDef<String, Integer> query = QueryDef.of("loop", (context, key) -> {
            entered.countDown();
            long iteration = 0L;
            while (true) {
                if ((iteration & 4_095L) == 0L) {
                    context.checkCancelled();
                }
                iteration++;
            }
        });
        final InputDef<String, Integer> input = InputDef.of("input");
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            final Snapshot snapshot = engine.snapshot();
            final Thread reader = Thread.ofVirtual().start(() -> {
                try (snapshot) {
                    snapshot.get(query, "k");
                } catch (final Throwable failure) {
                    observed.set(failure);
                }
            });
            try {
                await(entered, "provider did not start");
                engine.update(writer -> writer.set(input, "k", 1));
                join(reader, "reader did not stop after revision cancellation");

                assertThat(observed.get()).isSameAs(QueryCancelledException.of(CancelReason.NEW_REVISION));
            } finally {
                snapshot.close();
                if (reader.isAlive()) {
                    engine.tryUpdate(writer -> { }, Duration.ZERO);
                }
                join(reader, "reader cleanup did not finish");
            }
        }
    }

    @Test
    @DisplayName("throwing update callback applies nothing after waiting snapshot releases")
    void abandonsThrowingCallback() throws InterruptedException {
        final CountDownLatch cancelled = new CountDownLatch(1);
        final AtomicReference<Throwable> observed = new AtomicReference<>();
        final InputDef<String, Integer> input = InputDef.of("input");
        final IncrementalQueryListener listener = new IncrementalQueryListener() {
            /* Signals acquisition of writer ownership. */
            @Override
            @SuppressWarnings("RequireJavadocPresent")
            public void cancelled(final long revision, @NotNull final CancelReason reason) {
                if (reason == CancelReason.NEW_REVISION) {
                    cancelled.countDown();
                }
            }
        };
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().listener(listener).build()) {
            final Snapshot snapshot = engine.snapshot();
            final Thread writer = Thread.ofVirtual().start(() -> {
                try {
                    engine.update(changes -> {
                        changes.set(input, "k", 1);
                        throw new IllegalArgumentException("callback");
                    });
                } catch (final Throwable failure) {
                    observed.set(failure);
                }
            });
            try {
                await(cancelled, "writer did not acquire the gate");
                snapshot.close();
                join(writer, "throwing writer did not return");

                assertAll(
                        () -> assertThat(observed.get()).isInstanceOf(IllegalArgumentException.class)
                                .hasMessage("callback"),
                        () -> assertThat(engine.revision()).isEqualTo(1L));
                try (Snapshot fresh = engine.snapshot()) {
                    assertThat(fresh.inputOrNull(input, "k")).isNull();
                    assertThat(fresh.isCancelled()).isFalse();
                }
            } finally {
                snapshot.close();
                join(writer, "throwing writer cleanup did not finish");
            }
        }
    }

    @Test
    @DisplayName("two writers serialize and second callback sees first revision")
    void serializesWriters() throws InterruptedException {
        final InputDef<String, Integer> input = InputDef.of("input");
        final CountDownLatch firstEntered = new CountDownLatch(1);
        final CountDownLatch releaseFirst = new CountDownLatch(1);
        final AtomicLong secondObservedRevision = new AtomicLong();
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            final Thread first = Thread.ofVirtual().start(() -> engine.update(writer -> {
                firstEntered.countDown();
                awaitUnchecked(releaseFirst);
                writer.set(input, "first", 1);
            }));
            try {
                await(firstEntered, "first writer callback did not start");
                final Thread second = Thread.ofVirtual().start(() -> engine.update(writer -> {
                    secondObservedRevision.set(engine.revision());
                    writer.set(input, "second", 2);
                }));
                try {
                    releaseFirst.countDown();
                    join(first, "first writer did not finish");
                    join(second, "second writer did not finish");

                    assertAll(
                            () -> assertThat(secondObservedRevision).hasValue(2L),
                            () -> assertThat(engine.revision()).isEqualTo(3L));
                } finally {
                    releaseFirst.countDown();
                    join(second, "second writer cleanup did not finish");
                }
            } finally {
                releaseFirst.countDown();
                join(first, "first writer cleanup did not finish");
            }
        }
    }

    @Test
    @DisplayName("interrupted snapshot opener waits for a writer and restores its flag")
    void restoresInterruptedSnapshotWait() throws InterruptedException {
        final CountDownLatch writerEntered = new CountDownLatch(1);
        final CountDownLatch releaseWriter = new CountDownLatch(1);
        final AtomicBoolean interruptedAfter = new AtomicBoolean();
        final AtomicLong openedRevision = new AtomicLong();
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            final Thread writer = Thread.ofVirtual().start(() -> engine.update(changes -> {
                writerEntered.countDown();
                awaitUnchecked(releaseWriter);
            }));
            try {
                await(writerEntered, "writer callback did not start");
                final Thread opener = Thread.ofVirtual().start(() -> {
                    Thread.currentThread().interrupt();
                    try (Snapshot snapshot = engine.snapshot()) {
                        openedRevision.set(snapshot.revision());
                    }
                    interruptedAfter.set(Thread.currentThread().isInterrupted());
                });
                try {
                    awaitWaitingOpener(engine);
                } finally {
                    releaseWriter.countDown();
                    join(writer, "writer did not finish");
                    join(opener, "interrupted opener did not finish");
                }

                assertAll(
                        () -> assertThat(openedRevision).hasValue(1L),
                        () -> assertThat(interruptedAfter).isTrue());
            } finally {
                releaseWriter.countDown();
                join(writer, "writer cleanup did not finish");
            }
        }
    }

    @Test
    @DisplayName("waiting writer has preference over a later snapshot opener")
    void givesWriterPreference() throws InterruptedException {
        final CountDownLatch cancelled = new CountDownLatch(1);
        final AtomicLong openedRevision = new AtomicLong();
        final InputDef<String, Integer> input = InputDef.of("input");
        final IncrementalQueryListener listener = new IncrementalQueryListener() {
            /* Signals writer acquisition. */
            @Override
            @SuppressWarnings("RequireJavadocPresent")
            public void cancelled(final long revision, @NotNull final CancelReason reason) {
                if (reason == CancelReason.NEW_REVISION) {
                    cancelled.countDown();
                }
            }
        };
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().listener(listener).build()) {
            final Snapshot held = engine.snapshot();
            final Thread writer = Thread.ofVirtual().start(() ->
                    engine.update(changes -> changes.set(input, "k", 1)));
            try {
                await(cancelled, "writer did not begin waiting");
                final Thread opener = Thread.ofVirtual().start(() -> {
                    try (Snapshot snapshot = engine.snapshot()) {
                        openedRevision.set(snapshot.revision());
                    }
                });
                try {
                    awaitWaitingOpener(engine);
                    held.close();
                    join(writer, "preferred writer did not finish");
                    join(opener, "later opener did not finish");

                    assertThat(openedRevision).hasValue(2L);
                } finally {
                    held.close();
                    join(writer, "preferred writer cleanup did not finish");
                    join(opener, "later opener cleanup did not finish");
                }
            } finally {
                held.close();
                join(writer, "writer cleanup did not finish");
            }
        }
    }

    @Test
    @DisplayName("close rejects an opener that was already waiting behind a writer")
    void rejectsOpenerAlreadyBlockedWhenCloseBegins() throws InterruptedException {
        final AtomicReference<Throwable> writerFailure = new AtomicReference<>();
        final AtomicReference<Throwable> openerFailure = new AtomicReference<>();
        final IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
        final Snapshot held = engine.snapshot();
        final Thread writer = Thread.ofVirtual().start(() -> {
            try {
                engine.update(changes -> { });
            } catch (final Throwable failure) {
                writerFailure.set(failure);
            }
        });
        try {
            awaitReason(held, CancelReason.NEW_REVISION);
            final Thread opener = Thread.ofVirtual().start(() -> {
                try {
                    final Snapshot opened = engine.snapshot();
                    opened.close();
                } catch (final Throwable failure) {
                    openerFailure.set(failure);
                }
            });
            try {
                awaitWaitingOpener(engine);
                final Thread closer = Thread.ofVirtual().start(engine::close);
                try {
                    join(opener, "opener did not reject closure");
                    join(writer, "waiting writer did not reject closure");
                    assertAll(
                            () -> assertThat(openerFailure.get()).isInstanceOf(IllegalStateException.class)
                                    .hasMessage("the incremental query engine is closed"),
                            () -> assertThat(writerFailure.get()).isInstanceOf(IllegalStateException.class)
                                    .hasMessage("the incremental query engine is closed"));
                    held.close();
                    join(closer, "close did not finish after held snapshot release");
                } finally {
                    held.close();
                    join(opener, "opener cleanup did not finish");
                    join(writer, "writer cleanup did not finish");
                    join(closer, "closer cleanup did not finish");
                }
            } finally {
                held.close();
                join(opener, "opener outer cleanup did not finish");
            }
        } finally {
            held.close();
            join(writer, "writer outer cleanup did not finish");
            engine.close();
        }
    }

    @Test
    @DisplayName("closing a snapshot defers gate release while its root read is in flight")
    void defersReleaseForInFlightRead() throws InterruptedException {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicReference<Integer> result = new AtomicReference<>();
        final QueryDef<String, Integer> query = QueryDef.of("blocking", (context, key) -> {
            entered.countDown();
            awaitUnchecked(release);
            return 7;
        });
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            final Snapshot snapshot = engine.snapshot();
            final Thread reader = Thread.ofVirtual().start(() -> result.set(snapshot.get(query, "k")));
            try {
                await(entered, "provider did not block");
                snapshot.close();
                assertThat(engine.openSnapshots()).isEqualTo(1);
                release.countDown();
                join(reader, "in-flight read did not finish");

                assertAll(
                        () -> assertThat(result.get()).isEqualTo(7),
                        () -> assertThat(engine.openSnapshots()).isZero());
            } finally {
                snapshot.close();
                release.countDown();
                join(reader, "in-flight reader cleanup did not finish");
            }
        }
    }

    @Test
    @DisplayName("close waits when its caller holds a snapshot until another thread releases it")
    void waitsWhenCloserHoldsSnapshot() throws InterruptedException {
        final CountDownLatch opened = new CountDownLatch(1);
        final CountDownLatch finished = new CountDownLatch(1);
        final AtomicReference<Snapshot> held = new AtomicReference<>();
        final IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
        final Thread closer = Thread.ofVirtual().start(() -> {
            final Snapshot snapshot = engine.snapshot();
            held.set(snapshot);
            opened.countDown();
            engine.close();
            finished.countDown();
        });
        try {
            await(opened, "closer did not open its snapshot");
            final Snapshot snapshot = held.get();
            awaitReason(snapshot, CancelReason.CLOSED);
            assertAll(
                    () -> assertThat(closer.isAlive()).isTrue(),
                    () -> assertThat(finished.getCount()).isEqualTo(1L));
            snapshot.close();
            await(finished, "close did not finish after another thread released the snapshot");
            join(closer, "closer did not stop after snapshot release");
        } finally {
            final Snapshot snapshot = held.get();
            if (snapshot != null) {
                snapshot.close();
            }
            join(closer, "closer cleanup did not finish");
            engine.close();
        }
    }

    @Test
    @DisplayName("close waits for an open snapshot and supplies CLOSED cancellation")
    void closeWaitsForSnapshot() throws InterruptedException {
        final QueryDef<String, Integer> query = QueryDef.of("value", (context, key) -> 7);
        final IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
        final Snapshot snapshot = engine.snapshot();
        try (snapshot) {
            assertThat(snapshot.get(query, "k")).isEqualTo(7);
            final Thread closer = Thread.ofVirtual().start(engine::close);
            try {
                awaitReason(snapshot, CancelReason.CLOSED);
                assertAll(
                        () -> assertThat(closer.isAlive()).isTrue(),
                        () -> assertThatThrownBy(() -> snapshot.get(query, "k"))
                                .isSameAs(QueryCancelledException.of(CancelReason.CLOSED)));
                snapshot.close();
                join(closer, "close did not finish after snapshot release");
                assertAll(
                        () -> assertThat(engine.openSnapshots()).isZero(),
                        () -> assertThat(snapshot.cancelReason()).isEqualTo(CancelReason.CLOSED),
                        () -> assertThat(engine.revision()).isEqualTo(1L),
                        () -> assertThat(engine.statistics().liveMemos()).isZero());
            } finally {
                snapshot.close();
                try {
                    join(closer, "closer cleanup did not finish");
                } finally {
                    engine.close();
                }
            }
        }
    }

    @Test
    @DisplayName("close aborts a writer waiting for an older snapshot")
    void closeAbortsWaitingWriter() throws InterruptedException {
        final CountDownLatch writerOwned = new CountDownLatch(1);
        final CountDownLatch closeStarted = new CountDownLatch(1);
        final AtomicReference<Throwable> writerFailure = new AtomicReference<>();
        final IncrementalQueryListener listener = new IncrementalQueryListener() {
            /* Signals writer ownership. */
            @Override
            @SuppressWarnings("RequireJavadocPresent")
            public void cancelled(final long revision, @NotNull final CancelReason reason) {
                if (reason == CancelReason.NEW_REVISION) {
                    writerOwned.countDown();
                } else if (reason == CancelReason.CLOSED) {
                    closeStarted.countDown();
                }
            }
        };
        final IncrementalQueryEngine engine = IncrementalQueryEngine.builder().listener(listener).build();
        final Snapshot snapshot = engine.snapshot();
        final Thread writer = Thread.ofVirtual().start(() -> {
            try {
                engine.update(changes -> { });
            } catch (final Throwable failure) {
                writerFailure.set(failure);
            }
        });
        try {
            await(writerOwned, "writer did not begin waiting");
            final Thread closer = Thread.ofVirtual().start(engine::close);
            try {
                await(closeStarted, "close did not begin");
                snapshot.close();
                join(writer, "waiting writer did not abort");
                join(closer, "close did not complete");

                assertAll(
                        () -> assertThat(writerFailure.get()).isInstanceOf(IllegalStateException.class)
                                .hasMessage("the incremental query engine is closed"),
                        () -> assertThat(snapshot.cancelReason()).isEqualTo(CancelReason.NEW_REVISION));
            } finally {
                snapshot.close();
                join(writer, "waiting writer cleanup did not finish");
                join(closer, "closer cleanup did not finish");
            }
        } finally {
            snapshot.close();
            join(writer, "writer cleanup did not finish");
            engine.close();
        }
    }

    @Test
    @DisplayName("interrupted writer wait restores interrupt status before return")
    void restoresInterruptStatus() throws InterruptedException {
        final AtomicBoolean interruptedAfter = new AtomicBoolean();
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            final Snapshot snapshot = engine.snapshot();
            final Thread writer = Thread.ofVirtual().start(() -> {
                Thread.currentThread().interrupt();
                engine.tryUpdate(changes -> { }, Duration.ofMillis(50));
                interruptedAfter.set(Thread.currentThread().isInterrupted());
            });
            try {
                join(writer, "interrupted timed writer did not return");
                assertThat(interruptedAfter).isTrue();
            } finally {
                snapshot.close();
                join(writer, "interrupted writer cleanup did not finish");
            }
        }
    }

    @Test
    @DisplayName("writer waiting events report bounded elapsed wait and open count")
    void reportsWriterWaiting() {
        final List<String> events = Collections.synchronizedList(new ArrayList<>());
        final IncrementalQueryListener listener = new IncrementalQueryListener() {
            /* Records each complete writer wait interval. */
            @Override
            @SuppressWarnings("RequireJavadocPresent")
            public void writerWaiting(final long revision, final int openSnapshots, final long waitedNanos) {
                events.add(revision + ":" + openSnapshots + ":" + waitedNanos);
            }
        };
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
                .listener(listener).writerWaitingInterval(1_000_000L).build()) {
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.revision()).isEqualTo(1L);
                assertThat(engine.tryUpdate(changes -> { }, Duration.ofMillis(50))).isFalse();
            }
            assertThat(events).isNotEmpty();
            final String[] first = events.getFirst().split(":", -1);
            assertAll(
                    () -> assertThat(first[0]).isEqualTo("1"),
                    () -> assertThat(first[1]).isEqualTo("1"),
                    () -> assertThat(Long.parseLong(first[2])).isPositive());
        }
    }

    @Test
    @DisplayName("lifecycle calls from update callback fail immediately with literal message")
    void rejectsCallbackReentrancy() {
        final String message = "snapshot, update, tryUpdate and close must not be called from an update callback";
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> assertAll(
                    () -> assertThatIllegalStateException().isThrownBy(engine::snapshot).withMessage(message),
                    () -> assertThatIllegalStateException()
                            .isThrownBy(() -> engine.update(changes -> { })).withMessage(message),
                    () -> assertThatIllegalStateException()
                            .isThrownBy(() -> engine.tryUpdate(changes -> { }, Duration.ZERO)).withMessage(message),
                    () -> assertThatIllegalStateException().isThrownBy(engine::close).withMessage(message)));
        }
    }

    @Test
    @DisplayName("writer-thread listener re-entry fails fast and disables the listener")
    void rejectsWriterListenerReentrancy() {
        final AtomicReference<IncrementalQueryEngine> owner = new AtomicReference<>();
        final AtomicInteger calls = new AtomicInteger();
        final List<String> failures = Collections.synchronizedList(new ArrayList<>());
        final IncrementalQueryListener listener = new IncrementalQueryListener() {
            /* Verifies every guarded lifecycle operation before disabling this registration. */
            @Override
            @SuppressWarnings("RequireJavadocPresent")
            public void cancelled(final long revision, @NotNull final CancelReason reason) {
                if (reason == CancelReason.NEW_REVISION) {
                    calls.incrementAndGet();
                    final IncrementalQueryEngine engine = Objects.requireNonNull(owner.get(), "engine");
                    try {
                        engine.snapshot();
                    } catch (final IllegalStateException failure) {
                        failures.add(failure.getMessage());
                    }
                    try {
                        engine.update(changes -> { });
                    } catch (final IllegalStateException failure) {
                        failures.add(failure.getMessage());
                    }
                    try {
                        engine.tryUpdate(changes -> { }, Duration.ZERO);
                    } catch (final IllegalStateException failure) {
                        failures.add(failure.getMessage());
                    }
                    try {
                        engine.close();
                    } catch (final IllegalStateException failure) {
                        failures.add(failure.getMessage());
                    }
                    throw new IllegalStateException("disable listener");
                }
            }
        };
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().listener(listener).build()) {
            owner.set(engine);
            engine.update(changes -> { });
            engine.update(changes -> { });

            assertAll(
                    () -> assertThat(calls).hasValue(1),
                    () -> assertThat(failures).containsExactly(
                            "snapshot, update, tryUpdate and close must not be called from an update callback",
                            "snapshot, update, tryUpdate and close must not be called from an update callback",
                            "snapshot, update, tryUpdate and close must not be called from an update callback",
                            "snapshot, update, tryUpdate and close must not be called from an update callback"));
        }
    }

    @Test
    @DisplayName("closed engine rejects reads and updates and concurrent close calls both finish")
    void closesIdempotentlyAcrossThreads() throws InterruptedException {
        final IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
        final Snapshot snapshot = engine.snapshot();
        final Thread first = Thread.ofVirtual().start(engine::close);
        final Thread second = Thread.ofVirtual().start(engine::close);
        try {
            snapshot.close();
            join(first, "first close did not finish");
            join(second, "second close did not finish");

            assertAll(
                    () -> assertThatIllegalStateException().isThrownBy(engine::snapshot)
                            .withMessage("the incremental query engine is closed"),
                    () -> assertThatIllegalStateException().isThrownBy(() -> engine.update(changes -> { }))
                            .withMessage("the incremental query engine is closed"),
                    () -> assertThatIllegalStateException()
                            .isThrownBy(() -> engine.tryUpdate(changes -> { }, Duration.ZERO))
                            .withMessage("the incremental query engine is closed"),
                    () -> {
                        try (IncrementalQueryEngine validationEngine = IncrementalQueryEngine.builder().build()) {
                            assertThatIllegalArgumentException()
                                    .isThrownBy(() -> validationEngine.tryUpdate(
                                            changes -> { }, Duration.ofNanos(-1L)))
                                    .withMessage("timeout must not be negative: PT-0.000000001S");
                        }
                    });
        } finally {
            snapshot.close();
            join(first, "first closer cleanup did not finish");
            join(second, "second closer cleanup did not finish");
            engine.close();
        }
    }

    /**
     * Awaits one latch with the class-wide bound.
     *
     * @param latch the latch to await
     * @param failureMessage the assertion message on timeout
     * @throws InterruptedException if the test thread is interrupted
     */
    private static void await(@NotNull final CountDownLatch latch,
                              @NotNull final String failureMessage) throws InterruptedException {
        assertThat(latch.await(TEST_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)).as(failureMessage).isTrue();
    }

    /**
     * Awaits one latch from a worker that cannot throw a checked exception.
     *
     * @param latch the latch to await
     */
    private static void awaitUnchecked(@NotNull final CountDownLatch latch) {
        boolean interrupted = false;
        try {
            while (true) {
                try {
                    if (!latch.await(TEST_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)) {
                        throw new AssertionError("worker latch timed out");
                    }
                    return;
                } catch (final InterruptedException ignored) {
                    interrupted = true;
                }
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * Joins one worker with the class-wide bound and asserts termination.
     *
     * @param thread the worker to join
     * @param failureMessage the assertion message on timeout
     * @throws InterruptedException if the test thread is interrupted
     */
    private static void join(@NotNull final Thread thread,
                             @NotNull final String failureMessage) throws InterruptedException {
        thread.join(TEST_TIMEOUT);
        assertThat(thread.isAlive()).as(failureMessage).isFalse();
    }

    /**
     * Polls the package-private writer-preference seam with a fixed deadline.
     *
     * @param engine the engine whose opener count is observed
     */
    private static void awaitWaitingOpener(@NotNull final IncrementalQueryEngine engine) {
        final long deadline = System.nanoTime() + TEST_TIMEOUT.toNanos();
        while (engine.waitingOpeners() == 0 && System.nanoTime() < deadline) {
            Thread.onSpinWait();
        }
        assertThat(engine.waitingOpeners()).as("snapshot opener did not block behind writer").isEqualTo(1);
    }

    /**
     * Polls a snapshot cancellation reason with a fixed deadline.
     *
     * @param snapshot the snapshot to observe
     * @param expected the expected cancellation reason
     */
    private static void awaitReason(@NotNull final Snapshot snapshot, @NotNull final CancelReason expected) {
        final long deadline = System.nanoTime() + TEST_TIMEOUT.toNanos();
        while (snapshot.cancelReason() == null && System.nanoTime() < deadline) {
            Thread.onSpinWait();
        }
        assertThat(snapshot.cancelReason()).isEqualTo(expected);
    }
}
