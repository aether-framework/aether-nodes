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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies strict decimal and hexadecimal binary64 literal decoding.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FloatLiteralsTest {

    @Test
    @DisplayName("decimal grammar accepts both dot shapes and optional exponents")
    void decodesDecimalShapes() {
        assertAll(
                () -> assertThat(FloatLiterals.parseDouble("1.5", 0, 3, -1, false))
                        .isEqualTo(new FloatResult.Value(1.5)),
                () -> assertThat(FloatLiterals.parseDouble("1.", 0, 2, -1, false))
                        .isEqualTo(new FloatResult.Value(1.0)),
                () -> assertThat(FloatLiterals.parseDouble(".5", 0, 2, -1, false))
                        .isEqualTo(new FloatResult.Value(0.5)),
                () -> assertThat(FloatLiterals.parseDouble("1.e5", 0, 4, -1, false))
                        .isEqualTo(new FloatResult.Value(100_000.0)),
                () -> assertThat(FloatLiterals.parseDouble("1E1", 0, 3, -1, false))
                        .isEqualTo(new FloatResult.Value(10.0)));
    }

    @Test
    @DisplayName("a decimal spelling needs a significand digit and complete exponent digits")
    void rejectsIncompleteDecimalShapes() {
        assertAll(
                () -> assertThat(FloatLiterals.parseDouble(".", 0, 1, -1, false))
                        .isEqualTo(new FloatResult.Malformed(0, FloatResult.Problem.EMPTY)),
                () -> assertThat(FloatLiterals.parseDouble(".e5", 0, 3, -1, false))
                        .isEqualTo(new FloatResult.Malformed(0, FloatResult.Problem.EMPTY)),
                () -> assertThat(FloatLiterals.parseDouble("e5", 0, 2, -1, false))
                        .isEqualTo(new FloatResult.Malformed(0, FloatResult.Problem.EMPTY)),
                () -> assertThat(FloatLiterals.parseDouble("", 0, 0, -1, false))
                        .isEqualTo(new FloatResult.Malformed(0, FloatResult.Problem.EMPTY)),
                () -> assertThat(FloatLiterals.parseDouble("1e", 0, 2, -1, false))
                        .isEqualTo(new FloatResult.Malformed(1, FloatResult.Problem.MISSING_EXPONENT_DIGITS)),
                () -> assertThat(FloatLiterals.parseDouble("1e+", 0, 3, -1, false))
                        .isEqualTo(new FloatResult.Malformed(1, FloatResult.Problem.MISSING_EXPONENT_DIGITS)),
                () -> assertThat(FloatLiterals.parseDouble("1e+x", 0, 4, -1, false))
                        .isEqualTo(new FloatResult.Malformed(1, FloatResult.Problem.MISSING_EXPONENT_DIGITS)),
                () -> assertThat(FloatLiterals.parseDouble("1ex", 0, 3, -1, false))
                        .isEqualTo(new FloatResult.Malformed(1, FloatResult.Problem.MISSING_EXPONENT_DIGITS)),
                () -> assertThat(FloatLiterals.parseDouble("1e+-5", 0, 5, -1, false))
                        .isEqualTo(new FloatResult.Malformed(1, FloatResult.Problem.MISSING_EXPONENT_DIGITS)));
    }

    @Test
    @DisplayName("suffixes repeated punctuation signs whitespace and non-ASCII digits are rejected")
    void rejectsJdkExtensions() {
        assertAll(
                () -> assertThat(FloatLiterals.parseDouble("1.5d", 0, 4, -1, false))
                        .isEqualTo(new FloatResult.Malformed(3, FloatResult.Problem.INVALID_DIGIT)),
                () -> assertThat(FloatLiterals.parseDouble("1.5.", 0, 4, -1, false))
                        .isEqualTo(new FloatResult.Malformed(3, FloatResult.Problem.INVALID_DIGIT)),
                () -> assertThat(FloatLiterals.parseDouble("1e5e5", 0, 5, -1, false))
                        .isEqualTo(new FloatResult.Malformed(3, FloatResult.Problem.INVALID_DIGIT)),
                () -> assertThat(FloatLiterals.parseDouble("1e5.5", 0, 5, -1, false))
                        .isEqualTo(new FloatResult.Malformed(3, FloatResult.Problem.INVALID_DIGIT)),
                () -> assertThat(FloatLiterals.parseDouble("NaN", 0, 3, -1, false))
                        .isEqualTo(new FloatResult.Malformed(0, FloatResult.Problem.INVALID_DIGIT)),
                () -> assertThat(FloatLiterals.parseDouble("Infinity", 0, 8, -1, false))
                        .isEqualTo(new FloatResult.Malformed(0, FloatResult.Problem.INVALID_DIGIT)),
                () -> assertThat(FloatLiterals.parseDouble(" 1.5", 0, 4, -1, false))
                        .isEqualTo(new FloatResult.Malformed(0, FloatResult.Problem.INVALID_DIGIT)),
                () -> assertThat(FloatLiterals.parseDouble("+1", 0, 2, -1, false))
                        .isEqualTo(new FloatResult.Malformed(0, FloatResult.Problem.INVALID_DIGIT)),
                () -> assertThat(FloatLiterals.parseDouble("-1", 0, 2, -1, false))
                        .isEqualTo(new FloatResult.Malformed(0, FloatResult.Problem.INVALID_DIGIT)),
                () -> assertThat(FloatLiterals.parseDouble("١.5", 0, 3, -1, false))
                        .isEqualTo(new FloatResult.Malformed(0, FloatResult.Problem.INVALID_DIGIT)));
    }

    @Test
    @DisplayName("overflow underflow zero and subnormal results follow binary64 range semantics")
    void classifiesRangeEdges() {
        assertAll(
                () -> assertThat(FloatLiterals.parseDouble("1e400", 0, 5, -1, false))
                        .isEqualTo(new FloatResult.OutOfRange(true, 0)),
                () -> assertThat(FloatLiterals.parseDouble("1e-400", 0, 6, -1, false))
                        .isEqualTo(new FloatResult.OutOfRange(false, 0)),
                () -> assertThat(FloatLiterals.parseDouble("2e-324", 0, 6, -1, false))
                        .isEqualTo(new FloatResult.OutOfRange(false, 0)),
                () -> assertThat(FloatLiterals.parseDouble("0e-400", 0, 6, -1, false))
                        .isEqualTo(new FloatResult.Value(0.0)),
                () -> assertThat(FloatLiterals.parseDouble("0.0", 0, 3, -1, false))
                        .isEqualTo(new FloatResult.Value(0.0)),
                () -> assertThat(FloatLiterals.parseDouble("00.00e00", 0, 8, -1, false))
                        .isEqualTo(new FloatResult.Value(0.0)),
                () -> assertThat(FloatLiterals.parseDouble("0", 0, 1, -1, false))
                        .isEqualTo(new FloatResult.Value(0.0)),
                () -> assertThat(FloatLiterals.parseDouble("3e-324", 0, 6, -1, false))
                        .isEqualTo(new FloatResult.Value(Double.MIN_VALUE)),
                () -> assertThat(FloatLiterals.parseDouble("1.7976931348623157e308", 0, 22, -1, false))
                        .isEqualTo(new FloatResult.Value(Double.MAX_VALUE)),
                () -> assertThat(FloatLiterals.parseDouble("1.797693134862315808e308", 0, 24, -1, false))
                        .isEqualTo(new FloatResult.OutOfRange(true, 0)));
    }

    @Test
    @DisplayName("separators are validated independently in every decimal digit run")
    void decodesSeparatedDecimals() {
        assertAll(
                () -> assertThat(FloatLiterals.parseDouble("1_000.000_1", 0, 11, '_', false))
                        .isEqualTo(new FloatResult.Value(1000.0001)),
                () -> assertThat(FloatLiterals.parseDouble("1e1_0", 0, 5, '_', false))
                        .isEqualTo(new FloatResult.Value(1.0E10)),
                () -> assertThat(FloatLiterals.parseDouble("1_.5", 0, 4, '_', false))
                        .isEqualTo(new FloatResult.Malformed(1, FloatResult.Problem.MISPLACED_SEPARATOR)),
                () -> assertThat(FloatLiterals.parseDouble("1_e5", 0, 4, '_', false))
                        .isEqualTo(new FloatResult.Malformed(1, FloatResult.Problem.MISPLACED_SEPARATOR)),
                () -> assertThat(FloatLiterals.parseDouble("1._5", 0, 4, '_', false))
                        .isEqualTo(new FloatResult.Malformed(2, FloatResult.Problem.MISPLACED_SEPARATOR)),
                () -> assertThat(FloatLiterals.parseDouble("1e_5", 0, 4, '_', false))
                        .isEqualTo(new FloatResult.Malformed(2, FloatResult.Problem.MISPLACED_SEPARATOR)),
                () -> assertThat(FloatLiterals.parseDouble("1__0.5", 0, 6, '_', false))
                        .isEqualTo(new FloatResult.Malformed(2, FloatResult.Problem.MISPLACED_SEPARATOR)));
    }

    @Test
    @DisplayName("hexadecimal literals require permission digits and a binary exponent")
    void decodesHexadecimalShapes() {
        assertAll(
                () -> assertThat(FloatLiterals.parseDouble("0x1p3", 0, 5, -1, false))
                        .isEqualTo(new FloatResult.Malformed(0, FloatResult.Problem.HEX_NOT_ALLOWED)),
                () -> assertThat(FloatLiterals.parseDouble("0x", 0, 2, -1, false))
                        .isEqualTo(new FloatResult.Malformed(0, FloatResult.Problem.HEX_NOT_ALLOWED)),
                () -> assertThat(FloatLiterals.parseDouble("0x1p3", 0, 5, -1, true))
                        .isEqualTo(new FloatResult.Value(8.0)),
                () -> assertThat(FloatLiterals.parseDouble("0x1_0.8_0p1_0", 0, 13, '_', true))
                        .isEqualTo(new FloatResult.Value(16_896.0)),
                () -> assertThat(FloatLiterals.parseDouble("0x_1p0", 0, 6, '_', true))
                        .isEqualTo(new FloatResult.Malformed(2, FloatResult.Problem.MISPLACED_SEPARATOR)),
                () -> assertThat(FloatLiterals.parseDouble("0_x1p0", 0, 6, '_', true))
                        .isEqualTo(new FloatResult.Malformed(1, FloatResult.Problem.MISPLACED_SEPARATOR)),
                () -> assertThat(FloatLiterals.parseDouble("0x1.8", 0, 5, -1, true))
                        .isEqualTo(new FloatResult.Malformed(5, FloatResult.Problem.MISSING_EXPONENT_DIGITS)),
                () -> assertThat(FloatLiterals.parseDouble("0x1e5", 0, 5, -1, true))
                        .isEqualTo(new FloatResult.Malformed(5, FloatResult.Problem.MISSING_EXPONENT_DIGITS)),
                () -> assertThat(FloatLiterals.parseDouble("0x", 0, 2, -1, true))
                        .isEqualTo(new FloatResult.Malformed(0, FloatResult.Problem.EMPTY)),
                () -> assertThat(FloatLiterals.parseDouble("0x.p1", 0, 5, -1, true))
                        .isEqualTo(new FloatResult.Malformed(0, FloatResult.Problem.EMPTY)),
                () -> assertThat(FloatLiterals.parseDouble("0x.8p1", 0, 6, -1, true))
                        .isEqualTo(new FloatResult.Value(1.0)),
                () -> assertThat(FloatLiterals.parseDouble("0x1.p1", 0, 6, -1, true))
                        .isEqualTo(new FloatResult.Value(2.0)),
                () -> assertThat(FloatLiterals.parseDouble("0X1P-1074", 0, 9, -1, true))
                        .isEqualTo(new FloatResult.Value(Double.MIN_VALUE)),
                () -> assertThat(FloatLiterals.parseDouble("0x1.8p-1075", 0, 11, -1, true))
                        .isEqualTo(new FloatResult.Value(Double.MIN_VALUE)),
                () -> assertThat(FloatLiterals.parseDouble("0x1p-1075", 0, 9, -1, true))
                        .isEqualTo(new FloatResult.OutOfRange(false, 0)));
    }

    @Test
    @DisplayName("sub-ranges preserve absolute problem and range offsets")
    void decodesSubRanges() {
        assertAll(
                () -> assertThat(FloatLiterals.parseDouble("v:1e400;", 2, 7, -1, false))
                        .isEqualTo(new FloatResult.OutOfRange(true, 2)),
                () -> assertThat(FloatLiterals.parseDouble("v:1e;", 2, 4, -1, false))
                        .isEqualTo(new FloatResult.Malformed(3, FloatResult.Problem.MISSING_EXPONENT_DIGITS)),
                () -> assertThat(FloatLiterals.parseDouble("1_2.5", 2, 5, '_', false))
                        .isEqualTo(new FloatResult.Value(2.5)),
                () -> assertThat(FloatLiterals.parseDouble("1_2.5", 1, 5, '_', false))
                        .isEqualTo(new FloatResult.Malformed(1, FloatResult.Problem.MISPLACED_SEPARATOR)));
    }

    @Test
    @DisplayName("large validated spellings remain decodable without exponent parser failures")
    void decodesLargeSpellings() {
        final String balanced = "1" + "0".repeat(400) + "e-400";
        final String hugeExponent = "1e" + "9".repeat(10_000);

        assertAll(
                () -> assertThat(FloatLiterals.parseDouble(balanced, 0, balanced.length(), -1, false))
                        .isEqualTo(new FloatResult.Value(1.0)),
                () -> assertThat(FloatLiterals.parseDouble(hugeExponent, 0, hugeExponent.length(), -1, false))
                        .isEqualTo(new FloatResult.OutOfRange(true, 0)));
    }

    @Test
    @DisplayName("API misuse is rejected while permitted punctuation separators remain usable")
    void validatesArguments() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> FloatLiterals.parseDouble(null, -1, 2, '.', false))
                        .withMessage("text"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> FloatLiterals.parseDouble("1", 1, 0, -1, false))
                        .withMessage("Range [1, 0) out of bounds for length 1"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> FloatLiterals.parseDouble("1", 0, 2, -1, false))
                        .withMessage("Range [0, 2) out of bounds for length 1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> FloatLiterals.parseDouble("1", 0, 1, '.', false))
                        .withMessage("separator must be -1 or a character other than an ASCII letter, ASCII digit, "
                                + "'.', '+', '-' or surrogate: 46"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> FloatLiterals.parseDouble("1", 0, 1, '+', false))
                        .withMessage("separator must be -1 or a character other than an ASCII letter, ASCII digit, "
                                + "'.', '+', '-' or surrogate: 43"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> FloatLiterals.parseDouble("1", 0, 1, '-', false))
                        .withMessage("separator must be -1 or a character other than an ASCII letter, ASCII digit, "
                                + "'.', '+', '-' or surrogate: 45"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> FloatLiterals.parseDouble("1", 0, 1, 'e', false))
                        .withMessage("separator must be -1 or a character other than an ASCII letter, ASCII digit, "
                                + "'.', '+', '-' or surrogate: 101"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> FloatLiterals.parseDouble("1", 0, 1, '5', false))
                        .withMessage("separator must be -1 or a character other than an ASCII letter, ASCII digit, "
                                + "'.', '+', '-' or surrogate: 53"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> FloatLiterals.parseDouble("1", 0, 1, 0xD800, false))
                        .withMessage("separator must be -1 or a character other than an ASCII letter, ASCII digit, "
                                + "'.', '+', '-' or surrogate: 55296"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> FloatLiterals.parseDouble("1", 0, 1, -2, false))
                        .withMessage("separator must be -1 or a character other than an ASCII letter, ASCII digit, "
                                + "'.', '+', '-' or surrogate: -2"),
                () -> assertThat(FloatLiterals.parseDouble("1_0", 0, 3, '_', false))
                        .isEqualTo(new FloatResult.Value(10.0)),
                () -> assertThat(FloatLiterals.parseDouble("1'0", 0, 3, '\'', false))
                        .isEqualTo(new FloatResult.Value(10.0)),
                () -> assertThat(FloatLiterals.parseDouble("1 0", 0, 3, ' ', false))
                        .isEqualTo(new FloatResult.Value(10.0)));
    }
}
