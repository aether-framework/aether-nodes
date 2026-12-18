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

package de.splatgames.aether.nodes.parse.grammar;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.lex.LexCodes;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.parse.GrammarException;
import de.splatgames.aether.nodes.parse.ParseCodes;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies strict decimal decoding and diagnostic mapping by {@link ParserBase#takeLong(Enum)}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParserBaseTakeLongTest {

    @ParameterizedTest(name = "{0} decodes to {1}")
    @CsvSource({
            "42, 42",
            "0, 0",
            "007, 7",
            "9223372036854775807, 9223372036854775807"
    })
    @DisplayName("valid non-negative decimal literals decode without diagnostics")
    void decodesValidDecimalLiterals(@NotNull final String text, final long expected) {
        final ParseResult<Long> result = takeLong(text);

        assertAll(
                () -> assertThat(result.value()).isEqualTo(expected),
                () -> assertThat(result.diagnostics()).isEmpty(),
                () -> assertThat(result.endPosition()).isEqualTo(1));
    }

    @ParameterizedTest(name = "{0} reports {1}")
    @CsvSource(delimiter = '|', textBlock = """
            9223372036854775808  | AN0103 | integer literal is too large for `long`
            99999999999999999999x | AN0111 | invalid digit `x` for base 10
            1_000                | AN0111 | invalid digit `_` for base 10
            0x1F                 | AN0111 | invalid digit `x` for base 10
            -5                   | AN0111 | invalid digit `-` for base 10
            1𝟘                   | AN0111 | invalid digit `𝟘` for base 10
            """)
    @DisplayName("malformed and overflowing literals return zero with one exact diagnostic")
    void mapsLiteralFailures(@NotNull final String text, @NotNull final String code,
                             @NotNull final String message) {
        final ParseResult<Long> result = takeLong(text);

        assertAll(
                () -> assertThat(result.value()).isZero(),
                () -> assertThat(result.diagnostics()).singleElement()
                        .satisfies(diagnostic -> assertAll(
                                () -> assertThat(diagnostic.code().id()).isEqualTo(code),
                                () -> assertThat(diagnostic.message().toPlainString()).isEqualTo(message))),
                () -> assertThat(result.endPosition()).isEqualTo(1));
    }

    @Test
    @DisplayName("an empty virtual-token spelling reports AN0104 without reading a character")
    void mapsEmptyVirtualTokenToMalformedNumber() {
        final TokenBuffer tokens = GrammarParsers.buffer(GrammarParsers.piece(GrammarKind.VIRTUAL, ""));
        final ParseResult<Long> result = GrammarParsers.result(tokens, ParseOptions.forTests(),
                grammar -> grammar.exposedTakeLong(GrammarKind.VIRTUAL));

        assertAll(
                () -> assertThat(result.value()).isZero(),
                () -> assertThat(result.diagnostics()).singleElement()
                        .satisfies(diagnostic -> assertAll(
                                () -> assertThat(diagnostic.code()).isEqualTo(LexCodes.MALFORMED_NUMBER),
                                () -> assertThat(diagnostic.message().toPlainString())
                                        .isEqualTo("malformed number literal"))),
                () -> assertThat(result.endPosition()).isEqualTo(1));
    }

    @Test
    @DisplayName("a missing required number reports only AN0200 and consumes nothing")
    void missingNumberAddsNoLiteralDiagnostic() {
        final TokenBuffer tokens = GrammarParsers.buffer(GrammarParsers.piece(GrammarKind.IDENT, "name"));
        final ParseResult<Long> result = GrammarParsers.result(tokens, ParseOptions.forTests(),
                grammar -> grammar.exposedTakeLong(GrammarKind.NUMBER));

        assertAll(
                () -> assertThat(result.value()).isZero(),
                () -> assertThat(result.endPosition()).isZero(),
                () -> assertThat(result.diagnostics()).extracting(Diagnostic::code)
                        .containsExactly(ParseCodes.EXPECTED_TOKEN));
    }

    @Test
    @DisplayName("overflow labels the whole literal and stores the error after consumption")
    void labelsWholeLiteralAndRecordsAdvancedPosition() {
        final String text = "9223372036854775808";
        final TokenBuffer tokens = GrammarParsers.buffer(GrammarParsers.piece(GrammarKind.NUMBER, text));
        final Parser parser = GrammarParsers.parser(tokens, ParseOptions.forTests());
        final GrammarParsers.TestGrammar grammar = new GrammarParsers.TestGrammar(parser, GrammarKind.KINDS);

        final long value = grammar.exposedTakeLong(GrammarKind.NUMBER);
        final var events = parser.finish();
        final Span span = events.errors().getFirst().diagnostic().labels().getFirst().span();

        assertAll(
                () -> assertThat(value).isZero(),
                () -> assertThat(span.unit().index()).isEqualTo(tokens.unitId(0)),
                () -> assertThat(span.start()).isZero(),
                () -> assertThat(span.end()).isEqualTo(text.length()),
                () -> assertThat(events.errors().getFirst().position()).isEqualTo(1),
                () -> assertThat(events.errors().getFirst().fromGrammarReport()).isTrue());
    }

    @Test
    @DisplayName("literal diagnostics bypass an active parser cascade")
    void bypassesCascadeSuppression() {
        final TokenBuffer tokens = GrammarParsers.buffer(
                GrammarParsers.piece(GrammarKind.NUMBER, "9223372036854775808"));
        final ParseResult<Long> result = GrammarParsers.result(tokens, ParseOptions.forTests(), grammar -> {
            grammar.exposedExpect(GrammarKind.IDENT);
            return grammar.exposedTakeLong(GrammarKind.NUMBER);
        });

        assertAll(
                () -> assertThat(result.diagnostics()).extracting(Diagnostic::code)
                        .containsExactly(ParseCodes.EXPECTED_TOKEN, LexCodes.INTEGER_TOO_LARGE),
                () -> assertThat(result.suppressedDiagnostics()).isEmpty());
    }

    @Test
    @DisplayName("a hundred-thousand-digit literal is scanned linearly without arbitrary precision")
    void scansLargeLiteralWithoutThrowing() {
        final String text = "9".repeat(100_000);

        final ParseResult<Long> result = takeLong(text);

        assertAll(
                () -> assertThat(result.value()).isZero(),
                () -> assertThat(result.diagnostics()).extracting(Diagnostic::code)
                        .containsExactly(LexCodes.INTEGER_TOO_LARGE));
    }

    @Test
    @DisplayName("takeLong propagates finished-parser state and repeated-error bounds")
    void propagatesParserContractFailures() {
        final TokenBuffer tokens = GrammarParsers.buffer(
                GrammarParsers.piece(GrammarKind.NUMBER, "9223372036854775808"));
        final Parser finishedParser = GrammarParsers.parser(tokens, ParseOptions.forTests());
        final GrammarParsers.TestGrammar finishedGrammar =
                new GrammarParsers.TestGrammar(finishedParser, GrammarKind.KINDS);
        finishedParser.finish();

        final Parser boundedParser = GrammarParsers.parser(tokens,
                ParseOptions.forTests().withRepeatedErrorThreshold(2));
        final GrammarParsers.TestGrammar boundedGrammar =
                new GrammarParsers.TestGrammar(boundedParser, GrammarKind.KINDS);
        boundedGrammar.exposedTakeLong(GrammarKind.NUMBER);
        boundedGrammar.exposedError("second error");

        assertAll(
                () -> assertThatThrownBy(() -> finishedGrammar.exposedTakeLong(GrammarKind.NUMBER))
                        .isInstanceOf(IllegalStateException.class),
                () -> assertThatThrownBy(() -> boundedGrammar.exposedError("third error"))
                        .isInstanceOf(GrammarException.class)
                        .extracting(failure -> ((GrammarException) failure).code())
                        .isEqualTo(ParseCodes.REPEATED_ERRORS));
    }

    /**
     * Parses one literal token through {@code takeLong}.
     *
     * @param text the complete number-token spelling
     * @return the immutable value parse result
     */
    @NotNull
    private static ParseResult<Long> takeLong(@NotNull final String text) {
        final TokenBuffer tokens = GrammarParsers.buffer(GrammarParsers.piece(GrammarKind.NUMBER, text));
        return GrammarParsers.result(tokens, ParseOptions.forTests(),
                grammar -> grammar.exposedTakeLong(GrammarKind.NUMBER));
    }
}
