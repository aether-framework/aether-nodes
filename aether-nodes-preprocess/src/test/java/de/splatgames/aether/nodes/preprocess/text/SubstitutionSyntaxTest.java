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

package de.splatgames.aether.nodes.preprocess.text;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies substitution syntax defaults, validation, and structural values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SubstitutionSyntaxTest {

    @Test
    @DisplayName("none is shared and rejects delimiter-only customization")
    void keepsNoneClosed() {
        final SubstitutionSyntax none = SubstitutionSyntax.none();

        assertAll(
                () -> assertThat(SubstitutionSyntax.none()).isSameAs(none),
                () -> assertThat(none.isNone()).isTrue(),
                () -> assertThat(none.open()).isEmpty(),
                () -> assertThat(none.close()).isEmpty(),
                () -> assertThat(none.escape()).isNull(),
                () -> assertThatIllegalStateException().isThrownBy(() -> none.withEscape("$${")),
                () -> assertThatIllegalStateException().isThrownBy(() -> none.withArguments('(', ',', ')')),
                () -> assertThatIllegalStateException().isThrownBy(() -> none.withQuotes("\"")));
    }

    @Test
    @DisplayName("delimited syntax has conventional argument and quote defaults")
    void createsDelimitedDefaults() {
        final SubstitutionSyntax syntax = SubstitutionSyntax.delimited("${", "}");

        assertAll(
                () -> assertThat(syntax.isNone()).isFalse(),
                () -> assertThat(syntax.open()).isEqualTo("${"),
                () -> assertThat(syntax.close()).isEqualTo("}"),
                () -> assertThat(syntax.argumentOpen()).isEqualTo('('),
                () -> assertThat(syntax.argumentSeparator()).isEqualTo(','),
                () -> assertThat(syntax.argumentClose()).isEqualTo(')'),
                () -> assertThat(syntax.quotes()).isEqualTo("\""));
    }

    @Test
    @DisplayName("escape must be longer than and end with the opening delimiter")
    void validatesEscape() {
        final SubstitutionSyntax syntax = SubstitutionSyntax.delimited("${", "}");

        assertThat(syntax.withEscape("$${").escape()).isEqualTo("$${");
        assertThatIllegalArgumentException().isThrownBy(() -> syntax.withEscape("${"));
        assertThatIllegalArgumentException().isThrownBy(() -> syntax.withEscape("$x"));
    }

    @Test
    @DisplayName("argument punctuation and quotes stay pairwise disjoint")
    void validatesArgumentAndQuoteCharacters() {
        final SubstitutionSyntax syntax = SubstitutionSyntax.delimited("${", "}");

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> syntax.withArguments('(', '(', ')')),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> syntax.withArguments('a', ',', ')')),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> syntax.withArguments(' ', ',', ')')),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> syntax.withQuotes("''")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> syntax.withQuotes("(")),
                () -> assertThat(syntax.withQuotes("").quotes()).isEmpty());
    }

    @Test
    @DisplayName("closing delimiters cannot start with a macro-name character")
    void rejectsClosingDelimitersThatOverlapNames() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SubstitutionSyntax.delimited("<", ".>")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SubstitutionSyntax.delimited("{{", "-}}")));
    }

    @Test
    @DisplayName("equal opening and closing delimiters are valid structural values")
    void acceptsEqualDelimiters() {
        final SubstitutionSyntax plain = SubstitutionSyntax.delimited("%", "%");
        final SubstitutionSyntax escaped = plain.withEscape("%%");

        assertAll(
                () -> assertThat(plain.open()).isEqualTo(plain.close()),
                () -> assertThat(plain).isNotEqualTo(escaped),
                () -> assertThat(plain.hashCode()).isNotEqualTo(escaped.hashCode()));
    }
}
