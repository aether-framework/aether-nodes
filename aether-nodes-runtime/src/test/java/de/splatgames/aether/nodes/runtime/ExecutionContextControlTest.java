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

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.control.BudgetLimits;
import de.splatgames.aether.nodes.control.CancellationSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies explicit, linked and interrupt cancellation together with effective deadlines.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExecutionContextControlTest {

    @Test
    @DisplayName("create uses the documented independent defaults")
    void createsDefaultContext() {
        final ExecutionContext context = ExecutionContext.create();
        assertAll(
                () -> assertThat(context.limits()).isSameAs(ExecutionLimits.DEFAULTS),
                () -> assertThat(context.capabilities().types()).isEmpty(),
                () -> assertThat(context.rootName()).isEqualTo("<main>"),
                () -> assertThat(context.depth()).isZero(),
                () -> assertThat(context.stepsUsed()).isZero(),
                () -> assertThat(context.abort()).isNull(),
                () -> assertThat(context.toString()).isEqualTo(
                        "ExecutionContext[steps=0/1000000000, depth=0, aborted=none]"));
    }

    @Test
    @DisplayName("own cancellation is observed at the next slow path or immediate checkpoint")
    void observesOwnCancellation() {
        final ExecutionContext windowed = ExecutionContext.create();
        windowed.cancel();
        for (int index = 0; index < 4_096; index++) {
            windowed.step();
        }
        final EvaluationCancelled afterWindow = assertThrows(EvaluationCancelled.class, windowed::step);

        final ExecutionContext checkpointed = ExecutionContext.create();
        checkpointed.cancel();
        final EvaluationCancelled atCheckpoint = assertThrows(
                EvaluationCancelled.class, checkpointed::checkpoint);
        assertAll(
                () -> assertThat(afterWindow.interrupted()).isFalse(),
                () -> assertThat(afterWindow.linkedCancellation()).isFalse(),
                () -> assertThat(atCheckpoint.interrupted()).isFalse(),
                () -> assertThat(atCheckpoint.linkedCancellation()).isFalse());
    }

    @Test
    @DisplayName("builder and budget cancellation are linked while own cancellation has precedence")
    void observesLinkedCancellation() {
        final CancellationSource builderSource = CancellationSource.create();
        builderSource.cancel();
        final ExecutionContext builderCancelled = ExecutionContext.builder()
                .cancellation(builderSource.token())
                .build();
        final EvaluationCancelled fromBuilder = assertThrows(
                EvaluationCancelled.class, builderCancelled::checkpoint);

        final CancellationSource budgetSource = CancellationSource.create();
        final Budget budget = Budget.builder().cancellation(budgetSource.token()).build();
        final ExecutionContext budgetCancelled = ExecutionContext.builder().budget(budget).build();
        budgetSource.cancel();
        final EvaluationCancelled fromBudget = assertThrows(
                EvaluationCancelled.class, budgetCancelled::checkpoint);

        final CancellationSource bothSource = CancellationSource.create();
        bothSource.cancel();
        final ExecutionContext ownFirst = ExecutionContext.builder()
                .cancellation(bothSource.token())
                .build();
        ownFirst.cancel();
        final EvaluationCancelled fromOwn = assertThrows(EvaluationCancelled.class, ownFirst::checkpoint);

        assertAll(
                () -> assertThat(fromBuilder.linkedCancellation()).isTrue(),
                () -> assertThat(fromBudget.linkedCancellation()).isTrue(),
                () -> assertThat(fromOwn.linkedCancellation()).isFalse());
    }

    @Test
    @DisplayName("thread interruption aborts without clearing the caller's interrupt flag")
    void preservesInterruptFlag() {
        final ExecutionContext context = ExecutionContext.create();
        Thread.currentThread().interrupt();
        try {
            final EvaluationCancelled abort = assertThrows(EvaluationCancelled.class, context::checkpoint);
            assertAll(
                    () -> assertThat(abort.interrupted()).isTrue(),
                    () -> assertThat(abort.linkedCancellation()).isFalse(),
                    () -> assertThat(Thread.currentThread().isInterrupted()).isTrue());
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    @DisplayName("cancellation from another thread becomes visible within the configured window")
    void observesCrossThreadCancellation() throws InterruptedException {
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withCheckWindow(7))
                .build();
        final Thread thread = Thread.ofPlatform().start(context::cancel);
        thread.join(60_000L);
        assertThat(thread.isAlive()).isFalse();

        final int[] attempts = {0};
        while (attempts[0] <= 8) {
            attempts[0]++;
            try {
                context.step();
            } catch (final EvaluationCancelled ignored) {
                break;
            }
        }
        assertAll(
                () -> assertThat(context.abort()).isInstanceOf(EvaluationCancelled.class),
                () -> assertThat(attempts[0]).isLessThanOrEqualTo(8));
    }

    @Test
    @DisplayName("a fake clock observes the deadline at the exact nanosecond")
    void enforcesExactDeadline() {
        final long[] now = {0L};
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withDeadline(Duration.ofMillis(50L)))
                .clock(() -> now[0])
                .build();
        now[0] = 49_999_999L;
        assertThatNoException().isThrownBy(context::checkpoint);
        now[0] = 50_000_000L;
        final DeadlineExceeded abort = assertThrows(DeadlineExceeded.class, context::checkpoint);

        assertAll(
                () -> assertThat(abort.deadline()).isEqualTo(Duration.ofMillis(50L)),
                () -> assertThat(abort.getMessage()).isEqualTo("evaluation exceeded its deadline of 50 ms"));
    }

    @Test
    @DisplayName("a linked budget supplies a full, remaining or already elapsed deadline")
    void usesBudgetDeadline() {
        final long[] now = {0L};
        final Budget budget = Budget.builder()
                .limits(BudgetLimits.defaults().withTimeout(Duration.ofMillis(50L)))
                .clock(() -> now[0])
                .build();
        final ExecutionContext earlier = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withDeadline(Duration.ofSeconds(10L)))
                .budget(budget)
                .clock(() -> now[0])
                .build();
        now[0] = 50_000_000L;
        final DeadlineExceeded elapsed = assertThrows(DeadlineExceeded.class, earlier::checkpoint);

        final long[] partiallyElapsedNow = {0L};
        final Budget partiallyElapsedBudget = Budget.builder()
                .limits(BudgetLimits.defaults().withTimeout(Duration.ofMillis(50L)))
                .clock(() -> partiallyElapsedNow[0])
                .build();
        partiallyElapsedNow[0] = 20_000_000L;
        final ExecutionContext partlyElapsed = ExecutionContext.builder()
                .budget(partiallyElapsedBudget)
                .clock(() -> partiallyElapsedNow[0])
                .build();
        partiallyElapsedNow[0] = 49_999_999L;
        assertThatNoException().isThrownBy(partlyElapsed::checkpoint);
        partiallyElapsedNow[0] = 50_000_000L;
        final DeadlineExceeded remaining = assertThrows(DeadlineExceeded.class, partlyElapsed::checkpoint);

        final long[] expiredNow = {0L};
        final Budget expiredBudget = Budget.builder()
                .limits(BudgetLimits.defaults().withTimeout(Duration.ofMillis(50L)))
                .clock(() -> expiredNow[0])
                .build();
        expiredNow[0] = 50_000_000L;
        final ExecutionContext expired = ExecutionContext.builder()
                .budget(expiredBudget)
                .clock(() -> expiredNow[0])
                .build();
        final DeadlineExceeded immediate = assertThrows(DeadlineExceeded.class, expired::checkpoint);

        assertAll(
                () -> assertThat(elapsed.deadline()).isEqualTo(Duration.ofMillis(50L)),
                () -> assertThat(remaining.deadline()).isEqualTo(Duration.ofMillis(30L)),
                () -> assertThat(immediate.deadline()).isEqualTo(Duration.ZERO));
    }

    @Test
    @DisplayName("without a deadline the clock is read only at build and statistics")
    void avoidsClockReadsOnSlowPathsWithoutDeadline() {
        final AtomicInteger reads = new AtomicInteger();
        final ExecutionContext context = ExecutionContext.builder()
                .clock(() -> reads.getAndIncrement())
                .build();
        context.checkpoint();
        assertThat(reads).hasValue(1);
        context.stats();
        assertThat(reads).hasValue(2);
    }

    @Test
    @DisplayName("builder and statement reference parameters reject null by name")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullConfiguration() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ExecutionContext.builder().limits(null))
                        .withMessage("limits"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ExecutionContext.builder().capabilities(null))
                        .withMessage("capabilities"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ExecutionContext.builder().cancellation(null))
                        .withMessage("cancellation"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ExecutionContext.builder().rootName(null))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ExecutionContext.builder().clock(null))
                        .withMessage("nanoTime"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ExecutionContext.create().statement(null))
                        .withMessage("span"));
    }

    @Test
    @DisplayName("a deadline beyond signed nanoseconds saturates without conversion failure")
    void saturatesHugeDeadline() {
        final AtomicInteger reads = new AtomicInteger();
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withDeadline(Duration.ofDays(200_000L)))
                .clock(() -> reads.getAndIncrement())
                .build();
        assertThatNoException().isThrownBy(context::checkpoint);
        assertThat(reads).hasValue(1);
    }
}
