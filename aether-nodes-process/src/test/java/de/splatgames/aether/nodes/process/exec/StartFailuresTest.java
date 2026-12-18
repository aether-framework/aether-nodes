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

import de.splatgames.aether.nodes.process.internal.OsFamily;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies safe operating-system failure classification and pre-launch validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StartFailuresTest {

    @Test
    @DisplayName("known POSIX and Windows error numbers map to stable launch reasons")
    void classifiesKnownMessages() {
        assertAll(
                () -> assertThat(classify("Cannot run program \"x\": Exec failed, error: 2 "
                        + "(No such file or directory) ")).isEqualTo(StartFailure.PROGRAM_NOT_FOUND),
                () -> assertThat(classify("Exec failed, error: 13 (Permission denied) "))
                        .isEqualTo(StartFailure.NOT_EXECUTABLE),
                () -> assertThat(classify("Exec failed, error: 7 (Argument list too long) "))
                        .isEqualTo(StartFailure.COMMAND_TOO_LONG),
                () -> assertThat(classify("CreateProcess error=2, The system cannot find the file specified"))
                        .isEqualTo(StartFailure.PROGRAM_NOT_FOUND),
                () -> assertThat(classify("CreateProcess error=206, The filename or extension is too long"))
                        .isEqualTo(StartFailure.COMMAND_TOO_LONG),
                () -> assertThat(classify("other failure")).isEqualTo(StartFailure.IO_ERROR));
    }

    @Test
    @DisplayName("failure detail uses fixed text plus errno text but not the command")
    void producesSafeDetail() {
        final IOException exception = new IOException(
                "Cannot run program \"secret\": Exec failed, error: 13 (Permission denied) ");
        assertThat(StartFailures.detail(StartFailure.NOT_EXECUTABLE, exception))
                .isEqualTo("the operating system rejected the program (Permission denied)")
                .doesNotContain("secret");
    }

    @Test
    @DisplayName("ASCII rejects a non-ASCII argument by index while UTF-8 accepts it")
    void validatesEncoding() {
        final Path program = Path.of("/usr/bin/tool");
        final StartFailures.Failure rejected = StartFailures.validateEncoding(
                program,
                List.of("ä"),
                Map.of(),
                StandardCharsets.US_ASCII,
                OsFamily.LINUX);
        final StartFailures.Failure accepted = StartFailures.validateEncoding(
                program,
                List.of("ä"),
                Map.of(),
                StandardCharsets.UTF_8,
                OsFamily.LINUX);
        assertAll(
                () -> assertThat(rejected).isNotNull(),
                () -> assertThat(rejected.reason()).isEqualTo(StartFailure.ARGUMENT_REJECTED),
                () -> assertThat(rejected.detail())
                        .isEqualTo("argument 0 cannot be represented in the platform encoding US-ASCII"),
                () -> assertThat(accepted).isNull());
    }

    @Test
    @DisplayName("Linux single-string and aggregate limits include NUL and pointer terms")
    void validatesLinuxLengths() {
        final Path program = Path.of("/usr/bin/true");
        final StartFailures.Failure atStringLimit = StartFailures.validateLinuxLength(
                program,
                List.of("a".repeat(131_071)),
                Map.of(),
                StandardCharsets.US_ASCII);
        final StartFailures.Failure overStringLimit = StartFailures.validateLinuxLength(
                program,
                List.of("a".repeat(131_072)),
                Map.of(),
                StandardCharsets.US_ASCII);
        final StartFailures.Failure aggregateAccepted = StartFailures.validateLinuxLength(
                program,
                Collections.nCopies(190_000, "x"),
                Map.of(),
                StandardCharsets.US_ASCII);
        final StartFailures.Failure aggregateRejected = StartFailures.validateLinuxLength(
                program,
                Collections.nCopies(209_712, "x"),
                Map.of(),
                StandardCharsets.US_ASCII);
        assertAll(
                () -> assertThat(atStringLimit).isNull(),
                () -> assertThat(overStringLimit.detail())
                        .isEqualTo("argument 0 is 131072 bytes; the limit is 131071"),
                () -> assertThat(aggregateAccepted).isNull(),
                () -> assertThat(aggregateRejected.reason()).isEqualTo(StartFailure.COMMAND_TOO_LONG));
    }

    @Test
    @DisplayName("Windows batch detection strips trailing dots and spaces and compares suffixes case-insensitively")
    void detectsWindowsShellScripts() {
        assertAll(
                () -> assertThat(StartFailures.isWindowsShellScript(Path.of("run.BAT"))).isTrue(),
                () -> assertThat(StartFailures.isWindowsShellScript(Path.of("run.bat."))).isTrue(),
                () -> assertThat(StartFailures.isWindowsShellScript(Path.of("run.cmd. ."))).isTrue(),
                () -> assertThat(StartFailures.isWindowsShellScript(Path.of("RUN.Cmd"))).isTrue(),
                () -> assertThat(StartFailures.isWindowsShellScript(Path.of(".bat"))).isTrue(),
                () -> assertThat(StartFailures.isWindowsShellScript(Path.of("run.bat.exe"))).isFalse(),
                () -> assertThat(StartFailures.isWindowsShellScript(Path.of("run.batch"))).isFalse(),
                () -> assertThat(StartFailures.isWindowsShellScript(Path.of("bat"))).isFalse());
    }

    @Test
    @DisplayName("Windows batch validation refuses untrusted scripts and rejects every cmd reparse delimiter by index")
    void validatesWindowsShellScripts() {
        final Path script = Path.of("run.bat");
        final StartFailures.Failure refused = StartFailures.validateShellScript(
                script, List.of(), false, OsFamily.WINDOWS);
        assertAll(
                () -> assertThat(StartFailures.validateShellScript(
                        script, List.of("a&b"), false, OsFamily.LINUX)).isNull(),
                () -> assertThat(refused.reason()).isEqualTo(StartFailure.SHELL_SCRIPT_REFUSED),
                () -> assertThat(refused.detail()).isEqualTo(
                        "run.bat is a Windows batch script, which cmd.exe would run with reinterpreted arguments"),
                () -> assertThat(StartFailures.validateShellScript(
                        script,
                        List.of("hello world", "*.txt", "C:\\dir\\", "-Dgroups=windows", "-Pa=b", "a,b;c"),
                        true,
                        OsFamily.WINDOWS)).isNull());
        for (final String metacharacter : List.of(
                "\"", "%", "^", "&", "|", "<", ">", "!", "\r", "\n")) {
            final StartFailures.Failure rejected = StartFailures.validateShellScript(
                    script, List.of("safe", "a" + metacharacter + "b"), true, OsFamily.WINDOWS);
            assertAll(
                    () -> assertThat(rejected.reason()).isEqualTo(StartFailure.ARGUMENT_REJECTED),
                    () -> assertThat(rejected.detail())
                            .isEqualTo("argument 1 contains a character cmd.exe interprets"));
        }
    }

    @Test
    @DisplayName("an allowed batch script rejects cmd metacharacters in its resolved path")
    void rejectsMetacharactersInAllowedScriptPath() {
        final StartFailures.Failure rejected = StartFailures.validateShellScript(
                Path.of("C:\\R&D\\build.bat"), List.of(), true, OsFamily.WINDOWS);
        assertAll(
                () -> assertThat(rejected).isNotNull(),
                () -> assertThat(rejected.reason()).isEqualTo(StartFailure.ARGUMENT_REJECTED),
                () -> assertThat(rejected.detail())
                        .isEqualTo("program path contains a character cmd.exe interprets"));
    }

    @Test
    @DisplayName("Windows command validation enforces the exact limit and round-trips legacy arguments")
    void validatesWindowsCommandLines() {
        final Path program = Path.of("C:\\x.exe");
        final List<String> legacyArguments = List.of("a\"b", "a\\\"b", "\"x\"", "C:\\my dir\\", "");
        final List<String> launchArguments = JdkWindowsQuoting.launchArguments(legacyArguments, true);
        final int prefixLength = "C:\\x.exe ".length();
        final String atLimit = "a".repeat(WindowsCommandLine.MAX_COMMAND_LINE_LENGTH - prefixLength);
        final String overLimit = atLimit + 'a';
        final StartFailures.Failure tooLong = StartFailures.validateWindowsCommandLine(
                program,
                List.of(overLimit),
                JdkWindowsQuoting.launchArguments(List.of(overLimit), true),
                true,
                false);
        assertAll(
                () -> assertThat(StartFailures.validateWindowsCommandLine(
                        program, legacyArguments, launchArguments, true, false)).isNull(),
                () -> assertThat(StartFailures.validateWindowsCommandLine(
                        program,
                        List.of(atLimit),
                        JdkWindowsQuoting.launchArguments(List.of(atLimit), true),
                        true,
                        false)).isNull(),
                () -> assertThat(tooLong.reason()).isEqualTo(StartFailure.COMMAND_TOO_LONG),
                () -> assertThat(tooLong.detail())
                        .isEqualTo("command line is 32767 characters; the limit is 32766"));
    }

    @Test
    @DisplayName("Windows batch command validation applies the shorter cmd.exe limit")
    void validatesWindowsShellCommandLength() {
        final Path program = Path.of("C:\\run.bat");
        final int prefixLength = "C:\\run.bat ".length();
        final String atLimit = "a".repeat(8_191 - prefixLength);
        final String overLimit = atLimit + 'a';
        final StartFailures.Failure rejected = StartFailures.validateWindowsCommandLine(
                program,
                List.of(overLimit),
                JdkWindowsQuoting.launchArguments(List.of(overLimit), true),
                true,
                true);
        assertAll(
                () -> assertThat(StartFailures.validateWindowsCommandLine(
                        program,
                        List.of(atLimit),
                        JdkWindowsQuoting.launchArguments(List.of(atLimit), true),
                        true,
                        true)).isNull(),
                () -> assertThat(rejected.reason()).isEqualTo(StartFailure.COMMAND_TOO_LONG),
                () -> assertThat(rejected.detail())
                        .isEqualTo("command line is 8192 characters; the cmd.exe limit is 8191"));
    }

    @Test
    @DisplayName("strict Windows command validation converts JDK and parse corruption to safe argument failures")
    void rejectsStrictModeCorruption() {
        final Path program = Path.of("C:\\x.exe");
        final StartFailures.Failure changed = StartFailures.validateWindowsCommandLine(
                program, List.of("\"x\""), List.of("\"x\""), false, false);
        final StartFailures.Failure rejected = StartFailures.validateWindowsCommandLine(
                program, List.of("\"a\"b\""), List.of("\"a\"b\""), false, false);
        assertAll(
                () -> assertThat(changed.reason()).isEqualTo(StartFailure.ARGUMENT_REJECTED),
                () -> assertThat(changed.detail())
                        .isEqualTo("argument 0 cannot be passed on the Windows command line unchanged"),
                () -> assertThat(rejected.reason()).isEqualTo(StartFailure.ARGUMENT_REJECTED),
                () -> assertThat(rejected.detail())
                        .isEqualTo("argument 0 has an embedded quote the JDK rejects"),
                () -> assertThat(StartFailures.validateWindowsCommandLine(
                        Path.of("C:\\run.bat"), List.of("\"x\""), List.of("\"x\""), false, true)).isNull());
    }

    @Test
    @DisplayName("shell-script refusal has a fixed exhaustive-switch detail")
    void describesShellScriptRefusal() {
        assertThat(StartFailures.detail(
                StartFailure.SHELL_SCRIPT_REFUSED,
                new IOException("CreateProcess error=193, failure")))
                .isEqualTo("the program is a Windows batch script");
    }

    /**
     * Classifies one synthetic launch message.
     *
     * @param message exception message
     * @return stable reason
     */
    @NotNull
    private static StartFailure classify(@NotNull final String message) {
        return StartFailures.classify(new IOException(message));
    }
}
