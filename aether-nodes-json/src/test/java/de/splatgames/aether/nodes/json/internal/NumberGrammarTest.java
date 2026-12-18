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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies strict number grammar, canonical decimals, and long hashing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NumberGrammarTest {

    @ParameterizedTest(name = "accepts {0}")
    @ValueSource(strings = {"0", "-0", "1", "0.0", "1E+2", "1e-2", "-1.5e10", "1e999999999"})
    @DisplayName("accepts exact RFC number forms")
    void acceptsValidNumbers(@NotNull final String text) {
        assertThat(NumberGrammar.problem(text, 0, text.length())).isNull();
    }

    @ParameterizedTest(name = "{0}: {1}")
    @CsvSource(delimiter = '|', value = {
        "- | expected a digit",
        "-.5 | expected a digit",
        "01 | leading zeros are not allowed",
        "1. | expected a digit after the decimal point",
        "1e | expected a digit in the exponent",
        "1e+ | expected a digit in the exponent",
        "1.2.3 | unexpected character after the number",
        "1e1000000000 | the exponent magnitude exceeds 999999999"
    })
    @DisplayName("reports the first stable grammar reason")
    void reportsExactProblems(@NotNull final String text, @NotNull final String reason) {
        assertThat(NumberGrammar.problem(text, 0, text.length())).isEqualTo(reason);
    }

    @Test
    @DisplayName("canonical form trims decimal zeros while retaining exact exponent position")
    void derivesCanonicalForms() {
        assertAll(
                () -> assertThat(NumberGrammar.canonical("123.40e2"))
                        .isEqualTo(new NumberGrammar.Canonical(false, "1234", 5)),
                () -> assertThat(NumberGrammar.canonical("0.00123"))
                        .isEqualTo(new NumberGrammar.Canonical(false, "123", -2)),
                () -> assertThat(NumberGrammar.canonical("-0.0e7"))
                        .isEqualTo(new NumberGrammar.Canonical(false, "", 0)),
                () -> assertThat(NumberGrammar.canonical("1E+3"))
                        .isEqualTo(new NumberGrammar.Canonical(false, "1", 4)),
                () -> assertThat(NumberGrammar.canonical("100"))
                        .isEqualTo(new NumberGrammar.Canonical(false, "1", 3)),
                () -> assertThat(NumberGrammar.canonical("-9223372036854775808"))
                        .isEqualTo(new NumberGrammar.Canonical(true, "9223372036854775808", 19)));
    }

    @Test
    @DisplayName("direct long hashes equal their parsed canonical hashes")
    void hashesLongsLikeLexemes() {
        final long[] values = {
            0, 1, -1, 10, 100, 1_000_000_000_000_000_000L,
            Long.MAX_VALUE, Long.MIN_VALUE, 123_456_789_012_345_678L, 9_223_372_036_854_775_800L
        };
        for (final long value : values) {
            assertThat(NumberGrammar.hashOfLong(value))
                    .isEqualTo(NumberGrammar.hash(NumberGrammar.canonical(Long.toString(value))));
        }
    }

    @Test
    @DisplayName("grammar and canonical helpers reject invalid ranges and null references")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsInvalidArguments() {
        assertThatNullPointerException().isThrownBy(() -> NumberGrammar.problem(null, 0, 0));
        assertThatIndexOutOfBoundsException().isThrownBy(() -> NumberGrammar.problem("1", -1, 1));
        assertThatNullPointerException().isThrownBy(() -> NumberGrammar.canonical(null));
        assertThatNullPointerException().isThrownBy(() -> NumberGrammar.hash(null));
        assertThatNullPointerException().isThrownBy(() -> new NumberGrammar.Canonical(false, null, 0));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new NumberGrammar.Canonical(false, "10", 2));
    }
}
