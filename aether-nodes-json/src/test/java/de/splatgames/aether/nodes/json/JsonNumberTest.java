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

package de.splatgames.aether.nodes.json;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies lossless number construction, equality, hashing, and explicit conversions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonNumberTest {

    @Test
    @DisplayName("retains lexemes while equality and hashing use exact decimal value")
    void retainsLexemesAndComparesNumerically() {
        final JsonNumber scientific = JsonNumber.parse("1E+2");
        final JsonNumber plain = JsonNumber.parse("100");
        assertAll(
                () -> assertThat(scientific.lexeme()).isEqualTo("1E+2"),
                () -> assertThat(scientific).isEqualTo(plain),
                () -> assertThat(scientific.hashCode()).isEqualTo(plain.hashCode()),
                () -> assertThat(JsonNumber.parse("1.0")).isEqualTo(JsonNumber.of(1L)),
                () -> assertThat(JsonNumber.parse("-0")).isEqualTo(JsonNumber.of(0L)),
                () -> assertThat(JsonNumber.parse("123.40e2")).isEqualTo(JsonNumber.parse("12340")));
    }

    @Test
    @DisplayName("converts integral boundary values exactly without rounding")
    void convertsIntegralBoundaries() {
        assertAll(
                () -> assertThat(JsonNumber.parse("9223372036854775807").longValueExact())
                        .isEqualTo(Long.MAX_VALUE),
                () -> assertThat(JsonNumber.parse("-9223372036854775808").longValueExact())
                        .isEqualTo(Long.MIN_VALUE),
                () -> assertThat(JsonNumber.parse("1.0").longValueExact()).isEqualTo(1),
                () -> assertThat(JsonNumber.parse("1e2").longValueExact()).isEqualTo(100),
                () -> assertThat(JsonNumber.parse("120e-1").longValueExact()).isEqualTo(12),
                () -> assertThat(JsonNumber.parse("-2147483648").intValueExact()).isEqualTo(Integer.MIN_VALUE));
        assertThatExceptionOfType(ArithmeticException.class)
                .isThrownBy(() -> JsonNumber.parse("9223372036854775808").longValueExact());
        assertThatExceptionOfType(ArithmeticException.class)
                .isThrownBy(() -> JsonNumber.parse("1.5").longValueExact());
        assertThatExceptionOfType(ArithmeticException.class)
                .isThrownBy(() -> JsonNumber.parse("12e-1").longValueExact());
        assertThatExceptionOfType(ArithmeticException.class)
                .isThrownBy(() -> JsonNumber.parse("2147483648").intValueExact());
    }

    @Test
    @DisplayName("large exponents remain exact and fail fast for bounded integer conversion")
    void handlesLargeExponents() {
        final JsonNumber large = JsonNumber.parse("1e999999999");
        assertAll(
                () -> assertThat(large.isIntegral()).isTrue(),
                () -> assertThat(large.doubleValue()).isEqualTo(Double.POSITIVE_INFINITY),
                () -> assertThat(large.bigDecimalValue().scale()).isEqualTo(-999_999_999),
                () -> assertThat(large).isEqualTo(JsonNumber.parse("10e999999998")),
                () -> assertThat(JsonNumber.parse("1e-999999999").bigDecimalValue().scale())
                        .isEqualTo(999_999_999),
                () -> assertThat(JsonNumber.parse("1e0000000000000001"))
                        .isEqualTo(JsonNumber.parse("10")));
        assertThatExceptionOfType(ArithmeticException.class).isThrownBy(large::longValueExact)
                .withMessage("JSON number 1e999999999 is outside the long range");
    }

    @Test
    @DisplayName("double and decimal factories preserve their specified text")
    void createsFromDoubleAndBigDecimal() {
        assertAll(
                () -> assertThat(JsonNumber.of(1.0).lexeme()).isEqualTo("1.0"),
                () -> assertThat(JsonNumber.of(-0.0).lexeme()).isEqualTo("-0.0"),
                () -> assertThat(JsonNumber.of(1e21).lexeme()).isEqualTo("1.0E21"),
                () -> assertThat(JsonNumber.of(new BigDecimal("1E+3")).lexeme()).isEqualTo("1E+3"),
                () -> assertThat(JsonNumber.parse("9007199254740993").doubleValue())
                        .isEqualTo(9.007199254740992E15));
        assertThatIllegalArgumentException().isThrownBy(() -> JsonNumber.of(Double.NaN));
        assertThatIllegalArgumentException().isThrownBy(() -> JsonNumber.of(Double.POSITIVE_INFINITY));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> JsonNumber.of(new BigDecimal(BigInteger.ONE, -1_000_000_000)));
    }

    @Test
    @DisplayName("direct parse rejects malformed grammar with an actionable exact reason")
    void rejectsMalformedLexemes() {
        assertThatIllegalArgumentException().isThrownBy(() -> JsonNumber.parse("01"))
                .withMessage("invalid JSON number 01: leading zeros are not allowed");
        assertThatNullPointerException().isThrownBy(() -> JsonNumber.parse(null)).withMessage("lexeme");
        assertThatNullPointerException().isThrownBy(() -> JsonNumber.of((BigDecimal) null)).withMessage("value");
    }

    @Test
    @DisplayName("very large integers retain exact text through write and reject signed long conversion")
    void preservesUnsignedLongMaximum() {
        final JsonNumber value = JsonNumber.parse("18446744073709551615");
        assertThat(value.toJson()).isEqualTo("18446744073709551615");
        assertThatExceptionOfType(ArithmeticException.class).isThrownBy(value::longValueExact);
    }
}
