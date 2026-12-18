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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes exact decimal canonicalization and conversion against {@link BigDecimal}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonNumberFuzzTest {

    @FuzzTest
    @DisplayName("canonical equality, hashing, integrality, and long conversion agree with BigDecimal")
    void canonicalMatchesBigDecimal(@NotNull final FuzzedDataProvider data) {
        final String firstText = number(data);
        final String secondText = data.consumeBoolean() ? firstText : number(data);
        final JsonNumber first = JsonNumber.parse(firstText);
        final JsonNumber second = JsonNumber.parse(secondText);
        final BigDecimal firstDecimal = new BigDecimal(firstText);
        final BigDecimal secondDecimal = new BigDecimal(secondText);
        final boolean equal = firstDecimal.compareTo(secondDecimal) == 0;

        assertAll(
                () -> assertThat(first.equals(second)).isEqualTo(equal),
                () -> {
                    if (equal) {
                        assertThat(first.hashCode()).isEqualTo(second.hashCode());
                    }
                },
                () -> assertThat(first.isIntegral())
                        .isEqualTo(firstDecimal.stripTrailingZeros().scale() <= 0),
                () -> assertThat(second.isIntegral())
                        .isEqualTo(secondDecimal.stripTrailingZeros().scale() <= 0));
        assertLongConversion(first, firstDecimal);
        assertLongConversion(second, secondDecimal);
    }

    /**
     * Generates one valid bounded JSON number lexeme.
     *
     * @param data fuzzer-provided decisions and digits
     * @return valid JSON number text with at most 40 integer and 40 fraction digits
     */
    @NotNull
    private static String number(@NotNull final FuzzedDataProvider data) {
        final StringBuilder text = new StringBuilder(96);
        if (data.consumeBoolean()) {
            text.append('-');
        }
        final int integerDigits = data.consumeInt(1, 40);
        text.append((char) ('0' + (integerDigits == 1 ? data.consumeInt(0, 9) : data.consumeInt(1, 9))));
        for (int index = 1; index < integerDigits; index++) {
            text.append((char) ('0' + data.consumeInt(0, 9)));
        }
        if (data.consumeBoolean()) {
            text.append('.');
            final int fractionDigits = data.consumeInt(1, 40);
            for (int index = 0; index < fractionDigits; index++) {
                text.append((char) ('0' + data.consumeInt(0, 9)));
            }
        }
        if (data.consumeBoolean()) {
            text.append(data.consumeBoolean() ? 'e' : 'E');
            if (data.consumeBoolean()) {
                text.append(data.consumeBoolean() ? '+' : '-');
            }
            text.append(data.consumeInt(0, 400));
        }
        return text.toString();
    }

    /**
     * Compares exact signed-long conversion or its arithmetic failure.
     *
     * @param number JSON number under test
     * @param decimal independent exact-decimal oracle
     */
    private static void assertLongConversion(@NotNull final JsonNumber number, @NotNull final BigDecimal decimal) {
        try {
            final long expected = decimal.longValueExact();
            assertThat(number.longValueExact()).isEqualTo(expected);
        } catch (final ArithmeticException exception) {
            assertThatExceptionOfType(ArithmeticException.class).isThrownBy(number::longValueExact);
        }
    }
}
