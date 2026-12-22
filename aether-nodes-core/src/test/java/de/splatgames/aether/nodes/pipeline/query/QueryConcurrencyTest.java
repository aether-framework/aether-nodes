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

package de.splatgames.aether.nodes.pipeline.query;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.pipeline.query.engine.ScheduleHook;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.TreeSet;
import java.util.SplittableRandom;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies concurrent roots, waiter hand-over, cross-task cycles, fan-out and input-loader de-duplication.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class QueryConcurrencyTest {

    /**
     * Watchdog applied to every future and coordination latch.
     */
    private static final long TIMEOUT_SECONDS = 60L;

    /**
     * Stack reserved for each thread that evaluates the 200-level random DAG.
     *
     * <p>Every level nests one provider with about a dozen engine frames on whichever thread runs it, so one thread can
     * hold the whole 200-level chain. On a virtual thread that chain lives on a carrier of the default one-megabyte
     * stack, and parking it while its frames are still interpreted needs further native stack in proportion to the
     * frame count; under load that overflowed inside {@code Continuation.doYield}. Platform threads with an explicit
     * stack give the test a stack sized for the depth it builds instead of one that depends on JIT state.
     */
    private static final long DEEP_DAG_STACK_BYTES = 8L << 20;

    /**
     * Depth limit for the 200-level random DAG, above the default that fits a default stack.
     */
    private static final int DEEP_DAG_MAX_DEPTH = 256;

    @Test
    @DisplayName("a waiter observing a claim just before publication returns the memo without parking")
    void waiterObservesPublicationBeforeParking() throws Exception {
        final CountDownLatch providerEntered = new CountDownLatch(1);
        final CountDownLatch releaseProvider = new CountDownLatch(1);
        final CountDownLatch waitObserved = new CountDownLatch(1);
        final CountDownLatch releaseWaiter = new CountDownLatch(1);
        final AtomicInteger parking = new AtomicInteger();
        final AtomicInteger calls = new AtomicInteger();
        final Box value = new Box(42);
        final QueryDef<Integer, Box> query = QueryDef.of("shared", (context, key) -> {
            calls.incrementAndGet();
            providerEntered.countDown();
            await(releaseProvider);
            return value;
        });
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .waitPollNanos(Long.MAX_VALUE)
                .scheduleHook((point, key) -> {
                    if (point == ScheduleHook.Point.WAIT_OBSERVED) {
                        waitObserved.countDown();
                        await(releaseWaiter);
                    } else if (point == ScheduleHook.Point.WAIT_PARKING) {
                        parking.incrementAndGet();
                    }
                })
                .build();

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Box> owner = executor.submit(() -> evaluator.get(query, 1));
            require(providerEntered);
            final Future<Box> waiter = executor.submit(() -> evaluator.get(query, 1));
            require(waitObserved);
            releaseProvider.countDown();
            final Box ownerValue = owner.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            releaseWaiter.countDown();
            final Box waiterValue = waiter.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);

            assertAll(
                    () -> assertThat(ownerValue).isSameAs(value),
                    () -> assertThat(waiterValue).isSameAs(value),
                    () -> assertThat(parking).hasValue(0),
                    () -> assertThat(calls).hasValue(1),
                    () -> assertThat(evaluator.statistics().memoHits()).isOne(),
                    () -> assertThat(evaluator.waitingTasks()).isZero());
        }
    }

    @Test
    @DisplayName("a waiter parked before publication is woken by the release signal")
    void parkedWaiterIsSignalled() throws Exception {
        final CountDownLatch providerEntered = new CountDownLatch(1);
        final CountDownLatch waiterParking = new CountDownLatch(1);
        final AtomicInteger woken = new AtomicInteger();
        final QueryDef<Integer, Integer> query = QueryDef.of("shared", (context, key) -> {
            providerEntered.countDown();
            await(waiterParking);
            return 42;
        });
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .waitPollNanos(Long.MAX_VALUE)
                .scheduleHook((point, key) -> {
                    if (point == ScheduleHook.Point.WAIT_PARKING) {
                        waiterParking.countDown();
                    } else if (point == ScheduleHook.Point.WAIT_WOKEN) {
                        woken.incrementAndGet();
                    }
                })
                .build();

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Integer> owner = executor.submit(() -> evaluator.get(query, 1));
            require(providerEntered);
            final Future<Integer> waiter = executor.submit(() -> evaluator.get(query, 1));

            assertAll(
                    () -> assertThat(owner.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo(42),
                    () -> assertThat(waiter.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo(42),
                    () -> assertThat(woken.get()).isGreaterThanOrEqualTo(1),
                    () -> assertThat(evaluator.waitingTasks()).isZero());
        }
    }

    @Test
    @DisplayName("a waiter registering after the state write returns before the owner inspects its flag")
    void waiterRegistersBetweenStateWriteAndFlagRead() throws Exception {
        final CountDownLatch providerEntered = new CountDownLatch(1);
        final CountDownLatch waiterObserved = new CountDownLatch(1);
        final CountDownLatch stateWritten = new CountDownLatch(1);
        final CountDownLatch releaseOwner = new CountDownLatch(1);
        final AtomicInteger parking = new AtomicInteger();
        final AtomicInteger calls = new AtomicInteger();
        final Box value = new Box(42);
        final QueryDef<Integer, Box> query = QueryDef.of("shared", (context, key) -> {
            calls.incrementAndGet();
            providerEntered.countDown();
            await(waiterObserved);
            return value;
        });
        final QueryEvaluator evaluator = QueryEvaluator.builder()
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

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Box> owner = executor.submit(() -> evaluator.get(query, 1));
            require(providerEntered);
            final Future<Box> waiter = executor.submit(() -> evaluator.get(query, 1));
            final Box waiterValue;
            try {
                waiterValue = waiter.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } finally {
                releaseOwner.countDown();
            }
            final Box ownerValue = owner.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);

            assertAll(
                    () -> assertThat(waiterValue).isSameAs(value),
                    () -> assertThat(ownerValue).isSameAs(value),
                    () -> assertThat(parking).hasValue(0),
                    () -> assertThat(calls).hasValue(1),
                    () -> assertThat(evaluator.statistics().memoHits()).isOne(),
                    () -> assertThat(evaluator.waitingTasks()).isZero());
        }
    }

    @Test
    @DisplayName("a non-sticky cancellation observed while parked makes a waiter wait again without spinning")
    void nonStickyCancellationMakesWaiterParkAgain() throws Exception {
        final CountDownLatch providerEntered = new CountDownLatch(1);
        final CountDownLatch firstPark = new CountDownLatch(1);
        final CountDownLatch secondPark = new CountDownLatch(1);
        final CountDownLatch releaseProvider = new CountDownLatch(1);
        final AtomicInteger parking = new AtomicInteger();
        final AtomicReference<Thread> waitingThread = new AtomicReference<>();
        final OneShotCancellation cancellation = new OneShotCancellation();
        final QueryDef<Integer, Integer> query = QueryDef.of("shared", (context, key) -> {
            providerEntered.countDown();
            await(releaseProvider);
            return 42;
        });
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .cancellation(cancellation)
                .waitPollNanos(Long.MAX_VALUE)
                .scheduleHook((point, key) -> {
                    if (point == ScheduleHook.Point.WAIT_PARKING) {
                        if (parking.incrementAndGet() == 1) {
                            firstPark.countDown();
                        } else {
                            secondPark.countDown();
                        }
                    }
                })
                .build();

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Integer> owner = executor.submit(() -> evaluator.get(query, 1));
            require(providerEntered);
            final Future<Integer> waiter = executor.submit(() -> {
                waitingThread.set(Thread.currentThread());
                return evaluator.get(query, 1);
            });
            require(firstPark);
            cancellation.requestOnce();
            java.util.Objects.requireNonNull(waitingThread.get(), "waiting thread").interrupt();
            require(secondPark);
            releaseProvider.countDown();

            assertAll(
                    () -> assertThat(owner.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo(42),
                    () -> assertThat(waiter.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo(42));
        }
        assertAll(
                () -> assertThat(parking).hasValue(2),
                () -> assertThat(cancellation.isCancelled()).isFalse(),
                () -> assertThat(evaluator.waitingTasks()).isZero());
    }

    @Test
    @DisplayName("a release-side error after memo publication preserves the value for a parked waiter")
    void releaseFailurePreservesPublishedMemo() throws Exception {
        final CountDownLatch providerEntered = new CountDownLatch(1);
        final CountDownLatch waiterParking = new CountDownLatch(1);
        final AssertionError releaseFailure = new AssertionError("release failed");
        final AtomicBoolean failRelease = new AtomicBoolean(true);
        final Box value = new Box(42);
        final QueryDef<Integer, Box> query = QueryDef.of("shared", (context, key) -> {
            providerEntered.countDown();
            await(waiterParking);
            return value;
        });
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .scheduleHook((point, key) -> {
                    if (point == ScheduleHook.Point.WAIT_PARKING) {
                        waiterParking.countDown();
                    } else if (point == ScheduleHook.Point.RELEASED && failRelease.getAndSet(false)) {
                        throw releaseFailure;
                    }
                })
                .build();

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Box> owner = executor.submit(() -> evaluator.get(query, 1));
            require(providerEntered);
            final Future<Box> waiter = executor.submit(() -> evaluator.get(query, 1));

            assertAll(
                    () -> assertThat(failure(owner)).isSameAs(releaseFailure),
                    () -> assertThat(waiter.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isSameAs(value));
        }
        assertAll(
                () -> assertThat(evaluator.statistics().executions()).isOne(),
                () -> assertThat(evaluator.statistics().memoHits()).isOne(),
                () -> assertThat(evaluator.statistics().liveMemos()).isOne(),
                () -> assertThat(evaluator.waitingTasks()).isZero());
    }

    @Test
    @DisplayName("sixteen concurrent roots share one execution and the exact memo value")
    void concurrentRootsShareOneExecution() throws Exception {
        final CountDownLatch providerEntered = new CountDownLatch(1);
        final CountDownLatch waitersParked = new CountDownLatch(15);
        final AtomicInteger calls = new AtomicInteger();
        final Box value = new Box(42);
        final QueryDef<Integer, Box> query = QueryDef.of("shared", (context, key) -> {
            calls.incrementAndGet();
            providerEntered.countDown();
            await(waitersParked);
            return value;
        });
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .waitPollNanos(Long.MAX_VALUE)
                .scheduleHook((point, key) -> {
                    if (point == ScheduleHook.Point.WAIT_PARKING) {
                        waitersParked.countDown();
                    }
                })
                .build();

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final List<Future<Box>> futures = new ArrayList<>();
            for (int index = 0; index < 16; index++) {
                futures.add(executor.submit(() -> evaluator.get(query, 1)));
            }
            require(providerEntered);
            require(waitersParked);
            for (final Future<Box> future : futures) {
                assertThat(future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isSameAs(value);
            }
        }
        assertAll(
                () -> assertThat(calls).hasValue(1),
                () -> assertThat(evaluator.statistics().executions()).isOne(),
                () -> assertThat(evaluator.statistics().memoHits()).isEqualTo(15),
                () -> assertThat(evaluator.waitingTasks()).isZero());
    }

    @Test
    @DisplayName("ten thousand simultaneous owner and waiter races complete by signalling alone")
    void repeatedOwnerWaiterRacesComplete() throws Exception {
        final CyclicBarrier start = new CyclicBarrier(2);
        final AtomicInteger executions = new AtomicInteger();
        final QueryDef<Integer, Integer> query = QueryDef.of("race", (context, key) -> {
            executions.incrementAndGet();
            return key;
        });
        final QueryEvaluator evaluator = QueryEvaluator.builder().waitPollNanos(Long.MAX_VALUE).build();

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            final Future<?> first = executor.submit(() -> runRaces(evaluator, query, start));
            final Future<?> second = executor.submit(() -> runRaces(evaluator, query, start));
            first.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            second.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }
        assertAll(
                () -> assertThat(executions).hasValue(10_000),
                () -> assertThat(evaluator.waitingTasks()).isZero());
    }

    @Test
    @DisplayName("a waiter receives the owner's failure cause with its own frame prefix and the slot retries")
    void failedOwnerHandsCauseToWaiter() throws Exception {
        final CountDownLatch ownerEntered = new CountDownLatch(1);
        final CountDownLatch waiterParked = new CountDownLatch(1);
        final AtomicInteger failingCalls = new AtomicInteger();
        final IllegalStateException cause = new IllegalStateException("boom");
        final QueryDef<Integer, Integer> failing = QueryDef.of("failing", (context, key) -> {
            failingCalls.incrementAndGet();
            ownerEntered.countDown();
            await(waiterParked);
            throw cause;
        });
        final QueryDef<Integer, Integer> waiting = QueryDef.of("waiting", (context, key) ->
                context.get(failing, key));
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .waitPollNanos(Long.MAX_VALUE)
                .scheduleHook((point, key) -> {
                    if (point == ScheduleHook.Point.WAIT_PARKING) {
                        waiterParked.countDown();
                    }
                })
                .build();

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Integer> owner = executor.submit(() -> evaluator.get(failing, 1));
            require(ownerEntered);
            final Future<Integer> waiter = executor.submit(() -> evaluator.get(waiting, 1));
            final Throwable ownerFailure = failure(owner);
            final Throwable waiterFailure = failure(waiter);

            assertAll(
                    () -> assertThat(ownerFailure).isInstanceOf(QueryFailedException.class).hasCause(cause),
                    () -> assertThat(waiterFailure).isInstanceOfSatisfying(QueryFailedException.class, exception ->
                            assertAll(
                                    () -> assertThat(exception.getCause()).isSameAs(cause),
                                    () -> assertThat(exception.frames()).extracting(QueryFrame::description)
                                            .containsExactly("waiting(1)", "failing(1)"))));
        }
        assertThatThrownBy(() -> evaluator.get(failing, 1))
                .isInstanceOf(QueryFailedException.class)
                .hasCause(cause);
        assertAll(
                () -> assertThat(failingCalls).hasValue(2),
                () -> assertThat(evaluator.waitingTasks()).isZero());
    }

    @Test
    @DisplayName("a waiter failure suffix starts at a deeper root owner's claimed frame")
    void failedRootOwnerHandoverTrimsOuterPrefix() throws Exception {
        final CountDownLatch leafEntered = new CountDownLatch(1);
        final CountDownLatch waiterParked = new CountDownLatch(1);
        final IllegalStateException cause = new IllegalStateException("root owner failed");
        final QueryDef<Integer, Integer> leaf = QueryDef.of("leaf", (context, key) -> {
            leafEntered.countDown();
            await(waiterParked);
            throw cause;
        });
        final QueryDef<Integer, Integer> failing = QueryDef.of("failing", (context, key) ->
                context.get(leaf, key));
        final QueryDef<Integer, Integer> outer = QueryDef.of("outer", (context, key) ->
                context.get(failing, key));
        final QueryDef<Integer, Integer> waiting = QueryDef.of("waiting", (context, key) ->
                context.get(failing, key));
        final QueryDef<Integer, Integer> waiter = QueryDef.of("waiter", (context, key) ->
                context.get(waiting, key));
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .waitPollNanos(Long.MAX_VALUE)
                .scheduleHook((point, key) -> {
                    if (point == ScheduleHook.Point.WAIT_PARKING) {
                        waiterParked.countDown();
                    }
                })
                .build();

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Integer> owner = executor.submit(() -> evaluator.get(outer, 1));
            require(leafEntered);
            final Future<Integer> waitingRoot = executor.submit(() -> evaluator.get(waiter, 1));
            require(waiterParked);

            assertAll(
                    () -> assertThat(failure(owner)).isInstanceOf(QueryFailedException.class).hasCause(cause),
                    () -> assertThat(failure(waitingRoot)).isInstanceOfSatisfying(QueryFailedException.class,
                            failure -> assertThat(failure.frames()).extracting(QueryFrame::description)
                                    .containsExactly("waiter(1)", "waiting(1)", "failing(1)", "leaf(1)")));
        }
        assertThat(evaluator.waitingTasks()).isZero();
    }

    @Test
    @DisplayName("a waiter failure suffix starts after a fork child's inherited parent depth")
    void failedForkChildOwnerHandoverTrimsParentPrefix() throws Exception {
        final CountDownLatch leafEntered = new CountDownLatch(1);
        final CountDownLatch waiterParked = new CountDownLatch(1);
        final IllegalStateException cause = new IllegalStateException("fork child failed");
        final QueryDef<Integer, Integer> leaf = QueryDef.of("leaf", (context, key) -> {
            leafEntered.countDown();
            await(waiterParked);
            throw cause;
        });
        final QueryDef<Integer, Integer> child = QueryDef.of("child", (context, key) ->
                context.get(leaf, key));
        final QueryDef<Integer, Integer> outer = QueryDef.of("outer", (context, key) ->
                context.forkAll(child, List.of(key)).getFirst());
        final QueryDef<Integer, Integer> waiting = QueryDef.of("waiting", (context, key) ->
                context.get(child, key));
        final QueryDef<Integer, Integer> waiter = QueryDef.of("waiter", (context, key) ->
                context.get(waiting, key));

        try (ExecutorService children = Executors.newFixedThreadPool(2);
             ExecutorService roots = Executors.newVirtualThreadPerTaskExecutor()) {
            final QueryEvaluator evaluator = QueryEvaluator.builder()
                    .executor(children)
                    .waitPollNanos(Long.MAX_VALUE)
                    .scheduleHook((point, key) -> {
                        if (point == ScheduleHook.Point.WAIT_PARKING) {
                            waiterParked.countDown();
                        }
                    })
                    .build();
            final Future<Integer> owner = roots.submit(() -> evaluator.get(outer, 1));
            require(leafEntered);
            final Future<Integer> waitingRoot = roots.submit(() -> evaluator.get(waiter, 1));
            require(waiterParked);

            assertAll(
                    () -> assertThat(failure(owner)).isInstanceOf(QueryFailedException.class).hasCause(cause),
                    () -> assertThat(failure(waitingRoot)).isInstanceOfSatisfying(QueryFailedException.class,
                            failure -> assertThat(failure.frames()).extracting(QueryFrame::description)
                                    .containsExactly("waiter(1)", "waiting(1)", "child(1)", "leaf(1)")),
                    () -> assertThat(evaluator.waitingTasks()).isZero());
        }
    }

    @Test
    @DisplayName("a provider can recover from an unsupported operation during a dependency lookup or fan-out snapshot")
    void providerCanRecoverFromUnexpectedUnsupportedOperationException() {
        final QueryDef<ThrowingHashKey, Integer> leaf = QueryDef.of("leaf", (context, key) -> 1);
        final QueryDef<Integer, Integer> catchesLookup = QueryDef.of("catchesLookup", (context, key) -> {
            try {
                return context.get(leaf, new ThrowingHashKey());
            } catch (final UnsupportedOperationException ignored) {
                return -1;
            }
        });
        final QueryDef<Integer, Integer> child = QueryDef.of("child", (context, key) -> key);
        final QueryDef<Integer, Integer> catchesFanOut = QueryDef.of("catchesFanOut", (context, key) -> {
            try {
                return context.forkAll(child, new ToArrayFailingList()).size();
            } catch (final UnsupportedOperationException ignored) {
                return -2;
            }
        });
        final QueryEvaluator evaluator = QueryEvaluator.create();

        assertAll(
                () -> assertThat(evaluator.get(catchesLookup, 1)).isEqualTo(-1),
                () -> assertThat(evaluator.get(catchesFanOut, 1)).isEqualTo(-2));
    }

    @Test
    @DisplayName("a waiter recomputes after the owning child is cancelled by a lower sibling")
    void waiterRetriesAfterOwnerChildCancellation() throws Exception {
        final CountDownLatch sharedEntered = new CountDownLatch(1);
        final CountDownLatch rootWaiterParked = new CountDownLatch(1);
        final AtomicInteger sharedCalls = new AtomicInteger();
        final IllegalArgumentException lowFailure = new IllegalArgumentException("low");
        final QueryDef<Integer, Integer> shared = QueryDef.of("shared", (context, key) -> {
            if (sharedCalls.incrementAndGet() == 1) {
                sharedEntered.countDown();
                await(rootWaiterParked);
                while (!context.cancellation().isCancelled()) {
                    Thread.onSpinWait();
                }
                context.checkCancelled();
            }
            return 42;
        });
        final QueryDef<Integer, Integer> child = QueryDef.of("child", (context, key) -> {
            if (key == 0) {
                await(rootWaiterParked);
                throw lowFailure;
            }
            return context.get(shared, 99);
        });
        final QueryDef<Integer, Integer> parent = QueryDef.of("parent", (context, key) ->
                context.forkAll(child, List.of(0, 1)).size());

        try (ExecutorService childExecutor = Executors.newFixedThreadPool(2);
             ExecutorService roots = Executors.newVirtualThreadPerTaskExecutor()) {
            final QueryEvaluator evaluator = QueryEvaluator.builder()
                    .executor(childExecutor)
                    .waitPollNanos(Long.MAX_VALUE)
                    .scheduleHook((point, key) -> {
                        if (point == ScheduleHook.Point.WAIT_PARKING && key.equals(99)) {
                            rootWaiterParked.countDown();
                        }
                    })
                    .build();
            final Future<Integer> fan = roots.submit(() -> evaluator.get(parent, 0));
            require(sharedEntered);
            final Future<Integer> waiter = roots.submit(() -> evaluator.get(shared, 99));

            assertAll(
                    () -> assertThat(failure(fan)).isInstanceOf(QueryFailedException.class).hasCause(lowFailure),
                    () -> assertThat(waiter.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo(42),
                    () -> assertThat(sharedCalls).hasValue(2),
                    () -> assertThat(evaluator.waitingTasks()).isZero());
        }
    }

    @Test
    @DisplayName("a parked fan-out child observes lower-sibling cancellation while the slot owner stays blocked")
    void parkedChildObservesSiblingCancellation() throws Exception {
        final CountDownLatch sharedEntered = new CountDownLatch(1);
        final CountDownLatch releaseShared = new CountDownLatch(1);
        final CountDownLatch childWaiting = new CountDownLatch(1);
        final IllegalArgumentException lowFailure = new IllegalArgumentException("low");
        final QueryDef<Integer, Integer> shared = QueryDef.of("shared", (context, key) -> {
            sharedEntered.countDown();
            await(releaseShared);
            return 7;
        });
        final QueryDef<Integer, Integer> child = QueryDef.of("child", (context, key) -> {
            if (key == 0) {
                await(childWaiting);
                throw lowFailure;
            }
            return context.get(shared, 0);
        });
        final QueryDef<Integer, Integer> parent = QueryDef.of("parent", (context, key) ->
                context.forkAll(child, List.of(0, 1)).size());

        try (ExecutorService childExecutor = Executors.newFixedThreadPool(2);
             ExecutorService roots = Executors.newVirtualThreadPerTaskExecutor()) {
            final QueryEvaluator evaluator = QueryEvaluator.builder()
                    .executor(childExecutor)
                    .scheduleHook((point, key) -> {
                        if (point == ScheduleHook.Point.WAIT_PARKING) {
                            childWaiting.countDown();
                        }
                    })
                    .build();
            final Future<Integer> owner = roots.submit(() -> evaluator.get(shared, 0));
            require(sharedEntered);
            final Future<Integer> fan = roots.submit(() -> evaluator.get(parent, 0));
            final Throwable fanFailure = failure(fan);

            assertThat(fanFailure).isInstanceOf(QueryFailedException.class).hasCause(lowFailure);
            assertThat(owner.isDone()).isFalse();
            releaseShared.countDown();
            assertThat(owner.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo(7);
            assertThat(evaluator.waitingTasks()).isZero();
        }
    }

    @Test
    @DisplayName("cancelling the engine token releases every parked waiter and discards the owner result")
    void engineCancellationReleasesWaiters() throws Exception {
        final CancellationSource source = CancellationSource.create();
        final CountDownLatch providerEntered = new CountDownLatch(1);
        final CountDownLatch releaseProvider = new CountDownLatch(1);
        final CountDownLatch waitersParked = new CountDownLatch(8);
        final QueryDef<Integer, Integer> query = QueryDef.of("cancelled", (context, key) -> {
            providerEntered.countDown();
            await(releaseProvider);
            return 1;
        });
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .cancellation(source.token())
                .scheduleHook((point, key) -> {
                    if (point == ScheduleHook.Point.WAIT_PARKING) {
                        waitersParked.countDown();
                    }
                })
                .build();

        try (source; ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Integer> owner = executor.submit(() -> evaluator.get(query, 1));
            require(providerEntered);
            final List<Future<Integer>> waiters = new ArrayList<>();
            for (int index = 0; index < 8; index++) {
                waiters.add(executor.submit(() -> evaluator.get(query, 1)));
            }
            require(waitersParked);
            source.cancel();
            for (final Future<Integer> waiter : waiters) {
                assertThat(failure(waiter)).isInstanceOf(CancelledException.class);
            }
            releaseProvider.countDown();
            assertThat(failure(owner)).isInstanceOf(CancelledException.class);
        }
        assertAll(
                () -> assertThat(evaluator.statistics().liveMemos()).isZero(),
                () -> assertThat(evaluator.waitingTasks()).isZero());
    }

    @Test
    @DisplayName("two roots in an A to B and B to A cycle report the same normalized cycle")
    void crossTaskCycleYieldsAndConverges() throws Exception {
        final CyclicBarrier firstAttempt = new CyclicBarrier(2);
        final AtomicBoolean firstA = new AtomicBoolean(true);
        final AtomicBoolean firstB = new AtomicBoolean(true);
        final AtomicReference<QueryDef<Integer, Integer>> aRef = new AtomicReference<>();
        final AtomicReference<QueryDef<Integer, Integer>> bRef = new AtomicReference<>();
        final QueryDef<Integer, Integer> a = QueryDef.of("a", (context, key) -> {
            if (firstA.getAndSet(false)) {
                meet(firstAttempt);
            }
            return context.get(bRef.get(), key);
        });
        final QueryDef<Integer, Integer> b = QueryDef.of("b", (context, key) -> {
            if (firstB.getAndSet(false)) {
                meet(firstAttempt);
            }
            return context.get(aRef.get(), key);
        });
        aRef.set(a);
        bRef.set(b);
        final QueryEvaluator evaluator = QueryEvaluator.create();

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Integer> aRoot = executor.submit(() -> evaluator.get(a, 1));
            final Future<Integer> bRoot = executor.submit(() -> evaluator.get(b, 1));
            final QueryCycleException aFailure = (QueryCycleException) failure(aRoot);
            final QueryCycleException bFailure = (QueryCycleException) failure(bRoot);

            assertAll(
                    () -> assertThat(aFailure.cycle().normalized()).isEqualTo(bFailure.cycle().normalized()),
                    () -> assertThat(aFailure.cycle().normalized()).extracting(QueryFrame::description)
                            .containsExactly("a(1)", "b(1)"),
                    () -> assertThat(evaluator.yields()).isOne(),
                    () -> assertThat(evaluator.statistics().cycles()).isEqualTo(2),
                    () -> assertThat(evaluator.statistics().executions()).isEqualTo(5),
                    () -> assertThat(evaluator.waitingTasks()).isZero());
        }
    }

    @Test
    @DisplayName("a zero yield limit reports the observed cross-task cycle and notifies both cycle events")
    void zeroYieldLimitReportsObservedCycle() throws Exception {
        final CyclicBarrier firstAttempt = new CyclicBarrier(2);
        final AtomicBoolean firstA = new AtomicBoolean(true);
        final AtomicBoolean firstB = new AtomicBoolean(true);
        final AtomicReference<QueryDef<Integer, Integer>> aRef = new AtomicReference<>();
        final AtomicReference<QueryDef<Integer, Integer>> bRef = new AtomicReference<>();
        final CountingCycleListener listener = new CountingCycleListener();
        final QueryDef<Integer, Integer> a = QueryDef.of("a", (context, key) -> {
            if (firstA.getAndSet(false)) {
                meet(firstAttempt);
            }
            return context.get(bRef.get(), key);
        });
        final QueryDef<Integer, Integer> b = QueryDef.of("b", (context, key) -> {
            if (firstB.getAndSet(false)) {
                meet(firstAttempt);
            }
            return context.get(aRef.get(), key);
        });
        aRef.set(a);
        bRef.set(b);
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .maxYields(0)
                .listener(listener)
                .build();

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Integer> aRoot = executor.submit(() -> evaluator.get(a, 1));
            final Future<Integer> bRoot = executor.submit(() -> evaluator.get(b, 1));
            final Throwable aFailure = failure(aRoot);
            final Throwable bFailure = failure(bRoot);

            assertAll(
                    () -> assertThat(aFailure).isInstanceOf(QueryCycleException.class),
                    () -> assertThat(bFailure).isInstanceOf(QueryCycleException.class),
                    () -> assertThat(((QueryCycleException) aFailure).cycle().frames()).hasSize(2),
                    () -> assertThat(((QueryCycleException) bFailure).cycle().frames()).hasSize(2),
                    () -> assertThat(listener.cycles).hasValue(2),
                    () -> assertThat(evaluator.yields()).isOne(),
                    () -> assertThat(evaluator.waitingTasks()).isZero());
        }
    }

    @Test
    @DisplayName("a fixpoint cross-task cycle still uses the plain yield-limit failure")
    void fixpointCrossTaskCycleUsesYieldLimit() throws Exception {
        final CountDownLatch aEntered = new CountDownLatch(1);
        final CountDownLatch bEntered = new CountDownLatch(1);
        final CountDownLatch allowBRead = new CountDownLatch(1);
        final AtomicReference<QueryDef<Integer, Integer>> aRef = new AtomicReference<>();
        final AtomicReference<QueryDef<Integer, Integer>> bRef = new AtomicReference<>();
        final QueryDef<Integer, Integer> a = QueryDef
                .<Integer, Integer>builder("a", (context, key) -> {
                    aEntered.countDown();
                    require(bEntered);
                    return context.get(bRef.get(), key);
                })
                .cycleStrategy(CycleStrategy.fixpoint(key -> 0, (assumed, computed) -> computed))
                .build();
        final QueryDef<Integer, Integer> b = QueryDef
                .<Integer, Integer>builder("b", (context, key) -> {
                    bEntered.countDown();
                    require(allowBRead);
                    return context.get(aRef.get(), key);
                })
                .cycleStrategy(CycleStrategy.fixpoint(key -> 0, (assumed, computed) -> computed))
                .build();
        aRef.set(a);
        bRef.set(b);
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .maxYields(0)
                .scheduleHook((point, key) -> {
                    if (point == ScheduleHook.Point.WAIT_PARKING) {
                        allowBRead.countDown();
                    }
                })
                .build();

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Integer> aRoot = executor.submit(() -> evaluator.get(a, 1));
            require(aEntered);
            final Future<Integer> bRoot = executor.submit(() -> evaluator.get(b, 1));
            final Throwable bFailure = failure(bRoot);

            assertAll(
                    () -> assertThat(bFailure).isInstanceOfSatisfying(
                            QueryCycleException.class,
                            exception -> assertThat(exception.iterationLimitExceeded()).isFalse()),
                    () -> assertThat(aRoot.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isZero(),
                    () -> assertThat(evaluator.yields()).isOne(),
                    () -> assertThat(evaluator.waitingTasks()).isZero());
        }
    }

    @Test
    @DisplayName("engine cancellation releases a root parked after a cross-task yield")
    void cancellationReleasesYieldingRoot() throws Exception {
        final CancellationSource source = CancellationSource.create();
        final CyclicBarrier firstAttempt = new CyclicBarrier(2);
        final AtomicBoolean firstA = new AtomicBoolean(true);
        final AtomicBoolean firstB = new AtomicBoolean(true);
        final AtomicReference<QueryDef<Integer, Integer>> aRef = new AtomicReference<>();
        final AtomicReference<QueryDef<Integer, Integer>> bRef = new AtomicReference<>();
        final QueryDef<Integer, Integer> a = QueryDef.of("a", (context, key) -> {
            if (firstA.getAndSet(false)) {
                meet(firstAttempt);
            }
            return context.get(bRef.get(), key);
        });
        final QueryDef<Integer, Integer> b = QueryDef.of("b", (context, key) -> {
            if (firstB.getAndSet(false)) {
                meet(firstAttempt);
            }
            return context.get(aRef.get(), key);
        });
        aRef.set(a);
        bRef.set(b);
        final AtomicReference<Thread> yieldingThread = new AtomicReference<>();
        final AtomicReference<Thread> firstThread = new AtomicReference<>();
        final AtomicReference<Thread> secondThread = new AtomicReference<>();
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .cancellation(source.token())
                .scheduleHook((point, key) -> {
                    if (point == ScheduleHook.Point.ROOT_RETRY) {
                        yieldingThread.set(Thread.currentThread());
                        source.cancel();
                    }
                })
                .build();

        try (source; ExecutorService roots = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Integer> first = roots.submit(() -> {
                firstThread.set(Thread.currentThread());
                return evaluator.get(a, 1);
            });
            final Future<Integer> second = roots.submit(() -> {
                secondThread.set(Thread.currentThread());
                return evaluator.get(b, 1);
            });
            final Throwable firstFailure = failure(first);
            final Throwable secondFailure = failure(second);
            final Thread yielded = yieldingThread.get();

            assertThat(yielded).isNotNull();
            if (yielded.equals(firstThread.get())) {
                assertThat(firstFailure).isInstanceOf(CancelledException.class);
                assertThat(secondFailure).isInstanceOfAny(
                        CancelledException.class, QueryCycleException.class);
            } else {
                assertThat(yielded).isEqualTo(secondThread.get());
                assertThat(secondFailure).isInstanceOf(CancelledException.class);
                assertThat(firstFailure).isInstanceOfAny(
                        CancelledException.class, QueryCycleException.class);
            }
            assertAll(
                    () -> assertThat(evaluator.yields()).isOne(),
                    () -> assertThat(evaluator.waitingTasks()).isZero());
        }
    }

    @Test
    @DisplayName("a provider that catches the internal yield still cannot publish a replacement value")
    void swallowedYieldDoesNotPublish() throws Exception {
        final CountDownLatch aEntered = new CountDownLatch(1);
        final CountDownLatch bWaiting = new CountDownLatch(1);
        final AtomicBoolean firstA = new AtomicBoolean(true);
        final AtomicReference<QueryDef<Integer, Integer>> aRef = new AtomicReference<>();
        final AtomicReference<QueryDef<Integer, Integer>> bRef = new AtomicReference<>();
        final QueryDef<Integer, Integer> a = QueryDef.of("a", (context, key) -> {
            if (firstA.getAndSet(false)) {
                aEntered.countDown();
                await(bWaiting);
            }
            try {
                return context.get(bRef.get(), key);
            } catch (final RuntimeException ignored) {
                return 0;
            }
        });
        final QueryDef<Integer, Integer> b = QueryDef.of("b", (context, key) -> {
            await(aEntered);
            return context.get(aRef.get(), key);
        });
        aRef.set(a);
        bRef.set(b);
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .scheduleHook((point, key) -> {
                    if (point == ScheduleHook.Point.WAIT_PARKING && key.equals(1)) {
                        bWaiting.countDown();
                    }
                })
                .build();

        try (ExecutorService roots = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Integer> first = roots.submit(() -> evaluator.get(a, 1));
            final Future<Integer> second = roots.submit(() -> evaluator.get(b, 1));
            final Throwable firstFailure = failure(first);
            final Throwable secondFailure = failure(second);

            assertAll(
                    () -> assertThat(firstFailure).isInstanceOf(QueryCycleException.class),
                    () -> assertThat(secondFailure).isInstanceOf(QueryCycleException.class),
                    () -> assertThat(evaluator.yields()).isOne(),
                    () -> assertThat(evaluator.statistics().liveMemos()).isZero(),
                    () -> assertThat(evaluator.waitingTasks()).isZero());
        }
    }

    @Test
    @DisplayName("a cycle through inline and executor-backed fan-out joins is detected across root tasks")
    void cycleThroughJoinIsDetected() throws Exception {
        assertCycleThroughJoin(Runnable::run);
        try (ExecutorService children = Executors.newFixedThreadPool(2)) {
            assertCycleThroughJoin(children);
        }
    }

    @Test
    @DisplayName("a cycle between two fan-out children resolves to a cycle failure")
    void siblingCycleResolves() throws Exception {
        final CyclicBarrier firstAttempt = new CyclicBarrier(2);
        final AtomicBoolean firstZero = new AtomicBoolean(true);
        final AtomicBoolean firstOne = new AtomicBoolean(true);
        final AtomicReference<QueryDef<Integer, Integer>> childRef = new AtomicReference<>();
        final QueryDef<Integer, Integer> child = QueryDef.of("child", (context, key) -> {
            if (key == 0 && firstZero.getAndSet(false)) {
                meet(firstAttempt);
            } else if (key == 1 && firstOne.getAndSet(false)) {
                meet(firstAttempt);
            }
            return context.get(childRef.get(), 1 - key);
        });
        childRef.set(child);
        final QueryDef<Integer, Integer> parent = QueryDef.of("parent", (context, key) ->
                context.forkAll(child, List.of(0, 1)).size());

        try (ExecutorService children = Executors.newFixedThreadPool(2)) {
            final QueryEvaluator evaluator = QueryEvaluator.builder().executor(children).build();
            assertThatThrownBy(() -> evaluator.get(parent, 0))
                    .isInstanceOfSatisfying(QueryCycleException.class, failure ->
                            assertThat(failure.cycle().normalized()).extracting(QueryFrame::description)
                                    .containsExactly("child(0)", "child(1)"));
            assertThat(evaluator.waitingTasks()).isZero();
        }
    }

    @Test
    @DisplayName("a worker child re-entering an ancestor marks the ancestor on its owning thread")
    void childCycleMarksAncestorOnParentThread() {
        final AtomicReference<QueryDef<Integer, Integer>> parentRef = new AtomicReference<>();
        final QueryDef<Integer, Integer> child = QueryDef.of("child", (context, key) ->
                context.get(parentRef.get(), key));
        final QueryDef<Integer, Integer> parent = QueryDef.of("parent", (context, key) -> {
            try {
                return context.forkAll(child, List.of(key)).getFirst();
            } catch (final RuntimeException ignored) {
                return 0;
            }
        });
        parentRef.set(parent);

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            final QueryEvaluator evaluator = QueryEvaluator.builder().executor(executor).build();
            assertThatThrownBy(() -> evaluator.get(parent, 1))
                    .isInstanceOf(QueryCycleException.class);
            assertAll(
                    () -> assertThat(evaluator.statistics().liveMemos()).isZero(),
                    () -> assertThat(evaluator.waitingTasks()).isZero());
        }
    }

    @Test
    @DisplayName("a head cannot memoize after a child catches multiple ancestor cycles")
    void multipleCaughtChildCyclesStillUnwindHead() {
        final AtomicReference<QueryDef<Integer, Integer>> headRef = new AtomicReference<>();
        final AtomicReference<QueryDef<Integer, Integer>> cycleRef = new AtomicReference<>();
        final QueryDef<Integer, Integer> cycle = QueryDef.of("cycle", (context, key) ->
                context.get(headRef.get(), 0));
        final QueryDef<Integer, Integer> child = QueryDef.of("child", (context, key) -> {
            for (final int cycleKey : List.of(1, 2)) {
                try {
                    context.forkAll(cycleRef.get(), List.of(cycleKey));
                } catch (final RuntimeException ignored) {
                    // The active frame still records the first cycle signal.
                }
            }
            return 1;
        });
        final QueryDef<Integer, Integer> head = QueryDef.of("head", (context, key) -> {
            try {
                return context.forkAll(child, List.of(1)).getFirst();
            } catch (final RuntimeException ignored) {
                return 0;
            }
        });
        headRef.set(head);
        cycleRef.set(cycle);
        final QueryEvaluator evaluator = QueryEvaluator.create();

        assertThatThrownBy(() -> evaluator.get(head, 0)).isInstanceOf(QueryCycleException.class);
        assertAll(
                () -> assertThat(evaluator.statistics().liveMemos()).isZero(),
                () -> assertThat(evaluator.waitingTasks()).isZero());
    }

    @Test
    @DisplayName("a cycle through a contested frame-less fork child reports a query cycle")
    void cycleThroughContestedForkChildIsDetected() throws Exception {
        final CountDownLatch externalEntered = new CountDownLatch(1);
        final CountDownLatch childParked = new CountDownLatch(1);
        final CountDownLatch releaseExternal = new CountDownLatch(1);
        final AtomicReference<QueryDef<Integer, Integer>> parentRef = new AtomicReference<>();
        final AtomicReference<QueryDef<Integer, Integer>> externalRef = new AtomicReference<>();
        final QueryDef<Integer, Integer> parent = QueryDef.of("parent", (context, key) ->
                context.forkAll(externalRef.get(), List.of(key)).getFirst());
        final QueryDef<Integer, Integer> external = QueryDef.of("external", (context, key) -> {
            externalEntered.countDown();
            await(releaseExternal);
            return context.get(parentRef.get(), key);
        });
        parentRef.set(parent);
        externalRef.set(external);
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .executor(Runnable::run)
                .waitPollNanos(Long.MAX_VALUE)
                .scheduleHook((point, key) -> {
                    if (point == ScheduleHook.Point.WAIT_PARKING && key.equals(0)) {
                        childParked.countDown();
                    }
                })
                .build();

        try (ExecutorService roots = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Integer> externalRoot = roots.submit(() -> evaluator.get(external, 0));
            require(externalEntered);
            final Future<Integer> parentRoot = roots.submit(() -> evaluator.get(parent, 0));
            require(childParked);
            releaseExternal.countDown();

            assertAll(
                    () -> assertThat(failure(parentRoot)).isInstanceOf(QueryCycleException.class),
                    () -> assertThat(failure(externalRoot)).isInstanceOf(QueryCycleException.class),
                    () -> assertThat(evaluator.waitingTasks()).isZero());
        }
    }

    @Test
    @DisplayName("forkAll executes two children concurrently on a two-thread pool")
    void fanOutRunsConcurrently() throws Exception {
        final CyclicBarrier children = new CyclicBarrier(2);
        final QueryDef<Integer, Integer> child = QueryDef.of("child", (context, key) -> {
            meet(children);
            return key;
        });
        final QueryDef<Integer, List<Integer>> parent = QueryDef.of("parent", (context, key) ->
                context.forkAll(child, List.of(0, 1)));

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            final QueryEvaluator evaluator = QueryEvaluator.builder().executor(executor).build();
            assertThat(evaluator.get(parent, 0)).containsExactly(0, 1);
        }
    }

    @Test
    @DisplayName("nested fan-outs finish when the root itself runs on a one-thread pool")
    void nestedFanOutHelpsOnOneThreadPool() throws Exception {
        final AtomicReference<QueryDef<Integer, Integer>> reference = new AtomicReference<>();
        final QueryDef<Integer, Integer> query = QueryDef.of("tree", (context, depth) -> {
            if (depth == 0) {
                return 1;
            }
            final List<Integer> values = context.forkAll(
                    reference.get(), List.of(depth - 1, depth - 1, depth - 1, depth - 1));
            return values.get(0) + values.get(1) + values.get(2) + values.get(3);
        });
        reference.set(query);

        try (ExecutorService executor = Executors.newFixedThreadPool(1)) {
            final QueryEvaluator evaluator = QueryEvaluator.builder().executor(executor).build();
            final Future<Integer> root = executor.submit(() -> evaluator.get(query, 3));
            assertThat(root.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo(64);
        }
    }

    @Test
    @DisplayName("the lowest-index child failure wins even when the higher index fails first")
    void lowestIndexFailureWins() throws Exception {
        final CountDownLatch releaseLow = new CountDownLatch(1);
        final IllegalArgumentException low = new IllegalArgumentException("low");
        final IllegalStateException high = new IllegalStateException("high");
        final QueryDef<Integer, Integer> child = QueryDef.of("child", (context, key) -> {
            if (key == 0) {
                await(releaseLow);
                throw low;
            }
            releaseLow.countDown();
            throw high;
        });
        final QueryDef<Integer, Integer> parent = QueryDef.of("parent", (context, key) ->
                context.forkAll(child, List.of(0, 1)).size());

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            final QueryEvaluator evaluator = QueryEvaluator.builder().executor(executor).build();
            assertThatThrownBy(() -> evaluator.get(parent, 0))
                    .isInstanceOf(QueryFailedException.class)
                    .hasCause(low);
        }
    }

    @Test
    @DisplayName("the lowest-index failure wins with every supported child executor")
    void lowestIndexFailureWinsWithEveryExecutor() {
        assertImmediateLowestIndexFailure(null);
        assertImmediateLowestIndexFailure(Runnable::run);
        try (ExecutorService oneThread = Executors.newFixedThreadPool(1);
             ExecutorService twoThreads = Executors.newFixedThreadPool(2);
             ExecutorService virtualThreads = Executors.newVirtualThreadPerTaskExecutor()) {
            assertImmediateLowestIndexFailure(oneThread);
            assertImmediateLowestIndexFailure(twoThreads);
            assertImmediateLowestIndexFailure(virtualThreads);
        }
    }

    @Test
    @DisplayName("a higher-index virtual-machine error does not outrank a lower child failure")
    void lowerIndexFailureOutranksHigherVirtualMachineError() {
        final CountDownLatch releaseLow = new CountDownLatch(1);
        final IllegalArgumentException low = new IllegalArgumentException("low");
        final StackOverflowError high = new StackOverflowError("high");
        final QueryDef<Integer, Integer> child = QueryDef.of("child", (context, key) -> {
            if (key == 0) {
                await(releaseLow);
                throw low;
            }
            releaseLow.countDown();
            throw high;
        });
        final QueryDef<Integer, Integer> parent = QueryDef.of("parent", (context, key) ->
                context.forkAll(child, List.of(0, 1)).size());

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            final QueryEvaluator evaluator = QueryEvaluator.builder().executor(executor).build();
            assertThatThrownBy(() -> evaluator.get(parent, 0))
                    .isInstanceOf(QueryFailedException.class)
                    .hasCause(low);
        }
    }

    @Test
    @DisplayName("a fallback head over fan-out recovers the key-order selected cycle")
    void fallbackHeadOverForkRecoversSelectedCycle() {
        assertFallbackHeadOverFork(null);
        try (ExecutorService children = Executors.newFixedThreadPool(2)) {
            assertFallbackHeadOverFork(children);
        }
    }

    @Test
    @DisplayName("a fallback head recovers a sibling participant handed over by a fresh signal")
    void fallbackHeadRecoversRetakenSiblingParticipant() throws Exception {
        final CountDownLatch selectedChildClaimedSibling = new CountDownLatch(1);
        final CountDownLatch allowSiblingStart = new CountDownLatch(1);
        final CountDownLatch siblingParked = new CountDownLatch(1);
        final CountDownLatch releaseSelectedCycle = new CountDownLatch(1);
        final CountDownLatch siblingFallbackHoldInstalled = new CountDownLatch(1);
        final AtomicInteger keyThreeTransitions = new AtomicInteger();
        final AtomicInteger submissions = new AtomicInteger();
        final List<Integer> fallbackKeys = Collections.synchronizedList(new ArrayList<>());
        final List<List<Integer>> successors = List.of(List.of(3), List.of(0), List.of(1, 3), List.of(2));
        final AtomicReference<QueryDef<Integer, Integer>> reference = new AtomicReference<>();
        final QueryDef<Integer, Integer> query = QueryDef
                .<Integer, Integer>builder("q", (context, key) -> {
                    if (key == 3 && selectedChildClaimedSibling.getCount() != 0L) {
                        selectedChildClaimedSibling.countDown();
                        allowSiblingStart.countDown();
                        require(releaseSelectedCycle);
                    }
                    int result = key + 1;
                    for (final int child : context.forkAll(reference.get(), successors.get(key))) {
                        result += child;
                    }
                    return result;
                })
                .cycleStrategy(CycleStrategy.fallback((cycle, key, diagnostics) -> {
                    fallbackKeys.add(key);
                    return -key - 1;
                }))
                .build();
        reference.set(query);

        try (ExecutorService children = Executors.newFixedThreadPool(4);
             ExecutorService roots = Executors.newVirtualThreadPerTaskExecutor()) {
            final QueryEvaluator evaluator = QueryEvaluator.builder()
                    .executor(command -> {
                        final int submission = submissions.incrementAndGet();
                        children.submit(() -> {
                            if (submission == 2) {
                                require(allowSiblingStart);
                            }
                            command.run();
                        });
                    })
                    .scheduleHook((point, key) -> {
                        if (point == ScheduleHook.Point.WAIT_PARKING && key.equals(3)) {
                            siblingParked.countDown();
                        }
                        if (point == ScheduleHook.Point.RELEASED && key.equals(3)
                                && keyThreeTransitions.incrementAndGet() == 3) {
                            siblingFallbackHoldInstalled.countDown();
                        }
                        if (point == ScheduleHook.Point.RELEASED && key.equals(0)) {
                            require(siblingFallbackHoldInstalled);
                        }
                    })
                    .build();
            final Future<Integer> entry = roots.submit(() -> evaluator.get(query, 2));
            require(selectedChildClaimedSibling);
            require(siblingParked);
            releaseSelectedCycle.countDown();

            assertAll(
                    () -> assertThat(entry.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo(-3),
                    () -> assertThat(fallbackKeys).containsExactlyInAnyOrder(0, 1, 2, 3),
                    () -> assertThat(evaluator.get(query, 3)).isEqualTo(-4),
                    () -> assertThat(evaluator.waitingTasks()).isZero());
        }
    }

    @Test
    @DisplayName("fixpoint fan-out converges identically inline and on two child threads")
    void fixpointForkConvergesInBothModes() {
        assertFixpointFork(null);
        try (ExecutorService children = Executors.newFixedThreadPool(2)) {
            assertFixpointFork(children);
        }
    }

    @Test
    @DisplayName("a sibling reads a finished child's provisional hold without parking")
    void siblingReadsFinishedChildProvisionalHold() {
        final CountDownLatch xHeld = new CountDownLatch(1);
        final AtomicBoolean firstXRelease = new AtomicBoolean(true);
        final AtomicBoolean firstYRead = new AtomicBoolean(true);
        final AtomicInteger xParking = new AtomicInteger();
        final AtomicReference<QueryDef<String, Set<String>>> aRef = new AtomicReference<>();
        final AtomicReference<QueryDef<String, Set<String>>> bRef = new AtomicReference<>();
        final QueryDef<String, Set<String>> a = QueryDef
                .<String, Set<String>>builder("A", (context, key) -> {
                    final TreeSet<String> result = new TreeSet<>();
                    result.add("a");
                    for (final Set<String> child : context.forkAll(bRef.get(), List.of("x", "y"))) {
                        result.addAll(child);
                    }
                    return Collections.unmodifiableSortedSet(result);
                })
                .cycleStrategy(CycleStrategy.fixpoint(key -> Set.of(), QueryConcurrencyTest::union))
                .build();
        final QueryDef<String, Set<String>> b = QueryDef
                .<String, Set<String>>builder("B", (context, key) -> {
                    if ("y".equals(key)) {
                        await(xHeld);
                    }
                    final TreeSet<String> result = new TreeSet<>();
                    result.add(key);
                    result.addAll(context.get(aRef.get(), "root"));
                    if ("y".equals(key)) {
                        result.addAll(context.get(bRef.get(), "x"));
                        firstYRead.set(false);
                    }
                    return Collections.unmodifiableSortedSet(result);
                })
                .cycleStrategy(CycleStrategy.fixpoint(key -> Set.of(), QueryConcurrencyTest::union))
                .build();
        aRef.set(a);
        bRef.set(b);

        try (ExecutorService children = Executors.newFixedThreadPool(2)) {
            final QueryEvaluator evaluator = QueryEvaluator.builder()
                    .executor(children)
                    .scheduleHook((point, key) -> {
                        if (point == ScheduleHook.Point.RELEASED
                                && "x".equals(key)
                                && firstXRelease.getAndSet(false)) {
                            xHeld.countDown();
                        } else if (point == ScheduleHook.Point.WAIT_PARKING
                                && "x".equals(key)
                                && firstYRead.get()) {
                            xParking.incrementAndGet();
                        }
                    })
                    .build();

            assertAll(
                    () -> assertThat(evaluator.get(a, "root")).containsExactly("a", "x", "y"),
                    () -> assertThat(evaluator.get(b, "x")).containsExactly("a", "x", "y"),
                    () -> assertThat(evaluator.get(b, "y")).containsExactly("a", "x", "y"),
                    () -> assertThat(xParking).hasValue(0));
        }
    }

    @Test
    @DisplayName("a fixpoint description can wait for a sibling without holding the loop monitor")
    void fixpointDescriptionRunsOutsideLoopMonitor() throws Exception {
        final ReentrantLock descriptionLock = new ReentrantLock();
        final CountDownLatch lockHeld = new CountDownLatch(1);
        final CountDownLatch descriptionRequested = new CountDownLatch(1);
        final AtomicInteger descriptions = new AtomicInteger();
        final AtomicReference<QueryDef<String, Integer>> aRef = new AtomicReference<>();
        final AtomicReference<QueryDef<String, Integer>> bRef = new AtomicReference<>();
        final QueryDef<String, Integer> a = QueryDef
                .<String, Integer>builder("A", (context, key) -> {
                    final List<Integer> values = context.forkAll(bRef.get(), List.of("x", "y"));
                    return Math.max(values.get(0), values.get(1));
                })
                .cycleStrategy(CycleStrategy.fixpoint(key -> 0, (assumed, computed) -> computed))
                .describe(key -> {
                    descriptions.incrementAndGet();
                    descriptionRequested.countDown();
                    descriptionLock.lock();
                    try {
                        return "A(" + key + ")";
                    } finally {
                        descriptionLock.unlock();
                    }
                })
                .build();
        final QueryDef<String, Integer> b = QueryDef.of("B", (context, key) -> {
            if ("y".equals(key)) {
                descriptionLock.lock();
                try {
                    lockHeld.countDown();
                    await(descriptionRequested);
                    return context.get(aRef.get(), "root");
                } finally {
                    descriptionLock.unlock();
                }
            }
            await(lockHeld);
            return context.get(aRef.get(), "root");
        });
        aRef.set(a);
        bRef.set(b);

        try (ExecutorService children = Executors.newFixedThreadPool(2);
             ExecutorService roots = Executors.newVirtualThreadPerTaskExecutor()) {
            final QueryEvaluator evaluator = QueryEvaluator.builder().executor(children).build();
            final Future<Integer> result = roots.submit(() -> evaluator.get(a, "root"));

            assertAll(
                    () -> assertThat(result.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isZero(),
                    () -> assertThat(descriptions).hasValue(2),
                    () -> assertThat(evaluator.waitingTasks()).isZero());
        }
    }

    @Test
    @DisplayName("two children racing one stale provisional hold re-execute its provider once")
    void staleProvisionalTakeoverIsAtomic() {
        final CyclicBarrier secondIterationReads = new CyclicBarrier(2);
        final AtomicInteger participantCalls = new AtomicInteger();
        final AtomicInteger childCalls = new AtomicInteger();
        final AtomicReference<QueryDef<Integer, Integer>> ownerRef = new AtomicReference<>();
        final AtomicReference<QueryDef<Integer, Integer>> childRef = new AtomicReference<>();
        final AtomicReference<QueryDef<Integer, Integer>> participantRef = new AtomicReference<>();
        final QueryDef<Integer, Integer> owner = QueryDef
                .<Integer, Integer>builder("owner", (context, key) -> {
                    final List<Integer> values = context.forkAll(childRef.get(), List.of(1, 2));
                    return Math.max(values.get(0), values.get(1));
                })
                .cycleStrategy(CycleStrategy.fixpoint(key -> 0, (assumed, computed) -> computed))
                .build();
        final QueryDef<Integer, Integer> child = QueryDef.of("child", (context, key) -> {
            if (childCalls.incrementAndGet() > 2) {
                meet(secondIterationReads);
            }
            return context.get(participantRef.get(), 0);
        });
        final QueryDef<Integer, Integer> participant = QueryDef.of("participant", (context, key) -> {
            participantCalls.incrementAndGet();
            return Math.min(1, context.get(ownerRef.get(), 0) + 1);
        });
        ownerRef.set(owner);
        childRef.set(child);
        participantRef.set(participant);

        try (ExecutorService children = Executors.newFixedThreadPool(2)) {
            final QueryEvaluator evaluator = QueryEvaluator.builder().executor(children).build();

            assertAll(
                    () -> assertThat(evaluator.get(owner, 0)).isOne(),
                    () -> assertThat(participantCalls).hasValue(2),
                    () -> assertThat(childCalls).hasValue(4),
                    () -> assertThat(evaluator.waitingTasks()).isZero());
        }
    }

    @Test
    @DisplayName("a fixpoint fan-out recovers when a stale provisional take-over yields")
    void fixpointFanOutRecoversFromYieldingStaleTakeover() {
        final AtomicReference<QueryDef<Integer, Set<Integer>>> reachRef = new AtomicReference<>();
        final QueryDef<Integer, Set<Integer>> reach = QueryDef
                .<Integer, Set<Integer>>builder("reach", (context, node) -> {
                    final List<Integer> successors = switch (node) {
                        case 0 -> List.of(1, 4);
                        case 1 -> List.of(1, 2, 3);
                        case 2 -> List.of(2, 3, 4);
                        case 3 -> List.of(0, 2, 3, 4);
                        default -> List.of();
                    };
                    final TreeSet<Integer> result = new TreeSet<>();
                    result.add(node);
                    for (final Set<Integer> successor : context.forkAll(reachRef.get(), successors)) {
                        result.addAll(successor);
                    }
                    return Collections.unmodifiableSortedSet(result);
                })
                .cycleStrategy(CycleStrategy.fixpoint(key -> Set.of(), QueryConcurrencyTest::union))
                .build();
        reachRef.set(reach);

        try (ExecutorService children = Executors.newFixedThreadPool(2)) {
            final QueryEvaluator evaluator = QueryEvaluator.builder().executor(children).build();

            assertAll(
                    () -> assertThat(evaluator.get(reach, 0)).containsExactly(0, 1, 2, 3, 4),
                    () -> assertThat(evaluator.waitingTasks()).isZero());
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
                .cycleStrategy(CycleStrategy.fixpoint(key -> Set.of(), QueryConcurrencyTest::union))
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
            final QueryEvaluator evaluator = QueryEvaluator.builder()
                    .executor(colliding)
                    .scheduleHook((point, key) -> {
                        if (point == ScheduleHook.Point.ROOT_RETRY) {
                            newAttempt.set(true);
                        }
                    })
                    .build();

            assertAll(
                    () -> assertThat(evaluator.get(query, "root")).containsExactlyInAnyOrder("root", "left", "right"),
                    () -> assertThat(evaluator.yields()).isEqualTo(8L),
                    () -> assertThat(evaluator.waitingTasks()).isZero());
        }
    }

    @Test
    @DisplayName("an outsider parked during iteration sees only the converged value")
    void outsiderWaitsForFixpointFinalization() throws Exception {
        final CountDownLatch provisionalPublished = new CountDownLatch(1);
        final CountDownLatch outsiderParking = new CountDownLatch(1);
        final AtomicBoolean firstCRelease = new AtomicBoolean(true);
        final AtomicReference<QueryDef<String, Set<String>>> reference = new AtomicReference<>();
        final QueryDef<String, Set<String>> query = QueryDef
                .<String, Set<String>>builder("reach", (context, node) -> {
                    final TreeSet<String> result = new TreeSet<>();
                    result.add(node);
                    final List<String> successors = switch (node) {
                        case "a" -> List.of("b");
                        case "b" -> List.of("c");
                        case "c" -> List.of("a", "d");
                        default -> List.of();
                    };
                    for (final String successor : successors) {
                        result.addAll(context.get(reference.get(), successor));
                    }
                    return Collections.unmodifiableSortedSet(result);
                })
                .cycleStrategy(CycleStrategy.fixpoint(key -> Set.of(), QueryConcurrencyTest::union))
                .build();
        reference.set(query);
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .waitPollNanos(Long.MAX_VALUE)
                .scheduleHook((point, key) -> {
                    if (point == ScheduleHook.Point.RELEASED
                            && "c".equals(key)
                            && firstCRelease.getAndSet(false)) {
                        provisionalPublished.countDown();
                        await(outsiderParking);
                    } else if (point == ScheduleHook.Point.WAIT_PARKING && "c".equals(key)) {
                        outsiderParking.countDown();
                    }
                })
                .build();

        try (ExecutorService roots = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Set<String>> owner = roots.submit(() -> evaluator.get(query, "a"));
            require(provisionalPublished);
            final Future<Set<String>> outsider = roots.submit(() -> evaluator.get(query, "c"));

            assertAll(
                    () -> assertThat(owner.get(TIMEOUT_SECONDS, TimeUnit.SECONDS))
                            .containsExactly("a", "b", "c", "d"),
                    () -> assertThat(outsider.get(TIMEOUT_SECONDS, TimeUnit.SECONDS))
                            .containsExactly("a", "b", "c", "d"),
                    () -> assertThat(evaluator.waitingTasks()).isZero());
        }
    }

    @Test
    @DisplayName("an outsider parked before a three-iteration fixpoint sees only the final memo")
    void outsiderWaitsAcrossThreeFixpointIterations() throws Exception {
        final CountDownLatch provisionalPublished = new CountDownLatch(1);
        final CountDownLatch outsiderParking = new CountDownLatch(1);
        final AtomicBoolean firstBRelease = new AtomicBoolean(true);
        final AtomicInteger aCalls = new AtomicInteger();
        final AtomicInteger bCalls = new AtomicInteger();
        final AtomicReference<QueryDef<String, Integer>> aRef = new AtomicReference<>();
        final AtomicReference<QueryDef<String, Integer>> bRef = new AtomicReference<>();
        final QueryDef<String, Integer> a = QueryDef
                .<String, Integer>builder("A", (context, key) -> {
                    aCalls.incrementAndGet();
                    return Math.min(2, context.get(bRef.get(), "b"));
                })
                .cycleStrategy(CycleStrategy.fixpoint(key -> 0, (assumed, computed) -> computed))
                .build();
        final QueryDef<String, Integer> b = QueryDef
                .<String, Integer>builder("B", (context, key) -> {
                    bCalls.incrementAndGet();
                    return Math.min(2, context.get(aRef.get(), "a") + 1);
                })
                .cycleStrategy(CycleStrategy.fixpoint(key -> 0, (assumed, computed) -> computed))
                .build();
        aRef.set(a);
        bRef.set(b);
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .waitPollNanos(Long.MAX_VALUE)
                .scheduleHook((point, key) -> {
                    if (point == ScheduleHook.Point.RELEASED
                            && "b".equals(key)
                            && firstBRelease.getAndSet(false)) {
                        provisionalPublished.countDown();
                        await(outsiderParking);
                    } else if (point == ScheduleHook.Point.WAIT_PARKING && "b".equals(key)) {
                        outsiderParking.countDown();
                    }
                })
                .build();

        try (ExecutorService roots = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Integer> owner = roots.submit(() -> evaluator.get(a, "a"));
            require(provisionalPublished);
            final Future<Integer> outsider = roots.submit(() -> evaluator.get(b, "b"));

            assertAll(
                    () -> assertThat(owner.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo(2),
                    () -> assertThat(outsider.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo(2),
                    () -> assertThat(aCalls).hasValue(3),
                    () -> assertThat(bCalls).hasValue(3),
                    () -> assertThat(evaluator.waitingTasks()).isZero());
        }
    }

    @Test
    @DisplayName("concurrent roots entering one fixpoint cycle yield then converge")
    void concurrentFixpointRootsYieldAndConverge() throws Exception {
        final CyclicBarrier firstEntries = new CyclicBarrier(2);
        final AtomicBoolean firstA = new AtomicBoolean(true);
        final AtomicBoolean firstB = new AtomicBoolean(true);
        final AtomicReference<QueryDef<String, Set<String>>> reference = new AtomicReference<>();
        final QueryDef<String, Set<String>> query = QueryDef
                .<String, Set<String>>builder("reach", (context, node) -> {
                    if ("a".equals(node) && firstA.getAndSet(false)) {
                        meet(firstEntries);
                    } else if ("b".equals(node) && firstB.getAndSet(false)) {
                        meet(firstEntries);
                    }
                    final TreeSet<String> result = new TreeSet<>();
                    result.add(node);
                    final List<String> successors = switch (node) {
                        case "a" -> List.of("b");
                        case "b" -> List.of("c");
                        case "c" -> List.of("a", "d");
                        default -> List.of();
                    };
                    for (final String successor : successors) {
                        result.addAll(context.get(reference.get(), successor));
                    }
                    return Collections.unmodifiableSortedSet(result);
                })
                .cycleStrategy(CycleStrategy.fixpoint(key -> Set.of(), QueryConcurrencyTest::union))
                .build();
        reference.set(query);
        final QueryEvaluator evaluator = QueryEvaluator.create();

        try (ExecutorService roots = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Set<String>> fromA = roots.submit(() -> evaluator.get(query, "a"));
            final Future<Set<String>> fromB = roots.submit(() -> evaluator.get(query, "b"));

            assertAll(
                    () -> assertThat(fromA.get(TIMEOUT_SECONDS, TimeUnit.SECONDS))
                            .containsExactly("a", "b", "c", "d"),
                    () -> assertThat(fromB.get(TIMEOUT_SECONDS, TimeUnit.SECONDS))
                            .containsExactly("a", "b", "c", "d"),
                    () -> assertThat(evaluator.yields()).isGreaterThanOrEqualTo(1),
                    () -> assertThat(evaluator.waitingTasks()).isZero());
        }
    }

    @Test
    @DisplayName("an outsider waiting on a provisional participant receives its later failure cause")
    void outsiderReceivesFixpointParticipantFailure() throws Exception {
        final IllegalStateException cause = new IllegalStateException("participant failed");
        final AtomicInteger bCalls = new AtomicInteger();
        final CountDownLatch bHeld = new CountDownLatch(1);
        final CountDownLatch outsiderParking = new CountDownLatch(1);
        final AtomicBoolean firstBRelease = new AtomicBoolean(true);
        final AtomicReference<QueryDef<String, Integer>> aRef = new AtomicReference<>();
        final AtomicReference<QueryDef<String, Integer>> bRef = new AtomicReference<>();
        final QueryDef<String, Integer> a = QueryDef
                .<String, Integer>builder("A", (context, key) -> context.get(bRef.get(), "b"))
                .cycleStrategy(CycleStrategy.fixpoint(key -> 0, (assumed, computed) -> computed))
                .build();
        final QueryDef<String, Integer> b = QueryDef
                .<String, Integer>builder("B", (context, key) -> {
                    if (bCalls.incrementAndGet() > 1) {
                        throw cause;
                    }
                    return context.get(aRef.get(), "a") + 1;
                })
                .cycleStrategy(CycleStrategy.fixpoint(key -> 0, (assumed, computed) -> computed))
                .build();
        aRef.set(a);
        bRef.set(b);
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .waitPollNanos(Long.MAX_VALUE)
                .scheduleHook((point, key) -> {
                    if (point == ScheduleHook.Point.RELEASED
                            && "b".equals(key)
                            && firstBRelease.getAndSet(false)) {
                        bHeld.countDown();
                        await(outsiderParking);
                    } else if (point == ScheduleHook.Point.WAIT_PARKING && "b".equals(key)) {
                        outsiderParking.countDown();
                    }
                })
                .build();

        try (ExecutorService roots = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Integer> owner = roots.submit(() -> evaluator.get(a, "a"));
            require(bHeld);
            final Future<Integer> outsider = roots.submit(() -> evaluator.get(b, "b"));
            final Throwable ownerFailure = failure(owner);
            final Throwable outsiderFailure = failure(outsider);

            assertAll(
                    () -> assertThat(ownerFailure)
                            .isInstanceOf(QueryFailedException.class)
                            .hasCause(cause),
                    () -> assertThat(outsiderFailure)
                            .isInstanceOf(QueryFailedException.class)
                            .hasCause(cause),
                    () -> assertThat(evaluator.statistics().liveMemos()).isZero(),
                    () -> assertThat(evaluator.waitingTasks()).isZero());
        }
    }

    @Test
    @DisplayName("a lower child failure wins when a higher child yields through a join cycle")
    void lowerIndexFailureOutranksHigherChildYield() throws Exception {
        final CountDownLatch parentEntered = new CountDownLatch(1);
        final CountDownLatch allowFanOut = new CountDownLatch(1);
        final CountDownLatch externalWaiting = new CountDownLatch(1);
        final CountDownLatch childYielded = new CountDownLatch(1);
        final IllegalArgumentException low = new IllegalArgumentException("low");
        final AtomicReference<QueryDef<Integer, Integer>> parentRef = new AtomicReference<>();
        final AtomicReference<QueryDef<Integer, Integer>> externalRef = new AtomicReference<>();
        final QueryDef<Integer, Integer> child = QueryDef.of("child", (context, key) -> {
            if (key == 0) {
                await(childYielded);
                throw low;
            }
            await(externalWaiting);
            return context.get(externalRef.get(), 0);
        });
        final QueryDef<Integer, Integer> parent = QueryDef.of("parent", (context, key) -> {
            parentEntered.countDown();
            await(allowFanOut);
            return context.forkAll(child, List.of(0, 1)).size();
        });
        final QueryDef<Integer, Integer> external = QueryDef.of("external", (context, key) ->
                context.get(parentRef.get(), 0));
        parentRef.set(parent);
        externalRef.set(external);
        try (ExecutorService children = Executors.newFixedThreadPool(2);
             ExecutorService roots = Executors.newVirtualThreadPerTaskExecutor()) {
            final QueryEvaluator evaluator = QueryEvaluator.builder()
                    .executor(children)
                    .scheduleHook((point, key) -> {
                        if (point == ScheduleHook.Point.WAIT_PARKING && key.equals(0)) {
                            externalWaiting.countDown();
                        } else if (point == ScheduleHook.Point.YIELDING && key.equals(0)) {
                            childYielded.countDown();
                        }
                    })
                    .build();
            final Future<Integer> parentRoot = roots.submit(() -> evaluator.get(parent, 0));
            require(parentEntered);
            final Future<Integer> externalRoot = roots.submit(() -> evaluator.get(external, 0));
            require(externalWaiting);
            allowFanOut.countDown();

            assertAll(
                    () -> assertThat(failure(parentRoot)).isInstanceOf(QueryFailedException.class).hasCause(low),
                    () -> assertThat(failure(externalRoot)).isInstanceOf(QueryFailedException.class),
                    () -> assertThat(evaluator.waitingTasks()).isZero());
        }
    }

    @Test
    @DisplayName("results dependencies and accumulated values keep key order under parallel completion")
    void parallelFanOutKeepsKeyOrder() throws Exception {
        final int size = 64;
        final CountDownLatch entered = new CountDownLatch(size);
        final CountDownLatch[] releases = new CountDownLatch[size];
        for (int index = 0; index < size; index++) {
            releases[index] = new CountDownLatch(1);
        }
        final Accumulator<Integer> values = Accumulator.of("values");
        final QueryDef<Integer, Integer> child = QueryDef.of("child", (context, key) -> {
            entered.countDown();
            await(releases[key]);
            context.accumulate(values, key);
            return key;
        });
        final List<Integer> keys = List.of(
                0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15,
                16, 17, 18, 19, 20, 21, 22, 23, 24, 25, 26, 27, 28, 29, 30, 31,
                32, 33, 34, 35, 36, 37, 38, 39, 40, 41, 42, 43, 44, 45, 46, 47,
                48, 49, 50, 51, 52, 53, 54, 55, 56, 57, 58, 59, 60, 61, 62, 63);
        final QueryDef<Integer, List<Integer>> parent = QueryDef.of("parent", (context, key) ->
                context.forkAll(child, keys));

        try (ExecutorService childExecutor = Executors.newVirtualThreadPerTaskExecutor();
             ExecutorService rootExecutor = Executors.newVirtualThreadPerTaskExecutor()) {
            final QueryEvaluator evaluator = QueryEvaluator.builder().executor(childExecutor).build();
            final Future<List<Integer>> root = rootExecutor.submit(() -> evaluator.get(parent, 0));
            require(entered);
            for (int index = size - 1; index >= 0; index--) {
                releases[index].countDown();
            }
            assertAll(
                    () -> assertThat(root.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).containsExactlyElementsOf(keys),
                    () -> assertThat(evaluator.accumulated(parent, 0, values)).containsExactlyElementsOf(keys));
        }
    }

    @Test
    @DisplayName("one hundred concurrent absent input reads invoke the loader once")
    void absentInputLoaderRunsOnce() throws Exception {
        final AtomicInteger calls = new AtomicInteger();
        final CountDownLatch waiters = new CountDownLatch(99);
        final InputDef<Integer, String> input = InputDef.<Integer, String>builder("source")
                .loader(key -> {
                    calls.incrementAndGet();
                    await(waiters);
                    return null;
                })
                .build();
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .waitPollNanos(Long.MAX_VALUE)
                .scheduleHook((point, key) -> {
                    if (point == ScheduleHook.Point.WAIT_PARKING) {
                        waiters.countDown();
                    }
                })
                .build();

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final List<Future<String>> futures = new ArrayList<>();
            for (int index = 0; index < 100; index++) {
                futures.add(executor.submit(() -> evaluator.inputOrNull(input, 1)));
            }
            require(waiters);
            for (final Future<String> future : futures) {
                assertThat(future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isNull();
            }
        }
        assertAll(
                () -> assertThat(calls).hasValue(1),
                () -> assertThat(evaluator.waitingTasks()).isZero());
    }

    @Test
    @DisplayName("one hundred concurrent required-input reads share one absent loader result")
    void requiredAbsentInputLoaderRunsOnce() throws Exception {
        final AtomicInteger calls = new AtomicInteger();
        final CountDownLatch waiters = new CountDownLatch(99);
        final InputDef<Integer, String> input = InputDef.<Integer, String>builder("required")
                .loader(key -> {
                    calls.incrementAndGet();
                    await(waiters);
                    return null;
                })
                .build();
        final QueryDef<Integer, String> query = QueryDef.of("reader", (context, key) ->
                context.input(input, 1));
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .waitPollNanos(Long.MAX_VALUE)
                .scheduleHook((point, key) -> {
                    if (point == ScheduleHook.Point.WAIT_PARKING && key.equals(1)) {
                        waiters.countDown();
                    }
                })
                .build();

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final List<Future<String>> futures = new ArrayList<>();
            for (int key = 0; key < 100; key++) {
                final int rootKey = key;
                futures.add(executor.submit(() -> evaluator.get(query, rootKey)));
            }
            require(waiters);
            for (final Future<String> future : futures) {
                assertThat(failure(future))
                        .isInstanceOf(QueryFailedException.class)
                        .rootCause()
                        .isInstanceOf(NoSuchElementException.class);
            }
        }
        assertAll(
                () -> assertThat(calls).hasValue(1),
                () -> assertThat(evaluator.waitingTasks()).isZero());
    }

    @Test
    @DisplayName("a failing loader exception reaches every concurrent reader unchanged and then retries")
    void loaderFailureIsHandedOverUnchanged() throws Exception {
        final AtomicInteger calls = new AtomicInteger();
        final CountDownLatch waiters = new CountDownLatch(15);
        final IllegalStateException failure = new IllegalStateException("loader failed");
        final InputDef<Integer, String> input = InputDef.<Integer, String>builder("source")
                .loader(key -> {
                    calls.incrementAndGet();
                    await(waiters);
                    throw failure;
                })
                .build();
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .waitPollNanos(Long.MAX_VALUE)
                .scheduleHook((point, key) -> {
                    if (point == ScheduleHook.Point.WAIT_PARKING) {
                        waiters.countDown();
                    }
                })
                .build();

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final List<Future<String>> futures = new ArrayList<>();
            for (int index = 0; index < 16; index++) {
                futures.add(executor.submit(() -> evaluator.inputOrNull(input, 1)));
            }
            require(waiters);
            for (final Future<String> future : futures) {
                assertThat(failure(future)).isSameAs(failure);
            }
        }
        assertThatThrownBy(() -> evaluator.inputOrNull(input, 1)).isSameAs(failure);
        assertAll(
                () -> assertThat(calls).hasValue(2),
                () -> assertThat(evaluator.waitingTasks()).isZero());
    }

    @Test
    @DisplayName("a cancelled loader lets an uncancelled parked reader retry the load")
    void cancelledLoaderLetsUncancelledWaiterRetry() throws Exception {
        final AtomicInteger calls = new AtomicInteger();
        final CountDownLatch loaderEntered = new CountDownLatch(1);
        final CountDownLatch waiterParked = new CountDownLatch(1);
        final InputDef<Integer, String> input = InputDef.<Integer, String>builder("source")
                .loader(key -> {
                    if (calls.incrementAndGet() == 1) {
                        loaderEntered.countDown();
                        await(waiterParked);
                        throw CancelledException.shared();
                    }
                    return "recovered";
                })
                .build();
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .waitPollNanos(Long.MAX_VALUE)
                .scheduleHook((point, key) -> {
                    if (point == ScheduleHook.Point.WAIT_PARKING && key.equals(1)) {
                        waiterParked.countDown();
                    }
                })
                .build();

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<String> owner = executor.submit(() -> evaluator.inputOrNull(input, 1));
            require(loaderEntered);
            final Future<String> waiter = executor.submit(() -> evaluator.inputOrNull(input, 1));
            require(waiterParked);

            assertAll(
                    () -> assertThat(failure(owner)).isSameAs(CancelledException.shared()),
                    () -> assertThat(waiter.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo("recovered"),
                    () -> assertThat(calls).hasValue(2),
                    () -> assertThat(evaluator.waitingTasks()).isZero());
        }
    }

    @Test
    @DisplayName("concurrent first use of query and input definitions preserves every table")
    void concurrentDefinitionTableGrowthPreservesTables() throws Exception {
        final AtomicInteger firstQueryCalls = new AtomicInteger();
        final AtomicInteger secondQueryCalls = new AtomicInteger();
        final AtomicInteger firstInputCalls = new AtomicInteger();
        final AtomicInteger secondInputCalls = new AtomicInteger();
        final QueryDef<Integer, Integer> firstQuery = QueryDef.of("firstQuery", (context, key) -> {
            firstQueryCalls.incrementAndGet();
            return key;
        });
        final QueryDef<Integer, Integer> secondQuery = QueryDef.of("secondQuery", (context, key) -> {
            secondQueryCalls.incrementAndGet();
            return key;
        });
        final InputDef<Integer, Integer> firstInput = InputDef.<Integer, Integer>builder("firstInput")
                .loader(key -> {
                    firstInputCalls.incrementAndGet();
                    return key;
                })
                .build();
        final InputDef<Integer, Integer> secondInput = InputDef.<Integer, Integer>builder("secondInput")
                .loader(key -> {
                    secondInputCalls.incrementAndGet();
                    return key;
                })
                .build();

        try (ExecutorService executor = Executors.newFixedThreadPool(4)) {
            for (int round = 0; round < 100; round++) {
                final QueryEvaluator evaluator = QueryEvaluator.create();
                final CyclicBarrier start = new CyclicBarrier(4);
                final Future<Integer> queryOne = executor.submit(() -> {
                    meet(start);
                    return evaluator.get(firstQuery, 1);
                });
                final Future<Integer> queryTwo = executor.submit(() -> {
                    meet(start);
                    return evaluator.get(secondQuery, 2);
                });
                final Future<Integer> inputOne = executor.submit(() -> {
                    meet(start);
                    return evaluator.inputOrNull(firstInput, 3);
                });
                final Future<Integer> inputTwo = executor.submit(() -> {
                    meet(start);
                    return evaluator.inputOrNull(secondInput, 4);
                });
                assertAll(
                        () -> assertThat(queryOne.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isOne(),
                        () -> assertThat(queryTwo.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo(2),
                        () -> assertThat(inputOne.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo(3),
                        () -> assertThat(inputTwo.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo(4),
                        () -> assertThat(evaluator.get(firstQuery, 1)).isOne(),
                        () -> assertThat(evaluator.get(secondQuery, 2)).isEqualTo(2),
                        () -> assertThat(evaluator.inputOrNull(firstInput, 3)).isEqualTo(3),
                        () -> assertThat(evaluator.inputOrNull(secondInput, 4)).isEqualTo(4));
            }
        }
        assertAll(
                () -> assertThat(firstQueryCalls).hasValue(100),
                () -> assertThat(secondQueryCalls).hasValue(100),
                () -> assertThat(firstInputCalls).hasValue(100),
                () -> assertThat(secondInputCalls).hasValue(100));
    }

    @Test
    @DisplayName("same-thread provider and loader roots are rejected while another evaluator remains callable")
    void sameThreadReentrancyIsRejected() {
        final QueryEvaluator other = QueryEvaluator.create();
        final QueryDef<Integer, Integer> identity = QueryDef.of("identity", (context, key) -> key);
        final AtomicReference<QueryEvaluator> providerEvaluator = new AtomicReference<>();
        final QueryDef<Integer, Integer> provider = QueryDef.of("provider", (context, key) -> {
            assertThat(other.get(identity, key)).isEqualTo(key);
            return providerEvaluator.get().get(identity, key);
        });
        final QueryEvaluator evaluator = QueryEvaluator.create();
        providerEvaluator.set(evaluator);
        final AtomicReference<QueryEvaluator> loaderEvaluator = new AtomicReference<>();
        final AtomicReference<InputDef<Integer, String>> inputReference = new AtomicReference<>();
        final InputDef<Integer, String> input = InputDef.<Integer, String>builder("source")
                .loader(key -> loaderEvaluator.get().inputOrNull(inputReference.get(), key + 1))
                .build();
        inputReference.set(input);
        final QueryEvaluator inputEvaluator = QueryEvaluator.create();
        loaderEvaluator.set(inputEvaluator);

        assertAll(
                () -> assertThatThrownBy(() -> evaluator.get(provider, 1))
                        .isInstanceOf(QueryFailedException.class)
                        .rootCause()
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("providers read through QueryContext.get"),
                () -> assertThatThrownBy(() -> inputEvaluator.inputOrNull(input, 1))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("loaders must not call the evaluator"));
    }

    @Test
    @DisplayName("seeded query DAGs have identical values and accumulations under concurrent roots")
    void randomizedDagMatchesInlineEvaluation() throws Exception {
        final List<Integer> roots = List.of(192, 193, 194, 195, 196, 197, 198, 199);
        for (long seed = 1L; seed <= 20L; seed++) {
            final SplittableRandom random = new SplittableRandom(seed);
            final List<List<Integer>> dependencies = new ArrayList<>();
            dependencies.add(List.of());
            for (int key = 1; key < 200; key++) {
                final ArrayList<Integer> keys = new ArrayList<>();
                keys.add(key - 1);
                final int extras = random.nextInt(3);
                for (int extra = 0; extra < extras; extra++) {
                    final int dependency = random.nextInt(key);
                    if (!keys.contains(dependency)) {
                        keys.add(dependency);
                    }
                }
                dependencies.add(List.copyOf(keys));
            }
            final Accumulator<Integer> visits = Accumulator.of("visits-" + seed);
            final AtomicReference<QueryDef<Integer, Integer>> reference = new AtomicReference<>();
            final QueryDef<Integer, Integer> query = QueryDef.of("dag-" + seed, (context, key) -> {
                final List<Integer> children = context.forkAll(reference.get(), dependencies.get(key));
                int value = key + 1;
                for (final int child : children) {
                    value = (value * 31) + child;
                }
                context.accumulate(visits, key);
                return value;
            });
            reference.set(query);
            final QueryEvaluator inline = QueryEvaluator.builder().maxDepth(DEEP_DAG_MAX_DEPTH).build();
            final List<Integer> expectedValues = new ArrayList<>();
            final List<List<Integer>> expectedVisits = new ArrayList<>();
            for (final int root : roots) {
                expectedValues.add(inline.get(query, root));
                expectedVisits.add(inline.accumulated(query, root, visits));
            }

            final ThreadFactory factory = Thread.ofPlatform()
                    .name("query-dag-", 0L)
                    .stackSize(DEEP_DAG_STACK_BYTES)
                    .factory();
            try (ExecutorService executor = Executors.newFixedThreadPool(32, factory)) {
                final QueryEvaluator concurrent = QueryEvaluator.builder()
                        .executor(executor)
                        .maxDepth(DEEP_DAG_MAX_DEPTH)
                        .build();
                final CyclicBarrier start = new CyclicBarrier(roots.size());
                final List<Future<Integer>> futures = new ArrayList<>();
                for (final int root : roots) {
                    futures.add(executor.submit(() -> {
                        meet(start);
                        return concurrent.get(query, root);
                    }));
                }
                for (int index = 0; index < roots.size(); index++) {
                    assertThat(futures.get(index).get(TIMEOUT_SECONDS, TimeUnit.SECONDS))
                            .isEqualTo(expectedValues.get(index));
                    assertThat(concurrent.accumulated(query, roots.get(index), visits))
                            .containsExactlyElementsOf(expectedVisits.get(index));
                }
                assertAll(
                        () -> assertThat(concurrent.statistics().executions()).isEqualTo(200),
                        () -> assertThat(concurrent.waitingTasks()).isZero());
            }
            assertThat(inline.statistics().executions()).isEqualTo(200);
        }
    }

    @Test
    @DisplayName("seeded cyclic graphs have the same value-or-cycle outcomes under concurrent roots")
    void randomizedCyclesMatchSequentialEvaluation() throws Exception {
        final List<Integer> roots = List.of(192, 193, 194, 195, 196, 197, 198, 199);
        for (long seed = 1L; seed <= 20L; seed++) {
            final SplittableRandom random = new SplittableRandom(seed);
            final int[] next = new int[200];
            for (int key = 0; key < next.length; key++) {
                next[key] = random.nextInt(5) == 0 ? -1 : random.nextInt(next.length);
            }
            next[198] = 199;
            next[199] = 198;
            final AtomicReference<QueryDef<Integer, Integer>> reference = new AtomicReference<>();
            final QueryDef<Integer, Integer> query = QueryDef.of("graph-" + seed, (context, key) ->
                    next[key] < 0 ? key : context.get(reference.get(), next[key]) + 1);
            reference.set(query);
            final QueryEvaluator sequential = QueryEvaluator.create();
            final List<String> expected = new ArrayList<>();
            for (final int root : roots) {
                expected.add(outcome(sequential, query, root));
            }

            final ThreadFactory factory = Thread.ofVirtual().name("query-cycle-", 0L).factory();
            try (ExecutorService executor = Executors.newFixedThreadPool(32, factory)) {
                final QueryEvaluator concurrent = QueryEvaluator.create();
                final CyclicBarrier start = new CyclicBarrier(roots.size());
                final List<Future<String>> futures = new ArrayList<>();
                for (final int root : roots) {
                    futures.add(executor.submit(() -> {
                        meet(start);
                        return outcome(concurrent, query, root);
                    }));
                }
                for (int index = 0; index < roots.size(); index++) {
                    assertThat(futures.get(index).get(TIMEOUT_SECONDS, TimeUnit.SECONDS))
                            .isEqualTo(expected.get(index));
                }
                assertAll(
                        () -> assertThat(concurrent.yields()).isLessThan(64),
                        () -> assertThat(concurrent.waitingTasks()).isZero());
            }
        }
    }

    @Test
    @DisplayName("readers on other threads observe every non-final field assigned before memo publication")
    void memoPublicationMakesValuesVisible() throws Exception {
        final int keyCount = 10_000;
        final AtomicInteger executions = new AtomicInteger();
        final QueryDef<Integer, MutableValue> query = QueryDef.of("value", (context, key) -> {
            executions.incrementAndGet();
            final MutableValue value = new MutableValue();
            value.number = key;
            value.text = "value-" + key;
            return value;
        });
        final QueryEvaluator evaluator = QueryEvaluator.create();

        try (ExecutorService executor = Executors.newFixedThreadPool(8)) {
            final List<Future<?>> readers = new ArrayList<>();
            for (int thread = 0; thread < 8; thread++) {
                readers.add(executor.submit(() -> {
                    for (int key = 0; key < keyCount; key++) {
                        final MutableValue value = evaluator.get(query, key);
                        if (value.number != key || !value.text.equals("value-" + key)) {
                            throw new AssertionError("partially published value for key " + key);
                        }
                    }
                }));
            }
            for (final Future<?> reader : readers) {
                reader.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            }
        }
        assertAll(
                () -> assertThat(executions).hasValue(keyCount),
                () -> assertThat(evaluator.waitingTasks()).isZero());
    }

    /**
     * Verifies one fixpoint cycle whose provisional dependencies arrive through fan-out.
     *
     * @param childExecutor the child executor, or {@code null} for inline execution
     */
    private static void assertFixpointFork(@Nullable final Executor childExecutor) {
        final AtomicInteger aCalls = new AtomicInteger();
        final AtomicInteger xCalls = new AtomicInteger();
        final AtomicInteger yCalls = new AtomicInteger();
        final AtomicReference<QueryDef<String, Set<String>>> aRef = new AtomicReference<>();
        final AtomicReference<QueryDef<String, Set<String>>> bRef = new AtomicReference<>();
        final QueryDef<String, Set<String>> a = QueryDef
                .<String, Set<String>>builder("A", (context, key) -> {
                    aCalls.incrementAndGet();
                    final TreeSet<String> result = new TreeSet<>();
                    result.add("a");
                    for (final Set<String> child : context.forkAll(bRef.get(), List.of("x", "y"))) {
                        result.addAll(child);
                    }
                    return Collections.unmodifiableSortedSet(result);
                })
                .cycleStrategy(CycleStrategy.fixpoint(key -> Set.of(), QueryConcurrencyTest::union))
                .build();
        final QueryDef<String, Set<String>> b = QueryDef
                .<String, Set<String>>builder("B", (context, key) -> {
                    if ("x".equals(key)) {
                        xCalls.incrementAndGet();
                    } else {
                        yCalls.incrementAndGet();
                    }
                    final TreeSet<String> result = new TreeSet<>();
                    result.add(key);
                    result.addAll(context.get(aRef.get(), "root"));
                    return Collections.unmodifiableSortedSet(result);
                })
                .cycleStrategy(CycleStrategy.fixpoint(key -> Set.of(), QueryConcurrencyTest::union))
                .build();
        aRef.set(a);
        bRef.set(b);
        final QueryEvaluator.Builder builder = QueryEvaluator.builder();
        if (childExecutor != null) {
            builder.executor(childExecutor);
        }
        final QueryEvaluator evaluator = builder.build();

        assertAll(
                () -> assertThat(evaluator.get(a, "root")).containsExactly("a", "x", "y"),
                () -> assertThat(evaluator.get(b, "x")).containsExactly("a", "x", "y"),
                () -> assertThat(evaluator.get(b, "y")).containsExactly("a", "x", "y"),
                () -> assertThat(aCalls).hasValue(2),
                () -> assertThat(xCalls).hasValue(2),
                () -> assertThat(yCalls).hasValue(2),
                () -> assertThat(evaluator.statistics().cycles()).isOne());
    }

    /**
     * Returns an immutable sorted union for set-valued fixpoint tests.
     *
     * @param left the first value
     * @param right the second value
     * @return the immutable sorted union
     */
    @NotNull
    private static <T extends Comparable<? super T>> Set<T> union(@NotNull final Set<T> left,
                                                                    @NotNull final Set<T> right) {
        final TreeSet<T> result = new TreeSet<>(left);
        result.addAll(right);
        return Collections.unmodifiableSortedSet(result);
    }

    /**
     * Verifies deterministic fallback recovery for inline and concurrent fan-out.
     *
     * @param childExecutor the child executor, or {@code null} for inline execution
     */
    private static void assertFallbackHeadOverFork(@Nullable final Executor childExecutor) {
        final CountDownLatch childOneEntered = new CountDownLatch(1);
        final AtomicReference<QueryDef<Integer, Integer>> headRef = new AtomicReference<>();
        final AtomicReference<QueryDef<Integer, Integer>> childRef = new AtomicReference<>();
        final QueryDef<Integer, Integer> child = QueryDef
                .<Integer, Integer>builder("child", (context, key) -> {
                    if (key == 0) {
                        if (childExecutor != null) {
                            await(childOneEntered);
                        }
                        return context.get(childRef.get(), 1);
                    }
                    childOneEntered.countDown();
                    return context.get(headRef.get(), 0);
                })
                .cycleStrategy(CycleStrategy.fallback((cycle, key, diagnostics) -> 7))
                .build();
        final QueryDef<Integer, Integer> head = QueryDef
                .<Integer, Integer>builder("head", (context, key) ->
                        context.forkAll(childRef.get(), List.of(0, 1)).size())
                .cycleStrategy(CycleStrategy.fallback((cycle, key, diagnostics) -> 0))
                .build();
        childRef.set(child);
        headRef.set(head);
        final QueryEvaluator.Builder builder = QueryEvaluator.builder();
        if (childExecutor != null) {
            builder.executor(childExecutor);
        }
        final QueryEvaluator evaluator = builder.build();

        assertAll(
                () -> assertThat(evaluator.get(head, 0)).isZero(),
                () -> assertThat(evaluator.get(child, 0)).isEqualTo(7),
                () -> assertThat(evaluator.get(child, 1)).isEqualTo(7),
                () -> assertThat(evaluator.waitingTasks()).isZero());
    }

    /**
     * Verifies index-ordered failure selection without depending on concurrent completion order.
     *
     * @param childExecutor the child executor, or {@code null} for inline execution
     */
    private static void assertImmediateLowestIndexFailure(@Nullable final Executor childExecutor) {
        final IllegalArgumentException low = new IllegalArgumentException("low");
        final IllegalStateException high = new IllegalStateException("high");
        final QueryDef<Integer, Integer> child = QueryDef.of("child", (context, key) -> {
            if (key == 0) {
                throw low;
            }
            throw high;
        });
        final QueryDef<Integer, Integer> parent = QueryDef.of("parent", (context, key) ->
                context.forkAll(child, List.of(0, 1)).size());
        final QueryEvaluator.Builder builder = QueryEvaluator.builder();
        if (childExecutor != null) {
            builder.executor(childExecutor);
        }
        final QueryEvaluator evaluator = builder.build();

        assertThatThrownBy(() -> evaluator.get(parent, 0))
                .isInstanceOf(QueryFailedException.class)
                .hasCause(low);
    }

    /**
     * Verifies one cross-root join cycle with the selected child executor.
     *
     * @param childExecutor the inline or concurrent child executor
     */
    private static void assertCycleThroughJoin(@NotNull final Executor childExecutor) {
        final CyclicBarrier firstAttempt = new CyclicBarrier(2);
        final AtomicBoolean firstChild = new AtomicBoolean(true);
        final AtomicBoolean firstX = new AtomicBoolean(true);
        final AtomicReference<QueryDef<Integer, Integer>> parentRef = new AtomicReference<>();
        final AtomicReference<QueryDef<Integer, Integer>> xRef = new AtomicReference<>();
        final QueryDef<Integer, Integer> child = QueryDef.of("child", (context, key) -> {
            if (firstChild.getAndSet(false)) {
                meet(firstAttempt);
            }
            return context.get(xRef.get(), key);
        });
        final QueryDef<Integer, Integer> parent = QueryDef.of("parent", (context, key) ->
                context.forkAll(child, List.of(key)).getFirst());
        final QueryDef<Integer, Integer> x = QueryDef.of("x", (context, key) -> {
            if (firstX.getAndSet(false)) {
                meet(firstAttempt);
            }
            return context.get(parentRef.get(), key);
        });
        parentRef.set(parent);
        xRef.set(x);
        final QueryEvaluator evaluator = QueryEvaluator.builder().executor(childExecutor).build();

        try (ExecutorService roots = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Integer> parentRoot = roots.submit(() -> evaluator.get(parent, 1));
            final Future<Integer> xRoot = roots.submit(() -> evaluator.get(x, 1));

            assertAll(
                    () -> assertThat(failure(parentRoot)).isInstanceOf(QueryCycleException.class),
                    () -> assertThat(failure(xRoot)).isInstanceOf(QueryCycleException.class),
                    () -> assertThat(evaluator.waitingTasks()).isZero());
        }
    }

    /**
     * Evaluates one graph root to a stable value-or-normalized-cycle representation.
     *
     * @param evaluator the evaluator to use
     * @param query the generated graph query
     * @param root the root key
     * @return the value or normalized cycle descriptions
     */
    @NotNull
    private static String outcome(@NotNull final QueryEvaluator evaluator,
                                  @NotNull final QueryDef<Integer, Integer> query,
                                  final int root) {
        try {
            return "value:" + evaluator.get(query, root);
        } catch (final QueryCycleException failure) {
            final StringBuilder result = new StringBuilder("cycle:");
            for (final QueryFrame frame : failure.cycle().normalized()) {
                if (result.length() > "cycle:".length()) {
                    result.append(" -> ");
                }
                result.append(frame.description());
            }
            return result.toString();
        }
    }

    /**
     * Runs one side of the repeated same-key race.
     *
     * @param evaluator the shared evaluator
     * @param query the identity query
     * @param start the per-key rendezvous
     */
    private static void runRaces(@NotNull final QueryEvaluator evaluator,
                                 @NotNull final QueryDef<Integer, Integer> query,
                                 @NotNull final CyclicBarrier start) {
        for (int key = 0; key < 10_000; key++) {
            meet(start);
            final int value = evaluator.get(query, key);
            if (value != key) {
                throw new AssertionError("wrong value for key " + key + ": " + value);
            }
        }
    }

    /**
     * Waits for a latch within the suite watchdog.
     *
     * @param latch the latch to await
     */
    private static void require(@NotNull final CountDownLatch latch) {
        try {
            if (!latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                throw new AssertionError("coordination timed out");
            }
        } catch (final InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new AssertionError(failure);
        }
    }

    /**
     * Waits for a latch under the suite watchdog.
     *
     * @param latch the latch to await
     */
    private static void await(@NotNull final CountDownLatch latch) {
        require(latch);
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
     * Returns a future's underlying task failure within the suite watchdog.
     *
     * @param future the failed task
     * @return the exact throwable raised by the task
     */
    @NotNull
    private static Throwable failure(@NotNull final Future<?> future) {
        try {
            future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            throw new AssertionError("future completed successfully");
        } catch (final ExecutionException failure) {
            return java.util.Objects.requireNonNull(failure.getCause(), "cause");
        } catch (final Exception failure) {
            throw new AssertionError(failure);
        }
    }

    /**
     * Reports cancellation once, then retracts it on the following poll.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class OneShotCancellation implements Cancellation {

        /**
         * Pending one-time cancellation observation.
         */
        @NotNull
        private final AtomicBoolean requested = new AtomicBoolean();

        /**
         * Creates an initially active token.
         */
        private OneShotCancellation() {
        }

        /**
         * Requests cancellation for exactly one subsequent poll.
         */
        private void requestOnce() {
            this.requested.set(true);
        }

        /**
         * Returns the current request and immediately retracts it.
         *
         * @return whether this poll consumed the one-time request
         */
        @Override
        public boolean isCancelled() {
            return this.requested.getAndSet(false);
        }
    }

    /**
     * Supplies a key whose hash lookup fails with an unrelated unsupported-operation exception.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ThrowingHashKey {

        /**
         * Rejects hash-table lookup to simulate user key code failing inside a dependency read.
         *
         * @return no hash value
         * @throws UnsupportedOperationException always
         */
        @Override
        public int hashCode() {
            throw new UnsupportedOperationException("bad hash");
        }

        /**
         * Preserves identity equality for the deliberately unusable key.
         *
         * @param object the candidate key
         * @return whether the candidate is this key
         */
        @Override
        public boolean equals(@Nullable final Object object) {
            return this == object;
        }
    }

    /**
     * Supplies a key list whose snapshot operation fails before fan-out begins.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ToArrayFailingList extends java.util.AbstractList<Integer> {

        /**
         * Returns one placeholder element for the abstract list contract.
         *
         * @param index the requested position
         * @return the requested position as an integer
         */
        @NotNull
        @Override
        public Integer get(final int index) {
            return index;
        }

        /**
         * Returns the placeholder list size.
         *
         * @return one
         */
        @Override
        public int size() {
            return 1;
        }

        /**
         * Rejects snapshot creation to simulate user list code failing before child dispatch.
         *
         * @return no snapshot
         * @throws UnsupportedOperationException always
         */
        @NotNull
        @Override
        public Object[] toArray() {
            throw new UnsupportedOperationException("no toArray");
        }
    }

    /**
     * Supplies one identity-observable immutable memo value.
     *
     * @param value the literal payload
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Box(int value) {
    }

    /**
     * Records cycle callback count without retaining frame graphs.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CountingCycleListener implements QueryListener {

        /**
         * Number of reported cycle callbacks.
         */
        @NotNull
        private final AtomicInteger cycles = new AtomicInteger();

        /**
         * Creates an empty counter.
         */
        private CountingCycleListener() {
        }

        /**
         * Counts one cycle callback.
         *
         * @param cycle the reported cycle
         * @param headStrategy the head strategy
         */
        @Override
        public void cycle(@NotNull final QueryCycle cycle,
                          @NotNull final CycleStrategy<?, ?> headStrategy) {
            this.cycles.incrementAndGet();
        }
    }

    /**
     * Carries fields intentionally assigned after construction to test volatile memo publication.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MutableValue {

        /**
         * Integer assigned before provider return.
         */
        private int number;

        /**
         * Text assigned before provider return.
         */
        @NotNull
        private String text = "";

        /**
         * Creates one uninitialized value.
         */
        private MutableValue() {
        }
    }
}
