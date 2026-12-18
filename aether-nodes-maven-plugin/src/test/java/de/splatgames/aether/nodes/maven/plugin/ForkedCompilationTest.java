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

package de.splatgames.aether.nodes.maven.plugin;

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.driver.ExitCode;
import de.splatgames.aether.nodes.process.isolation.limit.BudgetKind;
import de.splatgames.aether.nodes.process.isolation.worker.ClassPath;
import de.splatgames.aether.nodes.process.isolation.limit.HardLimit;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationLimits;
import de.splatgames.aether.nodes.process.isolation.IsolationResult;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerFailure;
import org.apache.maven.plugin.MojoExecutionException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Verifies plugin-realm conversion, worker limits, and isolation-result mapping.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class ForkedCompilationTest {

    /**
     * Empty guest diagnostics for completed-result fixtures.
     */
    private static final DiagnosticList NO_DIAGNOSTICS = DiagnosticList.of(List.of());

    @Test
    @DisplayName("class path entries preserve plugin realm order and decode spaces")
    void derivesClassPathInRealmOrder(@TempDir @NotNull final Path directory) throws Exception {
        final Path first = directory.resolve("first");
        final Path second = directory.resolve("with space");
        try (URLClassLoader realm = new URLClassLoader(
                new URL[] {first.toUri().toURL(), second.toUri().toURL()},
                null)) {
            final ClassPath classPath = ForkedCompilation.classPath(realm);

            assertThat(classPath.entries()).containsExactly(first, second);
        }
    }

    @Test
    @DisplayName("a loader without URLs fails with AN0878")
    void rejectsNonUrlClassLoader() {
        final ClassLoader loader = ClassLoader.getSystemClassLoader();

        assertThatThrownBy(() -> ForkedCompilation.classPath(loader))
                .isInstanceOf(MojoExecutionException.class)
                .hasMessage("error[AN0878]: forked compilation failed: the plugin class loader "
                        + loader.getClass().getName() + " does not expose its class path");
    }

    @Test
    @DisplayName("a non-file plugin realm URL fails with AN0878")
    void rejectsNonFileUrl() throws Exception {
        final URL nonFile = URI.create("jar:file:/x.jar!/").toURL();
        try (URLClassLoader realm = new URLClassLoader(new URL[] {nonFile}, null)) {
            assertThatThrownBy(() -> ForkedCompilation.classPath(realm))
                    .isInstanceOf(MojoExecutionException.class)
                    .hasMessage("error[AN0878]: forked compilation failed: the plugin class path entry " + nonFile
                            + " is not a local file");
        }
    }

    @Test
    @DisplayName("on POSIX a class path entry containing the path separator fails with AN0878")
    void rejectsPathSeparatorEntry(@TempDir @NotNull final Path directory) throws Exception {
        assumeTrue(File.pathSeparatorChar == ':', "the fixture uses the POSIX path separator");
        final Path invalid = directory.resolve("bad:name");
        try (URLClassLoader realm = new URLClassLoader(new URL[] {invalid.toUri().toURL()}, null)) {
            assertThatThrownBy(() -> ForkedCompilation.classPath(realm))
                    .isInstanceOf(MojoExecutionException.class)
                    .hasMessageStartingWith(
                            "error[AN0878]: forked compilation failed: the plugin class path cannot be used: ");
        }
    }

    @Test
    @DisplayName("unusable local-file URLs report their entry-specific conversion failure")
    void rejectsUnusableFileUrls() throws Exception {
        final URL authority = new URL("file://host/share/a.jar");
        final URL invalidPath = new URL("file:/a b/c.jar");

        try (URLClassLoader authorityRealm = new URLClassLoader(new URL[] {authority}, null);
                URLClassLoader invalidPathRealm = new URLClassLoader(new URL[] {invalidPath}, null)) {
            assertAll(
                    () -> {
                        if (File.pathSeparatorChar == ';') {
                            // Windows reads a host in a file URL as a network share.
                            assertThat(ForkedCompilation.classPath(authorityRealm).toString())
                                    .contains("\\\\host\\share\\a.jar");
                            return;
                        }
                        assertThatThrownBy(() -> ForkedCompilation.classPath(authorityRealm))
                                .isInstanceOf(MojoExecutionException.class)
                                .hasMessage("error[AN0878]: forked compilation failed: the plugin class path entry "
                                        + "file://host/share/a.jar cannot be used: URI has an authority component");
                    },
                    () -> assertThatThrownBy(() -> ForkedCompilation.classPath(invalidPathRealm))
                            .isInstanceOf(MojoExecutionException.class)
                            .hasMessage("error[AN0878]: forked compilation failed: the plugin class path entry "
                                    + "file:/a b/c.jar cannot be used: Illegal character in path at index 7: "
                                    + "file:/a b/c.jar"));
        }
    }

    @Test
    @DisplayName("tool-worker limits set every compiler-specific value and retain the remaining defaults")
    void setsEveryLimit() {
        final long heap = 536_870_912L;
        final IsolationLimits actual = ForkedCompilation.limits(heap);
        final IsolationLimits expected = IsolationLimits.defaults()
                .withHeapBytes(heap)
                .withDirectMemoryBytes(heap)
                .withMetaspaceBytes(1_073_741_824L)
                .withCodeCacheBytes(251_658_240L)
                .withProcessors(Math.clamp(Runtime.getRuntime().availableProcessors(), 1, 1_024))
                .withMaxFrameBytes(67_108_864)
                .withStartTimeout(Duration.ofSeconds(60))
                .withWallTime(Duration.ofHours(24));

        assertAll(
                () -> assertThat(actual).isEqualTo(expected),
                () -> assertThat(actual.heapBytes()).isEqualTo(536_870_912L),
                () -> assertThat(actual.directMemoryBytes()).isEqualTo(536_870_912L),
                () -> assertThat(actual.metaspaceBytes()).isEqualTo(1_073_741_824L),
                () -> assertThat(actual.codeCacheBytes()).isEqualTo(251_658_240L),
                () -> assertThat(actual.maxFrameBytes()).isEqualTo(67_108_864),
                () -> assertThat(actual.startTimeout()).isEqualTo(Duration.ofSeconds(60)),
                () -> assertThat(actual.wallTime()).isEqualTo(Duration.ofHours(24)),
                () -> assertThat(actual.processors())
                        .isEqualTo(Math.clamp(Runtime.getRuntime().availableProcessors(), 1, 1_024)));
    }

    @Test
    @DisplayName("completed output is logged in stream order and the exit code is mapped")
    void logsCompletedOutputAndMapsExit() throws Exception {
        final TestProviders.RecordingLog log = new TestProviders.RecordingLog();
        final ForkedDriverResponse response = new ForkedDriverResponse(
                1,
                1,
                2,
                1,
                0,
                null,
                "out line\n",
                "a:1:1: error: bad\nb:1:1: warning: careful\n",
                0L);

        final CompileOutcome outcome = ForkedCompilation.outcome(
                log,
                new IsolationResult.Completed<>(response, NO_DIAGNOSTICS),
                "512m");

        assertAll(
                () -> assertThat(log.entries()).containsExactly(
                        "INFO|out line",
                        "ERROR|a:1:1: error: bad",
                        "WARN|b:1:1: warning: careful"),
                () -> assertThat(outcome.exitCode()).isEqualTo(ExitCode.COMPILATION_FAILED),
                () -> assertThat(outcome.errors()).isEqualTo(1),
                () -> assertThat(outcome.units()).isEqualTo(2),
                () -> assertThat(outcome.compiled()).isEqualTo(1),
                () -> assertThat(outcome.cached()).isZero());
    }

    @Test
    @DisplayName("completed output warns with the exact dropped-character count")
    void warnsAboutDroppedOutput() throws Exception {
        final TestProviders.RecordingLog log = new TestProviders.RecordingLog();
        final ForkedDriverResponse response = new ForkedDriverResponse(0, 0, 0, 0, 0, null, "", "", 5L);

        ForkedCompilation.outcome(
                log,
                new IsolationResult.Completed<>(response, NO_DIAGNOSTICS),
                "512m");

        assertThat(log.entries()).containsExactly(
                "WARN|the forked compiler wrote more output than the plugin keeps; 5 characters were dropped");
    }

    @Test
    @DisplayName("completed internal errors retain the worker's report path")
    void mapsInternalErrorReportPath() throws Exception {
        final ForkedDriverResponse response = new ForkedDriverResponse(
                4,
                1,
                1,
                1,
                0,
                "/reports/px-ice.txt",
                "",
                "",
                0L);

        final CompileOutcome outcome = ForkedCompilation.outcome(
                new TestProviders.RecordingLog(),
                new IsolationResult.Completed<>(response, NO_DIAGNOSTICS),
                "512m");

        assertAll(
                () -> assertThat(outcome.exitCode()).isEqualTo(ExitCode.INTERNAL_ERROR),
                () -> assertThat(outcome.iceReport()).isEqualTo(Path.of("/reports/px-ice.txt")));
    }

    @Test
    @DisplayName("an unknown driver exit code fails with AN0878")
    void rejectsUnknownExitCode() {
        final ForkedDriverResponse response = new ForkedDriverResponse(7, 0, 0, 0, 0, null, "", "", 0L);

        assertThatThrownBy(() -> ForkedCompilation.outcome(
                new TestProviders.RecordingLog(),
                new IsolationResult.Completed<>(response, NO_DIAGNOSTICS),
                "512m"))
                .isInstanceOf(MojoExecutionException.class)
                .hasMessage("error[AN0878]: forked compilation failed: the worker returned the unknown exit code 7");
    }

    @Test
    @DisplayName("worker cancellation maps to the ordinary driver cancellation status")
    void mapsCancellationToExit130() throws Exception {
        final CompileOutcome outcome = ForkedCompilation.outcome(
                new TestProviders.RecordingLog(),
                new IsolationResult.Cancelled<>(),
                "512m");

        assertThat(outcome).isEqualTo(new CompileOutcome(ExitCode.CANCELLED, 0, null, 0, 0, 0));
    }

    @Test
    @DisplayName("heap exhaustion names the configured fork heap and corrective parameter")
    void mapsHeapLimit() {
        assertThatThrownBy(() -> ForkedCompilation.outcome(
                new TestProviders.RecordingLog(),
                new IsolationResult.LimitExceeded<>(HardLimit.HEAP, "Java heap space"),
                "64m"))
                .isInstanceOf(MojoExecutionException.class)
                .hasMessage("error[AN0878]: forked compilation failed: the compiler exceeded the fork heap of 64m; "
                        + "raise the forkHeap parameter");
    }

    @Test
    @DisplayName("the fixed wall-time limit is reported literally")
    void mapsWallTimeLimit() {
        assertThatThrownBy(() -> ForkedCompilation.outcome(
                new TestProviders.RecordingLog(),
                new IsolationResult.LimitExceeded<>(HardLimit.WALL_TIME, ""),
                "512m"))
                .isInstanceOf(MojoExecutionException.class)
                .hasMessage("error[AN0878]: forked compilation failed: the compiler did not finish within 24 hours");
    }

    @Test
    @DisplayName("other hard limits retain isolation diagnostics and non-blank detail")
    void mapsOtherLimit() {
        assertThatThrownBy(() -> ForkedCompilation.outcome(
                new TestProviders.RecordingLog(),
                new IsolationResult.LimitExceeded<>(HardLimit.METASPACE, "classes"),
                "512m"))
                .isInstanceOf(MojoExecutionException.class)
                .hasMessage("error[AN0878]: forked compilation failed: isolated evaluation exceeded its "
                        + "metaspace limit (classes)");
    }

    @Test
    @DisplayName("a blank non-wall-time limit detail has no empty suffix")
    void mapsOtherLimitWithoutBlankDetailSuffix() {
        assertThatThrownBy(() -> ForkedCompilation.outcome(
                new TestProviders.RecordingLog(),
                new IsolationResult.LimitExceeded<>(HardLimit.FRAME_SIZE, ""),
                "512m"))
                .isInstanceOf(MojoExecutionException.class)
                .hasMessage("error[AN0878]: forked compilation failed: isolated evaluation exceeded its "
                        + "message size limit");
    }

    @Test
    @DisplayName("worker failure logs non-empty stderr lines and reports the isolation failure")
    void mapsWorkerFailureAndLogsStderr() {
        final TestProviders.RecordingLog log = new TestProviders.RecordingLog();

        assertThatThrownBy(() -> ForkedCompilation.outcome(
                log,
                new IsolationResult.WorkerFailed<>(WorkerFailure.CRASHED, "exit 134", "line one\n\nline two\r\n"),
                "512m"))
                .isInstanceOf(MojoExecutionException.class)
                .hasMessage("error[AN0878]: forked compilation failed: worker process crashed: exit 134");
        assertThat(log.entries()).containsExactly(
                "ERROR|forked compiler: line one",
                "ERROR|forked compiler: line two");
    }

    @Test
    @DisplayName("worker failure logs lone carriage-return and final unterminated stderr lines")
    void logsLoneCarriageReturnAndUnterminatedWorkerStderr() {
        final TestProviders.RecordingLog log = new TestProviders.RecordingLog();

        assertThatThrownBy(() -> ForkedCompilation.outcome(
                log,
                new IsolationResult.WorkerFailed<>(WorkerFailure.CRASHED, "exit 134", "a\rb\r\n\r\nc"),
                "512m"))
                .isInstanceOf(MojoExecutionException.class)
                .hasMessage("error[AN0878]: forked compilation failed: worker process crashed: exit 134");

        assertThat(log.entries()).containsExactly(
                "ERROR|forked compiler: a",
                "ERROR|forked compiler: b",
                "ERROR|forked compiler: c");
    }

    @Test
    @DisplayName("guest and budget outcomes become explicit AN0878 failures")
    void mapsGuestAndBudgetOutcomes() {
        assertAll(
                () -> assertThatThrownBy(() -> ForkedCompilation.outcome(
                        new TestProviders.RecordingLog(),
                        new IsolationResult.GuestFailure<>(NO_DIAGNOSTICS),
                        "512m"))
                        .isInstanceOf(MojoExecutionException.class)
                        .hasMessage("error[AN0878]: forked compilation failed: the worker reported a guest failure"),
                () -> assertThatThrownBy(() -> ForkedCompilation.outcome(
                        new TestProviders.RecordingLog(),
                        new IsolationResult.BudgetExceeded<>(BudgetKind.ALLOCATION, NO_DIAGNOSTICS),
                        "512m"))
                        .isInstanceOf(MojoExecutionException.class)
                        .hasMessage("error[AN0878]: forked compilation failed: the worker exhausted its allocation "
                                + "budget"));
    }

    @Test
    @DisplayName("a realm without worker classes fails preflight without launching a JVM")
    void reportsMissingWorkerClassWithoutLaunching(@TempDir @NotNull final Path directory) throws Exception {
        final TestProviders.RecordingLog log = new TestProviders.RecordingLog();
        final ForkedDriverRequest request = new ForkedDriverRequest(
                "calc",
                TestProviders.Calc.class.getName(),
                List.of("--version"),
                directory.toString(),
                directory.resolve("ice").toString(),
                Map.of());

        try (URLClassLoader realm = TestProviders.realm(directory.resolve("realm"), TestProviders.Calc.class)) {
            assertThatThrownBy(() -> ForkedCompilation.run(log, realm, request, "64m", 67_108_864L))
                    .isInstanceOf(MojoExecutionException.class)
                    .hasMessage("error[AN0878]: forked compilation failed: class "
                            + "`de.splatgames.aether.nodes.process.isolation.worker.WorkerMain` "
                            + "cannot be loaded from the "
                            + "worker class path");
        }
    }
}
