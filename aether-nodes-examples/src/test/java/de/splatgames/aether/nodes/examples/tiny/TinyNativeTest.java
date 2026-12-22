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

package de.splatgames.aether.nodes.examples.tiny;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.driver.DriverInvocation;
import de.splatgames.aether.nodes.driver.DriverResult;
import de.splatgames.aether.nodes.driver.ExitCode;
import de.splatgames.aether.nodes.driver.build.UnitStatus;
import de.splatgames.aether.nodes.process.exec.Command;
import de.splatgames.aether.nodes.process.exec.Exec;
import de.splatgames.aether.nodes.process.exec.ExecLimits;
import de.splatgames.aether.nodes.process.exec.ExecOutcome;
import de.splatgames.aether.nodes.process.exec.ExecResult;
import de.splatgames.aether.nodes.process.toolchain.ToolInstallation;
import de.splatgames.aether.nodes.process.toolchain.c.CBuild;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Verifies the tiny driver's native target against a real C compiler.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("toolchain")
class TinyNativeTest {

    /**
     * Per-test source, cache and output directory removed by JUnit.
     */
    @TempDir
    @NotNull
    Path directory;

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("the native target builds, runs and caches a source stem ending in .c"
            + " when a supported C compiler is installed")
    void buildsAndRunsNativeProgram() throws Exception {
        assumeSupportedCCompiler();
        write(this.directory.resolve("src/program.c.tiny"), corpus("ok/area.tiny"));
        final List<String> arguments = List.of("--target=native", "-o", "out", "src");

        final Run first = run(this.directory, arguments);
        assertEquals(ExitCode.SUCCESS, first.result().exitCode(), first::stderr);
        final Path binary = this.directory.resolve("out/program.c.bin");
        final byte[] firstBytes = Files.readAllBytes(binary);

        assertAll(
                () -> assertEquals(ExitCode.SUCCESS, first.result().exitCode()),
                () -> assertEquals("", first.stderr()),
                () -> assertEquals(UnitStatus.COMPILED, first.result().report().units().getFirst().status()),
                () -> assertTrue(Files.isExecutable(binary)));

        Assumptions.assumingThat(!isWindows(), () -> {
            final ExecResult execution = Exec.run(
                    Command.of(binary.toString()),
                    ExecLimits.defaults().withTimeout(Duration.ofSeconds(60)),
                    Cancellation.NONE);
            assertAll(
                    () -> assertEquals(new ExecOutcome.Exited(0), execution.outcome()),
                    () -> assertEquals("42\n", execution.stdout().text(StandardCharsets.UTF_8)),
                    () -> assertEquals("", execution.stderr().text(StandardCharsets.UTF_8)));
        });

        final Run second = run(this.directory, arguments);
        final byte[] secondBytes = Files.readAllBytes(binary);
        assertAll(
                () -> assertEquals(ExitCode.SUCCESS, second.result().exitCode()),
                () -> assertEquals("", second.stderr()),
                () -> assertEquals(UnitStatus.CACHED, second.result().report().units().getFirst().status()),
                () -> assertEquals(1L, second.result().report().cache().hits()),
                () -> assertArrayEquals(firstBytes, secondBytes),
                () -> assertTrue(Files.isExecutable(binary)));
    }

    @Test
    @DisplayName("native cleanup removes its exact temporary directory after successful and failed builds")
    void removesNativeTemporaryDirectories() throws Exception {
        final Path successfulDirectory = this.directory.resolve("tinyc-success");
        final Path successfulExecutable = successfulDirectory.resolve("program");
        Files.createDirectories(successfulDirectory);
        Files.write(successfulExecutable, new byte[]{0});

        final Path failedDirectory = this.directory.resolve("tinyc-failure");
        final Path failedExecutable = failedDirectory.resolve("program");
        Files.createDirectories(failedDirectory);

        TinyCompiler.deleteNativeDirectory(successfulDirectory, successfulExecutable);
        TinyCompiler.deleteNativeDirectory(failedDirectory, failedExecutable);

        assertAll(
                () -> assertFalse(Files.exists(successfulExecutable)),
                () -> assertFalse(Files.exists(successfulDirectory)),
                () -> assertFalse(Files.exists(failedExecutable)),
                () -> assertFalse(Files.exists(failedDirectory)));
    }

    private static void assumeSupportedCCompiler() {
        final CBuild build = CBuild.detect();
        final ToolInstallation compiler = build.compiler();
        assumeTrue(compiler != null && build.window().check(compiler) == null, "no supported C compiler found");
    }

    /**
     * Reports whether the host uses the Windows executable naming convention.
     *
     * @return {@code true} on a Windows host
     */
    private static boolean isWindows() {
        return System.getProperty("os.name", "").startsWith("Windows");
    }

    /**
     * Writes one UTF-8 source fixture, creating its parent directories.
     *
     * @param path source path
     * @param text source text
     * @throws Exception if the fixture cannot be written
     */
    private static void write(@NotNull final Path path, @NotNull final String text) throws Exception {
        Files.createDirectories(path.getParent());
        Files.writeString(path, text, StandardCharsets.UTF_8);
    }

    /**
     * Reads one committed UTF-8 tiny corpus input.
     *
     * @param relative path below the tiny corpus root
     * @return exact source text
     * @throws Exception if the fixture cannot be read
     */
    @NotNull
    private static String corpus(@NotNull final String relative) throws Exception {
        return Files.readString(
                Path.of("src/test/resources/examples/tiny").resolve(relative),
                StandardCharsets.UTF_8);
    }

    /**
     * Runs one in-process driver invocation with captured streams.
     *
     * @param directory invocation working directory
     * @param args command-line arguments
     * @return driver result and captured output
     */
    @NotNull
    private static Run run(@NotNull final Path directory, @NotNull final List<String> args) {
        final StringBuilder stdout = new StringBuilder();
        final StringBuilder stderr = new StringBuilder();
        final DriverResult result = TinyCompiler.driver().run(DriverInvocation.builder(args)
                .workingDirectory(directory)
                .stdout(stdout)
                .stderr(stderr)
                .build());
        return new Run(result, stdout.toString(), stderr.toString());
    }

    /**
     * Retains one embedded run and both captured streams.
     *
     * @param result complete driver result
     * @param stdout captured standard output
     * @param stderr captured standard error
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Run(@NotNull DriverResult result, @NotNull String stdout, @NotNull String stderr) {
    }
}
