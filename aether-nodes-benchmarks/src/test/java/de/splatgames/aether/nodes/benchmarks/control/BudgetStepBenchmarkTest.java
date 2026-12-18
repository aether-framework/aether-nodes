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

package de.splatgames.aether.nodes.benchmarks.control;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that budget benchmark variants preserve the work-loop result.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BudgetStepBenchmarkTest {

    @Test
    @DisplayName("interval-one charges preserve work across repeated invocations")
    void runsSmallestParametersRepeatedly() {
        final BudgetStepBenchmark benchmark = new BudgetStepBenchmark();
        benchmark.checkInterval = 1;
        benchmark.setUpText();
        benchmark.newBudget();
        final int workOnly = benchmark.workOnly();
        final int firstStep = benchmark.workWithStep();
        final int secondStep = benchmark.workWithStep();
        final int reserved = benchmark.workWithTryCharge();

        assertAll(
                () -> assertThat(firstStep).isEqualTo(workOnly),
                () -> assertThat(secondStep).isEqualTo(workOnly),
                () -> assertThat(reserved).isEqualTo(workOnly));
    }

    @Test
    @DisplayName("windowed charges preserve work across repeated invocations")
    void runsWindowedParametersRepeatedly() {
        final BudgetStepBenchmark benchmark = new BudgetStepBenchmark();
        benchmark.checkInterval = 1024;
        benchmark.setUpText();
        benchmark.newBudget();
        final int workOnly = benchmark.workOnly();
        final int firstStep = benchmark.workWithStep();
        final int secondStep = benchmark.workWithStep();

        assertAll(
                () -> assertThat(firstStep).isEqualTo(workOnly),
                () -> assertThat(secondStep).isEqualTo(workOnly));
    }

    @Test
    @DisplayName("unsupported check intervals are rejected before measurement")
    void rejectsUnsupportedInterval() {
        final BudgetStepBenchmark benchmark = new BudgetStepBenchmark();
        benchmark.checkInterval = 0;

        assertThatIllegalArgumentException()
                .isThrownBy(benchmark::newBudget)
                .withMessage("checkInterval must be in [1, 1048576]: 0");
    }

}
