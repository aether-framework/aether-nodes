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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.process.exec.Command;
import de.splatgames.aether.nodes.process.exec.Exec;
import de.splatgames.aether.nodes.process.exec.ExecLimits;
import de.splatgames.aether.nodes.process.exec.ExecOutcome;
import de.splatgames.aether.nodes.process.exec.ExecResult;
import de.splatgames.aether.nodes.process.exec.RunningProcess;
import de.splatgames.aether.nodes.process.exec.Streams;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies process entry-point hook lifecycle, stream flushing and POSIX cancellation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class DriverMainTest {

    /**
     * Whole-life bound for every child JVM.
     */
    @NotNull
    private static final Duration CHILD_TIMEOUT = Duration.ofSeconds(45);

    @Test
    @DisplayName("in-process runs return status and remove their shutdown hooks")
    void runsTwiceInProcess() {
        final CompilerDriver driver = FacadeFixtures.driver();
        final Thread probe = Thread.ofPlatform().unstarted(() -> {
            // The probe is never started; it detects accidental registration damage.
        });
        final AtomicBoolean probeRemoved = new AtomicBoolean();
        Runtime.getRuntime().addShutdownHook(probe);
        try {
            final int first = DriverMain.run(driver, new String[] {"--version"});
            final int second = DriverMain.run(driver, new String[] {"--version"});
            probeRemoved.set(Runtime.getRuntime().removeShutdownHook(probe));

            assertAll(
                    () -> assertThat(first).isZero(),
                    () -> assertThat(second).isZero(),
                    () -> assertThat(probeRemoved).isTrue());
        } finally {
            if (!probeRemoved.get()) {
                Runtime.getRuntime().removeShutdownHook(probe);
            }
        }
    }

    @Test
    @DisplayName("shutdown-hook registration failure still runs the driver without a nested hook")
    void runsWithoutHookDuringShutdown(@NotNull @TempDir final Path directory) {
        final ExecResult result = Exec.run(
                childCommand(directory, "shutdown"),
                ExecLimits.defaults().withTimeout(CHILD_TIMEOUT),
                Cancellation.NONE);

        assertAll(
                () -> assertThat(result.outcome()).isEqualTo(new ExecOutcome.Exited(0)),
                () -> assertThat(result.stdout().utf8()).contains("calc 1.0.0\n"));
    }

    @Test
    @DisplayName("child JVM flushes a failing compilation before exit")
    void flushesFailureBeforeExit(@NotNull @TempDir final Path directory) throws IOException {
        FacadeFixtures.write(directory, Map.of("src/a.calc", "err child failure\n"));

        final ExecResult result = Exec.run(
                childCommand(directory, "fail"),
                ExecLimits.defaults().withTimeout(CHILD_TIMEOUT),
                Cancellation.NONE);

        assertAll(
                () -> assertThat(result.outcome()).isEqualTo(new ExecOutcome.Exited(1)),
                () -> assertThat(result.stderr().utf8()).contains("child failure", "error[TC0002]"));
    }

    @Test
    @DisplayName("an uncontained failure prints its class but neither its message nor a stack trace")
    void printsFatalFailureWithoutMessage(@NotNull @TempDir final Path directory) throws IOException {
        FacadeFixtures.write(directory, Map.of("src/a.calc", "n 1\n"));

        final ExecResult result = Exec.run(
                childCommand(directory, "fatal"),
                ExecLimits.defaults().withTimeout(CHILD_TIMEOUT),
                Cancellation.NONE);

        assertAll(
                () -> assertThat(result.outcome()).isEqualTo(new ExecOutcome.Exited(ExitCode.INTERNAL_ERROR.code())),
                () -> assertThat(result.stderr().utf8()).contains("internal error: java.lang.InternalError"),
                () -> assertThat(result.stderr().utf8()).doesNotContain("marker-7f3a").doesNotContain("\tat "),
                () -> assertThat(result.stdout().utf8()).doesNotContain("marker-7f3a"));
    }

    @Test
    @Tag("linux")
    @DisplayName("SIGINT keeps status 130 and cancels uncommitted output on Linux")
    void handlesSigintOnLinux(@NotNull @TempDir final Path directory) throws IOException {
        Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Linux"));
        Assumptions.assumeTrue(Files.isExecutable(Path.of("/bin/kill")));
        FacadeFixtures.write(directory, Map.of("src/a.calc", "n 1\n"));
        final Path marker = directory.resolve("ready.marker");
        final ExecLimits limits = ExecLimits.defaults().withTimeout(CHILD_TIMEOUT);

        try (RunningProcess child = Exec.start(
                childCommand(directory, "block", marker.toString()), limits, Streams.capture())) {
            awaitFile(marker, Duration.ofSeconds(60));
            final ExecResult signal = Exec.run(
                    Command.of("/bin/kill", "-INT", Long.toString(child.pid())),
                    ExecLimits.defaults().withTimeout(Duration.ofSeconds(5)),
                    Cancellation.NONE);
            final ExecResult result = child.await(CHILD_TIMEOUT);

            assertAll(
                    () -> assertThat(signal.outcome()).isEqualTo(new ExecOutcome.Exited(0)),
                    () -> assertThat(result).isNotNull(),
                    () -> assertThat(result.outcome()).isEqualTo(new ExecOutcome.Exited(130)),
                    () -> assertThat(result.stderr().utf8()).contains("AN0860"),
                    () -> assertThat(Files.exists(directory.resolve("out/a.calc.out"))).isFalse(),
                    () -> assertThat(temporaryOutputs(directory)).isEmpty());
        }
    }

    /**
     * Creates an absolute-class-path Java child command.
     *
     * @param directory child working directory
     * @param arguments child main arguments
     * @return immutable command
     */
    @NotNull
    private static Command childCommand(@NotNull final Path directory,
            @NotNull final String @NotNull ... arguments) {
        final List<String> commandArguments = new ArrayList<>();
        commandArguments.add("-Djava.io.tmpdir=" + directory.toAbsolutePath());
        commandArguments.add("-cp");
        commandArguments.add(absoluteClassPath());
        commandArguments.add(DriverMainChild.class.getName());
        commandArguments.addAll(List.of(arguments));
        final Path java = Path.of(System.getProperty("java.home"), "bin", "java").toAbsolutePath().normalize();
        return Command.of(java.toString(), commandArguments).withDirectory(directory);
    }

    /**
     * Makes each current class-path entry absolute before changing child directory.
     *
     * @return absolute class path
     */
    @NotNull
    private static String absoluteClassPath() {
        final Path base = Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize();
        return java.util.Arrays.stream(System.getProperty("java.class.path").split(
                        java.util.regex.Pattern.quote(File.pathSeparator), -1))
                .map(entry -> entry.isEmpty() ? base : base.resolve(entry).normalize())
                .map(Path::toString)
                .collect(java.util.stream.Collectors.joining(File.pathSeparator));
    }

    /**
     * Waits with a deadline until a child marker exists.
     *
     * @param marker marker path
     * @param timeout maximum wait
     * @throws IOException if the marker does not appear before the deadline
     */
    private static void awaitFile(@NotNull final Path marker, @NotNull final Duration timeout) throws IOException {
        final long deadline = System.nanoTime() + timeout.toNanos();
        while (!Files.exists(marker) && System.nanoTime() - deadline < 0L) {
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(2L));
        }
        if (!Files.exists(marker)) {
            throw new IOException("child marker did not appear: " + marker);
        }
    }

    /**
     * Finds abandoned output transaction files.
     *
     * @param directory child working directory
     * @return temporary output paths
     * @throws IOException if traversal fails
     */
    @NotNull
    private static List<Path> temporaryOutputs(@NotNull final Path directory) throws IOException {
        try (var paths = Files.walk(directory)) {
            return paths.filter(path -> path.getFileName().toString().startsWith(".aether-nodes-"))
                    .filter(path -> path.getFileName().toString().endsWith(".tmp"))
                    .toList();
        }
    }
}
