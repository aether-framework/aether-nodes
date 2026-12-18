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

import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * Creates settled execution values for process-free tests in sibling packages.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ExecResults {

    /**
     * Prevents construction of the fixture utility.
     */
    private ExecResults() {
    }

    /**
     * Creates a direct-exit result with complete UTF-8 captures.
     *
     * @param command source command
     * @param code direct exit code
     * @param stdout complete standard output
     * @param stderr complete standard error
     * @return a settled fixture result
     * @throws NullPointerException if a reference argument is {@code null}
     */
    @NotNull
    public static ExecResult exited(@NotNull final Command command,
            final int code,
            @NotNull final String stdout,
            @NotNull final String stderr) {
        Objects.requireNonNull(stdout, "stdout");
        return result(command, new ExecOutcome.Exited(code), stdout, stderr);
    }

    /**
     * Creates a settled result with empty stdout and complete UTF-8 stderr.
     *
     * @param command source command
     * @param outcome settled outcome
     * @param stderr complete standard error
     * @return a settled fixture result
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static ExecResult of(@NotNull final Command command,
            @NotNull final ExecOutcome outcome,
            @NotNull final String stderr) {
        return result(command, outcome, "", stderr);
    }

    /**
     * Creates a direct-exit result whose standard-error capture has an omitted middle range.
     *
     * @param command source command
     * @param code direct exit code
     * @param head retained leading standard-error text
     * @param tail retained trailing standard-error text
     * @param totalBytes complete standard-error byte count
     * @return a settled fixture result with a truncated standard-error capture
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code totalBytes} cannot contain the UTF-8 retained ranges
     */
    @NotNull
    public static ExecResult truncatedStderr(@NotNull final Command command,
            final int code,
            @NotNull final String head,
            @NotNull final String tail,
            final long totalBytes) {
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(head, "head");
        Objects.requireNonNull(tail, "tail");
        final byte[] headBytes = head.getBytes(StandardCharsets.UTF_8);
        final byte[] tailBytes = tail.getBytes(StandardCharsets.UTF_8);
        final ExecOutcome outcome = new ExecOutcome.Exited(code);
        return new ExecResult(
                command,
                Path.of(command.program()),
                outcome,
                new Captured(new byte[0], new byte[0], 0L),
                new Captured(headBytes, tailBytes, totalBytes),
                Duration.ZERO,
                1L,
                false,
                false,
                List.of(),
                ExecLimits.defaults());
    }

    /**
     * Builds the package-private execution value with complete captures.
     *
     * @param command source command
     * @param outcome settled outcome
     * @param stdout complete standard output
     * @param stderr complete standard error
     * @return a settled fixture result
     */
    @NotNull
    private static ExecResult result(@NotNull final Command command,
            @NotNull final ExecOutcome outcome,
            @NotNull final String stdout,
            @NotNull final String stderr) {
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(stdout, "stdout");
        Objects.requireNonNull(stderr, "stderr");
        final byte[] stdoutBytes = stdout.getBytes(StandardCharsets.UTF_8);
        final byte[] stderrBytes = stderr.getBytes(StandardCharsets.UTF_8);
        return new ExecResult(
                command,
                Path.of(command.program()),
                outcome,
                new Captured(stdoutBytes, new byte[0], stdoutBytes.length),
                new Captured(stderrBytes, new byte[0], stderrBytes.length),
                Duration.ZERO,
                outcome instanceof ExecOutcome.FailedToStart ? -1L : 1L,
                false,
                false,
                List.of(),
                ExecLimits.defaults());
    }
}
