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

import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.LexCodes;
import de.splatgames.aether.nodes.lex.Token;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.parse.CompletedMarker;
import de.splatgames.aether.nodes.parse.GrammarException;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.NestingScope;
import de.splatgames.aether.nodes.parse.ParseCodes;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.RecoveryScope;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies construction, typed delegation and lifecycle behaviour of {@link ParserBase}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParserBaseTest {

    @Test
    @DisplayName("constructor rejects null arguments and an enum binding from another registry")
    void rejectsInvalidConstruction() {
        final TokenBuffer tokens = GrammarParsers.buffer();
        final Parser parser = GrammarParsers.parser(tokens, ParseOptions.forTests());

        assertAll(
                () -> assertThatThrownBy(() -> new GrammarParsers.TestGrammar(null, GrammarKind.KINDS))
                        .isInstanceOf(NullPointerException.class)
                        .hasMessage("parser"),
                () -> assertThatThrownBy(() -> new GrammarParsers.TestGrammar(parser, null))
                        .isInstanceOf(NullPointerException.class)
                        .hasMessage("kinds"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new ParserBase<GrammarParsers.ForeignKind>(
                                parser, GrammarParsers.ForeignKind.KINDS) { })
                        .withMessage("kinds belong to a foreign registry"));
    }

    @Test
    @DisplayName("accessors, kind mapping and duplicate-collapsing sets preserve constructor values")
    void exposesConstructionValuesAndMappings() {
        final Parser parser = GrammarParsers.parser(GrammarParsers.buffer(), ParseOptions.forTests());
        final GrammarParsers.TestGrammar grammar = new GrammarParsers.TestGrammar(parser, GrammarKind.KINDS);

        assertAll(
                () -> assertThat(grammar.exposedParser()).isSameAs(parser),
                () -> assertThat(grammar.exposedKinds()).isSameAs(GrammarKind.KINDS),
                () -> assertThat(grammar.exposedKind(GrammarKind.IDENT))
                        .isSameAs(GrammarParsers.kind(GrammarKind.IDENT)),
                () -> assertThat(grammar.exposedSet(GrammarKind.IDENT, GrammarKind.COMMA))
                        .isEqualTo(KindSet.of(GrammarParsers.kind(GrammarKind.IDENT),
                                GrammarParsers.kind(GrammarKind.COMMA))),
                () -> assertThat(grammar.exposedSet(GrammarKind.IDENT, GrammarKind.IDENT).size()).isEqualTo(1));
    }

    @Test
    @DisplayName("current returns enum constants, plugin null and the declared EOF constant")
    void convertsCurrentKindWhenRepresentable() {
        final SyntaxKind plugin = GrammarKind.KINDS.registry().register(
                "parserbasetest", "PLUGIN", KindSpec.token());
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("plugin.test", "p"));
        final TokenBuffer pluginTokens = TokenBuffer.builder(unit, GrammarKind.KINDS.vocabulary())
                .add(plugin, 0, 0)
                .build(1);
        final GrammarParsers.TestGrammar pluginGrammar = GrammarParsers.grammar(pluginTokens);
        final GrammarParsers.TestGrammar enumGrammar = GrammarParsers.grammar(
                GrammarParsers.buffer(GrammarParsers.piece(GrammarKind.IDENT, "x")));
        final GrammarParsers.TestGrammar eofGrammar = GrammarParsers.grammar(GrammarParsers.buffer());

        assertAll(
                () -> assertThat(pluginGrammar.exposedCurrent()).isNull(),
                () -> assertThat(enumGrammar.exposedCurrent()).isEqualTo(GrammarKind.IDENT),
                () -> assertThat(eofGrammar.exposedCurrent()).isEqualTo(GrammarKind.EOF));
    }

    @Test
    @DisplayName("current burns exactly one unit from the non-consuming lookup budget")
    void currentBurnsOneFuelUnit() {
        final Parser parser = GrammarParsers.parser(GrammarParsers.buffer(),
                ParseOptions.forTests().withFuel(ParseOptions.MIN_FUEL));
        final GrammarParsers.TestGrammar grammar = new GrammarParsers.TestGrammar(parser, GrammarKind.KINDS);

        grammar.exposedCurrent();
        for (int index = 0; index < ParseOptions.MIN_FUEL - 2; index++) {
            parser.current();
        }

        assertThatThrownBy(parser::current)
                .isInstanceOf(GrammarException.class)
                .extracting(failure -> ((GrammarException) failure).code())
                .isEqualTo(ParseCodes.OUT_OF_FUEL);
    }

    @Test
    @DisplayName("classification and optional consumption forward typed and open kinds")
    void forwardsClassificationAndOptionalConsumption() {
        final GrammarParsers.TestGrammar grammar = GrammarParsers.grammar(GrammarParsers.buffer(
                GrammarParsers.piece(GrammarKind.IDENT, "a"),
                GrammarParsers.piece(GrammarKind.COMMA, ",")));

        assertAll(
                () -> assertThat(grammar.exposedAt(GrammarKind.IDENT)).isTrue(),
                () -> assertThat(grammar.exposedAt(GrammarParsers.kind(GrammarKind.IDENT))).isTrue(),
                () -> assertThat(grammar.exposedAtAny(grammar.exposedSet(GrammarKind.IDENT))).isTrue(),
                () -> assertThat(grammar.exposedAtEof()).isFalse(),
                () -> assertThat(grammar.exposedEat(GrammarKind.IDENT)).isTrue(),
                () -> assertThat(grammar.exposedEat(GrammarParsers.kind(GrammarKind.COMMA))).isTrue(),
                () -> assertThat(grammar.exposedAtEof()).isTrue());
    }

    @Test
    @DisplayName("required consumption reports one missing token without advancing")
    void forwardsRequiredConsumptionAndMissingSentinels() {
        final TokenBuffer tokens = GrammarParsers.buffer(GrammarParsers.piece(GrammarKind.IDENT, "name"));
        final Parser parser = GrammarParsers.parser(tokens, ParseOptions.forTests());
        final GrammarParsers.TestGrammar grammar = new GrammarParsers.TestGrammar(parser, GrammarKind.KINDS);

        final boolean expected = grammar.exposedExpect(GrammarParsers.kind(GrammarKind.IDENT));
        final int beforeMissing = parser.position();
        final Token missing = grammar.exposedTake(GrammarKind.NUMBER);
        final String missingText = grammar.exposedTakeText(GrammarKind.NUMBER);
        final int afterMissing = parser.position();
        final var events = parser.finish();

        assertAll(
                () -> assertThat(expected).isTrue(),
                () -> assertThat(missing.isMissing()).isTrue(),
                () -> assertThat(missing.index()).isEqualTo(-1),
                () -> assertThat(missingText).isEmpty(),
                () -> assertThat(afterMissing).isEqualTo(beforeMissing),
                () -> assertThat(events.errors()).hasSize(2),
                () -> assertThat(events.errors()).extracting(error -> error.diagnostic().code())
                        .containsExactly(ParseCodes.EXPECTED_TOKEN, ParseCodes.EXPECTED_TOKEN));
    }

    @Test
    @DisplayName("takeText returns the exact matched spelling and bump rejects EOF")
    void takesTextAndForwardsBump() {
        final GrammarParsers.TestGrammar grammar = GrammarParsers.grammar(
                GrammarParsers.buffer(GrammarParsers.piece(GrammarKind.IDENT, "naïve")));

        assertThat(grammar.exposedTakeText(GrammarKind.IDENT)).isEqualTo("naïve");
        assertThatThrownBy(grammar::exposedBump)
                .isInstanceOf(GrammarException.class)
                .extracting(failure -> ((GrammarException) failure).code())
                .isEqualTo(ParseCodes.NO_PROGRESS);
    }

    @Test
    @DisplayName("takeText distinguishes a matched zero-width token from a missing token")
    void takesMatchedZeroWidthTokenText() {
        final Parser parser = GrammarParsers.parser(
                GrammarParsers.buffer(GrammarParsers.piece(GrammarKind.VIRTUAL, "")), ParseOptions.forTests());
        final GrammarParsers.TestGrammar grammar = new GrammarParsers.TestGrammar(parser, GrammarKind.KINDS);

        final String spelling = grammar.exposedTakeText(GrammarKind.VIRTUAL);
        final int position = parser.position();
        final var events = parser.finish();

        assertAll(
                () -> assertThat(spelling).isEmpty(),
                () -> assertThat(position).isEqualTo(1),
                () -> assertThat(events.errors()).isEmpty());
    }

    @Test
    @DisplayName("marker, error, recovery and nesting helpers preserve parser semantics")
    void forwardsMarkersErrorsAndScopes() {
        final TokenBuffer tokens = GrammarParsers.buffer(
                GrammarParsers.piece(GrammarKind.IDENT, "x"),
                GrammarParsers.piece(GrammarKind.COMMA, ","));
        final Parser parser = GrammarParsers.parser(tokens, ParseOptions.tree().withGrammarBugPolicy(
                de.splatgames.aether.nodes.lex.GrammarBugPolicy.THROW));
        final GrammarParsers.TestGrammar grammar = new GrammarParsers.TestGrammar(parser, GrammarKind.KINDS);
        final Marker root = grammar.exposedOpen();
        final Marker item = grammar.exposedOpen();
        grammar.exposedBumpError("bad identifier");
        final CompletedMarker completed = grammar.exposedComplete(item, GrammarKind.ITEM);
        try (final RecoveryScope recovery = grammar.exposedRecoverAt(grammar.exposedSet(GrammarKind.COMMA));
             final NestingScope nesting = grammar.exposedNest()) {
            assertAll(
                    () -> assertThat(completed.kind()).isEqualTo(GrammarParsers.kind(GrammarKind.ITEM)),
                    () -> assertThat(recovery.isClosed()).isFalse(),
                    () -> assertThat(nesting.overflowed()).isFalse());
        }
        grammar.exposedError("missing item");
        grammar.exposedBump();
        grammar.exposedComplete(root, GrammarKind.ROOT);
        final var events = parser.finish();

        assertThat(events.errors()).extracting(error -> error.diagnostic().code())
                .containsExactly(ParseCodes.UNEXPECTED_TOKEN, ParseCodes.UNEXPECTED_TOKEN);
    }

    @Test
    @DisplayName("report records the grammar's own code with a primary label at the span and consumes nothing")
    void reportsOwnCodeAtSpan() {
        final TokenBuffer tokens = GrammarParsers.buffer(
                GrammarParsers.piece(GrammarKind.IDENT, "x"),
                GrammarParsers.piece(GrammarKind.COMMA, ","));
        final Parser parser = GrammarParsers.parser(tokens, ParseOptions.tree());
        final GrammarParsers.TestGrammar grammar = new GrammarParsers.TestGrammar(parser, GrammarKind.KINDS);
        final Span span = Span.of(parser.currentSpan().unit(), 0, 1);
        final Marker root = grammar.exposedOpen();
        final int before = parser.position();
        grammar.exposedReport(LexCodes.MALFORMED_NUMBER, LexCodes.MALFORMED_NUMBER.template().bind(), span);
        final int after = parser.position();
        grammar.exposedBump();
        grammar.exposedBump();
        grammar.exposedComplete(root, GrammarKind.ROOT);
        final var errors = parser.finish().errors();

        assertAll(
                () -> assertThat(after).isEqualTo(before),
                () -> assertThat(errors).extracting(error -> error.diagnostic().code())
                        .containsExactly(LexCodes.MALFORMED_NUMBER),
                () -> assertThat(errors.getFirst().diagnostic().labels())
                        .singleElement()
                        .satisfies(label -> assertAll(
                                () -> assertThat(label.isPrimary()).isTrue(),
                                () -> assertThat(label.span()).isEqualTo(span))));
    }

    @Test
    @DisplayName("span resolves matched tokens and remains available after parser finish")
    void resolvesTakenTokenSpan() {
        final TokenBuffer tokens = GrammarParsers.buffer(GrammarParsers.piece(GrammarKind.IDENT, "a"));
        final GrammarParsers.TestGrammar grammar = GrammarParsers.grammar(tokens);
        final Token token = grammar.exposedTake(GrammarKind.IDENT);
        final Span before = grammar.exposedSpan(token);
        grammar.exposedParser().finish();

        assertAll(
                () -> assertThat(before).isEqualTo(Span.of(tokens.unit().id(), 0, 1)),
                () -> assertThat(grammar.exposedSpan(token)).isEqualTo(before));
    }

    @Test
    @DisplayName("span resolves missing tokens at the parser insertion point")
    void resolvesMissingTokenSpan() {
        final TokenBuffer afterTokenInput = GrammarParsers.buffer(
                GrammarParsers.piece(GrammarKind.IDENT, "a"));
        final GrammarParsers.TestGrammar afterToken = GrammarParsers.grammar(afterTokenInput);
        afterToken.exposedTake(GrammarKind.IDENT);
        final Token missingAfterToken = afterToken.exposedTake(GrammarKind.SEMI);
        final Span missingSpan = afterToken.exposedSpan(missingAfterToken);
        final Span diagnosticSpan = afterToken.exposedParser().finish().errors().getFirst()
                .diagnostic().labels().getFirst().span();
        final GrammarParsers.TestGrammar empty = GrammarParsers.grammar(GrammarParsers.buffer());
        final Token missingAtStart = empty.exposedTake(GrammarKind.SEMI);

        assertAll(
                () -> assertThat(missingSpan).isEqualTo(Span.of(afterTokenInput.unit().id(), 1, 1)),
                () -> assertThat(diagnosticSpan).isEqualTo(Span.of(afterTokenInput.unit().id(), 1, 1)),
                () -> assertThat(empty.exposedSpan(missingAtStart))
                        .isEqualTo(Span.of(empty.exposedParser().tokens().unitId(0), 0, 0)));
    }

    @Test
    @DisplayName("span rejects null and matched tokens that do not identify the parser input")
    void rejectsInvalidTokenSpans() {
        final TokenBuffer tokens = GrammarParsers.buffer(GrammarParsers.piece(GrammarKind.IDENT, "a"));
        final GrammarParsers.TestGrammar grammar = GrammarParsers.grammar(tokens);
        final SyntaxKind ident = GrammarParsers.kind(GrammarKind.IDENT);
        final Token outOfRange = new Token(ident, tokens.size(), 0, 1);
        final Token wrongOffsets = new Token(ident, 0, 0, 0);

        assertAll(
                () -> assertThatThrownBy(() -> grammar.exposedSpan(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("token"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> grammar.exposedSpan(outOfRange))
                        .withMessage("token does not belong to this parser's input: " + outOfRange),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> grammar.exposedSpan(wrongOffsets))
                        .withMessage("token does not belong to this parser's input: " + wrongOffsets));
    }

    @Test
    @DisplayName("report at a token labels its span and remains unsuppressed after a parser error")
    void reportsOwnCodeAtToken() {
        final TokenBuffer tokens = GrammarParsers.buffer(GrammarParsers.piece(GrammarKind.IDENT, "a"));
        final Parser parser = GrammarParsers.parser(tokens, ParseOptions.forTests());
        final GrammarParsers.TestGrammar grammar = new GrammarParsers.TestGrammar(parser, GrammarKind.KINDS);
        grammar.exposedTake(GrammarKind.IDENT);
        final Token missing = grammar.exposedTake(GrammarKind.SEMI);
        final Message message = LexCodes.MALFORMED_NUMBER.template().bind();
        grammar.exposedReportAt(LexCodes.MALFORMED_NUMBER, message, missing);
        final var errors = parser.finish().errors();

        assertAll(
                () -> assertThat(errors).extracting(error -> error.diagnostic().code())
                        .containsExactly(ParseCodes.EXPECTED_TOKEN, LexCodes.MALFORMED_NUMBER),
                () -> assertThat(errors.get(1).diagnostic().labels()).singleElement()
                        .satisfies(label -> assertAll(
                                () -> assertThat(label.isPrimary()).isTrue(),
                                () -> assertThat(label.span())
                                        .isEqualTo(Span.of(tokens.unit().id(), 1, 1)))));
    }

    @Test
    @DisplayName("report at a matched token labels its span")
    void reportsOwnCodeAtMatchedToken() {
        final TokenBuffer tokens = GrammarParsers.buffer(GrammarParsers.piece(GrammarKind.IDENT, "a"));
        final Parser parser = GrammarParsers.parser(tokens, ParseOptions.forTests());
        final GrammarParsers.TestGrammar grammar = new GrammarParsers.TestGrammar(parser, GrammarKind.KINDS);
        final Token matched = grammar.exposedTake(GrammarKind.IDENT);
        final Message message = LexCodes.MALFORMED_NUMBER.template().bind();
        grammar.exposedReportAt(LexCodes.MALFORMED_NUMBER, message, matched);
        final var errors = parser.finish().errors();

        assertAll(
                () -> assertThat(errors).extracting(error -> error.diagnostic().code())
                        .containsExactly(LexCodes.MALFORMED_NUMBER),
                () -> assertThat(errors.getFirst().diagnostic().labels()).singleElement()
                        .satisfies(label -> assertAll(
                                () -> assertThat(label.isPrimary()).isTrue(),
                                () -> assertThat(label.span())
                                        .isEqualTo(Span.of(tokens.unit().id(), 0, 1)))));
    }

    @Test
    @DisplayName("token report rejects null arguments in declaration order")
    void rejectsNullTokenReportArguments() {
        final GrammarParsers.TestGrammar grammar = GrammarParsers.grammar(GrammarParsers.buffer());
        final Message message = LexCodes.MALFORMED_NUMBER.template().bind();
        final Token token = new Token(GrammarParsers.kind(GrammarKind.IDENT), -1, 0, 0);

        assertAll(
                () -> assertThatThrownBy(() -> grammar.exposedReportAt(null, message, token))
                        .isInstanceOf(NullPointerException.class).hasMessage("code"),
                () -> assertThatThrownBy(() -> grammar.exposedReportAt(
                        LexCodes.MALFORMED_NUMBER, null, token))
                        .isInstanceOf(NullPointerException.class).hasMessage("message"),
                () -> assertThatThrownBy(() -> grammar.exposedReportAt(
                        LexCodes.MALFORMED_NUMBER, message, null))
                        .isInstanceOf(NullPointerException.class).hasMessage("token"));
    }

    @Test
    @DisplayName("span burns no fuel while currentSpan delegates its parser fuel cost")
    void distinguishesSpanAndCurrentSpanFuel() {
        final TokenBuffer tokens = GrammarParsers.buffer(GrammarParsers.piece(GrammarKind.IDENT, "a"));
        final Parser spanParser = GrammarParsers.parser(tokens,
                ParseOptions.forTests().withFuel(ParseOptions.MIN_FUEL));
        final GrammarParsers.TestGrammar spanGrammar = new GrammarParsers.TestGrammar(
                spanParser, GrammarKind.KINDS);
        final Token token = spanGrammar.exposedTake(GrammarKind.IDENT);
        for (int index = 0; index < ParseOptions.MIN_FUEL * 2; index++) {
            assertThat(spanGrammar.exposedSpan(token)).isEqualTo(Span.of(tokens.unit().id(), 0, 1));
        }
        final Parser currentParser = GrammarParsers.parser(tokens,
                ParseOptions.forTests().withFuel(ParseOptions.MIN_FUEL));
        final GrammarParsers.TestGrammar currentGrammar = new GrammarParsers.TestGrammar(
                currentParser, GrammarKind.KINDS);
        for (int index = 0; index < ParseOptions.MIN_FUEL - 1; index++) {
            assertThat(currentGrammar.exposedCurrentSpan()).isEqualTo(Span.of(tokens.unit().id(), 0, 1));
        }

        assertAll(
                () -> assertThat(spanParser.current()).isSameAs(GrammarParsers.kind(GrammarKind.EOF)),
                () -> assertThatThrownBy(currentGrammar::exposedCurrentSpan)
                        .isInstanceOf(GrammarException.class)
                        .extracting(failure -> ((GrammarException) failure).code())
                        .isEqualTo(ParseCodes.OUT_OF_FUEL));
    }

    @Test
    @DisplayName("a missing token span burns no parser fuel")
    void missingTokenSpanBurnsNoFuel() {
        final Parser parser = GrammarParsers.parser(GrammarParsers.buffer(),
                ParseOptions.forTests().withFuel(ParseOptions.MIN_FUEL));
        final GrammarParsers.TestGrammar grammar = new GrammarParsers.TestGrammar(parser, GrammarKind.KINDS);
        final Token missing = grammar.exposedTake(GrammarKind.IDENT);

        for (int index = 0; index < ParseOptions.MIN_FUEL * 2; index++) {
            assertThat(grammar.exposedSpan(missing)).isEqualTo(Span.of(parser.tokens().unitId(0), 0, 0));
        }

        assertThat(parser.current()).isSameAs(GrammarParsers.kind(GrammarKind.EOF));
    }

    @Test
    @DisplayName("a missing token span is unavailable after parser finish")
    void rejectsMissingTokenSpanAfterFinish() {
        final GrammarParsers.TestGrammar grammar = GrammarParsers.grammar(GrammarParsers.buffer());
        final Token missing = grammar.exposedTake(GrammarKind.IDENT);
        grammar.exposedParser().finish();

        assertThatThrownBy(() -> grammar.exposedSpan(missing))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("parser already finished");
    }

    @Test
    @DisplayName("toString is bounded and identifies the concrete grammar and parser")
    void rendersBoundedSummary() {
        final GrammarParsers.TestGrammar grammar = GrammarParsers.grammar(GrammarParsers.buffer());

        assertThat(grammar.toString())
                .startsWith("TestGrammar[Parser[")
                .hasSizeLessThan(200);
    }

    @Test
    @DisplayName("forwarding helpers reject every null reference argument by name")
    void rejectsNullForwardingArguments() {
        final GrammarParsers.TestGrammar grammar = GrammarParsers.grammar(GrammarParsers.buffer());
        final Marker marker = grammar.exposedOpen();
        final Message message = LexCodes.MALFORMED_NUMBER.template().bind();
        final Span span = Span.of(grammar.exposedParser().currentSpan().unit(), 0, 0);

        assertAll(
                () -> assertThatThrownBy(() -> grammar.exposedKind(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("constant"),
                () -> assertThatThrownBy(() -> grammar.exposedSet(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("first"),
                () -> assertThatThrownBy(() -> grammar.exposedAt((GrammarKind) null))
                        .isInstanceOf(NullPointerException.class).hasMessage("constant"),
                () -> assertThatThrownBy(() -> grammar.exposedAt((SyntaxKind) null))
                        .isInstanceOf(NullPointerException.class).hasMessage("kind"),
                () -> assertThatThrownBy(() -> grammar.exposedAtAny(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("kinds"),
                () -> assertThatThrownBy(() -> grammar.exposedEat((GrammarKind) null))
                        .isInstanceOf(NullPointerException.class).hasMessage("constant"),
                () -> assertThatThrownBy(() -> grammar.exposedEat((SyntaxKind) null))
                        .isInstanceOf(NullPointerException.class).hasMessage("kind"),
                () -> assertThatThrownBy(() -> grammar.exposedExpect((GrammarKind) null))
                        .isInstanceOf(NullPointerException.class).hasMessage("constant"),
                () -> assertThatThrownBy(() -> grammar.exposedExpect((SyntaxKind) null))
                        .isInstanceOf(NullPointerException.class).hasMessage("kind"),
                () -> assertThatThrownBy(() -> grammar.exposedTake(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("constant"),
                () -> assertThatThrownBy(() -> grammar.exposedTakeText(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("constant"),
                () -> assertThatThrownBy(() -> grammar.exposedComplete(null, GrammarKind.ROOT))
                        .isInstanceOf(NullPointerException.class).hasMessage("marker"),
                () -> assertThatThrownBy(() -> grammar.exposedComplete(marker, null))
                        .isInstanceOf(NullPointerException.class).hasMessage("constant"),
                () -> assertThatThrownBy(() -> grammar.exposedError(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("message"),
                () -> assertThatThrownBy(() -> grammar.exposedBumpError(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("message"),
                () -> assertThatThrownBy(() -> grammar.exposedReport(null, message, span))
                        .isInstanceOf(NullPointerException.class).hasMessage("code"),
                () -> assertThatThrownBy(() -> grammar.exposedReport(LexCodes.MALFORMED_NUMBER, null, span))
                        .isInstanceOf(NullPointerException.class).hasMessage("message"),
                () -> assertThatThrownBy(() -> grammar.exposedReport(LexCodes.MALFORMED_NUMBER, message, null))
                        .isInstanceOf(NullPointerException.class).hasMessage("span"),
                () -> assertThatThrownBy(() -> grammar.exposedRecoverAt(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("kinds"));
    }
}
