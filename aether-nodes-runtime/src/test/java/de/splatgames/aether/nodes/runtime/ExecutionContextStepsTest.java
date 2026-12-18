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
import de.splatgames.aether.nodes.control.BudgetDimension;
import de.splatgames.aether.nodes.control.BudgetLimits;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies exact step accounting, sticky poisoning and linked-budget settlement.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExecutionContextStepsTest {

    @ParameterizedTest(name = "window {0}")
    @ValueSource(ints = {1, 7, 4096})
    @DisplayName("the first single step beyond a finite limit aborts without counting the rejected charge")
    void enforcesExactSingleStepLimit(final int window) {
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxSteps(10L).withCheckWindow(window))
                .build();
        for (int index = 0; index < 10; index++) {
            context.step();
        }
        final StepLimitExceeded abort = assertThrows(StepLimitExceeded.class, context::step);

        assertAll(
                () -> assertThat(abort.limit()).isEqualTo(10L),
                () -> assertThat(abort.sharedBudget()).isFalse(),
                () -> assertThat(context.stepsUsed()).isEqualTo(10L),
                () -> assertThat(context.remainingSteps()).isZero(),
                () -> assertThat(context.abort()).isSameAs(abort));
    }

    @ParameterizedTest(name = "window {0}")
    @ValueSource(ints = {1, 7, 4096})
    @DisplayName("bulk charges are all-or-nothing at a finite limit")
    void enforcesExactBulkLimit(final int window) {
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxSteps(10L).withCheckWindow(window))
                .build();
        context.step(8L);
        final StepLimitExceeded abort = assertThrows(StepLimitExceeded.class, () -> context.step(5L));

        assertAll(
                () -> assertThat(abort.limit()).isEqualTo(10L),
                () -> assertThat(context.stepsUsed()).isEqualTo(8L),
                () -> assertThat(context.remainingSteps()).isEqualTo(2L));
    }

    @Test
    @DisplayName("zero charges and checkpoints remain valid at a zero or exactly reached limit")
    void acceptsZeroChargesAtLimit() {
        final ExecutionContext zero = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxSteps(0L))
                .build();
        zero.step(0L);
        zero.checkpoint();
        final StepLimitExceeded zeroAbort = assertThrows(StepLimitExceeded.class, zero::step);

        final ExecutionContext exact = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxSteps(2L))
                .build();
        exact.step(2L);
        assertThatNoException().isThrownBy(() -> exact.step(0L));
        assertAll(
                () -> assertThat(zeroAbort.limit()).isZero(),
                () -> assertThat(zero.stepsUsed()).isZero(),
                () -> assertThat(exact.stepsUsed()).isEqualTo(2L));
    }

    @Test
    @DisplayName("negative bulk costs are rejected before work and before sticky poisoning")
    void rejectsNegativeCostsFirst() {
        final ExecutionContext healthy = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxSteps(0L))
                .build();
        assertThatIllegalArgumentException()
                .isThrownBy(() -> healthy.step(-1L))
                .withMessage("cost must not be negative: -1");
        final StepLimitExceeded abort = assertThrows(StepLimitExceeded.class, healthy::step);
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> healthy.step(-1L))
                        .withMessage("cost must not be negative: -1"),
                () -> assertThat(healthy.abort()).isSameAs(abort),
                () -> assertThat(healthy.stepsUsed()).isZero());
    }

    @Test
    @DisplayName("every work operation repeatedly rethrows the same poison instance")
    void keepsPoisonStickyAcrossOperations() {
        final SourceMap sources = SourceMap.create();
        final Span span = sources.addRoot(SourceText.of("guest", "x")).span(0, 1);
        final GuestCallSite site = new GuestCallSite("f", span);
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxSteps(0L))
                .build();
        context.enterCall(site);
        final StepLimitExceeded abort = assertThrows(StepLimitExceeded.class, context::step);

        for (int repeat = 0; repeat < 3; repeat++) {
            assertAll(
                    () -> assertThat(assertThrows(EvaluationAbort.class, context::step)).isSameAs(abort),
                    () -> assertThat(assertThrows(EvaluationAbort.class, () -> context.step(0L))).isSameAs(abort),
                    () -> assertThat(assertThrows(
                            EvaluationAbort.class, () -> context.step(Long.MAX_VALUE))).isSameAs(abort),
                    () -> assertThat(assertThrows(
                            EvaluationAbort.class, () -> context.statement(span))).isSameAs(abort),
                    () -> assertThat(assertThrows(
                            EvaluationAbort.class, () -> context.enterCall(site))).isSameAs(abort),
                    () -> assertThat(assertThrows(
                            EvaluationAbort.class, () -> context.allocate(0L))).isSameAs(abort),
                    () -> assertThat(assertThrows(
                            EvaluationAbort.class, () -> context.output(0L))).isSameAs(abort),
                    () -> assertThat(assertThrows(
                            EvaluationAbort.class, context::checkpoint)).isSameAs(abort));
        }
        assertThatNoException().isThrownBy(() -> {
            context.exitCall();
            context.unwindTo(context.depthMark());
            context.settle();
            context.cancel();
        });
        assertAll(
                () -> assertThat(context.depth()).isZero(),
                () -> assertThat(context.stepsUsed()).isZero(),
                () -> assertThat(context.abort()).isSameAs(abort));
    }

    @Test
    @DisplayName("unlimited counters saturate without overflow")
    void saturatesUnlimitedCounters() {
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.UNLIMITED)
                .build();
        context.step(Long.MAX_VALUE);
        context.step(Long.MAX_VALUE);
        context.allocate(Long.MAX_VALUE);
        context.allocate(Long.MAX_VALUE);
        context.output(Long.MAX_VALUE);
        context.output(Long.MAX_VALUE);

        assertAll(
                () -> assertThat(context.stepsUsed()).isEqualTo(Long.MAX_VALUE),
                () -> assertThat(context.remainingSteps()).isEqualTo(Long.MAX_VALUE),
                () -> assertThat(context.allocationUnitsUsed()).isEqualTo(Long.MAX_VALUE),
                () -> assertThat(context.outputCharsUsed()).isEqualTo(Long.MAX_VALUE),
                () -> assertThat(context.abort()).isNull());
    }

    @Test
    @DisplayName("a maximal rejected charge cannot overflow finite accounting")
    void rejectsMaximalChargeWithoutOverflow() {
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxSteps(1_000L))
                .build();
        for (int index = 0; index < 10; index++) {
            context.step();
        }
        assertThrows(StepLimitExceeded.class, () -> context.step(Long.MAX_VALUE));
        assertThat(context.stepsUsed()).isEqualTo(10L);
    }

    @Test
    @DisplayName("linked budgets are billed at windows and report shared exhaustion")
    void billsLinkedBudget() {
        final Budget budget = Budget.create(BudgetLimits.defaults().withMaxSteps(1_000L));
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withCheckWindow(100))
                .budget(budget)
                .build();
        for (int index = 0; index < 1_009; index++) {
            context.step();
        }
        final StepLimitExceeded abort = assertThrows(StepLimitExceeded.class, context::step);

        final ExecutionContext second = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withCheckWindow(100))
                .budget(budget)
                .build();
        for (int index = 0; index < 100; index++) {
            second.step();
        }
        final StepLimitExceeded secondAbort = assertThrows(StepLimitExceeded.class, second::step);

        assertAll(
                () -> assertThat(abort.sharedBudget()).isTrue(),
                () -> assertThat(abort.limit()).isEqualTo(1_000L),
                () -> assertThat(context.stepsUsed()).isEqualTo(1_009L),
                () -> assertThat(budget.steps()).isEqualTo(909L),
                () -> assertThat(budget.exhaustion()).isNotNull(),
                () -> assertThat(budget.exhaustion().dimension()).isSameAs(BudgetDimension.STEPS),
                () -> assertThat(secondAbort.sharedBudget()).isTrue(),
                () -> assertThat(second.stepsUsed()).isEqualTo(100L));
    }

    @Test
    @DisplayName("a budget exhausted in another dimension retains its sticky reason")
    void retainsEarlierBudgetExhaustionReason() {
        final Budget budget = Budget.create(BudgetLimits.defaults().withMaxSteps(1_000L));
        budget.exhaust(BudgetDimension.DEPTH);
        final ExecutionContext context = ExecutionContext.builder().budget(budget).build();
        final StepLimitExceeded abort = assertThrows(StepLimitExceeded.class, context::checkpoint);

        assertAll(
                () -> assertThat(abort.sharedBudget()).isTrue(),
                () -> assertThat(budget.exhaustion()).isNotNull(),
                () -> assertThat(budget.exhaustion().dimension()).isSameAs(BudgetDimension.DEPTH));
    }

    @Test
    @DisplayName("settlement bills accepted partial windows exactly once and never throws on rejection")
    void settlesPartialWindows() {
        final Budget budget = Budget.create(BudgetLimits.defaults().withMaxSteps(1_000L));
        final ExecutionContext context = ExecutionContext.builder().budget(budget).build();
        context.step(300L);
        context.settle();
        context.settle();
        context.step(10L);
        context.settle();

        final Budget shortBudget = Budget.create(BudgetLimits.defaults().withMaxSteps(250L));
        final ExecutionContext rejected = ExecutionContext.builder().budget(shortBudget).build();
        rejected.step(300L);
        assertThatNoException().isThrownBy(rejected::settle);

        assertAll(
                () -> assertThat(budget.steps()).isEqualTo(310L),
                () -> assertThat(shortBudget.exhaustion()).isNotNull(),
                () -> assertThat(shortBudget.exhaustion().dimension()).isSameAs(BudgetDimension.STEPS));
    }

    @ParameterizedTest(name = "window {0}")
    @ValueSource(ints = {1, 7, 4096})
    @DisplayName("a bulk charge that exactly reaches a finite limit succeeds before the next charge aborts")
    void acceptsBulkChargeAtExactLimit(final int window) {
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxSteps(10L).withCheckWindow(window))
                .build();
        context.step(8L);
        context.step(2L);
        final StepLimitExceeded abort = assertThrows(StepLimitExceeded.class, context::step);

        assertAll(
                () -> assertThat(abort.limit()).isEqualTo(10L),
                () -> assertThat(context.stepsUsed()).isEqualTo(10L),
                () -> assertThat(context.remainingSteps()).isZero());
    }

    @Test
    @DisplayName("a zero charge at empty fuel defers cancellation polling until a slow-path operation")
    void defersCancellationPollingForZeroChargeAtEmptyFuel() {
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxSteps(10L).withCheckWindow(1))
                .build();
        context.step();
        context.cancel();

        assertThatNoException().isThrownBy(() -> context.step(0L));
        assertThat(context.abort()).isNull();
        assertThrows(EvaluationCancelled.class, context::checkpoint);
    }

    @Test
    @DisplayName("linked budgets are charged at slow paths rather than on every accepted step")
    void chargesLinkedBudgetAtSlowPaths() {
        final Budget singleStepBudget = Budget.create(BudgetLimits.defaults().withMaxSteps(1_000L));
        final ExecutionContext singleStepContext = ExecutionContext.builder().budget(singleStepBudget).build();
        for (int index = 0; index < 4_096; index++) {
            singleStepContext.step();
        }
        final StepLimitExceeded singleStepAbort = assertThrows(StepLimitExceeded.class, singleStepContext::step);

        final Budget bulkBudget = Budget.create(BudgetLimits.defaults().withMaxSteps(1_000L));
        final ExecutionContext bulkContext = ExecutionContext.builder()
                .limits(ExecutionLimits.UNLIMITED)
                .budget(bulkBudget)
                .build();
        bulkContext.step(500L);
        assertThatNoException().isThrownBy(() -> bulkContext.step(600L));

        assertAll(
                () -> assertThat(singleStepAbort.sharedBudget()).isTrue(),
                () -> assertThat(singleStepContext.stepsUsed()).isEqualTo(4_096L),
                () -> assertThat(singleStepBudget.steps()).isZero(),
                () -> assertThat(bulkContext.stepsUsed()).isEqualTo(1_100L),
                () -> assertThat(bulkBudget.steps()).isZero());
    }

    @Test
    @DisplayName("an own step-limit abort bills the final accepted partial window to a linked budget")
    void billsAcceptedPartialWindowWhenOwnStepLimitAborts() {
        final Budget budget = Budget.create(BudgetLimits.defaults().withMaxSteps(100L));
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxSteps(10L).withCheckWindow(7))
                .budget(budget)
                .build();
        for (int index = 0; index < 10; index++) {
            context.step();
        }
        final StepLimitExceeded abort = assertThrows(StepLimitExceeded.class, context::step);

        assertAll(
                () -> assertThat(abort.sharedBudget()).isFalse(),
                () -> assertThat(context.stepsUsed()).isEqualTo(10L),
                () -> assertThat(budget.steps()).isEqualTo(10L),
                () -> assertThat(budget.exhaustion()).isNull());
    }

}
