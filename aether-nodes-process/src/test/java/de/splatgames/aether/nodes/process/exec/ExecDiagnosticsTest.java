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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies literal execution diagnostic messages and bounded notes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExecDiagnosticsTest {

    @Test
    @DisplayName("duration formatting uses whole seconds only when exact")
    void formatsDurations() {
        assertAll(
                () -> assertThat(ExecDiagnostics.formatDuration(Duration.ofNanos(500_000))).isEqualTo("500 µs"),
                () -> assertThat(ExecDiagnostics.formatDuration(Duration.ofMillis(1))).isEqualTo("1 ms"),
                () -> assertThat(ExecDiagnostics.formatDuration(Duration.ofMillis(999))).isEqualTo("999 ms"),
                () -> assertThat(ExecDiagnostics.formatDuration(Duration.ofMillis(1_000))).isEqualTo("1 s"),
                () -> assertThat(ExecDiagnostics.formatDuration(Duration.ofMillis(1_500))).isEqualTo("1500 ms"),
                () -> assertThat(ExecDiagnostics.formatDuration(Duration.ofSeconds(60))).isEqualTo("60 s"));
    }

    @Test
    @DisplayName("timeout, output, survivor, and exit messages are literal and ordered")
    void buildsOutcomeMessages() {
        final List<Diagnostic> timeout = build(new ExecOutcome.TimedOut(Duration.ofSeconds(60), 2));
        final List<Diagnostic> output = ExecDiagnostics.build(
                Command.of("tool"),
                Path.of("tool"),
                new ExecOutcome.OutputLimitExceeded(10_001, 0),
                Captured.EMPTY,
                List.of(),
                ExecLimits.defaults().withMaxOutputBytes(1_048_576));
        final List<Diagnostic> exit = build(new ExecOutcome.Exited(3));
        assertAll(
                () -> assertThat(timeout).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("AN0781", "AN0783"),
                () -> assertThat(timeout.get(0).message().toPlainString())
                        .isEqualTo("`tool` did not finish within 60 s and was terminated"),
                () -> assertThat(timeout.get(1).message().toPlainString())
                        .isEqualTo("2 processes started by `tool` could not be terminated"),
                () -> assertThat(output.getFirst().message().toPlainString())
                        .isEqualTo("`tool` produced more than 1048576 bytes of output and was terminated"),
                () -> assertThat(exit.getFirst().message().toPlainString())
                        .isEqualTo("`tool` exited with code 3"));
    }

    @Test
    @DisplayName("exit failure notes preserve Unicode code point boundaries when trimming stderr")
    void preservesSurrogatePairsAtStderrNoteBoundary() {
        final String faces = "\uD83D\uDE00".repeat(1_200);
        final byte[] bytes = faces.getBytes(StandardCharsets.UTF_8);
        final Captured captured = new Captured(bytes, new byte[0], bytes.length);
        final String note = ExecDiagnostics.build(
                        Command.of("tool"),
                        Path.of("tool"),
                        new ExecOutcome.Exited(1),
                        captured,
                        List.of(),
                        ExecLimits.defaults())
                .getFirst().notes().getFirst().message().toPlainString();
        final String body = note.substring("stderr ended with:\n".length());
        assertAll(
                () -> assertThat(note).hasSizeLessThanOrEqualTo(2_048),
                () -> assertThat(Character.isLowSurrogate(body.charAt(0))).isFalse());
    }

    @Test
    @DisplayName("launch candidate notes list sixteen paths and summarize the remainder")
    void boundsCandidateNote() {
        final List<Path> candidates = new ArrayList<>();
        for (int index = 0; index < 20; index++) {
            candidates.add(Path.of("/p" + index, "clang"));
        }
        final List<Diagnostic> diagnostics = ExecDiagnostics.build(
                Command.of("clang"),
                Path.of("clang"),
                new ExecOutcome.FailedToStart(StartFailure.PROGRAM_NOT_FOUND, "program not found in 20 locations"),
                Captured.EMPTY,
                candidates,
                ExecLimits.defaults());
        assertAll(
                () -> assertThat(diagnostics.getFirst().message().toPlainString())
                        .isEqualTo("cannot start `clang`: program not found in 20 locations"),
                () -> assertThat(diagnostics.getFirst().notes().getFirst().message().toPlainString())
                        .startsWith("searched: " + Path.of("/p0/clang") + ", " + Path.of("/p1/clang"))
                        .endsWith(Path.of("/p15/clang") + ", and 4 more"));
    }

    @Test
    @DisplayName("exit failure notes keep only the final sixteen stderr lines within 2048 characters")
    void boundsStderrNote() {
        final StringBuilder stderr = new StringBuilder();
        for (int index = 0; index < 20; index++) {
            stderr.append("line-").append(index).append('-').append("x".repeat(150)).append('\n');
        }
        final byte[] bytes = stderr.toString().getBytes(StandardCharsets.UTF_8);
        final Captured captured = new Captured(bytes, new byte[0], bytes.length);
        final String note = ExecDiagnostics.build(
                        Command.of("tool"),
                        Path.of("tool"),
                        new ExecOutcome.Exited(1),
                        captured,
                        List.of(),
                        ExecLimits.defaults())
                .getFirst().notes().getFirst().message().toPlainString();
        assertAll(
                () -> assertThat(note).startsWith("stderr ended with:\n"),
                () -> assertThat(note).contains("line-19-").doesNotContain("line-0-"),
                () -> assertThat(note.length()).isLessThanOrEqualTo(2_048));
    }

    @Test
    @DisplayName("batch-script refusal adds the trusted-script help and other start failures do not")
    void addsShellScriptHelp() {
        final Diagnostic refused = build(new ExecOutcome.FailedToStart(
                StartFailure.SHELL_SCRIPT_REFUSED,
                "tool.bat is a Windows batch script, which cmd.exe would run with reinterpreted arguments")).getFirst();
        final Diagnostic rejected = build(new ExecOutcome.FailedToStart(
                StartFailure.ARGUMENT_REJECTED,
                "argument 0 contains a character cmd.exe interprets")).getFirst();
        assertAll(
                () -> assertThat(refused.notes()).hasSize(1),
                () -> assertThat(refused.notes().getFirst().kind()).isEqualTo(NoteKind.HELP),
                () -> assertThat(refused.notes().getFirst().message().toPlainString()).isEqualTo(
                        "run a program instead of a batch script, or call "
                                + "Command.allowWindowsShellScript() for a trusted script"),
                () -> assertThat(rejected.notes()).isEmpty());
    }

    /**
     * Builds diagnostics with a common program and default limits.
     *
     * @param outcome outcome under test
     * @return immutable diagnostics
     */
    @NotNull
    private static List<Diagnostic> build(@NotNull final ExecOutcome outcome) {
        return ExecDiagnostics.build(
                Command.of("tool"),
                Path.of("tool"), outcome, Captured.EMPTY, List.of(), ExecLimits.defaults());
    }
}
