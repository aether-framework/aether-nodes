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

package de.splatgames.aether.nodes;

import de.splatgames.aether.nodes.LanguageBuilderTest.LanguageTestSupport;

import de.splatgames.aether.nodes.diagnostic.DiagnosticException;
import de.splatgames.aether.nodes.parse.GrammarException;
import de.splatgames.aether.nodes.parse.InputStatus;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies level-one value parsing, null results and grammar-failure policy.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LanguageParseValueTest {

    @Test
    @DisplayName("value grammar evaluates an expression with inferred grammar and value types")
    void parsesValue() {
        final LanguageResult<Long> result = LanguageTestSupport.valueLanguage().parseValue(
                "1+2", LanguageTestSupport.TinyGrammar::new,
                LanguageTestSupport.TinyGrammar::expression);

        assertAll(
                () -> assertThat(result.value()).isEqualTo(3L),
                () -> assertThat(result.valueOrThrow()).isEqualTo(3L),
                () -> assertThat(result.status()).isEqualTo(InputStatus.COMPLETE),
                () -> assertThat(result.hasErrors()).isFalse(),
                () -> assertThat(result.unit().name()).isEqualTo("<input>"));
    }

    @Test
    @DisplayName("null value without an error is retained and fails with IllegalStateException")
    void distinguishesNullWithoutError() {
        final LanguageResult<Long> result = LanguageTestSupport.valueLanguage().parseValue(
                "", LanguageTestSupport.TinyGrammar::new,
                LanguageTestSupport.TinyGrammar::nothing);

        assertAll(
                () -> assertThat(result.value()).isNull(),
                () -> assertThat(result.hasErrors()).isFalse(),
                () -> assertThatIllegalStateException()
                        .isThrownBy(result::valueOrThrow)
                        .withMessage("the parse produced no value and reported no error"));
    }

    @Test
    @DisplayName("null value with a syntax error fails with DiagnosticException")
    void distinguishesNullWithError() {
        final LanguageResult<Long> result = LanguageTestSupport.valueLanguage().parseValue(
                "", LanguageTestSupport.TinyGrammar::new,
                LanguageTestSupport.TinyGrammar::errorNothing);

        assertAll(
                () -> assertThat(result.value()).isNull(),
                () -> assertThat(result.hasErrors()).isTrue(),
                () -> assertThatThrownBy(result::valueOrThrow)
                        .isInstanceOf(DiagnosticException.class));
    }

    @Test
    @DisplayName("value call forces value mode when configured parser options select events")
    void forcesValueMode() {
        final Language language = Language.builder(
                        "tiny", LanguageTestSupport.KINDS, LanguageTestSupport.LEXER)
                .parseOptions(ParseOptions.tree())
                .build();

        final LanguageResult<Long> result = language.parseValue(
                "1", LanguageTestSupport.TinyGrammar::new,
                LanguageTestSupport.TinyGrammar::number);

        assertThat(result.valueOrThrow()).isEqualTo(1L);
    }

    @Test
    @DisplayName("entry exception propagates unchanged from a level-one value call")
    void propagatesEntryException() {
        final Language language = LanguageTestSupport.valueLanguage();

        assertThatIllegalStateException()
                .isThrownBy(() -> language.parseValue(
                        "", LanguageTestSupport.TinyGrammar::new,
                        LanguageTestSupport.TinyGrammar::throwsBoom))
                .withMessage("boom");
    }

    @Test
    @DisplayName("throwing grammar bug policy propagates GrammarException")
    void propagatesGrammarBugForTests() {
        final Language language = Language.builder(
                        "tiny", LanguageTestSupport.KINDS, LanguageTestSupport.LEXER)
                .parseOptions(ParseOptions.forTests())
                .build();

        assertThatThrownBy(() -> language.parseValue(
                "a", LanguageTestSupport.TinyGrammar::new,
                LanguageTestSupport.TinyGrammar::bug))
                .isInstanceOf(GrammarException.class);
    }

    @Test
    @DisplayName("default grammar bug policy returns an invalid diagnostic result")
    void reportsGrammarBugByDefault() {
        final LanguageResult<Long> result = LanguageTestSupport.valueLanguage().parseValue(
                "a", LanguageTestSupport.TinyGrammar::new,
                LanguageTestSupport.TinyGrammar::bug);

        assertAll(
                () -> assertThat(result.status()).isEqualTo(InputStatus.INVALID),
                () -> assertThat(result.value()).isNull(),
                () -> assertThat(result.hasErrors()).isTrue(),
                () -> assertThat(result.errorProof()).isNotNull());
    }

    @Test
    @DisplayName("SourceText value call retains its supplied name")
    void parsesSourceTextValue() {
        final SourceText text = SourceText.of("value.test", "2");

        final LanguageResult<Long> result = LanguageTestSupport.valueLanguage().parseValue(
                text, LanguageTestSupport.TinyGrammar::new,
                LanguageTestSupport.TinyGrammar::number);

        assertThat(result.unit().name()).isEqualTo("value.test");
    }

    @Test
    @DisplayName("value parse overloads reject null arguments")
    void rejectsNullArguments() {
        final Language language = LanguageTestSupport.valueLanguage();
        final Function<de.splatgames.aether.nodes.parse.Parser, LanguageTestSupport.TinyGrammar> grammar =
                LanguageTestSupport.TinyGrammar::new;
        final Function<LanguageTestSupport.TinyGrammar, Long> entry =
                LanguageTestSupport.TinyGrammar::number;

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> language.parseValue((String) null, grammar, entry))
                        .withMessage("text"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> language.parseValue("", null, entry))
                        .withMessage("grammar"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> language.parseValue("", grammar, null))
                        .withMessage("entry"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> language.parseValue((SourceText) null, grammar, entry))
                        .withMessage("text"));
    }
}
