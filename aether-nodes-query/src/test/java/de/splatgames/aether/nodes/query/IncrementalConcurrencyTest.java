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

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.CycleStrategy;
import de.splatgames.aether.nodes.pipeline.query.InputDef;
import de.splatgames.aether.nodes.pipeline.query.QueryCycle;
import de.splatgames.aether.nodes.pipeline.query.QueryCycleException;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryFailedException;
import de.splatgames.aether.nodes.pipeline.query.engine.ScheduleHook;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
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
 * Verifies concurrent snapshots, waiter hand-over and cross-task cycle retry behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class IncrementalConcurrencyTest {

    /**
     * Bound for every future and coordination wait.
     */
    private static final long TIMEOUT_SECONDS = 60L;

    @Test
    @DisplayName("concurrent snapshots share one provider execution and exact value")
    void concurrentSnapshotsShareOneExecution() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch waiterParking = new CountDownLatch(1);
        final AtomicInteger calls = new AtomicInteger();
        final Box value = new Box(42);
        final QueryDef<String, Box> query = QueryDef.of("shared", (context, key) -> {
            calls.incrementAndGet();
            entered.countDown();
            await(waiterParking);
            return value;
        });
        final IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
                .scheduleHook((point, key) -> {
                    if (point == ScheduleHook.Point.WAIT_PARKING) {
                        waiterParking.countDown();
                    }
                })
                .build();
        try (engine; Snapshot first = engine.snapshot(); Snapshot second = engine.snapshot();
             ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Box> owner = executor.submit(() -> first.get(query, "k"));
            require(entered, "owner did not enter");
            final Future<Box> waiter = executor.submit(() -> second.get(query, "k"));
            assertAll(
                    () -> assertThat(owner.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isSameAs(value),
                    () -> assertThat(waiter.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isSameAs(value),
                    () -> assertThat(calls).hasValue(1),
                    () -> assertThat(engine.waitingTasks()).isZero());
        }
    }

    @Test
    @DisplayName("uncancelled waiter retries after owner request cancellation")
    void waiterComputesAfterOwnerRequestCancelled() throws Exception {
        final CountDownLatch firstEntered = new CountDownLatch(1);
        final CountDownLatch waiterParking = new CountDownLatch(1);
        final CountDownLatch releaseFirst = new CountDownLatch(1);
        final AtomicInteger calls = new AtomicInteger();
        final QueryDef<String, Integer> query = QueryDef.of("shared", (context, key) -> {
            final int call = calls.incrementAndGet();
            if (call == 1) {
                firstEntered.countDown();
                await(releaseFirst);
            }
            return call;
        });
        final CancellationSource ownerRequest = CancellationSource.create();
        final IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
                .scheduleHook((point, key) -> {
                    if (point == ScheduleHook.Point.WAIT_PARKING) {
                        waiterParking.countDown();
                    }
                })
                .build();
        try (ownerRequest; engine; Snapshot ownerSnapshot = engine.snapshot(ownerRequest.token());
             Snapshot waiterSnapshot = engine.snapshot();
             ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Integer> owner = executor.submit(() -> ownerSnapshot.get(query, "k"));
            require(firstEntered, "owner did not enter");
            final Future<Integer> waiter = executor.submit(() -> waiterSnapshot.get(query, "k"));
            require(waiterParking, "waiter did not park");
            ownerRequest.cancel();
            releaseFirst.countDown();

            assertAll(
                    () -> assertThat(failure(owner)).isSameAs(
                            QueryCancelledException.of(CancelReason.REQUESTED)),
                    () -> assertThat(waiter.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo(2),
                    () -> assertThat(calls).hasValue(2),
                    () -> assertThat(engine.statistics().cancellations()).isEqualTo(1L),
                    () -> assertThat(engine.waitingTasks()).isZero());
        }
    }

    @Test
    @DisplayName("parked waiter observes its own request cancellation")
    void parkedWaiterObservesOwnRequestCancellation() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch parking = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final QueryDef<String, Integer> query = QueryDef.of("shared", (context, key) -> {
            entered.countDown();
            await(release);
            return 7;
        });
        final CancellationSource waiterRequest = CancellationSource.create();
        final IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
                .waitPollNanos(1_000_000L)
                .scheduleHook((point, key) -> {
                    if (point == ScheduleHook.Point.WAIT_PARKING) {
                        parking.countDown();
                    }
                })
                .build();
        try (waiterRequest; engine; Snapshot ownerSnapshot = engine.snapshot();
             Snapshot waiterSnapshot = engine.snapshot(waiterRequest.token());
             ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Integer> owner = executor.submit(() -> ownerSnapshot.get(query, "k"));
            require(entered, "owner did not enter");
            final Future<Integer> waiter = executor.submit(() -> waiterSnapshot.get(query, "k"));
            require(parking, "waiter did not park");
            waiterRequest.cancel();
            assertThat(failure(waiter)).isSameAs(QueryCancelledException.of(CancelReason.REQUESTED));
            release.countDown();
            assertAll(
                    () -> assertThat(owner.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo(7),
                    () -> assertThat(engine.waitingTasks()).isZero());
        } finally {
            release.countDown();
        }
    }

    @Test
    @DisplayName("provider failure is recreated with waiter frames and the same cause")
    void failureIsHandedOverWithWaiterFrames() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch parking = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final IllegalArgumentException cause = new IllegalArgumentException("boom");
        final QueryDef<String, Integer> shared = QueryDef.of("shared", (context, key) -> {
            entered.countDown();
            await(release);
            throw cause;
        });
        final QueryDef<String, Integer> ownerRoot = QueryDef.of(
                "owner", (context, key) -> context.get(shared, key));
        final QueryDef<String, Integer> waiterRoot = QueryDef.of(
                "waiter", (context, key) -> context.get(shared, key));
        final IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
                .scheduleHook((point, key) -> {
                    if (point == ScheduleHook.Point.WAIT_PARKING) {
                        parking.countDown();
                    }
                })
                .build();
        try (engine; Snapshot first = engine.snapshot(); Snapshot second = engine.snapshot();
             ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Integer> owner = executor.submit(() -> first.get(ownerRoot, "k"));
            require(entered, "owner did not enter");
            final Future<Integer> waiter = executor.submit(() -> second.get(waiterRoot, "k"));
            require(parking, "waiter did not park");
            release.countDown();
            final QueryFailedException ownerFailure = (QueryFailedException) failure(owner);
            final QueryFailedException waiterFailure = (QueryFailedException) failure(waiter);
            assertAll(
                    () -> assertThat(ownerFailure.getCause()).isSameAs(cause),
                    () -> assertThat(waiterFailure.getCause()).isSameAs(cause),
                    () -> assertThat(ownerFailure.frames())
                            .extracting(frame -> frame.description())
                            .containsExactly("owner(k)", "shared(k)"),
                    () -> assertThat(waiterFailure.frames())
                            .extracting(frame -> frame.description())
                            .containsExactly("waiter(k)", "shared(k)"),
                    () -> assertThat(waiterFailure).isNotSameAs(ownerFailure));
        } finally {
            release.countDown();
        }
    }

    @Test
    @DisplayName("owner error is handed to a waiter by identity")
    void errorIsHandedOverUnchanged() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch parking = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final AssertionError error = new AssertionError("boom");
        final QueryDef<String, Integer> query = QueryDef.of("shared", (context, key) -> {
            entered.countDown();
            await(release);
            throw error;
        });
        final IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
                .scheduleHook((point, key) -> {
                    if (point == ScheduleHook.Point.WAIT_PARKING) {
                        parking.countDown();
                    }
                })
                .build();
        try (engine; Snapshot first = engine.snapshot(); Snapshot second = engine.snapshot();
             ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Integer> owner = executor.submit(() -> first.get(query, "k"));
            require(entered, "owner did not enter");
            final Future<Integer> waiter = executor.submit(() -> second.get(query, "k"));
            require(parking, "waiter did not park");
            release.countDown();
            assertAll(
                    () -> assertThat(failure(owner)).isSameAs(error),
                    () -> assertThat(failure(waiter)).isSameAs(error),
                    () -> assertThat(engine.inspect(query, "k").state()).isEqualTo("EMPTY"));
        } finally {
            release.countDown();
        }
    }

    @Test
    @DisplayName("owner error restores every field of a stale memo")
    void errorRestoresStaleMemoMetadata() throws Exception {
        final InputDef<String, Integer> input = InputDef.of("input");
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch parking = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicBoolean throwError = new AtomicBoolean();
        final AssertionError error = new AssertionError("boom");
        final QueryDef<String, Integer> query = QueryDef.of("shared", (context, key) -> {
            final int value = context.input(input, key);
            if (throwError.get()) {
                entered.countDown();
                await(release);
                throw error;
            }
            return value;
        });
        final IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
                .scheduleHook((point, key) -> {
                    if (point == ScheduleHook.Point.WAIT_PARKING) {
                        parking.countDown();
                    }
                })
                .build();
        try (engine) {
            engine.update(writer -> writer.set(input, "k", 1, Durability.LOW));
            final MemoInfo before;
            try (Snapshot initial = engine.snapshot()) {
                assertThat(initial.get(query, "k")).isEqualTo(1);
                before = engine.inspect(query, "k");
            }
            engine.update(writer -> writer.set(input, "k", 2, Durability.LOW));
            throwError.set(true);
            try (Snapshot first = engine.snapshot(); Snapshot second = engine.snapshot();
                 ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
                final Future<Integer> owner = executor.submit(() -> first.get(query, "k"));
                require(entered, "owner did not enter");
                final Future<Integer> waiter = executor.submit(() -> second.get(query, "k"));
                require(parking, "waiter did not park");
                release.countDown();
                final Throwable ownerFailure = failure(owner);
                final Throwable waiterFailure = failure(waiter);
                final MemoInfo after = engine.inspect(query, "k");
                assertAll(
                        () -> assertThat(ownerFailure).isSameAs(error),
                        () -> assertThat(waiterFailure).isSameAs(error),
                        () -> assertThat(after.state()).isEqualTo("MEMO"),
                        () -> assertThat(after.changedAt()).isEqualTo(before.changedAt()),
                        () -> assertThat(after.verifiedAt()).isEqualTo(before.verifiedAt()),
                        () -> assertThat(after.durability()).isEqualTo(before.durability()),
                        () -> assertThat(after.dependencies()).isEqualTo(before.dependencies()));
            }
        } finally {
            release.countDown();
        }
    }

    @Test
    @DisplayName("interrupted waiter keeps waiting and restores its interrupt flag")
    void interruptedWaiterKeepsWaitingAndFlag() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch parking = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicReference<Thread> waiterThread = new AtomicReference<>();
        final AtomicBoolean interrupted = new AtomicBoolean();
        final QueryDef<String, Integer> query = QueryDef.of("shared", (context, key) -> {
            entered.countDown();
            await(release);
            return 7;
        });
        final IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
                .waitPollNanos(Long.MAX_VALUE)
                .scheduleHook((point, key) -> {
                    if (point == ScheduleHook.Point.WAIT_PARKING) {
                        parking.countDown();
                    }
                })
                .build();
        try (engine; Snapshot first = engine.snapshot(); Snapshot second = engine.snapshot();
             ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Integer> owner = executor.submit(() -> first.get(query, "k"));
            require(entered, "owner did not enter");
            final Future<Integer> waiter = executor.submit(() -> {
                waiterThread.set(Thread.currentThread());
                final int value = second.get(query, "k");
                interrupted.set(Thread.currentThread().isInterrupted());
                return value;
            });
            require(parking, "waiter did not park");
            java.util.Objects.requireNonNull(waiterThread.get(), "waiter thread").interrupt();
            release.countDown();
            assertAll(
                    () -> assertThat(owner.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo(7),
                    () -> assertThat(waiter.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo(7),
                    () -> assertThat(interrupted).isTrue(),
                    () -> assertThat(engine.waitingTasks()).isZero());
        } finally {
            release.countDown();
        }
    }

    @Test
    @DisplayName("cross-snapshot fail cycle yields and terminates without waiters")
    void crossSnapshotFailCycleYields() throws Exception {
        final CyclicBarrier barrier = new CyclicBarrier(2);
        final AtomicInteger aCalls = new AtomicInteger();
        final AtomicInteger bCalls = new AtomicInteger();
        final AtomicReference<QueryDef<String, Integer>> aRef = new AtomicReference<>();
        final AtomicReference<QueryDef<String, Integer>> bRef = new AtomicReference<>();
        final QueryDef<String, Integer> a = QueryDef.of("a", (context, key) -> {
            awaitFirst(barrier, aCalls);
            return context.get(bRef.get(), key);
        });
        final QueryDef<String, Integer> b = QueryDef.of("b", (context, key) -> {
            awaitFirst(barrier, bCalls);
            return context.get(aRef.get(), key);
        });
        aRef.set(a);
        bRef.set(b);

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot first = engine.snapshot(); Snapshot second = engine.snapshot();
             ExecutorService executor = Executors.newFixedThreadPool(2)) {
            final Future<Integer> fromA = executor.submit(() -> first.get(a, "k"));
            final Future<Integer> fromB = executor.submit(() -> second.get(b, "k"));
            final Throwable aFailure = failure(fromA);
            final Throwable bFailure = failure(fromB);
            assertAll(
                    () -> assertThat(aFailure).isInstanceOf(QueryCycleException.class),
                    () -> assertThat(bFailure).isInstanceOf(QueryCycleException.class),
                    () -> assertThat(((QueryCycleException) aFailure).cycle().normalized())
                            .isEqualTo(((QueryCycleException) bFailure).cycle().normalized()),
                    () -> assertThat(engine.yields()).isGreaterThanOrEqualTo(1L),
                    () -> assertThat(engine.waitingTasks()).isZero());
        }
    }

    @Test
    @DisplayName("cross-snapshot fixpoint cycle converges after yielding")
    void crossSnapshotFixpointCycleConverges() throws Exception {
        final CyclicBarrier barrier = new CyclicBarrier(2);
        final AtomicInteger aCalls = new AtomicInteger();
        final AtomicInteger bCalls = new AtomicInteger();
        final AtomicReference<QueryDef<String, Set<String>>> aRef = new AtomicReference<>();
        final AtomicReference<QueryDef<String, Set<String>>> bRef = new AtomicReference<>();
        final QueryDef<String, Set<String>> a = QueryDef.<String, Set<String>>builder("a", (context, key) -> {
            awaitFirst(barrier, aCalls);
            return union(Set.of("a"), context.get(bRef.get(), key));
        }).cycleStrategy(CycleStrategy.fixpoint(key -> Set.of(), IncrementalConcurrencyTest::union)).build();
        final QueryDef<String, Set<String>> b = QueryDef.<String, Set<String>>builder("b", (context, key) -> {
            awaitFirst(barrier, bCalls);
            return union(Set.of("b"), context.get(aRef.get(), key));
        }).cycleStrategy(CycleStrategy.fixpoint(key -> Set.of(), IncrementalConcurrencyTest::union)).build();
        aRef.set(a);
        bRef.set(b);

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot first = engine.snapshot(); Snapshot second = engine.snapshot();
             ExecutorService executor = Executors.newFixedThreadPool(2)) {
            final Future<Set<String>> fromA = executor.submit(() -> first.get(a, "k"));
            final Future<Set<String>> fromB = executor.submit(() -> second.get(b, "k"));
            assertAll(
                    () -> assertThat(fromA.get(TIMEOUT_SECONDS, TimeUnit.SECONDS))
                            .containsExactlyInAnyOrder("a", "b"),
                    () -> assertThat(fromB.get(TIMEOUT_SECONDS, TimeUnit.SECONDS))
                            .containsExactlyInAnyOrder("a", "b"),
                    () -> assertThat(engine.yields()).isGreaterThanOrEqualTo(1L),
                    () -> assertThat(engine.waitingTasks()).isZero());
        }
    }

    @Test
    @DisplayName("siblings of one root that collide on every parallel attempt converge on an inline attempt")
    void collidingSiblingsConvergeInline() {
        final CyclicBarrier bothClaimed = new CyclicBarrier(2);
        final AtomicBoolean newAttempt = new AtomicBoolean(true);
        final AtomicBoolean leftMeets = new AtomicBoolean();
        final AtomicBoolean rightMeets = new AtomicBoolean();
        final AtomicReference<QueryDef<String, Set<String>>> reference = new AtomicReference<>();
        final QueryDef<String, Set<String>> query = QueryDef
                .<String, Set<String>>builder("reach", (context, node) -> {
                    final AtomicBoolean meets = "left".equals(node) ? leftMeets : rightMeets;
                    if (!"root".equals(node) && meets.getAndSet(false)) {
                        meet(bothClaimed);
                    }
                    Set<String> result = Set.of(node);
                    if ("root".equals(node)) {
                        for (final Set<String> child : context.forkAll(reference.get(), List.of("left", "right"))) {
                            result = union(result, child);
                        }
                        return result;
                    }
                    final String sibling = "left".equals(node) ? "right" : "left";
                    result = union(result, context.get(reference.get(), sibling));
                    return union(result, context.get(reference.get(), "root"));
                })
                .cycleStrategy(CycleStrategy.fixpoint(key -> Set.of(), IncrementalConcurrencyTest::union))
                .build();
        reference.set(query);

        try (ExecutorService children = Executors.newFixedThreadPool(2)) {
            // Only a fan-out through the executor makes both siblings hold their claims before either reads the other.
            final Executor colliding = command -> {
                if (newAttempt.getAndSet(false)) {
                    leftMeets.set(true);
                    rightMeets.set(true);
                }
                children.execute(command);
            };
            try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
                    .executor(colliding)
                    .scheduleHook((point, key) -> {
                        if (point == ScheduleHook.Point.ROOT_RETRY) {
                            newAttempt.set(true);
                        }
                    })
                    .build();
                 Snapshot snapshot = engine.snapshot()) {
                assertAll(
                        () -> assertThat(snapshot.get(query, "root"))
                                .containsExactlyInAnyOrder("root", "left", "right"),
                        () -> assertThat(engine.yields()).isEqualTo(8L),
                        () -> assertThat(engine.waitingTasks()).isZero());
            }
        }
    }

    @Test
    @DisplayName("zero yield limit reports the observed cross-task cycle")
    void zeroYieldLimitReportsObservedCycle() throws Exception {
        final CyclicBarrier barrier = new CyclicBarrier(2);
        final AtomicInteger aCalls = new AtomicInteger();
        final AtomicInteger bCalls = new AtomicInteger();
        final AtomicReference<QueryDef<String, Integer>> aRef = new AtomicReference<>();
        final AtomicReference<QueryDef<String, Integer>> bRef = new AtomicReference<>();
        final QueryDef<String, Integer> a = QueryDef.of("a", (context, key) -> {
            awaitFirst(barrier, aCalls);
            return context.get(bRef.get(), key);
        });
        final QueryDef<String, Integer> b = QueryDef.of("b", (context, key) -> {
            awaitFirst(barrier, bCalls);
            return context.get(aRef.get(), key);
        });
        aRef.set(a);
        bRef.set(b);
        final AtomicInteger events = new AtomicInteger();
        final AtomicReference<CycleStrategy<?, ?>> observedStrategy = new AtomicReference<>();
        final IncrementalQueryListener listener = new IncrementalQueryListener() {
            /* Counts cycle events. */
            @Override
            @SuppressWarnings("RequireJavadocPresent")
            public void cycle(@NotNull final QueryCycle cycle,
                              @NotNull final CycleStrategy<?, ?> headStrategy) {
                observedStrategy.set(headStrategy);
                events.incrementAndGet();
            }
        };

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
                .maxYields(0).listener(listener).build();
             Snapshot first = engine.snapshot(); Snapshot second = engine.snapshot();
             ExecutorService executor = Executors.newFixedThreadPool(2)) {
            final Future<Integer> fromA = executor.submit(() -> first.get(a, "k"));
            final Future<Integer> fromB = executor.submit(() -> second.get(b, "k"));
            final Throwable aFailure = failure(fromA);
            final Throwable bFailure = failure(fromB);
            assertAll(
                    () -> assertThat(aFailure).isInstanceOf(QueryCycleException.class),
                    () -> assertThat(bFailure).isInstanceOf(QueryCycleException.class),
                    () -> assertThat(engine.yields()).isEqualTo(1L),
                    () -> assertThat(engine.statistics().cycles()).isEqualTo(2L),
                    () -> assertThat(events).hasValue(2),
                    () -> assertThat(observedStrategy).hasValue(a.cycleStrategy()),
                    () -> assertThat(engine.waitingTasks()).isZero());
        }
    }

    @Test
    @DisplayName("new revision cancels an owner and every waiter on its claim")
    void newRevisionReleasesOwnerAndWaiters() throws Exception {
        final InputDef<String, Integer> input = InputDef.of("input");
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch parking = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final CountDownLatch cancelled = new CountDownLatch(1);
        final QueryDef<String, Integer> query = QueryDef.of("shared", (context, key) -> {
            entered.countDown();
            await(release);
            return 7;
        });
        final IncrementalQueryListener listener = new IncrementalQueryListener() {
            /* Releases the test when revision cancellation is published. */
            @Override
            @SuppressWarnings("RequireJavadocPresent")
            public void cancelled(final long revision, @NotNull final CancelReason reason) {
                if (reason == CancelReason.NEW_REVISION) {
                    cancelled.countDown();
                }
            }
        };
        final IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
                .listener(listener)
                .scheduleHook((point, key) -> {
                    if (point == ScheduleHook.Point.WAIT_PARKING) {
                        parking.countDown();
                    }
                })
                .build();
        final Snapshot first = engine.snapshot();
        final Snapshot second = engine.snapshot();
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            try {
                final Future<Integer> owner = executor.submit(() -> first.get(query, "k"));
                require(entered, "owner did not enter");
                final Future<Integer> waiter = executor.submit(() -> second.get(query, "k"));
                require(parking, "waiter did not park");
                final Future<Void> writer = executor.submit(() -> {
                    engine.update(changes -> changes.set(input, "k", 2));
                    return null;
                });
                require(cancelled, "revision was not cancelled");
                release.countDown();
                assertAll(
                        () -> assertThat(failure(owner)).isSameAs(
                                QueryCancelledException.of(CancelReason.NEW_REVISION)),
                        () -> assertThat(failure(waiter)).isSameAs(
                                QueryCancelledException.of(CancelReason.NEW_REVISION)));
                first.close();
                second.close();
                assertThat(writer.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isNull();
            } finally {
                release.countDown();
                first.close();
                second.close();
            }
        } finally {
            engine.close();
        }
    }

    @Test
    @DisplayName("fork child hand-over starts owner frames at the child chain position")
    void forkChildHandoverUsesEntryPositions() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch parking = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final IllegalArgumentException cause = new IllegalArgumentException("child failed");
        final InputDef<String, Boolean> runChild = InputDef.of("runChild");
        final QueryDef<Integer, Integer> shared = QueryDef.of("shared", (context, key) -> {
            entered.countDown();
            await(release);
            throw cause;
        });
        final QueryDef<String, Integer> y = QueryDef.of("y", (context, key) ->
                context.input(runChild, key) ? context.forkAll(shared, List.of(1)).get(0) : 0);
        final QueryDef<String, Integer> x = QueryDef.of("x", (context, key) -> context.get(y, key));
        try (ExecutorService childExecutor = Executors.newFixedThreadPool(1);
             IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
                     .executor(childExecutor)
                     .scheduleHook((point, key) -> {
                         if (point == ScheduleHook.Point.WAIT_PARKING) {
                             parking.countDown();
                         }
                     })
                     .build()) {
            engine.update(writer -> writer.set(runChild, "k", false, Durability.LOW));
            try (Snapshot initial = engine.snapshot()) {
                assertThat(initial.get(x, "k")).isZero();
            }
            engine.update(writer -> writer.set(runChild, "k", true, Durability.LOW));
            try (Snapshot first = engine.snapshot(); Snapshot second = engine.snapshot();
                 ExecutorService callers = Executors.newVirtualThreadPerTaskExecutor()) {
                final Future<Integer> owner = callers.submit(() -> first.get(x, "k"));
                require(entered, "fork child did not enter");
                final Future<Integer> waiter = callers.submit(() -> second.get(shared, 1));
                require(parking, "waiter did not park");
                release.countDown();
                final QueryFailedException ownerFailure = (QueryFailedException) failure(owner);
                final QueryFailedException waiterFailure = (QueryFailedException) failure(waiter);
                assertAll(
                        () -> assertThat(ownerFailure.getCause()).isSameAs(cause),
                        () -> assertThat(waiterFailure.getCause()).isSameAs(cause),
                        () -> assertThat(waiterFailure.frames())
                                .extracting(frame -> frame.description())
                                .containsExactly("shared(1)"));
            }
        } finally {
            release.countDown();
        }
    }

    @Test
    @DisplayName("waiter parks on a foreign deep-verification claim without verifying itself")
    void waiterParksOnVerificationClaim() throws Exception {
        final InputDef<String, Integer> input = InputDef.of("input");
        final CountDownLatch reexecutionEntered = new CountDownLatch(1);
        final CountDownLatch parking = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicInteger leafCalls = new AtomicInteger();
        final QueryDef<String, Integer> leaf = QueryDef.of("leaf", (context, key) -> {
            final int value = context.input(input, key);
            if (leafCalls.incrementAndGet() == 2) {
                reexecutionEntered.countDown();
                await(release);
            }
            return value;
        });
        final QueryDef<String, Integer> middle = QueryDef.of(
                "middle", (context, key) -> context.get(leaf, "leaf") + 1);
        final QueryDef<String, Integer> top = QueryDef.of(
                "top", (context, key) -> context.get(middle, "middle") + 1);
        final IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
                .scheduleHook((point, key) -> {
                    if (point == ScheduleHook.Point.WAIT_PARKING && "top".equals(key)) {
                        parking.countDown();
                    }
                })
                .build();
        try (engine) {
            engine.update(writer -> writer.set(input, "leaf", 1, Durability.LOW));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(top, "top")).isEqualTo(3);
            }
            final long before = engine.statistics().deepVerifications();
            engine.update(writer -> writer.set(input, "leaf", 2, Durability.LOW));
            try (Snapshot first = engine.snapshot(); Snapshot second = engine.snapshot();
                 ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
                final Future<Integer> verifier = executor.submit(() -> first.get(top, "top"));
                require(reexecutionEntered, "leaf did not re-execute");
                final Future<Integer> waiter = executor.submit(() -> second.get(top, "top"));
                require(parking, "waiter did not park on top verification");
                release.countDown();
                assertAll(
                        () -> assertThat(verifier.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo(4),
                        () -> assertThat(waiter.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo(4),
                        () -> assertThat(engine.statistics().deepVerifications() - before).isEqualTo(3L));
            }
        } finally {
            release.countDown();
        }
    }

    @Test
    @DisplayName("same-thread provider root re-entry is rejected with the literal contract message")
    void sameThreadRootReadIsRejected() {
        final AtomicReference<Snapshot> snapshotRef = new AtomicReference<>();
        final QueryDef<String, Integer> child = QueryDef.of("child", (context, key) -> 1);
        final QueryDef<String, Integer> root = QueryDef.of(
                "root", (context, key) -> snapshotRef.get().get(child, key));
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot snapshot = engine.snapshot()) {
            snapshotRef.set(snapshot);
            final org.assertj.core.api.ThrowableAssert.ThrowingCallable call = () -> snapshot.get(root, "k");
            org.assertj.core.api.Assertions.assertThatThrownBy(call)
                    .isInstanceOf(QueryFailedException.class)
                    .hasRootCauseMessage(
                            "a query provider or input loader of this incremental engine is running "
                                    + "on this thread; providers read through QueryContext.get and loaders "
                                    + "must not call the engine");
        }
    }

    @Test
    @DisplayName("closing a snapshot does not cancel its in-flight parked read")
    void closedSnapshotLetsParkedReadFinish() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch parking = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final QueryDef<String, Integer> query = QueryDef.of("shared", (context, key) -> {
            entered.countDown();
            await(release);
            return 7;
        });
        final IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
                .scheduleHook((point, key) -> {
                    if (point == ScheduleHook.Point.WAIT_PARKING) {
                        parking.countDown();
                    }
                })
                .build();
        final Snapshot first = engine.snapshot();
        final Snapshot second = engine.snapshot();
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Integer> owner = executor.submit(() -> first.get(query, "k"));
            require(entered, "owner did not enter");
            final Future<Integer> waiter = executor.submit(() -> second.get(query, "k"));
            require(parking, "waiter did not park");
            second.close();
            assertThat(engine.openSnapshots()).isPositive();
            release.countDown();
            assertAll(
                    () -> assertThat(owner.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo(7),
                    () -> assertThat(waiter.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo(7));
            first.close();
            assertThat(engine.openSnapshots()).isZero();
        } finally {
            release.countDown();
            first.close();
            second.close();
            engine.close();
        }
    }

    @Test
    @DisplayName("engine close releases owner and parked waiter with closed cancellation")
    void engineCloseReleasesParkedReaders() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch parking = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final CountDownLatch cancelled = new CountDownLatch(1);
        final QueryDef<String, Integer> query = QueryDef.of("shared", (context, key) -> {
            entered.countDown();
            await(release);
            return 7;
        });
        final IncrementalQueryListener listener = new IncrementalQueryListener() {
            /* Releases the test after engine cancellation is visible. */
            @Override
            @SuppressWarnings("RequireJavadocPresent")
            public void cancelled(final long revision, @NotNull final CancelReason reason) {
                if (reason == CancelReason.CLOSED) {
                    cancelled.countDown();
                }
            }
        };
        final IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
                .listener(listener)
                .scheduleHook((point, key) -> {
                    if (point == ScheduleHook.Point.WAIT_PARKING) {
                        parking.countDown();
                    }
                })
                .build();
        final Snapshot first = engine.snapshot();
        final Snapshot second = engine.snapshot();
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            try {
                final Future<Integer> owner = executor.submit(() -> first.get(query, "k"));
                require(entered, "owner did not enter");
                final Future<Integer> waiter = executor.submit(() -> second.get(query, "k"));
                require(parking, "waiter did not park");
                final Future<Void> closer = executor.submit(() -> {
                    engine.close();
                    return null;
                });
                require(cancelled, "close cancellation was not published");
                release.countDown();
                assertAll(
                        () -> assertThat(failure(owner)).isSameAs(QueryCancelledException.of(CancelReason.CLOSED)),
                        () -> assertThat(failure(waiter)).isSameAs(QueryCancelledException.of(CancelReason.CLOSED)));
                first.close();
                second.close();
                assertThat(closer.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isNull();
            } finally {
                release.countDown();
                first.close();
                second.close();
            }
        } finally {
            engine.close();
        }
    }

    @Test
    @DisplayName("accumulator walk waits for a dependency being re-verified elsewhere")
    void accumulatedWaitsForForeignVerification() throws Exception {
        final Accumulator<String> messages = Accumulator.of("messages");
        final InputDef<String, Integer> input = InputDef.of("input");
        final CountDownLatch reexecutionEntered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicInteger calls = new AtomicInteger();
        final QueryDef<String, Integer> dependency = QueryDef.of("dependency", (context, key) -> {
            final int value = context.input(input, key);
            context.accumulate(messages, "value=" + value);
            if (calls.incrementAndGet() == 2) {
                reexecutionEntered.countDown();
                await(release);
            }
            return value;
        });
        final QueryDef<String, Integer> root = QueryDef.of(
                "root", (context, key) -> context.get(dependency, key));
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> writer.set(input, "k", 1, Durability.LOW));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.accumulated(root, "k", messages)).containsExactly("value=1");
            }
            engine.update(writer -> writer.set(input, "k", 2, Durability.LOW));
            try (Snapshot first = engine.snapshot(); Snapshot second = engine.snapshot();
                 ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
                final Future<Integer> verifier = executor.submit(() -> first.get(root, "k"));
                require(reexecutionEntered, "dependency did not re-execute");
                final Future<List<String>> accumulated = executor.submit(() ->
                        second.accumulated(root, "k", messages));
                release.countDown();
                assertAll(
                        () -> assertThat(verifier.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo(2),
                        () -> assertThat(accumulated.get(TIMEOUT_SECONDS, TimeUnit.SECONDS))
                                .containsExactly("value=2"));
            }
        } finally {
            release.countDown();
        }
    }

    @Test
    @DisplayName("waiter observing publication before registration does not park")
    void waiterObservesPublicationBeforeParking() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch releaseProvider = new CountDownLatch(1);
        final CountDownLatch observed = new CountDownLatch(1);
        final CountDownLatch releaseWaiter = new CountDownLatch(1);
        final AtomicInteger parking = new AtomicInteger();
        final Box value = new Box(42);
        final QueryDef<String, Box> query = QueryDef.of("shared", (context, key) -> {
            entered.countDown();
            await(releaseProvider);
            return value;
        });
        final IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
                .waitPollNanos(Long.MAX_VALUE)
                .scheduleHook((point, key) -> {
                    if (point == ScheduleHook.Point.WAIT_OBSERVED) {
                        observed.countDown();
                        await(releaseWaiter);
                    } else if (point == ScheduleHook.Point.WAIT_PARKING) {
                        parking.incrementAndGet();
                    }
                })
                .build();
        try (engine; Snapshot first = engine.snapshot(); Snapshot second = engine.snapshot();
             ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Box> owner = executor.submit(() -> first.get(query, "k"));
            require(entered, "owner did not enter");
            final Future<Box> waiter = executor.submit(() -> second.get(query, "k"));
            require(observed, "waiter did not observe claim");
            releaseProvider.countDown();
            final Box ownerValue = owner.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            releaseWaiter.countDown();
            assertAll(
                    () -> assertThat(ownerValue).isSameAs(value),
                    () -> assertThat(waiter.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isSameAs(value),
                    () -> assertThat(parking).hasValue(0),
                    () -> assertThat(engine.waitingTasks()).isZero());
        } finally {
            releaseProvider.countDown();
            releaseWaiter.countDown();
        }
    }

    @Test
    @DisplayName("parked waiter is signalled by publication")
    void parkedWaiterIsSignalled() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch parking = new CountDownLatch(1);
        final AtomicInteger woken = new AtomicInteger();
        final QueryDef<String, Integer> query = QueryDef.of("shared", (context, key) -> {
            entered.countDown();
            await(parking);
            return 42;
        });
        final IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
                .waitPollNanos(Long.MAX_VALUE)
                .scheduleHook((point, key) -> {
                    if (point == ScheduleHook.Point.WAIT_PARKING) {
                        parking.countDown();
                    } else if (point == ScheduleHook.Point.WAIT_WOKEN) {
                        woken.incrementAndGet();
                    }
                })
                .build();
        try (engine; Snapshot first = engine.snapshot(); Snapshot second = engine.snapshot();
             ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Integer> owner = executor.submit(() -> first.get(query, "k"));
            require(entered, "owner did not enter");
            final Future<Integer> waiter = executor.submit(() -> second.get(query, "k"));
            assertAll(
                    () -> assertThat(owner.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo(42),
                    () -> assertThat(waiter.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo(42),
                    () -> assertThat(woken.get()).isGreaterThanOrEqualTo(1),
                    () -> assertThat(engine.waitingTasks()).isZero());
        }
    }

    @Test
    @DisplayName("waiter registering between state write and flag read sees publication")
    void waiterRegistersBetweenStateWriteAndFlagRead() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch waiterObserved = new CountDownLatch(1);
        final CountDownLatch stateWritten = new CountDownLatch(1);
        final CountDownLatch releaseOwner = new CountDownLatch(1);
        final AtomicInteger parking = new AtomicInteger();
        final Box value = new Box(42);
        final QueryDef<String, Box> query = QueryDef.of("shared", (context, key) -> {
            entered.countDown();
            await(waiterObserved);
            return value;
        });
        final IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
                .waitPollNanos(Long.MAX_VALUE)
                .scheduleHook((point, key) -> {
                    if (point == ScheduleHook.Point.WAIT_OBSERVED) {
                        waiterObserved.countDown();
                        await(stateWritten);
                    } else if (point == ScheduleHook.Point.RELEASED) {
                        stateWritten.countDown();
                        await(releaseOwner);
                    } else if (point == ScheduleHook.Point.WAIT_PARKING) {
                        parking.incrementAndGet();
                    }
                })
                .build();
        try (engine; Snapshot first = engine.snapshot(); Snapshot second = engine.snapshot();
             ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Box> owner = executor.submit(() -> first.get(query, "k"));
            require(entered, "owner did not enter");
            final Future<Box> waiter = executor.submit(() -> second.get(query, "k"));
            final Box waiterValue;
            try {
                waiterValue = waiter.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } finally {
                releaseOwner.countDown();
            }
            assertAll(
                    () -> assertThat(waiterValue).isSameAs(value),
                    () -> assertThat(owner.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isSameAs(value),
                    () -> assertThat(parking).hasValue(0),
                    () -> assertThat(engine.waitingTasks()).isZero());
        } finally {
            releaseOwner.countDown();
        }
    }

    /**
     * Waits for a test latch or fails within the shared bound.
     *
     * @param latch the latch to await
     * @param message the assertion description
     */
    private static void require(@NotNull final CountDownLatch latch, @NotNull final String message) {
        try {
            assertThat(latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).as(message).isTrue();
        } catch (final InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new AssertionError(failure);
        }
    }

    /**
     * Waits inside provider or hook code with a bounded assertion.
     *
     * @param latch the latch to await
     */
    private static void await(@NotNull final CountDownLatch latch) {
        require(latch, "coordination latch was not released");
    }

    /**
     * Meets a deterministic barrier or fails the executing task.
     *
     * @param barrier the rendezvous
     */
    private static void meet(@NotNull final CyclicBarrier barrier) {
        try {
            barrier.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (final Exception failure) {
            throw new AssertionError(failure);
        }
    }

    /**
     * Waits at a barrier only for the first invocation represented by one counter.
     *
     * @param barrier the two-provider barrier
     * @param calls the provider invocation counter
     */
    private static void awaitFirst(@NotNull final CyclicBarrier barrier, @NotNull final AtomicInteger calls) {
        if (calls.incrementAndGet() != 1) {
            return;
        }
        try {
            barrier.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (final Exception failure) {
            throw new AssertionError(failure);
        }
    }

    /**
     * Returns a future's exact failure cause.
     *
     * @param future the completed exceptional future
     * @return the exact task failure
     * @throws Exception if waiting itself fails unexpectedly
     */
    @NotNull
    private static Throwable failure(@NotNull final Future<?> future) throws Exception {
        try {
            future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (final ExecutionException failure) {
            return java.util.Objects.requireNonNull(failure.getCause(), "future cause");
        }
        throw new AssertionError("future completed successfully");
    }

    /**
     * Returns the immutable union of two sets.
     *
     * @param left the first set
     * @param right the second set
     * @return the immutable union
     */
    @NotNull
    private static Set<String> union(@NotNull final Set<String> left, @NotNull final Set<String> right) {
        final HashSet<String> result = new HashSet<>(left);
        result.addAll(right);
        return Set.copyOf(result);
    }

    /**
     * Distinguishes exact result identity from value equality.
     *
     * @param value the literal payload
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Box(int value) {
    }
}
