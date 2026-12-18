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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable budget-limit defaults, copies and validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BudgetLimitsTest {

    @Test
    @DisplayName("defaults are cached generous limits with no timeout")
    void returnsCachedDefaults() {
        final BudgetLimits defaults = BudgetLimits.defaults();

        assertAll(
                () -> assertThat(defaults).isSameAs(BudgetLimits.defaults()),
                () -> assertThat(defaults)
                        .isEqualTo(new BudgetLimits(100_000_000L, 10_000, 1_073_741_824L, null)),
                () -> assertThat(BudgetLimits.DEFAULT_MAX_STEPS).isEqualTo(100_000_000L),
                () -> assertThat(BudgetLimits.DEFAULT_MAX_DEPTH).isEqualTo(10_000),
                () -> assertThat(BudgetLimits.DEFAULT_MAX_SIZE).isEqualTo(1_073_741_824L),
                () -> assertThat(defaults).hasToString(
                        "BudgetLimits[maxSteps=100000000, maxDepth=10000, maxSize=1073741824, timeout=null]"));
    }

    @Test
    @DisplayName("withers replace exactly one record component")
    void copiesOneComponentAtATime() {
        final BudgetLimits original = new BudgetLimits(2L, 3, 4L, Duration.ofSeconds(5L));

        assertAll(
                () -> assertThat(original.withMaxSteps(7L))
                        .isEqualTo(new BudgetLimits(7L, 3, 4L, Duration.ofSeconds(5L))),
                () -> assertThat(original.withMaxDepth(8))
                        .isEqualTo(new BudgetLimits(2L, 8, 4L, Duration.ofSeconds(5L))),
                () -> assertThat(original.withMaxSize(9L))
                        .isEqualTo(new BudgetLimits(2L, 3, 9L, Duration.ofSeconds(5L))),
                () -> assertThat(original.withTimeout(Duration.ofNanos(1L)))
                        .isEqualTo(new BudgetLimits(2L, 3, 4L, Duration.ofNanos(1L))),
                () -> assertThat(original.withTimeout(null)).isEqualTo(new BudgetLimits(2L, 3, 4L, null)));
    }

    @Test
    @DisplayName("one is accepted for every numeric limit and one nanosecond is a positive timeout")
    void acceptsMinimumLimits() {
        final BudgetLimits limits = new BudgetLimits(1L, 1, 1L, Duration.ofNanos(1L));

        assertAll(
                () -> assertThat(limits.maxSteps()).isEqualTo(1L),
                () -> assertThat(limits.maxDepth()).isEqualTo(1),
                () -> assertThat(limits.maxSize()).isEqualTo(1L),
                () -> assertThat(limits.timeout()).isEqualTo(Duration.ofNanos(1L)));
    }

    @Test
    @DisplayName("zero numeric limits are rejected in component order with literal messages")
    void rejectsZeroNumericLimits() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new BudgetLimits(0L, 1, 1L, null))
                        .withMessage("maxSteps must be at least 1: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new BudgetLimits(1L, 0, 1L, null))
                        .withMessage("maxDepth must be at least 1: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new BudgetLimits(1L, 1, 0L, null))
                        .withMessage("maxSize must be at least 1: 0"));
    }

    @Test
    @DisplayName("zero and negative timeouts are rejected with their duration text")
    void rejectsNonPositiveTimeouts() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new BudgetLimits(1L, 1, 1L, Duration.ZERO))
                        .withMessage("timeout must be positive: PT0S"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new BudgetLimits(1L, 1, 1L, Duration.ofNanos(-1L)))
                        .withMessage("timeout must be positive: PT-0.000000001S"));
    }

    @Test
    @DisplayName("withers validate replacement values through the canonical constructor")
    void withersValidateReplacements() {
        final BudgetLimits limits = BudgetLimits.defaults();

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> limits.withMaxSteps(0L))
                        .withMessage("maxSteps must be at least 1: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> limits.withMaxDepth(0))
                        .withMessage("maxDepth must be at least 1: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> limits.withMaxSize(0L))
                        .withMessage("maxSize must be at least 1: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> limits.withTimeout(Duration.ZERO))
                        .withMessage("timeout must be positive: PT0S"));
    }
}
