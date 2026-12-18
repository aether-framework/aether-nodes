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
import de.splatgames.aether.nodes.process.internal.OsFamily;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;

/**
 * Holds the immutable settled result of one attempted external-program execution.
 *
 * <p>A launch failure has pid {@code -1}, zero elapsed time, empty capture, and a fallback program path. A started run
 * distinguishes direct child exit from timeout, cancellation, and output-cap termination through {@link #outcome()}.
 * Diagnostics are built eagerly in deterministic outcome-then-survivor order. Signal guesses are POSIX conventions, not
 * proof that a signal caused an exit.
 *
 * <p>Instances deliberately retain identity equality. They are immutable and thread-safe; arrays inside captures and
 * all
 * collections are protected by defensive copies or unmodifiable snapshots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see RunningProcess#await(de.splatgames.aether.nodes.control.Cancellation)
 */
public final class ExecResult {

    /**
     * Maximum compact description length.
     */
    private static final int MAX_TO_STRING = 1_024;

    /**
     * Original immutable command.
     */
    @NotNull
    private final Command command;

    /**
     * Absolute resolved path or unresolved fallback.
     */
    @NotNull
    private final Path resolvedProgram;

    /**
     * Settled outcome.
     */
    @NotNull
    private final ExecOutcome outcome;

    /**
     * Bounded standard-output capture.
     */
    @NotNull
    private final Captured stdout;

    /**
     * Bounded standard-error capture.
     */
    @NotNull
    private final Captured stderr;

    /**
     * Monotonic elapsed duration.
     */
    @NotNull
    private final Duration elapsed;

    /**
     * Direct child pid or {@code -1}.
     */
    private final long pid;

    /**
     * Whether post-exit pipe holders were found and signalled.
     */
    private final boolean killedLingeringDescendants;

    /**
     * Whether capture stopped before end-of-stream.
     */
    private final boolean streamsDetached;

    /**
     * Failed resolver candidates.
     */
    @NotNull
    private final List<Path> candidates;

    /**
     * Eager deterministic diagnostics.
     */
    @NotNull
    private final List<Diagnostic> diagnostics;

    /**
     * Creates one complete settled result and eagerly builds its diagnostics.
     *
     * @param command original command
     * @param resolvedProgram resolved path or unresolved fallback
     * @param outcome final outcome
     * @param stdout standard-output capture
     * @param stderr standard-error capture
     * @param elapsed monotonic elapsed duration
     * @param pid direct child pid or {@code -1}
     * @param killedLingeringDescendants whether lingering writers were signalled
     * @param streamsDetached whether capture detached before EOF
     * @param candidates failed resolver candidates
     * @param limits execution limits used for diagnostics
     * @throws NullPointerException if a reference argument or candidate is {@code null}
     * @throws IllegalArgumentException if {@code pid} is below {@code -1} or {@code elapsed} is negative
     */
    ExecResult(@NotNull final Command command,
            @NotNull final Path resolvedProgram,
            @NotNull final ExecOutcome outcome,
            @NotNull final Captured stdout,
            @NotNull final Captured stderr,
            @NotNull final Duration elapsed,
            final long pid,
            final boolean killedLingeringDescendants,
            final boolean streamsDetached,
            @NotNull final List<Path> candidates,
            @NotNull final ExecLimits limits) {
        this.command = Objects.requireNonNull(command, "command");
        this.resolvedProgram = Objects.requireNonNull(resolvedProgram, "resolvedProgram");
        this.outcome = Objects.requireNonNull(outcome, "outcome");
        this.stdout = Objects.requireNonNull(stdout, "stdout");
        this.stderr = Objects.requireNonNull(stderr, "stderr");
        this.elapsed = Objects.requireNonNull(elapsed, "elapsed");
        if (elapsed.isNegative()) {
            throw new IllegalArgumentException("elapsed must not be negative: " + elapsed);
        }
        if (pid < -1L) {
            throw new IllegalArgumentException("pid must be -1 or non-negative: " + pid);
        }
        this.pid = pid;
        this.killedLingeringDescendants = killedLingeringDescendants;
        this.streamsDetached = streamsDetached;
        this.candidates = List.copyOf(candidates);
        this.diagnostics = ExecDiagnostics.build(
                this.command,
                this.resolvedProgram,
                this.outcome,
                this.stderr,
                this.candidates,
                Objects.requireNonNull(limits, "limits"));
    }

    /**
     * Returns the original command value.
     *
     * @return the immutable command
     */
    @NotNull
    @Contract(pure = true)
    public Command command() {
        return this.command;
    }

    /**
     * Returns the selected executable or unresolved fallback path.
     *
     * @return an absolute normalized path for a started run; fallback path for a resolution failure
     */
    @NotNull
    @Contract(pure = true)
    public Path resolvedProgram() {
        return this.resolvedProgram;
    }

    /**
     * Returns the final launch or execution outcome.
     *
     * @return the immutable outcome
     */
    @NotNull
    @Contract(pure = true)
    public ExecOutcome outcome() {
        return this.outcome;
    }

    /**
     * Returns bounded standard-output bytes and the complete count.
     *
     * @return the immutable capture
     */
    @NotNull
    @Contract(pure = true)
    public Captured stdout() {
        return this.stdout;
    }

    /**
     * Returns bounded standard-error bytes and the complete count.
     *
     * @return the immutable capture
     */
    @NotNull
    @Contract(pure = true)
    public Captured stderr() {
        return this.stderr;
    }

    /**
     * Returns monotonic time from immediately before launch to observed exit or abandoned-root settlement.
     *
     * @return zero for a launch failure, otherwise a non-negative duration
     */
    @NotNull
    @Contract(pure = true)
    public Duration elapsed() {
        return this.elapsed;
    }

    /**
     * Returns the direct child process id.
     *
     * @return the non-negative pid, or {@code -1} when no process started
     */
    @Contract(pure = true)
    public long pid() {
        return this.pid;
    }

    /**
     * Reports whether Linux pipe-holder discovery found and signalled post-exit writers.
     *
     * @return {@code true} when at least one lingering pipe holder was passed to termination
     */
    @Contract(pure = true)
    public boolean killedLingeringDescendants() {
        return this.killedLingeringDescendants;
    }

    /**
     * Reports whether capture froze before pumps reached end-of-stream.
     *
     * @return {@code true} when unknown or surviving writers required detachment
     */
    @Contract(pure = true)
    public boolean streamsDetached() {
        return this.streamsDetached;
    }

    /**
     * Returns paths tried for a not-found or not-executable resolution failure.
     *
     * @return immutable ordered candidates, otherwise an empty list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Path> candidates() {
        return this.candidates;
    }

    /**
     * Reports whether the direct child exited with code zero without a Nodes termination decision.
     *
     * @return {@code true} only for {@code Exited(0)}
     */
    @Contract(pure = true)
    public boolean succeeded() {
        return this.outcome instanceof ExecOutcome.Exited exited && exited.code() == 0;
    }

    /**
     * Interprets conventional POSIX exit codes from 129 through 192 as signals 1 through 64.
     *
     * <p>Windows always returns empty. Timeout, cancellation, and output-cap outcomes return empty even when the
     * operating
     * system ultimately used a signal.
     *
     * @return the guessed signal number, or empty when the convention does not apply
     */
    @NotNull
    @Contract(pure = true)
    public OptionalInt signalGuess() {
        return this.signalGuess(OsFamily.current());
    }

    /**
     * Applies the signal convention with explicit platform semantics for deterministic tests.
     *
     * @param os operating-system family
     * @return the guessed signal number, or empty
     * @throws NullPointerException if {@code os} is {@code null}
     */
    @NotNull
    OptionalInt signalGuess(@NotNull final OsFamily os) {
        Objects.requireNonNull(os, "os");
        if (os.isWindows() || !(this.outcome instanceof ExecOutcome.Exited exited)) {
            return OptionalInt.empty();
        }
        final int code = exited.code();
        return code >= 129 && code <= 192 ? OptionalInt.of(code - 128) : OptionalInt.empty();
    }

    /**
     * Returns diagnostics in outcome-then-survivor order.
     *
     * <p>A launch failure reports {@code AN0780}, timeout {@code AN0781}, output overflow {@code AN0782}, and non-zero
     * direct exit {@code AN0784}. A positive survivor count appends warning {@code AN0783}. Successful exit and
     * survivor-
     * free cancellation return an empty list.
     *
     * @return an immutable eagerly built list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Diagnostic> diagnostics() {
        return this.diagnostics;
    }

    /**
     * Returns a bounded metadata description without captured output contents.
     *
     * @return text of at most 1,024 UTF-16 units
     */
    @NotNull
    @Override
    public String toString() {
        final String text = "ExecResult[pid=" + this.pid + ", command=" + this.command + ", outcome=" + this.outcome
                + ", elapsed=" + this.elapsed + ", stdout=" + this.stdout + ", stderr=" + this.stderr
                + ", killedLingeringDescendants=" + this.killedLingeringDescendants
                + ", streamsDetached=" + this.streamsDetached + ']';
        return text.length() <= MAX_TO_STRING ? text : text.substring(0, MAX_TO_STRING - 3) + "...";
    }
}
