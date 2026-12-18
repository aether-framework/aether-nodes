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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies exact language-allocation and output-character accounting.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExecutionContextUnitsTest {

    @Test
    @DisplayName("allocation charges are exact and rejected charges are not counted")
    void enforcesAllocationLimit() {
        final ExecutionContext rejected = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxAllocationUnits(100L))
                .build();
        rejected.allocate(60L);
        final AllocationLimitExceeded abort = assertThrows(
                AllocationLimitExceeded.class, () -> rejected.allocate(41L));

        final ExecutionContext exact = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxAllocationUnits(100L))
                .build();
        exact.allocate(60L);
        exact.allocate(40L);
        assertThrows(AllocationLimitExceeded.class, () -> exact.allocate(1L));

        assertAll(
                () -> assertThat(abort.limit()).isEqualTo(100L),
                () -> assertThat(abort.requested()).isEqualTo(41L),
                () -> assertThat(abort.unit()).isSameAs(AllocationUnit.UNITS),
                () -> assertThat(rejected.allocationUnitsUsed()).isEqualTo(60L),
                () -> assertThat(exact.allocationUnitsUsed()).isEqualTo(100L));
    }

    @Test
    @DisplayName("output charges are exact and rejected charges are not counted")
    void enforcesOutputLimit() {
        final ExecutionContext rejected = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxOutputChars(100L))
                .build();
        rejected.output(60L);
        final OutputLimitExceeded abort = assertThrows(OutputLimitExceeded.class, () -> rejected.output(41L));

        final ExecutionContext exact = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxOutputChars(100L))
                .build();
        exact.output(60L);
        exact.output(40L);
        assertThrows(OutputLimitExceeded.class, () -> exact.output(1L));

        assertAll(
                () -> assertThat(abort.limit()).isEqualTo(100L),
                () -> assertThat(abort.requested()).isEqualTo(41L),
                () -> assertThat(rejected.outputCharsUsed()).isEqualTo(60L),
                () -> assertThat(exact.outputCharsUsed()).isEqualTo(100L));
    }

    @Test
    @DisplayName("maximal finite charges abort without overflow and negative charges are rejected")
    void rejectsInvalidOrOverflowingCharges() {
        final ExecutionContext allocation = ExecutionContext.create();
        final ExecutionContext output = ExecutionContext.create();
        assertAll(
                () -> assertThat(assertThrows(
                        AllocationLimitExceeded.class,
                        () -> allocation.allocate(Long.MAX_VALUE)).requested()).isEqualTo(Long.MAX_VALUE),
                () -> assertThat(assertThrows(
                        OutputLimitExceeded.class,
                        () -> output.output(Long.MAX_VALUE)).requested()).isEqualTo(Long.MAX_VALUE),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ExecutionContext.create().allocate(-1L))
                        .withMessage("units must not be negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ExecutionContext.create().output(-1L))
                        .withMessage("chars must not be negative: -1"));
    }

    @Test
    @DisplayName("allocation and output aborts bill accepted partial step windows to linked budgets")
    void billsAcceptedStepsWhenUnitLimitsAbort() {
        final Budget allocationBudget = Budget.create(BudgetLimits.defaults().withMaxSteps(100L));
        final ExecutionContext allocation = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxAllocationUnits(0L))
                .budget(allocationBudget)
                .build();
        allocation.step(5L);
        final AllocationLimitExceeded allocationAbort = assertThrows(
                AllocationLimitExceeded.class, () -> allocation.allocate(1L));

        final Budget outputBudget = Budget.create(BudgetLimits.defaults().withMaxSteps(100L));
        final ExecutionContext output = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxOutputChars(0L))
                .budget(outputBudget)
                .build();
        output.step(5L);
        final OutputLimitExceeded outputAbort = assertThrows(OutputLimitExceeded.class, () -> output.output(1L));

        assertAll(
                () -> assertThat(allocationAbort).isSameAs(allocation.abort()),
                () -> assertThat(allocationBudget.steps()).isEqualTo(5L),
                () -> assertThat(outputAbort).isSameAs(output.abort()),
                () -> assertThat(outputBudget.steps()).isEqualTo(5L));
    }

    @Test
    @DisplayName("a rejected poison-time budget bill records shared exhaustion without replacing the abort")
    void retainsUnitAbortWhenFinalBudgetBillIsRejected() {
        final Budget budget = Budget.create(BudgetLimits.defaults().withMaxSteps(4L));
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxAllocationUnits(0L))
                .budget(budget)
                .build();
        context.step(5L);
        final AllocationLimitExceeded abort = assertThrows(AllocationLimitExceeded.class, () -> context.allocate(1L));

        assertAll(
                () -> assertThat(context.abort()).isSameAs(abort),
                () -> assertThat(budget.steps()).isZero(),
                () -> assertThat(budget.exhaustion()).isNotNull(),
                () -> assertThat(budget.exhaustion().dimension()).isSameAs(BudgetDimension.STEPS));
    }

}
