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
import de.splatgames.aether.nodes.process.internal.OsFamily;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Verifies Windows start wiring on a POSIX host without invoking Windows itself.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class ExecWindowsTest {

    /**
     * JDK property controlling Windows strict mode.
     */
    private static final String AMBIGUOUS_COMMANDS_PROPERTY = "jdk.lang.Process.allowAmbiguousCommands";

    @Test
    @DisplayName("forced Windows semantics refuse a batch script before launch on a POSIX host")
    void refusesBatchScriptBeforeLaunch(@TempDir @NotNull final Path temporary) throws IOException {
        assumePosix();
        final Path script = executableScript(temporary.resolve("run.bat"), "exit 91");
        final ExecResult result = runWithOs(Command.of(script.toString()), OsFamily.WINDOWS);
        assertAll(
                () -> assertThat(result.outcome()).isEqualTo(new ExecOutcome.FailedToStart(
                        StartFailure.SHELL_SCRIPT_REFUSED,
                        "run.bat is a Windows batch script, which cmd.exe would run with reinterpreted arguments")),
                () -> assertThat(result.pid()).isEqualTo(-1L),
                () -> assertThat(result.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("AN0780"));
    }

    @Test
    @DisplayName("forced Windows semantics refuse a PATHEXT-resolved batch script before launch")
    void refusesPathextResolvedBatchScriptBeforeLaunch(@TempDir @NotNull final Path temporary) throws IOException {
        assumePosix();
        executableScript(temporary.resolve("run.BAT"), "exit 91");
        final ExecResult result = runWithOs(
                Command.of("run").withSearchPath(List.of(temporary)), OsFamily.WINDOWS);
        assertAll(
                () -> assertThat(result.outcome()).isEqualTo(new ExecOutcome.FailedToStart(
                        StartFailure.SHELL_SCRIPT_REFUSED,
                        "run.BAT is a Windows batch script, which cmd.exe would run with reinterpreted arguments")),
                () -> assertThat(result.pid()).isEqualTo(-1L));
    }

    @Test
    @DisplayName("forced Windows semantics reject a metacharacter for an allowed batch script before launch")
    void rejectsMetacharacterForAllowedScript(@TempDir @NotNull final Path temporary) throws IOException {
        assumePosix();
        final Path script = executableScript(temporary.resolve("run.cmd"), "exit 91");
        final ExecResult result = runWithOs(
                Command.of(script.toString(), "a&b").allowWindowsShellScript(), OsFamily.WINDOWS);
        assertAll(
                () -> assertThat(result.outcome()).isEqualTo(new ExecOutcome.FailedToStart(
                        StartFailure.ARGUMENT_REJECTED,
                        "argument 0 contains a character cmd.exe interprets")),
                () -> assertThat(result.pid()).isEqualTo(-1L));
    }

    @Test
    @DisplayName("forced Windows semantics reject an allowed batch argument before working-directory setup")
    void rejectsAllowedScriptArgumentBeforeWorkingDirectorySetup(
            @TempDir @NotNull final Path temporary) throws IOException {
        assumePosix();
        final Path script = executableScript(temporary.resolve("run.cmd"), "exit 91");
        final ExecResult result = runWithOs(
                Command.of(script.toString(), "a&b")
                        .allowWindowsShellScript()
                        .withDirectory(temporary.resolve("missing")),
                OsFamily.WINDOWS);
        assertAll(
                () -> assertThat(result.outcome()).isEqualTo(new ExecOutcome.FailedToStart(
                        StartFailure.ARGUMENT_REJECTED,
                        "argument 0 contains a character cmd.exe interprets")),
                () -> assertThat(result.pid()).isEqualTo(-1L));
    }

    @Test
    @DisplayName("a .bat shebang script runs on a non-Windows POSIX host because the refusal is Windows-only")
    void runsAllowedScriptOnNonWindowsHosts(@TempDir @NotNull final Path temporary) throws IOException {
        assumePosix();
        assumeTrue(!OsFamily.current().isWindows(), "non-Windows execution semantics are required");
        final Path script = executableScript(temporary.resolve("run.bat"), "printf 'ok\\n'");
        final ExecResult result = Exec.run(Command.of(script.toString()), FakeTools.fastLimits(), Cancellation.NONE);
        assertAll(
                () -> assertThat(result.outcome()).isEqualTo(new ExecOutcome.Exited(0)),
                () -> assertThat(result.stdout().utf8()).isEqualTo("ok\n"));
    }

    @Test
    @DisplayName("on a non-Windows host forced legacy mode passes pre-quoted arguments to one child JVM "
            + "when its class path needs no wrap")
    void passesPreQuotedArgumentsToTheJdk() {
        assumeTrue(!OsFamily.current().isWindows(), "a POSIX child must preserve the pre-quoted argument values");
        final Command base = FakeTools.command(
                "echo-args", "a b", "q\"t", "", "*.x", "plain", "C:\\my dir\\");
        final String classPath = base.arguments().get(5);
        assumeTrue(
                WindowsCommandLine.quoteArgument(classPath).equals(classPath),
                "the test class path must contain no Windows command-line wrap character");
        final String previous = System.getProperty(AMBIGUOUS_COMMANDS_PROPERTY);
        final ExecResult result;
        try {
            System.setProperty(AMBIGUOUS_COMMANDS_PROPERTY, "true");
            result = runWithOs(base, OsFamily.WINDOWS);
        } finally {
            restoreProperty(previous);
        }
        assertAll(
                () -> assertThat(result.outcome()).isEqualTo(new ExecOutcome.Exited(0)),
                () -> assertThat(decodeEcho(result.stdout().utf8())).containsExactly(
                        "\"a b\"", "\"q\\\"t\"", "\"\"", "\"*.x\"", "plain", "\"C:\\my dir\\\\\""),
                () -> assertThat(result.command().arguments()).isEqualTo(base.arguments()));
    }

    @Test
    @DisplayName("forced Windows semantics reject an overlong command line before launch")
    void rejectsOverlongWindowsCommandLine() {
        final Command command = FakeTools.command("echo-args", "a".repeat(32_800));
        final ExecResult result = runWithOs(command, OsFamily.WINDOWS);
        assertAll(
                () -> assertThat(result.outcome()).isInstanceOf(ExecOutcome.FailedToStart.class),
                () -> assertThat(((ExecOutcome.FailedToStart) result.outcome()).reason())
                        .isEqualTo(StartFailure.COMMAND_TOO_LONG),
                () -> assertThat(result.pid()).isEqualTo(-1L));
    }

    /**
     * Runs one command through the package-private explicit-operating-system entry point.
     *
     * @param command command to start
     * @param os operating-system semantics
     * @return settled execution result
     */
    @NotNull
    private static ExecResult runWithOs(@NotNull final Command command, @NotNull final OsFamily os) {
        try (RunningProcess process = Exec.start(
                command,
                FakeTools.fastLimits(),
                Streams.capture(),
                false,
                RunningProcess.FILE_POLL_INTERVAL,
                os)) {
            return process.await(Cancellation.NONE);
        }
    }

    /**
     * Creates one executable POSIX shell script.
     *
     * @param file destination path
     * @param body shell body after the shebang
     * @return executable script path
     * @throws IOException if the fixture cannot be written or made executable
     */
    @NotNull
    private static Path executableScript(@NotNull final Path file, @NotNull final String body) throws IOException {
        Files.writeString(file, "#!/bin/sh\n" + body + '\n', StandardCharsets.UTF_8);
        final Set<PosixFilePermission> permissions = EnumSet.of(
                PosixFilePermission.OWNER_READ,
                PosixFilePermission.OWNER_WRITE,
                PosixFilePermission.OWNER_EXECUTE);
        Files.setPosixFilePermissions(file, permissions);
        return file;
    }

    /**
     * Ensures the current default file system supports executable POSIX fixtures.
     */
    private static void assumePosix() {
        assumeTrue(
                FileSystems.getDefault().supportedFileAttributeViews().contains("posix"),
                "POSIX execute permissions are required");
    }

    /**
     * Decodes one line per argument from FakeTool's lowercase UTF-16 hexadecimal form.
     *
     * @param output complete child stdout
     * @return decoded arguments in order
     */
    @NotNull
    private static List<String> decodeEcho(@NotNull final String output) {
        final String[] lines = output.split("\\n", -1);
        final List<String> result = new ArrayList<>(Math.max(0, lines.length - 1));
        for (int lineIndex = 0; lineIndex + 1 < lines.length; lineIndex++) {
            final String line = lines[lineIndex];
            final StringBuilder argument = new StringBuilder(line.length() / 4);
            for (int offset = 0; offset < line.length(); offset += 4) {
                argument.append((char) Integer.parseInt(line.substring(offset, offset + 4), 16));
            }
            result.add(argument.toString());
        }
        return List.copyOf(result);
    }

    /**
     * Restores a mutable system property after one strict-mode-sensitive test.
     *
     * @param previous previous value, or {@code null} when absent
     */
    private static void restoreProperty(@Nullable final String previous) {
        if (previous == null) {
            System.clearProperty(AMBIGUOUS_COMMANDS_PROPERTY);
        } else {
            System.setProperty(AMBIGUOUS_COMMANDS_PROPERTY, previous);
        }
    }
}
