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

import de.splatgames.aether.nodes.runtime.debug.ExecutionHooks;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * Verifies evaluator-level hook sharing, thread selection, failures and pre-start suppression.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class EvaluatorHooksTest {

    /**
     * Recursive site used by the bounded native-stack overflow test.
     */
    @NotNull
    private static final GuestCallSite RECURSIVE_CALL = new GuestCallSite("recursive", null);

    @Test
    @DisplayName("pool-mode hooks run on an evaluation worker")
    void poolHooksRunOnEvaluationThread() {
        final AtomicReference<Thread> callbackThread = new AtomicReference<>();
        final ExecutionHooks hooks = new ExecutionHooks() {
            @Override
            public boolean wantsStatements() {
                return true;
            }

            @Override
            public void onStatement(@NotNull final ExecutionContext context, @NotNull final Span location) {
                callbackThread.set(Thread.currentThread());
            }
        };

        try (Evaluator evaluator = Evaluator.builder().maxThreads(1).hooks(hooks).build()) {
            final EvaluationResult<Integer> result = evaluator.run(context -> {
                context.statement(Span.of(0, 0, 1));
                return 7;
            });

            assertAll(
                    () -> assertThat(result.valueOrThrow()).isEqualTo(7),
                    () -> assertThat(callbackThread.get()).isNotNull(),
                    () -> assertThat(Objects.requireNonNull(callbackThread.get()).getName())
                            .startsWith("aether-eval-"),
                    () -> assertThat(callbackThread.get()).isNotSameAs(Thread.currentThread()));
        }
    }

    @Test
    @DisplayName("caller-thread hooks run synchronously on the caller")
    void callerThreadHooksRunOnCaller() {
        final Thread caller = Thread.currentThread();
        final AtomicReference<Thread> callbackThread = new AtomicReference<>();
        final ExecutionHooks hooks = new ExecutionHooks() {
            @Override
            public boolean wantsStatements() {
                return true;
            }

            @Override
            public void onStatement(@NotNull final ExecutionContext context, @NotNull final Span location) {
                callbackThread.set(Thread.currentThread());
            }
        };

        try (Evaluator evaluator = Evaluator.builder().callerThread().hooks(hooks).build()) {
            final EvaluationResult<Integer> result = evaluator.run(context -> {
                context.statement(Span.of(0, 0, 1));
                return 7;
            });

            assertAll(
                    () -> assertThat(result.valueOrThrow()).isEqualTo(7),
                    () -> assertSame(caller, callbackThread.get()));
        }
    }

    @Test
    @DisplayName("an evaluator exposes the first context abort to its hook exactly once")
    void abortHookFiresOnceThroughEvaluator() {
        final AtomicInteger count = new AtomicInteger();
        final AtomicReference<EvaluationAbort> observed = new AtomicReference<>();
        final ExecutionHooks hooks = new ExecutionHooks() {
            @Override
            public void onAbort(@NotNull final ExecutionContext context, @NotNull final EvaluationAbort abort) {
                count.incrementAndGet();
                observed.set(abort);
            }
        };

        try (Evaluator evaluator = Evaluator.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxSteps(3L))
                .hooks(hooks)
                .build()) {
            final EvaluationResult<Integer> result = evaluator.run(context -> {
                while (true) {
                    context.step();
                }
            });

            assertAll(
                    () -> assertThat(count).hasValue(1),
                    () -> assertThat(result).isInstanceOfSatisfying(
                            EvaluationResult.Aborted.class,
                            aborted -> assertSame(observed.get(), aborted.abort())));
        }
    }

    @Test
    @DisplayName("a throwing statement hook becomes the evaluator failure")
    void throwingStatementHookBecomesFailed() {
        final IllegalStateException failure = new IllegalStateException("statement hook failed");
        final ExecutionHooks hooks = new ExecutionHooks() {
            @Override
            public boolean wantsStatements() {
                return true;
            }

            @Override
            public void onStatement(@NotNull final ExecutionContext context, @NotNull final Span location) {
                throw failure;
            }
        };

        try (Evaluator evaluator = Evaluator.builder().hooks(hooks).build()) {
            final EvaluationResult<Integer> result = evaluator.run(context -> {
                context.statement(Span.of(0, 0, 1));
                return 7;
            });

            assertThat(result).isInstanceOfSatisfying(
                    EvaluationResult.Failed.class,
                    failed -> assertSame(failure, failed.failure()));
        }
    }

    @Test
    @DisplayName("a throwing abort hook keeps the evaluator's sticky abort outcome")
    void throwingAbortHookKeepsAbortedResult() {
        final IllegalStateException failure = new IllegalStateException("abort hook failed");
        final AtomicReference<EvaluationAbort> observed = new AtomicReference<>();
        final ExecutionHooks hooks = new ExecutionHooks() {
            @Override
            public void onAbort(@NotNull final ExecutionContext context, @NotNull final EvaluationAbort abort) {
                observed.set(abort);
                throw failure;
            }
        };

        try (Evaluator evaluator = Evaluator.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxSteps(0L))
                .hooks(hooks)
                .build()) {
            final EvaluationResult<Integer> result = evaluator.run(context -> {
                context.step();
                return 7;
            });

            assertThat(result).isInstanceOfSatisfying(EvaluationResult.Aborted.class, aborted -> assertAll(
                    () -> assertSame(observed.get(), aborted.abort()),
                    () -> assertThat(aborted.abort()).isInstanceOf(StepLimitExceeded.class)));
        }
    }

    @Test
    @DisplayName("a synthetic stack overflow completes every entered call cleanup before aborting")
    void syntheticStackOverflowCompletesCallExitHooks() {
        final AtomicInteger enters = new AtomicInteger();
        final AtomicInteger exits = new AtomicInteger();
        final AtomicInteger aborts = new AtomicInteger();
        final AtomicInteger retainedDepth = new AtomicInteger();
        final AtomicReference<EvaluationAbort> observed = new AtomicReference<>();
        final AtomicReference<Thread> abortThread = new AtomicReference<>();
        final ExecutionHooks hooks = new ExecutionHooks() {
            @Override
            public void onCallEnter(@NotNull final ExecutionContext context, @NotNull final GuestCallSite site) {
                enters.incrementAndGet();
            }

            @Override
            public void onCallExit(@NotNull final ExecutionContext context, @NotNull final GuestCallSite site) {
                exits.incrementAndGet();
            }

            @Override
            public void onAbort(@NotNull final ExecutionContext context, @NotNull final EvaluationAbort abort) {
                aborts.incrementAndGet();
                retainedDepth.set(context.depth());
                observed.set(abort);
                abortThread.set(Thread.currentThread());
            }
        };

        try (Evaluator evaluator = Evaluator.builder().maxThreads(1).hooks(hooks).build()) {
            final EvaluationResult<String> result = evaluator.run(EvaluatorHooksTest::syntheticOverflow);

            assertThat(result).isInstanceOfSatisfying(EvaluationResult.Aborted.class, aborted -> assertAll(
                    () -> assertSame(observed.get(), aborted.abort()),
                    () -> assertThat(aborted.abort()).isInstanceOfSatisfying(
                            CallDepthExceeded.class,
                            exceeded -> assertThat(exceeded.nativeStack()).isTrue()),
                    () -> assertThat(aborts).hasValue(1),
                    () -> assertThat(enters).hasValue(64),
                    () -> assertThat(exits).hasValue(64),
                    () -> assertThat(retainedDepth).hasValue(0),
                    () -> assertThat(Objects.requireNonNull(abortThread.get()).getName())
                            .startsWith("aether-eval-")));
        }
    }

    @Test
    @DisplayName("native stack overflow keeps its abort when the abort hook also overflows")
    void nativeStackOverflowFiresAbortHook() {
        final AtomicInteger enters = new AtomicInteger();
        final AtomicInteger exits = new AtomicInteger();
        final AtomicInteger aborts = new AtomicInteger();
        final AtomicInteger retainedDepth = new AtomicInteger();
        final AtomicReference<EvaluationAbort> observed = new AtomicReference<>();
        final AtomicReference<Thread> abortThread = new AtomicReference<>();
        final ExecutionHooks hooks = new ExecutionHooks() {
            @Override
            public void onCallEnter(@NotNull final ExecutionContext context, @NotNull final GuestCallSite site) {
                enters.incrementAndGet();
            }

            @Override
            public void onCallExit(@NotNull final ExecutionContext context, @NotNull final GuestCallSite site) {
                exits.incrementAndGet();
            }

            @Override
            public void onAbort(@NotNull final ExecutionContext context, @NotNull final EvaluationAbort abort) {
                aborts.incrementAndGet();
                retainedDepth.set(context.depth());
                observed.set(abort);
                abortThread.set(Thread.currentThread());
                throw new StackOverflowError("hook overflow");
            }
        };

        try (Evaluator evaluator = Evaluator.builder()
                .stackSize(1_048_576L)
                .limits(ExecutionLimits.DEFAULTS.withMaxCallDepth(100_000_000))
                .maxThreads(1)
                .hooks(hooks)
                .build()) {
            final EvaluationResult<String> result = evaluator.run(EvaluatorHooksTest::overflow);

            assertThat(result).isInstanceOfSatisfying(EvaluationResult.Aborted.class, aborted -> assertAll(
                    () -> assertSame(observed.get(), aborted.abort()),
                    () -> assertThat(aborted.abort()).isInstanceOfSatisfying(
                            CallDepthExceeded.class,
                            exceeded -> assertThat(exceeded.nativeStack()).isTrue()),
                    () -> assertThat(aborts).hasValue(1),
                    () -> assertThat(enters.get()).isPositive(),
                    () -> assertThat(exits.get())
                            .as("completed exit callbacks do not exceed successful enter callbacks")
                            .isLessThanOrEqualTo(enters.get()),
                    () -> assertThat(exits.get() + retainedDepth.get())
                            .as("exit callbacks plus retained frames do not exceed successful enter callbacks")
                            .isLessThanOrEqualTo(enters.get()),
                    () -> assertThat(Objects.requireNonNull(abortThread.get()).getName())
                            .startsWith("aether-eval-")));
        }
    }

    @Test
    @DisplayName("an already interrupted caller receives a pre-start abort without hooks")
    void preStartResultsDoNotInvokeHooks() {
        final AtomicInteger invocations = new AtomicInteger();
        final ExecutionHooks hooks = countingHooks(invocations);

        try (Evaluator evaluator = Evaluator.builder().hooks(hooks).build()) {
            Thread.currentThread().interrupt();
            final EvaluationResult<Integer> result;
            try {
                result = evaluator.run(context -> 7);
            } finally {
                Thread.interrupted();
            }

            assertAll(
                    () -> assertThat(result).isInstanceOfSatisfying(
                            EvaluationResult.Aborted.class,
                            aborted -> assertThat(aborted.abort()).isInstanceOf(EvaluationCancelled.class)),
                    () -> assertThat(invocations).hasValue(0));
        }
    }

    @Test
    @DisplayName("one hook instance observes two concurrent runs with separate context sequences")
    void sharedHooksAcrossConcurrentRuns() throws InterruptedException {
        final CountDownLatch bothEntered = new CountDownLatch(2);
        final CountDownLatch release = new CountDownLatch(1);
        final Map<ExecutionContext, List<String>> events = new ConcurrentHashMap<>();
        final Set<String> threadNames = ConcurrentHashMap.newKeySet();
        final ExecutionHooks hooks = new ExecutionHooks() {
            @Override
            public boolean wantsStatements() {
                return true;
            }

            @Override
            public void onStatement(@NotNull final ExecutionContext context, @NotNull final Span location) {
                events.computeIfAbsent(context, ignored -> new CopyOnWriteArrayList<>())
                        .add("statement " + location.start());
                threadNames.add(Thread.currentThread().getName());
            }

            @Override
            public void onCallEnter(@NotNull final ExecutionContext context, @NotNull final GuestCallSite site) {
                events.computeIfAbsent(context, ignored -> new CopyOnWriteArrayList<>())
                        .add("enter " + site.calleeName());
                threadNames.add(Thread.currentThread().getName());
                bothEntered.countDown();
                try {
                    if (!release.await(60L, TimeUnit.SECONDS)) {
                        throw new AssertionError("concurrent hook release was not signalled within two seconds");
                    }
                } catch (final InterruptedException failure) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError("concurrent hook was interrupted", failure);
                }
            }

            @Override
            public void onCallExit(@NotNull final ExecutionContext context, @NotNull final GuestCallSite site) {
                events.computeIfAbsent(context, ignored -> new CopyOnWriteArrayList<>())
                        .add("exit " + site.calleeName());
                threadNames.add(Thread.currentThread().getName());
            }
        };
        final AtomicReference<EvaluationResult<String>> firstResult = new AtomicReference<>();
        final AtomicReference<EvaluationResult<String>> secondResult = new AtomicReference<>();

        try (Evaluator evaluator = Evaluator.builder().maxThreads(2).hooks(hooks).build()) {
            final Thread first = Thread.ofPlatform().unstarted(
                    () -> firstResult.set(evaluator.run(context -> runObserved(context, "one", 1))));
            final Thread second = Thread.ofPlatform().unstarted(
                    () -> secondResult.set(evaluator.run(context -> runObserved(context, "two", 2))));
            first.start();
            second.start();
            try {
                assertThat(bothEntered.await(60L, TimeUnit.SECONDS))
                        .as("both hook callbacks entered within two seconds")
                        .isTrue();
            } finally {
                release.countDown();
            }
            first.join(60_000L);
            second.join(60_000L);

            assertAll(
                    () -> assertThat(first.isAlive()).isFalse(),
                    () -> assertThat(second.isAlive()).isFalse(),
                    () -> assertThat(Objects.requireNonNull(firstResult.get()).valueOrThrow()).isEqualTo("one"),
                    () -> assertThat(Objects.requireNonNull(secondResult.get()).valueOrThrow()).isEqualTo("two"),
                    () -> assertThat(events.values()).containsExactlyInAnyOrder(
                            List.of("enter one", "statement 1", "exit one"),
                            List.of("enter two", "statement 2", "exit two")),
                    () -> assertThat(threadNames).hasSize(2).allMatch(name -> name.startsWith("aether-eval-")));
        }
    }

    @Test
    @DisplayName("a blocking statement hook preserves the deadline interrupt for the next charge")
    void blockingHookObservesDeadlineInterrupt() {
        final CountDownLatch neverReleased = new CountDownLatch(1);
        final AtomicBoolean interrupted = new AtomicBoolean();
        final ExecutionHooks hooks = new ExecutionHooks() {
            @Override
            public boolean wantsStatements() {
                return true;
            }

            @Override
            public void onStatement(@NotNull final ExecutionContext context, @NotNull final Span location) {
                try {
                    neverReleased.await(60L, TimeUnit.SECONDS);
                } catch (final InterruptedException ignored) {
                    interrupted.set(true);
                    Thread.currentThread().interrupt();
                }
            }
        };

        try (Evaluator evaluator = Evaluator.builder()
                .limits(ExecutionLimits.DEFAULTS.withDeadline(Duration.ofMillis(50L)))
                .unresponsiveGrace(Duration.ofSeconds(1L))
                .hooks(hooks)
                .build()) {
            final EvaluationResult<Integer> result = evaluator.run(context -> {
                context.statement(Span.of(0, 0, 1));
                context.step();
                return 7;
            });

            assertAll(
                    () -> assertThat(interrupted).isTrue(),
                    () -> assertThat(result).isInstanceOfSatisfying(
                            EvaluationResult.Aborted.class,
                            aborted -> assertThat(aborted.abort()).isInstanceOf(DeadlineExceeded.class)));
        }
    }

    @Test
    @DisplayName("null hooks remove a previously configured evaluator hook")
    void builderHooksNullRemovesHooks() {
        final AtomicInteger invocations = new AtomicInteger();
        final ExecutionHooks hooks = countingHooks(invocations);

        try (Evaluator evaluator = Evaluator.builder()
                .hooks(hooks)
                .hooks(null)
                .callerThread()
                .build()) {
            final EvaluationResult<Integer> result = evaluator.run(context -> {
                context.statement(Span.of(0, 0, 1));
                return 7;
            });

            assertAll(
                    () -> assertThat(result.valueOrThrow()).isEqualTo(7),
                    () -> assertThat(invocations).hasValue(0));
        }
    }

    /**
     * Creates hooks that count every query and event callback.
     *
     * @param invocations shared counter
     * @return counting hooks
     */
    @NotNull
    private static ExecutionHooks countingHooks(@NotNull final AtomicInteger invocations) {
        return new ExecutionHooks() {
            @Override
            public boolean wantsStatements() {
                invocations.incrementAndGet();
                return true;
            }

            @Override
            public void onStatement(@NotNull final ExecutionContext context, @NotNull final Span location) {
                invocations.incrementAndGet();
            }

            @Override
            public void onCallEnter(@NotNull final ExecutionContext context, @NotNull final GuestCallSite site) {
                invocations.incrementAndGet();
            }

            @Override
            public void onCallExit(@NotNull final ExecutionContext context, @NotNull final GuestCallSite site) {
                invocations.incrementAndGet();
            }

            @Override
            public void onAbort(@NotNull final ExecutionContext context, @NotNull final EvaluationAbort abort) {
                invocations.incrementAndGet();
            }
        };
    }

    /**
     * Runs one bracketed call and one statement for a shared-hook concurrency case.
     *
     * @param context run context
     * @param name unique call and return value
     * @param offset unique statement offset
     * @return {@code name}
     */
    @NotNull
    private static String runObserved(@NotNull final ExecutionContext context,
            @NotNull final String name,
            final int offset) {
        context.enterCall(new GuestCallSite(name, Span.of(0, offset, offset + 1)));
        try {
            context.statement(Span.of(0, offset, offset + 1));
            return name;
        } finally {
            context.exitCall();
        }
    }

    /**
     * Raises a fixed synthetic stack overflow after every entered frame can still run its cleanup.
     *
     * @param context active context
     * @return no value because recursion terminates with a synthetic stack overflow
     */
    @NotNull
    private static String syntheticOverflow(@NotNull final ExecutionContext context) {
        return syntheticOverflow(context, 0);
    }

    /**
     * Enters 64 frames before raising the synthetic overflow.
     *
     * @param context active context
     * @param depth zero-based entered-frame count
     * @return no value because recursion terminates with a synthetic stack overflow
     */
    @NotNull
    @SuppressWarnings("InfiniteRecursion")
    private static String syntheticOverflow(@NotNull final ExecutionContext context, final int depth) {
        context.enterCall(RECURSIVE_CALL);
        try {
            if (depth == 63) {
                throw new StackOverflowError("synthetic");
            }
            return syntheticOverflow(context, depth + 1);
        } finally {
            context.exitCall();
        }
    }

    /**
     * Recurses with shadow-stack cleanup until the evaluator's native stack boundary catches exhaustion.
     *
     * @param context active context
     * @return no value because recursion terminates at the native-stack boundary
     */
    @NotNull
    @SuppressWarnings("InfiniteRecursion")
    private static String overflow(@NotNull final ExecutionContext context) {
        context.enterCall(RECURSIVE_CALL);
        try {
            return overflow(context);
        } finally {
            context.exitCall();
        }
    }
}
