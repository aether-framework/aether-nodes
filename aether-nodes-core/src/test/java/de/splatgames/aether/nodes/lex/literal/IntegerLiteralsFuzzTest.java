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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.math.BigInteger;
import java.util.regex.Pattern;

/**
 * Fuzzes integer decoding against an independent regular-expression grammar and {@link BigInteger} arithmetic.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IntegerLiteralsFuzzTest {

    /**
     * Characters emphasized by the structured integer input generator.
     */
    private static final char[] ALPHABET =
            "0123456789abcdefxyzABCDEFXYZ_'+- .١１😀￿".toCharArray();

    /**
     * Lower-case base-36 digits used only to construct the reference grammar.
     */
    private static final String REFERENCE_DIGITS = "0123456789abcdefghijklmnopqrstuvwxyz";

    @FuzzTest
    @DisplayName("bounded integer decoding matches a regular-expression grammar and arbitrary-precision reference")
    void parseLongMatchesBigInteger(@NotNull final FuzzedDataProvider data) {
        final int radix = data.consumeInt(2, 36);
        final int[] separators = {-1, '_', '\''};
        final int separator = separators[data.consumeInt(0, separators.length - 1)];
        final boolean unsigned = data.consumeBoolean();
        final StringBuilder generated = new StringBuilder(Math.min(data.remainingBytes(), 256));
        while (data.remainingBytes() > 0 && generated.length() < 256) {
            generated.append(data.consumeBoolean() ? data.pickValue(ALPHABET) : data.consumeChar());
        }
        final String text = generated.toString();
        final int start = data.consumeInt(0, text.length());
        final int end = data.consumeInt(start, text.length());
        final String slice = text.substring(start, end);
        final Pattern grammar = Pattern.compile(referenceGrammar(radix, separator));
        final boolean wellFormed = grammar.matcher(slice).matches();

        final IntegerResult bounded = IntegerLiterals.parseLong(text, start, end, radix, separator, unsigned);
        final BigIntegerResult arbitrary = IntegerLiterals.parseBig(text, start, end, radix, separator, 100_000);
        if (!wellFormed) {
            if (!(bounded instanceof IntegerResult.Malformed malformed)) {
                throw new AssertionError("malformed reference spelling produced " + bounded);
            }
            if (!(arbitrary instanceof BigIntegerResult.Malformed bigMalformed)) {
                throw new AssertionError("malformed reference spelling produced big result " + arbitrary);
            }
            if (slice.isEmpty()) {
                if (malformed.offset() != start || malformed.problem() != IntegerResult.Problem.EMPTY) {
                    throw new AssertionError("empty slice produced the wrong malformed result");
                }
            } else if (malformed.offset() < start || malformed.offset() >= end
                    || malformed.problem() == IntegerResult.Problem.EMPTY) {
                throw new AssertionError("malformed result offset or problem escaped the non-empty slice");
            }
            if (bigMalformed.offset() != malformed.offset() || bigMalformed.problem() != malformed.problem()) {
                throw new AssertionError("bounded and arbitrary decoders disagreed on malformed input");
            }
            return;
        }

        final String stripped = stripSeparator(slice, separator);
        final BigInteger reference = new BigInteger(stripped, radix);
        final BigInteger maximum = unsigned
                ? BigInteger.ONE.shiftLeft(Long.SIZE).subtract(BigInteger.ONE)
                : BigInteger.valueOf(Long.MAX_VALUE);
        if (reference.compareTo(maximum) <= 0) {
            if (!(bounded instanceof IntegerResult.Value value) || value.bits() != reference.longValue()) {
                throw new AssertionError("in-range value disagreed with BigInteger");
            }
        } else {
            if (!(bounded instanceof IntegerResult.Overflow overflow)) {
                throw new AssertionError("out-of-range value did not overflow");
            }
            final BigInteger overflowingPrefix = new BigInteger(
                    stripSeparator(text.substring(start, overflow.offset() + 1), separator), radix);
            final String priorText = stripSeparator(text.substring(start, overflow.offset()), separator);
            final BigInteger priorPrefix = priorText.isEmpty() ? BigInteger.ZERO : new BigInteger(priorText, radix);
            if (overflowingPrefix.compareTo(maximum) <= 0 || priorPrefix.compareTo(maximum) > 0) {
                throw new AssertionError("overflow offset did not identify the first overflowing digit");
            }
        }

        if (!(arbitrary instanceof BigIntegerResult.Value value) || !value.value().equals(reference)) {
            throw new AssertionError("arbitrary-precision decoder disagreed with BigInteger");
        }
    }

    /**
     * Builds the independent accepted-shape pattern for one radix and optional separator.
     *
     * @param radix the radix from two through 36
     * @param separator the separator character value or {@code -1}
     * @return a full-match regular expression for the integer grammar
     */
    @NotNull
    private static String referenceGrammar(final int radix, final int separator) {
        final StringBuilder digitClass = new StringBuilder("[");
        for (int value = 0; value < radix; value++) {
            final char lower = REFERENCE_DIGITS.charAt(value);
            digitClass.append(lower);
            if (lower >= 'a') {
                digitClass.append(Character.toUpperCase(lower));
            }
        }
        digitClass.append(']');
        final String digit = digitClass.toString();
        if (separator < 0) {
            return digit + '+';
        }
        return digit + "(?:" + Pattern.quote(String.valueOf((char) separator)) + '?' + digit + ")*";
    }

    /**
     * Removes the configured separator for the independent numeric conversion.
     *
     * @param text the validated spelling or prefix
     * @param separator the separator character value or {@code -1}
     * @return {@code text} without the configured separator
     */
    @NotNull
    private static String stripSeparator(@NotNull final String text, final int separator) {
        if (separator < 0) {
            return text;
        }
        return text.replace(String.valueOf((char) separator), "");
    }
}
