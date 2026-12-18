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

package de.splatgames.aether.nodes.examples.calc;

import de.splatgames.aether.nodes.driver.DriverInvocation;
import de.splatgames.aether.nodes.driver.DriverResult;
import de.splatgames.aether.nodes.driver.ExitCode;
import de.splatgames.aether.nodes.testkit.Golden;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the calculator compiler-driver facade and its committed text artifacts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CalcCliTest {

    @Test
    @DisplayName("valid units write text while an invalid sibling reports failure and writes nothing")
    void compilesValidUnitAndReportsInvalidSibling(@TempDir @NotNull final Path directory) throws Exception {
        final Path sources = Files.createDirectories(directory.resolve("src"));
        Files.writeString(sources.resolve("a.calc"), "(4 - 1) * 3", StandardCharsets.UTF_8);
        Files.writeString(sources.resolve("b.calc"), "1 + * 2", StandardCharsets.UTF_8);

        final Run run = run(directory, List.of("-o", "out", "src"));

        assertAll(
                () -> assertEquals(ExitCode.COMPILATION_FAILED, run.result().exitCode()),
                () -> assertEquals("9\n", Files.readString(
                        directory.resolve("out/a.txt"), StandardCharsets.UTF_8)),
                () -> assertFalse(Files.exists(directory.resolve("out/b.txt"))),
                () -> assertTrue(run.stderr().contains("b.calc")),
                () -> assertTrue(run.stderr().contains("error")));
    }

    @Test
    @DisplayName("an empty source directory reports the standard no-input usage error")
    void emptySourceDirectoryReportsNoInput(@TempDir @NotNull final Path directory) throws Exception {
        Files.createDirectory(directory.resolve("src"));

        final Run run = run(directory, List.of("-o", "out", "src"));
        final boolean hasTextOutput;
        final Path output = directory.resolve("out");
        if (Files.exists(output)) {
            try (Stream<Path> paths = Files.walk(output)) {
                hasTextOutput = paths.anyMatch(path -> path.toString().endsWith(".txt"));
            }
        } else {
            hasTextOutput = false;
        }

        assertAll(
                () -> assertEquals(ExitCode.USAGE, run.result().exitCode()),
                () -> assertTrue(run.stderr().contains("error[AN0811]: no input files")),
                () -> assertFalse(hasTextOutput));
        Golden.assertMatches(
                Path.of("src/test/resources/examples/calc-cli/no-inputs.stderr"),
                run.stderr());
    }

    @Test
    @DisplayName("the version route prints the calculator driver identity")
    void printsVersion(@TempDir @NotNull final Path directory) {
        final Run run = run(directory, List.of("--version"));

        assertAll(
                () -> assertEquals(ExitCode.SUCCESS, run.result().exitCode()),
                () -> assertEquals("calc 1.0.0\n", run.stdout()),
                () -> assertEquals("", run.stderr()));
    }

    @Test
    @DisplayName("the calculator command rejects a null argument array before starting the driver")
    @SuppressWarnings({"DataFlowIssue", "NullableProblems"})
    void rejectsNullArguments() {
        assertThrows(NullPointerException.class, () -> CalcCli.main(null));
    }

    /**
     * Runs one embedded calculator driver invocation with captured streams.
     *
     * @param directory invocation working directory
     * @param arguments command-line arguments
     * @return complete driver result and captured streams
     */
    @NotNull
    private static Run run(@NotNull final Path directory, @NotNull final List<String> arguments) {
        final StringBuilder stdout = new StringBuilder();
        final StringBuilder stderr = new StringBuilder();
        final DriverResult result = CalcCli.driver().run(DriverInvocation.builder(arguments)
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
