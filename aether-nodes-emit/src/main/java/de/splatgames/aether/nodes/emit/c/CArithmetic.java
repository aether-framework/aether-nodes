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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Emits defined-behaviour C expressions for fixed-width integer arithmetic and object-representation copies.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=cArithmetic :
 * final CAtom a = CAtom.variable("a");
 * final CAtom b = CAtom.variable("b");
 * final CAtom count = CAtom.literal(CIntType.INT32, 33);
 * return String.join("\n",
 *         "int32_t sum = " + CArithmetic.wrappingAdd(CIntType.INT32, a, b) + ";",
 *         "int32_t quotient = " + CArithmetic.divide(CIntType.INT32, a, b) + ";",
 *         "int32_t shifted = " + CArithmetic.shiftLeft(CIntType.INT32, a, count) + ";");
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * All integer operations interpret operands after conversion to the selected exact-width type. Wrapping operations and
 * left shift compute in {@code uint32_t} through 32 bits and {@code uint64_t} at 64 bits, then reduce modulo the result
 * width. This avoids signed integer promotion of 8-bit and 16-bit unsigned operands. Logical right shift uses the
 * same-width unsigned type so a narrow signed value does not retain sign-extension bits. Arithmetic right shift reads
 * the N-bit pattern as signed and delegates to a prelude helper.
 *
 * <p>Shift counts convert to {@code uint32_t} and are masked modulo the type width, including negative and wide counts.
 * Division truncates toward zero. {@link #divide(CIntType, CAtom, CAtom)} traps on zero but wraps signed minimum
 * divided by -1 to the minimum; {@link #checkedDivide(CIntType, CAtom, CAtom)} traps in both cases.
 * {@link #remainder(CIntType, CAtom, CAtom)} traps on zero and yields zero for signed minimum remainder -1. Checked
 * add, subtract and multiply trap whenever the exact result lies outside the selected type.
 *
 * <p>Every expression is parenthesized or is a function call and can be embedded as an operand. A {@link CPrelude}
 * must appear earlier in the translation unit. Helpers call its configured trap function; if that function returns,
 * the result is zero rather than undefined behaviour. Each atom must have integer type and may be evaluated more than
 * once, so callers linearize effects into temporaries before constructing atoms.
 *
 * <p>The utility is stateless and thread-safe. Every operation takes constant time.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CPrelude
 * @see CAtom
 */
public final class CArithmetic {

    /**
     * Prevents construction of the arithmetic utility.
     */
    private CArithmetic() {
        throw new AssertionError("no instances");
    }

    /**
     * Emits addition modulo the selected width.
     *
     * @param type the result and operand-conversion type
     * @param left the side-effect-free left operand
     * @param right the side-effect-free right operand
     * @return a parenthesized C expression for {@code (left + right) mod 2^N}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String wrappingAdd(@NotNull final CIntType type, @NotNull final CAtom left,
                                     @NotNull final CAtom right) {
        return wrappingBinary(type, left, right, "+");
    }

    /**
     * Emits subtraction modulo the selected width.
     *
     * @param type the result and operand-conversion type
     * @param left the side-effect-free left operand
     * @param right the side-effect-free right operand
     * @return a parenthesized C expression for {@code (left - right) mod 2^N}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String wrappingSubtract(@NotNull final CIntType type, @NotNull final CAtom left,
                                          @NotNull final CAtom right) {
        return wrappingBinary(type, left, right, "-");
    }

    /**
     * Emits multiplication modulo the selected width.
     *
     * @param type the result and operand-conversion type
     * @param left the side-effect-free left operand
     * @param right the side-effect-free right operand
     * @return a parenthesized C expression for {@code (left * right) mod 2^N}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String wrappingMultiply(@NotNull final CIntType type, @NotNull final CAtom left,
                                          @NotNull final CAtom right) {
        return wrappingBinary(type, left, right, "*");
    }

    /**
     * Emits negation modulo the selected width.
     *
     * @param type the result and operand-conversion type
     * @param operand the side-effect-free operand
     * @return a parenthesized C expression for {@code -operand mod 2^N}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String wrappingNegate(@NotNull final CIntType type, @NotNull final CAtom operand) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(operand, "operand");
        return "((" + type.spelling() + ")((" + type.computation() + ")0 - (" + type.computation()
                + ")(" + operand.text() + ")))";
    }

    /**
     * Emits left shift with a count masked modulo the selected width.
     *
     * @param type the result and value-conversion type
     * @param value the side-effect-free integer value
     * @param count the side-effect-free integer shift count
     * @return a parenthesized modular left-shift expression
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String shiftLeft(@NotNull final CIntType type, @NotNull final CAtom value,
                                   @NotNull final CAtom count) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(count, "count");
        return "((" + type.spelling() + ")((" + type.computation() + ")(" + value.text()
                + ") << ((uint32_t)(" + count.text() + ") & " + mask(type) + ")))";
    }

    /**
     * Emits zero-filling right shift with a count masked modulo the selected width.
     *
     * @param type the result and value-conversion type
     * @param value the side-effect-free integer value
     * @param count the side-effect-free integer shift count
     * @return a parenthesized logical-right-shift expression
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String shiftRightLogical(@NotNull final CIntType type, @NotNull final CAtom value,
                                           @NotNull final CAtom count) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(count, "count");
        return "((" + type.spelling() + ")((" + type.unsignedCounterpart().spelling() + ")(" + value.text()
                + ") >> ((uint32_t)(" + count.text() + ") & " + mask(type) + ")))";
    }

    /**
     * Emits sign-filling right shift with a count masked modulo the selected width.
     *
     * <p>Unsigned result types retain the sign-filled N-bit pattern after the final cast.
     *
     * @param type the result and N-bit-pattern type
     * @param value the side-effect-free integer value
     * @param count the side-effect-free integer shift count
     * @return a parenthesized call to the prelude's defined arithmetic-shift helper
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String shiftRightArithmetic(@NotNull final CIntType type, @NotNull final CAtom value,
                                              @NotNull final CAtom count) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(count, "count");
        final String shiftType;
        final String convertedValue;
        if (type.bits() <= 16) {
            shiftType = "i32";
            convertedValue = "(int32_t)(" + type.signedCounterpart().spelling() + ")(" + value.text() + ")";
        } else {
            shiftType = type.bits() == 32 ? "i32" : "i64";
            convertedValue = "(" + type.signedCounterpart().spelling() + ")(" + value.text() + ")";
        }
        return "((" + type.spelling() + ")an_sar_" + shiftType + "(" + convertedValue + ", (uint32_t)("
                + count.text() + ") & " + mask(type) + "))";
    }

    /**
     * Emits division that traps on zero and wraps signed minimum divided by -1 to the minimum.
     *
     * @param type the result and operand-conversion type
     * @param dividend the side-effect-free dividend
     * @param divisor the side-effect-free divisor
     * @return a call to the selected prelude division helper
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String divide(@NotNull final CIntType type, @NotNull final CAtom dividend,
                                @NotNull final CAtom divisor) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(dividend, "dividend");
        Objects.requireNonNull(divisor, "divisor");
        return helperCall(type, dividend, divisor, "div");
    }

    /**
     * Emits remainder that traps on zero and returns zero for signed minimum remainder -1.
     *
     * @param type the result and operand-conversion type
     * @param dividend the side-effect-free dividend
     * @param divisor the side-effect-free divisor
     * @return a call to the selected prelude remainder helper
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String remainder(@NotNull final CIntType type, @NotNull final CAtom dividend,
                                   @NotNull final CAtom divisor) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(dividend, "dividend");
        Objects.requireNonNull(divisor, "divisor");
        return helperCall(type, dividend, divisor, "rem");
    }

    /**
     * Emits division that traps on zero and on signed minimum divided by -1.
     *
     * @param type the result and operand-conversion type
     * @param dividend the side-effect-free dividend
     * @param divisor the side-effect-free divisor
     * @return a call to the selected prelude checked-division helper
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String checkedDivide(@NotNull final CIntType type, @NotNull final CAtom dividend,
                                       @NotNull final CAtom divisor) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(dividend, "dividend");
        Objects.requireNonNull(divisor, "divisor");
        return helperCall(type, dividend, divisor, "div_checked");
    }

    /**
     * Emits addition that traps when the exact result is outside the selected type.
     *
     * @param type the result and operand-conversion type
     * @param left the side-effect-free left operand
     * @param right the side-effect-free right operand
     * @return a call to the selected prelude checked-addition helper
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String checkedAdd(@NotNull final CIntType type, @NotNull final CAtom left,
                                    @NotNull final CAtom right) {
        return helperCall(type, left, right, "add_checked");
    }

    /**
     * Emits subtraction that traps when the exact result is outside the selected type.
     *
     * @param type the result and operand-conversion type
     * @param left the side-effect-free left operand
     * @param right the side-effect-free right operand
     * @return a call to the selected prelude checked-subtraction helper
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String checkedSubtract(@NotNull final CIntType type, @NotNull final CAtom left,
                                         @NotNull final CAtom right) {
        return helperCall(type, left, right, "sub_checked");
    }

    /**
     * Emits multiplication that traps when the exact result is outside the selected type.
     *
     * @param type the result and operand-conversion type
     * @param left the side-effect-free left operand
     * @param right the side-effect-free right operand
     * @return a call to the selected prelude checked-multiplication helper
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String checkedMultiply(@NotNull final CIntType type, @NotNull final CAtom left,
                                         @NotNull final CAtom right) {
        return helperCall(type, left, right, "mul_checked");
    }

    /**
     * Emits a compound statement that copies one variable's object representation into another.
     *
     * <p>The statement contains a compile-time equal-size assertion followed by {@code memcpy}. It may be used directly
     * as an {@code if} body or after a label. Appending a semicolon creates an empty statement, which is harmless
     * except between an unbraced {@code if} body and its {@code else}. Distinct variable atoms are required because
     * overlapping {@code memcpy} has undefined behaviour; a literal has no addressable object representation.
     *
     * @param destination the destination variable atom
     * @param source the distinct source variable atom
     * @return one compound C statement without a trailing semicolon
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if either atom is a literal or both atoms are equal
     */
    @NotNull
    @Contract(pure = true)
    public static String bitCast(@NotNull final CAtom destination, @NotNull final CAtom source) {
        Objects.requireNonNull(destination, "destination");
        Objects.requireNonNull(source, "source");
        if (!destination.isVariable() || !source.isVariable()) {
            throw new IllegalArgumentException("bit cast needs variable atoms");
        }
        if (destination.equals(source)) {
            throw new IllegalArgumentException("bit cast needs distinct variable atoms");
        }
        final String destinationText = destination.text();
        final String sourceText = source.text();
        return "{ _Static_assert(sizeof (" + destinationText + ") == sizeof (" + sourceText
                + "), \"an: bit cast between types of different sizes\"); memcpy(&" + destinationText + ", &"
                + sourceText + ", sizeof (" + destinationText + ")); }";
    }

    /**
     * Emits one binary modular operation in an unsigned computation type.
     *
     * @param type the result type
     * @param left the left atom
     * @param right the right atom
     * @param operator the one-character C operator
     * @return the parenthesized expression
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    private static String wrappingBinary(@NotNull final CIntType type, @NotNull final CAtom left,
                                         @NotNull final CAtom right, @NotNull final String operator) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(left, "left");
        Objects.requireNonNull(right, "right");
        Objects.requireNonNull(operator, "operator");
        return "((" + type.spelling() + ")((" + type.computation() + ")(" + left.text() + ") " + operator
                + " (" + type.computation() + ")(" + right.text() + ")))";
    }

    /**
     * Emits a typed two-operand prelude helper call.
     *
     * @param type the conversion type and helper suffix source
     * @param left the left atom
     * @param right the right atom
     * @param operation the helper operation segment
     * @return the complete helper call
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    private static String helperCall(@NotNull final CIntType type, @NotNull final CAtom left,
                                     @NotNull final CAtom right, @NotNull final String operation) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(left, "left");
        Objects.requireNonNull(right, "right");
        Objects.requireNonNull(operation, "operation");
        final String cType = type.spelling();
        return "an_" + operation + "_" + type.suffix() + "((" + cType + ")(" + left.text() + "), (" + cType
                + ")(" + right.text() + "))";
    }

    /**
     * Returns the unsigned shift mask literal for the type width.
     *
     * @param type the exact-width type
     * @return {@code 7u}, {@code 15u}, {@code 31u} or {@code 63u}
     */
    @NotNull
    private static String mask(@NotNull final CIntType type) {
        return Integer.toString(type.bits() - 1) + 'u';
    }
}
