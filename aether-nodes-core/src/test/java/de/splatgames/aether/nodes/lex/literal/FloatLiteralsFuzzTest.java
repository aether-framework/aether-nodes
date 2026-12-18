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

import java.util.regex.Pattern;

/**
 * Fuzzes floating-point decoding against independent grammar patterns and the validated JDK conversion.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FloatLiteralsFuzzTest {

    /**
     * Characters emphasized by the structured floating-point input generator.
     */
    private static final char[] ALPHABET =
            "0123456789.eEpPxX+-_abcdfABCDFNI ١".toCharArray();

    @FuzzTest
    @DisplayName("floating-point decoding matches strict decimal and hexadecimal reference grammars")
    void parseDoubleMatchesJdk(@NotNull final FuzzedDataProvider data) {
        final int separator = data.consumeBoolean() ? -1 : '_';
        final boolean allowHex = data.consumeBoolean();
        final StringBuilder generated = new StringBuilder(Math.min(data.remainingBytes() + 2, 256));
        if (data.consumeBoolean()) {
            generated.append(data.consumeBoolean() ? "0x" : "0X");
        }
        while (data.remainingBytes() > 0 && generated.length() < 256) {
            generated.append(data.consumeBoolean() ? data.pickValue(ALPHABET) : data.consumeChar());
        }
        final String text = generated.toString();
        final int start = data.consumeInt(0, text.length());
        final int end = data.consumeInt(start, text.length());
        final String slice = text.substring(start, end);
        final boolean hexadecimalPrefix = slice.length() >= 2
                && slice.charAt(0) == '0'
                && (slice.charAt(1) == 'x' || slice.charAt(1) == 'X');
        final boolean decimalShape = Pattern.matches(decimalGrammar(separator), slice);
        final boolean hexadecimalShape = allowHex && Pattern.matches(hexadecimalGrammar(separator), slice);

        final FloatResult result = FloatLiterals.parseDouble(text, start, end, separator, allowHex);
        if (hexadecimalPrefix && !allowHex) {
            if (!(result instanceof FloatResult.Malformed malformed)
                    || malformed.offset() != start
                    || malformed.problem() != FloatResult.Problem.HEX_NOT_ALLOWED) {
                throw new AssertionError("disabled hexadecimal prefix produced " + result);
            }
            return;
        }
        if (!decimalShape && !hexadecimalShape) {
            if (!(result instanceof FloatResult.Malformed malformed)) {
                throw new AssertionError("malformed reference spelling produced " + result);
            }
            if (malformed.offset() < start || malformed.offset() > end) {
                throw new AssertionError("malformed offset escaped the decoded range");
            }
            return;
        }

        final boolean hexadecimal = hexadecimalShape;
        final String stripped = stripSeparator(slice, separator);
        final double reference = Double.parseDouble(stripped);
        if (Double.isInfinite(reference)) {
            if (!result.equals(new FloatResult.OutOfRange(true, start))) {
                throw new AssertionError("overflow classification disagreed with Double.parseDouble");
            }
            return;
        }
        if (reference == 0.0 && hasNonZeroSignificand(stripped, hexadecimal)) {
            if (!result.equals(new FloatResult.OutOfRange(false, start))) {
                throw new AssertionError("underflow classification disagreed with the reference significand");
            }
            return;
        }
        if (!(result instanceof FloatResult.Value value)
                || Double.doubleToRawLongBits(value.value()) != Double.doubleToRawLongBits(reference)) {
            throw new AssertionError("finite value disagreed with Double.parseDouble");
        }
    }

    /**
     * Builds the independent strict decimal grammar for one separator setting.
     *
     * @param separator the separator character value or {@code -1}
     * @return a full-match regular expression
     */
    @NotNull
    private static String decimalGrammar(final int separator) {
        final String digits = digitRun("[0-9]", separator);
        return "(?:" + digits + "(?:\\.(?:" + digits + ")?)?|\\." + digits + ")"
                + "(?:[eE][+-]?" + digits + ")?";
    }

    /**
     * Builds the independent strict hexadecimal grammar for one separator setting.
     *
     * @param separator the separator character value or {@code -1}
     * @return a full-match regular expression
     */
    @NotNull
    private static String hexadecimalGrammar(final int separator) {
        final String hexDigits = digitRun("[0-9a-fA-F]", separator);
        final String exponentDigits = digitRun("[0-9]", separator);
        return "0[xX](?:" + hexDigits + "(?:\\.(?:" + hexDigits + ")?)?|\\." + hexDigits + ")"
                + "[pP][+-]?" + exponentDigits;
    }

    /**
     * Builds a non-empty digit run with optional single separators.
     *
     * @param digitClass the reference character class for one digit
     * @param separator the separator character value or {@code -1}
     * @return a regular-expression fragment for one digit run
     */
    @NotNull
    private static String digitRun(@NotNull final String digitClass, final int separator) {
        if (separator < 0) {
            return digitClass + '+';
        }
        return digitClass + "(?:" + Pattern.quote(String.valueOf((char) separator))
                + '?' + digitClass + ")*";
    }

    /**
     * Removes the configured separator before reference conversion.
     *
     * @param text the grammar-validated spelling
     * @param separator the separator character value or {@code -1}
     * @return the spelling without separator characters
     */
    @NotNull
    private static String stripSeparator(@NotNull final String text, final int separator) {
        if (separator < 0) {
            return text;
        }
        return text.replace(String.valueOf((char) separator), "");
    }

    /**
     * Reports whether the validated significand contains any digit with non-zero value.
     *
     * @param text the separator-free validated spelling
     * @param hexadecimal whether the spelling uses hexadecimal significand digits
     * @return {@code true} if at least one significand digit is non-zero
     */
    private static boolean hasNonZeroSignificand(@NotNull final String text, final boolean hexadecimal) {
        final int start = hexadecimal ? 2 : 0;
        for (int index = start; index < text.length(); index++) {
            final char character = text.charAt(index);
            if (character == (hexadecimal ? 'p' : 'e') || character == (hexadecimal ? 'P' : 'E')) {
                return false;
            }
            if ((character >= '1' && character <= '9')
                    || (hexadecimal && ((character >= 'a' && character <= 'f')
                    || (character >= 'A' && character <= 'F')))) {
                return true;
            }
        }
        return false;
    }
}
