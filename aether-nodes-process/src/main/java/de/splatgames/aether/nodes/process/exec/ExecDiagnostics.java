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
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Builds locationless execution diagnostics without exposing command payloads or environment values.
 *
 * <p>Outcome diagnostics precede the optional survivor warning. Candidate and stderr notes are bounded so a diagnostic
 * remains safe to render after an adversarial child run.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExecDiagnostics {

    /**
     * Maximum search candidates included in one note.
     */
    private static final int MAX_CANDIDATES = 16;

    /**
     * Maximum stderr lines included in an exit-failure note.
     */
    private static final int MAX_STDERR_LINES = 16;

    /**
     * Maximum complete stderr note length.
     */
    private static final int MAX_STDERR_NOTE_CHARS = 2_048;

    /**
     * Prevents construction of the static utility.
     */
    private ExecDiagnostics() {
    }

    /**
     * Builds the stable diagnostic sequence for one settled execution.
     *
     * @param command original command, including its redaction policy
     * @param resolvedProgram resolved path or unresolved fallback
     * @param outcome final execution outcome
     * @param stderr bounded standard-error capture
     * @param candidates failed resolution candidates
     * @param limits execution limits used for diagnostic configuration values
     * @return an immutable list in outcome-then-survivor order
     * @throws NullPointerException if an argument or candidate is {@code null}
     */
    @NotNull
    static List<Diagnostic> build(@NotNull final Command command,
            @NotNull final Path resolvedProgram,
            @NotNull final ExecOutcome outcome,
            @NotNull final Captured stderr,
            @NotNull final List<Path> candidates,
            @NotNull final ExecLimits limits) {
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(resolvedProgram, "resolvedProgram");
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(stderr, "stderr");
        Objects.requireNonNull(candidates, "candidates");
        Objects.requireNonNull(limits, "limits");
        final String program = programName(resolvedProgram);
        final List<Diagnostic> diagnostics = new ArrayList<>(2);
        switch (outcome) {
            case ExecOutcome.FailedToStart failed -> diagnostics.add(failed(program, failed, candidates));
            case ExecOutcome.TimedOut timedOut -> diagnostics.add(Diagnostic.builder(
                            ExecCodes.TIMED_OUT,
                            ExecCodes.TIMED_OUT.template().bind(
                                    Arg.code("program", program),
                                    Arg.text("timeout", formatDuration(timedOut.after()))))
                    .build());
            case ExecOutcome.OutputLimitExceeded _ -> diagnostics.add(Diagnostic.builder(
                            ExecCodes.OUTPUT_LIMIT_EXCEEDED,
                            ExecCodes.OUTPUT_LIMIT_EXCEEDED.template().bind(
                                    Arg.code("program", program),
                                    Arg.number("limit", limits.maxOutputBytes())))
                    .build());
            case ExecOutcome.Exited exited -> {
                if (exited.code() != 0) {
                    final Diagnostic.Builder builder = Diagnostic.builder(
                            ExecCodes.EXIT_FAILURE,
                            ExecCodes.EXIT_FAILURE.template().bind(
                                    Arg.code("program", program),
                                    Arg.number("code", exited.code())));
                    final String note = stderrNote(stderr, command);
                    final Diagnostic.Builder withNote = note.isEmpty() ? builder : builder.note(note);
                    diagnostics.add(withNote.build());
                }
            }
            case ExecOutcome.Cancelled _ -> {
                // Cancellation itself is represented by the outcome rather than an error diagnostic.
            }
        }
        final int leftAlive = leftAlive(outcome);
        if (leftAlive > 0) {
            diagnostics.add(Diagnostic.builder(
                            ExecCodes.PROCESSES_LEFT_ALIVE,
                            ExecCodes.PROCESSES_LEFT_ALIVE.template().bind(
                                    Arg.count("count", leftAlive, "process", "processes"),
                                    Arg.code("program", program)))
                    .help("in a container, run an init process that reaps orphans, for example "
                            + "docker run --init or tini")
                    .build());
        }
        return List.copyOf(diagnostics);
    }

    /**
     * Formats a duration without locale-dependent units or grouping.
     *
     * @param duration non-negative duration representable in milliseconds
     * @return exact seconds, milliseconds, microseconds, or nanoseconds with a locale-free unit
     * @throws NullPointerException if {@code duration} is {@code null}
     */
    @NotNull
    static String formatDuration(@NotNull final Duration duration) {
        Objects.requireNonNull(duration, "duration");
        final long nanoseconds = duration.toNanos();
        if (nanoseconds % 1_000_000_000L == 0L) {
            return nanoseconds / 1_000_000_000L + " s";
        }
        if (nanoseconds % 1_000_000L == 0L) {
            return nanoseconds / 1_000_000L + " ms";
        }
        if (nanoseconds % 1_000L == 0L) {
            return nanoseconds / 1_000L + " µs";
        }
        return nanoseconds + " ns";
    }

    /**
     * Builds a launch diagnostic and its bounded candidate note when resolution was involved.
     *
     * @param program safe program file name
     * @param failed launch outcome
     * @param candidates attempted candidates
     * @return the launch diagnostic
     */
    @NotNull
    private static Diagnostic failed(@NotNull final String program,
            @NotNull final ExecOutcome.FailedToStart failed,
            @NotNull final List<Path> candidates) {
        final Diagnostic.Builder builder = Diagnostic.builder(
                ExecCodes.FAILED_TO_START,
                ExecCodes.FAILED_TO_START.template().bind(
                        Arg.code("program", program),
                        Arg.text("reason", failed.detail())));
        final boolean includeCandidates = (failed.reason() == StartFailure.PROGRAM_NOT_FOUND
                || failed.reason() == StartFailure.NOT_EXECUTABLE) && !candidates.isEmpty();
        final Diagnostic.Builder withNote = includeCandidates ? builder.note(candidateNote(candidates)) : builder;
        final Diagnostic.Builder withHelp = failed.reason() == StartFailure.SHELL_SCRIPT_REFUSED
                ? withNote.help("run a program instead of a batch script, or call "
                        + "Command.allowWindowsShellScript() for a trusted script")
                : withNote;
        return withHelp.build();
    }

    /**
     * Renders at most the first sixteen attempted paths and an omitted count.
     *
     * @param candidates ordered attempted paths
     * @return the bounded search note
     */
    @NotNull
    private static String candidateNote(@NotNull final List<Path> candidates) {
        final StringBuilder note = new StringBuilder("searched: ");
        final int shown = Math.min(MAX_CANDIDATES, candidates.size());
        for (int index = 0; index < shown; index++) {
            if (index > 0) {
                note.append(", ");
            }
            note.append(Objects.requireNonNull(candidates.get(index), "candidates contains null"));
        }
        if (shown < candidates.size()) {
            note.append(", and ").append(candidates.size() - shown).append(" more");
        }
        return note.toString();
    }

    /**
     * Keeps the last bounded lines and characters of decoded stderr.
     *
     * <p>{@code StderrText.note} in the isolation package applies the same boundary-safe shape with larger
     * worker-specific limits.
     *
     * @param stderr bounded standard-error capture
     * @param command command whose redacted arguments must not enter the note
     * @return an empty string for empty stderr, otherwise the bounded note
     */
    @NotNull
    private static String stderrNote(@NotNull final Captured stderr, @NotNull final Command command) {
        if (stderr.totalBytes() == 0L) {
            return "";
        }
        final List<String> lines = stderr.utf8().lines().toList();
        final int first = Math.max(0, lines.size() - MAX_STDERR_LINES);
        final String body = redact(String.join("\n", lines.subList(first, lines.size())), command);
        final String prefix = "stderr ended with:\n";
        final int allowed = MAX_STDERR_NOTE_CHARS - prefix.length();
        int start = Math.max(0, body.length() - allowed);
        if (start > 0 && Character.isLowSurrogate(body.charAt(start))
                && Character.isHighSurrogate(body.charAt(start - 1))) {
            start++;
        }
        return prefix + body.substring(start);
    }

    /**
     * Replaces literal redacted arguments in child-provided stderr before diagnostics render them.
     *
     * @param text child-provided note body
     * @param command command that selected redacted argument indices
     * @return note body without literal redacted argument values
     */
    @NotNull
    private static String redact(@NotNull final String text, @NotNull final Command command) {
        String result = text;
        final List<String> arguments = command.arguments();
        for (int index = 0; index < arguments.size(); index++) {
            if (command.isRedacted(index) && !arguments.get(index).isEmpty()) {
                result = result.replace(arguments.get(index), "<redacted>");
            }
        }
        return result;
    }

    /**
     * Returns the survivor count from outcomes that carry one.
     *
     * @param outcome settled outcome
     * @return zero or the stored count
     */
    private static int leftAlive(@NotNull final ExecOutcome outcome) {
        return switch (outcome) {
            case ExecOutcome.TimedOut timedOut -> timedOut.leftAlive();
            case ExecOutcome.Cancelled cancelled -> cancelled.leftAlive();
            case ExecOutcome.OutputLimitExceeded exceeded -> exceeded.leftAlive();
            case ExecOutcome.Exited _, ExecOutcome.FailedToStart _ -> 0;
        };
    }

    /**
     * Derives a safe display name from a resolved or fallback path.
     *
     * @param path program path
     * @return file name when present, otherwise complete path text
     */
    @NotNull
    private static String programName(@NotNull final Path path) {
        final Path fileName = path.getFileName();
        return fileName == null ? path.toString() : fileName.toString();
    }
}
