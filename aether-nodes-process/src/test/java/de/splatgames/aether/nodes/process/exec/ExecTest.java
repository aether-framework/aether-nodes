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

package de.splatgames.aether.nodes.process.exec;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.process.internal.OsFamily;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Verifies synchronous execution, launch validation, capture, limits, environment, and input policies.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class ExecTest {

    /**
     * Seconds a nested child JVM gets to start, exercise execution and exit before being treated as hung.
     */
    private static final long CHILD_JVM_SECONDS = 20L;

    /**
     * Per-class process and worker baseline.
     */
    @NotNull
    private static ThreadLeaks leaks = ThreadLeaks.capture();

    /**
     * Records the baseline after test discovery has initialized the class.
     */
    @BeforeAll
    static void captureLeakBaseline() {
        leaks = ThreadLeaks.capture();
    }

    /**
     * Checks bounded asynchronous cleanup after the final process scenario.
     */
    @AfterAll
    static void assertNoLeaks() {
        leaks.assertRestored(Duration.ofSeconds(60));
    }

    @Test
    @DisplayName("default capture drains one mebibyte from each output stream without truncation")
    void capturesBothStreamsWithoutDeadlock() {
        final ExecResult result = Exec.run(FakeTools.command("out:1048576", "err:1048576"));
        assertAll(
                () -> assertThat(result.outcome()).isEqualTo(new ExecOutcome.Exited(0)),
                () -> assertThat(result.stdout().totalBytes()).isEqualTo(1_048_576L),
                () -> assertThat(result.stderr().totalBytes()).isEqualTo(1_048_576L),
                () -> assertThat(result.stdout().head()).hasSize(1_048_576),
                () -> assertThat(result.stdout().tail()).isEmpty(),
                () -> assertThat(result.stdout().truncated()).isFalse(),
                () -> assertThat(result.stderr().head()).hasSize(1_048_576),
                () -> assertThat(result.stderr().tail()).isEmpty(),
                () -> assertThat(result.stderr().truncated()).isFalse());
    }

    @Test
    @DisplayName("runs complete when every common-pool worker waits for an external process")
    void runsFromSaturatedCommonPool() throws IOException, InterruptedException {
        final Process runner = new ProcessBuilder(
                javaExecutable().toString(),
                "-Djava.util.concurrent.ForkJoinPool.common.parallelism=2",
                "-cp",
                System.getProperty("java.class.path"),
                CommonPoolExecRunner.class.getName())
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .start();
        try {
            assertThat(runner.waitFor(CHILD_JVM_SECONDS, TimeUnit.SECONDS))
                    .as("saturated common-pool runner completes within %s seconds", CHILD_JVM_SECONDS)
                    .isTrue();
            assertThat(runner.exitValue()).isZero();
        } finally {
            if (runner.isAlive()) {
                runner.destroyForcibly();
                assertThat(runner.waitFor(60L, TimeUnit.SECONDS))
                        .as("destroyed common-pool runner exits")
                        .isTrue();
            }
        }
    }

    @Test
    @DisplayName("head and tail capture retains exact non-overlapping pattern ranges")
    void capturesBoundedHeadAndTail() {
        final CapturePolicy capture = new CapturePolicy(1_000, 500);
        final ExecLimits limits = FakeTools.fastLimits().withCapture(capture);
        final ExecResult result = Exec.run(
                FakeTools.command("out:1048576"), limits, Cancellation.NONE);
        assertAll(
                () -> assertThat(result.outcome()).isEqualTo(new ExecOutcome.Exited(0)),
                () -> assertThat(result.stdout().head()).containsExactly(pattern(1_000, 0L, 'a')),
                () -> assertThat(result.stdout().tail())
                        .containsExactly(pattern(500, 1_048_576L - 500L, 'a')),
                () -> assertThat(result.stdout().truncated()).isTrue(),
                () -> assertThat(result.stdout().utf8()).contains("[1047076 bytes omitted]"));
    }

    @Test
    @DisplayName("empty, UTF-8, and broken-pipe stdin policies all settle")
    void appliesStdinPolicies() {
        final ExecLimits limits = FakeTools.fastLimits();
        final ExecResult empty = Exec.run(
                FakeTools.command("stdin-to-out"), limits, Cancellation.NONE);
        final ExecResult text = Exec.run(
                FakeTools.command("stdin-to-out").withStdin(Stdin.utf8("héllo\n")),
                limits,
                Cancellation.NONE);
        final ExecResult brokenPipe = Exec.run(
                FakeTools.command("exit:0").withStdin(Stdin.of(new byte[200_000])),
                limits,
                Cancellation.NONE);
        assertAll(
                () -> assertThat(empty.outcome()).isEqualTo(new ExecOutcome.Exited(0)),
                () -> assertThat(empty.stdout().totalBytes()).isZero(),
                () -> assertThat(text.stdout().head()).containsExactly(
                        0x68, 0xc3, 0xa9, 0x6c, 0x6c, 0x6f, 0x0a),
                () -> assertThat(brokenPipe.outcome()).isEqualTo(new ExecOutcome.Exited(0)));
    }

    @Test
    @DisplayName("timeout preserves its cause through TERM grace and forcible termination")
    void timesOutTermIgnoringChild() {
        final ExecLimits limits = FakeTools.fastLimits()
                .withTimeout(Duration.ofMillis(300))
                .withKillGrace(Duration.ofMillis(200));
        final long started = System.nanoTime();
        final ExecResult result = Exec.run(
                FakeTools.command("ignore-term", "sleep:60000"), limits, Cancellation.NONE);
        final Duration wallTime = Duration.ofNanos(System.nanoTime() - started);
        final Duration minimum = OsFamily.current().isWindows()
                ? Duration.ofMillis(300)
                : Duration.ofMillis(500);
        assertAll(
                () -> assertThat(result.outcome())
                        .isEqualTo(new ExecOutcome.TimedOut(Duration.ofMillis(300), 0)),
                () -> assertThat(wallTime).isGreaterThanOrEqualTo(minimum));
    }

    @Test
    @DisplayName("cooperative POSIX cancellation captures output emitted by a shutdown hook")
    void capturesOutputWhileCancelling(@TempDir @NotNull final Path temporary) {
        assumeTrue(!OsFamily.current().isWindows(), "cooperative termination is required");
        final Path ready = temporary.resolve("ready.pid");
        final Command command = FakeTools.command(
                "ignore-term", "term-message:bye", "pid-file:" + ready, "sleep:60000");
        try (CancellationSource source = CancellationSource.create();
             RunningProcess process = Exec.start(command, FakeTools.fastLimits(), Streams.capture())) {
            FakeTools.awaitPidFile(ready, Duration.ofSeconds(60));
            final boolean changed = source.cancel();
            final ExecResult result = process.await(source.token());
            assertAll(
                    () -> assertThat(changed).isTrue(),
                    () -> assertThat(result.outcome()).isEqualTo(new ExecOutcome.Cancelled(0)),
                    () -> assertThat(result.stdout().utf8()).endsWith("bye\n"));
        }
    }

    @Test
    @Tag("linux")
    @DisplayName("external Linux SIGKILL remains an exit result with signal guess nine")
    void reportsExternalKill(@TempDir @NotNull final Path temporary) {
        assumeTrue(OsFamily.current() == OsFamily.LINUX, "Linux exit status semantics are required");
        final Path pidFile = temporary.resolve("child.pid");
        try (RunningProcess process = Exec.start(
                FakeTools.command("pid-file:" + pidFile, "sleep:60000"),
                FakeTools.fastLimits(),
                Streams.capture())) {
            final long pid = FakeTools.awaitPidFile(pidFile, Duration.ofSeconds(60));
            final boolean signalled = ProcessHandle.of(pid).orElseThrow().destroyForcibly();
            final ExecResult result = process.await(Cancellation.NONE);
            assertAll(
                    () -> assertThat(signalled).isTrue(),
                    () -> assertThat(result.outcome()).isEqualTo(new ExecOutcome.Exited(137)),
                    () -> assertThat(result.signalGuess()).hasValue(9),
                    () -> assertThat(result.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                            .containsExactly("AN0784"));
        }
    }

    @Test
    @DisplayName("explicit resolution ignores the child PATH and preserves candidate ordering")
    void usesExplicitResolutionPath(@TempDir @NotNull final Path temporary) throws IOException {
        assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"),
                "POSIX scripts and execute permissions are required");
        final Path first = Files.createDirectory(temporary.resolve("first"));
        final Path second = Files.createDirectory(temporary.resolve("second"));
        executableScript(first.resolve("faketool-probe"), "first");
        executableScript(second.resolve("faketool-probe"), "second");
        final ProcessEnvironment environment = ProcessEnvironment.minimal().with("PATH", "/nonexistent");
        final Command found = Command.of("faketool-probe")
                .withEnvironment(environment)
                .withSearchPath(List.of(first, second));
        final ExecResult result = Exec.run(found, FakeTools.fastLimits(), Cancellation.NONE);
        final Path empty = Files.createDirectory(temporary.resolve("empty"));
        final ExecResult missing = Exec.run(
                found.withSearchPath(List.of(empty)), FakeTools.fastLimits(), Cancellation.NONE);
        assertAll(
                () -> assertThat(result.stdout().utf8()).isEqualTo("first\n"),
                () -> assertThat(missing.outcome()).isEqualTo(new ExecOutcome.FailedToStart(
                        StartFailure.PROGRAM_NOT_FOUND, "program not found in 1 locations")),
                () -> assertThat(missing.candidates()).containsExactly(empty.resolve("faketool-probe")));
    }

    @Test
    @DisplayName("preflight distinguishes missing, non-executable, directory, working-directory, and stdin failures")
    void classifiesPreflightFailures(@TempDir @NotNull final Path temporary) throws IOException {
        final Path empty = Files.createDirectory(temporary.resolve("empty"));
        final Path nonExecutable = Files.writeString(temporary.resolve("plain-file"), "data");
        final Path missingDirectory = temporary.resolve("missing-directory");
        final Path missingInput = temporary.resolve("missing-input");
        final ExecResult missing = Exec.run(
                Command.of("not-present").withSearchPath(List.of(empty)),
                FakeTools.fastLimits(),
                Cancellation.NONE);
        final ExecResult denied = Exec.run(
                Command.of(nonExecutable.toString()), FakeTools.fastLimits(), Cancellation.NONE);
        final ExecResult directory = Exec.run(
                Command.of(temporary.toString()), FakeTools.fastLimits(), Cancellation.NONE);
        final ExecResult badDirectory = Exec.run(
                FakeTools.command().withDirectory(missingDirectory), FakeTools.fastLimits(), Cancellation.NONE);
        final ExecResult badInput = Exec.run(
                FakeTools.command().withStdin(Stdin.fromFile(missingInput)),
                FakeTools.fastLimits(),
                Cancellation.NONE);
        assertAll(
                () -> assertFailure(missing, StartFailure.PROGRAM_NOT_FOUND),
                // Windows has no execute permission; there a name without a program extension is not a program at all.
                () -> assertFailure(denied, OsFamily.current().isWindows()
                        ? StartFailure.PROGRAM_NOT_FOUND : StartFailure.NOT_EXECUTABLE),
                () -> assertFailure(directory, StartFailure.PROGRAM_NOT_FOUND),
                () -> assertFailure(badDirectory, StartFailure.DIRECTORY_NOT_FOUND),
                () -> assertFailure(badInput, StartFailure.IO_ERROR));
    }

    @Test
    @DisplayName("non-default file-system paths settle as input-output failures")
    void settlesNonDefaultFileSystemPathsAsStartFailures(@TempDir @NotNull final Path temporary) throws IOException {
        final Path archive = temporary.resolve("paths.zip");
        final URI archiveUri = URI.create("jar:" + archive.toUri());
        try (FileSystem fileSystem = FileSystems.newFileSystem(archiveUri, Map.of("create", "true"))) {
            final Path directory = fileSystem.getPath("/directory");
            Files.createDirectory(directory);
            final Path input = Files.writeString(directory.resolve("input.txt"), "input");
            final ExecLimits limits = FakeTools.fastLimits();
            final ExecResult directoryResult = Exec.run(
                    FakeTools.command().withDirectory(directory), limits, Cancellation.NONE);
            final ExecResult inputResult = Exec.run(
                    FakeTools.command().withStdin(Stdin.fromFile(input)), limits, Cancellation.NONE);
            final ExecResult outputResult = runToFiles(
                    FakeTools.command(),
                    limits,
                    Streams.toFiles(directory.resolve("stdout.txt"), directory.resolve("stderr.txt")));
            assertAll(
                    () -> assertFailure(directoryResult, StartFailure.IO_ERROR),
                    () -> assertFailure(inputResult, StartFailure.IO_ERROR),
                    () -> assertFailure(outputResult, StartFailure.IO_ERROR));
        }
    }

    @Test
    @Tag("linux")
    @DisplayName("Linux argument payload and aggregate limits reject oversized commands before launch")
    void enforcesLinuxCommandLength() {
        assumeTrue(OsFamily.current() == OsFamily.LINUX, "Linux exec argument limits are required");
        final ExecLimits limits = FakeTools.fastLimits();
        final ExecResult accepted = Exec.run(
                Command.of("true", "a".repeat(131_071)), limits, Cancellation.NONE);
        final ExecResult oversized = Exec.run(
                Command.of("true", "a".repeat(131_072)), limits, Cancellation.NONE);
        final List<String> many = new ArrayList<>(21_000);
        for (int index = 0; index < 21_000; index++) {
            many.add("x".repeat(99));
        }
        final ExecResult aggregate = Exec.run(Command.of("true", many), limits, Cancellation.NONE);
        assertAll(
                () -> assertThat(accepted.outcome()).isEqualTo(new ExecOutcome.Exited(0)),
                () -> assertFailure(oversized, StartFailure.COMMAND_TOO_LONG),
                () -> assertThat(((ExecOutcome.FailedToStart) oversized.outcome()).detail())
                        .contains("argument 0").contains("131071"),
                () -> assertFailure(aggregate, StartFailure.COMMAND_TOO_LONG));
    }

    @Test
    @DisplayName("combined capture cap distinguishes overflow, zero silent output, and unlimited output")
    void enforcesCaptureOutputCap() {
        final ExecLimits limits = FakeTools.fastLimits();
        final ExecResult capped = Exec.run(
                FakeTools.command("out:5242880"),
                limits.withMaxOutputBytes(10_000),
                Cancellation.NONE);
        final ExecResult silent = Exec.run(
                FakeTools.command(), limits.withMaxOutputBytes(0), Cancellation.NONE);
        final ExecResult unlimited = Exec.run(
                FakeTools.command("out:5242880"),
                limits.withMaxOutputBytes(ExecLimits.UNLIMITED),
                Cancellation.NONE);
        assertAll(
                () -> assertThat(capped.outcome()).isInstanceOfSatisfying(
                        ExecOutcome.OutputLimitExceeded.class,
                        outcome -> assertThat(outcome.bytes()).isGreaterThanOrEqualTo(10_001L)),
                () -> assertThat(capped.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("AN0782"),
                () -> assertThat(silent.outcome()).isEqualTo(new ExecOutcome.Exited(0)),
                () -> assertThat(unlimited.outcome()).isEqualTo(new ExecOutcome.Exited(0)),
                () -> assertThat(unlimited.stdout().totalBytes()).isEqualTo(5_242_880L));
    }

    @Test
    @DisplayName("direct file output is capped and missing redirect parents fail without throwing")
    void handlesFileOutputCap(@TempDir @NotNull final Path temporary) {
        final Path stdout = temporary.resolve("stdout.bin");
        final Path stderr = temporary.resolve("stderr.bin");
        final ExecResult capped = runToFiles(
                FakeTools.command("out:5242880", "sleep:60000"),
                FakeTools.fastLimits().withMaxOutputBytes(10_000),
                Streams.toFiles(stdout, stderr));
        final Path missing = temporary.resolve("missing");
        final ExecResult failed = runToFiles(
                FakeTools.command(),
                FakeTools.fastLimits(),
                Streams.toFiles(missing.resolve("out"), missing.resolve("err")));
        assertAll(
                () -> assertThat(capped.outcome()).isInstanceOf(ExecOutcome.OutputLimitExceeded.class),
                () -> assertThat(capped.stdout().totalBytes()).isGreaterThanOrEqualTo(10_001L),
                () -> assertFailure(failed, StartFailure.IO_ERROR));
    }

    @Test
    @DisplayName("file output beyond the cap after child exit retains the child exit outcome")
    void retainsExitOutcomeWhenFileCapIsObservedAfterExit(@TempDir @NotNull final Path temporary) {
        // The first size poll is an hour away, so the only observation of the oversized file is the one after exit.
        final ExecResult result;
        try (RunningProcess process = Exec.start(
                FakeTools.command("out:20000"),
                FakeTools.fastLimits().withMaxOutputBytes(10_000),
                Streams.toFiles(temporary.resolve("stdout.bin"), temporary.resolve("stderr.bin")),
                OsFamily.current() == OsFamily.LINUX,
                Duration.ofHours(1))) {
            result = process.await(Cancellation.NONE);
        }
        assertAll(
                () -> assertThat(result.outcome()).isEqualTo(new ExecOutcome.Exited(0)),
                () -> assertThat(result.stdout().totalBytes()).isEqualTo(20_000L),
                () -> assertThat(result.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("minimal environment and automatic versus explicit working directories are observable")
    void appliesEnvironmentAndDirectoryPolicies(@TempDir @NotNull final Path temporary) {
        final ExecResult environment = Exec.run(
                FakeTools.command("print-env:LC_ALL", "print-env:SECRET"),
                FakeTools.fastLimits(),
                Cancellation.NONE);
        final ExecResult automatic = Exec.run(
                FakeTools.command("print-cwd"), FakeTools.fastLimits(), Cancellation.NONE);
        final ExecResult explicit = Exec.run(
                FakeTools.command("print-cwd").withDirectory(temporary),
                FakeTools.fastLimits(),
                Cancellation.NONE);
        final Path automaticDirectory = Path.of(automatic.stdout().utf8().trim());
        assertAll(
                () -> assertThat(environment.stdout().utf8().lines()).containsExactly("C", "<unset>"),
                () -> assertThat(automaticDirectory.getFileName().toString()).startsWith("aether-exec-"),
                () -> assertThat(automaticDirectory.getParent().toRealPath())
                        .isEqualTo(Path.of(System.getProperty("java.io.tmpdir")).toRealPath()),
                () -> assertThat(automaticDirectory).doesNotExist(),
                () -> assertThat(Path.of(explicit.stdout().utf8().trim()).toRealPath())
                        .isEqualTo(temporary.toRealPath()));
    }

    @Test
    @DisplayName("failed handles are settled immediately, clean temporary state, and reject waits after close")
    void exposesSettledFailedHandle(@TempDir @NotNull final Path temporary) {
        final Command command = FakeTools.command()
                .withStdin(Stdin.fromFile(temporary.resolve("missing")));
        final RunningProcess process = Exec.start(command, FakeTools.fastLimits(), Streams.capture());
        final ExecResult first = process.await(Duration.ZERO);
        assertAll(
                () -> assertThat(process.pid()).isEqualTo(-1L),
                () -> assertThat(process.isAlive()).isFalse(),
                () -> assertThat(first).isNotNull(),
                () -> assertThat(first.elapsed()).isZero(),
                () -> assertFailure(first, StartFailure.IO_ERROR));
        process.close();
        process.close();
        final RunningProcess longDescription = Exec.start(
                Command.of("x".repeat(2_000)).withSearchPath(List.of(temporary)),
                FakeTools.fastLimits(),
                Streams.capture());
        assertThat(longDescription.toString()).hasSize(1_024).endsWith("...");
        longDescription.close();
        assertThatIllegalStateException().isThrownBy(() -> process.await(Duration.ZERO))
                .withMessage("process handle is closed");
    }

    /**
     * Locates the test JVM launcher for a nested process invocation.
     *
     * @return executable launcher path for the current platform
     */
    @NotNull
    private static Path javaExecutable() {
        final String fileName = OsFamily.current().isWindows() ? "java.exe" : "java";
        return Path.of(System.getProperty("java.home"), "bin", fileName);
    }

    /**
     * Runs one command with direct file routing and returns its settled result.
     *
     * @param command command to run
     * @param limits bounded limits
     * @param streams file destinations
     * @return settled execution result
     */
    @NotNull
    private static ExecResult runToFiles(@NotNull final Command command,
            @NotNull final ExecLimits limits,
            @NotNull final Streams streams) {
        try (RunningProcess process = Exec.start(command, limits, streams)) {
            return process.await(Cancellation.NONE);
        }
    }

    /**
     * Asserts one launch-failure category without constraining safe detail text.
     *
     * @param result result under test
     * @param reason expected stable reason
     */
    private static void assertFailure(@NotNull final ExecResult result, @NotNull final StartFailure reason) {
        assertThat(result.outcome()).isInstanceOfSatisfying(
                ExecOutcome.FailedToStart.class,
                outcome -> assertThat(outcome.reason()).isEqualTo(reason));
    }

    /**
     * Creates an executable POSIX shell script that prints one line.
     *
     * @param file script path
     * @param line line to print
     * @throws IOException if the script cannot be written or marked executable
     */
    private static void executableScript(@NotNull final Path file, @NotNull final String line) throws IOException {
        Files.writeString(file, "#!/bin/sh\nprintf '%s\\n' '" + line + "'\n", StandardCharsets.UTF_8);
        Files.setPosixFilePermissions(file, Set.of(
                PosixFilePermission.OWNER_READ,
                PosixFilePermission.OWNER_WRITE,
                PosixFilePermission.OWNER_EXECUTE));
    }

    /**
     * Builds one range of the deterministic helper alphabet pattern.
     *
     * @param length byte count
     * @param offset absolute pattern offset
     * @param first first ASCII letter
     * @return pattern bytes
     */
    private static byte @NotNull [] pattern(final int length, final long offset, final char first) {
        final byte[] bytes = new byte[length];
        for (int index = 0; index < length; index++) {
            bytes[index] = (byte) (first + (offset + index) % 26L);
        }
        return bytes;
    }
}
