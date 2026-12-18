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

package de.splatgames.aether.nodes.runtime;

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.control.BudgetLimits;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies evaluator stop races, permit ownership, nested runs and bounded closure.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EvaluatorConcurrencyTest {

    /**
     * Locationless call site reused by the deep-stack worker test.
     */
    private static final GuestCallSite RECURSIVE_SITE = new GuestCallSite("recursive", null);

    @Test
    @Timeout(60)
    @DisplayName("a deadline wakes an interruptible host wait and reports the deadline abort")
    void deadlineInterruptsHostWait() throws InterruptedException {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch neverReleased = new CountDownLatch(1);
        final AtomicReference<Thread> worker = new AtomicReference<>();
        final Evaluator evaluator = Evaluator.builder()
                .limits(ExecutionLimits.DEFAULTS.withDeadline(Duration.ofMillis(50L)))
                .unresponsiveGrace(Duration.ofMillis(200L))
                .maxThreads(1)
                .build();
        final EvaluationResult<String> result;
        try {
            result = evaluator.run(context -> {
                worker.set(Thread.currentThread());
                entered.countDown();
                neverReleased.await(60L, TimeUnit.SECONDS);
                return "unreachable";
            });
        } finally {
            evaluator.close();
        }

        assertThat(entered.getCount()).isZero();
        assertThat(result).isInstanceOfSatisfying(EvaluationResult.Aborted.class, aborted ->
                assertThat(aborted.abort()).isInstanceOfSatisfying(DeadlineExceeded.class, exceeded ->
                        assertThat(exceeded.deadline()).isEqualTo(Duration.ofMillis(50L))));
        joinWorker(worker.get());
    }

    @Test
    @Timeout(60)
    @DisplayName("a context construction failure completes its pool caller with a failed outcome")
    void contextConstructionFailureCompletesCaller() throws InterruptedException {
        final AtomicBoolean invoked = new AtomicBoolean();
        final AtomicInteger clockReads = new AtomicInteger();
        final LongSupplier clock = () -> {
            if (clockReads.getAndIncrement() == 0) {
                return 0L;
            }
            throw new IllegalStateException("clock failed");
        };
        final Budget budget = Budget.builder()
                .limits(BudgetLimits.defaults().withTimeout(Duration.ofSeconds(30L)))
                .clock(clock)
                .build();
        final AtomicReference<EvaluationResult<String>> outcome = new AtomicReference<>();
        final Evaluator evaluator = Evaluator.builder().maxThreads(1).build();
        final Thread caller = Thread.ofPlatform().daemon(true).unstarted(() -> outcome.set(evaluator.run(
                context -> {
                    invoked.set(true);
                    return "unexpected";
                },
                Evaluator.Overrides.defaults().withBudget(budget))));

        try {
            caller.start();
            caller.join(60_000L);

            assertAll(
                    () -> assertThat(caller.isAlive()).as("caller ended within two seconds").isFalse(),
                    () -> assertThat(invoked).isFalse(),
                    () -> assertThat(outcome.get()).isInstanceOfSatisfying(
                            EvaluationResult.Failed.class,
                            failed -> assertThat(failed.failure())
                                    .isInstanceOf(IllegalStateException.class)
                                    .hasMessage("clock failed")));
        } finally {
            evaluator.close();
        }
    }

    @Test
    @Timeout(60)
    @DisplayName("a stopped worker cannot leak a late interrupt into the next evaluation")
    void clearsLateWorkerInterrupt() throws InterruptedException {
        final CountDownLatch neverReleased = new CountDownLatch(1);
        final AtomicReference<Thread> worker = new AtomicReference<>();
        final Evaluator evaluator = Evaluator.builder()
                .limits(ExecutionLimits.DEFAULTS.withDeadline(Duration.ofMillis(50L)))
                .unresponsiveGrace(Duration.ofMillis(200L))
                .maxThreads(1)
                .build();
        try {
            final EvaluationResult<String> first = evaluator.run(context -> {
                worker.set(Thread.currentThread());
                neverReleased.await(60L, TimeUnit.SECONDS);
                return "unreachable";
            });
            final EvaluationResult<Boolean> second = evaluator.run(
                    context -> Thread.currentThread().isInterrupted(),
                    Evaluator.Overrides.defaults().withLimits(ExecutionLimits.DEFAULTS));

            assertAll(
                    () -> assertThat(first).isInstanceOf(EvaluationResult.Aborted.class),
                    () -> assertThat(second.valueOrThrow()).isFalse());
        } finally {
            evaluator.close();
        }
        joinWorker(worker.get());
    }

    @Test
    @Timeout(60)
    @DisplayName("a stop after evaluation returns does not replace its completed result")
    void stopAfterEvaluationReturnKeepsCompletion() throws InterruptedException {
        final CountDownLatch afterReturn = new CountDownLatch(1);
        final CountDownLatch releaseStats = new CountDownLatch(1);
        final AtomicInteger clockReads = new AtomicInteger();
        final ExecutionContext.Builder builder = ExecutionContext.builder().clock(() -> {
            final int reading = clockReads.getAndIncrement();
            if (reading == 1) {
                afterReturn.countDown();
                awaitIgnoringInterrupts(releaseStats);
            }
            return reading;
        });
        final EvaluationRun<String> run = new EvaluationRun<>(
                context -> "completed",
                builder,
                0L,
                DiagnosticList.empty(),
                Duration.ofSeconds(1L),
                true,
                Cancellation.NONE);
        final Thread worker = Thread.ofPlatform().unstarted(run::execute);

        worker.start();
        assertThat(afterReturn.await(60L, TimeUnit.SECONDS))
                .as("evaluation returned and statistics began within two seconds")
                .isTrue();
        assertThat(run.requestClose()).isTrue();
        releaseStats.countDown();
        worker.join(60_000L);

        assertAll(
                () -> assertThat(worker.isAlive()).as("worker ended within two seconds").isFalse(),
                () -> assertThat(run.await()).isInstanceOfSatisfying(
                        EvaluationResult.Completed.class,
                        completed -> assertThat(completed.value()).isEqualTo("completed")));
    }

    @Test
    @Timeout(60)
    @DisplayName("interrupting the waiting caller stops the worker and restores the caller flag")
    void callerInterruptStopsEvaluationAndIsRestored() throws InterruptedException {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch neverReleased = new CountDownLatch(1);
        final AtomicReference<EvaluationResult<String>> outcome = new AtomicReference<>();
        final AtomicBoolean restored = new AtomicBoolean();
        final AtomicReference<Thread> worker = new AtomicReference<>();
        final Evaluator evaluator = Evaluator.builder()
                .unresponsiveGrace(Duration.ofMillis(200L))
                .maxThreads(1)
                .build();
        final Thread caller = Thread.ofPlatform().unstarted(() -> {
            outcome.set(evaluator.run(context -> {
                worker.set(Thread.currentThread());
                entered.countDown();
                neverReleased.await(60L, TimeUnit.SECONDS);
                return "unreachable";
            }));
            restored.set(Thread.currentThread().isInterrupted());
            Thread.interrupted();
        });

        try {
            caller.start();
            assertThat(entered.await(60L, TimeUnit.SECONDS))
                    .as("evaluation entered within two seconds")
                    .isTrue();
            caller.interrupt();
            caller.join(60_000L);

            assertAll(
                    () -> assertThat(caller.isAlive()).as("caller ended within two seconds").isFalse(),
                    () -> assertThat(restored).isTrue(),
                    () -> assertThat(outcome.get()).isInstanceOfSatisfying(
                            EvaluationResult.Aborted.class,
                            aborted -> assertThat(aborted.abort()).isInstanceOfSatisfying(
                                    EvaluationCancelled.class,
                                    cancelled -> {
                                        assertThat(cancelled.interrupted()).isTrue();
                                        assertThat(cancelled.linkedCancellation()).isFalse();
                                    })));
        } finally {
            evaluator.close();
        }
        joinWorker(worker.get());
    }

    @Test
    @Timeout(60)
    @DisplayName("a second caller interrupt during grace does not reset or bypass the grace wait")
    void repeatedCallerInterruptsStillReturnUnresponsive() throws InterruptedException {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch firstWorkerInterrupt = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicLong firstWorkerInterruptNanos = new AtomicLong();
        final AtomicLong completionNanos = new AtomicLong();
        final AtomicReference<EvaluationResult<String>> outcome = new AtomicReference<>();
        final AtomicBoolean restored = new AtomicBoolean();
        final AtomicReference<Thread> callerThread = new AtomicReference<>();
        final AtomicReference<Thread> worker = new AtomicReference<>();
        final Duration grace = Duration.ofMillis(500L);
        final Evaluator evaluator = Evaluator.builder()
                .unresponsiveGrace(grace)
                .maxThreads(1)
                .build();
        final Thread caller = Thread.ofPlatform().unstarted(() -> {
            callerThread.set(Thread.currentThread());
            outcome.set(evaluator.run(context -> {
                worker.set(Thread.currentThread());
                entered.countDown();
                final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2L);
                while (release.getCount() != 0L) {
                    final long remaining = deadline - System.nanoTime();
                    if (remaining <= 0L) {
                        throw new AssertionError("release did not arrive within two seconds");
                    }
                    try {
                        release.await(remaining, TimeUnit.NANOSECONDS);
                    } catch (final InterruptedException ignored) {
                        firstWorkerInterruptNanos.compareAndSet(0L, System.nanoTime());
                        firstWorkerInterrupt.countDown();
                        callerThread.get().interrupt();
                    }
                }
                return "late";
            }));
            completionNanos.set(System.nanoTime());
            restored.set(Thread.currentThread().isInterrupted());
            Thread.interrupted();
        });

        try {
            caller.start();
            assertThat(entered.await(60L, TimeUnit.SECONDS))
                    .as("unresponsive evaluation entered within two seconds")
                    .isTrue();
            caller.interrupt();
            caller.join(60_000L);

            assertAll(
                    () -> assertThat(caller.isAlive()).as("interrupted caller ended within two seconds").isFalse(),
                    () -> assertThat(firstWorkerInterrupt.getCount())
                            .as("worker consumed the first evaluator interrupt")
                            .isZero(),
                    () -> assertThat(completionNanos.get() - firstWorkerInterruptNanos.get())
                            .as("second caller interrupt did not shorten the 500 ms grace")
                            .isGreaterThanOrEqualTo(TimeUnit.MILLISECONDS.toNanos(450L)),
                    () -> assertThat(restored).isTrue(),
                    () -> assertThat(outcome.get()).isInstanceOfSatisfying(
                            EvaluationResult.Unresponsive.class,
                            unresponsive -> assertThat(unresponsive.reason()).isSameAs(AbortKind.CANCELLED)));
        } finally {
            release.countDown();
            evaluator.close();
        }
        joinWorker(worker.get());
    }

    @Test
    @Timeout(60)
    @DisplayName("an already interrupted pool caller receives a pre-start cancellation without invocation")
    void alreadyInterruptedCallerDoesNotStartEvaluation() {
        final AtomicBoolean invoked = new AtomicBoolean();
        try (Evaluator evaluator = Evaluator.builder().maxThreads(1).build()) {
            Thread.currentThread().interrupt();
            try {
                final EvaluationResult<String> result = evaluator.run(context -> {
                    invoked.set(true);
                    return "unexpected";
                });

                assertAll(
                        () -> assertThat(invoked).isFalse(),
                        () -> assertThat(Thread.currentThread().isInterrupted()).isTrue(),
                        () -> assertThat(result).isInstanceOfSatisfying(
                                EvaluationResult.Aborted.class,
                                aborted -> {
                                    assertThat(aborted.stats().steps()).isZero();
                                    assertThat(aborted.abort()).isInstanceOfSatisfying(
                                            EvaluationCancelled.class,
                                            cancelled -> {
                                                assertThat(cancelled.interrupted()).isTrue();
                                                assertThat(cancelled.linkedCancellation()).isFalse();
                                            });
                                }));
            } finally {
                Thread.interrupted();
            }
        }
    }

    @Test
    @Timeout(60)
    @DisplayName("an already interrupted caller-thread run starts and aborts at its first slow path")
    void alreadyInterruptedCallerThreadRunsUntilCheckpoint() {
        final AtomicBoolean invoked = new AtomicBoolean();
        try (Evaluator evaluator = Evaluator.builder().callerThread().build()) {
            Thread.currentThread().interrupt();
            try {
                final EvaluationResult<String> result = evaluator.run(context -> {
                    invoked.set(true);
                    context.checkpoint();
                    return "unreachable";
                });

                assertAll(
                        () -> assertThat(invoked).isTrue(),
                        () -> assertThat(Thread.currentThread().isInterrupted()).isTrue(),
                        () -> assertThat(result).isInstanceOfSatisfying(
                                EvaluationResult.Aborted.class,
                                aborted -> assertThat(aborted.abort()).isInstanceOfSatisfying(
                                        EvaluationCancelled.class,
                                        cancelled -> {
                                            assertThat(cancelled.interrupted()).isTrue();
                                            assertThat(cancelled.linkedCancellation()).isFalse();
                                        })));
            } finally {
                Thread.interrupted();
            }
        }
    }

    @Test
    @Timeout(60)
    @DisplayName("caller-thread interruption that escapes a host wait is a failed outcome")
    void callerThreadHostInterruptIsFailed() throws InterruptedException {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicReference<EvaluationResult<String>> outcome = new AtomicReference<>();
        final AtomicBoolean interrupted = new AtomicBoolean();
        final Evaluator evaluator = Evaluator.builder().callerThread().build();
        final Thread caller = Thread.ofPlatform().daemon(true).unstarted(() -> {
            outcome.set(evaluator.run(context -> {
                entered.countDown();
                release.await(60L, TimeUnit.SECONDS);
                return "unexpected";
            }));
            interrupted.set(Thread.currentThread().isInterrupted());
        });

        try {
            caller.start();
            assertThat(entered.await(60L, TimeUnit.SECONDS))
                    .as("caller-thread evaluation entered within two seconds")
                    .isTrue();
            caller.interrupt();
            caller.join(60_000L);

            assertAll(
                    () -> assertThat(caller.isAlive()).as("caller ended within two seconds").isFalse(),
                    () -> assertThat(interrupted).isFalse(),
                    () -> assertThat(outcome.get()).isInstanceOfSatisfying(
                            EvaluationResult.Failed.class,
                            failed -> assertThat(failed.failure()).isInstanceOf(InterruptedException.class)));
        } finally {
            release.countDown();
            evaluator.close();
        }
    }

    @Test
    @Timeout(60)
    @DisplayName("linked cancellation is polled by the caller and wakes a blocked host wait")
    void linkedCancellationWakesHostWait() throws InterruptedException {
        final AtomicBoolean cancelled = new AtomicBoolean();
        final Cancellation cancellation = cancelled::get;
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch neverReleased = new CountDownLatch(1);
        final AtomicReference<EvaluationResult<String>> outcome = new AtomicReference<>();
        final AtomicReference<Thread> worker = new AtomicReference<>();
        final Evaluator evaluator = Evaluator.builder()
                .unresponsiveGrace(Duration.ofMillis(200L))
                .maxThreads(1)
                .build();
        final Thread caller = Thread.ofPlatform().unstarted(() -> outcome.set(evaluator.run(
                context -> {
                    worker.set(Thread.currentThread());
                    entered.countDown();
                    neverReleased.await(60L, TimeUnit.SECONDS);
                    return "unreachable";
                },
                Evaluator.Overrides.defaults().withCancellation(cancellation))));

        try {
            caller.start();
            assertThat(entered.await(60L, TimeUnit.SECONDS))
                    .as("evaluation entered within two seconds")
                    .isTrue();
            cancelled.set(true);
            caller.join(60_000L);

            assertThat(caller.isAlive()).as("caller ended within two seconds").isFalse();
            assertThat(outcome.get()).isInstanceOfSatisfying(
                    EvaluationResult.Aborted.class,
                    aborted -> assertThat(aborted.abort()).isInstanceOfSatisfying(
                            EvaluationCancelled.class,
                            stopped -> {
                                assertThat(stopped.interrupted()).isFalse();
                                assertThat(stopped.linkedCancellation()).isTrue();
                            }));
        } finally {
            evaluator.close();
        }
        joinWorker(worker.get());
    }

    @Test
    @Timeout(60)
    @DisplayName("budget cancellation is linked cancellation and wakes a blocked host wait")
    void budgetCancellationWakesHostWait() throws InterruptedException {
        final CancellationSource source = CancellationSource.create();
        final Budget budget = Budget.builder()
                .limits(BudgetLimits.defaults())
                .cancellation(source.token())
                .build();
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch neverReleased = new CountDownLatch(1);
        final AtomicReference<EvaluationResult<String>> outcome = new AtomicReference<>();
        final AtomicReference<Thread> worker = new AtomicReference<>();
        final Evaluator evaluator = Evaluator.builder()
                .unresponsiveGrace(Duration.ofMillis(200L))
                .maxThreads(1)
                .build();
        final Thread caller = Thread.ofPlatform().unstarted(() -> outcome.set(evaluator.run(
                context -> {
                    worker.set(Thread.currentThread());
                    entered.countDown();
                    neverReleased.await(60L, TimeUnit.SECONDS);
                    return "unreachable";
                },
                Evaluator.Overrides.defaults().withBudget(budget))));

        try {
            caller.start();
            assertThat(entered.await(60L, TimeUnit.SECONDS))
                    .as("budget-controlled evaluation entered within two seconds")
                    .isTrue();
            source.cancel();
            caller.join(60_000L);

            assertThat(caller.isAlive()).as("budget-controlled caller ended within two seconds").isFalse();
            assertThat(outcome.get()).isInstanceOfSatisfying(
                    EvaluationResult.Aborted.class,
                    aborted -> assertThat(aborted.abort()).isInstanceOfSatisfying(
                            EvaluationCancelled.class,
                            stopped -> {
                                assertThat(stopped.interrupted()).isFalse();
                                assertThat(stopped.linkedCancellation()).isTrue();
                            }));
        } finally {
            evaluator.close();
            source.close();
        }
        joinWorker(worker.get());
    }

    @Test
    @Timeout(60)
    @DisplayName("an unresponsive evaluation retains its only permit until its worker really ends")
    void unresponsiveRunRetainsPermit() throws InterruptedException {
        final CountDownLatch firstEntered = new CountDownLatch(1);
        final CountDownLatch releaseFirst = new CountDownLatch(1);
        final CountDownLatch secondEntered = new CountDownLatch(1);
        final AtomicReference<EvaluationResult<String>> secondOutcome = new AtomicReference<>();
        final AtomicReference<Thread> worker = new AtomicReference<>();
        final Evaluator evaluator = Evaluator.builder()
                .limits(ExecutionLimits.DEFAULTS.withDeadline(Duration.ofMillis(50L)))
                .unresponsiveGrace(Duration.ofMillis(100L))
                .maxThreads(1)
                .build();
        try {
            final EvaluationResult<String> first = evaluator.run(context -> {
                worker.set(Thread.currentThread());
                firstEntered.countDown();
                awaitIgnoringInterrupts(releaseFirst);
                return "late";
            });
            assertThat(firstEntered.getCount()).isZero();
            assertThat(first).isInstanceOfSatisfying(EvaluationResult.Unresponsive.class, unresponsive -> {
                assertThat(unresponsive.reason()).isSameAs(AbortKind.DEADLINE);
                assertThat(unresponsive.grace()).isEqualTo(Duration.ofMillis(100L));
            });

            final Thread secondCaller = Thread.ofPlatform().unstarted(() -> secondOutcome.set(evaluator.run(context -> {
                secondEntered.countDown();
                return "second";
            }, Evaluator.Overrides.defaults().withLimits(ExecutionLimits.DEFAULTS))));
            secondCaller.start();
            assertThat(secondEntered.await(100L, TimeUnit.MILLISECONDS))
                    .as("second evaluation remains behind the retained permit")
                    .isFalse();

            releaseFirst.countDown();
            assertThat(secondEntered.await(60L, TimeUnit.SECONDS))
                    .as("second evaluation starts after the first worker exits")
                    .isTrue();
            secondCaller.join(60_000L);
            assertAll(
                    () -> assertThat(secondCaller.isAlive()).as("second caller ended within two seconds").isFalse(),
                    () -> assertThat(secondOutcome.get().valueOrThrow()).isEqualTo("second"));
        } finally {
            releaseFirst.countDown();
            evaluator.close();
        }
        joinWorker(worker.get());
    }

    @Test
    @Timeout(60)
    @DisplayName("a VM error raised after abandonment is discarded and releases the retained permit")
    void abandonedVirtualMachineErrorIsDiscarded() throws InterruptedException {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicReference<Thread> worker = new AtomicReference<>();
        final InternalError late = new InternalError("late VM failure");
        final Evaluator evaluator = Evaluator.builder()
                .limits(ExecutionLimits.DEFAULTS.withDeadline(Duration.ofMillis(50L)))
                .unresponsiveGrace(Duration.ofMillis(100L))
                .maxThreads(1)
                .build();
        try {
            final EvaluationResult<String> first = evaluator.run(context -> {
                worker.set(Thread.currentThread());
                entered.countDown();
                awaitIgnoringInterrupts(release);
                throw late;
            });
            assertThat(entered.getCount()).isZero();
            assertThat(first).isInstanceOfSatisfying(
                    EvaluationResult.Unresponsive.class,
                    unresponsive -> assertThat(unresponsive.reason()).isSameAs(AbortKind.DEADLINE));

            release.countDown();
            final EvaluationResult<String> second = evaluator.run(
                    context -> "next",
                    Evaluator.Overrides.defaults().withLimits(ExecutionLimits.DEFAULTS));

            assertThat(second.valueOrThrow()).isEqualTo("next");
        } finally {
            release.countDown();
            evaluator.close();
        }
        joinWorker(worker.get());
    }

    @Test
    @Timeout(60)
    @DisplayName("close stops an interruptible evaluation and waiting caller with explicit cancellation")
    void closeStopsBlockedEvaluation() throws InterruptedException {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch neverReleased = new CountDownLatch(1);
        final AtomicReference<EvaluationResult<String>> outcome = new AtomicReference<>();
        final AtomicReference<Thread> worker = new AtomicReference<>();
        final Evaluator evaluator = Evaluator.builder()
                .unresponsiveGrace(Duration.ofMillis(200L))
                .maxThreads(1)
                .build();
        final Thread caller = Thread.ofPlatform().unstarted(() -> outcome.set(evaluator.run(context -> {
            worker.set(Thread.currentThread());
            entered.countDown();
            neverReleased.await(60L, TimeUnit.SECONDS);
            return "unreachable";
        })));

        caller.start();
        assertThat(entered.await(60L, TimeUnit.SECONDS)).as("evaluation entered within two seconds").isTrue();
        evaluator.close();
        caller.join(60_000L);

        assertThat(caller.isAlive()).as("caller ended within two seconds").isFalse();
        assertThat(outcome.get()).isInstanceOfSatisfying(
                EvaluationResult.Aborted.class,
                aborted -> assertThat(aborted.abort()).isInstanceOfSatisfying(
                        EvaluationCancelled.class,
                        cancelled -> {
                            assertThat(cancelled.interrupted()).isFalse();
                            assertThat(cancelled.linkedCancellation()).isFalse();
                        }));
        joinWorker(worker.get());
    }

    @Test
    @Timeout(60)
    @DisplayName("close abandons a stuck worker after grace and its caller receives cancellation unresponsive")
    void closeAbandonsStuckEvaluation() throws InterruptedException {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicReference<EvaluationResult<String>> outcome = new AtomicReference<>();
        final AtomicReference<Thread> worker = new AtomicReference<>();
        final Evaluator evaluator = Evaluator.builder()
                .unresponsiveGrace(Duration.ofMillis(100L))
                .maxThreads(1)
                .build();
        final Thread caller = Thread.ofPlatform().unstarted(() -> outcome.set(evaluator.run(context -> {
            worker.set(Thread.currentThread());
            entered.countDown();
            awaitIgnoringInterrupts(release);
            return "late";
        })));

        try {
            caller.start();
            assertThat(entered.await(60L, TimeUnit.SECONDS)).as("evaluation entered within two seconds").isTrue();
            evaluator.close();
            caller.join(60_000L);

            assertThat(caller.isAlive()).as("caller ended within two seconds").isFalse();
            assertThat(outcome.get()).isInstanceOfSatisfying(
                    EvaluationResult.Unresponsive.class,
                    unresponsive -> {
                        assertThat(unresponsive.reason()).isSameAs(AbortKind.CANCELLED);
                        assertThat(unresponsive.grace()).isEqualTo(Duration.ofMillis(100L));
                    });
        } finally {
            release.countDown();
        }
        joinWorker(worker.get());
    }

    @Test
    @Timeout(60)
    @DisplayName("close invoked inside its own evaluation returns without waiting for that run")
    void closeFromEvaluationDoesNotWaitForItself() {
        final AtomicLong closeNanos = new AtomicLong();
        final Evaluator evaluator = Evaluator.builder()
                .unresponsiveGrace(Duration.ofSeconds(5L))
                .maxThreads(1)
                .build();

        final EvaluationResult<String> result = evaluator.run(context -> {
            final long start = System.nanoTime();
            evaluator.close();
            closeNanos.set(System.nanoTime() - start);
            return "closed";
        });

        assertAll(
                () -> assertThat(result.valueOrThrow()).isEqualTo("closed"),
                () -> assertThat(closeNanos.get())
                        .as("close returned well before its five-second grace")
                        .isLessThan(TimeUnit.SECONDS.toNanos(1L)),
                () -> assertThat(evaluator.toString()).contains("closed=true"));
    }

    @Test
    @Timeout(60)
    @DisplayName("close invoked inside a caller-thread evaluation also returns without waiting")
    void closeFromCallerThreadEvaluationDoesNotWaitForItself() {
        final AtomicLong closeNanos = new AtomicLong();
        final Evaluator evaluator = Evaluator.builder()
                .unresponsiveGrace(Duration.ofSeconds(5L))
                .callerThread()
                .build();

        final EvaluationResult<String> result = evaluator.run(context -> {
            final long start = System.nanoTime();
            evaluator.close();
            closeNanos.set(System.nanoTime() - start);
            return "closed";
        });

        assertAll(
                () -> assertThat(result.valueOrThrow()).isEqualTo("closed"),
                () -> assertThat(closeNanos.get())
                        .as("close returned well before its five-second grace")
                        .isLessThan(TimeUnit.SECONDS.toNanos(1L)),
                () -> assertThat(evaluator.toString()).contains("closed=true"));
    }

    @Test
    @Timeout(60)
    @DisplayName("a permit waiter cancelled by close never invokes its evaluation")
    void closeCancelsPermitWaiterBeforeStart() throws InterruptedException {
        final CountDownLatch firstEntered = new CountDownLatch(1);
        final CountDownLatch releaseFirst = new CountDownLatch(1);
        final AtomicBoolean secondInvoked = new AtomicBoolean();
        final CountDownLatch permitPolled = new CountDownLatch(1);
        final Cancellation waitingCancellation = () -> {
            permitPolled.countDown();
            return false;
        };
        final AtomicReference<EvaluationResult<String>> firstOutcome = new AtomicReference<>();
        final AtomicReference<EvaluationResult<String>> secondOutcome = new AtomicReference<>();
        final Evaluator evaluator = Evaluator.builder()
                .unresponsiveGrace(Duration.ofMillis(100L))
                .maxThreads(1)
                .build();
        final Thread firstCaller = Thread.ofPlatform().unstarted(() -> firstOutcome.set(evaluator.run(context -> {
            firstEntered.countDown();
            awaitIgnoringInterrupts(releaseFirst);
            return "late";
        })));
        final Thread secondCaller = Thread.ofPlatform().unstarted(() -> secondOutcome.set(evaluator.run(
                context -> {
                    secondInvoked.set(true);
                    return "unexpected";
                },
                Evaluator.Overrides.defaults().withCancellation(waitingCancellation))));

        try {
            firstCaller.start();
            assertThat(firstEntered.await(60L, TimeUnit.SECONDS)).as("first evaluation entered").isTrue();
            secondCaller.start();
            assertThat(permitPolled.await(60L, TimeUnit.SECONDS)).as("second caller waited for a permit").isTrue();
            evaluator.close();
            secondCaller.join(60_000L);

            assertAll(
                    () -> assertThat(secondCaller.isAlive()).as("permit waiter ended within two seconds").isFalse(),
                    () -> assertThat(secondInvoked).isFalse(),
                    () -> assertThat(secondOutcome.get()).isInstanceOfSatisfying(
                            EvaluationResult.Aborted.class,
                            aborted -> {
                                assertThat(aborted.stats().steps()).isZero();
                                assertThat(aborted.abort()).isInstanceOfSatisfying(
                                        EvaluationCancelled.class,
                                        cancelled -> {
                                            assertThat(cancelled.interrupted()).isFalse();
                                            assertThat(cancelled.linkedCancellation()).isFalse();
                                        });
                            }));
        } finally {
            releaseFirst.countDown();
        }
        firstCaller.join(60_000L);
        assertThat(firstCaller.isAlive()).as("first caller ended within two seconds").isFalse();
    }

    @Test
    @Timeout(60)
    @DisplayName("interrupting a permit waiter returns a pre-start interruption without invocation")
    void interruptingPermitWaiterDoesNotStartEvaluation() throws InterruptedException {
        final CountDownLatch firstEntered = new CountDownLatch(1);
        final CountDownLatch releaseFirst = new CountDownLatch(1);
        final CountDownLatch permitPolled = new CountDownLatch(1);
        final Cancellation waitingCancellation = () -> {
            permitPolled.countDown();
            return false;
        };
        final AtomicBoolean secondInvoked = new AtomicBoolean();
        final AtomicBoolean restored = new AtomicBoolean();
        final AtomicReference<EvaluationResult<String>> firstOutcome = new AtomicReference<>();
        final AtomicReference<EvaluationResult<String>> secondOutcome = new AtomicReference<>();
        final Evaluator evaluator = Evaluator.builder().maxThreads(1).build();
        final Thread firstCaller = Thread.ofPlatform().unstarted(() -> firstOutcome.set(evaluator.run(context -> {
            firstEntered.countDown();
            awaitIgnoringInterrupts(releaseFirst);
            return "first";
        })));
        final Thread secondCaller = Thread.ofPlatform().unstarted(() -> {
            secondOutcome.set(evaluator.run(
                    context -> {
                        secondInvoked.set(true);
                        return "unexpected";
                    },
                    Evaluator.Overrides.defaults().withCancellation(waitingCancellation)));
            restored.set(Thread.currentThread().isInterrupted());
            Thread.interrupted();
        });

        try {
            firstCaller.start();
            assertThat(firstEntered.await(60L, TimeUnit.SECONDS)).as("first evaluation entered").isTrue();
            secondCaller.start();
            assertThat(permitPolled.await(60L, TimeUnit.SECONDS)).as("second caller waited for a permit").isTrue();
            secondCaller.interrupt();
            secondCaller.join(60_000L);

            assertAll(
                    () -> assertThat(secondCaller.isAlive()).as("permit waiter ended within two seconds").isFalse(),
                    () -> assertThat(secondInvoked).isFalse(),
                    () -> assertThat(restored).isTrue(),
                    () -> assertThat(secondOutcome.get()).isInstanceOfSatisfying(
                            EvaluationResult.Aborted.class,
                            aborted -> {
                                assertThat(aborted.stats().steps()).isZero();
                                assertThat(aborted.abort()).isInstanceOfSatisfying(
                                        EvaluationCancelled.class,
                                        cancelled -> {
                                            assertThat(cancelled.interrupted()).isTrue();
                                            assertThat(cancelled.linkedCancellation()).isFalse();
                                        });
                            }));
        } finally {
            releaseFirst.countDown();
            evaluator.close();
        }
        firstCaller.join(60_000L);
        assertAll(
                () -> assertThat(firstCaller.isAlive()).as("first caller ended within two seconds").isFalse(),
                () -> assertThat(firstOutcome.get().valueOrThrow()).isEqualTo("first"));
    }

    @Test
    @Timeout(60)
    @DisplayName("a nested run with one permit executes inline on the outer worker")
    void nestedRunUsesCurrentEvaluationThread() {
        try (Evaluator evaluator = Evaluator.builder().maxThreads(1).build()) {
            final EvaluationResult<String> result = evaluator.run(context -> {
                final String outer = Thread.currentThread().getName();
                final String inner = evaluator.run(innerContext -> Thread.currentThread().getName()).valueOrThrow();
                return outer + ":" + inner;
            });

            final String[] names = result.valueOrThrow().split(":", -1);
            assertAll(
                    () -> assertThat(names).hasSize(2),
                    () -> assertThat(names[0]).startsWith("aether-eval-"),
                    () -> assertThat(names[1]).isEqualTo(names[0]));
        }
    }

    @Test
    @Timeout(60)
    @DisplayName("two permits bound three concurrent callers to two running evaluations")
    void permitsBoundConcurrentEvaluations() throws InterruptedException {
        final AtomicInteger active = new AtomicInteger();
        final AtomicInteger highWater = new AtomicInteger();
        final AtomicInteger invoked = new AtomicInteger();
        final CountDownLatch twoEntered = new CountDownLatch(2);
        final CountDownLatch release = new CountDownLatch(1);
        final List<Thread> callers = new ArrayList<>();
        final Evaluator evaluator = Evaluator.builder().maxThreads(2).build();
        try {
            for (int index = 0; index < 3; index++) {
                final Thread caller = Thread.ofPlatform().unstarted(() -> {
                    final String value = evaluator.run(context -> {
                        invoked.incrementAndGet();
                        final int now = active.incrementAndGet();
                        highWater.accumulateAndGet(now, Math::max);
                        twoEntered.countDown();
                        try {
                            awaitIgnoringInterrupts(release);
                            return "done";
                        } finally {
                            active.decrementAndGet();
                        }
                    }).valueOrThrow();
                    if (!"done".equals(value)) {
                        throw new AssertionError("unexpected evaluation value: " + value);
                    }
                });
                callers.add(caller);
                caller.start();
            }
            assertThat(twoEntered.await(60L, TimeUnit.SECONDS)).as("two evaluations entered").isTrue();
            assertAll(
                    () -> assertThat(invoked).hasValue(2),
                    () -> assertThat(highWater).hasValue(2));
            release.countDown();
            for (final Thread caller : callers) {
                caller.join(60_000L);
                assertThat(caller.isAlive()).as("caller ended within two seconds").isFalse();
            }
            assertThat(invoked).hasValue(3);
            assertThat(highWater).hasValue(2);
        } finally {
            release.countDown();
            evaluator.close();
        }
    }

    @Test
    @Timeout(60)
    @DisplayName("pool workers are named daemon platform threads without inherited caller values")
    void poolWorkersHaveIsolatedIdentity() throws InterruptedException {
        final InheritableThreadLocal<String> inherited = new InheritableThreadLocal<>();
        inherited.set("caller");
        final AtomicReference<Thread> worker = new AtomicReference<>();
        try {
            final String observation;
            try (Evaluator evaluator = Evaluator.builder().maxThreads(1).build()) {
                observation = evaluator.run(context -> {
                    worker.set(Thread.currentThread());
                    return Thread.currentThread().getName()
                            + ":" + Thread.currentThread().isDaemon()
                            + ":" + Thread.currentThread().isVirtual()
                            + ":" + inherited.get();
                }).valueOrThrow();
            }
            assertThat(observation).startsWith("aether-eval-").endsWith(":true:false:null");
        } finally {
            inherited.remove();
        }
        joinWorker(worker.get());
    }

    @Test
    @Timeout(60)
    @DisplayName("the default worker stack completes two hundred thousand recursive guest calls")
    void defaultWorkerStackSupportsDeepRecursion() {
        final ExecutionLimits limits = ExecutionLimits.DEFAULTS.withMaxCallDepth(200_001);
        try (Evaluator evaluator = Evaluator.builder().limits(limits).maxThreads(1).build()) {
            final EvaluationResult<Integer> result = evaluator.run(
                    context -> recurse(context, 200_000));

            assertThat(result).isInstanceOfSatisfying(EvaluationResult.Completed.class, completed -> {
                assertThat(completed.value()).isEqualTo(200_000);
                assertThat(completed.stats().maxDepth()).isEqualTo(200_000);
            });
        }
    }

    /**
     * Performs bounded recursive guest calls while maintaining the context shadow stack.
     *
     * @param context active execution context
     * @param remaining number of calls still to enter
     * @return the number of calls entered
     */
    private static int recurse(@NotNull final ExecutionContext context, final int remaining) {
        if (remaining == 0) {
            return 0;
        }
        context.enterCall(RECURSIVE_SITE);
        try {
            return 1 + recurse(context, remaining - 1);
        } finally {
            context.exitCall();
        }
    }

    /**
     * Waits for a release while swallowing interrupts, with a two-second absolute bound.
     *
     * @param release latch controlling the host callback
     * @throws AssertionError if release does not arrive within two seconds
     */
    private static void awaitIgnoringInterrupts(@NotNull final CountDownLatch release) {
        awaitIgnoringInterrupts(release, new CountDownLatch(0));
    }

    /**
     * Waits for a release while reporting the first swallowed interrupt, with a two-second absolute bound.
     *
     * @param release latch controlling the host callback
     * @param interrupted latch signalled after an evaluator interrupt is consumed
     * @throws AssertionError if release does not arrive within two seconds
     */
    private static void awaitIgnoringInterrupts(@NotNull final CountDownLatch release,
            @NotNull final CountDownLatch interrupted) {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2L);
        while (release.getCount() != 0L) {
            final long remaining = deadline - System.nanoTime();
            if (remaining <= 0L) {
                throw new AssertionError("release did not arrive within two seconds");
            }
            try {
                release.await(remaining, TimeUnit.NANOSECONDS);
            } catch (final InterruptedException ignored) {
                interrupted.countDown();
            }
        }
    }

    /**
     * Joins a recorded worker after evaluator closure and proves that shutdown ended it.
     *
     * @param worker recorded worker, or {@code null} when the test did not reach evaluation
     * @throws InterruptedException if the test thread is interrupted while joining
     */
    private static void joinWorker(@NotNull final Thread worker) throws InterruptedException {
        worker.join(60_000L);
        assertThat(worker.isAlive()).as("pool worker ended within two seconds after close").isFalse();
    }
}
