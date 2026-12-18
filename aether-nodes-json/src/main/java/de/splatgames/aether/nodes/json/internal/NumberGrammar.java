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

package de.splatgames.aether.nodes.json.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Validates RFC 8259 number text and derives exact decimal equality keys.
 *
 * <p>The canonical representation avoids constructing {@link java.math.BigDecimal} during reading, equality and
 * hashing. The fixed exponent bound ensures every accepted lexeme up to the public number-length limit can still be
 * converted exactly to {@code BigDecimal}. Hash finalization duplicates the same five-step mix used by the JSON value
 * equality implementation because this internal package cannot depend on a package-private value helper.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class NumberGrammar {

    /**
     * Maximum accepted absolute decimal exponent.
     */
    public static final int MAX_EXPONENT_MAGNITUDE = 999_999_999;

    /**
     * Separates number hashes from other JSON value-kind hash domains.
     */
    private static final int NUMBER_SALT = 0x4e554d42;

    /**
     * Validation reason for a missing integer digit.
     */
    public static final String EXPECTED_DIGIT = "expected a digit";

    /**
     * Validation reason for more than one integer digit after an initial zero.
     */
    public static final String LEADING_ZERO = "leading zeros are not allowed";

    /**
     * Validation reason for an empty fractional part.
     */
    public static final String EXPECTED_FRACTION_DIGIT = "expected a digit after the decimal point";

    /**
     * Validation reason for an empty exponent.
     */
    public static final String EXPECTED_EXPONENT_DIGIT = "expected a digit in the exponent";

    /**
     * Validation reason for characters left after a complete number.
     */
    public static final String TRAILING_CHARACTER = "unexpected character after the number";

    /**
     * Validation reason for an exponent outside the fixed conversion-safe range.
     */
    public static final String EXPONENT_TOO_LARGE = "the exponent magnitude exceeds 999999999";

    /**
     * Prevents utility-class construction.
     */
    private NumberGrammar() {
    }

    /**
     * Reports whether a character belongs to the maximal run scanned for a possible JSON number.
     *
     * @param character the UTF-16 unit to classify
     * @return {@code true} for a decimal digit, sign, decimal point, or exponent marker
     */
    public static boolean isNumberChar(final char character) {
        return character >= '0' && character <= '9' || character == '.' || character == 'e' || character == 'E'
                || character == '+' || character == '-';
    }

    /**
     * Finds the first grammar problem in a text range.
     *
     * @param text the character sequence containing the candidate
     * @param start the inclusive start index
     * @param end the exclusive end index
     * @return {@code null} for a valid JSON number, otherwise one stable reason constant
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if the range is outside {@code text}
     */
    @Nullable
    public static String problem(@NotNull final CharSequence text, final int start, final int end) {
        Objects.requireNonNull(text, "text");
        Objects.checkFromToIndex(start, end, text.length());
        int index = start;
        if (index < end && text.charAt(index) == '-') {
            index++;
        }
        if (index >= end || !isDigit(text.charAt(index))) {
            return EXPECTED_DIGIT;
        }
        if (text.charAt(index) == '0') {
            index++;
            if (index < end && isDigit(text.charAt(index))) {
                return LEADING_ZERO;
            }
        } else {
            while (index < end && isDigit(text.charAt(index))) {
                index++;
            }
        }
        if (index < end && text.charAt(index) == '.') {
            index++;
            if (index >= end || !isDigit(text.charAt(index))) {
                return EXPECTED_FRACTION_DIGIT;
            }
            while (index < end && isDigit(text.charAt(index))) {
                index++;
            }
        }
        if (index < end && (text.charAt(index) == 'e' || text.charAt(index) == 'E')) {
            index++;
            if (index < end && (text.charAt(index) == '+' || text.charAt(index) == '-')) {
                index++;
            }
            if (index >= end || !isDigit(text.charAt(index))) {
                return EXPECTED_EXPONENT_DIGIT;
            }
            int magnitude = 0;
            boolean exceeded = false;
            while (index < end && isDigit(text.charAt(index))) {
                final int digit = text.charAt(index) - '0';
                if (magnitude > (MAX_EXPONENT_MAGNITUDE - digit) / 10) {
                    exceeded = true;
                } else if (!exceeded) {
                    magnitude = magnitude * 10 + digit;
                }
                index++;
            }
            if (index < end) {
                return TRAILING_CHARACTER;
            }
            if (exceeded) {
                return EXPONENT_TOO_LARGE;
            }
        }
        return index == end ? null : TRAILING_CHARACTER;
    }

    /**
     * Converts a validated lexeme to its exact normalized decimal key.
     *
     * @param validLexeme a number accepted by {@link #problem(CharSequence, int, int)}
     * @return the canonical sign, significant digits and decimal exponent
     * @throws NullPointerException if {@code validLexeme} is {@code null}
     * @throws IllegalArgumentException if the lexeme is not valid JSON number text
     */
    @NotNull
    public static Canonical canonical(@NotNull final String validLexeme) {
        Objects.requireNonNull(validLexeme, "validLexeme");
        final String problem = problem(validLexeme, 0, validLexeme.length());
        if (problem != null) {
            throw new IllegalArgumentException("invalid JSON number " + validLexeme + ": " + problem);
        }
        final boolean negative = validLexeme.charAt(0) == '-';
        final int digitsStart = negative ? 1 : 0;
        int exponentMarker = validLexeme.length();
        for (int index = digitsStart; index < validLexeme.length(); index++) {
            final char unit = validLexeme.charAt(index);
            if (unit == 'e' || unit == 'E') {
                exponentMarker = index;
                break;
            }
        }
        int decimalPoint = exponentMarker;
        for (int index = digitsStart; index < exponentMarker; index++) {
            if (validLexeme.charAt(index) == '.') {
                decimalPoint = index;
                break;
            }
        }
        final int integerDigits = decimalPoint - digitsStart;
        final StringBuilder allDigits = new StringBuilder(exponentMarker - digitsStart);
        for (int index = digitsStart; index < exponentMarker; index++) {
            final char unit = validLexeme.charAt(index);
            if (unit != '.') {
                allDigits.append(unit);
            }
        }
        int first = 0;
        while (first < allDigits.length() && allDigits.charAt(first) == '0') {
            first++;
        }
        if (first == allDigits.length()) {
            return Canonical.ZERO;
        }
        int last = allDigits.length();
        while (last > first && allDigits.charAt(last - 1) == '0') {
            last--;
        }
        final long explicitExponent = parseExponent(validLexeme, exponentMarker);
        final long exponent = (long) integerDigits - first + explicitExponent;
        return new Canonical(negative, allDigits.substring(first, last), exponent);
    }

    /**
     * Computes the deterministic hash used by JSON numbers.
     *
     * @param canonical the normalized decimal key
     * @return a hash equal for numerically equal lexemes
     * @throws NullPointerException if {@code canonical} is {@code null}
     */
    public static int hash(@NotNull final Canonical canonical) {
        Objects.requireNonNull(canonical, "canonical");
        final String digits = canonical.digits();
        final int magnitude = digits.length() <= 18
                ? digits.isEmpty() ? 0 : Long.hashCode(Long.parseLong(digits))
                : digits.hashCode();
        return hashParts(canonical.negative(), magnitude, canonical.exponent());
    }

    /**
     * Computes the same number hash directly from a signed long value.
     *
     * <p>Magnitudes with at most 18 significant digits use only primitive arithmetic. A 19-significant-digit magnitude
     * takes the string path because the canonical hash deliberately uses {@link String#hashCode()} for that case.
     *
     * @param value the exact integer value
     * @return the hash that {@code JsonNumber.of(value)} uses
     */
    public static int hashOfLong(final long value) {
        if (value == 0) {
            return hashParts(false, 0, 0);
        }
        if (value == Long.MIN_VALUE) {
            return hash(canonical(Long.toString(value)));
        }
        final boolean negative = value < 0;
        final long magnitude = negative ? -value : value;
        long significant = magnitude;
        while (significant % 10 == 0) {
            significant /= 10;
        }
        if (significant >= 1_000_000_000_000_000_000L) {
            return hash(canonical(Long.toString(value)));
        }
        long remaining = magnitude;
        long exponent = 0;
        while (remaining != 0) {
            remaining /= 10;
            exponent++;
        }
        return hashParts(negative, Long.hashCode(significant), exponent);
    }

    /**
     * Finalizes already normalized number fields into the public deterministic number hash.
     *
     * @param negative whether the non-zero value is negative
     * @param magnitudeHash hash of the normalized significant digits
     * @param exponent decimal position relative to the significant digits
     * @return the mixed number-domain hash
     */
    private static int hashParts(final boolean negative, final int magnitudeHash, final long exponent) {
        return fmix32(31 * (31 * magnitudeHash + Long.hashCode(exponent)) + (negative ? 1 : 0)) ^ NUMBER_SALT;
    }

    /**
     * Reports whether a UTF-16 unit is an ASCII decimal digit.
     *
     * @param unit the unit to classify
     * @return {@code true} for {@code '0'} through {@code '9'}
     */
    private static boolean isDigit(final char unit) {
        return unit >= '0' && unit <= '9';
    }

    /**
     * Parses the bounded exponent portion without constructing a substring.
     *
     * @param lexeme the complete validated lexeme
     * @param marker the exponent marker index, or the text length
     * @return the signed explicit exponent, or zero when absent
     */
    private static long parseExponent(@NotNull final String lexeme, final int marker) {
        if (marker == lexeme.length()) {
            return 0;
        }
        int index = marker + 1;
        boolean negative = false;
        if (lexeme.charAt(index) == '+' || lexeme.charAt(index) == '-') {
            negative = lexeme.charAt(index) == '-';
            index++;
        }
        long magnitude = 0;
        while (index < lexeme.length()) {
            magnitude = magnitude * 10 + lexeme.charAt(index) - '0';
            index++;
        }
        return negative ? -magnitude : magnitude;
    }

    /**
     * Applies an invertible 32-bit avalanche used by JSON container and number hashes.
     *
     * @param value the accumulated field hash
     * @return the mixed deterministic hash
     */
    private static int fmix32(final int value) {
        int mixed = value;
        mixed ^= mixed >>> 16;
        mixed *= 0x85ebca6b;
        mixed ^= mixed >>> 13;
        mixed *= 0xc2b2ae35;
        mixed ^= mixed >>> 16;
        return mixed;
    }

    /**
     * Represents an exact decimal as sign, trimmed significant digits and power-of-ten position.
     *
     * <p>The numeric value is {@code (negative ? -1 : 1) * 0.digits * 10^exponent}. Zero is represented only as a
     * non-negative empty digit sequence with exponent zero.
     *
     * @param negative whether the non-zero value is negative
     * @param digits significant decimal digits without leading or trailing zeroes
     * @param exponent decimal position relative to the start of {@code digits}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Canonical(boolean negative, @NotNull String digits, long exponent) {

        /**
         * Shared canonical zero.
         */
        private static final Canonical ZERO = new Canonical(false, "", 0);

        /**
         * Validates the normalized representation.
         *
         * @throws NullPointerException if {@code digits} is {@code null}
         * @throws IllegalArgumentException if zero has a sign or exponent, or non-zero digits are not normalized
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Canonical {
            Objects.requireNonNull(digits, "digits");
            if (digits.isEmpty()) {
                if (negative || exponent != 0) {
                    throw new IllegalArgumentException("canonical zero must be non-negative with exponent 0");
                }
            } else if (digits.charAt(0) == '0' || digits.charAt(digits.length() - 1) == '0') {
                throw new IllegalArgumentException("canonical digits must not start or end with zero");
            } else {
                for (int index = 0; index < digits.length(); index++) {
                    if (!isDigit(digits.charAt(index))) {
                        throw new IllegalArgumentException("canonical digits must contain only decimal digits");
                    }
                }
            }
        }

        /**
         * Reports whether the represented decimal has no fractional part.
         *
         * @return {@code true} for zero or when the decimal point follows all significant digits
         */
        public boolean isIntegral() {
            return this.digits.isEmpty() || this.exponent >= this.digits.length();
        }

        /**
         * Converts an integral canonical value to a signed long without rounding.
         *
         * @return the exact long value
         * @throws ArithmeticException if the value has a fractional part or lies outside the signed long range
         */
        public long longValueExact() {
            if (!this.isIntegral()) {
                throw new ArithmeticException("number has a fractional part");
            }
            if (this.digits.isEmpty()) {
                return 0;
            }
            if (this.exponent > 19) {
                throw new ArithmeticException("number is outside the long range");
            }
            long result = 0;
            try {
                for (int index = 0; index < this.exponent; index++) {
                    final int digit = index < this.digits.length() ? this.digits.charAt(index) - '0' : 0;
                    result = Math.subtractExact(Math.multiplyExact(result, 10), digit);
                }
                return this.negative ? result : Math.negateExact(result);
            } catch (final ArithmeticException exception) {
                throw new ArithmeticException("number is outside the long range");
            }
        }
    }
}
