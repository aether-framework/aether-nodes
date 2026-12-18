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
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Verifies Windows command lines, batch refusal, and Java argument files against real child processes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("windows")
@EnabledOnOs(OS.WINDOWS)
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class ExecWindowsChildTest {

    @Test
    @DisplayName("on Windows legacy JDK quoting preserves every ASCII command-line edge case")
    void roundTripsArgumentsThroughWindowsChild() {
        final ExecResult result = Exec.run(FakeTools.command(
                        "echo-args",
                        "a\"b c",
                        "C:\\dir\\",
                        "C:\\my dir\\",
                        "",
                        "%PATH%",
                        "^&",
                        "*.java",
                        "a\\\"b",
                        "x\\",
                        "\"quoted\"",
                        "?",
                        "\t"),
                FakeTools.fastLimits(),
                Cancellation.NONE);
        assertAll(
                () -> assertThat(result.outcome()).isEqualTo(new ExecOutcome.Exited(0)),
                () -> assertThat(result.stdout().utf8()).isEqualTo(expectedEcho(
                        "00610022006200200063",
                        "0043003a005c006400690072005c",
                        "0043003a005c006d00790020006400690072005c",
                        "",
                        "002500500041005400480025",
                        "005e0026",
                        "002a002e006a006100760061",
                        "0061005c00220062",
                        "0078005c",
                        "002200710075006f0074006500640022",
                        "003f",
                        "0009")));
    }

    @Test
    @DisplayName("on Windows .bat and trailing-dot .bat paths are refused before launch")
    void refusesBatchScripts(@TempDir @NotNull final Path temporary) throws IOException {
        final Path script = writeBatch(temporary.resolve("run.bat"), "exit /b 91");
        final ExecResult ordinary = Exec.run(Command.of(script.toString()));
        final ExecResult trailingDot = Exec.run(Command.of(script + "."));
        assertAll(
                () -> assertThat(((ExecOutcome.FailedToStart) ordinary.outcome()).reason())
                        .isEqualTo(StartFailure.SHELL_SCRIPT_REFUSED),
                () -> assertThat(((ExecOutcome.FailedToStart) trailingDot.outcome()).reason())
                        .isEqualTo(StartFailure.SHELL_SCRIPT_REFUSED),
                () -> assertThat(ordinary.pid()).isEqualTo(-1L),
                () -> assertThat(trailingDot.pid()).isEqualTo(-1L));
    }

    @Test
    @DisplayName("on Windows an explicitly trusted .bat script receives a quoted whitespace argument")
    void runsAllowedBatchScript(@TempDir @NotNull final Path temporary) throws IOException {
        final Path script = writeBatch(temporary.resolve("run.bat"), "echo [%~1]");
        final ExecResult result = Exec.run(
                Command.of(script.toString(), "hello world").allowWindowsShellScript(),
                FakeTools.fastLimits(),
                Cancellation.NONE);
        assertAll(
                () -> assertThat(result.outcome()).isEqualTo(new ExecOutcome.Exited(0)),
                () -> assertThat(result.stdout().utf8()).contains("[hello world]"));
    }

    @Test
    @DisplayName("on Windows a 32800-character argument is refused before child launch")
    void rejectsOverlongCommandLine() {
        final ExecResult result = Exec.run(FakeTools.command("echo-args", "a".repeat(32_800)));
        assertAll(
                () -> assertThat(((ExecOutcome.FailedToStart) result.outcome()).reason())
                        .isEqualTo(StartFailure.COMMAND_TOO_LONG),
                () -> assertThat(result.pid()).isEqualTo(-1L));
    }

    @Test
    @DisplayName("on Windows the Java launcher expands an ASCII argfile without changing its arguments")
    void roundTripsJavaArgumentFile(@TempDir @NotNull final Path temporary) throws IOException {
        final String classPath = System.getProperty("java.class.path");
        assumeTrue(classPath.chars().allMatch(character -> character <= 0x7F),
                "the Windows Java argfile test uses an ASCII class path");
        final List<String> arguments = List.of(
                "-cp",
                classPath,
                FakeTool.class.getName(),
                "echo-args",
                "C:\\dir\\",
                "a b",
                "\"",
                "#x",
                "@y",
                "");
        final Path file = temporary.resolve("arguments.txt");
        Files.writeString(file, ArgumentFiles.javaArgumentFile(arguments), StandardCharsets.UTF_8);
        final ExecResult result = Exec.run(
                Command.of(FakeTools.javaExecutable().toString(), "@" + file),
                FakeTools.fastLimits(),
                Cancellation.NONE);
        assertAll(
                () -> assertThat(result.outcome()).isEqualTo(new ExecOutcome.Exited(0)),
                () -> assertThat(result.stdout().utf8()).isEqualTo(expectedEcho(
                        "0043003a005c006400690072005c",
                        "006100200062",
                        "0022",
                        "00230078",
                        "00400079",
                        "")));
    }

    /**
     * Produces expected {@link FakeTool} echo output using the child platform's line separator.
     *
     * @param lines hexadecimal argument lines
     * @return complete echoed output including the final line separator
     */
    @NotNull
    private static String expectedEcho(@NotNull final String @NotNull ... lines) {
        return String.join(System.lineSeparator(), lines) + System.lineSeparator();
    }

    /**
     * Writes one CRLF batch script.
     *
     * @param file destination path
     * @param command command after echo suppression
     * @return written path
     * @throws IOException if the script cannot be written
     */
    @NotNull
    private static Path writeBatch(@NotNull final Path file, @NotNull final String command) throws IOException {
        return Files.writeString(file, "@echo off\r\n" + command + "\r\n", StandardCharsets.US_ASCII);
    }
}
