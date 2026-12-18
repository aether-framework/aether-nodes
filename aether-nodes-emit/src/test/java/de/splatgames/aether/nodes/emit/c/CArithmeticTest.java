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

package de.splatgames.aether.nodes.emit.c;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the exact defined-behaviour C arithmetic forms.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CArithmeticTest {

    /**
     * Shared variable atom for a left operand.
     */
    private static final CAtom A = CAtom.variable("a");

    /**
     * Shared variable atom for a right operand.
     */
    private static final CAtom B = CAtom.variable("b");

    /**
     * Shared variable atom for a shift count.
     */
    private static final CAtom C = CAtom.variable("c");

    @Test
    @DisplayName("wrapping arithmetic computes in a width-safe unsigned type")
    void emitsWrappingArithmetic() {
        assertAll(
                () -> assertThat(CArithmetic.wrappingAdd(CIntType.INT32, A, B))
                        .isEqualTo("((int32_t)((uint32_t)(a) + (uint32_t)(b)))"),
                () -> assertThat(CArithmetic.wrappingSubtract(CIntType.INT8, A, B))
                        .isEqualTo("((int8_t)((uint32_t)(a) - (uint32_t)(b)))"),
                () -> assertThat(CArithmetic.wrappingMultiply(CIntType.UINT16, A, B))
                        .isEqualTo("((uint16_t)((uint32_t)(a) * (uint32_t)(b)))"),
                () -> assertThat(CArithmetic.wrappingNegate(CIntType.INT64, A))
                        .isEqualTo("((int64_t)((uint64_t)0 - (uint64_t)(a)))"),
                () -> assertThat(CArithmetic.wrappingAdd(
                                CIntType.INT64, CAtom.literal(CIntType.INT64, -5), B))
                        .isEqualTo("((int64_t)((uint64_t)((-INT64_C(5))) + (uint64_t)(b)))"));
    }

    @Test
    @DisplayName("shift forms mask counts and preserve narrow N-bit patterns")
    void emitsShifts() {
        assertAll(
                () -> assertThat(CArithmetic.shiftLeft(CIntType.INT32, A, C))
                        .isEqualTo("((int32_t)((uint32_t)(a) << ((uint32_t)(c) & 31u)))"),
                () -> assertThat(CArithmetic.shiftRightLogical(CIntType.INT8, A, C))
                        .isEqualTo("((int8_t)((uint8_t)(a) >> ((uint32_t)(c) & 7u)))"),
                () -> assertThat(CArithmetic.shiftRightArithmetic(CIntType.INT32, A, C))
                        .isEqualTo("((int32_t)an_sar_i32((int32_t)(a), (uint32_t)(c) & 31u))"),
                () -> assertThat(CArithmetic.shiftRightArithmetic(CIntType.UINT8, A, C))
                        .isEqualTo("((uint8_t)an_sar_i32((int32_t)(int8_t)(a), (uint32_t)(c) & 7u))"),
                () -> assertThat(CArithmetic.shiftRightArithmetic(CIntType.UINT64, A, C))
                        .isEqualTo("((uint64_t)an_sar_i64((int64_t)(a), (uint32_t)(c) & 63u))"));
    }

    @Test
    @DisplayName("division and checked operations select the typed prelude helpers")
    void emitsPreludeCalls() {
        assertAll(
                () -> assertThat(CArithmetic.divide(CIntType.INT32, A, B))
                        .isEqualTo("an_div_i32((int32_t)(a), (int32_t)(b))"),
                () -> assertThat(CArithmetic.remainder(CIntType.UINT16, A, B))
                        .isEqualTo("an_rem_u16((uint16_t)(a), (uint16_t)(b))"),
                () -> assertThat(CArithmetic.checkedDivide(CIntType.INT8, A, B))
                        .isEqualTo("an_div_checked_i8((int8_t)(a), (int8_t)(b))"),
                () -> assertThat(CArithmetic.checkedAdd(CIntType.UINT64, A, B))
                        .isEqualTo("an_add_checked_u64((uint64_t)(a), (uint64_t)(b))"),
                () -> assertThat(CArithmetic.checkedSubtract(CIntType.INT64, A, B))
                        .isEqualTo("an_sub_checked_i64((int64_t)(a), (int64_t)(b))"),
                () -> assertThat(CArithmetic.checkedMultiply(CIntType.UINT16, A, B))
                        .isEqualTo("an_mul_checked_u16((uint16_t)(a), (uint16_t)(b))"));
    }

    @Test
    @DisplayName("bit casts require distinct variables and emit one compound statement")
    void emitsBitCast() {
        assertThat(CArithmetic.bitCast(A, B)).isEqualTo(
                "{ _Static_assert(sizeof (a) == sizeof (b), "
                        + "\"an: bit cast between types of different sizes\"); "
                        + "memcpy(&a, &b, sizeof (a)); }");
    }

    @Test
    @DisplayName("bit casts reject literal and overlapping atoms")
    void rejectsInvalidBitCasts() {
        final CAtom literal = CAtom.literal(CIntType.INT32, 1);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CArithmetic.bitCast(literal, A))
                        .withMessage("bit cast needs variable atoms"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CArithmetic.bitCast(A, literal))
                        .withMessage("bit cast needs variable atoms"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CArithmetic.bitCast(A, CAtom.variable("a")))
                        .withMessage("bit cast needs distinct variable atoms"));
    }

    @Test
    @DisplayName("all reference argument positions reject null")
    void rejectsNulls() {
        assertAll(
                () -> rejectsNull(() -> CArithmetic.wrappingAdd(null, A, B), "type"),
                () -> rejectsNull(() -> CArithmetic.wrappingAdd(CIntType.INT8, null, B), "left"),
                () -> rejectsNull(() -> CArithmetic.wrappingAdd(CIntType.INT8, A, null), "right"),
                () -> rejectsNull(() -> CArithmetic.wrappingSubtract(null, A, B), "type"),
                () -> rejectsNull(() -> CArithmetic.wrappingSubtract(CIntType.INT8, null, B), "left"),
                () -> rejectsNull(() -> CArithmetic.wrappingSubtract(CIntType.INT8, A, null), "right"),
                () -> rejectsNull(() -> CArithmetic.wrappingMultiply(null, A, B), "type"),
                () -> rejectsNull(() -> CArithmetic.wrappingMultiply(CIntType.INT8, null, B), "left"),
                () -> rejectsNull(() -> CArithmetic.wrappingMultiply(CIntType.INT8, A, null), "right"),
                () -> rejectsNull(() -> CArithmetic.wrappingNegate(null, A), "type"),
                () -> rejectsNull(() -> CArithmetic.wrappingNegate(CIntType.INT8, null), "operand"),
                () -> rejectsNull(() -> CArithmetic.shiftLeft(null, A, C), "type"),
                () -> rejectsNull(() -> CArithmetic.shiftLeft(CIntType.INT8, null, C), "value"),
                () -> rejectsNull(() -> CArithmetic.shiftLeft(CIntType.INT8, A, null), "count"),
                () -> rejectsNull(() -> CArithmetic.shiftRightLogical(null, A, C), "type"),
                () -> rejectsNull(() -> CArithmetic.shiftRightLogical(CIntType.INT8, null, C), "value"),
                () -> rejectsNull(() -> CArithmetic.shiftRightLogical(CIntType.INT8, A, null), "count"),
                () -> rejectsNull(() -> CArithmetic.shiftRightArithmetic(null, A, C), "type"),
                () -> rejectsNull(() -> CArithmetic.shiftRightArithmetic(CIntType.INT8, null, C), "value"),
                () -> rejectsNull(() -> CArithmetic.shiftRightArithmetic(CIntType.INT8, A, null), "count"),
                () -> rejectsNull(() -> CArithmetic.divide(null, A, B), "type"),
                () -> rejectsNull(() -> CArithmetic.divide(CIntType.INT8, null, B), "dividend"),
                () -> rejectsNull(() -> CArithmetic.divide(CIntType.INT8, A, null), "divisor"),
                () -> rejectsNull(() -> CArithmetic.remainder(null, A, B), "type"),
                () -> rejectsNull(() -> CArithmetic.remainder(CIntType.INT8, null, B), "dividend"),
                () -> rejectsNull(() -> CArithmetic.remainder(CIntType.INT8, A, null), "divisor"),
                () -> rejectsNull(() -> CArithmetic.checkedDivide(null, A, B), "type"),
                () -> rejectsNull(() -> CArithmetic.checkedDivide(CIntType.INT8, null, B), "dividend"),
                () -> rejectsNull(() -> CArithmetic.checkedDivide(CIntType.INT8, A, null), "divisor"),
                () -> rejectsNull(() -> CArithmetic.checkedAdd(null, A, B), "type"),
                () -> rejectsNull(() -> CArithmetic.checkedAdd(CIntType.INT8, null, B), "left"),
                () -> rejectsNull(() -> CArithmetic.checkedAdd(CIntType.INT8, A, null), "right"),
                () -> rejectsNull(() -> CArithmetic.checkedSubtract(null, A, B), "type"),
                () -> rejectsNull(() -> CArithmetic.checkedSubtract(CIntType.INT8, null, B), "left"),
                () -> rejectsNull(() -> CArithmetic.checkedSubtract(CIntType.INT8, A, null), "right"),
                () -> rejectsNull(() -> CArithmetic.checkedMultiply(null, A, B), "type"),
                () -> rejectsNull(() -> CArithmetic.checkedMultiply(CIntType.INT8, null, B), "left"),
                () -> rejectsNull(() -> CArithmetic.checkedMultiply(CIntType.INT8, A, null), "right"),
                () -> rejectsNull(() -> CArithmetic.bitCast(null, B), "destination"),
                () -> rejectsNull(() -> CArithmetic.bitCast(A, null), "source"));
    }

    /**
     * Asserts one null-rejection path while keeping the contract matrix readable.
     *
     * @param call the operation expected to reject null
     * @param parameter the expected parameter name
     */
    private static void rejectsNull(@NotNull final Runnable call, @NotNull final String parameter) {
        assertThatNullPointerException().isThrownBy(call::run).withMessage(parameter);
    }
}
