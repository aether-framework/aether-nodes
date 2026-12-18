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

package de.splatgames.aether.nodes.runtime.determinism;

import de.splatgames.aether.nodes.runtime.AllocationLimitExceeded;
import de.splatgames.aether.nodes.runtime.EvaluationAbort;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.OutputLimitExceeded;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies locale-independent text conversion and allocation-charged repetition.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GuestTextTest {

    @Test
    @DisplayName("the deterministic repeat limit has its fixed value")
    void hasFixedRepeatLimit() {
        assertThat(GuestText.MAX_REPEAT_LENGTH).isEqualTo(1_073_741_819);
    }

    @Test
    @DisplayName("double formatting uses the documented shortest round-trip spellings")
    void formatsDoublesCanonically() {
        assertAll(
                () -> assertThat(GuestText.formatDouble(2.0E23)).isEqualTo("2.0E23"),
                () -> assertThat(GuestText.formatDouble(1.0E-5)).isEqualTo("1.0E-5"),
                () -> assertThat(GuestText.formatDouble(-0.0)).isEqualTo("-0.0"),
                () -> assertThat(GuestText.formatDouble(0.1 + 0.2)).isEqualTo("0.30000000000000004"),
                () -> assertThat(GuestText.formatDouble(1.0E7)).isEqualTo("1.0E7"),
                () -> assertThat(GuestText.formatDouble(0.001)).isEqualTo("0.001"),
                () -> assertThat(GuestText.formatDouble(Double.MIN_VALUE)).isEqualTo("4.9E-324"),
                () -> assertThat(GuestText.formatDouble(Double.NaN)).isEqualTo("NaN"),
                () -> assertThat(GuestText.formatDouble(Double.NEGATIVE_INFINITY)).isEqualTo("-Infinity"));
    }

    @Test
    @DisplayName("long formatting is ungrouped and locale independent")
    void formatsLongsCanonically() {
        assertAll(
                () -> assertThat(GuestText.formatLong(Long.MIN_VALUE)).isEqualTo("-9223372036854775808"),
                () -> assertThat(GuestText.formatLong(0L)).isEqualTo("0"),
                () -> assertThat(GuestText.formatLong(Long.MAX_VALUE)).isEqualTo("9223372036854775807"));
    }

    @Test
    @DisplayName("case mapping ignores the process default locale and permits expansion")
    void mapsCaseWithRootLocale() {
        final Locale previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr"));
            assertAll(
                    () -> assertThat(GuestText.lowerCase("TITLE")).isEqualTo("title"),
                    () -> assertThat(GuestText.upperCase("ß")).isEqualTo("SS"),
                    () -> assertThat(GuestText.upperCase("ΐ")).hasSize(3));
        } finally {
            Locale.setDefault(previous);
        }
    }

    @Test
    @DisplayName("case mapping rejects null text by parameter name")
    void caseMappingRejectsNull() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> GuestText.lowerCase(null))
                        .withMessage("text"),
                () -> assertThatNullPointerException().isThrownBy(() -> GuestText.upperCase(null))
                        .withMessage("text"));
    }

    @Test
    @DisplayName("repeat constructs the literal result and charges its UTF-16 length")
    void repeatsAndChargesUtf16Length() {
        final ExecutionContext context = ExecutionContext.builder().limits(ExecutionLimits.UNLIMITED).build();

        final String result = GuestText.repeat("ab", 3L, context);

        assertAll(
                () -> assertThat(result).isEqualTo("ababab"),
                () -> assertThat(context.allocationUnitsUsed()).isEqualTo(6L));
    }

    @Test
    @DisplayName("repeat rethrows a poisoned context abort without charging allocation")
    void repeatObservesPoisonedContextBeforeAllocation() {
        final ExecutionLimits limits = ExecutionLimits.DEFAULTS.withMaxOutputChars(0L);
        final ExecutionContext context = ExecutionContext.builder().limits(limits).build();
        final OutputLimitExceeded abort = catchThrowableOfType(OutputLimitExceeded.class, () -> context.output(1L));

        final EvaluationAbort repeated = catchThrowableOfType(
                EvaluationAbort.class, () -> GuestText.repeat("ab", 1L, context));

        assertAll(
                () -> assertThat(repeated).isSameAs(abort),
                () -> assertThat(context.allocationUnitsUsed()).isZero());
    }

    @Test
    @DisplayName("repeat returns empty text and charges zero for either empty factor")
    void repeatsEmptyFactorsWithoutCharge() {
        final ExecutionContext emptyText = ExecutionContext.builder().limits(ExecutionLimits.UNLIMITED).build();
        final ExecutionContext zeroCount = ExecutionContext.builder().limits(ExecutionLimits.UNLIMITED).build();

        final String fromEmptyText = GuestText.repeat("", Long.MAX_VALUE, emptyText);
        final String fromZeroCount = GuestText.repeat("ab", 0L, zeroCount);

        assertAll(
                () -> assertThat(fromEmptyText).isEmpty(),
                () -> assertThat(emptyText.allocationUnitsUsed()).isZero(),
                () -> assertThat(fromZeroCount).isEmpty(),
                () -> assertThat(zeroCount.allocationUnitsUsed()).isZero());
    }

    @Test
    @DisplayName("repeat rejects a negative count before charging")
    void rejectsNegativeCountBeforeCharging() {
        final ExecutionContext context = ExecutionContext.builder().limits(ExecutionLimits.UNLIMITED).build();

        assertThatIllegalArgumentException().isThrownBy(() -> GuestText.repeat("ab", -1L, context))
                .withMessage("count must not be negative: -1");
        assertThat(context.allocationUnitsUsed()).isZero();
    }

    @Test
    @DisplayName("repeat rejects null arguments by parameter name")
    void rejectsNullArguments() {
        final ExecutionContext context = ExecutionContext.builder().build();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> GuestText.repeat(null, 1L, context))
                        .withMessage("text"),
                () -> assertThatNullPointerException().isThrownBy(() -> GuestText.repeat("x", 1L, null))
                        .withMessage("context"));
    }

    @Test
    @DisplayName("the allocation limit rejects a huge repeat before allocating any text")
    void allocationLimitRejectsBeforeAllocation() {
        final ExecutionContext context = ExecutionContext.builder().limits(ExecutionLimits.DEFAULTS).build();

        assertThatThrownBy(() -> GuestText.repeat("a", 2_147_483_648L, context))
                .isInstanceOf(AllocationLimitExceeded.class);
        assertThat(context.allocationUnitsUsed()).isZero();
    }

    @Test
    @DisplayName("the deterministic length limit is checked after the accepted charge")
    void deterministicLimitRetainsAcceptedCharge() {
        final ExecutionContext context = ExecutionContext.builder().limits(ExecutionLimits.UNLIMITED).build();

        assertThatThrownBy(() -> GuestText.repeat("ab", 536_870_910L, context))
                .isInstanceOf(ArithmeticException.class)
                .hasMessage("repeated text length exceeds 1073741819 characters");
        assertThat(context.allocationUnitsUsed()).isEqualTo(1_073_741_820L);
    }

    @Test
    @DisplayName("repeat saturates an overflowing charge before rejecting the deterministic length")
    void saturatesOverflowingCharge() {
        final ExecutionContext context = ExecutionContext.builder().limits(ExecutionLimits.UNLIMITED).build();

        assertThatThrownBy(() -> GuestText.repeat("xx", Long.MAX_VALUE, context))
                .isInstanceOf(ArithmeticException.class)
                .hasMessage("repeated text length exceeds 1073741819 characters");
        assertThat(context.allocationUnitsUsed()).isEqualTo(Long.MAX_VALUE);
    }
}
