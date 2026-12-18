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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticException;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.Speculation;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.Serial;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies boundary capture across normal completion, reported failure and cooperative aborts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class OutcomeCaptureTest {

    @Test
    @DisplayName("a null result without an error proof is rejected with the stable contract message")
    void rejectsNullWithoutReportedError() {
        final Diagnostics diagnostics = Diagnostics.create();

        assertThatIllegalStateException()
                .isThrownBy(() -> Outcome.capture(diagnostics, () -> null))
                .withMessage("computation returned null without reporting an error");
    }

    @Test
    @DisplayName("a reported error turns a returned value into a failure partial")
    void reportedErrorWinsOverReturnedValue() {
        final Diagnostics diagnostics = Diagnostics.create();

        final Outcome<String> outcome = Outcome.capture(diagnostics, () -> {
            diagnostics.error("reported failure");
            return "partial";
        });
        final Outcome.Failure<String> failure = requireFailure(outcome);

        assertAll(
                () -> assertThat(failure.partial()).isEqualTo("partial"),
                () -> assertThat(failure.proof()).isNotNull(),
                () -> assertThat(failure.diagnostics()).hasSize(1),
                () -> assertThat(failure.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("reported failure"));
    }

    @Test
    @DisplayName("an earlier reported error turns a returned value into a failure partial")
    void earlierReportedErrorWinsOverReturnedValue() {
        final Diagnostics diagnostics = Diagnostics.create();
        final de.splatgames.aether.nodes.diagnostic.report.ErrorReported proof = diagnostics.error("earlier phase");

        final Outcome<String> outcome = Outcome.capture(diagnostics, () -> "value");
        final Outcome.Failure<String> failure = requireFailure(outcome);

        assertAll(
                () -> assertThat(failure.partial()).isEqualTo("value"),
                () -> assertThat(failure.proof()).isSameAs(proof),
                () -> assertThat(failure.diagnostics()).hasSize(1),
                () -> assertThat(failure.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("earlier phase"));
    }

    @Test
    @DisplayName("a reported error permits a null failure partial")
    void reportedErrorPermitsNullResult() {
        final Diagnostics diagnostics = Diagnostics.create();

        final Outcome<String> outcome = Outcome.capture(diagnostics, () -> {
            diagnostics.error("reported failure");
            return null;
        });

        assertThat(requireFailure(outcome).partial()).isNull();
    }

    @Test
    @DisplayName("a fatal diagnostic becomes one failure without duplicate emission")
    void fatalDiagnosticBecomesSingleFailure() {
        final Diagnostics diagnostics = Diagnostics.create();
        final Diagnostic diagnostic =
                Diagnostic.builder(Severity.ERROR, Message.text("fatal failure")).build();

        final Outcome<String> outcome = Outcome.capture(diagnostics, () -> {
            throw diagnostics.fatal(diagnostic);
        });
        final Outcome.Failure<String> failure = requireFailure(outcome);

        assertAll(
                () -> assertThat(failure.partial()).isNull(),
                () -> assertThat(failure.proof()).isNotNull(),
                () -> assertThat(failure.diagnostics().all()).containsExactly(diagnostic));
    }

    @Test
    @DisplayName("shared cancellation becomes an aborted value without a diagnostic")
    void sharedCancellationBecomesAbort() {
        final Diagnostics diagnostics = Diagnostics.create();

        final Outcome<String> outcome = Outcome.capture(diagnostics, () -> {
            throw CancelledException.shared();
        });
        final Outcome.Aborted<String> aborted = requireAborted(outcome);

        assertAll(
                () -> assertThat(aborted.reason()).isEqualTo(new AbortReason.Cancelled()),
                () -> assertThat(aborted.proof()).isNull(),
                () -> assertThat(aborted.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("a cancellation subclass loses its type and message at the value boundary")
    void cancellationSubclassBecomesPlainAbort() {
        final Diagnostics diagnostics = Diagnostics.create();

        final Outcome<String> outcome = Outcome.capture(diagnostics, () -> {
            throw new ReasonedCancellation();
        });

        assertThat(requireAborted(outcome).reason()).isEqualTo(new AbortReason.Cancelled());
    }

    @Test
    @DisplayName("an error reported before cancellation remains attached to the abort")
    void priorErrorProofSurvivesCancellation() {
        final Diagnostics diagnostics = Diagnostics.create();

        final Outcome<String> outcome = Outcome.capture(diagnostics, () -> {
            diagnostics.error("failure before cancellation");
            throw CancelledException.shared();
        });
        final Outcome.Aborted<String> aborted = requireAborted(outcome);

        assertAll(
                () -> assertThat(aborted.reason()).isEqualTo(new AbortReason.Cancelled()),
                () -> assertThat(aborted.proof()).isNotNull(),
                () -> assertThat(aborted.diagnostics()).hasSize(1),
                () -> assertThat(aborted.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("failure before cancellation"));
    }

    @Test
    @DisplayName("step exhaustion emits AN0600 and retains the exact limit reason")
    void stepExhaustionBecomesCodedAbort() {
        final Diagnostics diagnostics = Diagnostics.create();

        final Outcome<String> outcome = Outcome.capture(diagnostics, () -> {
            throw new BudgetExceededException(BudgetDimension.STEPS, 2L, "expansion");
        });
        final Outcome.Aborted<String> aborted = requireAborted(outcome);

        assertAll(
                () -> assertThat(aborted.reason())
                        .isEqualTo(new AbortReason.LimitExceeded("steps", 2L, "expansion")),
                () -> assertThat(aborted.proof()).isNotNull(),
                () -> assertThat(aborted.diagnostics()).hasSize(1),
                () -> assertThat(aborted.diagnostics().get(0).code())
                        .isSameAs(ControlCodes.STEP_LIMIT_EXCEEDED),
                () -> assertThat(aborted.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("step limit of 2 exceeded in expansion"));
    }

    @Test
    @DisplayName("blank labels stay on limit reasons but do not create diagnostic suffixes")
    void blankLabelsHaveNoDiagnosticSuffix() {
        for (final String label : new String[]{null, "", "   "}) {
            final Diagnostics diagnostics = Diagnostics.create();
            final Outcome<String> outcome = Outcome.capture(diagnostics, () -> {
                throw new BudgetExceededException(BudgetDimension.STEPS, 1_024L, label);
            });
            final Outcome.Aborted<String> aborted = requireAborted(outcome);
            final AbortReason.LimitExceeded reason = (AbortReason.LimitExceeded) aborted.reason();

            assertAll(
                    () -> assertThat(reason.label()).isEqualTo(label),
                    () -> assertThat(aborted.diagnostics().get(0).message().toPlainString())
                            .isEqualTo("step limit of 1024 exceeded"));
        }
    }

    @Test
    @DisplayName("each exhausted dimension emits its own code and unit-specific message")
    void eachDimensionEmitsItsCodeAndMessage() {
        assertAll(
                () -> assertBudgetAbort(
                        BudgetDimension.DEPTH, 2L, ControlCodes.DEPTH_LIMIT_EXCEEDED,
                        "nesting depth limit of 2 exceeded"),
                () -> assertBudgetAbort(
                        BudgetDimension.SIZE, 4_096L, ControlCodes.SIZE_LIMIT_EXCEEDED,
                        "size limit of 4096 units exceeded"),
                () -> assertBudgetAbort(
                        BudgetDimension.TIME, 2_000L, ControlCodes.TIME_LIMIT_EXCEEDED,
                        "time limit of 2000 ms exceeded"));
    }

    @Test
    @DisplayName("limit extremes render without grouping or locale dependence")
    void limitExtremesRenderAsDecimalIntegers() {
        assertAll(
                () -> assertBudgetAbort(
                        BudgetDimension.STEPS, 0L, ControlCodes.STEP_LIMIT_EXCEEDED,
                        "step limit of 0 exceeded"),
                () -> assertBudgetAbort(
                        BudgetDimension.STEPS, Long.MAX_VALUE, ControlCodes.STEP_LIMIT_EXCEEDED,
                        "step limit of 9223372036854775807 exceeded"));
    }

    @Test
    @DisplayName("a non-retaining collector preserves failure proof but yields an empty snapshot")
    void nonRetainingCollectorKeepsProofWithoutDiagnostics() {
        final Diagnostics diagnostics = Diagnostics.builder().retain(false).build();

        final Outcome<String> outcome = Outcome.capture(diagnostics, () -> {
            diagnostics.error("reported failure");
            return "partial";
        });
        final Outcome.Failure<String> failure = requireFailure(outcome);
        final DiagnosticException exception = assertThrows(DiagnosticException.class, failure::valueOrThrow);

        assertAll(
                () -> assertThat(failure.proof()).isNotNull(),
                () -> assertThat(failure.diagnostics()).isEmpty(),
                () -> assertThat(exception.getMessage()).isEqualTo("compilation failed without diagnostics"));
    }

    @Test
    @DisplayName("open speculation hides reported errors and budget diagnostics from capture snapshots")
    void openSpeculationHidesBufferedDiagnostics() {
        final Diagnostics diagnostics = Diagnostics.create();
        try (Speculation speculation = diagnostics.speculate()) {
            final Outcome<String> normal = Outcome.capture(diagnostics, () -> {
                diagnostics.error("tentative error");
                return "value";
            });
            final Outcome<String> exhausted = Outcome.capture(diagnostics, () -> {
                throw new BudgetExceededException(BudgetDimension.STEPS, 2L, null);
            });

            assertAll(
                    () -> assertThat(requireSuccess(normal).value()).isEqualTo("value"),
                    () -> assertThat(normal.diagnostics()).isEmpty(),
                    () -> assertThat(requireAborted(exhausted).proof()).isNotNull(),
                    () -> assertThat(exhausted.diagnostics()).isEmpty(),
                    () -> assertThat(speculation.buffered()).hasSize(2));
        }
    }

    @Test
    @DisplayName("a joined child rejects capture on normal and cancellation paths")
    void joinedChildRejectsCapture() {
        final Diagnostics root = Diagnostics.create();
        final Diagnostics child = root.fork();
        root.join(child);

        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> Outcome.capture(child, () -> "value"))
                        .withMessage("child collector was already joined"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> Outcome.capture(child, () -> {
                            throw CancelledException.shared();
                        }))
                        .withMessage("child collector was already joined"));
    }

    @Test
    @DisplayName("a finished root permits normal capture but rejects budget diagnostic emission")
    void finishedRootOnlyPermitsNonEmittingCapture() {
        final Diagnostics diagnostics = Diagnostics.create();
        diagnostics.finish();

        final Outcome<String> success = Outcome.capture(diagnostics, () -> "value");

        assertAll(
                () -> assertThat(requireSuccess(success).value()).isEqualTo("value"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> Outcome.capture(diagnostics, () -> {
                            throw new BudgetExceededException(BudgetDimension.STEPS, 2L, null);
                        }))
                        .withMessage("diagnostics collector is not open: finished"));
    }

    @Test
    @DisplayName("ordinary runtime exceptions propagate unchanged")
    void runtimeExceptionPropagates() {
        final Diagnostics diagnostics = Diagnostics.create();
        final RuntimeException failure = new RuntimeException("user failure");

        final RuntimeException thrown = assertThrows(RuntimeException.class, () -> Outcome.capture(diagnostics, () -> {
            throw failure;
        }));

        assertThat(thrown).isSameAs(failure);
    }

    @Test
    @DisplayName("ordinary errors propagate unchanged")
    void errorPropagates() {
        final Diagnostics diagnostics = Diagnostics.create();
        final AssertionError failure = new AssertionError("user failure");

        final AssertionError thrown = assertThrows(AssertionError.class, () -> Outcome.capture(diagnostics, () -> {
            throw failure;
        }));

        assertThat(thrown).isSameAs(failure);
    }

    @Test
    @DisplayName("a real budget step limit produces the same coded abort")
    void realBudgetStepLimitProducesAbort() {
        final Diagnostics diagnostics = Diagnostics.create();
        final Budget budget = Budget.builder()
                .limits(BudgetLimits.defaults().withMaxSteps(2L))
                .label("expansion")
                .build();

        final Outcome<String> outcome = Outcome.capture(diagnostics, () -> {
            for (int step = 0; step < 3; step++) {
                budget.step();
            }
            return "unreachable";
        });
        final Outcome.Aborted<String> aborted = requireAborted(outcome);

        assertAll(
                () -> assertThat(aborted.reason())
                        .isEqualTo(new AbortReason.LimitExceeded("steps", 2L, "expansion")),
                () -> assertThat(aborted.diagnostics()).hasSize(1),
                () -> assertThat(aborted.diagnostics().get(0).code())
                        .isSameAs(ControlCodes.STEP_LIMIT_EXCEEDED),
                () -> assertThat(aborted.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("step limit of 2 exceeded in expansion"));
    }

    @Test
    @DisplayName("a cancelled budget produces an abort without a diagnostic")
    void realBudgetCancellationProducesAbort() {
        final Diagnostics diagnostics = Diagnostics.create();
        final Budget budget = Budget.create(BudgetLimits.defaults(), () -> true);

        final Outcome<String> outcome = Outcome.capture(diagnostics, () -> {
            budget.step();
            return "unreachable";
        });

        assertThat(requireAborted(outcome))
                .isEqualTo(new Outcome.Aborted<String>(
                        new AbortReason.Cancelled(), null, DiagnosticList.empty()));
    }

    @Test
    @DisplayName("an injected elapsed deadline reports milliseconds through AN0603")
    void realBudgetTimeoutProducesMillisecondAbort() {
        final long[] now = {0L};
        final Budget budget = Budget.builder()
                .limits(BudgetLimits.defaults().withTimeout(Duration.ofSeconds(2L)))
                .clock(() -> now[0])
                .checkInterval(1)
                .label("run")
                .build();
        now[0] = 2_000_000_000L;
        final Diagnostics diagnostics = Diagnostics.create();

        final Outcome<String> outcome = Outcome.capture(diagnostics, () -> {
            budget.step();
            return "unreachable";
        });
        final Outcome.Aborted<String> aborted = requireAborted(outcome);

        assertAll(
                () -> assertThat(aborted.reason())
                        .isEqualTo(new AbortReason.LimitExceeded("time", 2_000L, "run")),
                () -> assertThat(aborted.diagnostics().get(0).code())
                        .isSameAs(ControlCodes.TIME_LIMIT_EXCEEDED),
                () -> assertThat(aborted.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("time limit of 2000 ms exceeded in run"));
    }

    @Test
    @DisplayName("capture rejects null collaborators by parameter name")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullCollaborators() {
        final Diagnostics diagnostics = Diagnostics.create();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Outcome.capture(null, () -> "value"))
                        .withMessage("diagnostics"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Outcome.capture(diagnostics, null))
                        .withMessage("computation"));
    }

    @Test
    @DisplayName("identical captures over fresh collectors are equal")
    void captureIsDeterministic() {
        final Outcome<String> first = Outcome.capture(Diagnostics.create(), () -> "value");
        final Outcome<String> second = Outcome.capture(Diagnostics.create(), () -> "value");

        assertThat(first).isEqualTo(second);
    }

    /**
     * Runs one literal budget abort and verifies its single diagnostic.
     *
     * @param dimension the exhausted dimension
     * @param maximum the configured maximum
     * @param code the expected control code
     * @param message the expected plain diagnostic message
     */
    private static void assertBudgetAbort(@NotNull final BudgetDimension dimension, final long maximum,
                                          @NotNull final ControlCodes code, @NotNull final String message) {
        final Diagnostics diagnostics = Diagnostics.create();
        final Outcome<String> outcome = Outcome.capture(diagnostics, () -> {
            throw new BudgetExceededException(dimension, maximum, null);
        });
        final Outcome.Aborted<String> aborted = requireAborted(outcome);

        assertAll(
                () -> assertThat(aborted.diagnostics()).hasSize(1),
                () -> assertThat(aborted.diagnostics().get(0).code()).isSameAs(code),
                () -> assertThat(aborted.diagnostics().get(0).message().toPlainString()).isEqualTo(message));
    }

    /**
     * Narrows an outcome to the success required by a scenario.
     *
     * @param <T> the outcome value type
     * @param outcome the result to narrow
     * @return the success case
     * @throws AssertionError if {@code outcome} is not a success
     */
    @NotNull
    private static <T> Outcome.Success<T> requireSuccess(@NotNull final Outcome<T> outcome) {
        return switch (outcome) {
            case Outcome.Success<T> success -> success;
            default -> throw new AssertionError("expected success, got " + outcome);
        };
    }

    /**
     * Narrows an outcome to the failure required by a scenario.
     *
     * @param <T> the outcome value type
     * @param outcome the result to narrow
     * @return the failure case
     * @throws AssertionError if {@code outcome} is not a failure
     */
    @NotNull
    private static <T> Outcome.Failure<T> requireFailure(@NotNull final Outcome<T> outcome) {
        return switch (outcome) {
            case Outcome.Failure<T> failure -> failure;
            default -> throw new AssertionError("expected failure, got " + outcome);
        };
    }

    /**
     * Narrows an outcome to the abort required by a scenario.
     *
     * @param <T> the outcome value type
     * @param outcome the result to narrow
     * @return the aborted case
     * @throws AssertionError if {@code outcome} is not aborted
     */
    @NotNull
    private static <T> Outcome.Aborted<T> requireAborted(@NotNull final Outcome<T> outcome) {
        return switch (outcome) {
            case Outcome.Aborted<T> aborted -> aborted;
            default -> throw new AssertionError("expected aborted outcome, got " + outcome);
        };
    }

    /**
     * Supplies a cancellation subtype whose details must be discarded by capture.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ReasonedCancellation extends CancelledException {

        /**
         * Serialization id for the test-only cancellation subtype.
         */
        @Serial
        private static final long serialVersionUID = 1L;

        /**
         * Creates a stackless reason-carrying cancellation.
         */
        private ReasonedCancellation() {
            super("module-specific cancellation", false);
        }
    }
}
