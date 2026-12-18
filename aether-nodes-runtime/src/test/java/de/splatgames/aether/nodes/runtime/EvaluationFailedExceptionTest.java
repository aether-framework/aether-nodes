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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies diagnostic exception conversion for every unsuccessful evaluation result.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EvaluationFailedExceptionTest {

    @Test
    @DisplayName("abort and host failure messages use the first diagnostic and retain their causes")
    void convertsAbortAndFailureMessages() {
        final StepLimitExceeded abort = stepAbortAtTen();
        final IllegalStateException failure = new IllegalStateException("boom");
        failure.setStackTrace(new StackTraceElement[0]);
        final EvaluationResult.Aborted<String> aborted = new EvaluationResult.Aborted<>(abort, stats());
        final EvaluationResult.Failed<String> failed = new EvaluationResult.Failed<>(failure, stats());

        final EvaluationFailedException abortException = new EvaluationFailedException(aborted);
        final EvaluationFailedException failureException = new EvaluationFailedException(failed);

        assertAll(
                () -> assertThat(abortException.getMessage())
                        .isEqualTo("error[AN0650]: evaluation exceeded the step limit of 10"),
                () -> assertThat(abortException.getCause()).isSameAs(abort),
                () -> assertThat(abortException.result()).isSameAs(aborted),
                () -> assertThat(abortException.diagnostics()).isEqualTo(aborted.diagnostics()),
                () -> assertThat(failureException.getMessage()).isEqualTo(
                        "internal error[AN0660]: evaluation code threw `java.lang.IllegalStateException`: boom"),
                () -> assertThat(failureException.getCause()).isSameAs(failure),
                () -> assertThat(failureException.result()).isSameAs(failed),
                () -> assertThat(failureException.getStackTrace()).isNotEmpty());
    }

    @Test
    @DisplayName("an unresponsive exception has no cause and retains its result")
    void convertsUnresponsiveWithoutCause() {
        final EvaluationResult.Unresponsive<String> result =
                new EvaluationResult.Unresponsive<>(Duration.ofSeconds(1), AbortKind.DEADLINE);

        final EvaluationFailedException exception = new EvaluationFailedException(result);

        assertAll(
                () -> assertThat(exception.getCause()).isNull(),
                () -> assertThat(exception.result()).isSameAs(result),
                () -> assertThat(exception.diagnostics()).isEqualTo(result.diagnostics()));
    }

    @Test
    @DisplayName("construction rejects null, completed and cancelled results")
    void rejectsResultsThatDoNotBecomeDiagnosticFailures() {
        final EvaluationStats stats = stats();
        final EvaluationCancelled cancelled = cancelledAbort();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new EvaluationFailedException(null))
                        .withMessage("result"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new EvaluationFailedException(
                                new EvaluationResult.Completed<>("ok", stats)))
                        .withMessage("a completed evaluation does not fail"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new EvaluationFailedException(
                                new EvaluationResult.Aborted<>(cancelled, stats)))
                        .withMessage("a cancelled evaluation rethrows CancelledException"));
    }

    /**
     * Creates a locationless step abort at a literal limit of ten.
     *
     * @return the sticky step-limit abort
     */
    @NotNull
    private static StepLimitExceeded stepAbortAtTen() {
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxSteps(10L))
                .build();
        return catchThrowableOfType(StepLimitExceeded.class, () -> context.step(11L));
    }

    /**
     * Creates a locationless explicit cancellation abort.
     *
     * @return the sticky cancellation abort
     */
    @NotNull
    private static EvaluationCancelled cancelledAbort() {
        final ExecutionContext context = ExecutionContext.create();
        context.cancel();
        return catchThrowableOfType(EvaluationCancelled.class, context::checkpoint);
    }

    /**
     * Creates literal zero statistics.
     *
     * @return immutable zero statistics
     */
    @NotNull
    private static EvaluationStats stats() {
        return new EvaluationStats(0L, 0, 0L, 0L, Duration.ZERO);
    }
}
