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

package de.splatgames.aether.nodes.control;

import de.splatgames.aether.nodes.diagnostic.DiagnosticException;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.diagnostic.report.FatalDiagnosticException;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * Represents the completed boundary result of cooperative work.
 *
 * <p>The permitted set is permanently closed to {@link Success}, {@link Failure} and {@link Aborted}. A success holds
 * a non-null value. A failure always carries an {@link ErrorReported} proof and may retain a partial value. An abort
 * carries cancellation or limit exhaustion and may carry a proof when an error was reported before the abort became
 * visible. Every case includes the collector snapshot captured at the boundary; the snapshot is empty when collection
 * does not retain diagnostics.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=captureOutcome :
 * final Diagnostics diagnostics = Diagnostics.create();
 * final Budget budget = Budget.create(BudgetLimits.defaults());
 * final Outcome<String> outcome = Outcome.capture(diagnostics, () -> {
 *     budget.step();
 *     return "compiled";
 * });
 * return switch (outcome) {
 *     case Outcome.Success<String> success -> success.value();
 *     case Outcome.Failure<String> failure -> "failed: " + failure.diagnostics().size();
 *     case Outcome.Aborted<String> aborted -> "aborted: " + aborted.reason();
 * };
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Outcome records are immutable and safe to share when {@code T} is safe to share. {@link #capture(Diagnostics,
 * Supplier)} is confined to the calling thread because its diagnostics collector is thread-confined.
 *
 * <h2>Performance</h2>
 * Accessors and case checks take constant time. Capture takes one collector snapshot, whose cost is linear in the
 * number of retained diagnostics. Record-generated equality and hashing walk the whole diagnostic list and the
 * retained diagnostic content; outcomes are results rather than suitable map keys. Generated text includes the
 * value's own text, while the diagnostic-list portion is bounded to counts.
 *
 * @param <T> the successful or partial value type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AbortReason
 */
public sealed interface Outcome<T> permits Outcome.Success, Outcome.Failure, Outcome.Aborted {

    /**
     * Holds a completed non-null value and the diagnostics observed at its boundary.
     *
     * <p>The record is immutable and thread-safe when {@code T} is safe to share.
     *
     * @param <T> the successful value type
     * @param value the completed non-null value
     * @param diagnostics the immutable diagnostic snapshot
     * @author Erik Pförtner
     * @since 0.1.0
     * @see Outcome#isSuccess()
     */
    record Success<T>(@NotNull T value, @NotNull DiagnosticList diagnostics) implements Outcome<T> {

        /**
         * Rejects null values and diagnostic snapshots before storing the components.
         *
         * @throws NullPointerException if {@code value} or {@code diagnostics} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Success {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(diagnostics, "diagnostics");
        }
    }

    /**
     * Holds a reported diagnostic failure, an optional partial value and the boundary snapshot.
     *
     * <p>The proof establishes that failure was reported even when the collector does not retain diagnostics. The
     * record is immutable and thread-safe when {@code T} is safe to share.
     *
     * @param <T> the optional partial value type
     * @param partial the partial value, or {@code null} when work produced none
     * @param proof the proof that an error or bug was reported
     * @param diagnostics the immutable diagnostic snapshot
     * @author Erik Pförtner
     * @since 0.1.0
     * @see ErrorReported
     */
    record Failure<T>(@Nullable T partial, @NotNull ErrorReported proof,
                      @NotNull DiagnosticList diagnostics) implements Outcome<T> {

        /**
         * Rejects a null proof or diagnostic snapshot while accepting a null partial value.
         *
         * @throws NullPointerException if {@code proof} or {@code diagnostics} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Failure {
            Objects.requireNonNull(proof, "proof");
            Objects.requireNonNull(diagnostics, "diagnostics");
        }
    }

    /**
     * Holds a cooperative abort reason, an optional prior error proof and the boundary snapshot.
     *
     * <p>Cancellation normally has no proof or diagnostic. Budget exhaustion reported by {@link #capture(Diagnostics,
     * Supplier)} carries the proof for its control diagnostic. The record is immutable and thread-safe.
     *
     * @param <T> the unavailable value type
     * @param reason the cancellation or limit-exhaustion reason
     * @param proof an error proof accepted before or while converting the abort, or {@code null}
     * @param diagnostics the immutable diagnostic snapshot
     * @author Erik Pförtner
     * @since 0.1.0
     * @see AbortReason
     */
    record Aborted<T>(@NotNull AbortReason reason, @Nullable ErrorReported proof,
                      @NotNull DiagnosticList diagnostics) implements Outcome<T> {

        /**
         * Rejects a null reason or diagnostic snapshot while accepting a null proof.
         *
         * @throws NullPointerException if {@code reason} or {@code diagnostics} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Aborted {
            Objects.requireNonNull(reason, "reason");
            Objects.requireNonNull(diagnostics, "diagnostics");
        }
    }

    /**
     * Runs one computation and converts cooperative aborts or reported failure into an outcome.
     *
     * <p>A normally returned value becomes a failure whenever the collector already has an error proof, including when
     * the value is non-null. A null value is accepted only on that failed path. Otherwise a non-null value becomes a
     * success. A fatal diagnostic was emitted before its control exception and is not emitted again. Cancellation adds
     * no diagnostic. Budget exhaustion emits the matching {@link ControlCodes} diagnostic without an anchor and
     * retains the exception's limit details in an {@link AbortReason.LimitExceeded}.
     *
     * <p>The collector should be open, unjoined and outside an open speculation when conversion happens. An open
     * speculation hides buffered errors and diagnostics from the boundary snapshot. A finished root remains usable on
     * a normal path that requires no emission, while budget conversion fails because the control diagnostic cannot be
     * emitted. A joined child rejects proof lookup and snapshots. The computation is responsible for polling
     * cancellation; capture performs no input-sized work and does not poll independently.
     *
     * <p>Runtime exceptions and errors other than the three documented control-flow types propagate unchanged.
     *
     * @param <T> the computation's successful or partial value type
     * @param diagnostics the collector receiving and snapshotting diagnostics
     * @param computation the synchronous computation to run once
     * @return a new success, failure or aborted outcome
     * @throws NullPointerException if {@code diagnostics} or {@code computation} is {@code null}
     * @throws IllegalStateException if the computation returns {@code null} without an error proof, or the collector's
     *                               lifecycle rejects a required proof lookup, emission or snapshot
     * @see Diagnostics#findErrorProof()
     */
    @NotNull
    @CheckReturnValue
    @Contract("_, _ -> new")
    static <T> Outcome<T> capture(@NotNull final Diagnostics diagnostics,
                                  @NotNull final Supplier<? extends @Nullable T> computation) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(computation, "computation");
        try {
            final T value = computation.get();
            final ErrorReported proof = diagnostics.findErrorProof();
            if (proof != null) {
                return new Failure<>(value, proof, diagnostics.snapshot());
            }
            if (value == null) {
                throw new IllegalStateException("computation returned null without reporting an error");
            }
            return new Success<>(value, diagnostics.snapshot());
        } catch (final CancelledException cancelled) {
            return new Aborted<>(new AbortReason.Cancelled(), diagnostics.findErrorProof(), diagnostics.snapshot());
        } catch (final BudgetExceededException exceeded) {
            final ErrorReported proof = diagnostics.error(
                    ControlCodes.of(exceeded.dimension()), null,
                    ControlCodes.arguments(exceeded).toArray(new Arg[0]));
            return new Aborted<>(AbortReason.of(exceeded), proof, diagnostics.snapshot());
        } catch (final FatalDiagnosticException fatal) {
            return new Failure<>(null, fatal.proof(), diagnostics.snapshot());
        }
    }

    /**
     * Returns the immutable diagnostic snapshot taken at the outcome boundary.
     *
     * <p>The list may be empty even for a failure when the producing collector had retention disabled.
     *
     * @return the non-null immutable snapshot
     */
    @NotNull
    @Contract(pure = true)
    DiagnosticList diagnostics();

    /**
     * Reports whether work completed with a non-null value and no error proof.
     *
     * @return {@code true} only for a {@link Success}
     */
    @Contract(pure = true)
    default boolean isSuccess() {
        return this instanceof Success<T>;
    }

    /**
     * Returns a successful value or a failure's partial value without throwing.
     *
     * <p>An abort always returns {@code null}. A failed outcome whose partial value is null is therefore
     * indistinguishable from an abort through this convenience method; pattern matching preserves the distinction.
     *
     * @return the successful or partial value, or {@code null} when unavailable
     */
    @Nullable
    @Contract(pure = true)
    default T valueOrNull() {
        return switch (this) {
            case Success<T> success -> success.value();
            case Failure<T> failure -> failure.partial();
            case Aborted<T> ignored -> null;
        };
    }

    /**
     * Returns the successful value or converts failure into the boundary exception protocol.
     *
     * <h4>Fail-fast use</h4>
     * <!-- @formatter:off -->
     * {@snippet lang=java id=outcomeValueOrThrow :
     * final Diagnostics diagnostics = Diagnostics.create();
     * try {
     *     return Outcome.<String>capture(diagnostics, () -> {
     *         diagnostics.error("missing result");
     *         return null;
     *     }).valueOrThrow();
     * } catch (final DiagnosticException exception) {
     *     return exception.getMessage();
     * }
     * }
     * <!-- @formatter:on -->
     *
     * <p>A failure and an abort caused by limit exhaustion throw a new {@link DiagnosticException} containing
     * {@link #diagnostics()}. Cancellation rethrows the shared stackless {@link CancelledException} instance instead,
     * because cancellation is not a diagnostic failure. A partial value on a failure is never returned.
     *
     * @return the non-null successful value
     * @throws DiagnosticException if the outcome is a failure or a limit-exhaustion abort
     * @throws CancelledException if the outcome is a cancellation abort
     */
    @NotNull
    default T valueOrThrow() {
        return switch (this) {
            case Success<T> success -> success.value();
            case Aborted<T> aborted when aborted.reason() instanceof AbortReason.Cancelled ->
                    throw CancelledException.shared();
            case Failure<T> ignored -> throw DiagnosticException.of(this.diagnostics(), null);
            case Aborted<T> ignored -> throw DiagnosticException.of(this.diagnostics(), null);
        };
    }
}
