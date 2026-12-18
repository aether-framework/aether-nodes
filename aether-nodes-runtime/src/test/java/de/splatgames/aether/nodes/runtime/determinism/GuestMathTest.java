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

import de.splatgames.aether.nodes.runtime.capability.GuestRandom;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies reproducible floating-point delegates and every integer overflow policy.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GuestMathTest {

    /**
     * Signed-long lower bound as an exact integer.
     */
    @NotNull
    private static final BigInteger LONG_MIN = BigInteger.valueOf(Long.MIN_VALUE);

    /**
     * Signed-long upper bound as an exact integer.
     */
    @NotNull
    private static final BigInteger LONG_MAX = BigInteger.valueOf(Long.MAX_VALUE);

    /**
     * Signed-int lower bound as an exact integer.
     */
    @NotNull
    private static final BigInteger INT_MIN = BigInteger.valueOf(Integer.MIN_VALUE);

    /**
     * Signed-int upper bound as an exact integer.
     */
    @NotNull
    private static final BigInteger INT_MAX = BigInteger.valueOf(Integer.MAX_VALUE);

    @Test
    @DisplayName("floating-point operations delegate bit for bit to StrictMath")
    void delegatesFloatingPointOperationsToStrictMath() {
        assertAll(
                () -> assertBitsEqual(StrictMath.sin(0.5), GuestMath.sin(0.5)),
                () -> assertBitsEqual(StrictMath.cos(0.5), GuestMath.cos(0.5)),
                () -> assertBitsEqual(StrictMath.tan(0.5), GuestMath.tan(0.5)),
                () -> assertBitsEqual(StrictMath.asin(0.5), GuestMath.asin(0.5)),
                () -> assertBitsEqual(StrictMath.acos(0.5), GuestMath.acos(0.5)),
                () -> assertBitsEqual(StrictMath.atan(0.5), GuestMath.atan(0.5)),
                () -> assertBitsEqual(StrictMath.atan2(-0.0, -1.0), GuestMath.atan2(-0.0, -1.0)),
                () -> assertBitsEqual(StrictMath.exp(0.5), GuestMath.exp(0.5)),
                () -> assertBitsEqual(StrictMath.log(0.5), GuestMath.log(0.5)),
                () -> assertBitsEqual(StrictMath.log10(0.5), GuestMath.log10(0.5)),
                () -> assertBitsEqual(StrictMath.pow(0.5, -3.0), GuestMath.pow(0.5, -3.0)),
                () -> assertBitsEqual(StrictMath.sqrt(0.5), GuestMath.sqrt(0.5)),
                () -> assertBitsEqual(StrictMath.cbrt(-0.5), GuestMath.cbrt(-0.5)),
                () -> assertBitsEqual(StrictMath.hypot(3.0, 4.0), GuestMath.hypot(3.0, 4.0)),
                () -> assertBitsEqual(StrictMath.floor(-0.5), GuestMath.floor(-0.5)),
                () -> assertBitsEqual(StrictMath.ceil(-0.5), GuestMath.ceil(-0.5)),
                () -> assertBitsEqual(StrictMath.rint(2.5), GuestMath.rint(2.5)));
    }

    @Test
    @DisplayName("sine matches StrictMath for finite extremes, signed zero and NaN")
    void sineMatchesStrictMathForSpecialInputs() {
        assertAll(
                () -> assertBitsEqual(StrictMath.sin(1.0E300), GuestMath.sin(1.0E300)),
                () -> assertBitsEqual(StrictMath.sin(-0.0), GuestMath.sin(-0.0)),
                () -> assertBitsEqual(StrictMath.sin(Double.NaN), GuestMath.sin(Double.NaN)),
                () -> assertBitsEqual(StrictMath.sin(0.5), GuestMath.sin(0.5)),
                () -> assertThat(StrictMath.sin(0.5)).isEqualTo(0.479425538604203));
    }

    @Test
    @DisplayName("addition, subtraction and multiplication obey each overflow policy")
    void appliesPoliciesToBasicArithmetic() {
        assertAll(
                () -> assertThat(GuestMath.add(Long.MAX_VALUE, 1L, OverflowPolicy.WRAP))
                        .isEqualTo(Long.MIN_VALUE),
                () -> assertThatThrownBy(() -> GuestMath.add(Long.MAX_VALUE, 1L, OverflowPolicy.TRAP))
                        .isInstanceOf(ArithmeticException.class).hasMessage("integer overflow"),
                () -> assertThat(GuestMath.add(Long.MAX_VALUE, 1L, OverflowPolicy.SATURATE))
                        .isEqualTo(Long.MAX_VALUE),
                () -> assertThat(GuestMath.add(Long.MIN_VALUE, -1L, OverflowPolicy.SATURATE))
                        .isEqualTo(Long.MIN_VALUE),
                () -> assertThat(GuestMath.subtract(Long.MIN_VALUE, 1L, OverflowPolicy.SATURATE))
                        .isEqualTo(Long.MIN_VALUE),
                () -> assertThat(GuestMath.subtract(Long.MAX_VALUE, -1L, OverflowPolicy.SATURATE))
                        .isEqualTo(Long.MAX_VALUE),
                () -> assertThat(GuestMath.multiply(Long.MIN_VALUE, -1L, OverflowPolicy.SATURATE))
                        .isEqualTo(Long.MAX_VALUE),
                () -> assertThat(GuestMath.multiply(Long.MIN_VALUE, 2L, OverflowPolicy.SATURATE))
                        .isEqualTo(Long.MIN_VALUE),
                () -> assertThat(GuestMath.multiply(-3_037_000_500L, 3_037_000_500L,
                        OverflowPolicy.SATURATE)).isEqualTo(Long.MIN_VALUE),
                () -> assertThat(GuestMath.multiply(0L, Long.MIN_VALUE, OverflowPolicy.TRAP)).isZero());
    }

    @Test
    @DisplayName("negation and absolute value handle the minimum value under each policy")
    void appliesPoliciesToUnaryArithmetic() {
        assertAll(
                () -> assertThat(GuestMath.negate(Long.MIN_VALUE, OverflowPolicy.WRAP))
                        .isEqualTo(Long.MIN_VALUE),
                () -> assertThatThrownBy(() -> GuestMath.negate(Long.MIN_VALUE, OverflowPolicy.TRAP))
                        .isInstanceOf(ArithmeticException.class).hasMessage("integer overflow"),
                () -> assertThat(GuestMath.negate(Long.MIN_VALUE, OverflowPolicy.SATURATE))
                        .isEqualTo(Long.MAX_VALUE),
                () -> assertThat(GuestMath.abs(Long.MIN_VALUE, OverflowPolicy.WRAP)).isEqualTo(Long.MIN_VALUE),
                () -> assertThatThrownBy(() -> GuestMath.abs(Long.MIN_VALUE, OverflowPolicy.TRAP))
                        .isInstanceOf(ArithmeticException.class).hasMessage("integer overflow"),
                () -> assertThat(GuestMath.abs(Long.MIN_VALUE, OverflowPolicy.SATURATE))
                        .isEqualTo(Long.MAX_VALUE));
    }

    @Test
    @DisplayName("division handles zero before overflow and obeys each policy")
    void appliesPoliciesToDivision() {
        assertAll(
                () -> assertThat(GuestMath.divide(Long.MIN_VALUE, -1L, OverflowPolicy.WRAP))
                        .isEqualTo(Long.MIN_VALUE),
                () -> assertThatThrownBy(() -> GuestMath.divide(Long.MIN_VALUE, -1L, OverflowPolicy.TRAP))
                        .isInstanceOf(ArithmeticException.class).hasMessage("integer overflow"),
                () -> assertThat(GuestMath.divide(Long.MIN_VALUE, -1L, OverflowPolicy.SATURATE))
                        .isEqualTo(Long.MAX_VALUE),
                () -> assertThatThrownBy(() -> GuestMath.divide(1L, 0L, OverflowPolicy.WRAP))
                        .isInstanceOf(ArithmeticException.class).hasMessage("division by zero"),
                () -> assertThatThrownBy(() -> GuestMath.floorDiv(1L, 0L, OverflowPolicy.SATURATE))
                        .isInstanceOf(ArithmeticException.class).hasMessage("division by zero"),
                () -> assertThat(GuestMath.floorDiv(-7L, 2L, OverflowPolicy.WRAP)).isEqualTo(-4L),
                () -> assertThatThrownBy(() -> GuestMath.floorDiv(Long.MIN_VALUE, -1L, OverflowPolicy.TRAP))
                        .isInstanceOf(ArithmeticException.class).hasMessage("integer overflow"));
    }

    @Test
    @DisplayName("a null policy is rejected before a division-by-zero error")
    void rejectsNullPolicyFirst() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> GuestMath.add(1L, 2L, null))
                        .withMessage("policy"),
                () -> assertThatNullPointerException().isThrownBy(() -> GuestMath.subtract(1L, 2L, null))
                        .withMessage("policy"),
                () -> assertThatNullPointerException().isThrownBy(() -> GuestMath.multiply(1L, 2L, null))
                        .withMessage("policy"),
                () -> assertThatNullPointerException().isThrownBy(() -> GuestMath.negate(1L, null))
                        .withMessage("policy"),
                () -> assertThatNullPointerException().isThrownBy(() -> GuestMath.abs(1L, null))
                        .withMessage("policy"),
                () -> assertThatNullPointerException().isThrownBy(() -> GuestMath.divide(5L, 0L, null))
                        .withMessage("policy"),
                () -> assertThatNullPointerException().isThrownBy(() -> GuestMath.floorDiv(5L, 0L, null))
                        .withMessage("policy"),
                () -> assertThatNullPointerException().isThrownBy(() -> GuestMath.narrowToInt(1L, null))
                        .withMessage("policy"));
    }

    @Test
    @DisplayName("remainder and floor modulus use their distinct signed semantics")
    void computesRemainders() {
        assertAll(
                () -> assertThat(GuestMath.remainder(-7L, 2L)).isEqualTo(-1L),
                () -> assertThat(GuestMath.floorMod(-7L, 2L)).isEqualTo(1L),
                () -> assertThat(GuestMath.remainder(Long.MIN_VALUE, -1L)).isZero(),
                () -> assertThat(GuestMath.floorMod(Long.MIN_VALUE, -1L)).isZero(),
                () -> assertThatThrownBy(() -> GuestMath.remainder(1L, 0L))
                        .isInstanceOf(ArithmeticException.class).hasMessage("division by zero"),
                () -> assertThatThrownBy(() -> GuestMath.floorMod(1L, 0L))
                        .isInstanceOf(ArithmeticException.class).hasMessage("division by zero"));
    }

    @Test
    @DisplayName("narrowing obeys each policy at both 32-bit boundaries")
    void narrowsToInt() {
        assertAll(
                () -> assertThat(GuestMath.narrowToInt(2_147_483_648L, OverflowPolicy.WRAP))
                        .isEqualTo(Integer.MIN_VALUE),
                () -> assertThatThrownBy(() -> GuestMath.narrowToInt(2_147_483_648L, OverflowPolicy.TRAP))
                        .isInstanceOf(ArithmeticException.class).hasMessage("integer overflow"),
                () -> assertThat(GuestMath.narrowToInt(2_147_483_648L, OverflowPolicy.SATURATE))
                        .isEqualTo(Integer.MAX_VALUE),
                () -> assertThat(GuestMath.narrowToInt(-2_147_483_649L, OverflowPolicy.SATURATE))
                        .isEqualTo(Integer.MIN_VALUE));
    }

    @Test
    @DisplayName("shift distances are masked to their low six bits including negative distances")
    void masksShiftDistances() {
        assertAll(
                () -> assertThat(GuestMath.shiftLeft(5L, 65L)).isEqualTo(10L),
                () -> assertThat(GuestMath.shiftLeft(1L, 64L)).isEqualTo(1L),
                () -> assertThat(GuestMath.shiftLeft(1L, -1L)).isEqualTo(Long.MIN_VALUE),
                () -> assertThat(GuestMath.shiftRight(-8L, 1L)).isEqualTo(-4L),
                () -> assertThat(GuestMath.unsignedShiftRight(-1L, 60L)).isEqualTo(15L));
    }

    @Test
    @DisplayName("random integer operations match an exact BigInteger reference")
    void randomOperationsMatchExactReference() {
        final long[] edges = {Long.MIN_VALUE, Long.MIN_VALUE + 1L, -1L, 0L, 1L, Long.MAX_VALUE - 1L,
                Long.MAX_VALUE};
        final GuestRandom random = GuestRandom.seeded(0x5EED_C0DEL);
        for (int index = 0; index < 100_000; index++) {
            final long left = index < edges.length ? edges[index] : random.nextLong();
            final long right = index < edges.length ? edges[edges.length - index - 1] : random.nextLong();
            for (final OverflowPolicy policy : OverflowPolicy.values()) {
                verifyBinary(BinaryOperation.ADD, left, right, policy);
                verifyBinary(BinaryOperation.SUBTRACT, left, right, policy);
                verifyBinary(BinaryOperation.MULTIPLY, left, right, policy);
                if (right != 0L) {
                    verifyBinary(BinaryOperation.DIVIDE, left, right, policy);
                    verifyBinary(BinaryOperation.FLOOR_DIVIDE, left, right, policy);
                }
                verifyUnary(UnaryOperation.NEGATE, left, policy);
                verifyUnary(UnaryOperation.ABS, left, policy);
                verifyNarrow(left, policy);
            }
        }
    }

    /**
     * Compares two floating-point results by their raw representation.
     *
     * @param expected the reference result
     * @param actual the guest operation result
     */
    private static void assertBitsEqual(final double expected, final double actual) {
        assertThat(Double.doubleToRawLongBits(actual)).isEqualTo(Double.doubleToRawLongBits(expected));
    }

    /**
     * Verifies one binary operation against an exact integer reference and policy projection.
     *
     * @param operation the operation to exercise
     * @param left the left operand
     * @param right the right operand
     * @param policy the policy to exercise
     */
    private static void verifyBinary(@NotNull final BinaryOperation operation, final long left, final long right,
                                     @NotNull final OverflowPolicy policy) {
        final BigInteger exact = operation.exact(left, right);
        final boolean overflow = outside(exact, LONG_MIN, LONG_MAX);
        try {
            final long actual = operation.apply(left, right, policy);
            if (overflow && policy == OverflowPolicy.TRAP) {
                throw new AssertionError(operation + " did not trap for " + left + ", " + right);
            }
            final long expected = projectLong(exact, policy);
            if (actual != expected) {
                throw new AssertionError(operation + " for " + left + ", " + right + " under " + policy
                        + ": expected " + expected + " but was " + actual);
            }
        } catch (final ArithmeticException exception) {
            if (!overflow || policy != OverflowPolicy.TRAP || !"integer overflow".equals(exception.getMessage())) {
                throw new AssertionError(operation + " threw unexpectedly for " + left + ", " + right
                        + " under " + policy, exception);
            }
        }
    }

    /**
     * Verifies one unary operation against an exact integer reference and policy projection.
     *
     * @param operation the operation to exercise
     * @param value the operand
     * @param policy the policy to exercise
     */
    private static void verifyUnary(@NotNull final UnaryOperation operation, final long value,
                                    @NotNull final OverflowPolicy policy) {
        final BigInteger exact = operation.exact(value);
        final boolean overflow = outside(exact, LONG_MIN, LONG_MAX);
        try {
            final long actual = operation.apply(value, policy);
            if (overflow && policy == OverflowPolicy.TRAP) {
                throw new AssertionError(operation + " did not trap for " + value);
            }
            final long expected = projectLong(exact, policy);
            if (actual != expected) {
                throw new AssertionError(operation + " for " + value + " under " + policy
                        + ": expected " + expected + " but was " + actual);
            }
        } catch (final ArithmeticException exception) {
            if (!overflow || policy != OverflowPolicy.TRAP || !"integer overflow".equals(exception.getMessage())) {
                throw new AssertionError(operation + " threw unexpectedly for " + value + " under " + policy,
                        exception);
            }
        }
    }

    /**
     * Verifies narrowing against an exact signed-32-bit policy projection.
     *
     * @param value the value to narrow
     * @param policy the policy to exercise
     */
    private static void verifyNarrow(final long value, @NotNull final OverflowPolicy policy) {
        final BigInteger exact = BigInteger.valueOf(value);
        final boolean overflow = outside(exact, INT_MIN, INT_MAX);
        try {
            final int actual = GuestMath.narrowToInt(value, policy);
            if (overflow && policy == OverflowPolicy.TRAP) {
                throw new AssertionError("narrow did not trap for " + value);
            }
            final int expected = projectInt(exact, policy);
            if (actual != expected) {
                throw new AssertionError("narrow for " + value + " under " + policy
                        + ": expected " + expected + " but was " + actual);
            }
        } catch (final ArithmeticException exception) {
            if (!overflow || policy != OverflowPolicy.TRAP || !"integer overflow".equals(exception.getMessage())) {
                throw new AssertionError("narrow threw unexpectedly for " + value + " under " + policy, exception);
            }
        }
    }

    /**
     * Projects an exact integer into the signed-long range under a non-trapping or in-range policy.
     *
     * @param exact the exact result
     * @param policy the projection policy
     * @return the projected signed-long value
     */
    private static long projectLong(@NotNull final BigInteger exact, @NotNull final OverflowPolicy policy) {
        if (policy == OverflowPolicy.SATURATE) {
            if (exact.compareTo(LONG_MIN) < 0) {
                return Long.MIN_VALUE;
            }
            if (exact.compareTo(LONG_MAX) > 0) {
                return Long.MAX_VALUE;
            }
        }
        return exact.longValue();
    }

    /**
     * Projects an exact integer into the signed-int range under a non-trapping or in-range policy.
     *
     * @param exact the exact result
     * @param policy the projection policy
     * @return the projected signed-int value
     */
    private static int projectInt(@NotNull final BigInteger exact, @NotNull final OverflowPolicy policy) {
        if (policy == OverflowPolicy.SATURATE) {
            if (exact.compareTo(INT_MIN) < 0) {
                return Integer.MIN_VALUE;
            }
            if (exact.compareTo(INT_MAX) > 0) {
                return Integer.MAX_VALUE;
            }
        }
        return exact.intValue();
    }

    /**
     * Reports whether an exact integer lies outside an inclusive range.
     *
     * @param value the value to inspect
     * @param minimum the inclusive lower bound
     * @param maximum the inclusive upper bound
     * @return {@code true} when the value lies outside the range
     */
    private static boolean outside(@NotNull final BigInteger value, @NotNull final BigInteger minimum,
                                   @NotNull final BigInteger maximum) {
        return value.compareTo(minimum) < 0 || value.compareTo(maximum) > 0;
    }

    /**
     * Binary operations covered by the exact differential oracle.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum BinaryOperation {

        /**
         * Signed addition.
         */
        ADD {
            /* Inherits the enum operation contract. */
            @NotNull
            @Override
            BigInteger exact(final long left, final long right) {
                return BigInteger.valueOf(left).add(BigInteger.valueOf(right));
            }

            /* Inherits the enum operation contract. */
            @Override
            long apply(final long left, final long right, @NotNull final OverflowPolicy policy) {
                return GuestMath.add(left, right, policy);
            }
        },

        /**
         * Signed subtraction.
         */
        SUBTRACT {
            /* Inherits the enum operation contract. */
            @NotNull
            @Override
            BigInteger exact(final long left, final long right) {
                return BigInteger.valueOf(left).subtract(BigInteger.valueOf(right));
            }

            /* Inherits the enum operation contract. */
            @Override
            long apply(final long left, final long right, @NotNull final OverflowPolicy policy) {
                return GuestMath.subtract(left, right, policy);
            }
        },

        /**
         * Signed multiplication.
         */
        MULTIPLY {
            /* Inherits the enum operation contract. */
            @NotNull
            @Override
            BigInteger exact(final long left, final long right) {
                return BigInteger.valueOf(left).multiply(BigInteger.valueOf(right));
            }

            /* Inherits the enum operation contract. */
            @Override
            long apply(final long left, final long right, @NotNull final OverflowPolicy policy) {
                return GuestMath.multiply(left, right, policy);
            }
        },

        /**
         * Signed truncating division.
         */
        DIVIDE {
            /* Inherits the enum operation contract. */
            @NotNull
            @Override
            BigInteger exact(final long left, final long right) {
                return BigInteger.valueOf(left).divide(BigInteger.valueOf(right));
            }

            /* Inherits the enum operation contract. */
            @Override
            long apply(final long left, final long right, @NotNull final OverflowPolicy policy) {
                return GuestMath.divide(left, right, policy);
            }
        },

        /**
         * Signed floor division.
         */
        FLOOR_DIVIDE {
            /* Inherits the enum operation contract. */
            @NotNull
            @Override
            BigInteger exact(final long left, final long right) {
                final BigInteger dividend = BigInteger.valueOf(left);
                final BigInteger divisor = BigInteger.valueOf(right);
                final BigInteger[] quotientAndRemainder = dividend.divideAndRemainder(divisor);
                if (quotientAndRemainder[1].signum() != 0 && dividend.signum() != divisor.signum()) {
                    return quotientAndRemainder[0].subtract(BigInteger.ONE);
                }
                return quotientAndRemainder[0];
            }

            /* Inherits the enum operation contract. */
            @Override
            long apply(final long left, final long right, @NotNull final OverflowPolicy policy) {
                return GuestMath.floorDiv(left, right, policy);
            }
        };

        /**
         * Computes the exact mathematical result.
         *
         * @param left the left operand
         * @param right the right operand
         * @return the exact result
         */
        @NotNull
        abstract BigInteger exact(final long left, final long right);

        /**
         * Applies the production operation.
         *
         * @param left the left operand
         * @param right the right operand
         * @param policy the policy to exercise
         * @return the production result
         */
        abstract long apply(final long left, final long right, @NotNull final OverflowPolicy policy);
    }

    /**
     * Unary operations covered by the exact differential oracle.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum UnaryOperation {

        /**
         * Signed negation.
         */
        NEGATE {
            /* Inherits the enum operation contract. */
            @NotNull
            @Override
            BigInteger exact(final long value) {
                return BigInteger.valueOf(value).negate();
            }

            /* Inherits the enum operation contract. */
            @Override
            long apply(final long value, @NotNull final OverflowPolicy policy) {
                return GuestMath.negate(value, policy);
            }
        },

        /**
         * Signed absolute value.
         */
        ABS {
            /* Inherits the enum operation contract. */
            @NotNull
            @Override
            BigInteger exact(final long value) {
                return BigInteger.valueOf(value).abs();
            }

            /* Inherits the enum operation contract. */
            @Override
            long apply(final long value, @NotNull final OverflowPolicy policy) {
                return GuestMath.abs(value, policy);
            }
        };

        /**
         * Computes the exact mathematical result.
         *
         * @param value the operand
         * @return the exact result
         */
        @NotNull
        abstract BigInteger exact(final long value);

        /**
         * Applies the production operation.
         *
         * @param value the operand
         * @param policy the policy to exercise
         * @return the production result
         */
        abstract long apply(final long value, @NotNull final OverflowPolicy policy);
    }
}
