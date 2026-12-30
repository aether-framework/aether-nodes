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

package de.splatgames.aether.nodes.driver;

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.driver.build.UnitCompiler;
import de.splatgames.aether.nodes.driver.build.UnitResult;
import de.splatgames.aether.nodes.driver.input.InputScanner;
import de.splatgames.aether.nodes.driver.output.OutputKind;
import de.splatgames.aether.nodes.driver.output.OutputPath;
import de.splatgames.aether.nodes.driver.watch.ChangeSource;
import de.splatgames.aether.nodes.driver.watch.FileChange;
import de.splatgames.aether.nodes.driver.watch.WatchOptions;
import de.splatgames.aether.nodes.driver.watch.internal.QueueChangeSource;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies caller-thread watch sessions across the compiler-driver facade.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class WatchSessionTest {

    /**
     * Temporary project directory.
     */
    @TempDir
    Path temporaryDirectory;

    @Test
    @DisplayName("rebuilds after verified content changes")
    void rebuildsAfterContentChange() throws Exception {
        final Path sourceFile = source("n 1\n");
        final QueueChangeSource changes = new QueueChangeSource();
        final LinkedBlockingQueue<String> compiled = new LinkedBlockingQueue<>();
        final CompilerDriver driver = driver(() -> changes, publishingCompiler(compiled));

        try (RunHandle run = start(driver, this.temporaryDirectory, "--watch", "--no-cache", "src")) {
            assertThat(await(compiled)).isEqualTo("n 1\n");
            Files.writeString(sourceFile, "n 2\n");
            changes.offer(new FileChange(sourceFile, FileChange.Kind.MODIFIED));
            assertThat(await(compiled)).isEqualTo("n 2\n");

            final DriverResult result = run.stopAndResult();
            assertAll(
                    () -> assertThat(result.exitCode()).isEqualTo(ExitCode.CANCELLED),
                    () -> assertThat(count(run.stderr(), "---- 1 changed file ----")).isEqualTo(1));
        }
    }

    @Test
    @DisplayName("a newer edit supersedes a running rebuild")
    void supersedesRunningBuild() throws Exception {
        final Path sourceFile = source("n 1\n");
        final QueueChangeSource changes = new QueueChangeSource();
        final LinkedBlockingQueue<String> compiled = new LinkedBlockingQueue<>();
        final AtomicReference<String> stalledFailure = new AtomicReference<>();
        final UnitCompiler<Void> compiler = context -> {
            final String text = context.source().text().asString();
            compiled.offer(text);
            if ("n 2\n".equals(text)) {
                final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5L);
                while (!context.cancellation().isCancelled() && System.nanoTime() - deadline < 0L) {
                    Thread.sleep(1L);
                }
                if (!context.cancellation().isCancelled()) {
                    stalledFailure.set("the superseded compiler was not cancelled within five seconds");
                }
            }
            return UnitResult.none();
        };
        final CompilerDriver driver = driver(() -> changes, compiler);

        try (RunHandle run = start(
                driver, this.temporaryDirectory, "--watch", "--no-cache", "--timings", "src")) {
            assertThat(await(compiled)).isEqualTo("n 1\n");
            Files.writeString(sourceFile, "n 2\n");
            changes.offer(new FileChange(sourceFile, FileChange.Kind.MODIFIED));
            assertThat(await(compiled)).isEqualTo("n 2\n");
            Files.writeString(sourceFile, "n 3\n");
            changes.offer(new FileChange(sourceFile, FileChange.Kind.MODIFIED));
            assertThat(await(compiled)).isEqualTo("n 3\n");
            run.awaitStderrOccurrences("timing: total ", 3);

            final DriverResult result = run.stopAndResult();
            assertAll(
                    () -> assertThat(stalledFailure.get()).isNull(),
                    () -> assertThat(result.exitCode()).isEqualTo(ExitCode.CANCELLED),
                    () -> assertThat(count(run.stderr(), "error[AN0860]")).isEqualTo(1),
                    () -> assertThat(count(run.stderr(), "changed file")).isEqualTo(2));
        }
    }

    @Test
    @DisplayName("reports an overflow before diagnostics of the following build")
    void reportsOverflowInNextBuild() throws Exception {
        final Path sourceFile = source("n 1\n");
        final Path root = sourceFile.getParent();
        final QueueChangeSource changes = new QueueChangeSource();
        final LinkedBlockingQueue<String> compiled = new LinkedBlockingQueue<>();
        final CompilerDriver driver = driver(() -> changes, publishingCompiler(compiled));

        try (RunHandle run = start(driver, this.temporaryDirectory, "--watch", "--no-cache", "src")) {
            assertThat(await(compiled)).isEqualTo("n 1\n");
            Files.writeString(sourceFile, "n 2\n");
            changes.offer(
                    new FileChange(root, FileChange.Kind.OVERFLOW),
                    new FileChange(sourceFile, FileChange.Kind.MODIFIED));
            assertThat(await(compiled)).isEqualTo("n 2\n");
            run.stopAndResult();

            final String stderr = run.stderr();
            assertAll(
                    () -> assertThat(stderr).contains("---- 1 changed file ----"),
                    () -> assertThat(stderr).contains("too many file events; rescanning all inputs"),
                    () -> assertThat(stderr.indexOf("---- 1 changed file ----"))
                            .isLessThan(stderr.indexOf("too many file events; rescanning all inputs")));
        }
    }

    @Test
    @DisplayName("reports polling fallback in the first build")
    void reportsFallbackInFirstBuild() throws Exception {
        source("n 1\n");
        final LinkedBlockingQueue<String> compiled = new LinkedBlockingQueue<>();
        final CancellationSource cancellation = CancellationSource.create();
        final UnitCompiler<Void> compiler = context -> {
            compiled.offer(context.source().text().asString());
            cancellation.cancel();
            return UnitResult.none();
        };
        final ChangeSource.Factory factory = () -> {
            throw new IOException("simulated");
        };
        final CompilerDriver driver = driver(
                factory,
                compiler,
                WatchOptions.defaults().withPollInterval(Duration.ofMillis(1)));

        try (RunHandle run = start(
                driver, this.temporaryDirectory, cancellation, "--watch", "--no-cache", "src")) {
            assertThat(await(compiled)).isEqualTo("n 1\n");
            final DriverResult result = run.result();
            assertAll(
                    () -> assertThat(result.exitCode()).isEqualTo(ExitCode.CANCELLED),
                    () -> assertThat(run.stderr()).contains(
                            "file watching is unavailable (I/O error: simulated); polling every 1 ms"));
        }
    }

    @Test
    @DisplayName("a custom-source setup failure ends the first build without watching")
    void failsSetupWithoutWatching() throws Exception {
        source("n 1\n");
        final CompilerDriver driver = driver(
                () -> {
                    throw new IllegalStateException("s3cr3t-marker");
                },
                _ -> UnitResult.none());

        try (RunHandle run = start(driver, this.temporaryDirectory, "--watch", "--no-cache", "src")) {
            final DriverResult result = run.result();
            assertAll(
                    () -> assertThat(result.exitCode()).isEqualTo(ExitCode.INTERNAL_ERROR),
                    () -> assertThat(run.stderr()).contains("during watch setup"),
                    () -> assertThat(run.stderr()).contains("java.lang.IllegalStateException"),
                    () -> assertThat(run.stderr()).doesNotContain("s3cr3t-marker"));
        }
    }

    @Test
    @DisplayName("a monitor failure appends AN0852 and an internal-error report")
    void reportsMonitorFailure() throws Exception {
        source("n 1\n");
        final QueueChangeSource changes = new QueueChangeSource();
        final LinkedBlockingQueue<String> compiled = new LinkedBlockingQueue<>();
        final CompilerDriver driver = driver(() -> changes, publishingCompiler(compiled));

        try (RunHandle run = start(driver, this.temporaryDirectory, "--watch", "--no-cache", "src")) {
            assertThat(await(compiled)).isEqualTo("n 1\n");
            changes.failPoll(new IllegalStateException("s3cr3t-marker"));
            final DriverResult result = run.result();

            assertAll(
                    () -> assertThat(result.exitCode()).isEqualTo(ExitCode.INTERNAL_ERROR),
                    () -> assertThat(result.diagnostics().get(result.diagnostics().size() - 1).code().id())
                            .isEqualTo("AN0852"),
                    () -> assertThat(run.stderr()).contains(
                            "internal compiler error during watching: java.lang.IllegalStateException"),
                    () -> assertThat(run.stderr()).doesNotContain("s3cr3t-marker"),
                    () -> assertThat(result.diagnostics()).allSatisfy(diagnostic ->
                            assertThat(diagnostic.message().toPlainString()).doesNotContain("s3cr3t-marker")),
                    () -> assertThat(result.iceReport()).isNotNull().startsWith(
                            this.temporaryDirectory.resolve("ice")));
        }
    }

    @Test
    @DisplayName("help and conflicting plan requests never open a change source")
    void doesNotWatchNonBuildOutcomes() {
        final QueueChangeSource.CountingFactory factory =
                new QueueChangeSource.CountingFactory(QueueChangeSource::new);
        final CompilerDriver driver = driver(factory, _ -> UnitResult.none());

        final FacadeFixtures.Run help = FacadeFixtures.invoke(
                driver, this.temporaryDirectory, "--watch", "--help");
        final FacadeFixtures.Run invalid = FacadeFixtures.invoke(
                driver, this.temporaryDirectory, "--watch", "--print-plan");

        assertAll(
                () -> assertThat(help.result().exitCode()).isEqualTo(ExitCode.SUCCESS),
                () -> assertThat(invalid.result().exitCode()).isEqualTo(ExitCode.USAGE),
                () -> assertThat(factory.opens()).isZero());
    }

    @Test
    @DisplayName("JSON diagnostics have no rebuild separator")
    void jsonFormatHasNoSeparator() throws Exception {
        final Path sourceFile = source("n 1\n");
        final QueueChangeSource changes = new QueueChangeSource();
        final LinkedBlockingQueue<String> compiled = new LinkedBlockingQueue<>();
        final CompilerDriver driver = driver(() -> changes, publishingCompiler(compiled));

        try (RunHandle run = start(
                driver,
                this.temporaryDirectory,
                "--watch",
                "--no-cache",
                "--diagnostic-format",
                "json",
                "src")) {
            assertThat(await(compiled)).isEqualTo("n 1\n");
            Files.writeString(sourceFile, "n 2\n");
            changes.offer(new FileChange(sourceFile, FileChange.Kind.MODIFIED));
            assertThat(await(compiled)).isEqualTo("n 2\n");
            run.stopAndResult();

            assertThat(run.stderr()).doesNotContain("----");
        }
    }

    @Test
    @DisplayName("cancellation during the first build closes the prepared source without starting a monitor")
    void stopsWhenCancelledBeforeFirstBuildEnds() throws Exception {
        source("n 1\n");
        final QueueChangeSource changes = new QueueChangeSource();
        final CancellationSource cancellation = CancellationSource.create();
        final LinkedBlockingQueue<String> compiled = new LinkedBlockingQueue<>();
        final UnitCompiler<Void> compiler = context -> {
            compiled.offer(context.source().text().asString());
            cancellation.cancel();
            return UnitResult.none();
        };
        final CompilerDriver driver = driver(() -> changes, compiler);

        try (RunHandle run = start(
                driver, this.temporaryDirectory, cancellation, "--watch", "--no-cache", "src")) {
            assertThat(await(compiled)).isEqualTo("n 1\n");
            final DriverResult result = run.result();
            assertAll(
                    () -> assertThat(result.exitCode()).isEqualTo(ExitCode.CANCELLED),
                    () -> assertThat(changes.closed()).isTrue(),
                    () -> assertThat(watchThreads()).isZero());
        }
    }

    @Test
    @DisplayName("polling excludes an output directory inside the watched root")
    void excludesOutputsInsideRoot() throws Exception {
        final Path sourceFile = source("n 1\n");
        final LinkedBlockingQueue<String> compiled = new LinkedBlockingQueue<>();
        final CancellationSource cancellation = CancellationSource.create();
        final AtomicInteger count = new AtomicInteger();
        final UnitCompiler<Void> compiler = context -> {
            final String text = context.source().text().asString();
            compiled.offer(text);
            context.outputs().writeString(OutputPath.of("a.txt"), text);
            context.artifact(OutputPath.of("a.txt"), OutputKind.SOURCE);
            if (count.incrementAndGet() == 2) {
                cancellation.cancel();
            }
            return UnitResult.none();
        };
        final CompilerDriver driver = driver(
                () -> ChangeSource.polling(Duration.ofMillis(1)), compiler);

        try (RunHandle run = start(
                driver,
                this.temporaryDirectory,
                cancellation,
                "--watch",
                "--no-cache",
                "-o",
                "src/out",
                "src")) {
            assertThat(await(compiled)).isEqualTo("n 1\n");
            Files.writeString(sourceFile, "n 22\n");
            assertThat(await(compiled)).isEqualTo("n 22\n");
            final DriverResult result = run.result();

            assertAll(
                    () -> assertThat(result.exitCode()).isEqualTo(ExitCode.CANCELLED),
                    () -> assertThat(count.get()).isEqualTo(2));
        }
    }

    @Test
    @DisplayName("formats polling intervals by rounded-up milliseconds")
    void formatsPollingIntervals() {
        assertAll(
                () -> assertThat(FacadeDiagnostics.interval(Duration.ofSeconds(2))).isEqualTo("2 s"),
                () -> assertThat(FacadeDiagnostics.interval(Duration.ofMillis(1_500))).isEqualTo("1500 ms"),
                () -> assertThat(FacadeDiagnostics.interval(Duration.ofMillis(1).plusNanos(1))).isEqualTo("2 ms"),
                () -> assertThat(FacadeDiagnostics.interval(Duration.ofHours(1))).isEqualTo("3600 s"),
                () -> assertThat(FacadeDiagnostics.watchUnavailable("I/O error: simulated", Duration.ofSeconds(2))
                        .message().toPlainString()).isEqualTo(
                                "file watching is unavailable (I/O error: simulated); polling every 2 s"));
    }

    /**
     * Creates the single source file used by one test.
     *
     * @param text source text
     * @return absolute source path
     * @throws IOException if the fixture cannot be written
     */
    @NotNull
    private Path source(@NotNull final String text) throws IOException {
        final Path directory = Files.createDirectories(this.temporaryDirectory.resolve("src"));
        return Files.writeString(directory.resolve("a.calc"), text).toAbsolutePath().normalize();
    }

    /**
     * Creates a watch-enabled independent-unit driver with zero debounce.
     *
     * @param factory source factory
     * @param compiler compiler callback
     * @return immutable driver
     */
    @NotNull
    private static CompilerDriver driver(@NotNull final ChangeSource.Factory factory,
            @NotNull final UnitCompiler<Void> compiler) {
        return driver(factory, compiler, WatchOptions.defaults());
    }

    /**
     * Creates a watch-enabled driver with additional timing options.
     *
     * @param factory source factory
     * @param compiler compiler callback
     * @param options base watch options
     * @return immutable driver
     */
    @NotNull
    private static CompilerDriver driver(@NotNull final ChangeSource.Factory factory,
            @NotNull final UnitCompiler<Void> compiler,
            @NotNull final WatchOptions options) {
        return CompilerDriver.builder(FacadeFixtures.IDENTITY)
                .sources(InputScanner.extensions(".calc"))
                .compiler(compiler, null)
                .watchOptions(options.withDebounce(Duration.ZERO).withChangeSource(factory))
                .build();
    }

    /**
     * Creates a compiler that publishes every compiled source text.
     *
     * @param compiled observation queue
     * @return compiler callback
     */
    @NotNull
    private static UnitCompiler<Void> publishingCompiler(@NotNull final LinkedBlockingQueue<String> compiled) {
        return context -> {
            compiled.offer(context.source().text().asString());
            return UnitResult.none();
        };
    }

    /**
     * Starts one driver invocation on a bounded test-owned platform thread.
     *
     * @param driver configured driver
     * @param directory working and report directory
     * @param arguments raw arguments
     * @return running invocation handle
     */
    @NotNull
    private static RunHandle start(@NotNull final CompilerDriver driver,
            @NotNull final Path directory,
            @NotNull final String @NotNull ... arguments) {
        return start(driver, directory, CancellationSource.create(), arguments);
    }

    /**
     * Starts one driver invocation with an externally observable cancellation source.
     *
     * @param driver configured driver
     * @param directory working and report directory
     * @param cancellation invocation cancellation source
     * @param arguments raw arguments
     * @return running invocation handle
     */
    @NotNull
    private static RunHandle start(@NotNull final CompilerDriver driver,
            @NotNull final Path directory,
            @NotNull final CancellationSource cancellation,
            @NotNull final String @NotNull ... arguments) {
        final StringBuilder stdout = new StringBuilder();
        final ObservedAppendable stderr = new ObservedAppendable();
        final DriverInvocation invocation = DriverInvocation.builder(List.of(arguments))
                .workingDirectory(directory)
                .environment(Map.of())
                .stdout(stdout)
                .stderr(stderr)
                .cancellation(cancellation.token())
                .iceReportDirectory(directory.resolve("ice"))
                .build();
        final RunHandle handle = new RunHandle(cancellation, stderr);
        handle.start(driver, invocation);
        return handle;
    }

    /**
     * Takes one compiler observation with a five-second file-system and thread hand-off bound.
     *
     * @param compiled observation queue
     * @return observed source text
     * @throws InterruptedException if the test thread is interrupted
     */
    @NotNull
    private static String await(@NotNull final LinkedBlockingQueue<String> compiled) throws InterruptedException {
        return Objects.requireNonNull(compiled.poll(60L, TimeUnit.SECONDS), "compiler observation timed out");
    }

    /**
     * Counts non-overlapping literal occurrences.
     *
     * @param text text to search
     * @param needle non-empty literal
     * @return occurrence count
     */
    private static int count(@NotNull final String text, @NotNull final String needle) {
        int count = 0;
        int offset = 0;
        while ((offset = text.indexOf(needle, offset)) >= 0) {
            count++;
            offset += needle.length();
        }
        return count;
    }

    /**
     * Counts live daemon monitor threads after session cleanup.
     *
     * @return number of live watch threads
     */
    private static long watchThreads() {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(Thread::isAlive)
                .filter(thread -> "aether-driver-watch".equals(thread.getName()))
                .count();
    }

    /**
     * Captures append operations and supports bounded content barriers for caller-thread output.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ObservedAppendable implements Appendable {

        /**
         * Captured text guarded by the instance monitor.
         */
        @NotNull
        private final StringBuilder text = new StringBuilder();

        /**
         * Creates an empty capture.
         */
        private ObservedAppendable() {
        }

        /**
         * Appends a complete character sequence and wakes observers.
         *
         * @param value sequence, or {@code null} for the literal text {@code null}
         * @return this capture
         */
        @NotNull
        @Override
        public synchronized ObservedAppendable append(@Nullable final CharSequence value) {
            this.text.append(value);
            this.notifyAll();
            return this;
        }

        /**
         * Appends a character-sequence slice and wakes observers.
         *
         * @param value sequence, or {@code null} for the literal text {@code null}
         * @param start inclusive sequence offset
         * @param end exclusive sequence offset
         * @return this capture
         */
        @NotNull
        @Override
        public synchronized ObservedAppendable append(@Nullable final CharSequence value,
                final int start,
                final int end) {
            this.text.append(value, start, end);
            this.notifyAll();
            return this;
        }

        /**
         * Appends one character and wakes observers.
         *
         * @param value character to append
         * @return this capture
         */
        @NotNull
        @Override
        public synchronized ObservedAppendable append(final char value) {
            this.text.append(value);
            this.notifyAll();
            return this;
        }

        /**
         * Waits until a literal occurs enough times or the bound expires.
         *
         * @param needle non-empty literal
         * @param expected positive occurrence count
         * @param timeout positive timeout
         */
        private synchronized void awaitOccurrences(@NotNull final String needle,
                final int expected,
                @NotNull final Duration timeout) {
            final long timeoutNanos = timeout.toNanos();
            final long started = System.nanoTime();
            long remaining = timeoutNanos;
            while (count(this.text.toString(), needle) < expected && remaining > 0L) {
                final long millis = remaining / 1_000_000L;
                final int nanos = (int) (remaining % 1_000_000L);
                try {
                    this.wait(millis, nanos);
                } catch (final InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError("test interrupted while waiting for diagnostic output", exception);
                }
                remaining = timeoutNanos - Math.max(0L, System.nanoTime() - started);
            }
            assertThat(count(this.text.toString(), needle)).isGreaterThanOrEqualTo(expected);
        }

        /**
         * Returns the captured text atomically.
         *
         * @return current text snapshot
         */
        @NotNull
        @Override
        public synchronized String toString() {
            return this.text.toString();
        }
    }

    /**
     * Owns one test invocation thread and guarantees bounded cancellation during cleanup.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RunHandle implements AutoCloseable {

        /**
         * Invocation cancellation source.
         */
        @NotNull
        private final CancellationSource cancellation;

        /**
         * Captured standard error with bounded observation waits.
         */
        @NotNull
        private final ObservedAppendable stderr;

        /**
         * Published completed result.
         */
        @NotNull
        private final AtomicReference<DriverResult> result = new AtomicReference<>();

        /**
         * Published escaping failure.
         */
        @NotNull
        private final AtomicReference<Throwable> failure = new AtomicReference<>();

        /**
         * Started caller thread.
         */
        @Nullable
        private Thread thread;

        /**
         * Creates a dormant invocation handle.
         *
         * @param cancellation cancellation source
         * @param stderr captured standard error
         */
        private RunHandle(@NotNull final CancellationSource cancellation,
                @NotNull final ObservedAppendable stderr) {
            this.cancellation = cancellation;
            this.stderr = stderr;
        }

        /**
         * Starts the driver once.
         *
         * @param driver configured driver
         * @param invocation immutable invocation
         */
        private void start(@NotNull final CompilerDriver driver,
                @NotNull final DriverInvocation invocation) {
            this.thread = Thread.ofPlatform().daemon(true).unstarted(() -> {
                try {
                    this.result.set(driver.run(invocation));
                } catch (final Throwable thrown) {
                    this.failure.set(thrown);
                }
            });
            this.thread.start();
        }

        /**
         * Cancels and returns the completed result within five seconds.
         *
         * @return completed driver result
         */
        @NotNull
        private DriverResult stopAndResult() {
            this.cancellation.cancel();
            return this.result();
        }

        /**
         * Waits at most five seconds for completion and propagates an escaping driver failure.
         *
         * @return completed driver result
         */
        @NotNull
        private DriverResult result() {
            final Thread running = Objects.requireNonNull(this.thread, "thread");
            try {
                running.join(60_000L);
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new AssertionError("test interrupted while joining driver", exception);
            }
            assertThat(running.isAlive()).as("driver invocation thread stopped").isFalse();
            final Throwable thrown = this.failure.get();
            if (thrown != null) {
                throw new AssertionError("driver invocation failed", thrown);
            }
            return Objects.requireNonNull(this.result.get(), "driver result");
        }

        /**
         * Waits for a literal standard-error occurrence count with a five-second bound.
         *
         * @param text literal text to count
         * @param expected minimum occurrence count
         */
        private void awaitStderrOccurrences(@NotNull final String text, final int expected) {
            this.stderr.awaitOccurrences(text, expected, Duration.ofSeconds(60));
        }

        /**
         * Returns captured standard error after the caller has established an observation barrier.
         *
         * @return diagnostic output captured so far
         */
        @NotNull
        private String stderr() {
            return this.stderr.toString();
        }

        /**
         * Cancels the invocation and waits for bounded cleanup when a test leaves the scope.
         */
        @Override
        public void close() {
            this.cancellation.cancel();
            final Thread running = this.thread;
            if (running != null && running.isAlive()) {
                try {
                    running.join(60_000L);
                } catch (final InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError("test interrupted while closing driver", exception);
                }
                assertThat(running.isAlive()).as("driver invocation thread stopped during cleanup").isFalse();
            }
            this.cancellation.close();
        }
    }
}
