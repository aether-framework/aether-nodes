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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Provides platform-independent floating-point functions and explicit signed-integer overflow semantics.
 *
 * <p>Transcendental operations delegate to {@link StrictMath}; corresponding {@link Math} operations can use platform
 * intrinsics whose last bits differ between runtimes. Integer operations either wrap, trap or saturate according to an
 * explicit {@link OverflowPolicy}. Division by zero is rejected independently of that policy.
 *
 * <h2>32-bit languages</h2>
 * A language with 32-bit integers computes addition, subtraction and multiplication in {@code long}, then calls
 * {@link #narrowToInt(long, OverflowPolicy)} with its selected policy. Division first applies the selected policy to
 * the {@code long} division and then narrows with the same policy.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=overflowPolicies :
 * final int wrapped = GuestMath.narrowToInt(
 *         GuestMath.add(Integer.MAX_VALUE, 1L, OverflowPolicy.WRAP), OverflowPolicy.WRAP);
 * final int saturated = GuestMath.narrowToInt(
 *         GuestMath.add(Integer.MAX_VALUE, 1L, OverflowPolicy.WRAP), OverflowPolicy.SATURATE);
 * try {
 *     GuestMath.narrowToInt(
 *             GuestMath.add(Integer.MAX_VALUE, 1L, OverflowPolicy.WRAP), OverflowPolicy.TRAP);
 *     return "unexpected";
 * } catch (final ArithmeticException exception) {
 *     return wrapped + " " + saturated + " " + exception.getMessage();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * The operations are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see OverflowPolicy
 * @see GuestText
 */
public final class GuestMath {

    /**
     * Prevents construction of the stateless operation container.
     */
    private GuestMath() {
        throw new AssertionError("no instances");
    }

    /**
     * Computes the sine using the reproducible {@link StrictMath} implementation.
     *
     * @param value the angle in radians
     * @return the sine, including the {@link StrictMath} handling of non-finite values and signed zero
     */
    @Contract(pure = true)
    public static double sin(final double value) {
        return StrictMath.sin(value);
    }

    /**
     * Computes the cosine using the reproducible {@link StrictMath} implementation.
     *
     * @param value the angle in radians
     * @return the cosine, including the {@link StrictMath} handling of non-finite values
     */
    @Contract(pure = true)
    public static double cos(final double value) {
        return StrictMath.cos(value);
    }

    /**
     * Computes the tangent using the reproducible {@link StrictMath} implementation.
     *
     * @param value the angle in radians
     * @return the tangent, including the {@link StrictMath} handling of non-finite values and signed zero
     */
    @Contract(pure = true)
    public static double tan(final double value) {
        return StrictMath.tan(value);
    }

    /**
     * Computes the arc sine using the reproducible {@link StrictMath} implementation.
     *
     * @param value the value whose arc sine is required
     * @return the arc sine in radians, or {@code NaN} when the value is outside the function domain
     */
    @Contract(pure = true)
    public static double asin(final double value) {
        return StrictMath.asin(value);
    }

    /**
     * Computes the arc cosine using the reproducible {@link StrictMath} implementation.
     *
     * @param value the value whose arc cosine is required
     * @return the arc cosine in radians, or {@code NaN} when the value is outside the function domain
     */
    @Contract(pure = true)
    public static double acos(final double value) {
        return StrictMath.acos(value);
    }

    /**
     * Computes the arc tangent using the reproducible {@link StrictMath} implementation.
     *
     * @param value the value whose arc tangent is required
     * @return the arc tangent in radians, preserving signed zero
     */
    @Contract(pure = true)
    public static double atan(final double value) {
        return StrictMath.atan(value);
    }

    /**
     * Computes the polar angle of a Cartesian point using the reproducible {@link StrictMath} implementation.
     *
     * @param y the ordinate
     * @param x the abscissa
     * @return the angle in radians, including the {@link StrictMath} handling of signed zero and non-finite values
     */
    @Contract(pure = true)
    public static double atan2(final double y, final double x) {
        return StrictMath.atan2(y, x);
    }

    /**
     * Computes Euler's number raised to a power using the reproducible {@link StrictMath} implementation.
     *
     * @param value the exponent
     * @return the exponential value
     */
    @Contract(pure = true)
    public static double exp(final double value) {
        return StrictMath.exp(value);
    }

    /**
     * Computes the natural logarithm using the reproducible {@link StrictMath} implementation.
     *
     * @param value the value whose logarithm is required
     * @return the natural logarithm, including the {@link StrictMath} domain handling
     */
    @Contract(pure = true)
    public static double log(final double value) {
        return StrictMath.log(value);
    }

    /**
     * Computes the base-10 logarithm using the reproducible {@link StrictMath} implementation.
     *
     * @param value the value whose logarithm is required
     * @return the base-10 logarithm, including the {@link StrictMath} domain handling
     */
    @Contract(pure = true)
    public static double log10(final double value) {
        return StrictMath.log10(value);
    }

    /**
     * Raises a base to an exponent using the reproducible {@link StrictMath} implementation.
     *
     * @param base the base
     * @param exponent the exponent
     * @return the power, including the {@link StrictMath} handling of exceptional floating-point values
     */
    @Contract(pure = true)
    public static double pow(final double base, final double exponent) {
        return StrictMath.pow(base, exponent);
    }

    /**
     * Computes the non-negative square root using the reproducible {@link StrictMath} implementation.
     *
     * @param value the radicand
     * @return the square root, or {@code NaN} for a negative finite radicand
     */
    @Contract(pure = true)
    public static double sqrt(final double value) {
        return StrictMath.sqrt(value);
    }

    /**
     * Computes the cube root using the reproducible {@link StrictMath} implementation.
     *
     * @param value the radicand
     * @return the cube root, preserving signed zero
     */
    @Contract(pure = true)
    public static double cbrt(final double value) {
        return StrictMath.cbrt(value);
    }

    /**
     * Computes {@code sqrt(x*x + y*y)} without avoidable intermediate overflow or underflow.
     *
     * @param x the first component
     * @param y the second component
     * @return the reproducible hypotenuse value
     */
    @Contract(pure = true)
    public static double hypot(final double x, final double y) {
        return StrictMath.hypot(x, y);
    }

    /**
     * Returns the greatest mathematical integer not greater than the value.
     *
     * @param value the floating-point value
     * @return the floor represented as a {@code double}
     */
    @Contract(pure = true)
    public static double floor(final double value) {
        return StrictMath.floor(value);
    }

    /**
     * Returns the least mathematical integer not less than the value.
     *
     * @param value the floating-point value
     * @return the ceiling represented as a {@code double}
     */
    @Contract(pure = true)
    public static double ceil(final double value) {
        return StrictMath.ceil(value);
    }

    /**
     * Returns the closest mathematical integer, choosing the even integer on a tie.
     *
     * @param value the floating-point value
     * @return the rounded value represented as a {@code double}
     */
    @Contract(pure = true)
    public static double rint(final double value) {
        return StrictMath.rint(value);
    }

    /**
     * Adds two signed 64-bit values under an explicit overflow policy.
     *
     * @param left the left operand
     * @param right the right operand
     * @param policy the overflow policy
     * @return the wrapped, exact or saturated sum
     * @throws NullPointerException if {@code policy} is {@code null}
     * @throws ArithmeticException if the exact sum is out of range under {@link OverflowPolicy#TRAP}
     */
    @Contract(pure = true)
    public static long add(final long left, final long right, @NotNull final OverflowPolicy policy) {
        Objects.requireNonNull(policy, "policy");
        final long result = left + right;
        final boolean overflow = ((left ^ result) & (right ^ result)) < 0L;
        return switch (policy) {
            case WRAP -> result;
            case TRAP -> {
                if (overflow) {
                    throw integerOverflow();
                }
                yield result;
            }
            case SATURATE -> overflow ? (left < 0L ? Long.MIN_VALUE : Long.MAX_VALUE) : result;
        };
    }

    /**
     * Subtracts two signed 64-bit values under an explicit overflow policy.
     *
     * @param left the left operand
     * @param right the right operand
     * @param policy the overflow policy
     * @return the wrapped, exact or saturated difference
     * @throws NullPointerException if {@code policy} is {@code null}
     * @throws ArithmeticException if the exact difference is out of range under {@link OverflowPolicy#TRAP}
     */
    @Contract(pure = true)
    public static long subtract(final long left, final long right, @NotNull final OverflowPolicy policy) {
        Objects.requireNonNull(policy, "policy");
        final long result = left - right;
        final boolean overflow = ((left ^ right) & (left ^ result)) < 0L;
        return switch (policy) {
            case WRAP -> result;
            case TRAP -> {
                if (overflow) {
                    throw integerOverflow();
                }
                yield result;
            }
            case SATURATE -> overflow ? (left < 0L ? Long.MIN_VALUE : Long.MAX_VALUE) : result;
        };
    }

    /**
     * Multiplies two signed 64-bit values under an explicit overflow policy.
     *
     * @param left the left operand
     * @param right the right operand
     * @param policy the overflow policy
     * @return the wrapped, exact or saturated product
     * @throws NullPointerException if {@code policy} is {@code null}
     * @throws ArithmeticException if the exact product is out of range under {@link OverflowPolicy#TRAP}
     */
    @Contract(pure = true)
    public static long multiply(final long left, final long right, @NotNull final OverflowPolicy policy) {
        Objects.requireNonNull(policy, "policy");
        final long result = left * right;
        final boolean overflow = multiplyOverflows(left, right, result);
        return switch (policy) {
            case WRAP -> result;
            case TRAP -> {
                if (overflow) {
                    throw integerOverflow();
                }
                yield result;
            }
            case SATURATE -> overflow ? ((left ^ right) >= 0L ? Long.MAX_VALUE : Long.MIN_VALUE) : result;
        };
    }

    /**
     * Negates a signed 64-bit value under an explicit overflow policy.
     *
     * @param value the operand
     * @param policy the overflow policy
     * @return the wrapped, exact or saturated negation
     * @throws NullPointerException if {@code policy} is {@code null}
     * @throws ArithmeticException if {@code value} is {@link Long#MIN_VALUE} under {@link OverflowPolicy#TRAP}
     */
    @Contract(pure = true)
    public static long negate(final long value, @NotNull final OverflowPolicy policy) {
        Objects.requireNonNull(policy, "policy");
        if (value != Long.MIN_VALUE) {
            return -value;
        }
        return switch (policy) {
            case WRAP -> Long.MIN_VALUE;
            case TRAP -> throw integerOverflow();
            case SATURATE -> Long.MAX_VALUE;
        };
    }

    /**
     * Computes an absolute signed 64-bit value under an explicit overflow policy.
     *
     * @param value the operand
     * @param policy the overflow policy
     * @return the wrapped, exact or saturated absolute value
     * @throws NullPointerException if {@code policy} is {@code null}
     * @throws ArithmeticException if {@code value} is {@link Long#MIN_VALUE} under {@link OverflowPolicy#TRAP}
     */
    @Contract(pure = true)
    public static long abs(final long value, @NotNull final OverflowPolicy policy) {
        Objects.requireNonNull(policy, "policy");
        if (value != Long.MIN_VALUE) {
            return Math.abs(value);
        }
        return switch (policy) {
            case WRAP -> Long.MIN_VALUE;
            case TRAP -> throw integerOverflow();
            case SATURATE -> Long.MAX_VALUE;
        };
    }

    /**
     * Divides two signed 64-bit values with truncation toward zero under an explicit overflow policy.
     *
     * @param left the dividend
     * @param right the divisor
     * @param policy the overflow policy
     * @return the wrapped, exact or saturated quotient
     * @throws NullPointerException if {@code policy} is {@code null}
     * @throws ArithmeticException if {@code right} is zero, or if the quotient is out of range under
     *         {@link OverflowPolicy#TRAP}
     */
    @Contract(pure = true)
    public static long divide(final long left, final long right, @NotNull final OverflowPolicy policy) {
        Objects.requireNonNull(policy, "policy");
        requireDivisor(right);
        if (left != Long.MIN_VALUE || right != -1L) {
            return left / right;
        }
        return switch (policy) {
            case WRAP -> Long.MIN_VALUE;
            case TRAP -> throw integerOverflow();
            case SATURATE -> Long.MAX_VALUE;
        };
    }

    /**
     * Divides two signed 64-bit values rounding toward negative infinity under an explicit overflow policy.
     *
     * @param left the dividend
     * @param right the divisor
     * @param policy the overflow policy
     * @return the wrapped, exact or saturated floor quotient
     * @throws NullPointerException if {@code policy} is {@code null}
     * @throws ArithmeticException if {@code right} is zero, or if the quotient is out of range under
     *         {@link OverflowPolicy#TRAP}
     */
    @Contract(pure = true)
    public static long floorDiv(final long left, final long right, @NotNull final OverflowPolicy policy) {
        Objects.requireNonNull(policy, "policy");
        requireDivisor(right);
        if (left != Long.MIN_VALUE || right != -1L) {
            return Math.floorDiv(left, right);
        }
        return switch (policy) {
            case WRAP -> Long.MIN_VALUE;
            case TRAP -> throw integerOverflow();
            case SATURATE -> Long.MAX_VALUE;
        };
    }

    /**
     * Narrows a signed 64-bit value to a signed 32-bit value under an explicit overflow policy.
     *
     * @param value the value to narrow
     * @param policy the overflow policy
     * @return the wrapped, exact or saturated 32-bit result
     * @throws NullPointerException if {@code policy} is {@code null}
     * @throws ArithmeticException if {@code value} is outside the 32-bit range under {@link OverflowPolicy#TRAP}
     */
    @Contract(pure = true)
    public static int narrowToInt(final long value, @NotNull final OverflowPolicy policy) {
        Objects.requireNonNull(policy, "policy");
        if (value >= Integer.MIN_VALUE && value <= Integer.MAX_VALUE) {
            return (int) value;
        }
        return switch (policy) {
            case WRAP -> (int) value;
            case TRAP -> throw integerOverflow();
            case SATURATE -> value < Integer.MIN_VALUE ? Integer.MIN_VALUE : Integer.MAX_VALUE;
        };
    }

    /**
     * Computes the signed remainder with truncating division semantics.
     *
     * @param left the dividend
     * @param right the divisor
     * @return {@code left % right}; {@link Long#MIN_VALUE} remainder {@code -1} is zero
     * @throws ArithmeticException if {@code right} is zero
     */
    @Contract(pure = true)
    public static long remainder(final long left, final long right) {
        requireDivisor(right);
        return left % right;
    }

    /**
     * Computes the modulus associated with floor division.
     *
     * @param left the dividend
     * @param right the divisor
     * @return the floor modulus; {@link Long#MIN_VALUE} modulo {@code -1} is zero
     * @throws ArithmeticException if {@code right} is zero
     */
    @Contract(pure = true)
    public static long floorMod(final long left, final long right) {
        requireDivisor(right);
        return Math.floorMod(left, right);
    }

    /**
     * Shifts a signed 64-bit value left after masking the distance to its low six bits.
     *
     * @param value the value to shift
     * @param distance the shift distance; negative values are masked identically to positive values
     * @return the two's-complement left-shift result
     */
    @Contract(pure = true)
    public static long shiftLeft(final long value, final long distance) {
        return value << (int) (distance & 63L);
    }

    /**
     * Shifts a signed 64-bit value right with sign extension after masking the distance to its low six bits.
     *
     * @param value the value to shift
     * @param distance the shift distance; negative values are masked identically to positive values
     * @return the arithmetic right-shift result
     */
    @Contract(pure = true)
    public static long shiftRight(final long value, final long distance) {
        return value >> (int) (distance & 63L);
    }

    /**
     * Shifts a signed 64-bit value right with zero extension after masking the distance to its low six bits.
     *
     * @param value the value to shift
     * @param distance the shift distance; negative values are masked identically to positive values
     * @return the logical right-shift result
     */
    @Contract(pure = true)
    public static long unsignedShiftRight(final long value, final long distance) {
        return value >>> (int) (distance & 63L);
    }

    /**
     * Reports whether a wrapped product lost significant high bits.
     *
     * @param left the left operand
     * @param right the right operand
     * @param result the wrapped product
     * @return {@code true} when the exact product is outside the signed 64-bit range
     */
    @Contract(pure = true)
    private static boolean multiplyOverflows(final long left, final long right, final long result) {
        if (left == 0L || right == 0L) {
            return false;
        }
        return (left == Long.MIN_VALUE && right == -1L)
                || (right == Long.MIN_VALUE && left == -1L)
                || result / right != left;
    }

    /**
     * Rejects a zero divisor with the stable guest-facing message.
     *
     * @param divisor the divisor to validate
     * @throws ArithmeticException if {@code divisor} is zero
     */
    @Contract(pure = true)
    private static void requireDivisor(final long divisor) {
        if (divisor == 0L) {
            throw new ArithmeticException("division by zero");
        }
    }

    /**
     * Creates the stable exception used for every trapped integer overflow.
     *
     * @return a new overflow exception
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    private static ArithmeticException integerOverflow() {
        return new ArithmeticException("integer overflow");
    }
}
