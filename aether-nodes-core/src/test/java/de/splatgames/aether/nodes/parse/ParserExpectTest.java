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

package de.splatgames.aether.nodes.parse;

import de.splatgames.aether.nodes.lex.Token;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies expectations, exact-text tests and missing-token values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParserExpectTest {

    @Test
    @DisplayName("expect consumes a matching non-EOF token and take returns its raw range")
    void consumesExpectedTokens() {
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "name")), ParseOptions.defaults());

        final boolean matched = parser.expect(TestParsers.kind(ParseKind.IDENT));
        final boolean eofMatched = parser.expect(TestParsers.kind(ParseKind.EOF));
        parser.finish();

        final Parser takeParser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "name")), ParseOptions.defaults());
        final Token token = takeParser.take(TestParsers.kind(ParseKind.IDENT));
        takeParser.finish();

        assertAll(
                () -> assertThat(matched).isTrue(),
                () -> assertThat(eofMatched).isFalse(),
                () -> assertThat(token.isMissing()).isFalse(),
                () -> assertThat(token.index()).isZero(),
                () -> assertThat(token.start()).isZero(),
                () -> assertThat(token.end()).isEqualTo(4));
    }

    @Test
    @DisplayName("take returns a zero-width missing token and one expected-token diagnostic")
    void returnsMissingToken() {
        final ParseResult<Token> result = TestParsers.result(TestParsers.buffer(), ParseOptions.defaults(),
                parser -> parser.take(TestParsers.kind(ParseKind.SEMI)));
        final Token token = result.value();

        assertAll(
                () -> assertThat(token).isNotNull(),
                () -> assertThat(token.isMissing()).isTrue(),
                () -> assertThat(token.index()).isEqualTo(-1),
                () -> assertThat(token.start()).isZero(),
                () -> assertThat(token.end()).isZero(),
                () -> assertThat(result.diagnostics()).hasSize(1),
                () -> assertThat(result.diagnostics().getFirst().code()).isSameAs(ParseCodes.EXPECTED_TOKEN),
                () -> assertThat(result.diagnostics().getFirst().message().toPlainString())
                        .isEqualTo("expected `;`, found end of input"),
                () -> assertThat(result.diagnostics().getFirst().anchorSpan()).hasToString("#0:0..0"),
                () -> assertThat(result.status()).isSameAs(InputStatus.INCOMPLETE));
    }

    @Test
    @DisplayName("expected-token insertion after a token uses the previous token end")
    void anchorsAfterPreviousToken() {
        final ParseResult<Boolean> result = TestParsers.result(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "x")), ParseOptions.defaults(), parser -> {
                    parser.bump();
                    return parser.expect(TestParsers.kind(ParseKind.SEMI));
                });

        assertAll(
                () -> assertThat(result.value()).isFalse(),
                () -> assertThat(result.diagnostics().getFirst().anchorSpan()).hasToString("#0:1..1"),
                () -> assertThat(result.diagnostics().getFirst().message().toPlainString())
                        .isEqualTo("expected `;`, found end of input"));
    }

    @Test
    @DisplayName("atText records a backticked label on hit, miss and EOF")
    void recordsExactTextExpectations() {
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "word")), ParseOptions.defaults());

        final boolean hit = parser.atText("word");
        final boolean miss = parser.atText("other");
        parser.bump();
        final boolean eof = parser.atText("end");
        parser.errorExpected();
        final ParseEvents events = parser.finish();

        assertAll(
                () -> assertThat(hit).isTrue(),
                () -> assertThat(miss).isFalse(),
                () -> assertThat(eof).isFalse(),
                () -> assertThat(events.errors()).hasSize(1),
                () -> assertThat(events.errors().getFirst().diagnostic().message().toPlainString())
                        .isEqualTo("expected `end`, found end of input"));
    }

    @Test
    @DisplayName("new expectation methods reject null and foreign kinds")
    void rejectsInvalidArguments() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(), ParseOptions.defaults());

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> parser.atText(null))
                        .withMessage("text"),
                () -> assertThatNullPointerException().isThrownBy(() -> parser.expected(null))
                        .withMessage("label"),
                () -> assertThatNullPointerException().isThrownBy(() -> parser.expect(null))
                        .withMessage("kind"),
                () -> assertThatNullPointerException().isThrownBy(() -> parser.take(null))
                        .withMessage("kind"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> parser.expect(
                        TestParsers.ForeignKind.KINDS.kind(TestParsers.ForeignKind.TOKEN)))
                        .withMessageContaining("foreign"));
    }
}
