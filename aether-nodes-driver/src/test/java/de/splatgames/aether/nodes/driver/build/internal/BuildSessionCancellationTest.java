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

package de.splatgames.aether.nodes.driver.build.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ReportingCodes;
import de.splatgames.aether.nodes.driver.DriverCodes;
import de.splatgames.aether.nodes.driver.ExitCode;
import de.splatgames.aether.nodes.driver.build.UnitResult;
import de.splatgames.aether.nodes.driver.build.UnitStatus;
import de.splatgames.aether.nodes.driver.input.ScanResult;
import de.splatgames.aether.nodes.driver.input.UnitId;
import de.splatgames.aether.nodes.driver.output.MemoryOutputTarget;
import de.splatgames.aether.nodes.driver.output.OutputPath;
import de.splatgames.aether.nodes.driver.output.OutputTarget;
import de.splatgames.aether.nodes.source.SourceMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies cooperative cancellation, bounded abandonment, interrupt restoration, and saturation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class BuildSessionCancellationTest {

    /**
     * Maximum wait for one in-process cancellation or worker-completion event.
     */
    private static final long ASYNC_WAIT_SECONDS = 60L;

    @Test
    @DisplayName("cancels four running compilers without committing their buffered outputs")
    void cancelsRunningJobs(@NotNull @TempDir final Path directory) throws Exception {
        final CountDownLatch started = new CountDownLatch(4);
        final CountDownLatch release = new CountDownLatch(1);
        final BuildSettings<Void> settings = TestBuildSupport.<Void>settings(directory, context -> {
                    context.outputs().writeString(
                            OutputPath.of(context.unitId().path() + ".out"), "partial");
                    started.countDown();
                    if (!release.await(ASYNC_WAIT_SECONDS, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("test release was not observed");
                    }
                    context.cancellation().checkCancelled();
                    return UnitResult.none();
                })
                .jobs(4)
                .build();
        final ScanResult scan = TestBuildSupport.scan(directory, fourFiles());
        final CancellationSource source = CancellationSource.create();
        final AtomicReference<ThreadResult> result = new AtomicReference<>();
        final Thread caller = buildThread(settings, scan, source.token(), result);

        caller.start();
        assertThat(started.await(ASYNC_WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
        source.cancel();
        release.countDown();
        caller.join(TimeUnit.SECONDS.toMillis(ASYNC_WAIT_SECONDS));

        assertAll(
                () -> assertThat(caller.isAlive()).isFalse(),
                () -> assertThat(result.get().failure()).isNull(),
                () -> assertThat(result.get().execution().cancelled()).isTrue(),
                () -> assertThat(result.get().execution().exitCode()).isEqualTo(ExitCode.CANCELLED),
                () -> assertThat(result.get().execution().mayFinishOutputs()).isFalse(),
                () -> assertThat(result.get().execution().report().units()).extracting(report -> report.status())
                        .containsOnly(UnitStatus.CANCELLED),
                () -> assertThat(result.get().target().contents()).isEmpty(),
                () -> assertThat(codeIds(result.get().diagnostics())).containsExactly(
                        DriverCodes.COMPILATION_CANCELLED.id()));
    }

    @Test
    @Timeout(60)
    @DisplayName("abandons a compiler that ignores cancellation after the configured grace")
    void abandonsIgnoringCompiler(@NotNull @TempDir final Path directory) throws Exception {
        final CountDownLatch started = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final CountDownLatch workerFinished = new CountDownLatch(1);
        final BuildSettings<Void> settings = TestBuildSupport.<Void>settings(directory, context -> {
                    started.countDown();
                    try {
                        while (true) {
                            try {
                                if (release.await(100L, TimeUnit.MILLISECONDS)) {
                                    break;
                                }
                            } catch (final InterruptedException _) {
                                // Intentionally ignores cancellation and interruption until the bounded test release.
                            }
                        }
                    } finally {
                        workerFinished.countDown();
                    }
                    context.outputs().writeString(OutputPath.of("late.txt"), "late");
                    return UnitResult.none();
                })
                .cancelGrace(Duration.ofMillis(500L))
                .build();
        final ScanResult scan = TestBuildSupport.scan(directory, Map.of("main.calc", "main"));
        final CancellationSource source = CancellationSource.create();
        final AtomicReference<ThreadResult> result = new AtomicReference<>();
        final Thread caller = buildThread(settings, scan, source.token(), result);

        caller.start();
        try {
            assertThat(started.await(ASYNC_WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
            source.cancel();
            caller.join(TimeUnit.SECONDS.toMillis(ASYNC_WAIT_SECONDS));
            assertThat(caller.isAlive())
                    .as("caller must return after the configured cancellation grace before the worker is released")
                    .isFalse();
        } finally {
            release.countDown();
            assertThat(workerFinished.await(ASYNC_WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
        }

        assertAll(
                () -> assertThat(caller.isAlive()).isFalse(),
                () -> assertThat(result.get().failure()).isNull(),
                () -> assertThat(result.get().execution().cancelled()).isTrue(),
                () -> assertThat(result.get().execution().report().units()).singleElement()
                        .extracting(report -> report.status()).isEqualTo(UnitStatus.CANCELLED),
                () -> assertThat(result.get().target().contents()).isEmpty(),
                () -> assertThat(codeIds(result.get().diagnostics())).containsExactly(
                        DriverCodes.COMPILATION_CANCELLED.id()));
    }

    @Test
    @DisplayName("does not consume a second cancellation grace after scheduler shutdown")
    void skipsSecondGraceAfterSchedulerShutdown() {
        final CountingExecutor workers = new CountingExecutor(true);

        BuildSession.shutdownWorkers(workers, Duration.ofMillis(500L));

        assertAll(
                () -> assertThat(workers.shutdownNowCalls()).isEqualTo(1),
                () -> assertThat(workers.awaitTerminationCalls()).isZero());
    }

    @Test
    @DisplayName("converts caller interruption to cancellation and restores the interrupt flag")
    void restoresCallerInterrupt(@NotNull @TempDir final Path directory) throws Exception {
        final CountDownLatch started = new CountDownLatch(1);
        final AtomicBoolean interruptedAtReturn = new AtomicBoolean();
        final BuildSettings<Void> settings = TestBuildSupport.<Void>settings(directory, context -> {
            started.countDown();
            while (true) {
                context.cancellation().checkCancelled();
                if (Thread.currentThread().isInterrupted()) {
                    context.cancellation().checkCancelled();
                }
                Thread.onSpinWait();
            }
        }).build();
        final ScanResult scan = TestBuildSupport.scan(directory, Map.of("main.calc", "main"));
        final AtomicReference<ThreadResult> result = new AtomicReference<>();
        final Thread caller = new Thread(() -> {
            final ThreadResult completed = execute(settings, scan, Cancellation.NONE);
            interruptedAtReturn.set(Thread.currentThread().isInterrupted());
            result.set(completed);
        }, "build-caller-interrupt");
        caller.setDaemon(true);

        caller.start();
        assertThat(started.await(ASYNC_WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
        caller.interrupt();
        caller.join(TimeUnit.SECONDS.toMillis(ASYNC_WAIT_SECONDS));

        assertAll(
                () -> assertThat(caller.isAlive()).isFalse(),
                () -> assertThat(result.get().failure()).isNull(),
                () -> assertThat(result.get().execution().cancelled()).isTrue(),
                () -> assertThat(interruptedAtReturn).isTrue());
    }

    @Test
    @DisplayName("joins an earlier completed job before skipping a blocked job after saturation")
    void joinsOutOfOrderCompletionBeforeSkipping(@NotNull @TempDir final Path directory) throws Exception {
        final UnitId a = new UnitId("src", "a.calc");
        final CountDownLatch cFinished = new CountDownLatch(1);
        final BuildSettings<Void> settings = TestBuildSupport.<Void>settings(directory, context -> {
                    switch (context.source().text().asString()) {
                        case "a" -> {
                            if (!cFinished.await(ASYNC_WAIT_SECONDS, TimeUnit.SECONDS)) {
                                throw new IllegalStateException("c did not finish before a failed");
                            }
                            context.diagnostics().emit(Diagnostic.error(context.source().span(), "first"));
                            context.diagnostics().emit(Diagnostic.error(context.source().span(), "second"));
                        }
                        case "c" -> {
                            context.outputs().writeString(OutputPath.of("c.txt"), "c");
                            context.diagnostics().emit(Diagnostic.warning(context.source().span(), "c warning"));
                            cFinished.countDown();
                        }
                        default -> {
                            // b is blocked on a and must be skipped after saturation.
                        }
                    }
                    return UnitResult.none();
                })
                .scanner((unit, _, _) -> new TreeSet<>(unit.text().asString().equals("b")
                        ? List.of(a) : List.of()))
                .jobs(2)
                .build();
        final Diagnostics diagnostics = Diagnostics.builder()
                .policy(DiagnosticPolicy.builder().errorLimit(1).build())
                .build();
        final MemoryOutputTarget target = OutputTarget.memory();
        final ExecutionResult execution;

        try (BuildSession<Void> session = BuildSession.open(settings)) {
            final PlannedBuild planned = session.plan(
                    TestBuildSupport.scan(directory, Map.of("a.calc", "a", "b.calc", "b", "c.calc", "c")),
                    SourceMap.create(), diagnostics, Cancellation.NONE);
            execution = session.execute(planned, target, diagnostics, Cancellation.NONE);
        }

        assertAll(
                () -> assertThat(execution.report().units()).extracting(report -> report.status())
                        .containsExactly(UnitStatus.FAILED, UnitStatus.SKIPPED, UnitStatus.COMPILED),
                () -> assertThat(target.contents().get(OutputPath.of("c.txt")))
                        .asString(java.nio.charset.StandardCharsets.UTF_8)
                        .isEqualTo("c"),
                () -> assertThat(diagnostics.snapshot()).extracting(Diagnostic::message)
                        .anyMatch(message -> message.toPlainString().contains("c warning")));
    }

    @Test
    @DisplayName("stops dispatch after the root error limit is saturated")
    void skipsAfterSaturation(@NotNull @TempDir final Path directory) throws IOException {
        final LinkedHashMap<String, String> files = new LinkedHashMap<>();
        for (int index = 0; index < 10; index++) {
            files.put("u" + index + ".calc", Integer.toString(index));
        }
        final AtomicInteger calls = new AtomicInteger();
        final BuildSettings<Void> settings = TestBuildSupport.<Void>settings(directory, context -> {
            calls.incrementAndGet();
            context.diagnostics().emit(Diagnostic.error(context.source().span(), "failure"));
            return UnitResult.none();
        }).jobs(1).build();
        final Diagnostics diagnostics = Diagnostics.builder()
                .policy(DiagnosticPolicy.builder().errorLimit(2).build())
                .build();
        final MemoryOutputTarget target = OutputTarget.memory();
        final ExecutionResult execution;

        try (BuildSession<Void> session = BuildSession.open(settings)) {
            final PlannedBuild planned = session.plan(
                    TestBuildSupport.scan(directory, files), SourceMap.create(), diagnostics, Cancellation.NONE);
            execution = session.execute(planned, target, diagnostics, Cancellation.NONE);
        }

        assertAll(
                () -> assertThat(calls).hasValue(3),
                () -> assertThat(execution.exitCode()).isEqualTo(ExitCode.COMPILATION_FAILED),
                () -> assertThat(execution.report().units()).extracting(report -> report.status())
                        .containsExactly(
                                UnitStatus.FAILED, UnitStatus.FAILED, UnitStatus.FAILED,
                                UnitStatus.SKIPPED, UnitStatus.SKIPPED, UnitStatus.SKIPPED,
                                UnitStatus.SKIPPED, UnitStatus.SKIPPED, UnitStatus.SKIPPED, UnitStatus.SKIPPED),
                () -> assertThat(codeIds(diagnostics.snapshot())).contains(ReportingCodes.ERROR_LIMIT_REACHED.id()));
    }

    /**
     * Creates four source entries in scan order.
     *
     * @return ordered source map
     */
    @NotNull
    private static Map<String, String> fourFiles() {
        final LinkedHashMap<String, String> files = new LinkedHashMap<>();
        files.put("a.calc", "a");
        files.put("b.calc", "b");
        files.put("c.calc", "c");
        files.put("d.calc", "d");
        return files;
    }

    /**
     * Creates a caller thread that owns the root collector and complete session.
     *
     * @param settings settings
     * @param scan scan result
     * @param cancellation caller token
     * @param destination result destination
     * @return unstarted caller thread
     */
    @NotNull
    private static Thread buildThread(@NotNull final BuildSettings<Void> settings,
            @NotNull final ScanResult scan,
            @NotNull final Cancellation cancellation,
            @NotNull final AtomicReference<ThreadResult> destination) {
        final Thread thread = new Thread(
                () -> destination.set(execute(settings, scan, cancellation)),
                "build-caller");
        thread.setDaemon(true);
        return thread;
    }

    /**
     * Executes one session and captures any escaped failure as a value.
     *
     * @param settings settings
     * @param scan scan result
     * @param cancellation caller token
     * @return completed or failed thread result
     */
    @NotNull
    private static ThreadResult execute(@NotNull final BuildSettings<Void> settings,
            @NotNull final ScanResult scan,
            @NotNull final Cancellation cancellation) {
        final Diagnostics diagnostics = Diagnostics.create();
        final MemoryOutputTarget target = OutputTarget.memory();
        try (BuildSession<Void> session = BuildSession.open(settings)) {
            final PlannedBuild planned = session.plan(
                    scan, SourceMap.create(), diagnostics, cancellation);
            final ExecutionResult execution = session.execute(
                    planned, target, diagnostics, cancellation);
            return new ThreadResult(execution, diagnostics.snapshot(), target, null);
        } catch (final Throwable failure) {
            return new ThreadResult(null, diagnostics.snapshot(), target, failure);
        }
    }

    /**
     * Extracts diagnostic code ids.
     *
     * @param diagnostics diagnostics
     * @return ids in order
     */
    @NotNull
    private static List<String> codeIds(@NotNull final DiagnosticList diagnostics) {
        return diagnostics.all().stream()
                .map(item -> item.code() == null ? null : item.code().id())
                .toList();
    }

    /**
     * Counts shutdown lifecycle calls without waiting in a real worker pool.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CountingExecutor extends AbstractExecutorService {

        /**
         * Whether the scheduler has already started shutdown.
         */
        private boolean shutdown;

        /**
         * Number of interruption requests.
         */
        private int shutdownNowCalls;

        /**
         * Number of termination waits.
         */
        private int awaitTerminationCalls;

        /**
         * Creates an executor with the requested initial lifecycle state.
         *
         * @param shutdown whether the scheduler already started shutdown
         */
        private CountingExecutor(final boolean shutdown) {
            this.shutdown = shutdown;
        }

        /**
         * Marks the executor as shut down.
         */
        @Override
        public void shutdown() {
            this.shutdown = true;
        }

        /**
         * Marks the executor as shut down and records an interruption request.
         *
         * @return no queued tasks
         */
        @NotNull
        @Override
        public List<Runnable> shutdownNow() {
            this.shutdownNowCalls++;
            this.shutdown = true;
            return List.of();
        }

        /**
         * Reports whether shutdown has begun.
         *
         * @return whether shutdown has begun
         */
        @Override
        public boolean isShutdown() {
            return this.shutdown;
        }

        /**
         * Reports termination when shutdown has begun because no task can run in this fake.
         *
         * @return whether the fake is terminated
         */
        @Override
        public boolean isTerminated() {
            return this.shutdown;
        }

        /**
         * Records a termination wait without blocking.
         *
         * @param timeout requested timeout
         * @param unit timeout unit
         * @return whether the fake is terminated
         */
        @Override
        public boolean awaitTermination(final long timeout, @NotNull final TimeUnit unit) {
            this.awaitTerminationCalls++;
            return this.shutdown;
        }

        /**
         * Rejects task execution because this fake models only lifecycle calls.
         *
         * @param command rejected task
         * @throws UnsupportedOperationException always
         */
        @Override
        public void execute(@NotNull final Runnable command) {
            throw new UnsupportedOperationException("CountingExecutor does not execute tasks");
        }

        /**
         * Returns the number of interruption requests.
         *
         * @return interruption-request count
         */
        private int shutdownNowCalls() {
            return this.shutdownNowCalls;
        }

        /**
         * Returns the number of termination waits.
         *
         * @return termination-wait count
         */
        private int awaitTerminationCalls() {
            return this.awaitTerminationCalls;
        }
    }

    /**
     * Carries an execution result or escaped failure from a caller thread.
     *
     * @param execution execution result, or {@code null}
     * @param diagnostics delivered diagnostics
     * @param target memory target
     * @param failure escaped failure, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ThreadResult(@Nullable ExecutionResult execution,
            @NotNull DiagnosticList diagnostics,
            @NotNull MemoryOutputTarget target,
            @Nullable Throwable failure) {

        /**
         * Validates required components.
         *
         * @throws NullPointerException if diagnostics or target is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private ThreadResult {
            java.util.Objects.requireNonNull(diagnostics, "diagnostics");
            java.util.Objects.requireNonNull(target, "target");
        }
    }
}
