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

import java.math.BigInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies strict bounded and arbitrary-precision integer literal decoding.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IntegerLiteralsTest {

    @Test
    @DisplayName("signed and unsigned decimal boundaries report the first overflowing digit")
    void decodesDecimalBoundaries() {
        assertAll(
                () -> assertThat(IntegerLiterals.parseLong("9223372036854775807", 0, 19, 10, -1, false))
                        .isEqualTo(new IntegerResult.Value(9_223_372_036_854_775_807L)),
                () -> assertThat(IntegerLiterals.parseLong("9223372036854775808", 0, 19, 10, -1, false))
                        .isEqualTo(new IntegerResult.Overflow(18)),
                () -> assertThat(IntegerLiterals.parseLong("9223372036854775808", 0, 19, 10, -1, true))
                        .isEqualTo(new IntegerResult.Value(Long.MIN_VALUE)),
                () -> assertThat(IntegerLiterals.parseLong("18446744073709551615", 0, 20, 10, -1, true))
                        .isEqualTo(new IntegerResult.Value(-1L)),
                () -> assertThat(IntegerLiterals.parseLong("18446744073709551616", 0, 20, 10, -1, true))
                        .isEqualTo(new IntegerResult.Overflow(19)));
    }

    @Test
    @DisplayName("binary hexadecimal and base-36 boundaries use their selected target range")
    void decodesOtherRadices() {
        final String signedBinaryMaximum = "1".repeat(63);
        final String unsignedBinaryMaximum = "1".repeat(64);

        assertAll(
                () -> assertThat(IntegerLiterals.parseLong("ff", 0, 2, 16, -1, false))
                        .isEqualTo(new IntegerResult.Value(255L)),
                () -> assertThat(IntegerLiterals.parseLong("FF", 0, 2, 16, -1, false))
                        .isEqualTo(new IntegerResult.Value(255L)),
                () -> assertThat(IntegerLiterals.parseLong("7fffffffffffffff", 0, 16, 16, -1, false))
                        .isEqualTo(new IntegerResult.Value(Long.MAX_VALUE)),
                () -> assertThat(IntegerLiterals.parseLong("8000000000000000", 0, 16, 16, -1, false))
                        .isEqualTo(new IntegerResult.Overflow(15)),
                () -> assertThat(IntegerLiterals.parseLong("ffffffffffffffff", 0, 16, 16, -1, true))
                        .isEqualTo(new IntegerResult.Value(-1L)),
                () -> assertThat(IntegerLiterals.parseLong("10000000000000000", 0, 17, 16, -1, true))
                        .isEqualTo(new IntegerResult.Overflow(16)),
                () -> assertThat(IntegerLiterals.parseLong(signedBinaryMaximum, 0, 63, 2, -1, false))
                        .isEqualTo(new IntegerResult.Value(Long.MAX_VALUE)),
                () -> assertThat(IntegerLiterals.parseLong(signedBinaryMaximum + "1", 0, 64, 2, -1, false))
                        .isEqualTo(new IntegerResult.Overflow(63)),
                () -> assertThat(IntegerLiterals.parseLong(unsignedBinaryMaximum, 0, 64, 2, -1, true))
                        .isEqualTo(new IntegerResult.Value(-1L)),
                () -> assertThat(IntegerLiterals.parseLong(unsignedBinaryMaximum + "1", 0, 65, 2, -1, true))
                        .isEqualTo(new IntegerResult.Overflow(64)),
                () -> assertThat(IntegerLiterals.parseLong("1y2p0ij32e8e7", 0, 13, 36, -1, false))
                        .isEqualTo(new IntegerResult.Value(Long.MAX_VALUE)),
                () -> assertThat(IntegerLiterals.parseLong("1y2p0ij32e8e8", 0, 13, 36, -1, false))
                        .isEqualTo(new IntegerResult.Overflow(12)),
                () -> assertThat(IntegerLiterals.parseLong("3w5e11264sgsf", 0, 13, 36, -1, true))
                        .isEqualTo(new IntegerResult.Value(-1L)),
                () -> assertThat(IntegerLiterals.parseLong("3w5e11264sgsg", 0, 13, 36, -1, true))
                        .isEqualTo(new IntegerResult.Overflow(12)));
    }

    @Test
    @DisplayName("the first grammar problem wins over an earlier overflow")
    void givesMalformationPrecedence() {
        assertAll(
                () -> assertThat(IntegerLiterals.parseLong("99999999999999999999x", 0, 21, 10, -1, false))
                        .isEqualTo(new IntegerResult.Malformed(20, IntegerResult.Problem.INVALID_DIGIT)),
                () -> assertThat(IntegerLiterals.parseLong("9223372036854775808_", 0, 20, 10, '_', false))
                        .isEqualTo(new IntegerResult.Malformed(19, IntegerResult.Problem.MISPLACED_SEPARATOR)),
                () -> assertThat(IntegerLiterals.parseLong("12a", 0, 3, 10, -1, false))
                        .isEqualTo(new IntegerResult.Malformed(2, IntegerResult.Problem.INVALID_DIGIT)));
    }

    @Test
    @DisplayName("only ASCII digits and configured singly placed separators are accepted")
    void enforcesStrictGrammar() {
        assertAll(
                () -> assertThat(IntegerLiterals.parseLong("", 0, 0, 10, -1, false))
                        .isEqualTo(new IntegerResult.Malformed(0, IntegerResult.Problem.EMPTY)),
                () -> assertThat(IntegerLiterals.parseLong("١٢", 0, 2, 10, -1, false))
                        .isEqualTo(new IntegerResult.Malformed(0, IntegerResult.Problem.INVALID_DIGIT)),
                () -> assertThat(IntegerLiterals.parseLong("１２", 0, 2, 10, -1, false))
                        .isEqualTo(new IntegerResult.Malformed(0, IntegerResult.Problem.INVALID_DIGIT)),
                () -> assertThat(IntegerLiterals.parseLong("+5", 0, 2, 10, -1, false))
                        .isEqualTo(new IntegerResult.Malformed(0, IntegerResult.Problem.INVALID_DIGIT)),
                () -> assertThat(IntegerLiterals.parseLong(" 5", 0, 2, 10, -1, false))
                        .isEqualTo(new IntegerResult.Malformed(0, IntegerResult.Problem.INVALID_DIGIT)),
                () -> assertThat(IntegerLiterals.parseLong("1__0", 0, 4, 10, '_', false))
                        .isEqualTo(new IntegerResult.Malformed(2, IntegerResult.Problem.MISPLACED_SEPARATOR)),
                () -> assertThat(IntegerLiterals.parseLong("_1", 0, 2, 10, '_', false))
                        .isEqualTo(new IntegerResult.Malformed(0, IntegerResult.Problem.MISPLACED_SEPARATOR)),
                () -> assertThat(IntegerLiterals.parseLong("_", 0, 1, 10, '_', false))
                        .isEqualTo(new IntegerResult.Malformed(0, IntegerResult.Problem.MISPLACED_SEPARATOR)),
                () -> assertThat(IntegerLiterals.parseLong("__", 0, 2, 10, '_', false))
                        .isEqualTo(new IntegerResult.Malformed(0, IntegerResult.Problem.MISPLACED_SEPARATOR)),
                () -> assertThat(IntegerLiterals.parseLong("1_", 0, 2, 10, '_', false))
                        .isEqualTo(new IntegerResult.Malformed(1, IntegerResult.Problem.MISPLACED_SEPARATOR)),
                () -> assertThat(IntegerLiterals.parseLong("1_x", 0, 3, 10, '_', false))
                        .isEqualTo(new IntegerResult.Malformed(1, IntegerResult.Problem.MISPLACED_SEPARATOR)),
                () -> assertThat(IntegerLiterals.parseLong("1_000_000", 0, 9, 10, '_', false))
                        .isEqualTo(new IntegerResult.Value(1_000_000L)),
                () -> assertThat(IntegerLiterals.parseLong("1'000", 0, 5, 10, '\'', false))
                        .isEqualTo(new IntegerResult.Value(1_000L)),
                () -> assertThat(IntegerLiterals.parseLong("fg", 0, 2, 16, -1, false))
                        .isEqualTo(new IntegerResult.Malformed(1, IntegerResult.Problem.INVALID_DIGIT)),
                () -> assertThat(IntegerLiterals.parseLong("12", 0, 2, 2, -1, false))
                        .isEqualTo(new IntegerResult.Malformed(1, IntegerResult.Problem.INVALID_DIGIT)),
                () -> assertThat(IntegerLiterals.parseLong("￿", 0, 1, 10, -1, false))
                        .isEqualTo(new IntegerResult.Malformed(0, IntegerResult.Problem.INVALID_DIGIT)),
                () -> assertThat(IntegerLiterals.parseLong("1.2", 0, 3, 10, '.', false))
                        .isEqualTo(new IntegerResult.Value(12L)));
    }

    @Test
    @DisplayName("leading zeros do not overflow and sub-ranges preserve absolute offsets")
    void decodesSubRangesAndLeadingZeros() {
        final String zeroPadded = "0".repeat(30) + "9223372036854775807";
        final String source = "x=12_3a";

        assertAll(
                () -> assertThat(IntegerLiterals.parseLong(zeroPadded, 0, zeroPadded.length(), 10, -1, false))
                        .isEqualTo(new IntegerResult.Value(Long.MAX_VALUE)),
                () -> assertThat(IntegerLiterals.parseLong(source, 2, 6, 10, '_', false))
                        .isEqualTo(new IntegerResult.Value(123L)),
                () -> assertThat(IntegerLiterals.parseLong(source, 2, 7, 10, '_', false))
                        .isEqualTo(new IntegerResult.Malformed(6, IntegerResult.Problem.INVALID_DIGIT)),
                () -> assertThat(IntegerLiterals.parseLong(source, 2, 2, 10, '_', false))
                        .isEqualTo(new IntegerResult.Malformed(2, IntegerResult.Problem.EMPTY)),
                () -> assertThat(IntegerLiterals.parseLong("1_2", 1, 3, 10, '_', false))
                        .isEqualTo(new IntegerResult.Malformed(1, IntegerResult.Problem.MISPLACED_SEPARATOR)),
                () -> assertThat(IntegerLiterals.parseLong("1_2", 0, 2, 10, '_', false))
                        .isEqualTo(new IntegerResult.Malformed(1, IntegerResult.Problem.MISPLACED_SEPARATOR)));
    }

    @Test
    @DisplayName("arbitrary-precision decoding preserves large values and counts digits rather than separators")
    void decodesBigIntegers() {
        assertAll(
                () -> assertThat(IntegerLiterals.parseBig(
                                "123456789012345678901234567890", 0, 30, 10, '_', 100_000))
                        .isEqualTo(new BigIntegerResult.Value(new BigInteger("123456789012345678901234567890"))),
                () -> assertThat(IntegerLiterals.parseBig(
                                "123_456_789_012_345_678_901", 0, 27, 10, '_', 64))
                        .isEqualTo(new BigIntegerResult.Value(new BigInteger("123456789012345678901"))),
                () -> assertThat(IntegerLiterals.parseBig("1_000", 0, 5, 10, '_', 3))
                        .isEqualTo(new BigIntegerResult.Overflow(4)),
                () -> assertThat(IntegerLiterals.parseBig("1_000", 0, 5, 10, '_', 4))
                        .isEqualTo(new BigIntegerResult.Value(BigInteger.valueOf(1_000L))),
                () -> assertThat(IntegerLiterals.parseBig("0000", 0, 4, 10, -1, 3))
                        .isEqualTo(new BigIntegerResult.Overflow(3)),
                () -> assertThat(IntegerLiterals.parseBig("", 0, 0, 10, -1, 1))
                        .isEqualTo(new BigIntegerResult.Malformed(0, IntegerResult.Problem.EMPTY)),
                () -> assertThat(IntegerLiterals.parseBig("12a", 0, 3, 10, -1, 1))
                        .isEqualTo(new BigIntegerResult.Malformed(2, IntegerResult.Problem.INVALID_DIGIT)),
                () -> assertThat(IntegerLiterals.parseBig("9223372036854775808", 0, 19, 10, -1, 19))
                        .isEqualTo(new BigIntegerResult.Value(new BigInteger("9223372036854775808"))),
                () -> assertThat(IntegerLiterals.parseBig("ffffffffffffffffffff", 0, 20, 16, -1, 20))
                        .isEqualTo(new BigIntegerResult.Value(new BigInteger("1208925819614629174706175"))));
    }

    @Test
    @DisplayName("the maximum arbitrary-precision digit bound is accepted and one excess digit reports overflow")
    void enforcesMaximumBigIntegerDigits() {
        final String atLimit = "7".repeat(IntegerLiterals.MAX_BIG_DIGITS);
        final BigIntegerResult result = IntegerLiterals.parseBig(
                atLimit, 0, atLimit.length(), 10, -1, IntegerLiterals.MAX_BIG_DIGITS);

        assertAll(
                () -> assertThat(result).isInstanceOf(BigIntegerResult.Value.class),
                () -> assertThat(((BigIntegerResult.Value) result).value().toString()).isEqualTo(atLimit),
                () -> assertThat(IntegerLiterals.parseBig(
                                atLimit + "7", 0, atLimit.length() + 1, 10, -1,
                                IntegerLiterals.MAX_BIG_DIGITS))
                        .isEqualTo(new BigIntegerResult.Overflow(IntegerLiterals.MAX_BIG_DIGITS)));
    }

    @Test
    @DisplayName("API misuse is rejected in documented validation order")
    void validatesArguments() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> IntegerLiterals.parseLong(null, -1, 5, 1, 'a', false))
                        .withMessage("text"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> IntegerLiterals.parseLong("12", 1, 0, 10, -1, false))
                        .withMessage("Range [1, 0) out of bounds for length 2"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> IntegerLiterals.parseLong("12", 0, 3, 10, -1, false))
                        .withMessage("Range [0, 3) out of bounds for length 2"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> IntegerLiterals.parseLong("12", 0, 2, 1, -1, false))
                        .withMessage("radix must be between 2 and 36: 1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> IntegerLiterals.parseLong("12", 0, 2, 37, -1, false))
                        .withMessage("radix must be between 2 and 36: 37"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> IntegerLiterals.parseLong("12", 0, 2, 10, 'a', false))
                        .withMessage("separator must be -1 or a character other than an ASCII letter, "
                                + "ASCII digit or surrogate: 97"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> IntegerLiterals.parseLong("12", 0, 2, 10, '0', false))
                        .withMessage("separator must be -1 or a character other than an ASCII letter, "
                                + "ASCII digit or surrogate: 48"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> IntegerLiterals.parseLong("12", 0, 2, 10, 'Z', false))
                        .withMessage("separator must be -1 or a character other than an ASCII letter, "
                                + "ASCII digit or surrogate: 90"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> IntegerLiterals.parseLong("12", 0, 2, 10, -2, false))
                        .withMessage("separator must be -1 or a character other than an ASCII letter, "
                                + "ASCII digit or surrogate: -2"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> IntegerLiterals.parseLong("12", 0, 2, 10, 0x10000, false))
                        .withMessage("separator must be -1 or a character other than an ASCII letter, "
                                + "ASCII digit or surrogate: 65536"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> IntegerLiterals.parseLong("12", 0, 2, 10, 0xD800, false))
                        .withMessage("separator must be -1 or a character other than an ASCII letter, "
                                + "ASCII digit or surrogate: 55296"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> IntegerLiterals.parseBig(null, -1, 5, 1, 'a', 0))
                        .withMessage("text"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> IntegerLiterals.parseBig("1", 0, 2, 1, 'a', 0))
                        .withMessage("Range [0, 2) out of bounds for length 1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> IntegerLiterals.parseBig("1", 0, 1, 1, 'a', 0))
                        .withMessage("radix must be between 2 and 36: 1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> IntegerLiterals.parseBig("1", 0, 1, 10, 'a', 0))
                        .withMessage("separator must be -1 or a character other than an ASCII letter, "
                                + "ASCII digit or surrogate: 97"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> IntegerLiterals.parseBig("1", 0, 1, 10, -1, 0))
                        .withMessage("maxDigits must be between 1 and 100000: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> IntegerLiterals.parseBig("1", 0, 1, 10, -1, 100_001))
                        .withMessage("maxDigits must be between 1 and 100000: 100001"),
                () -> assertThat(IntegerLiterals.parseLong("1", 0, 1, 2, -1, false))
                        .isEqualTo(new IntegerResult.Value(1L)),
                () -> assertThat(IntegerLiterals.parseLong("z", 0, 1, 36, -1, false))
                        .isEqualTo(new IntegerResult.Value(35L)),
                () -> assertThat(IntegerLiterals.parseBig("1", 0, 1, 10, -1, 1))
                        .isEqualTo(new BigIntegerResult.Value(BigInteger.ONE)),
                () -> assertThat(IntegerLiterals.parseBig(
                                "1", 0, 1, 10, -1, IntegerLiterals.MAX_BIG_DIGITS))
                        .isEqualTo(new BigIntegerResult.Value(BigInteger.ONE)));
    }
}
