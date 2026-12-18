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
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.runtime.capability.CapabilitySet;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable per-run overrides and their shared default instance.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EvaluatorOverridesTest {

    @Test
    @DisplayName("defaults returns one shared value with no replacements")
    void defaultsAreSharedAndEmpty() {
        final Evaluator.Overrides defaults = Evaluator.Overrides.defaults();

        assertAll(
                () -> assertThat(defaults).isSameAs(Evaluator.Overrides.defaults()),
                () -> assertThat(defaults.limits()).isNull(),
                () -> assertThat(defaults.capabilities()).isNull(),
                () -> assertThat(defaults.cancellation()).isSameAs(Cancellation.NONE),
                () -> assertThat(defaults.budget()).isNull(),
                () -> assertThat(defaults.toString()).isEqualTo(
                        "Overrides[limits=default, capabilities=default, "
                                + "cancellation=Cancellation.NONE, budget=none]"));
    }

    @Test
    @DisplayName("with methods create copies and leave the receiver unchanged")
    void withMethodsCreateIndependentCopies() {
        final Evaluator.Overrides defaults = Evaluator.Overrides.defaults();
        final ExecutionLimits limits = ExecutionLimits.DEFAULTS.withMaxSteps(7L);
        final CapabilitySet capabilities = CapabilitySet.none();
        final Cancellation cancellation = () -> true;
        final Budget budget = Budget.create(BudgetLimits.defaults().withMaxSteps(10L));

        final Evaluator.Overrides withLimits = defaults.withLimits(limits);
        final Evaluator.Overrides withCapabilities = defaults.withCapabilities(capabilities);
        final Evaluator.Overrides withCancellation = defaults.withCancellation(cancellation);
        final Evaluator.Overrides withBudget = defaults.withBudget(budget);
        final Evaluator.Overrides withoutBudget = withBudget.withBudget(null);

        assertAll(
                () -> assertThat(withLimits).isNotSameAs(defaults),
                () -> assertThat(withLimits.limits()).isSameAs(limits),
                () -> assertThat(withCapabilities.capabilities()).isSameAs(capabilities),
                () -> assertThat(withCancellation.cancellation()).isSameAs(cancellation),
                () -> assertThat(withBudget.budget()).isSameAs(budget),
                () -> assertThat(withCancellation.withBudget(budget).toString()).isEqualTo(
                        "Overrides[limits=default, capabilities=default, cancellation=set, budget=set]"),
                () -> assertThat(withoutBudget).isNotSameAs(withBudget),
                () -> assertThat(withoutBudget.budget()).isNull(),
                () -> assertThat(defaults.limits()).isNull(),
                () -> assertThat(defaults.capabilities()).isNull(),
                () -> assertThat(defaults.cancellation()).isSameAs(Cancellation.NONE),
                () -> assertThat(defaults.budget()).isNull());
    }

    @Test
    @DisplayName("non-null override methods reject null")
    void rejectsNullReplacements() {
        final Evaluator.Overrides defaults = Evaluator.Overrides.defaults();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> defaults.withLimits(null))
                        .withMessage("limits"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> defaults.withCapabilities(null))
                        .withMessage("capabilities"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> defaults.withCancellation(null))
                        .withMessage("cancellation"));
    }
}
