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

package de.splatgames.aether.nodes.driver.cli;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies options environment-variable tokenization.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EnvironmentTokenizerTest {

    @Test
    @DisplayName("quotes concatenate token parts and preserve spaces")
    void tokenizesQuotes() {
        final EnvironmentTokenizer.Result result =
                EnvironmentTokenizer.tokenize("\"a b\" c a'd e'f ''", "CALC_OPTIONS");
        assertAll(
                () -> assertThat(result.tokens()).containsExactly("a b", "c", "ad ef", ""),
                () -> assertThat(result.diagnostics().isEmpty()).isTrue());
    }

    @Test
    @DisplayName("leading separators do not create an empty token")
    void ignoresLeadingSeparators() {
        assertThat(EnvironmentTokenizer.tokenize(" \t\r\n\fa", "X").tokens()).containsExactly("a");
    }

    @Test
    @DisplayName("backslashes and number signs remain ordinary text")
    void preservesOrdinaryCharacters() {
        assertThat(EnvironmentTokenizer.tokenize("a\\n #x", "X").tokens())
                .containsExactly("a\\n", "#x");
    }

    @Test
    @DisplayName("an unmatched quote drops its token and reports AN0812")
    void reportsUnmatchedQuote() {
        final EnvironmentTokenizer.Result result = EnvironmentTokenizer.tokenize("a 'x", "CALC_OPTIONS");
        assertAll(
                () -> assertThat(result.tokens()).containsExactly("a"),
                () -> assertThat(result.diagnostics().codeIds()).containsExactly("AN0812"),
                () -> assertThat(result.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("unterminated quote in environment variable `CALC_OPTIONS`"));
    }

    @Test
    @DisplayName("null and empty inputs are validated")
    void validatesInputs() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> EnvironmentTokenizer.tokenize(null, "X")).withMessage("text"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> EnvironmentTokenizer.tokenize("", null)).withMessage("variable"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> EnvironmentTokenizer.tokenize("", "")).withMessageContaining("empty"));
    }
}
