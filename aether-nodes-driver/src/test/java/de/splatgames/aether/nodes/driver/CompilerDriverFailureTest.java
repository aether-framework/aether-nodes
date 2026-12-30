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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.driver.build.UnitResult;
import de.splatgames.aether.nodes.driver.cache.BuildCache;
import de.splatgames.aether.nodes.driver.input.InputScanner;
import de.splatgames.aether.nodes.driver.output.CleanupReport;
import de.splatgames.aether.nodes.driver.output.OutputTarget;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies internal-error containment, reports and fatal-error cleanup.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class CompilerDriverFailureTest {

    /**
     * Text that an exception message may carry and that no diagnostic or printed output may repeat.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final String MARKER = "marker-7f3a";

    @Test
    @DisplayName("compiler failure produces engine diagnostics and an expanded-argument ICE report")
    void reportsCompilerFailure(@NotNull @TempDir final Path directory) throws IOException {
        FacadeFixtures.write(directory, Map.of(
                "src/a.calc", "throw npe\n",
                "args.txt", "-o out\nsrc\n"));
        final FacadeFixtures.Run run = FacadeFixtures.invoke(
                FacadeFixtures.driver(), directory, "@args.txt");
        final Path report = run.result().iceReport();

        assertAll(
                () -> assertThat(run.result().exitCode()).isEqualTo(ExitCode.INTERNAL_ERROR),
                () -> assertThat(ids(run.result())).containsSequence("AN1113", "AN0850"),
                () -> assertThat(report).isNotNull().isRegularFile(),
                () -> assertThat(Files.readString(report))
                        .startsWith("internal compiler error report\n")
                        .contains("subject: r0:a.calc\n")
                        .contains("  \"-o\"\n", "  \"out\"\n", "  \"src\"\n")
                        .doesNotContain("@args.txt"),
                () -> assertThat(run.stderr()).contains("the report was written to"));
    }

    @Test
    @DisplayName("earlier compiler errors retain the after-errors ICE diagnostic")
    void retainsAfterErrorsDiagnostic(@NotNull @TempDir final Path directory) throws IOException {
        FacadeFixtures.write(directory, Map.of(
                "src/a.calc", "err first\n",
                "src/b.calc", "throw npe\n"));

        final FacadeFixtures.Run run = FacadeFixtures.invoke(
                FacadeFixtures.driver(), directory, "-o", "out", "src");

        assertAll(
                () -> assertThat(run.result().exitCode()).isEqualTo(ExitCode.INTERNAL_ERROR),
                () -> assertThat(ids(run.result())).contains("TC0002", "AN1113", "AN0850", "AN0851"));
    }

    @Test
    @DisplayName("key material exception preserves its original type and skips factories")
    void reportsKeyMaterialFailure(@NotNull @TempDir final Path directory) throws IOException {
        FacadeFixtures.write(directory, Map.of("src/a.calc", "n 1\n"));
        final AtomicInteger caches = new AtomicInteger();
        final AtomicInteger outputs = new AtomicInteger();
        final CompilerDriver driver = CompilerDriver.builder(FacadeFixtures.IDENTITY)
                .sources(InputScanner.extensions(".calc"))
                .compiler(_ -> UnitResult.none(), null)
                .keyMaterial((_, _) -> {
                    throw new IllegalStateException("key failed");
                })
                .cache((_, _) -> {
                    caches.incrementAndGet();
                    return BuildCache.disabled();
                })
                .output((_, _) -> {
                    outputs.incrementAndGet();
                    return OutputTarget.memory();
                })
                .build();

        final FacadeFixtures.Run run = FacadeFixtures.invoke(driver, directory, "src");

        assertAll(
                () -> assertThat(run.result().exitCode()).isEqualTo(ExitCode.INTERNAL_ERROR),
                () -> assertThat(ids(run.result())).containsExactly("AN1113", "AN0852"),
                () -> assertThat(run.stderr())
                        .contains("internal compiler error during key material")
                        .contains("java.lang.IllegalStateException")
                        .doesNotContain("key failed")
                        .doesNotContain("KeyMaterialException"),
                () -> assertThat(caches).hasValue(0),
                () -> assertThat(outputs).hasValue(0));
    }

    @Test
    @DisplayName("a driver-phase failure names the phase and the exception class but not the exception's message")
    void omitsDriverPhaseFailureMessage(@NotNull @TempDir final Path directory) throws IOException {
        FacadeFixtures.write(directory, Map.of("src/a.calc", "n 1\n"));
        final CompilerDriver driver = CompilerDriver.builder(FacadeFixtures.IDENTITY)
                .sources(InputScanner.extensions(".calc"))
                .compiler(_ -> UnitResult.none(), null)
                .keyMaterial((_, _) -> {
                    throw new IllegalStateException(MARKER);
                })
                .build();

        final FacadeFixtures.Run run = FacadeFixtures.invoke(driver, directory, "src");
        final DiagnosticSummary summary = summary(run.result());

        assertAll(
                () -> assertThat(run.result().exitCode()).isEqualTo(ExitCode.INTERNAL_ERROR),
                () -> assertThat(ids(run.result())).contains("AN0852"),
                () -> assertThat(summary.internal("AN0852"))
                        .contains("key material")
                        .contains("java.lang.IllegalStateException")
                        .doesNotContain(MARKER),
                () -> assertThat(summary.all()).doesNotContain(MARKER),
                () -> assertThat(run.stderr())
                        .contains("internal compiler error during key material")
                        .contains("java.lang.IllegalStateException")
                        .doesNotContain(MARKER),
                () -> assertThat(run.stdout()).doesNotContain(MARKER));
    }

    @Test
    @DisplayName("a compiler failure names the unit and the exception class but not the exception's message")
    void omitsCompilerFailureMessage(@NotNull @TempDir final Path directory) throws IOException {
        FacadeFixtures.write(directory, Map.of("src/a.calc", "n 1\n"));
        final CompilerDriver driver = FacadeFixtures.driver(_ -> {
            throw new IllegalStateException(MARKER);
        });

        final FacadeFixtures.Run run = FacadeFixtures.invoke(driver, directory, "-o", "out", "src");
        final DiagnosticSummary summary = summary(run.result());

        assertAll(
                () -> assertThat(run.result().exitCode()).isEqualTo(ExitCode.INTERNAL_ERROR),
                () -> assertThat(ids(run.result())).containsSequence("AN1113", "AN0850"),
                () -> assertThat(summary.internal("AN0850"))
                        .contains("a.calc")
                        .contains("java.lang.IllegalStateException")
                        .doesNotContain(MARKER),
                () -> assertThat(summary.internal("AN1113"))
                        .contains("java.lang.IllegalStateException")
                        .doesNotContain(MARKER),
                () -> assertThat(summary.all()).doesNotContain(MARKER),
                () -> assertThat(run.stderr()).contains("java.lang.IllegalStateException").doesNotContain(MARKER),
                () -> assertThat(run.stdout()).doesNotContain(MARKER));
    }

    @Test
    @DisplayName("unwritable ICE directory does not hide the internal error")
    void handlesIceReportFailure(@NotNull @TempDir final Path directory) throws IOException {
        FacadeFixtures.write(directory, Map.of("src/a.calc", "throw npe\n"));
        final Path reportPath = directory.resolve("not-a-directory");
        Files.writeString(reportPath, "file");
        final StringBuilder stderr = new StringBuilder();
        final DriverInvocation invocation = DriverInvocation.builder(List.of("-o", "out", "src"))
                .workingDirectory(directory)
                .iceReportDirectory(reportPath)
                .environment(Map.of())
                .stdout(new StringBuilder())
                .stderr(stderr)
                .build();

        final DriverResult result = FacadeFixtures.driver().run(invocation);

        assertAll(
                () -> assertThat(result.exitCode()).isEqualTo(ExitCode.INTERNAL_ERROR),
                () -> assertThat(result.iceReport()).isNull(),
                () -> assertThat(stderr).contains("an internal error report could not be written"));
    }

    @Test
    @DisplayName("synthetic heap exhaustion becomes an environment failure")
    void containsHeapExhaustion(@NotNull @TempDir final Path directory) throws IOException {
        FacadeFixtures.write(directory, Map.of("src/a.calc", "throw oom\n"));

        final FacadeFixtures.Run run = FacadeFixtures.invoke(
                FacadeFixtures.driver(), directory, "-o", "out", "src");

        assertAll(
                () -> assertThat(run.result().exitCode()).isEqualTo(ExitCode.ENVIRONMENT),
                () -> assertThat(ids(run.result())).contains("AN0861"));
    }

    @Test
    @DisplayName("real worker stack exhaustion becomes an environment failure")
    void containsStackExhaustion(@NotNull @TempDir final Path directory) throws IOException {
        FacadeFixtures.write(directory, Map.of("src/a.calc", "n 1\n"));
        final CompilerDriver driver = CompilerDriver.builder(FacadeFixtures.IDENTITY)
                .sources(InputScanner.extensions(".calc"))
                .<Void>compiler(_ -> recurse(), null)
                .compileThreadStackSize(1_048_576L)
                .build();

        final FacadeFixtures.Run run = FacadeFixtures.invoke(driver, directory, "-o", "out", "src");

        assertAll(
                () -> assertThat(run.result().exitCode()).isEqualTo(ExitCode.ENVIRONMENT),
                () -> assertThat(ids(run.result())).containsExactly("AN0862"));
    }

    @Test
    @DisplayName("output setup failures retain the plan that was already computed")
    void retainsPlannedReportAfterOutputFailure(@NotNull @TempDir final Path directory) throws IOException {
        FacadeFixtures.write(directory, Map.of("src/a.calc", "n 1\n"));
        final CompilerDriver driver = CompilerDriver.builder(FacadeFixtures.IDENTITY)
                .sources(InputScanner.extensions(".calc"))
                .compiler(_ -> UnitResult.none(), null)
                .output((_, _) -> {
                    throw new IllegalStateException("output failed");
                })
                .build();

        final FacadeFixtures.Run run = FacadeFixtures.invoke(driver, directory, "src");

        assertAll(
                () -> assertThat(run.result().exitCode()).isEqualTo(ExitCode.INTERNAL_ERROR),
                () -> assertThat(run.result().report().plan().jobs()).hasSize(2),
                () -> assertThat(run.result().report().units()).isEmpty());
    }

    @Test
    @DisplayName("fatal errors flush diagnostics already delivered to an owned file")
    void flushesDiagnosticFileBeforeRethrowingFatalError(@NotNull @TempDir final Path directory) throws IOException {
        FacadeFixtures.write(directory, Map.of("src/a.calc", "n 1\n"));
        final CompilerDriver driver = CompilerDriver.builder(FacadeFixtures.IDENTITY)
                .sources(InputScanner.extensions(".calc"))
                .compiler(_ -> UnitResult.none(), null)
                .cache((_, _) -> {
                    throw new IOException("cache failed");
                })
                .output((_, _) -> {
                    throw new InternalError("fatal");
                })
                .build();
        final Path diagnostics = directory.resolve("diagnostics.txt");
        final DriverInvocation invocation = DriverInvocation.builder(List.of(
                        "--diagnostics-output", "diagnostics.txt", "src"))
                .workingDirectory(directory)
                .iceReportDirectory(directory.resolve("ice"))
                .environment(Map.of())
                .stdout(new StringBuilder())
                .stderr(new StringBuilder())
                .build();

        final Throwable failure = catchThrowable(() -> driver.run(invocation));

        assertAll(
                () -> assertThat(failure).isInstanceOf(InternalError.class).hasMessage("fatal"),
                () -> assertThat(diagnostics).isRegularFile(),
                () -> assertThat(Files.readString(diagnostics)).contains("AN0853"));
    }

    @Test
    @DisplayName("fatal virtual-machine errors close cache and target before escaping")
    void rethrowsFatalErrorAfterCleanup(@NotNull @TempDir final Path directory) throws IOException {
        FacadeFixtures.write(directory, Map.of("src/a.calc", "throw internal\n"));
        final AtomicBoolean cacheClosed = new AtomicBoolean();
        final AtomicBoolean targetClosed = new AtomicBoolean();
        final BuildCache delegateCache = BuildCache.inMemory(0L);
        final OutputTarget delegateTarget = OutputTarget.memory();
        final CompilerDriver driver = CompilerDriver.builder(FacadeFixtures.IDENTITY)
                .sources(InputScanner.extensions(".calc"))
                .compiler(context -> {
                    throw new InternalError("synthetic");
                }, null)
                .cache((_, _) -> new TrackingCache(delegateCache, cacheClosed))
                .output((_, _) -> new TrackingTarget(delegateTarget, targetClosed))
                .build();
        final DriverInvocation invocation = DriverInvocation.builder(List.of("src"))
                .workingDirectory(directory)
                .iceReportDirectory(directory.resolve("ice"))
                .environment(Map.of())
                .stdout(new StringBuilder())
                .stderr(new StringBuilder())
                .build();

        final Throwable failure = catchThrowable(() -> driver.run(invocation));

        assertAll(
                () -> assertThat(failure).isInstanceOf(InternalError.class).hasMessage("synthetic"),
                () -> assertThat(cacheClosed).isTrue(),
                () -> assertThat(targetClosed).isTrue(),
                () -> assertThat(directory.resolve("ice")).isDirectory(),
                () -> assertThat(iceReports(directory.resolve("ice"))).hasSize(1),
                () -> assertThat(Files.readString(iceReports(directory.resolve("ice")).getFirst()))
                        .contains("subject: driver:execution\n"));
    }

    /**
     * Lists the fatal-error reports written under one invocation directory.
     *
     * @param directory report directory
     * @return report files in deterministic file-system order
     * @throws IOException if the directory cannot be listed
     */
    @NotNull
    private static List<Path> iceReports(@NotNull final Path directory) throws IOException {
        try (var files = Files.list(directory)) {
            return files.filter(path -> path.getFileName().toString().startsWith("calc-ice-"))
                    .sorted()
                    .toList();
        }
    }

    /**
     * Exhausts the configured compile worker stack without constructing an error directly.
     *
     * @return never returns
     */
    @NotNull
    @SuppressWarnings("InfiniteRecursion")
    private static UnitResult<Void> recurse() {
        return recurse();
    }

    /**
     * Collects the plain text of a result's diagnostics, notes included.
     *
     * @param result finished driver result
     * @return text summary of every diagnostic
     * @since 0.2.0
     */
    @NotNull
    private static DiagnosticSummary summary(@NotNull final DriverResult result) {
        final StringBuilder all = new StringBuilder();
        final Map<String, String> byCode = new LinkedHashMap<>();
        for (final Diagnostic diagnostic : result.diagnostics()) {
            final StringBuilder text = new StringBuilder(diagnostic.message().toPlainString());
            for (final Note note : diagnostic.notes()) {
                text.append('\n').append(note.message().toPlainString());
            }
            byCode.merge(diagnostic.code().id(), text.toString(), (left, right) -> left + '\n' + right);
            all.append(text).append('\n');
        }
        return new DiagnosticSummary(all.toString(), Map.copyOf(byCode));
    }

    /**
     * Returns diagnostic ids in result order.
     *
     * @param result driver result
     * @return diagnostic ids
     */
    @NotNull
    private static List<String> ids(@NotNull final DriverResult result) {
        return result.diagnostics().stream()
                .map(diagnostic -> diagnostic.code() == null ? "" : diagnostic.code().id())
                .toList();
    }

    /**
     * Build-cache decorator that records close.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TrackingCache implements BuildCache {

        /**
         * Delegated cache.
         */
        @NotNull
        private final BuildCache delegate;

        /**
         * Close observation.
         */
        @NotNull
        private final AtomicBoolean closed;

        /**
         * Creates one decorator.
         *
         * @param delegate delegated cache
         * @param closed close observation
         */
        private TrackingCache(@NotNull final BuildCache delegate, @NotNull final AtomicBoolean closed) {
            this.delegate = delegate;
            this.closed = closed;
        }

        /**
         * Delegates one cache lookup.
         *
         * @param key action key
         * @return delegated lookup
         */
        @NotNull
        @Override
        public Lookup get(@NotNull final de.splatgames.aether.nodes.driver.cache.ActionKey key) {
            return this.delegate.get(key);
        }

        /**
         * Delegates one blob lookup.
         *
         * @param digest content digest
         * @return delegated bytes, or {@code null}
         */
        @Override
        public byte @Nullable [] blob(@NotNull final de.splatgames.aether.nodes.driver.cache.Digest digest) {
            return this.delegate.blob(digest);
        }

        /**
         * Delegates one cache write.
         *
         * @param key action key
         * @param write cache write
         * @throws IOException if the delegate fails
         */
        @Override
        public void put(@NotNull final de.splatgames.aether.nodes.driver.cache.ActionKey key,
                @NotNull final de.splatgames.aether.nodes.driver.cache.CacheWrite write) throws IOException {
            this.delegate.put(key, write);
        }

        /**
         * Returns delegated statistics.
         *
         * @return cache statistics
         */
        @NotNull
        @Override
        public de.splatgames.aether.nodes.driver.cache.CacheStats stats() {
            return this.delegate.stats();
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void close() {
            this.delegate.close();
            this.closed.set(true);
        }
    }

    /**
     * Output-target decorator that records close.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TrackingTarget implements OutputTarget {

        /**
         * Delegated target.
         */
        @NotNull
        private final OutputTarget delegate;

        /**
         * Close observation.
         */
        @NotNull
        private final AtomicBoolean closed;

        /**
         * Creates one decorator.
         *
         * @param delegate delegated target
         * @param closed close observation
         */
        private TrackingTarget(@NotNull final OutputTarget delegate, @NotNull final AtomicBoolean closed) {
            this.delegate = delegate;
            this.closed = closed;
        }

        /**
         * Begins a delegated transaction.
         *
         * @param jobId build job id
         * @return delegated transaction
         */
        @NotNull
        @Override
        public Transaction begin(@NotNull final String jobId) {
            return this.delegate.begin(jobId);
        }

        /**
         * Finishes the delegated target.
         *
         * @return delegated cleanup report
         */
        @NotNull
        @Override
        public CleanupReport finish() {
            return this.delegate.finish();
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void close() {
            this.delegate.close();
            this.closed.set(true);
        }
    }

    /**
     * Plain text of a result's diagnostics.
     *
     * @param all text of every diagnostic and note
     * @param byCode text of the diagnostics of each code
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record DiagnosticSummary(@NotNull String all, @NotNull Map<String, String> byCode) {

        /**
         * Returns the text of the diagnostics with one code.
         *
         * @param code diagnostic code id
         * @return text of that code's diagnostics, empty when there is none
         */
        @NotNull
        String internal(@NotNull final String code) {
            return this.byCode.getOrDefault(code, "");
        }
    }
}
