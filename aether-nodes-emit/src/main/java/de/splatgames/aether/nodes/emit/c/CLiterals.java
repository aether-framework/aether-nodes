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

import de.splatgames.aether.nodes.emit.internal.StrictUtf8;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Spells exact byte, integer and floating-point values as portable C expressions.
 *
 * <h2>Usage</h2>
 * The generated expressions are pure ASCII and are intended for a translation unit that begins with
 * {@link CPrelude#text()}. Strings use strict UTF-8 and three-digit octal escapes; numeric forms preserve exact integer
 * values and floating-point bit patterns.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=cLiterals :
 * return CLiterals.string("Hi \"you\"??/\n") + " "
 *         + CLiterals.integer(CIntType.INT32, Integer.MIN_VALUE) + " "
 *         + CLiterals.doubleLiteral(0.1);
 * }
 * <!-- @formatter:on -->
 *
 * <p>A backend converts malformed UTF-16 into {@code AN0700} at the guest span rather than exposing the contract
 * exception:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=cUnrepresentable :
 * final SourceMap sources = SourceMap.create();
 * final SourceUnit unit = sources.addRoot(SourceText.of("main.pk", "print x"));
 * final Span span = unit.span(6, 7);
 * try {
 *     return CLiterals.string("\uD800");
 * } catch (final IllegalArgumentException exception) {
 *     final Diagnostic diagnostic = LiteralDiagnostics.unrepresentable(
 *             LiteralTarget.C, "a lone surrogate", span);
 *     return diagnostic.code().id() + " " + diagnostic.message().toPlainString();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * A byte string is an array of the represented bytes followed by C's terminating NUL; embedded NUL bytes are retained.
 * Printable bytes assume an ASCII-compatible execution character set. Each adjacent literal piece contains at most
 * 512 escaped characters. The C11 minimum translation limit after concatenation is not imposed because the supported
 * gcc and clang toolchains accept longer strings.
 *
 * <p>Finite floating values and the {@code NAN}/{@code INFINITY} forms are constant expressions. A non-canonical NaN
 * payload uses a prelude bit-copy helper and is not a constant expression. gcc and clang with glibc produce the
 * positive canonical NaN for {@code NAN}; a payload remains meaningful only until an operation is performed on it.
 *
 * <h2>Performance</h2>
 * String spelling is linear in the input length and rejects output above 2,147,483,639 characters. Numeric operations
 * take constant time. The utility is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CPrelude
 */
public final class CLiterals {

    /**
     * Maximum escaped character count between the quotes of one adjacent string-literal piece.
     */
    public static final int PIECE_LENGTH = 512;

    /**
     * Canonical positive quiet-NaN bits produced by the supported double-precision C environments.
     */
    private static final long CANONICAL_DOUBLE_NAN = 0x7FF8_0000_0000_0000L;

    /**
     * Canonical positive quiet-NaN bits produced by the supported single-precision C environments.
     */
    private static final int CANONICAL_FLOAT_NAN = 0x7FC0_0000;

    /**
     * Upper-case hexadecimal alphabet used for payload-preserving NaN forms.
     */
    @NotNull
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    /**
     * Prevents construction of the literal utility.
     */
    private CLiterals() {
        throw new AssertionError("no instances");
    }

    /**
     * Spells the strict UTF-8 encoding of a Java string as adjacent C string literals.
     *
     * <p>A lone surrogate is rejected by the byte-oriented boundary. A backend catches that failure and reports
     * {@code AN0700} through
     * {@link de.splatgames.aether.nodes.emit.literal.LiteralDiagnostics#unrepresentable} at the guest span.
     *
     * @param value the well-formed UTF-16 text to encode as UTF-8
     * @return an ASCII-only C string-literal expression
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code value} contains a lone surrogate or the output would exceed
     *         2,147,483,639 characters
     */
    @NotNull
    @Contract(pure = true)
    public static String string(@NotNull final String value) {
        return string(StrictUtf8.encode(Objects.requireNonNull(value, "value")));
    }

    /**
     * Spells an exact byte sequence as adjacent C string literals.
     *
     * <p>The input is neither retained nor modified. An empty array produces {@code ""}. Escape sequences never split
     * across pieces, no raw line terminator occurs, every question mark is escaped to disable trigraph formation, and
     * each piece contains no more than {@link #PIECE_LENGTH} escaped characters. A C implementation adds one
     * terminating NUL after concatenation; NUL bytes supplied in {@code bytes} remain embedded before it.
     *
     * @param bytes the exact bytes to represent
     * @return an ASCII-only C string-literal expression
     * @throws NullPointerException if {@code bytes} is {@code null}
     * @throws IllegalArgumentException if the output would exceed 2,147,483,639 characters
     */
    @NotNull
    @Contract(pure = true)
    public static String string(@NotNull final byte @NotNull [] bytes) {
        Objects.requireNonNull(bytes, "bytes");
        long length = 2;
        int pieceLength = 0;
        for (final byte value : bytes) {
            final int escapedLength = CEscapes.escapedLength(Byte.toUnsignedInt(value), false);
            if (pieceLength > 0 && pieceLength + escapedLength > PIECE_LENGTH) {
                length += 3;
                pieceLength = 0;
            }
            length += escapedLength;
            pieceLength += escapedLength;
        }

        final StringBuilder result = new StringBuilder(CEscapes.checkedLength(length, "C string literal"));
        result.append('"');
        pieceLength = 0;
        for (final byte value : bytes) {
            final int unsignedByte = Byte.toUnsignedInt(value);
            final int escapedLength = CEscapes.escapedLength(unsignedByte, false);
            if (pieceLength > 0 && pieceLength + escapedLength > PIECE_LENGTH) {
                result.append("\" \"");
                pieceLength = 0;
            }
            CEscapes.appendByte(result, unsignedByte, false);
            pieceLength += escapedLength;
        }
        return result.append('"').toString();
    }

    /**
     * Spells one byte as a C character constant.
     *
     * <p>A C character constant has type {@code int}. For bytes 0x80 through 0xFF its value is implementation-defined:
     * it is negative on targets with signed {@code char} and positive on targets with unsigned {@code char}. Storing it
     * in {@code char} or {@code uint8_t} preserves the byte. Integer arithmetic instead uses
     * {@link #integer(CIntType, long)} with {@link CIntType#UINT8} and an unsigned Java value.
     *
     * @param value the byte to represent
     * @return an ASCII-only C character constant
     */
    @NotNull
    @Contract(pure = true)
    public static String character(final byte value) {
        final int unsignedByte = Byte.toUnsignedInt(value);
        final StringBuilder result = new StringBuilder(CEscapes.escapedLength(unsignedByte, true) + 2);
        result.append('\'');
        CEscapes.appendByte(result, unsignedByte, true);
        return result.append('\'').toString();
    }

    /**
     * Spells a value as an integer constant expression accepted for the selected exact-width type.
     *
     * <p>Signed negative constants are parenthesized so concatenation after a minus cannot form {@code --}. A Java
     * {@code long} supplied for {@link CIntType#UINT64} is read as its unsigned 64-bit pattern. The result assumes that
     * a {@link CPrelude} appears earlier in the translation unit because 64-bit and wide unsigned forms use macros from
     * {@code <stdint.h>}.
     *
     * @param type the exact-width target type
     * @param value the signed value, or the raw unsigned pattern for {@link CIntType#UINT64}
     * @return an ASCII-only integer constant expression
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if {@code value} is outside the selected type's range
     */
    @NotNull
    @Contract(pure = true)
    public static String integer(@NotNull final CIntType type, final long value) {
        Objects.requireNonNull(type, "type");
        if (!type.contains(value)) {
            throw new IllegalArgumentException(value + " is out of range for " + type.spelling());
        }
        return switch (type) {
            case INT8, INT16 -> value < 0 ? "(-" + -value + ")" : Long.toString(value);
            case INT32 -> int32(value);
            case INT64 -> int64(value);
            case UINT8, UINT16 -> Long.toString(value);
            case UINT32 -> "UINT32_C(" + value + ")";
            case UINT64 -> "UINT64_C(" + Long.toUnsignedString(value) + ")";
        };
    }

    /**
     * Spells an exact binary64 value as a C expression.
     *
     * <p>Finite values use hexadecimal floating syntax, including a distinct form for negative zero. Infinities and the
     * supported environment's canonical positive quiet NaN use constant expressions. Every other NaN preserves all raw
     * bits through {@code an_f64_from_bits}, which requires a preceding {@link CPrelude} and is not a constant
     * expression.
     *
     * @param value the binary64 value to spell by raw bits
     * @return an ASCII-only C expression with the same raw bits on the supported targets
     */
    @NotNull
    @Contract(pure = true)
    public static String doubleLiteral(final double value) {
        final long bits = Double.doubleToRawLongBits(value);
        if (bits == CANONICAL_DOUBLE_NAN) {
            return "((double)NAN)";
        }
        if (Double.isNaN(value)) {
            return "an_f64_from_bits(UINT64_C(0x" + hexadecimal(bits, 16) + "))";
        }
        if (value == Double.POSITIVE_INFINITY) {
            return "((double)INFINITY)";
        }
        if (value == Double.NEGATIVE_INFINITY) {
            return "(-(double)INFINITY)";
        }
        final String magnitude = Double.toHexString(Math.abs(value));
        return bits < 0 ? "(-" + magnitude + ")" : magnitude;
    }

    /**
     * Spells an exact binary32 value as a C expression.
     *
     * <p>Finite values use hexadecimal floating syntax with an {@code f} suffix, including a distinct form for negative
     * zero. Infinities and the supported environment's canonical positive quiet NaN use constant expressions. Every
     * other NaN preserves all raw bits through {@code an_f32_from_bits}, which requires a preceding {@link CPrelude}
     * and is not a constant expression.
     *
     * @param value the binary32 value to spell by raw bits
     * @return an ASCII-only C expression with the same raw bits on the supported targets
     */
    @NotNull
    @Contract(pure = true)
    public static String floatLiteral(final float value) {
        final int bits = Float.floatToRawIntBits(value);
        if (bits == CANONICAL_FLOAT_NAN) {
            return "NAN";
        }
        if (Float.isNaN(value)) {
            return "an_f32_from_bits(UINT32_C(0x" + hexadecimal(Integer.toUnsignedLong(bits), 8) + "))";
        }
        if (value == Float.POSITIVE_INFINITY) {
            return "INFINITY";
        }
        if (value == Float.NEGATIVE_INFINITY) {
            return "(-INFINITY)";
        }
        final String magnitude = Float.toHexString(Math.abs(value)) + "f";
        return bits < 0 ? "(-" + magnitude + ")" : magnitude;
    }

    /**
     * Spells a signed 32-bit value without creating an out-of-range positive token for its minimum.
     *
     * @param value the known in-range value
     * @return the portable decimal constant expression
     */
    @NotNull
    private static String int32(final long value) {
        if (value == Integer.MIN_VALUE) {
            return "(-2147483647 - 1)";
        }
        return value < 0 ? "(-" + -value + ")" : Long.toString(value);
    }

    /**
     * Spells a signed 64-bit value without creating an out-of-range positive token for its minimum.
     *
     * @param value the signed 64-bit value
     * @return the portable {@code INT64_C} expression
     */
    @NotNull
    private static String int64(final long value) {
        if (value == Long.MIN_VALUE) {
            return "(-INT64_C(9223372036854775807) - 1)";
        }
        return value < 0 ? "(-INT64_C(" + -value + "))" : "INT64_C(" + value + ")";
    }

    /**
     * Formats a fixed-width upper-case hexadecimal bit pattern without locale-sensitive operations.
     *
     * @param value the low-order bits to format
     * @param digits the exact output digit count
     * @return the zero-padded upper-case digits
     */
    @NotNull
    private static String hexadecimal(final long value, final int digits) {
        final char[] result = new char[digits];
        for (int index = digits - 1; index >= 0; index--) {
            result[index] = HEX[(int) (value >>> (digits - index - 1) * 4 & 0xF)];
        }
        return new String(result);
    }
}
