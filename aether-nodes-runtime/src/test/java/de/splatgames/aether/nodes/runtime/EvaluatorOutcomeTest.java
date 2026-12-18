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
import de.splatgames.aether.nodes.runtime.capability.CapabilitySet;
import de.splatgames.aether.nodes.runtime.internal.EvaluationThreads;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies callback outcome conversion in pool and caller-thread modes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class EvaluatorOutcomeTest {

    /**
     * Seconds a child JVM gets to start, run and exit before the test treats it as hung.
     */
    private static final long CHILD_JVM_SECONDS = 120L;

    /**
     * Seconds the padding sweep's child JVM gets before the test treats it as hung.
     */
    private static final long SWEEP_JVM_SECONDS = 60L;

    /**
     * Locationless call site retained while native recursion unwinds.
     */
    private static final GuestCallSite RECURSIVE_CALL = new GuestCallSite("recursive", null);

    @ParameterizedTest(name = "callerThread={0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("completed evaluations retain their value and exact step count")
    void completesWithValueAndStats(final boolean callerThread) {
        try (Evaluator evaluator = evaluator(callerThread)) {
            final EvaluationResult<String> result = evaluator.run(context -> {
                context.step(3L);
                return "ok";
            });

            assertThat(result).isInstanceOfSatisfying(EvaluationResult.Completed.class, completed -> {
                assertThat(completed.value()).isEqualTo("ok");
                assertThat(completed.stats().steps()).isEqualTo(3L);
            });
        }
    }

    @ParameterizedTest(name = "callerThread={0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("step exhaustion becomes a non-intercepted abort")
    void convertsStepLimitAbort(final boolean callerThread) {
        try (Evaluator evaluator = evaluator(callerThread)) {
            final EvaluationResult<String> result = evaluator.run(
                    context -> {
                        context.step(3L);
                        return "unreachable";
                    },
                    Evaluator.Overrides.defaults().withLimits(
                            ExecutionLimits.DEFAULTS.withMaxSteps(2L)));

            assertThat(result).isInstanceOfSatisfying(EvaluationResult.Aborted.class, aborted -> {
                assertThat(aborted.abort()).isInstanceOf(StepLimitExceeded.class);
                assertThat(aborted.intercepted()).isFalse();
                assertThat(aborted.diagnostics().codeIds()).containsExactly("AN0650");
            });
        }
    }

    @ParameterizedTest(name = "callerThread={0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("a swallowed abort discards the returned value and reports interception")
    void detectsInterceptedAbort(final boolean callerThread) {
        try (Evaluator evaluator = evaluator(callerThread)) {
            final EvaluationResult<String> result = evaluator.run(
                    context -> {
                        try {
                            context.step();
                        } catch (final EvaluationAbort ignored) {
                            return "discarded";
                        }
                        return "unreachable";
                    },
                    Evaluator.Overrides.defaults().withLimits(
                            ExecutionLimits.DEFAULTS.withMaxSteps(0L)));

            assertThat(result).isInstanceOfSatisfying(EvaluationResult.Aborted.class, aborted -> {
                assertThat(aborted.intercepted()).isTrue();
                assertThat(aborted.diagnostics().codeIds()).containsExactly("AN0650", "AN0663");
            });
        }
    }

    @ParameterizedTest(name = "callerThread={0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("a throwable wrapping the context abort retains that abort")
    void convertsWrappedAbort(final boolean callerThread) {
        try (Evaluator evaluator = evaluator(callerThread)) {
            final EvaluationResult<String> result = evaluator.run(
                    context -> {
                        try {
                            context.step();
                        } catch (final EvaluationAbort abort) {
                            throw new IllegalStateException("wrapped", abort);
                        }
                        return "unreachable";
                    },
                    Evaluator.Overrides.defaults().withLimits(
                            ExecutionLimits.DEFAULTS.withMaxSteps(0L)));

            assertThat(result).isInstanceOfSatisfying(EvaluationResult.Aborted.class, aborted -> {
                assertThat(aborted.abort()).isInstanceOf(StepLimitExceeded.class);
                assertThat(aborted.intercepted()).isFalse();
            });
        }
    }

    @ParameterizedTest(name = "callerThread={0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("an abort from a foreign context is reported directly")
    void convertsForeignAbort(final boolean callerThread) {
        final StepLimitExceeded foreign = foreignAbort();
        try (Evaluator evaluator = evaluator(callerThread)) {
            final EvaluationResult<String> result = evaluator.run(context -> {
                throw foreign;
            });

            assertThat(result).isInstanceOfSatisfying(EvaluationResult.Aborted.class, aborted ->
                    assertThat(aborted.abort()).isSameAs(foreign));
        }
    }

    @ParameterizedTest(name = "callerThread={0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("an unstopped host InterruptedException is a failed outcome")
    void hostInterruptedExceptionFails(final boolean callerThread) {
        final InterruptedException failure = new InterruptedException("host");
        try (Evaluator evaluator = evaluator(callerThread)) {
            final EvaluationResult<String> result = evaluator.run(context -> {
                throw failure;
            });

            assertThat(result).isInstanceOfSatisfying(EvaluationResult.Failed.class, failed ->
                    assertThat(failed.failure()).isSameAs(failure));
        }
    }

    @ParameterizedTest(name = "callerThread={0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("non-stack VM errors propagate unchanged and leave the evaluator usable")
    void propagatesVirtualMachineError(final boolean callerThread) {
        final OutOfMemoryError outOfMemory = new OutOfMemoryError("test allocation failure");
        final InternalError internal = new InternalError("test VM failure");
        try (Evaluator evaluator = evaluator(callerThread)) {
            assertAll(
                    () -> assertThat(catchThrowableOfType(
                            OutOfMemoryError.class,
                            () -> evaluator.run(context -> {
                                throw outOfMemory;
                            }))).isSameAs(outOfMemory),
                    () -> assertThat(catchThrowableOfType(
                            InternalError.class,
                            () -> evaluator.run(context -> {
                                throw internal;
                            }))).isSameAs(internal),
                    () -> assertThat(evaluator.run(context -> "next").valueOrThrow()).isEqualTo("next"));
        }
    }

    @Test
    @DisplayName("a VM error during pool failure conversion reaches the caller unchanged")
    void propagatesVirtualMachineErrorFromFailureConversion() {
        final InternalError expected = new InternalError("fatal cancellation query");
        final AtomicReference<Thread> worker = new AtomicReference<>();
        final Cancellation cancellation = () -> {
            if (Thread.currentThread() == worker.get()) {
                throw expected;
            }
            return false;
        };
        try (Evaluator evaluator = Evaluator.builder().maxThreads(1).build()) {
            assertThat(catchThrowableOfType(
                    InternalError.class,
                    () -> evaluator.run(
                            context -> {
                                worker.set(Thread.currentThread());
                                throw new IllegalStateException("host failure");
                            },
                            Evaluator.Overrides.defaults().withCancellation(cancellation))))
                    .isSameAs(expected);
        }
    }

    @Test
    @Timeout(value = 180, unit = TimeUnit.SECONDS)
    @DisplayName("nested native-stack diagnostics initialize before the stack becomes exhausted")
    void initializesNestedNativeStackDiagnosticsAtEvaluatorCreation(@TempDir @NotNull final Path directory)
            throws IOException, InterruptedException {
        final Path initializations = directory.resolve("class-init.log");
        // The child prints nothing itself, so its standard output holds exactly the class-initialization log.
        final Process process = new ProcessBuilder(
                javaLauncher(),
                "-Xss1m",
                "-Xlog:class+init=info",
                "-cp",
                Objects.requireNonNull(System.getProperty("java.class.path"), "java.class.path"),
                NestedDiagnosticInitializationMain.class.getName())
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .redirectOutput(initializations.toFile())
                .start();
        // A whole child JVM has to start and run here, which takes seconds on a loaded machine; the bound only has to
        // tell a hang from a slow start.
        final boolean exited = process.waitFor(CHILD_JVM_SECONDS, TimeUnit.SECONDS);
        if (!exited) {
            process.destroyForcibly();
            assertThat(process.waitFor(60L, TimeUnit.SECONDS))
                    .as("nested evaluator subprocess stopped within two seconds")
                    .isTrue();
        }

        final List<String> log = Files.readAllLines(initializations, StandardCharsets.UTF_8);

        assertAll(
                () -> assertThat(exited)
                        .as("nested evaluator subprocess ended within %d seconds", CHILD_JVM_SECONDS)
                        .isTrue(),
                () -> assertThat(process.exitValue()).isZero(),
                () -> assertThat(log)
                        .as("the log records initializations in the expected form")
                        .anyMatch(line -> line.contains(
                                "Initializing 'de/splatgames/aether/nodes/runtime/Evaluator'")),
                () -> assertThat(log)
                        .as("framework classes whose static initializer first ran on an evaluation thread")
                        .filteredOn(line -> line.contains("Initializing 'de/splatgames/aether/nodes/")
                                && line.contains("by thread \"" + EvaluationThreads.NAME_PREFIX)
                                && !line.contains("(no method)"))
                        .isEmpty());
    }

    @ParameterizedTest(name = "{0} with {1} paddings")
    @CsvSource({"-Xint, 16", "-Xmixed, 64"})
    @Timeout(value = 90, unit = TimeUnit.SECONDS)
    @DisplayName("nested native-stack overflow at shifted frame alignments completes the caller and leaves no run")
    void completesPoolCallerForShiftedNestedOverflows(@NotNull final String mode,
            final int paddings,
            @TempDir @NotNull final Path directory) throws IOException, InterruptedException {
        final Path output = directory.resolve("sweep-output.txt");
        // Interpreted frames have one fixed size each, so there the padding frames move the overflow through the
        // nested run path in the same way on every execution. The mixed-mode sweep is longer because its frame
        // layout changes while the compiler catches up, which is what strands a nested run's registration.
        final Process process = new ProcessBuilder(
                javaLauncher(),
                mode,
                "-cp",
                Objects.requireNonNull(System.getProperty("java.class.path"), "java.class.path"),
                NestedOverflowSweepMain.class.getName(),
                Integer.toString(paddings))
                .redirectErrorStream(true)
                .redirectOutput(output.toFile())
                .start();
        final boolean exited = process.waitFor(SWEEP_JVM_SECONDS, TimeUnit.SECONDS);
        if (!exited) {
            process.destroyForcibly();
            assertThat(process.waitFor(60L, TimeUnit.SECONDS))
                    .as("nested overflow sweep subprocess stopped within two seconds")
                    .isTrue();
        }
        final String report = Files.readString(output, StandardCharsets.UTF_8);

        assertAll(
                () -> assertThat(exited)
                        .as("nested overflow sweep ended within %d seconds; output:%n%s", SWEEP_JVM_SECONDS, report)
                        .isTrue(),
                () -> assertThat(process.exitValue())
                        .as("nested overflow sweep exit status; output:%n%s", report)
                        .isZero());
    }

    @ParameterizedTest(name = "callerThread={0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("failure settlement bills every accepted step to a linked budget")
    void settlesBudgetOnFailure(final boolean callerThread) {
        final Budget budget = Budget.create(BudgetLimits.defaults().withMaxSteps(1_000L));
        try (Evaluator evaluator = evaluator(callerThread)) {
            final EvaluationResult<String> result = evaluator.run(
                    context -> {
                        context.step(100L);
                        throw new IllegalStateException("boom");
                    },
                    Evaluator.Overrides.defaults().withBudget(budget));

            assertAll(
                    () -> assertThat(result).isInstanceOf(EvaluationResult.Failed.class),
                    () -> assertThat(budget.remainingSteps()).isEqualTo(900L));
        }
    }

    @ParameterizedTest(name = "callerThread={0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("overrides and root name reach the fresh context by identity")
    void appliesContextConfiguration(final boolean callerThread) {
        final ExecutionLimits limits = ExecutionLimits.DEFAULTS.withMaxSteps(17L);
        final CapabilitySet capabilities = CapabilitySet.none();
        try (Evaluator evaluator = configuredEvaluator(callerThread, "root")) {
            final EvaluationResult<String> result = evaluator.run(
                    context -> (context.limits() == limits)
                            + ":" + (context.capabilities() == capabilities)
                            + ":" + context.rootName(),
                    Evaluator.Overrides.defaults()
                            .withLimits(limits)
                            .withCapabilities(capabilities));

            assertThat(result.valueOrThrow()).isEqualTo("true:true:root");
        }
    }

    @Test
    @DisplayName("pool-mode native overflow becomes a native-stack abort using the high-water mark")
    void poolStackOverflowBecomesAbort() {
        final AtomicReference<ExecutionContext> context = new AtomicReference<>();
        try (Evaluator evaluator = Evaluator.builder()
                .stackSize(1_048_576L)
                .limits(ExecutionLimits.DEFAULTS.withMaxCallDepth(1_000_000))
                .build()) {
            final EvaluationResult<String> result = evaluator.run(evaluationContext -> {
                context.set(evaluationContext);
                return overflow(evaluationContext);
            });

            assertNativeStackPoisoning(result, Objects.requireNonNull(context.get(), "context"));
        }
    }

    @Test
    @DisplayName("native overflow while unwinding an earlier abort keeps the first abort")
    void stackOverflowAfterAbortKeepsFirstAbort() {
        try (Evaluator evaluator = Evaluator.builder()
                .stackSize(1_048_576L)
                .limits(ExecutionLimits.DEFAULTS.withMaxSteps(0L))
                .maxThreads(1)
                .build()) {
            final AtomicReference<EvaluationAbort> first = new AtomicReference<>();
            final EvaluationResult<String> result = evaluator.run(context -> {
                try {
                    context.step();
                    return "unreachable";
                } catch (final EvaluationAbort abort) {
                    first.set(abort);
                    return overflowWithoutContext();
                }
            });

            assertThat(result).isInstanceOfSatisfying(EvaluationResult.Aborted.class, aborted -> {
                assertThat(aborted.abort()).isSameAs(first.get());
                assertThat(aborted.abort()).isInstanceOf(StepLimitExceeded.class);
            });
        }
    }

    @Test
    @DisplayName("caller-thread native overflow becomes the same abort on an explicit one-mebibyte thread")
    void callerStackOverflowBecomesAbort() throws InterruptedException {
        final AtomicReference<EvaluationResult<String>> outcome = new AtomicReference<>();
        final AtomicReference<ExecutionContext> context = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = Thread.ofPlatform().stackSize(1_048_576L).unstarted(() -> {
            try (Evaluator evaluator = Evaluator.builder()
                    .limits(ExecutionLimits.DEFAULTS.withMaxCallDepth(1_000_000))
                    .callerThread()
                    .build()) {
                outcome.set(evaluator.run(evaluationContext -> {
                    context.set(evaluationContext);
                    return overflow(evaluationContext);
                }));
            } catch (final Throwable caught) {
                failure.set(caught);
            }
        });

        thread.start();
        thread.join(60_000L);

        assertAll(
                () -> assertThat(thread.isAlive()).as("overflow test thread ended within two seconds").isFalse(),
                () -> assertThat(failure.get()).isNull(),
                () -> assertNativeStackPoisoning(
                        Objects.requireNonNull(outcome.get(), "outcome"),
                        Objects.requireNonNull(context.get(), "context")));
    }

    /**
     * Creates either a pool or caller-thread evaluator.
     *
     * @param callerThread whether to select caller-thread mode
     * @return a new evaluator
     */
    @NotNull
    private static Evaluator evaluator(final boolean callerThread) {
        final Evaluator.Builder builder = Evaluator.builder().maxThreads(1);
        if (callerThread) {
            builder.callerThread();
        }
        return builder.build();
    }

    /**
     * Creates an evaluator in the selected mode with an explicit root name.
     *
     * @param callerThread whether to select caller-thread mode
     * @param rootName outermost guest-frame name
     * @return a new evaluator
     */
    @NotNull
    private static Evaluator configuredEvaluator(final boolean callerThread,
            @NotNull final String rootName) {
        final Evaluator.Builder builder = Evaluator.builder().rootName(rootName).maxThreads(1);
        if (callerThread) {
            builder.callerThread();
        }
        return builder.build();
    }

    /**
     * Creates an abort poisoned into an independent context.
     *
     * @return the foreign sticky step abort
     */
    @NotNull
    private static StepLimitExceeded foreignAbort() {
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxSteps(0L))
                .build();
        return catchThrowableOfType(StepLimitExceeded.class, context::step);
    }

    /**
     * Locates the launcher from the running test JVM.
     *
     * @return absolute path to the current JDK launcher
     */
    @NotNull
    private static String javaLauncher() {
        return Objects.requireNonNull(System.getProperty("java.home"), "java.home") + "/bin/java";
    }

    /**
     * Verifies that a native-stack boundary preserves the context's sticky abort and its diagnostic.
     *
     * @param result outcome returned by the evaluator
     * @param context exact context that overflowed
     */
    private static void assertNativeStackPoisoning(@NotNull final EvaluationResult<String> result,
            @NotNull final ExecutionContext context) {
        assertThat(result).isInstanceOfSatisfying(EvaluationResult.Aborted.class, aborted -> {
            final EvaluationAbort abort = aborted.abort();
            assertAll(
                    () -> assertThat(abort).isInstanceOfSatisfying(CallDepthExceeded.class, exceeded -> {
                        assertThat(exceeded.nativeStack()).isTrue();
                        assertThat(exceeded.depth()).isGreaterThan(0);
                    }),
                    () -> assertThat(context.abort()).isSameAs(abort),
                    () -> assertThat(catchThrowableOfType(EvaluationAbort.class, context::step)).isSameAs(abort),
                    () -> assertThat(abort.toDiagnostic().code().id()).isEqualTo("AN0652"));
        });
    }

    /**
     * Runs the nested inline evaluation scenario in a fresh JVM.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class NestedDiagnosticInitializationMain {

        /**
         * Prevents instantiation of the subprocess entry point.
         */
        private NestedDiagnosticInitializationMain() {
        }

        /**
         * Exercises nested inline evaluation until the native stack boundary produces its expected failure.
         *
         * @param arguments unused launcher arguments
         */
        public static void main(@NotNull final String[] arguments) {
            try (Evaluator evaluator = Evaluator.builder()
                    .maxThreads(1)
                    .stackSize(1_048_576L)
                    .limits(ExecutionLimits.DEFAULTS.withMaxCallDepth(1_000_000))
                    .build()) {
                nest(evaluator);
            }
        }

        /**
         * Nests one inline evaluator run until the configured native stack overflows.
         *
         * @param evaluator evaluator owning the current worker
         */
        @SuppressWarnings("InfiniteRecursion")
        private static void nest(@NotNull final Evaluator evaluator) {
            try {
                evaluator.run(context -> {
                    nest(evaluator);
                    return "completed";
                }).valueOrThrow();
            } catch (final EvaluationFailedException ignored) {
                // Each nested boundary completes normally after the expected native-stack abort.
            }
        }
    }

    /**
     * Repeats the nested inline overflow in a fresh JVM with a growing number of padding frames below the nesting.
     *
     * <p>Each padding frame shifts the point at which the worker's native stack runs out, so the sweep places the
     * overflow in the nested run's registration, its thread publication, its boundary and its cleanup in turn. Every
     * round must hand the pool caller a completed outcome and, once the evaluator is closed, leave no run registered.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class NestedOverflowSweepMain {

        /**
         * Seconds one round gets before its pool caller counts as never completed.
         */
        private static final long ROUND_SECONDS = 10L;

        /**
         * Exit status reporting a pool caller that never received its outcome.
         */
        private static final int EXIT_HUNG = 2;

        /**
         * Exit status reporting a wrong outcome or a run left registered.
         */
        private static final int EXIT_WRONG = 3;

        /**
         * Prevents instantiation of the subprocess entry point.
         */
        private NestedOverflowSweepMain() {
        }

        /**
         * Runs every padding round on its own daemon thread and exits non-zero at the first round that fails.
         *
         * @param arguments the number of consecutive paddings to run, starting at none
         * @throws InterruptedException if the launcher thread is interrupted while it waits for a round
         */
        @SuppressWarnings("SystemExitOutsideMain")
        public static void main(@NotNull final String[] arguments) throws InterruptedException {
            final int paddings = Integer.parseInt(arguments[0]);
            for (int padding = 0; padding < paddings; padding++) {
                final int frames = padding;
                final AtomicReference<String> finding = new AtomicReference<>("round did not finish");
                final Thread caller = Thread.ofPlatform().daemon(true).unstarted(() -> finding.set(round(frames)));
                caller.start();
                if (!caller.join(Duration.ofSeconds(ROUND_SECONDS))) {
                    System.out.println("padding " + padding + ": the pool caller never received its outcome");
                    System.exit(EXIT_HUNG);
                }
                if (!finding.get().isEmpty()) {
                    System.out.println("padding " + padding + ": " + finding.get());
                    System.exit(EXIT_WRONG);
                }
            }
        }

        /**
         * Runs one nested overflow below the requested number of padding frames.
         *
         * @param frames padding frames between the pool boundary and the first nested run
         * @return an empty string when the caller received a completed outcome and no run stayed registered,
         *         otherwise a description of what happened instead
         */
        @NotNull
        private static String round(final int frames) {
            final Evaluator evaluator = Evaluator.builder()
                    .maxThreads(1)
                    .stackSize(1_048_576L)
                    .limits(ExecutionLimits.DEFAULTS.withMaxCallDepth(1_000_000))
                    .build();
            final EvaluationResult<String> result;
            try {
                result = evaluator.run(context -> {
                    pad(frames, evaluator);
                    return "completed";
                });
            } catch (final RuntimeException | Error failure) {
                return "the pool caller received " + failure;
            } finally {
                evaluator.close();
            }
            if (!(result instanceof EvaluationResult.Completed<String>)) {
                return "unexpected outcome " + result;
            }
            final String state = evaluator.toString();
            return state.contains("active=0") ? "" : "runs left registered: " + state;
        }

        /**
         * Descends through the requested padding frames and then starts the nested overflow.
         *
         * @param frames padding frames still to add
         * @param evaluator evaluator owning the current worker
         */
        private static void pad(final int frames, @NotNull final Evaluator evaluator) {
            if (frames > 0) {
                pad(frames - 1, evaluator);
            } else {
                nest(evaluator);
            }
        }

        /**
         * Nests one inline evaluator run until the configured native stack overflows.
         *
         * @param evaluator evaluator owning the current worker
         */
        @SuppressWarnings("InfiniteRecursion")
        private static void nest(@NotNull final Evaluator evaluator) {
            try {
                evaluator.run(context -> {
                    nest(evaluator);
                    return "completed";
                }).valueOrThrow();
            } catch (final EvaluationFailedException ignored) {
                // Each nested boundary completes normally after the expected native-stack abort.
            }
        }
    }

    /**
     * Recurses without touching an already poisoned context until the native stack overflows.
     *
     * @return no value because recursion terminates at the native-stack boundary
     */
    @NotNull
    @SuppressWarnings("InfiniteRecursion")
    private static String overflowWithoutContext() {
        return overflowWithoutContext();
    }

    /**
     * Recurses with shadow-stack cleanup until the native evaluation stack overflows.
     *
     * @param context active evaluation context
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
