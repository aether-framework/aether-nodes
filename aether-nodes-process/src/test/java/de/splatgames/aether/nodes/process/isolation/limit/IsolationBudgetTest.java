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

package de.splatgames.aether.nodes.process.isolation.limit;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic isolation-budget values and bounds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IsolationBudgetTest {

    @Test
    void exposesLiteralDefaultsAndSharedInstance() {
        final IsolationBudget budget = IsolationBudget.defaults();
        assertAll(
                () -> assertThat(IsolationBudget.defaults()).isSameAs(budget),
                () -> assertThat(budget.steps()).isEqualTo(100_000_000L),
                () -> assertThat(budget.callDepth()).isEqualTo(10_000),
                () -> assertThat(budget.allocationUnits()).isEqualTo(268_435_456L),
                () -> assertThat(budget.outputChars()).isEqualTo(1_048_576L));
    }

    @Test
    void validatesEveryLowerBound() {
        assertAll(
                () -> assertThat(new IsolationBudget(1, 1, 1, 0))
                        .isEqualTo(new IsolationBudget(1, 1, 1, 0)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new IsolationBudget(0, 1, 1, 0))
                        .withMessageContaining("steps").withMessageContaining("0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new IsolationBudget(1, 0, 1, 0))
                        .withMessageContaining("callDepth").withMessageContaining("0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new IsolationBudget(1, 1, 0, 0))
                        .withMessageContaining("allocationUnits").withMessageContaining("0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new IsolationBudget(1, 1, 1, -1))
                        .withMessageContaining("outputChars").withMessageContaining("-1"));
    }

    @Test
    void copyMethodsChangeOnlySelectedComponent() {
        final IsolationBudget original = new IsolationBudget(2, 3, 4, 5);
        assertAll(
                () -> assertThat(original.withSteps(6)).isEqualTo(new IsolationBudget(6, 3, 4, 5)),
                () -> assertThat(original.withCallDepth(6)).isEqualTo(new IsolationBudget(2, 6, 4, 5)),
                () -> assertThat(original.withAllocationUnits(6)).isEqualTo(new IsolationBudget(2, 3, 6, 5)),
                () -> assertThat(original.withOutputChars(6)).isEqualTo(new IsolationBudget(2, 3, 4, 6)),
                () -> assertThat(original).isEqualTo(new IsolationBudget(2, 3, 4, 5)),
                () -> assertThat(original.hashCode()).isNotEqualTo(original.withOutputChars(6).hashCode()));
    }
}
