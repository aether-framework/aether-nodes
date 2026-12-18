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

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies settled-result convenience methods, signal guesses, and diagnostic ordering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExecResultTest {

    @Test
    @DisplayName("success requires direct exit zero and cancellation without survivors has no diagnostics")
    void identifiesSuccessAndQuietCancellation() {
        final ExecResult success = result(new ExecOutcome.Exited(0));
        final ExecResult cancelled = result(new ExecOutcome.Cancelled(0));
        assertAll(
                () -> assertThat(success.succeeded()).isTrue(),
                () -> assertThat(success.diagnostics()).isEmpty(),
                () -> assertThat(cancelled.succeeded()).isFalse(),
                () -> assertThat(cancelled.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("survivor warning follows timeout and is the only cancelled diagnostic")
    void ordersSurvivorDiagnostic() {
        final ExecResult timeout = result(new ExecOutcome.TimedOut(Duration.ofSeconds(2), 2));
        final ExecResult cancelled = result(new ExecOutcome.Cancelled(1));
        assertAll(
                () -> assertThat(timeout.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("AN0781", "AN0783"),
                () -> assertThat(cancelled.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("AN0783"));
    }

    @Test
    @DisplayName("POSIX signal guesses cover exactly exit codes 129 through 192")
    void guessesSignals() {
        assertAll(
                () -> assertThat(result(new ExecOutcome.Exited(137)).signalGuess(OsFamily.LINUX))
                        .hasValue(9),
                () -> assertThat(result(new ExecOutcome.Exited(129)).signalGuess(OsFamily.LINUX))
                        .hasValue(1),
                () -> assertThat(result(new ExecOutcome.Exited(192)).signalGuess(OsFamily.LINUX))
                        .hasValue(64),
                () -> assertThat(result(new ExecOutcome.Exited(128)).signalGuess(OsFamily.LINUX))
                        .isEmpty(),
                () -> assertThat(result(new ExecOutcome.Exited(193)).signalGuess(OsFamily.LINUX))
                        .isEmpty(),
                () -> assertThat(result(new ExecOutcome.Exited(137)).signalGuess(OsFamily.WINDOWS))
                        .isEmpty(),
                () -> assertThat(result(new ExecOutcome.TimedOut(Duration.ofSeconds(1), 0)).signalGuess(OsFamily.LINUX))
                        .isEmpty());
    }

    @Test
    @DisplayName("failed launch retains candidates and diagnostics never expose a redacted argument")
    void retainsCandidatesWithoutSecrets() {
        final Command command = Command.of("tool", "--token", "s3cret").withRedactedArgument(1);
        final List<Path> candidates = List.of(Path.of("/a/tool"), Path.of("/b/tool"));
        final ExecResult result = new ExecResult(
                command,
                Path.of("tool"),
                new ExecOutcome.FailedToStart(StartFailure.PROGRAM_NOT_FOUND, "program not found in 2 locations"),
                Captured.EMPTY,
                Captured.EMPTY,
                Duration.ZERO,
                -1,
                false,
                false,
                candidates,
                ExecLimits.defaults());
        assertAll(
                () -> assertThat(result.candidates()).containsExactlyElementsOf(candidates),
                () -> assertThat(result.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("AN0780"),
                () -> assertThat(result.diagnostics().getFirst().message().toPlainString())
                        .doesNotContain("s3cret"),
                () -> assertThat(result.toString()).doesNotContain("s3cret"));
    }

    @Test
    @DisplayName("stderr notes replace a redacted argument echoed by the child")
    void redactsArgumentsEchoedToStderr() {
        final Command command = Command.of("tool", "--token", "s3cret").withRedactedArgument(1);
        final byte[] stderr = "bad token s3cret\n".getBytes(StandardCharsets.UTF_8);
        final ExecResult result = new ExecResult(
                command,
                Path.of("tool"),
                new ExecOutcome.Exited(1),
                Captured.EMPTY,
                new Captured(stderr, new byte[0], stderr.length),
                Duration.ofMillis(1),
                42,
                false,
                false,
                List.of(),
                ExecLimits.defaults());
        assertThat(result.diagnostics().getFirst().notes().getFirst().message().toPlainString())
                .contains("<redacted>")
                .doesNotContain("s3cret");
    }

    /**
     * Creates one ordinary started-result shape for an outcome.
     *
     * @param outcome outcome under test
     * @return immutable result
     */
    @NotNull
    private static ExecResult result(@NotNull final ExecOutcome outcome) {
        return new ExecResult(
                Command.of("tool"),
                Path.of("/usr/bin/tool"),
                outcome,
                Captured.EMPTY,
                Captured.EMPTY,
                Duration.ofMillis(1),
                42,
                false,
                false,
                List.of(),
                ExecLimits.defaults());
    }
}
