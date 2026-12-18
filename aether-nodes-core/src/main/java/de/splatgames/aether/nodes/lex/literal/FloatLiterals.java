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

package de.splatgames.aether.nodes.lex.literal;

import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Decodes strict non-negative decimal and hexadecimal floating-point literal ranges.
 *
 * <p>Decimal spellings include {@code 1}, {@code 1.}, {@code .5} and {@code 1.5e-3}. When enabled, hexadecimal
 * spellings have a {@code 0x} or {@code 0X} prefix and a mandatory binary exponent, as in {@code 0x1.8p3}. Each digit
 * run independently permits one configured separator between digits. All digits are ASCII. Signs before the
 * significand, whitespace, suffixes, {@code NaN}, {@code Infinity} and non-ASCII digits are rejected.
 *
 * <p>Validated text is converted with {@link Double#parseDouble(String)}, using binary64 round-to-nearest with ties to
 * even. A non-zero spelling that rounds to infinity or zero becomes {@link FloatResult.OutOfRange}; a non-zero
 * subnormal value succeeds. Malformed text never throws. All reported offsets are absolute UTF-16 indices into
 * {@code text}, including for sub-ranges.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=floatLiteral :
 * final String literal = "1_234.5e-1";
 * final FloatResult result = FloatLiterals.parseDouble(literal, 0, literal.length(), '_', false);
 * final double value = switch (result) {
 *     case FloatResult.Value(final double decoded) -> decoded;
 *     case FloatResult.OutOfRange(final boolean tooLarge, final int offset) ->
 *             throw new IllegalStateException("floating-point range failure at " + offset + ": " + tooLarge);
 *     case FloatResult.Malformed(final int offset, final FloatResult.Problem problem) ->
 *             throw new IllegalStateException("malformed floating point at " + offset + ": " + problem);
 * };
 * // 123.45
 * return value;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * The decoder is stateless and thread-safe.
 *
 * <h2>Performance</h2>
 * Validation scans the requested range once. Conversion reuses a substring when there are no separators and otherwise
 * allocates one separator-free copy.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FloatResult
 */
public final class FloatLiterals {

    /**
     * Prevents construction of the stateless decoder.
     */
    private FloatLiterals() {
    }

    /**
     * Decodes one strict non-negative floating-point literal range.
     *
     * <p>The {@code -1} separator sentinel disables separators. An enabled separator must be a non-surrogate UTF-16
     * code unit other than an ASCII letter, ASCII digit, dot or sign. If {@code allowHex} is {@code false}, a range
     * beginning with {@code 0x} or {@code 0X} yields {@link FloatResult.Problem#HEX_NOT_ALLOWED}. A hexadecimal
     * literal otherwise requires a {@code p} or {@code P} exponent with decimal digits.
     *
     * <p>{@link FloatResult.Problem#EMPTY}, {@link FloatResult.Problem#HEX_NOT_ALLOWED} and
     * {@link FloatResult.OutOfRange} report {@code start}. {@link FloatResult.Problem#INVALID_DIGIT} and
     * {@link FloatResult.Problem#MISPLACED_SEPARATOR} report the offending code unit. A missing exponent reports its
     * marker offset, except that a hexadecimal literal with no exponent marker reports {@code end}.
     *
     * @param text the complete text containing the literal range
     * @param start the inclusive absolute UTF-16 start offset
     * @param end the exclusive absolute UTF-16 end offset
     * @param separator the separator character value, or {@code -1} to disable separators
     * @param allowHex whether hexadecimal floating-point spellings are accepted
     * @return the decoded value, a range failure or the first grammar problem
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if {@code [start, end)} is not a range in {@code text}
     * @throws IllegalArgumentException if {@code separator} is outside its contract
     * @see FloatResult
     */
    @NotNull
    @CheckReturnValue
    @Contract(pure = true)
    public static FloatResult parseDouble(@NotNull final String text,
                                          @Range(from = 0, to = Integer.MAX_VALUE) final int start,
                                          @Range(from = 0, to = Integer.MAX_VALUE) final int end,
                                          final int separator,
                                          final boolean allowHex) {
        Objects.requireNonNull(text, "text");
        Objects.checkFromToIndex(start, end, text.length());
        AsciiDigits.checkSeparator(separator, true);
        if (start == end) {
            return new FloatResult.Malformed(start, FloatResult.Problem.EMPTY);
        }

        final boolean hexadecimal = end - start >= 2
                && text.charAt(start) == '0'
                && (text.charAt(start + 1) == 'x' || text.charAt(start + 1) == 'X');
        if (hexadecimal && !allowHex) {
            return new FloatResult.Malformed(start, FloatResult.Problem.HEX_NOT_ALLOWED);
        }

        final int radix = hexadecimal ? 16 : 10;
        int index = hexadecimal ? start + 2 : start;
        int significandDigits = 0;
        boolean nonZeroSignificand = false;
        boolean separatorSeen = false;

        final int integerStart = index;
        while (index < end) {
            final char character = text.charAt(index);
            if (character == separator) {
                if (AsciiDigits.isMisplacedSeparator(text, index, integerStart, end, radix, separator)) {
                    return new FloatResult.Malformed(index, FloatResult.Problem.MISPLACED_SEPARATOR);
                }
                separatorSeen = true;
                index++;
                continue;
            }
            final int digit = AsciiDigits.digit(character);
            if (digit < 0 || digit >= radix) {
                break;
            }
            significandDigits++;
            nonZeroSignificand |= digit != 0;
            index++;
        }

        if (index < end && text.charAt(index) == '.') {
            index++;
            final int fractionStart = index;
            while (index < end) {
                final char character = text.charAt(index);
                if (character == separator) {
                    if (AsciiDigits.isMisplacedSeparator(text, index, fractionStart, end, radix, separator)) {
                        return new FloatResult.Malformed(index, FloatResult.Problem.MISPLACED_SEPARATOR);
                    }
                    separatorSeen = true;
                    index++;
                    continue;
                }
                final int digit = AsciiDigits.digit(character);
                if (digit < 0 || digit >= radix) {
                    break;
                }
                significandDigits++;
                nonZeroSignificand |= digit != 0;
                index++;
            }
        }

        final char exponentLower = hexadecimal ? 'p' : 'e';
        final char exponentUpper = hexadecimal ? 'P' : 'E';
        if (index < end && text.charAt(index) != exponentLower && text.charAt(index) != exponentUpper) {
            return new FloatResult.Malformed(index, FloatResult.Problem.INVALID_DIGIT);
        }
        if (significandDigits == 0) {
            return new FloatResult.Malformed(start, FloatResult.Problem.EMPTY);
        }

        if (index == end) {
            if (hexadecimal) {
                return new FloatResult.Malformed(end, FloatResult.Problem.MISSING_EXPONENT_DIGITS);
            }
        } else {
            final int exponentMarker = index;
            index++;
            if (index < end && (text.charAt(index) == '+' || text.charAt(index) == '-')) {
                index++;
            }
            final int exponentStart = index;
            int exponentDigits = 0;
            while (index < end) {
                final char character = text.charAt(index);
                if (character == separator) {
                    if (AsciiDigits.isMisplacedSeparator(text, index, exponentStart, end, 10, separator)) {
                        return new FloatResult.Malformed(index, FloatResult.Problem.MISPLACED_SEPARATOR);
                    }
                    separatorSeen = true;
                    index++;
                    continue;
                }
                final int digit = AsciiDigits.digit(character);
                if (digit < 0 || digit >= 10) {
                    break;
                }
                exponentDigits++;
                index++;
            }
            if (exponentDigits == 0) {
                return new FloatResult.Malformed(exponentMarker, FloatResult.Problem.MISSING_EXPONENT_DIGITS);
            }
            if (index < end) {
                return new FloatResult.Malformed(index, FloatResult.Problem.INVALID_DIGIT);
            }
        }

        final String validated;
        if (separatorSeen) {
            final StringBuilder copy = new StringBuilder(end - start);
            for (int offset = start; offset < end; offset++) {
                final char character = text.charAt(offset);
                if (character != separator) {
                    copy.append(character);
                }
            }
            validated = copy.toString();
        } else {
            validated = text.substring(start, end);
        }

        final double value = Double.parseDouble(validated);
        if (Double.isInfinite(value)) {
            return new FloatResult.OutOfRange(true, start);
        }
        if (value == 0.0 && nonZeroSignificand) {
            return new FloatResult.OutOfRange(false, start);
        }
        return new FloatResult.Value(value);
    }
}
