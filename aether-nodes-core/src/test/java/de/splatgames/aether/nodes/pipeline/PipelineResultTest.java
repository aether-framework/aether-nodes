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

package de.splatgames.aether.nodes.pipeline;

import de.splatgames.aether.nodes.control.BudgetDimension;
import de.splatgames.aether.nodes.control.BudgetExceededException;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies result accessor matrices, fail-fast conversion and immutable timing snapshots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PipelineResultTest {

    @Test
    @DisplayName("completed results expose only output")
    void completedMatrix() {
        final PipelineResult<String> result = result(
                PipelineStatus.COMPLETED, "value", null, null, null);

        assertAll(
                () -> assertThat(result.isCompleted()).isTrue(),
                () -> assertThat(result.output()).isEqualTo("value"),
                () -> assertThat(result.outputOrThrow()).isEqualTo("value"),
                () -> assertThat(result.stoppedAt()).isNull(),
                () -> assertThat(result.failure()).isNull(),
                () -> assertThat(result.failedInput()).isNull());
    }

    @Test
    @DisplayName("stop-on-error results expose only the stopped phase")
    void stoppedMatrix() {
        final PipelineResult<String> result = result(
                PipelineStatus.STOPPED_ON_ERRORS, null, "check", null, null);

        final PipelineException thrown = assertThrows(PipelineException.class, result::outputOrThrow);

        assertAll(
                () -> assertThat(result.isCompleted()).isFalse(),
                () -> assertThat(result.output()).isNull(),
                () -> assertThat(result.stoppedAt()).isEqualTo("check"),
                () -> assertThat(result.failure()).isNull(),
                () -> assertThat(result.failedInput()).isNull(),
                () -> assertThat(thrown.result()).isSameAs(result),
                () -> assertThat(thrown.getCause()).isNull());
    }

    @Test
    @DisplayName("cancelled results expose the original cancellation and rethrow it by identity")
    void cancelledMatrix() {
        final CancelledException cancellation = CancelledException.shared();
        final PipelineResult<String> result = result(
                PipelineStatus.CANCELLED, null, "parse", cancellation, null);

        final CancelledException thrown = assertThrows(CancelledException.class, result::outputOrThrow);

        assertAll(
                () -> assertThat(result.output()).isNull(),
                () -> assertThat(result.stoppedAt()).isEqualTo("parse"),
                () -> assertThat(result.failure()).isSameAs(cancellation),
                () -> assertThat(result.failedInput()).isNull(),
                () -> assertThat(thrown).isSameAs(cancellation));
    }

    @Test
    @DisplayName("aborted results expose their abort but do not retain failed input")
    void abortedMatrix() {
        final BudgetExceededException abort =
                new BudgetExceededException(BudgetDimension.STEPS, 1L, "parse");
        final Object input = new Object();
        final PipelineResult<String> result = result(
                PipelineStatus.ABORTED, null, "parse", abort, null);

        final PipelineException thrown = assertThrows(PipelineException.class, result::outputOrThrow);

        assertAll(
                () -> assertThat(result.output()).isNull(),
                () -> assertThat(result.stoppedAt()).isEqualTo("parse"),
                () -> assertThat(result.failure()).isSameAs(abort),
                () -> assertThat(result.failedInput()).isNull(),
                () -> assertThat(result.failedInput()).isNotSameAs(input),
                () -> assertThat(thrown.result()).isSameAs(result));
    }

    @Test
    @DisplayName("failed results retain exactly the failing phase input")
    void failedMatrix() {
        final IllegalStateException failure = new IllegalStateException("broken");
        final Object input = new Object();
        final PipelineResult<String> result = result(
                PipelineStatus.FAILED, null, "parse", failure, input);

        final PipelineException thrown = assertThrows(PipelineException.class, result::outputOrThrow);

        assertAll(
                () -> assertThat(result.output()).isNull(),
                () -> assertThat(result.stoppedAt()).isEqualTo("parse"),
                () -> assertThat(result.failure()).isSameAs(failure),
                () -> assertThat(result.failedInput()).isSameAs(input),
                () -> assertThat(thrown.getCause()).isSameAs(failure));
    }

    @Test
    @DisplayName("constructor snapshots timings and access remains unmodifiable")
    void snapshotsTimings() {
        final List<PhaseTiming> mutable = new ArrayList<>();
        mutable.add(new PhaseTiming("parse", 3L, 0));
        final PipelineResult<String> result = new PipelineResult<>(PipelineStatus.COMPLETED, "value", null, null,
                null, DiagnosticList.empty(), mutable);
        mutable.add(new PhaseTiming("check", 4L, 0));

        assertAll(
                () -> assertThat(result.timings()).containsExactly(new PhaseTiming("parse", 3L, 0)),
                () -> assertThatThrownBy(() -> result.timings().add(new PhaseTiming("emit", 1L, 0)))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThat(result.toString()).isEqualTo(
                        "PipelineResult[status=COMPLETED, stoppedAt=null, phases=1, diagnostics=0]"));
    }

    @Test
    @DisplayName("constructor rejects required null values by parameter name")
    void rejectsRequiredNulls() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> new PipelineResult<String>(
                        null, null, null, null, null, DiagnosticList.empty(), List.of())).withMessage("status"),
                () -> assertThatNullPointerException().isThrownBy(() -> new PipelineResult<>(
                        PipelineStatus.COMPLETED, "value", null, null, null, null, List.of()))
                        .withMessage("diagnostics"),
                () -> assertThatNullPointerException().isThrownBy(() -> new PipelineResult<>(
                        PipelineStatus.COMPLETED, "value", null, null, null, DiagnosticList.empty(), null))
                        .withMessage("timings"));
    }

    /**
     * Creates a result with one stable timing and an empty diagnostic list.
     *
     * @param status the terminal status
     * @param output the optional output
     * @param stoppedAt the optional stopped phase
     * @param failure the optional failure
     * @param failedInput the optional failed input
     * @return a new result
     */
    @NotNull
    private static PipelineResult<String> result(@NotNull final PipelineStatus status,
                                                 @Nullable final String output,
                                                 @Nullable final String stoppedAt,
                                                 @Nullable final Throwable failure,
                                                 @Nullable final Object failedInput) {
        return new PipelineResult<>(status, output, stoppedAt, failure, failedInput,
                DiagnosticList.empty(), List.of(new PhaseTiming("parse", 1L, 0)));
    }
}
