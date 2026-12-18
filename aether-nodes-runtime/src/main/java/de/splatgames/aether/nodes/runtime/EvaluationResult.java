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

package de.splatgames.aether.nodes.runtime;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Describes the complete outcome of one evaluator run.
 *
 * <p>The four permitted outcomes are frozen so callers can use an exhaustive type-pattern switch. Completed values,
 * aborts and failures are retained by identity. Evaluator notices describe the run machinery, such as an unavailable
 * heap guard, and never contain a language's own diagnostics.
 *
 * <h2>Diagnostics</h2>
 * {@link #toDiagnostic()} returns only the primary outcome diagnostic. {@link #diagnostics()} returns that diagnostic,
 * then {@code AN0663} when guest code intercepted an abort, then evaluator notices in their original order.
 * Conversions create fresh diagnostics where needed.
 *
 * <h2>Fail-fast conversion</h2>
 * {@link #valueOrThrow()} returns a completed value, rethrows {@link CancelledException#shared()} for cancellation, and
 * otherwise throws an {@link EvaluationFailedException} retaining the exact result.
 *
 * <h2>Thread safety</h2>
 * Outcome records are immutable and safe to share when the retained value, abort or failure is safe to share.
 *
 * @param <R> completed value type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Evaluator
 * @see EvaluationFailedException
 */
public sealed interface EvaluationResult<R>
        permits EvaluationResult.Completed, EvaluationResult.Aborted,
                EvaluationResult.Failed, EvaluationResult.Unresponsive {

    /**
     * Returns evaluator notices about the run itself.
     *
     * @return the immutable notices in encounter order
     */
    @NotNull
    DiagnosticList notices();

    /**
     * Converts the primary outcome to one diagnostic.
     *
     * @return {@code null} for completion, the abort diagnostic, {@code AN0660} for failure, or {@code AN0661} for an
     *         unresponsive evaluation
     */
    @Nullable
    @Contract(pure = true)
    default Diagnostic toDiagnostic() {
        if (this instanceof Completed<?>) {
            return null;
        }
        if (this instanceof final Aborted<?> aborted) {
            return aborted.abort().toDiagnostic();
        }
        if (this instanceof final Failed<?> failed) {
            return failureDiagnostic(failed.failure());
        }
        final Unresponsive<?> unresponsive = (Unresponsive<?>) this;
        return unresponsiveDiagnostic(unresponsive.grace(), unresponsive.reason());
    }

    /**
     * Returns all framework diagnostics associated with the outcome.
     *
     * <p>Ordering is the primary outcome, an intercepted-abort diagnostic when applicable, then notices. A completed
     * result with no notices returns {@link DiagnosticList#empty()}.
     *
     * @return a new immutable ordered diagnostic list, or the shared empty list
     */
    @NotNull
    @Contract(pure = true)
    default DiagnosticList diagnostics() {
        final Diagnostic outcome = this.toDiagnostic();
        final boolean intercepted = this instanceof final Aborted<?> aborted && aborted.intercepted();
        if (outcome == null && !intercepted && this.notices().isEmpty()) {
            return DiagnosticList.empty();
        }
        final List<Diagnostic> collected = new ArrayList<>();
        if (outcome != null) {
            collected.add(outcome);
        }
        if (intercepted) {
            collected.add(interceptedDiagnostic());
        }
        for (final Diagnostic notice : this.notices()) {
            collected.add(notice);
        }
        return DiagnosticList.of(collected);
    }

    /**
     * Returns a completed value or converts the unsuccessful result to its fail-fast exception.
     *
     * @return the completed value, including {@code null}
     * @throws CancelledException if the outcome is an evaluation cancellation
     * @throws EvaluationFailedException for every other unsuccessful outcome
     */
    @Nullable
    default R valueOrThrow() {
        if (this instanceof final Completed<?> completed) {
            @SuppressWarnings("unchecked") final R value = (R) completed.value();
            return value;
        }
        if (this instanceof final Aborted<?> aborted && aborted.abort() instanceof EvaluationCancelled) {
            throw CancelledException.shared();
        }
        throw new EvaluationFailedException(this);
    }

    /**
     * Creates the bounded locationless {@code AN0660} diagnostic for a host failure.
     *
     * @param failure the escaped host throwable
     * @return a new diagnostic with innermost-first host-frame notes
     */
    @NotNull
    @SuppressWarnings("CheckReturnValue")
    private static Diagnostic failureDiagnostic(@NotNull final Throwable failure) {
        final String message = boundedFailureMessage(failure.getMessage());
        final Diagnostic.Builder builder = Diagnostic.builder(
                RuntimeCodes.EVALUATION_THREW,
                RuntimeCodes.EVALUATION_THREW.template().bind(
                        Arg.code("type", failure.getClass().getName()),
                        Arg.text("message", message)));
        final StackTraceElement[] trace = failure.getStackTrace();
        final int retained = Math.min(trace.length, 16);
        for (int index = 0; index < retained; index++) {
            builder.note("at " + trace[index]);
        }
        if (trace.length > retained) {
            builder.note((trace.length - retained) + " more host frames");
        }
        return builder.build();
    }

    /**
     * Creates the locationless {@code AN0661} diagnostic for an abandoned evaluation thread.
     *
     * @param grace positive grace period that elapsed after the stop request
     * @param reason deadline or cancellation stop kind
     * @return a new unresponsive-run diagnostic
     */
    @NotNull
    private static Diagnostic unresponsiveDiagnostic(@NotNull final Duration grace,
            @NotNull final AbortKind reason) {
        final String reasonText = reason == AbortKind.DEADLINE ? "its deadline" : "cancellation";
        return Diagnostic.builder(
                        RuntimeCodes.EVALUATION_UNRESPONSIVE,
                        RuntimeCodes.EVALUATION_UNRESPONSIVE.template().bind(
                                Arg.number("grace", roundedUpMillis(grace)),
                                Arg.text("reason", reasonText)))
                .build();
    }

    /**
     * Creates the locationless {@code AN0663} diagnostic appended after an intercepted abort.
     *
     * @return a new intercepted-abort diagnostic
     */
    @NotNull
    private static Diagnostic interceptedDiagnostic() {
        return Diagnostic.builder(
                        RuntimeCodes.ABORT_INTERCEPTED,
                        RuntimeCodes.ABORT_INTERCEPTED.template().bind())
                .build();
    }

    /**
     * Normalizes and bounds failure text without splitting a surrogate pair.
     *
     * @param message the throwable message, or {@code null}
     * @return one line of at most 1,024 original UTF-16 units plus an ellipsis when truncated
     */
    @NotNull
    private static String boundedFailureMessage(@Nullable final String message) {
        if (message == null) {
            return "no message";
        }
        final String singleLine = message.replace('\r', ' ').replace('\n', ' ');
        if (singleLine.length() <= 1_024) {
            return singleLine;
        }
        int end = 1_024;
        if (Character.isHighSurrogate(singleLine.charAt(end - 1))
                && Character.isLowSurrogate(singleLine.charAt(end))) {
            end--;
        }
        return singleLine.substring(0, end) + "...";
    }

    /**
     * Rounds a positive duration upward to displayed whole milliseconds with saturation.
     *
     * @param duration positive duration
     * @return at least one millisecond, saturated at {@link Long#MAX_VALUE}
     */
    private static long roundedUpMillis(@NotNull final Duration duration) {
        final long seconds = duration.getSeconds();
        final long part = (duration.getNano() + 999_999L) / 1_000_000L;
        if (seconds > (Long.MAX_VALUE - part) / 1_000L) {
            return Long.MAX_VALUE;
        }
        return seconds * 1_000L + part;
    }

    /**
     * Represents a successful evaluation and its final counters.
     *
     * @param <R> completed value type
     * @param value completed value, including {@code null}
     * @param stats final evaluation statistics
     * @param notices evaluator notices in encounter order
     * @author Erik Pförtner
     * @since 0.1.0
     * @see EvaluationResult
     */
    record Completed<R>(@Nullable R value,
            @NotNull EvaluationStats stats,
            @NotNull DiagnosticList notices) implements EvaluationResult<R> {

        /**
         * Validates non-null statistics and notices.
         *
         * @throws NullPointerException if {@code stats} or {@code notices} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Completed {
            Objects.requireNonNull(stats, "stats");
            Objects.requireNonNull(notices, "notices");
        }

        /**
         * Creates a completed result without evaluator notices.
         *
         * @param value completed value, including {@code null}
         * @param stats final evaluation statistics
         * @throws NullPointerException if {@code stats} is {@code null}
         */
        public Completed(@Nullable final R value, @NotNull final EvaluationStats stats) {
            this(value, stats, DiagnosticList.empty());
        }
    }

    /**
     * Represents cooperative termination by the first sticky evaluation abort.
     *
     * @param <R> completed value type that would otherwise have been returned
     * @param abort sticky evaluation abort
     * @param stats final evaluation statistics
     * @param intercepted whether guest code caught the abort and returned a value
     * @param notices evaluator notices in encounter order
     * @author Erik Pförtner
     * @since 0.1.0
     * @see EvaluationAbort
     */
    record Aborted<R>(@NotNull EvaluationAbort abort,
            @NotNull EvaluationStats stats,
            boolean intercepted,
            @NotNull DiagnosticList notices) implements EvaluationResult<R> {

        /**
         * Validates non-null abort, statistics and notices.
         *
         * @throws NullPointerException if {@code abort}, {@code stats} or {@code notices} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Aborted {
            Objects.requireNonNull(abort, "abort");
            Objects.requireNonNull(stats, "stats");
            Objects.requireNonNull(notices, "notices");
        }

        /**
         * Creates a non-intercepted abort result without evaluator notices.
         *
         * @param abort sticky evaluation abort
         * @param stats final evaluation statistics
         * @throws NullPointerException if an argument is {@code null}
         */
        public Aborted(@NotNull final EvaluationAbort abort, @NotNull final EvaluationStats stats) {
            this(abort, stats, false, DiagnosticList.empty());
        }
    }

    /**
     * Represents an unexpected throwable escaped from host evaluation code.
     *
     * @param <R> completed value type that would otherwise have been returned
     * @param failure escaped non-abort throwable
     * @param stats final evaluation statistics
     * @param notices evaluator notices in encounter order
     * @author Erik Pförtner
     * @since 0.1.0
     * @see EvaluationFailedException
     */
    record Failed<R>(@NotNull Throwable failure,
            @NotNull EvaluationStats stats,
            @NotNull DiagnosticList notices) implements EvaluationResult<R> {

        /**
         * Validates the non-abort failure, statistics and notices.
         *
         * @throws NullPointerException if {@code failure}, {@code stats} or {@code notices} is {@code null}
         * @throws IllegalArgumentException if {@code failure} is an {@link EvaluationAbort}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Failed {
            Objects.requireNonNull(failure, "failure");
            Objects.requireNonNull(stats, "stats");
            Objects.requireNonNull(notices, "notices");
            if (failure instanceof EvaluationAbort) {
                throw new IllegalArgumentException("an evaluation abort is reported as Aborted, not Failed");
            }
        }

        /**
         * Creates a failed result without evaluator notices.
         *
         * @param failure escaped non-abort throwable
         * @param stats final evaluation statistics
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if {@code failure} is an {@link EvaluationAbort}
         */
        public Failed(@NotNull final Throwable failure, @NotNull final EvaluationStats stats) {
            this(failure, stats, DiagnosticList.empty());
        }
    }

    /**
     * Represents evaluation code that did not cooperate within the grace period after a stop request.
     *
     * <p>The abandoned evaluation thread may still run and mutate objects it retained, including a linked budget. It
     * continues to occupy its evaluator permit until it really ends.
     *
     * @param <R> completed value type that would otherwise have been returned
     * @param grace positive grace period that elapsed after the stop request
     * @param reason {@link AbortKind#DEADLINE} or {@link AbortKind#CANCELLED}
     * @param notices evaluator notices in encounter order
     * @author Erik Pförtner
     * @since 0.1.0
     * @see Evaluator.Builder#unresponsiveGrace(Duration)
     */
    record Unresponsive<R>(@NotNull Duration grace,
            @NotNull AbortKind reason,
            @NotNull DiagnosticList notices) implements EvaluationResult<R> {

        /**
         * Validates the positive grace, stop kind and notices.
         *
         * @throws NullPointerException if {@code grace}, {@code reason} or {@code notices} is {@code null}
         * @throws IllegalArgumentException if {@code grace} is not positive or {@code reason} is not a supported stop
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Unresponsive {
            Objects.requireNonNull(grace, "grace");
            Objects.requireNonNull(reason, "reason");
            Objects.requireNonNull(notices, "notices");
            if (grace.isZero() || grace.isNegative()) {
                throw new IllegalArgumentException("grace must be positive: " + grace);
            }
            if (reason != AbortKind.DEADLINE && reason != AbortKind.CANCELLED) {
                throw new IllegalArgumentException("reason must be DEADLINE or CANCELLED: " + reason);
            }
        }

        /**
         * Creates an unresponsive result without evaluator notices.
         *
         * @param grace positive grace period that elapsed after the stop request
         * @param reason {@link AbortKind#DEADLINE} or {@link AbortKind#CANCELLED}
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if {@code grace} is not positive or {@code reason} is not a supported stop
         */
        public Unresponsive(@NotNull final Duration grace, @NotNull final AbortKind reason) {
            this(grace, reason, DiagnosticList.empty());
        }
    }
}
