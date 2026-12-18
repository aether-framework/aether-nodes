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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies outcome construction, access, fail-fast conversion and value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class OutcomeTest {

    @Test
    @DisplayName("all outcome records retain their supplied components")
    void recordsRetainComponents() {
        final Diagnostics collector = Diagnostics.create();
        final ErrorReported proof = collector.error("failed");
        final DiagnosticList diagnostics = collector.snapshot();
        final Outcome.Success<String> success = new Outcome.Success<>("value", diagnostics);
        final Outcome.Failure<String> failedWithPartial = new Outcome.Failure<>("partial", proof, diagnostics);
        final Outcome.Failure<String> failedWithoutPartial = new Outcome.Failure<>(null, proof, diagnostics);
        final Outcome.Aborted<String> abortedWithProof =
                new Outcome.Aborted<>(new AbortReason.LimitExceeded("steps", 2L, null), proof, diagnostics);
        final Outcome.Aborted<String> abortedWithoutProof =
                new Outcome.Aborted<>(new AbortReason.Cancelled(), null, diagnostics);

        assertAll(
                () -> assertThat(success.value()).isEqualTo("value"),
                () -> assertThat(success.diagnostics()).isSameAs(diagnostics),
                () -> assertThat(failedWithPartial.partial()).isEqualTo("partial"),
                () -> assertThat(failedWithPartial.proof()).isSameAs(proof),
                () -> assertThat(failedWithoutPartial.partial()).isNull(),
                () -> assertThat(failedWithoutPartial.diagnostics()).isSameAs(diagnostics),
                () -> assertThat(abortedWithProof.reason())
                        .isEqualTo(new AbortReason.LimitExceeded("steps", 2L, null)),
                () -> assertThat(abortedWithProof.proof()).isSameAs(proof),
                () -> assertThat(abortedWithoutProof.reason()).isEqualTo(new AbortReason.Cancelled()),
                () -> assertThat(abortedWithoutProof.proof()).isNull(),
                () -> assertThat(abortedWithoutProof.diagnostics()).isSameAs(diagnostics));
    }

    @Test
    @DisplayName("outcome records reject every required null component by name")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void recordsRejectRequiredNullComponents() {
        final Diagnostics collector = Diagnostics.create();
        final ErrorReported proof = collector.error("failed");
        final DiagnosticList diagnostics = collector.snapshot();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Outcome.Success<String>(null, diagnostics)).withMessage("value"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Outcome.Success<>("value", null)).withMessage("diagnostics"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Outcome.Failure<String>(null, null, diagnostics)).withMessage("proof"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Outcome.Failure<>(null, proof, null)).withMessage("diagnostics"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Outcome.Aborted<String>(null, null, diagnostics)).withMessage("reason"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Outcome.Aborted<>(new AbortReason.Cancelled(), null, null))
                        .withMessage("diagnostics"));
    }

    @Test
    @DisplayName("isSuccess identifies only successful outcomes")
    void identifiesOnlySuccess() {
        final Diagnostics collector = Diagnostics.create();
        final ErrorReported proof = collector.error("failed");
        final DiagnosticList diagnostics = collector.snapshot();

        assertAll(
                () -> assertThat(new Outcome.Success<>("value", diagnostics).isSuccess()).isTrue(),
                () -> assertThat(new Outcome.Failure<>(null, proof, diagnostics).isSuccess()).isFalse(),
                () -> assertThat(new Outcome.Aborted<String>(
                        new AbortReason.Cancelled(), null, diagnostics).isSuccess()).isFalse());
    }

    @Test
    @DisplayName("valueOrNull returns successful and partial values but never an aborted value")
    void valueOrNullReturnsAvailableValues() {
        final Diagnostics collector = Diagnostics.create();
        final ErrorReported proof = collector.error("failed");
        final DiagnosticList diagnostics = collector.snapshot();

        assertAll(
                () -> assertThat(new Outcome.Success<>("value", diagnostics).valueOrNull()).isEqualTo("value"),
                () -> assertThat(new Outcome.Failure<>("partial", proof, diagnostics).valueOrNull())
                        .isEqualTo("partial"),
                () -> assertThat(new Outcome.Failure<String>(null, proof, diagnostics).valueOrNull()).isNull(),
                () -> assertThat(new Outcome.Aborted<String>(
                        new AbortReason.Cancelled(), null, diagnostics).valueOrNull()).isNull(),
                () -> assertThat(new Outcome.Aborted<String>(
                        new AbortReason.LimitExceeded("steps", 2L, null), proof, diagnostics).valueOrNull()).isNull());
    }

    @Test
    @DisplayName("valueOrThrow returns a successful value")
    void valueOrThrowReturnsSuccess() {
        assertThat(new Outcome.Success<>("value", DiagnosticList.empty()).valueOrThrow()).isEqualTo("value");
    }

    @Test
    @DisplayName("valueOrThrow converts a retained failure to a diagnostic exception")
    void valueOrThrowConvertsRetainedFailure() {
        final Diagnostics collector = Diagnostics.create();
        final ErrorReported proof = collector.error(
                ControlCodes.STEP_LIMIT_EXCEEDED, null,
                Arg.number("limit", 1_024L), Arg.text("label", ""));
        final DiagnosticList diagnostics = collector.snapshot();
        final Outcome.Failure<String> outcome = new Outcome.Failure<>("partial", proof, diagnostics);

        final DiagnosticException exception = assertThrows(DiagnosticException.class, outcome::valueOrThrow);

        assertAll(
                () -> assertThat(exception.diagnostics()).isSameAs(diagnostics),
                () -> assertThat(exception.getMessage())
                        .isEqualTo("error[AN0600]: step limit of 1024 exceeded"));
    }

    @Test
    @DisplayName("valueOrThrow rejects a failure partial value rather than returning it")
    void valueOrThrowRejectsPartialValue() {
        final Diagnostics collector = Diagnostics.create();
        final ErrorReported proof = collector.error("failed");
        final Outcome.Failure<String> outcome =
                new Outcome.Failure<>("partial", proof, collector.snapshot());

        assertThrows(DiagnosticException.class, outcome::valueOrThrow);
    }

    @Test
    @DisplayName("valueOrThrow reports a stable message for an empty failed snapshot")
    void valueOrThrowHandlesEmptyFailureSnapshot() {
        final Diagnostics collector = Diagnostics.builder().retain(false).build();
        final ErrorReported proof = collector.error("failed");
        final Outcome.Failure<String> outcome = new Outcome.Failure<>(null, proof, collector.snapshot());

        final DiagnosticException exception = assertThrows(DiagnosticException.class, outcome::valueOrThrow);

        assertThat(exception.getMessage()).isEqualTo("compilation failed without diagnostics");
    }

    @Test
    @DisplayName("valueOrThrow converts limit exhaustion to a diagnostic exception")
    void valueOrThrowConvertsLimitAbort() {
        final Outcome.Aborted<String> outcome = new Outcome.Aborted<>(
                new AbortReason.LimitExceeded("steps", 2L, null), null, DiagnosticList.empty());

        final DiagnosticException exception = assertThrows(DiagnosticException.class, outcome::valueOrThrow);

        assertThat(exception.getMessage()).isEqualTo("compilation failed without diagnostics");
    }

    @Test
    @DisplayName("valueOrThrow converts a retained limit abort to a diagnostic exception")
    void valueOrThrowConvertsRetainedLimitAbort() {
        final Diagnostics collector = Diagnostics.create();
        final ErrorReported proof = collector.error(
                ControlCodes.STEP_LIMIT_EXCEEDED, null,
                Arg.number("limit", 2L), Arg.text("label", " in expansion"));
        final DiagnosticList diagnostics = collector.snapshot();
        final Outcome.Aborted<String> outcome = new Outcome.Aborted<>(
                new AbortReason.LimitExceeded("steps", 2L, "expansion"), proof, diagnostics);

        final DiagnosticException exception = assertThrows(DiagnosticException.class, outcome::valueOrThrow);

        assertAll(
                () -> assertThat(exception.diagnostics()).isSameAs(diagnostics),
                () -> assertThat(exception.getMessage())
                        .isEqualTo("error[AN0600]: step limit of 2 exceeded in expansion"));
    }

    @Test
    @DisplayName("valueOrThrow rethrows the shared cancellation instance by identity")
    void valueOrThrowRethrowsSharedCancellation() {
        final Outcome.Aborted<String> outcome =
                new Outcome.Aborted<>(new AbortReason.Cancelled(), null, DiagnosticList.empty());

        final CancelledException exception = assertThrows(CancelledException.class, outcome::valueOrThrow);

        assertThat(exception).isSameAs(CancelledException.shared());
    }

    @Test
    @DisplayName("equal outcomes have equal structural hashes")
    void equalOutcomesHaveEqualHashes() {
        final Outcome.Success<String> first = new Outcome.Success<>("value", DiagnosticList.empty());
        final Outcome.Success<String> second = new Outcome.Success<>("value", DiagnosticList.empty());

        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()));
    }

    @Test
    @DisplayName("partial values distribute failure hashes when proof and diagnostics coincide")
    void partialValuesDistributeFailureHashes() {
        final Diagnostics collector = Diagnostics.create();
        final ErrorReported proof = collector.error("failed");
        final DiagnosticList diagnostics = collector.snapshot();
        final Set<Integer> hashes = new HashSet<>();
        for (int partial = 1; partial <= 64; partial++) {
            hashes.add(new Outcome.Failure<>(partial, proof, diagnostics).hashCode());
        }

        assertThat(hashes).hasSize(64);
    }

    @Test
    @DisplayName("abort reasons distribute hashes when proof and diagnostics coincide")
    void reasonsDistributeAbortedHashes() {
        final Diagnostics collector = Diagnostics.create();
        final ErrorReported proof = collector.error("failed");
        final DiagnosticList diagnostics = collector.snapshot();
        final Set<Integer> hashes = new HashSet<>();
        hashes.add(new Outcome.Aborted<>(new AbortReason.Cancelled(), proof, diagnostics).hashCode());
        hashes.add(new Outcome.Aborted<>(
                new AbortReason.LimitExceeded("steps", 1L, null), proof, diagnostics).hashCode());
        hashes.add(new Outcome.Aborted<>(
                new AbortReason.LimitExceeded("depth", 1L, null), proof, diagnostics).hashCode());
        hashes.add(new Outcome.Aborted<>(
                new AbortReason.LimitExceeded("steps", 2L, null), proof, diagnostics).hashCode());

        assertThat(hashes).hasSize(4);
    }

    @Test
    @DisplayName("generated text bounds the diagnostic list to counts")
    void generatedTextUsesBoundedDiagnosticSummary() {
        final Diagnostics collector = Diagnostics.create();
        collector.error(ControlCodes.STEP_LIMIT_EXCEEDED, null,
                Arg.number("limit", 1_024L), Arg.text("label", ""));
        final String text = new Outcome.Success<>("value", collector.snapshot()).toString();

        assertThat(text)
                .contains("value=value", "DiagnosticList[1 diagnostics, 1 errors]")
                .doesNotContain("step limit of 1024 exceeded");
    }
}
