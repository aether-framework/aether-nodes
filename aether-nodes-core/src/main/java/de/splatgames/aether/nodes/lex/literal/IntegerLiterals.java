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

import java.math.BigInteger;
import java.util.Objects;

/**
 * Decodes strict non-negative integer literal ranges without accepting JDK parser extensions.
 *
 * <p>The accepted grammar is {@code digit (separator? digit)*}. Digits are ASCII {@code 0-9}, {@code a-z} and
 * {@code A-Z} whose values are below the selected radix. The {@code -1} separator disables separators; otherwise one
 * separator may appear between two digits. Signs, whitespace, radix prefixes and suffixes are not accepted. A lexer
 * handles a leading sign as an operator and skips a prefix by passing a {@code start} after that prefix.
 *
 * <p>Malformed input is returned as a value. Scanning proceeds far enough to ensure that a grammar problem wins over an
 * earlier overflow, while otherwise reporting the first problem from left to right. Every offset is an absolute UTF-16
 * index into {@code text}, not an index relative to {@code start}. A language maps these results to its own
 * diagnostics.
 *
 * <h2>Usage</h2>
 * The first example skips a hexadecimal prefix and exhaustively handles the closed result hierarchy.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=integerLiteral :
 * final String literal = "0xFF_FF";
 * final IntegerResult result = IntegerLiterals.parseLong(
 *         literal, 2, literal.length(), 16, '_', false);
 * final long value = switch (result) {
 *     case IntegerResult.Value(final long bits) -> bits;
 *     case IntegerResult.Overflow(final int offset) ->
 *             throw new IllegalStateException("integer overflow at " + offset);
 *     case IntegerResult.Malformed(final int offset, final IntegerResult.Problem problem) ->
 *             throw new IllegalStateException("malformed integer at " + offset + ": " + problem);
 * };
 * // 65535
 * return value;
 * }
 * <!-- @formatter:on -->
 *
 * A negative minimum value is decoded as an unsigned magnitude and accepted only in the range allowed by negation.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=negatedLiteral :
 * final String digits = "9223372036854775808";
 * final IntegerResult result = IntegerLiterals.parseLong(
 *         digits, 0, digits.length(), 10, -1, true);
 * final long bits = switch (result) {
 *     case IntegerResult.Value(final long value) -> value;
 *     case IntegerResult.Overflow(final int offset) ->
 *             throw new IllegalStateException("integer overflow at " + offset);
 *     case IntegerResult.Malformed(final int offset, final IntegerResult.Problem problem) ->
 *             throw new IllegalStateException("malformed integer at " + offset + ": " + problem);
 * };
 * if (Long.compareUnsigned(bits, Long.MIN_VALUE) <= 0) {
 *     return -bits;
 * }
 * throw new IllegalStateException("magnitude is too large to negate");
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * The decoder is stateless and thread-safe.
 *
 * <h2>Performance</h2>
 * Bounded decoding scans the requested range once and allocates only its result. Arbitrary-precision decoding validates
 * once and copies digits only when the value does not fit in a signed {@code long}; JDK conversion can take
 * super-linear time in the digit count, so {@link #parseBig(String, int, int, int, int, int)} requires an explicit
 * bound.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see IntegerResult
 * @see BigIntegerResult
 */
public final class IntegerLiterals {

    /**
     * Defines the greatest digit bound accepted by arbitrary-precision decoding.
     */
    public static final int MAX_BIG_DIGITS = 100_000;

    /**
     * Prevents construction of the stateless decoder.
     */
    private IntegerLiterals() {
    }

    /**
     * Decodes a non-negative integer into either the signed or unsigned 64-bit range.
     *
     * <p>When {@code unsigned} is {@code false}, successful values lie in {@code [0, Long.MAX_VALUE]}. When it is
     * {@code true}, the returned bits represent a value in {@code [0, 2^64 - 1]}; use unsigned {@link Long} operations
     * to inspect them. Overflow points to the first digit that exceeds the selected range. An empty range and every
     * grammar problem are represented by {@link IntegerResult.Malformed}, never by an exception.
     *
     * <p>Arguments are validated before the range is decoded. The {@code -1} separator sentinel disables separators. An
     * enabled separator must be a non-surrogate UTF-16 code unit other than an ASCII letter or digit.
     *
     * @param text the complete text containing the literal range
     * @param start the inclusive absolute UTF-16 start offset
     * @param end the exclusive absolute UTF-16 end offset
     * @param radix the digit radix from {@code 2} through {@code 36}
     * @param separator the separator character value, or {@code -1} to disable separators
     * @param unsigned whether to use the unsigned 64-bit target range
     * @return the decoded bits, overflow position or first grammar problem
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if {@code [start, end)} is not a range in {@code text}
     * @throws IllegalArgumentException if {@code radix} or {@code separator} is outside its contract
     * @see IntegerResult
     */
    @NotNull
    @CheckReturnValue
    @Contract(pure = true)
    public static IntegerResult parseLong(@NotNull final String text,
                                          @Range(from = 0, to = Integer.MAX_VALUE) final int start,
                                          @Range(from = 0, to = Integer.MAX_VALUE) final int end,
                                          @Range(from = 2, to = 36) final int radix,
                                          final int separator,
                                          final boolean unsigned) {
        Objects.requireNonNull(text, "text");
        Objects.checkFromToIndex(start, end, text.length());
        AsciiDigits.checkRadix(radix);
        AsciiDigits.checkSeparator(separator, false);
        if (start == end) {
            return new IntegerResult.Malformed(start, IntegerResult.Problem.EMPTY);
        }

        final long limit = unsigned ? Long.divideUnsigned(-1L, radix) : Long.MAX_VALUE / radix;
        final int lastDigit = (int) (unsigned
                ? Long.remainderUnsigned(-1L, radix)
                : Long.MAX_VALUE % radix);
        long accumulator = 0L;
        int overflowAt = -1;
        for (int index = start; index < end; index++) {
            final char character = text.charAt(index);
            if (character == separator) {
                if (AsciiDigits.isMisplacedSeparator(text, index, start, end, radix, separator)) {
                    return new IntegerResult.Malformed(index, IntegerResult.Problem.MISPLACED_SEPARATOR);
                }
                continue;
            }

            final int digit = AsciiDigits.digit(character);
            if (digit < 0 || digit >= radix) {
                return new IntegerResult.Malformed(index, IntegerResult.Problem.INVALID_DIGIT);
            }
            if (overflowAt < 0) {
                final int comparison = unsigned
                        ? Long.compareUnsigned(accumulator, limit)
                        : Long.compare(accumulator, limit);
                if (comparison > 0 || (comparison == 0 && digit > lastDigit)) {
                    overflowAt = index;
                } else {
                    accumulator = accumulator * radix + digit;
                }
            }
        }
        if (overflowAt >= 0) {
            return new IntegerResult.Overflow(overflowAt);
        }
        return new IntegerResult.Value(accumulator);
    }

    /**
     * Decodes a non-negative arbitrary-precision integer subject to an explicit digit limit.
     *
     * <p>Digits include leading zeros and exclude separators. The first digit beyond {@code maxDigits} produces
     * {@link BigIntegerResult.Overflow}; a later grammar problem still takes precedence. Values fitting in a signed
     * {@code long} avoid a digit copy. Larger values are copied without separators and converted by {@link BigInteger},
     * whose conversion cost can be super-linear in the digit count.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=bigInteger :
     * final String literal = "123_456_789_012_345_678_901";
     * final BigIntegerResult result = IntegerLiterals.parseBig(
     *         literal, 0, literal.length(), 10, '_', 64);
     * final BigInteger value = switch (result) {
     *     case BigIntegerResult.Value(final BigInteger decoded) -> decoded;
     *     case BigIntegerResult.Overflow(final int offset) ->
     *             throw new IllegalStateException("digit limit exceeded at " + offset);
     *     case BigIntegerResult.Malformed(final int offset, final IntegerResult.Problem problem) ->
     *             throw new IllegalStateException("malformed integer at " + offset + ": " + problem);
     * };
     * // 123456789012345678901
     * return value;
     * }
     * <!-- @formatter:on -->
     *
     * @param text the complete text containing the literal range
     * @param start the inclusive absolute UTF-16 start offset
     * @param end the exclusive absolute UTF-16 end offset
     * @param radix the digit radix from {@code 2} through {@code 36}
     * @param separator the separator character value, or {@code -1} to disable separators
     * @param maxDigits the maximum number of digits, from {@code 1} through {@link #MAX_BIG_DIGITS}
     * @return the decoded value, first excess digit or first grammar problem
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if {@code [start, end)} is not a range in {@code text}
     * @throws IllegalArgumentException if {@code radix}, {@code separator} or {@code maxDigits} is outside its contract
     * @see BigIntegerResult
     */
    @NotNull
    @CheckReturnValue
    @Contract(pure = true)
    public static BigIntegerResult parseBig(@NotNull final String text,
                                            @Range(from = 0, to = Integer.MAX_VALUE) final int start,
                                            @Range(from = 0, to = Integer.MAX_VALUE) final int end,
                                            @Range(from = 2, to = 36) final int radix,
                                            final int separator,
                                            @Range(from = 1, to = MAX_BIG_DIGITS) final int maxDigits) {
        Objects.requireNonNull(text, "text");
        Objects.checkFromToIndex(start, end, text.length());
        AsciiDigits.checkRadix(radix);
        AsciiDigits.checkSeparator(separator, false);
        if (maxDigits < 1 || maxDigits > MAX_BIG_DIGITS) {
            throw new IllegalArgumentException("maxDigits must be between 1 and 100000: " + maxDigits);
        }
        if (start == end) {
            return new BigIntegerResult.Malformed(start, IntegerResult.Problem.EMPTY);
        }

        final long limit = Long.MAX_VALUE / radix;
        final int lastDigit = (int) (Long.MAX_VALUE % radix);
        long accumulator = 0L;
        boolean fitsLong = true;
        int digitCount = 0;
        int overflowAt = -1;
        for (int index = start; index < end; index++) {
            final char character = text.charAt(index);
            if (character == separator) {
                if (AsciiDigits.isMisplacedSeparator(text, index, start, end, radix, separator)) {
                    return new BigIntegerResult.Malformed(index, IntegerResult.Problem.MISPLACED_SEPARATOR);
                }
                continue;
            }

            final int digit = AsciiDigits.digit(character);
            if (digit < 0 || digit >= radix) {
                return new BigIntegerResult.Malformed(index, IntegerResult.Problem.INVALID_DIGIT);
            }
            if (digitCount <= maxDigits) {
                digitCount++;
                if (digitCount > maxDigits) {
                    overflowAt = index;
                }
            }
            if (fitsLong) {
                if (accumulator > limit || (accumulator == limit && digit > lastDigit)) {
                    fitsLong = false;
                } else {
                    accumulator = accumulator * radix + digit;
                }
            }
        }

        if (overflowAt >= 0) {
            return new BigIntegerResult.Overflow(overflowAt);
        }
        if (fitsLong) {
            return new BigIntegerResult.Value(BigInteger.valueOf(accumulator));
        }

        final StringBuilder digits = new StringBuilder(digitCount);
        for (int index = start; index < end; index++) {
            final char character = text.charAt(index);
            if (character != separator) {
                digits.append(character);
            }
        }
        return new BigIntegerResult.Value(new BigInteger(digits.toString(), radix));
    }
}
