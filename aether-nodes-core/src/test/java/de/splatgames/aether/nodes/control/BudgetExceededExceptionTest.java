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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies dimension-specific budget-exhaustion data and messages.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BudgetExceededExceptionTest {

    @Test
    @DisplayName("every dimension has a literal locale-independent message")
    void formatsDimensionMessages() {
        assertAll(
                () -> assertThat(new BudgetExceededException(BudgetDimension.STEPS, 5L, null))
                        .hasMessage("step limit of 5 exceeded"),
                () -> assertThat(new BudgetExceededException(BudgetDimension.DEPTH, 2L, null))
                        .hasMessage("nesting depth limit of 2 exceeded"),
                () -> assertThat(new BudgetExceededException(BudgetDimension.SIZE, 10L, null))
                        .hasMessage("size limit of 10 units exceeded"),
                () -> assertThat(new BudgetExceededException(BudgetDimension.TIME, 2_000L, null))
                        .hasMessage("time limit of 2000 ms exceeded"));
    }

    @Test
    @DisplayName("labels are retained and appended exactly, including an empty label")
    void appendsLabels() {
        final BudgetExceededException labelled =
                new BudgetExceededException(BudgetDimension.STEPS, 5L, "include");
        final BudgetExceededException empty =
                new BudgetExceededException(BudgetDimension.STEPS, 5L, "");

        assertAll(
                () -> assertThat(labelled.dimension()).isEqualTo(BudgetDimension.STEPS),
                () -> assertThat(labelled.limit()).isEqualTo(5L),
                () -> assertThat(labelled.label()).isEqualTo("include"),
                () -> assertThat(labelled).hasMessage("step limit of 5 exceeded in include"),
                () -> assertThat(empty).hasMessage("step limit of 5 exceeded in "));
    }

    @Test
    @DisplayName("zero is a valid stackless limit")
    void acceptsZeroLimit() {
        final BudgetExceededException exceeded =
                new BudgetExceededException(BudgetDimension.TIME, 0L, null);

        assertAll(
                () -> assertThat(exceeded.limit()).isZero(),
                () -> assertThat(exceeded).hasMessage("time limit of 0 ms exceeded"),
                () -> assertThat(exceeded.getStackTrace()).isEmpty(),
                () -> assertThat(exceeded.getCause()).isNull(),
                () -> assertThat(exceeded.getSuppressed()).isEmpty());
    }

    @Test
    @DisplayName("constructor validation reports the rejected dimension or limit")
    void validatesArguments() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new BudgetExceededException(null, 0L, null))
                        .withMessage("dimension"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new BudgetExceededException(BudgetDimension.SIZE, -1L, null))
                        .withMessage("limit must not be negative: -1"));
    }
}
