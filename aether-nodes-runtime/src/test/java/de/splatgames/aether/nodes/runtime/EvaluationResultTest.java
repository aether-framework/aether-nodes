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
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies result invariants, diagnostic conversion and fail-fast value access.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EvaluationResultTest {

    @Test
    @DisplayName("result records reject every null reference component")
    void rejectsNullComponents() {
        final EvaluationStats stats = stats();
        final StepLimitExceeded abort = stepAbort();
        final DiagnosticList notices = DiagnosticList.empty();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new EvaluationResult.Completed<>("value", null, notices))
                        .withMessage("stats"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new EvaluationResult.Completed<>("value", stats, null))
                        .withMessage("notices"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new EvaluationResult.Aborted<>(null, stats, false, notices))
                        .withMessage("abort"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new EvaluationResult.Aborted<>(abort, null, false, notices))
                        .withMessage("stats"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new EvaluationResult.Aborted<>(abort, stats, false, null))
                        .withMessage("notices"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new EvaluationResult.Failed<>(null, stats, notices))
                        .withMessage("failure"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new EvaluationResult.Failed<>(new Exception(), null, notices))
                        .withMessage("stats"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new EvaluationResult.Failed<>(new Exception(), stats, null))
                        .withMessage("notices"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new EvaluationResult.Unresponsive<>(null, AbortKind.DEADLINE, notices))
                        .withMessage("grace"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new EvaluationResult.Unresponsive<>(Duration.ofSeconds(1), null, notices))
                        .withMessage("reason"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new EvaluationResult.Unresponsive<>(
                                Duration.ofSeconds(1), AbortKind.DEADLINE, null))
                        .withMessage("notices"));
    }

    @Test
    @DisplayName("failed results reject aborts and unresponsive results validate grace and reason")
    void rejectsInvalidVariantValues() {
        final EvaluationStats stats = stats();

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new EvaluationResult.Failed<>(stepAbort(), stats))
                        .withMessage("an evaluation abort is reported as Aborted, not Failed"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new EvaluationResult.Unresponsive<>(
                                Duration.ZERO, AbortKind.DEADLINE))
                        .withMessage("grace must be positive: PT0S"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new EvaluationResult.Unresponsive<>(
                                Duration.ofNanos(-1L), AbortKind.CANCELLED))
                        .withMessage("grace must be positive: PT-0.000000001S"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new EvaluationResult.Unresponsive<>(
                                Duration.ofSeconds(1), AbortKind.STEPS))
                        .withMessage("reason must be DEADLINE or CANCELLED: STEPS"));
    }

    @Test
    @DisplayName("convenience constructors use empty notices and non-intercepted aborts")
    void convenienceConstructorsUseDefaults() {
        final EvaluationStats stats = stats();
        final EvaluationResult.Completed<String> completed = new EvaluationResult.Completed<>("ok", stats);
        final EvaluationResult.Aborted<String> aborted = new EvaluationResult.Aborted<>(stepAbort(), stats);
        final EvaluationResult.Failed<String> failed = new EvaluationResult.Failed<>(new Exception("boom"), stats);
        final EvaluationResult.Unresponsive<String> unresponsive =
                new EvaluationResult.Unresponsive<>(Duration.ofSeconds(1), AbortKind.DEADLINE);

        assertAll(
                () -> assertThat(completed.notices()).isSameAs(DiagnosticList.empty()),
                () -> assertThat(aborted.intercepted()).isFalse(),
                () -> assertThat(aborted.notices()).isSameAs(DiagnosticList.empty()),
                () -> assertThat(failed.notices()).isSameAs(DiagnosticList.empty()),
                () -> assertThat(unresponsive.notices()).isSameAs(DiagnosticList.empty()));
    }

    @Test
    @DisplayName("primary diagnostics are null for completion and equal to abort conversion for aborts")
    void convertsCompletedAndAbortedOutcomes() {
        final EvaluationStats stats = stats();
        final StepLimitExceeded abort = stepAbort();

        assertAll(
                () -> assertThat(new EvaluationResult.Completed<>("ok", stats).toDiagnostic()).isNull(),
                () -> assertThat(new EvaluationResult.Aborted<>(abort, stats).toDiagnostic())
                        .isEqualTo(abort.toDiagnostic()));
    }

    @Test
    @DisplayName("failed diagnostics normalize messages and bound host stack notes")
    void convertsFailureWithBoundedTextAndFrames() {
        final IllegalStateException failure = new IllegalStateException("boom\r\nline");
        final StackTraceElement[] trace = new StackTraceElement[20];
        for (int index = 0; index < trace.length; index++) {
            trace[index] = new StackTraceElement("Host", "frame" + index, "Host.java", index + 1);
        }
        failure.setStackTrace(trace);

        final Diagnostic diagnostic = new EvaluationResult.Failed<String>(failure, stats()).toDiagnostic();

        assertAll(
                () -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("evaluation code threw `java.lang.IllegalStateException`: boom  line"),
                () -> assertThat(diagnostic.labels()).isEmpty(),
                () -> assertThat(diagnostic.notes()).hasSize(17),
                () -> assertThat(diagnostic.notes().get(0).message().toPlainString())
                        .isEqualTo("at Host.frame0(Host.java:1)"),
                () -> assertThat(diagnostic.notes().get(15).message().toPlainString())
                        .isEqualTo("at Host.frame15(Host.java:16)"),
                () -> assertThat(diagnostic.notes().get(16).message().toPlainString())
                        .isEqualTo("4 more host frames"));
    }

    @Test
    @DisplayName("failed diagnostics handle null, empty-trace and surrogate-boundary messages")
    void convertsFailureMessageEdgeCases() {
        final RuntimeException noMessage = new RuntimeException();
        noMessage.setStackTrace(new StackTraceElement[0]);
        final RuntimeException surrogate = new RuntimeException("a".repeat(1_023) + "😀" + "b".repeat(1_000));
        surrogate.setStackTrace(new StackTraceElement[0]);

        final Diagnostic noMessageDiagnostic =
                new EvaluationResult.Failed<String>(noMessage, stats()).toDiagnostic();
        final Diagnostic surrogateDiagnostic =
                new EvaluationResult.Failed<String>(surrogate, stats()).toDiagnostic();

        assertAll(
                () -> assertThat(noMessageDiagnostic.message().toPlainString())
                        .isEqualTo("evaluation code threw `java.lang.RuntimeException`: no message"),
                () -> assertThat(noMessageDiagnostic.notes()).isEmpty(),
                () -> assertThat(surrogateDiagnostic.message().toPlainString())
                        .isEqualTo("evaluation code threw `java.lang.RuntimeException`: "
                                + "a".repeat(1_023) + "..."));
    }

    @Test
    @DisplayName("failed diagnostics retain exactly one thousand twenty-four units and cut longer normalized messages")
    void preservesExactFailureMessageBoundaryAndTruncatesLongSingleLineText() {
        final RuntimeException exact = new RuntimeException("a".repeat(1_024));
        final RuntimeException longMessage = new RuntimeException(
                "a".repeat(512) + "\n" + "b".repeat(1_487));
        exact.setStackTrace(new StackTraceElement[0]);
        longMessage.setStackTrace(new StackTraceElement[0]);

        final String exactText = new EvaluationResult.Failed<String>(exact, stats()).toDiagnostic()
                .message()
                .toPlainString();
        final String longText = new EvaluationResult.Failed<String>(longMessage, stats()).toDiagnostic()
                .message()
                .toPlainString();
        final String prefix = "evaluation code threw `java.lang.RuntimeException`: ";

        assertAll(
                () -> assertThat(exactText).isEqualTo(prefix + "a".repeat(1_024)),
                () -> assertThat(exactText).doesNotEndWith("..."),
                () -> assertThat(longText).isEqualTo(prefix + "a".repeat(512) + " " + "b".repeat(511) + "..."),
                () -> assertThat(longText).doesNotContain("\n", "\r"),
                () -> assertThat(longText).endsWith("..."));
    }

    @Test
    @DisplayName("unresponsive diagnostics round every positive grace upward to whole milliseconds")
    void convertsUnresponsiveGraceWithCeiling() {
        final Diagnostic nanos = new EvaluationResult.Unresponsive<String>(
                Duration.ofNanos(1L), AbortKind.DEADLINE).toDiagnostic();
        final Diagnostic fraction = new EvaluationResult.Unresponsive<String>(
                Duration.ofNanos(1_500_000L), AbortKind.CANCELLED).toDiagnostic();
        final Diagnostic second = new EvaluationResult.Unresponsive<String>(
                Duration.ofSeconds(1), AbortKind.DEADLINE).toDiagnostic();

        assertAll(
                () -> assertThat(nanos.message().toPlainString()).isEqualTo(
                        "evaluation did not stop within 1 ms after its deadline; its thread was abandoned"),
                () -> assertThat(fraction.message().toPlainString()).isEqualTo(
                        "evaluation did not stop within 2 ms after cancellation; its thread was abandoned"),
                () -> assertThat(second.message().toPlainString()).isEqualTo(
                        "evaluation did not stop within 1000 ms after its deadline; its thread was abandoned"));
    }

    @Test
    @DisplayName("diagnostics order the outcome, intercepted-abort report and notices")
    void diagnosticsPreserveSpecifiedOrder() {
        final Diagnostic notice = heapNotice();
        final EvaluationResult.Aborted<String> result = new EvaluationResult.Aborted<>(
                stepAbort(), stats(), true, DiagnosticList.of(List.of(notice)));

        assertThat(result.diagnostics().codeIds()).containsExactly("AN0650", "AN0663", "AN0662");
    }

    @Test
    @DisplayName("value access returns completion, rethrows cancellation and fails every other outcome")
    void valueOrThrowFollowsOutcome() {
        final EvaluationStats stats = stats();
        final EvaluationCancelled cancellation = cancelledAbort();
        final EvaluationResult.Completed<String> completed = new EvaluationResult.Completed<>(null, stats,
                DiagnosticList.of(List.of(heapNotice())));

        assertAll(
                () -> assertThat(completed.valueOrThrow()).isNull(),
                () -> assertThat(catchThrowableOfType(
                        CancelledException.class,
                        () -> new EvaluationResult.Aborted<String>(cancellation, stats).valueOrThrow()))
                        .isSameAs(CancelledException.shared()),
                () -> assertThatThrownBy(
                        () -> new EvaluationResult.Aborted<String>(stepAbort(), stats).valueOrThrow())
                        .isInstanceOf(EvaluationFailedException.class),
                () -> assertThatThrownBy(
                        () -> new EvaluationResult.Failed<String>(new Exception("boom"), stats).valueOrThrow())
                        .isInstanceOf(EvaluationFailedException.class),
                () -> assertThatThrownBy(
                        () -> new EvaluationResult.Unresponsive<String>(
                                Duration.ofSeconds(1), AbortKind.DEADLINE).valueOrThrow())
                        .isInstanceOf(EvaluationFailedException.class));
    }

    @Test
    @DisplayName("completed records compare component-wise and include differing values in their hash")
    void completedEqualityAndHashIncludeValue() {
        final EvaluationStats stats = stats();
        final EvaluationResult.Completed<String> first = new EvaluationResult.Completed<>("first", stats);
        final EvaluationResult.Completed<String> equal = new EvaluationResult.Completed<>("first", stats);
        final EvaluationResult.Completed<String> second = new EvaluationResult.Completed<>("second", stats);

        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first).isNotEqualTo(second),
                () -> assertThat(first.hashCode()).isNotEqualTo(second.hashCode()));
    }

    /**
     * Creates a literal empty statistics value.
     *
     * @return immutable zero statistics
     */
    @NotNull
    private static EvaluationStats stats() {
        return new EvaluationStats(0L, 0, 0L, 0L, Duration.ZERO);
    }

    /**
     * Creates a sticky step abort through the context boundary.
     *
     * @return a locationless step-limit abort
     */
    @NotNull
    private static StepLimitExceeded stepAbort() {
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxSteps(0L))
                .build();
        return catchThrowableOfType(StepLimitExceeded.class, context::step);
    }

    /**
     * Creates a sticky cancellation abort through the context boundary.
     *
     * @return an explicit non-interrupt cancellation
     */
    @NotNull
    private static EvaluationCancelled cancelledAbort() {
        final ExecutionContext context = ExecutionContext.create();
        context.cancel();
        return catchThrowableOfType(EvaluationCancelled.class, context::checkpoint);
    }

    /**
     * Creates the warning used to verify result notice ordering.
     *
     * @return a locationless heap-guard warning
     */
    @NotNull
    @SuppressWarnings("CheckReturnValue")
    private static Diagnostic heapNotice() {
        return Diagnostic.builder(
                        RuntimeCodes.HEAP_GUARD_UNAVAILABLE,
                        RuntimeCodes.HEAP_GUARD_UNAVAILABLE.template().bind(
                                Arg.text("reason", "the evaluating thread is virtual")))
                .build();
    }
}
