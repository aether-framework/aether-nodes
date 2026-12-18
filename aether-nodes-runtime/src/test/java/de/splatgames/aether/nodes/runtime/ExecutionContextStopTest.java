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

import de.splatgames.aether.nodes.control.Cancellation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies evaluator stop requests, heap metering and native-stack poisoning in an execution context.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExecutionContextStopTest {

    /**
     * Locationless call site used to retain shadow-stack high-water marks.
     */
    private static final GuestCallSite SITE = new GuestCallSite("f", null);

    @Test
    @DisplayName("a deadline stop reports the context's effective deadline")
    void stopDeadlineReportsDeadlineExceeded() {
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withDeadline(Duration.ofSeconds(10)))
                .build();

        context.requestStop(ExecutionContext.STOP_DEADLINE);
        final DeadlineExceeded exceeded = catchThrowableOfType(DeadlineExceeded.class, context::checkpoint);

        assertThat(exceeded.deadline()).isEqualTo(Duration.ofSeconds(10));
    }

    @Test
    @DisplayName("an interruption stop reports interruption rather than linked cancellation")
    void stopInterruptedReportsInterruptedCancellation() {
        final ExecutionContext context = ExecutionContext.create();

        context.requestStop(ExecutionContext.STOP_INTERRUPTED);
        final EvaluationCancelled cancelled = catchThrowableOfType(EvaluationCancelled.class, context::checkpoint);

        assertAll(
                () -> assertThat(cancelled.interrupted()).isTrue(),
                () -> assertThat(cancelled.linkedCancellation()).isFalse());
    }

    @Test
    @DisplayName("the first evaluator stop request wins")
    void firstStopWins() {
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withDeadline(Duration.ofSeconds(10)))
                .build();

        context.requestStop(ExecutionContext.STOP_DEADLINE);
        context.requestStop(ExecutionContext.STOP_INTERRUPTED);

        assertThat(catchThrowableOfType(DeadlineExceeded.class, context::checkpoint)).isNotNull();
    }

    @Test
    @DisplayName("an explicit context cancellation precedes an evaluator stop")
    void ownCancelPrecedesStop() {
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withDeadline(Duration.ofSeconds(10)))
                .build();

        context.cancel();
        context.requestStop(ExecutionContext.STOP_DEADLINE);
        final EvaluationCancelled cancelled = catchThrowableOfType(EvaluationCancelled.class, context::checkpoint);

        assertAll(
                () -> assertThat(cancelled.interrupted()).isFalse(),
                () -> assertThat(cancelled.linkedCancellation()).isFalse());
    }

    @Test
    @DisplayName("linked cancellation precedes an evaluator stop")
    void linkedCancellationPrecedesStop() {
        final Cancellation linked = () -> true;
        final ExecutionContext context = ExecutionContext.builder()
                .cancellation(linked)
                .limits(ExecutionLimits.DEFAULTS.withDeadline(Duration.ofSeconds(10)))
                .build();

        context.requestStop(ExecutionContext.STOP_DEADLINE);
        final EvaluationCancelled cancelled = catchThrowableOfType(EvaluationCancelled.class, context::checkpoint);

        assertAll(
                () -> assertThat(cancelled.interrupted()).isFalse(),
                () -> assertThat(cancelled.linkedCancellation()).isTrue());
    }

    @Test
    @DisplayName("an evaluator deadline stop precedes the evaluating thread's interrupt flag")
    void stopPrecedesRawInterrupt() {
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withDeadline(Duration.ofSeconds(10)))
                .build();
        context.requestStop(ExecutionContext.STOP_DEADLINE);
        Thread.currentThread().interrupt();
        try {
            assertThat(catchThrowableOfType(DeadlineExceeded.class, context::checkpoint)).isNotNull();
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    @DisplayName("unknown evaluator stop reasons are rejected")
    void rejectsUnknownStopReason() {
        final ExecutionContext context = ExecutionContext.create();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> context.requestStop(ExecutionContext.STOP_NONE))
                .withMessage("unknown execution stop reason: 0");
    }

    @Test
    @DisplayName("the heap guard accepts its exact boundary and aborts one byte over")
    void heapGuardAbortsOneByteOverLimit() {
        final AtomicLong meter = new AtomicLong(1_000L);
        final ExecutionContext context = ExecutionContext.create();
        context.armHeapGuard(meter::get, 500L);

        meter.set(1_500L);
        context.checkpoint();
        meter.set(1_501L);
        final AllocationLimitExceeded exceeded =
                catchThrowableOfType(AllocationLimitExceeded.class, context::checkpoint);

        assertAll(
                () -> assertThat(exceeded.limit()).isEqualTo(500L),
                () -> assertThat(exceeded.requested()).isEqualTo(501L),
                () -> assertThat(exceeded.unit()).isSameAs(AllocationUnit.HEAP_BYTES));
    }

    @Test
    @DisplayName("a negative heap meter reading skips that guard check")
    void heapGuardSkipsNegativeMeter() {
        final AtomicLong meter = new AtomicLong(1_000L);
        final ExecutionContext context = ExecutionContext.create();
        context.armHeapGuard(meter::get, 500L);

        meter.set(-1L);
        context.checkpoint();

        assertThat(context.abort()).isNull();
    }

    @Test
    @DisplayName("a context rejects a second heap guard")
    void armHeapGuardTwiceFails() {
        final ExecutionContext context = ExecutionContext.create();
        context.armHeapGuard(() -> 0L, 1L);

        assertThatIllegalStateException()
                .isThrownBy(() -> context.armHeapGuard(() -> 0L, 1L))
                .withMessage("heap guard is already armed");
    }

    @Test
    @DisplayName("a context rejects a zero heap guard and a null meter")
    void armHeapGuardRejectsInvalidArguments() {
        final ExecutionContext context = ExecutionContext.create();

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> context.armHeapGuard(() -> 0L, 0L))
                        .withMessage("limitBytes must be positive: 0"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> context.armHeapGuard(null, 1L))
                        .withMessage("meter"));
    }

    @Test
    @DisplayName("native-stack poisoning uses the retained shadow-stack high-water mark")
    void poisonNativeStackUsesHighWaterMark() {
        final ExecutionContext context = ExecutionContext.create();
        for (int index = 0; index < 5; index++) {
            context.enterCall(SITE);
        }
        for (int index = 0; index < 5; index++) {
            context.exitCall();
        }

        final EvaluationAbort abort = context.poisonNativeStack();
        final CallDepthExceeded exceeded = (CallDepthExceeded) abort;

        assertAll(
                () -> assertThat(exceeded.depth()).isEqualTo(5),
                () -> assertThat(exceeded.nativeStack()).isTrue(),
                () -> assertThat(context.abort()).isSameAs(exceeded),
                () -> assertThat(catchThrowableOfType(EvaluationAbort.class, context::step)).isSameAs(exceeded));
    }

    @Test
    @DisplayName("native-stack poisoning keeps an earlier abort")
    void poisonNativeStackKeepsEarlierAbort() {
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxSteps(0))
                .build();
        final StepLimitExceeded first = catchThrowableOfType(StepLimitExceeded.class, context::step);

        assertThat(context.poisonNativeStack()).isSameAs(first);
    }
}
