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

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.parse.CompletedMarker;
import de.splatgames.aether.nodes.parse.InputStatus;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.ParseCodes;
import de.splatgames.aether.nodes.parse.ParseEvents;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.Parsing;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

import static de.splatgames.aether.nodes.parse.grammar.PrattKind.BANG;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.BINARY;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.COLON;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.COMPARISON;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.CONDITIONAL;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.EQ;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.EQ_EQ;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.GT;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.IDENT;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.INDEX;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.L_BRACKET;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.L_PAREN;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.MINUS;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.NUMBER;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.PLUS;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.POSTFIX;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.PREFIX;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.QUESTION;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.R_BRACKET;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.R_PAREN;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.SHR;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.STAR;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.WHITESPACE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies Pratt tree parsing, precedence, recovery, diagnostics and parser-mode parity.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PrattTest {

    @Test
    @DisplayName("an atom-only expression preserves its literal node")
    void parsesAtomOnly() {
        final OperatorTable table = OperatorTable.builder()
                .infixLeft(1, kind(BINARY), kind(PLUS))
                .build();

        final ParseResult<Void> result = parse(table, PrattParsers::recordingAtom,
                PrattParsers.piece(NUMBER, "1"));

        assertAll(
                () -> assertThat(dump(result)).isEqualTo("""
                        ROOT@0..1
                          LITERAL@0..1
                            NUMBER@0..1 "1"
                          EOF@1..1 ""
                        """),
                () -> assertThat(result.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("an absent expression consumes nothing and retains the expression expectation")
    void returnsNullWithoutConsuming() {
        final OperatorTable table = OperatorTable.builder()
                .infixLeft(1, kind(BINARY), kind(PLUS))
                .build();
        final TokenBuffer tokens = PrattParsers.buffer(PrattParsers.piece(R_PAREN, ")"));
        final ParseResult<CompletedMarker> result = PrattParsers.valueResult(
                tokens, ParseOptions.defaults(), parser -> {
            final CompletedMarker expression = Pratt.expression(parser, table, PrattParsers::recordingAtom);
            if (expression == null) {
                parser.errorExpected();
            }
            return expression;
        });

        assertAll(
                () -> assertThat(result.value()).isNull(),
                () -> assertThat(result.endPosition()).isZero(),
                () -> assertThat(result.diagnostics()).hasSize(1),
                () -> assertThat(result.diagnostics().getFirst().message().toPlainString())
                        .isEqualTo("expected expression or number, found `)`"));
    }

    @Test
    @DisplayName("an operand label hides atom probes for a missing right operand")
    void labelsMissingRightOperand() {
        final OperatorTable table = OperatorTable.builder()
                .operandLabel("expression")
                .infixLeft(1, kind(BINARY), kind(PLUS))
                .build();

        final ParseResult<Void> result = parse(table, PrattParsers::recordingAtom,
                piece(NUMBER, "1"), piece(PLUS, "+"), piece(STAR, "*"), piece(NUMBER, "2"));

        assertThat(result.diagnostics().getFirst().message().toPlainString())
                .isEqualTo("expected expression, found `*`");
    }

    @Test
    @DisplayName("an operand label supplies the only expectation on empty input")
    void labelsEmptyInput() {
        final OperatorTable table = OperatorTable.builder()
                .operandLabel("expression")
                .infixLeft(1, kind(BINARY), kind(PLUS))
                .build();
        final ParseResult<CompletedMarker> result = PrattParsers.valueResult(
                PrattParsers.buffer(), ParseOptions.defaults(), parser -> {
                    final CompletedMarker expression = Pratt.expression(
                            parser, table, PrattParsers::recordingAtom);
                    if (expression == null) {
                        parser.errorExpected();
                    }
                    return expression;
                });

        assertAll(
                () -> assertThat(result.value()).isNull(),
                () -> assertThat(result.endPosition()).isZero(),
                () -> assertThat(result.diagnostics().getFirst().message().toPlainString())
                        .isEqualTo("expected expression, found end of input"));
    }

    @Test
    @DisplayName("a custom operand label is rendered verbatim")
    void usesCustomOperandLabel() {
        final OperatorTable table = OperatorTable.builder()
                .operandLabel("operand")
                .infixLeft(1, kind(BINARY), kind(PLUS))
                .build();

        final ParseResult<Void> result = parse(table, PrattParsers::recordingAtom,
                piece(NUMBER, "1"), piece(PLUS, "+"), piece(STAR, "*"));

        assertThat(result.diagnostics().getFirst().message().toPlainString())
                .isEqualTo("expected operand, found `*`");
    }

    @Test
    @DisplayName("a parenthesized atom records a fresh operand label after consuming its opener")
    void labelsNestedParenthesizedOperand() {
        final OperatorTable table = OperatorTable.builder()
                .operandLabel("expression")
                .infixLeft(1, kind(BINARY), kind(PLUS))
                .build();
        final Pratt.Atom[] atom = new Pratt.Atom[1];
        atom[0] = parser -> {
            if (!parser.at(kind(L_PAREN))) {
                return PrattParsers.recordingAtom(parser);
            }
            final Marker marker = parser.open();
            parser.bump();
            final CompletedMarker inner = Pratt.expression(parser, table, atom[0]);
            if (inner == null) {
                parser.errorExpected();
            }
            parser.expect(kind(R_PAREN));
            return marker.complete(kind(PrattKind.PAREN));
        };

        final ParseResult<Void> result = parse(table, atom[0],
                piece(L_PAREN, "("), piece(STAR, "*"), piece(R_PAREN, ")"));

        assertThat(result.diagnostics().getFirst().message().toPlainString())
                .isEqualTo("expected expression, found `*`");
    }

    @Test
    @DisplayName("left-associative infix operators reduce from left to right")
    void parsesLeftAssociativeChain() {
        final OperatorTable table = OperatorTable.builder()
                .infixLeft(1, kind(BINARY), kind(PLUS))
                .build();

        final ParseResult<Void> result = parse(table, PrattParsers::recordingAtom,
                piece(NUMBER, "1"), piece(PLUS, "+"), piece(NUMBER, "2"),
                piece(PLUS, "+"), piece(NUMBER, "3"));

        assertThat(dump(result)).isEqualTo("""
                ROOT@0..5
                  BINARY@0..5
                    BINARY@0..3
                      LITERAL@0..1
                        NUMBER@0..1 "1"
                      PLUS@1..2 "+"
                      LITERAL@2..3
                        NUMBER@2..3 "2"
                    PLUS@3..4 "+"
                    LITERAL@4..5
                      NUMBER@4..5 "3"
                  EOF@5..5 ""
                """);
    }

    @Test
    @DisplayName("right-associative infix operators reduce from right to left")
    void parsesRightAssociativeChain() {
        final OperatorTable table = OperatorTable.builder()
                .infixRight(1, kind(BINARY), kind(EQ))
                .build();

        final ParseResult<Void> result = parse(table, PrattParsers::recordingAtom,
                piece(IDENT, "a"), piece(EQ, "="), piece(IDENT, "b"),
                piece(EQ, "="), piece(IDENT, "c"));

        assertThat(dump(result)).isEqualTo("""
                ROOT@0..5
                  BINARY@0..5
                    LITERAL@0..1
                      IDENT@0..1 "a"
                    EQ@1..2 "="
                    BINARY@2..5
                      LITERAL@2..3
                        IDENT@2..3 "b"
                      EQ@3..4 "="
                      LITERAL@4..5
                        IDENT@4..5 "c"
                  EOF@5..5 ""
                """);
    }

    @Test
    @DisplayName("higher levels bind more tightly in either input order")
    void appliesPrecedenceLevels() {
        final OperatorTable table = OperatorTable.builder()
                .infixLeft(1, kind(BINARY), kind(PLUS))
                .infixLeft(2, kind(BINARY), kind(STAR))
                .build();

        final ParseResult<Void> plusFirst = parse(table, PrattParsers::recordingAtom,
                piece(NUMBER, "1"), piece(PLUS, "+"), piece(NUMBER, "2"),
                piece(STAR, "*"), piece(NUMBER, "3"));
        final ParseResult<Void> starFirst = parse(table, PrattParsers::recordingAtom,
                piece(NUMBER, "1"), piece(STAR, "*"), piece(NUMBER, "2"),
                piece(PLUS, "+"), piece(NUMBER, "3"));

        assertAll(
                () -> assertThat(dump(plusFirst)).isEqualTo("""
                        ROOT@0..5
                          BINARY@0..5
                            LITERAL@0..1
                              NUMBER@0..1 "1"
                            PLUS@1..2 "+"
                            BINARY@2..5
                              LITERAL@2..3
                                NUMBER@2..3 "2"
                              STAR@3..4 "*"
                              LITERAL@4..5
                                NUMBER@4..5 "3"
                          EOF@5..5 ""
                        """),
                () -> assertThat(dump(starFirst)).isEqualTo("""
                        ROOT@0..5
                          BINARY@0..5
                            BINARY@0..3
                              LITERAL@0..1
                                NUMBER@0..1 "1"
                              STAR@1..2 "*"
                              LITERAL@2..3
                                NUMBER@2..3 "2"
                            PLUS@3..4 "+"
                            LITERAL@4..5
                              NUMBER@4..5 "3"
                          EOF@5..5 ""
                        """));
    }

    @Test
    @DisplayName("prefix chains are right nested and compare their level against following infix operators")
    void parsesPrefixOperators() {
        final OperatorTable tight = OperatorTable.builder()
                .infixLeft(2, kind(BINARY), kind(STAR))
                .prefix(3, kind(PREFIX), kind(MINUS))
                .build();
        final OperatorTable loose = OperatorTable.builder()
                .prefix(1, kind(PREFIX), kind(MINUS))
                .infixLeft(2, kind(BINARY), kind(STAR))
                .build();

        final ParseResult<Void> chain = parse(tight, PrattParsers::recordingAtom,
                piece(MINUS, "-"), piece(MINUS, "-"), piece(NUMBER, "1"));
        final ParseResult<Void> tightResult = parse(tight, PrattParsers::recordingAtom,
                piece(MINUS, "-"), piece(NUMBER, "1"), piece(STAR, "*"), piece(NUMBER, "2"));
        final ParseResult<Void> looseResult = parse(loose, PrattParsers::recordingAtom,
                piece(MINUS, "-"), piece(NUMBER, "1"), piece(STAR, "*"), piece(NUMBER, "2"));

        assertAll(
                () -> assertThat(dump(chain)).isEqualTo("""
                        ROOT@0..3
                          PREFIX@0..3
                            MINUS@0..1 "-"
                            PREFIX@1..3
                              MINUS@1..2 "-"
                              LITERAL@2..3
                                NUMBER@2..3 "1"
                          EOF@3..3 ""
                        """),
                () -> assertThat(dump(tightResult)).isEqualTo("""
                        ROOT@0..4
                          BINARY@0..4
                            PREFIX@0..2
                              MINUS@0..1 "-"
                              LITERAL@1..2
                                NUMBER@1..2 "1"
                            STAR@2..3 "*"
                            LITERAL@3..4
                              NUMBER@3..4 "2"
                          EOF@4..4 ""
                        """),
                () -> assertThat(dump(looseResult)).isEqualTo("""
                        ROOT@0..4
                          PREFIX@0..4
                            MINUS@0..1 "-"
                            BINARY@1..4
                              LITERAL@1..2
                                NUMBER@1..2 "1"
                              STAR@2..3 "*"
                              LITERAL@3..4
                                NUMBER@3..4 "2"
                          EOF@4..4 ""
                        """));
    }

    @Test
    @DisplayName("a same-level postfix wraps the completed prefix node")
    void appliesPostfixAfterSameLevelPrefix() {
        final OperatorTable table = OperatorTable.builder()
                .prefix(1, kind(PREFIX), kind(MINUS))
                .postfix(1, kind(POSTFIX), kind(BANG))
                .build();

        final ParseResult<Void> result = parse(table, PrattParsers::recordingAtom,
                piece(MINUS, "-"), piece(NUMBER, "1"), piece(BANG, "!"));

        assertThat(dump(result)).isEqualTo("""
                ROOT@0..3
                  POSTFIX@0..3
                    PREFIX@0..2
                      MINUS@0..1 "-"
                      LITERAL@1..2
                        NUMBER@1..2 "1"
                    BANG@2..3 "!"
                  EOF@3..3 ""
                """);
    }

    @Test
    @DisplayName("a same-level right infix enters a prefix operand")
    void appliesRightInfixInsideSameLevelPrefix() {
        final OperatorTable table = OperatorTable.builder()
                .prefix(1, kind(PREFIX), kind(MINUS))
                .infixRight(1, kind(BINARY), kind(EQ))
                .build();

        final ParseResult<Void> result = parse(table, PrattParsers::recordingAtom,
                piece(MINUS, "-"), piece(IDENT, "a"), piece(EQ, "="), piece(IDENT, "b"));

        assertThat(dump(result)).isEqualTo("""
                ROOT@0..4
                  PREFIX@0..4
                    MINUS@0..1 "-"
                    BINARY@1..4
                      LITERAL@1..2
                        IDENT@1..2 "a"
                      EQ@2..3 "="
                      LITERAL@3..4
                        IDENT@3..4 "b"
                  EOF@4..4 ""
                """);
    }

    @Test
    @DisplayName("a same-level left infix enters the right operand of a ternary")
    void appliesLeftInfixInsideSameLevelTernary() {
        final OperatorTable table = OperatorTable.builder()
                .ternary(1, kind(CONDITIONAL), kind(QUESTION), kind(COLON))
                .infixLeft(1, kind(BINARY), kind(PLUS))
                .build();

        final ParseResult<Void> result = parse(table, PrattParsers::recordingAtom,
                piece(IDENT, "a"), piece(QUESTION, "?"), piece(IDENT, "b"), piece(COLON, ":"),
                piece(IDENT, "c"), piece(PLUS, "+"), piece(IDENT, "d"));

        assertThat(dump(result)).isEqualTo("""
                ROOT@0..7
                  CONDITIONAL@0..7
                    LITERAL@0..1
                      IDENT@0..1 "a"
                    QUESTION@1..2 "?"
                    LITERAL@2..3
                      IDENT@2..3 "b"
                    COLON@3..4 ":"
                    BINARY@4..7
                      LITERAL@4..5
                        IDENT@4..5 "c"
                      PLUS@5..6 "+"
                      LITERAL@6..7
                        IDENT@6..7 "d"
                  EOF@7..7 ""
                """);
    }

    @Test
    @DisplayName("delimited postfix operators chain and allow an empty inner rule")
    void parsesDelimitedPostfix() {
        final Rule optionalLiteral = parser -> {
            if (parser.current().id() != kind(R_BRACKET).id()) {
                PrattParsers.recordingAtom(parser);
            }
        };
        final OperatorTable table = OperatorTable.builder()
                .postfixDelimited(1, kind(INDEX), kind(L_BRACKET), kind(R_BRACKET), optionalLiteral)
                .build();

        final ParseResult<Void> chained = parse(table, PrattParsers::recordingAtom,
                piece(IDENT, "a"), piece(L_BRACKET, "["), piece(NUMBER, "1"), piece(R_BRACKET, "]"),
                piece(L_BRACKET, "["), piece(NUMBER, "2"), piece(R_BRACKET, "]"));
        final ParseResult<Void> empty = parse(table, PrattParsers::recordingAtom,
                piece(IDENT, "a"), piece(L_BRACKET, "["), piece(R_BRACKET, "]"));

        assertAll(
                () -> assertThat(dump(chained)).isEqualTo("""
                        ROOT@0..7
                          INDEX@0..7
                            INDEX@0..4
                              LITERAL@0..1
                                IDENT@0..1 "a"
                              L_BRACKET@1..2 "["
                              LITERAL@2..3
                                NUMBER@2..3 "1"
                              R_BRACKET@3..4 "]"
                            L_BRACKET@4..5 "["
                            LITERAL@5..6
                              NUMBER@5..6 "2"
                            R_BRACKET@6..7 "]"
                          EOF@7..7 ""
                        """),
                () -> assertThat(dump(empty)).isEqualTo("""
                        ROOT@0..3
                          INDEX@0..3
                            LITERAL@0..1
                              IDENT@0..1 "a"
                            L_BRACKET@1..2 "["
                            R_BRACKET@2..3 "]"
                          EOF@3..3 ""
                        """),
                () -> assertThat(empty.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("a missing delimited close reports AN0200 and preserves a partial index node")
    void recoversMissingDelimitedClose() {
        final OperatorTable table = OperatorTable.builder()
                .postfixDelimited(1, kind(INDEX), kind(L_BRACKET), kind(R_BRACKET),
                        parser -> PrattParsers.recordingAtom(parser))
                .build();

        final ParseResult<Void> result = parse(table, PrattParsers::recordingAtom,
                piece(IDENT, "a"), piece(L_BRACKET, "["), piece(NUMBER, "1"));

        assertAll(
                () -> assertThat(dump(result)).contains("INDEX@0..3", "L_BRACKET@1..2", "LITERAL@2..3"),
                () -> assertThat(result.diagnostics()).hasSize(1),
                () -> assertThat(result.diagnostics().getFirst().code()).isEqualTo(ParseCodes.EXPECTED_TOKEN),
                () -> assertThat(result.diagnostics().getFirst().message().toPlainString())
                        .isEqualTo("expected `]`, found end of input"));
    }

    @Test
    @DisplayName("ternary operators parse right-associatively")
    void parsesTernaryOperators() {
        final OperatorTable table = OperatorTable.builder()
                .ternary(1, kind(CONDITIONAL), kind(QUESTION), kind(COLON))
                .build();

        final ParseResult<Void> simple = parse(table, PrattParsers::recordingAtom,
                piece(IDENT, "a"), piece(QUESTION, "?"), piece(IDENT, "b"),
                piece(COLON, ":"), piece(IDENT, "c"));
        final ParseResult<Void> nested = parse(table, PrattParsers::recordingAtom,
                piece(IDENT, "a"), piece(QUESTION, "?"), piece(IDENT, "b"), piece(COLON, ":"),
                piece(IDENT, "c"), piece(QUESTION, "?"), piece(IDENT, "d"), piece(COLON, ":"),
                piece(IDENT, "e"));

        assertAll(
                () -> assertThat(dump(simple)).isEqualTo("""
                        ROOT@0..5
                          CONDITIONAL@0..5
                            LITERAL@0..1
                              IDENT@0..1 "a"
                            QUESTION@1..2 "?"
                            LITERAL@2..3
                              IDENT@2..3 "b"
                            COLON@3..4 ":"
                            LITERAL@4..5
                              IDENT@4..5 "c"
                          EOF@5..5 ""
                        """),
                () -> assertThat(dump(nested)).isEqualTo("""
                        ROOT@0..9
                          CONDITIONAL@0..9
                            LITERAL@0..1
                              IDENT@0..1 "a"
                            QUESTION@1..2 "?"
                            LITERAL@2..3
                              IDENT@2..3 "b"
                            COLON@3..4 ":"
                            CONDITIONAL@4..9
                              LITERAL@4..5
                                IDENT@4..5 "c"
                              QUESTION@5..6 "?"
                              LITERAL@6..7
                                IDENT@6..7 "d"
                              COLON@7..8 ":"
                              LITERAL@8..9
                                IDENT@8..9 "e"
                          EOF@9..9 ""
                        """));
    }

    @Test
    @DisplayName("ternary operators recover missing middle and separator constructs")
    void recoversMalformedTernaryOperators() {
        final OperatorTable table = OperatorTable.builder()
                .ternary(1, kind(CONDITIONAL), kind(QUESTION), kind(COLON))
                .build();

        final ParseResult<Void> missingMiddle = parse(table, PrattParsers::recordingAtom,
                piece(IDENT, "a"), piece(QUESTION, "?"), piece(COLON, ":"), piece(IDENT, "b"));
        final ParseResult<Void> missingColon = parse(table, PrattParsers::recordingAtom,
                piece(IDENT, "a"), piece(QUESTION, "?"), piece(IDENT, "b"), piece(IDENT, "c"));

        assertAll(
                () -> assertThat(missingMiddle.diagnostics()).hasSize(1),
                () -> assertThat(missingMiddle.diagnostics().getFirst().message().toPlainString())
                        .isEqualTo("expected expression or number, found `:`"),
                () -> assertThat(dump(missingMiddle)).contains("CONDITIONAL@0..4", "COLON@2..3"),
                () -> assertThat(missingColon.diagnostics()).hasSize(1),
                () -> assertThat(missingColon.diagnostics().getFirst().message().toPlainString())
                        .isEqualTo("expected `:`, found `c`"),
                () -> assertThat(dump(missingColon)).contains("CONDITIONAL@0..4", "IDENT@3..4 \"c\""));
    }

    @Test
    @DisplayName("a joint glued operator wins over its plain first component")
    void prefersGluedOperators() {
        final OperatorTable table = OperatorTable.builder()
                .infixLeft(1, kind(BINARY), kind(GT))
                .infixGlued(2, OperatorTable.Associativity.LEFT, kind(BINARY), kind(SHR), kind(GT), kind(GT))
                .build();

        final ParseResult<Void> glued = parse(table, PrattParsers::recordingAtom,
                piece(IDENT, "a"), piece(GT, ">"), piece(GT, ">"), piece(IDENT, "b"));
        final ParseResult<Void> plain = parse(table, PrattParsers::recordingAtom,
                piece(IDENT, "a"), piece(GT, ">"), piece(IDENT, "b"));
        final ParseResult<Void> separated = parse(table, PrattParsers::recordingAtom,
                piece(IDENT, "a"), piece(GT, ">"), piece(WHITESPACE, " "),
                piece(GT, ">"), piece(IDENT, "b"));

        assertAll(
                () -> assertThat(dump(glued)).contains("SHR@1..3 \">>\"").doesNotContain("GT@"),
                () -> assertThat(dump(plain)).contains("GT@1..2 \">\"").doesNotContain("SHR@"),
                () -> assertThat(dump(separated)).contains("GT@1..2 \">\"").doesNotContain("SHR@"),
                () -> assertThat(separated.diagnostics()).hasSize(1));
    }

    @Test
    @DisplayName("a non-associative chain reports once with both operator spans and help")
    void diagnosesNonAssociativeChain() {
        final OperatorTable table = OperatorTable.builder()
                .infixNonAssociative(1, kind(COMPARISON), kind(EQ_EQ))
                .build();

        final ParseResult<Void> result = parse(table, PrattParsers::recordingAtom,
                piece(IDENT, "a"), piece(EQ_EQ, "=="), piece(IDENT, "b"),
                piece(EQ_EQ, "=="), piece(IDENT, "c"));
        final Diagnostic diagnostic = result.diagnostics().getFirst();
        final Label primary = diagnostic.labels().get(0);
        final Label secondary = diagnostic.labels().get(1);

        assertAll(
                () -> assertThat(dump(result)).isEqualTo("""
                        ROOT@0..7
                          COMPARISON@0..7
                            COMPARISON@0..4
                              LITERAL@0..1
                                IDENT@0..1 "a"
                              EQ_EQ@1..3 "=="
                              LITERAL@3..4
                                IDENT@3..4 "b"
                            !AN0204@4..6 "operator `==` cannot be chained"
                            EQ_EQ@4..6 "=="
                            LITERAL@6..7
                              IDENT@6..7 "c"
                          EOF@7..7 ""
                        """),
                () -> assertThat(result.diagnostics()).hasSize(1),
                () -> assertThat(diagnostic.code()).isEqualTo(ParseCodes.OPERATOR_NOT_CHAINABLE),
                () -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("operator `==` cannot be chained"),
                () -> assertThat(primary.span().start()).isEqualTo(4),
                () -> assertThat(primary.span().end()).isEqualTo(6),
                () -> assertThat(primary.message()).isNull(),
                () -> assertThat(secondary.span().start()).isEqualTo(1),
                () -> assertThat(secondary.span().end()).isEqualTo(3),
                () -> assertThat(Objects.requireNonNull(secondary.message()).toPlainString())
                        .isEqualTo("first operator of the chain"),
                () -> assertThat(diagnostic.notes().getFirst().message().toPlainString())
                        .isEqualTo("add parentheses to group the operands"),
                () -> assertThat(result.status()).isEqualTo(InputStatus.INVALID));
    }

    @Test
    @DisplayName("long and independent non-associative chains report at most once per chain")
    void limitsNonAssociativeDiagnosticsPerChain() {
        final OperatorTable table = OperatorTable.builder()
                .infixLeft(1, kind(BINARY), kind(PLUS))
                .infixNonAssociative(2, kind(COMPARISON), kind(EQ_EQ))
                .build();

        final ParseResult<Void> longChain = parse(table, PrattParsers::recordingAtom,
                piece(IDENT, "a"), piece(EQ_EQ, "=="), piece(IDENT, "b"),
                piece(EQ_EQ, "=="), piece(IDENT, "c"), piece(EQ_EQ, "=="), piece(IDENT, "d"));
        final ParseResult<Void> independent = parse(table, PrattParsers::recordingAtom,
                piece(IDENT, "a"), piece(EQ_EQ, "=="), piece(IDENT, "b"), piece(EQ_EQ, "=="),
                piece(IDENT, "c"), piece(PLUS, "+"),
                piece(IDENT, "d"), piece(EQ_EQ, "=="), piece(IDENT, "e"), piece(EQ_EQ, "=="),
                piece(IDENT, "f"));

        assertAll(
                () -> assertThat(longChain.diagnostics()).hasSize(1),
                () -> assertThat(independent.diagnostics()).hasSize(2));
    }

    @Test
    @DisplayName("different node kinds at one left-shaped level do not form a non-associative chain")
    void separatesNonAssociativeGroupsByNodeKind() {
        final OperatorTable table = OperatorTable.builder()
                .infixLeft(1, kind(BINARY), kind(PLUS))
                .infixNonAssociative(1, kind(COMPARISON), kind(EQ_EQ))
                .build();

        final ParseResult<Void> result = parse(table, PrattParsers::recordingAtom,
                piece(IDENT, "a"), piece(PLUS, "+"), piece(IDENT, "b"),
                piece(EQ_EQ, "=="), piece(IDENT, "c"));

        assertThat(result.diagnostics()).isEmpty();
    }

    @Test
    @DisplayName("parenthesized atoms start a separate non-associative chain")
    void parenthesesSeparateNonAssociativeChains() {
        final OperatorTable table = OperatorTable.builder()
                .infixNonAssociative(1, kind(COMPARISON), kind(EQ_EQ))
                .build();
        final Pratt.Atom[] atom = new Pratt.Atom[1];
        atom[0] = parser -> {
            if (parser.current().id() != kind(L_PAREN).id()) {
                return PrattParsers.recordingAtom(parser);
            }
            final Marker marker = parser.open();
            parser.bump();
            Pratt.expression(parser, table, atom[0]);
            parser.expect(kind(R_PAREN));
            return marker.complete(kind(PrattKind.PAREN));
        };

        final ParseResult<Void> result = parse(table, atom[0],
                piece(L_PAREN, "("), piece(IDENT, "a"), piece(EQ_EQ, "=="), piece(IDENT, "b"),
                piece(R_PAREN, ")"), piece(EQ_EQ, "=="), piece(IDENT, "c"));

        assertThat(result.diagnostics()).isEmpty();
    }

    @Test
    @DisplayName("missing operands produce partial nodes and leave the unexpected token unconsumed")
    void recoversMissingOperands() {
        final OperatorTable table = OperatorTable.builder()
                .infixLeft(1, kind(BINARY), kind(PLUS))
                .build();
        final ParseResult<Void> atEnd = parse(table, PrattParsers::recordingAtom,
                piece(NUMBER, "1"), piece(PLUS, "+"));
        final TokenBuffer invalid = PrattParsers.buffer(
                piece(NUMBER, "1"), piece(PLUS, "+"), piece(STAR, "*"), piece(NUMBER, "2"));
        final ParseResult<CompletedMarker> nonRecording = PrattParsers.valueResult(
                invalid, ParseOptions.tree(), parser -> Pratt.expression(parser, table,
                        PrattParsers::nonRecordingAtom));
        final ParseResult<CompletedMarker> recording = PrattParsers.valueResult(
                invalid, ParseOptions.tree(), parser -> Pratt.expression(parser, table,
                        PrattParsers::recordingAtom));

        assertAll(
                () -> assertThat(dump(atEnd)).contains("BINARY@0..2", "PLUS@1..2"),
                () -> assertThat(atEnd.diagnostics().getFirst().code()).isEqualTo(ParseCodes.EXPECTED_TOKEN),
                () -> assertThat(atEnd.status()).isEqualTo(InputStatus.INCOMPLETE),
                () -> assertThat(nonRecording.diagnostics().getFirst().message().toPlainString())
                        .isEqualTo("expected expression, found `*`"),
                () -> assertThat(recording.diagnostics().getFirst().message().toPlainString())
                        .isEqualTo("expected expression or number, found `*`"),
                () -> assertThat(nonRecording.endPosition()).isEqualTo(2),
                () -> assertThat(recording.endPosition()).isEqualTo(2));
    }

    @Test
    @DisplayName("minimum levels include their boundary and leave weaker operators unconsumed")
    void appliesMinimumLevelBoundary() {
        final OperatorTable table = OperatorTable.builder()
                .infixLeft(1, kind(BINARY), kind(PLUS))
                .infixLeft(2, kind(BINARY), kind(STAR))
                .build();
        final TokenBuffer tokens = PrattParsers.buffer(
                piece(NUMBER, "2"), piece(STAR, "*"), piece(NUMBER, "3"),
                piece(PLUS, "+"), piece(NUMBER, "4"));
        final Parser highParser = PrattParsers.parser(tokens, ParseOptions.tree());
        final CompletedMarker high = Pratt.expression(highParser, table, PrattParsers::recordingAtom, 2);
        final Parser lowParser = PrattParsers.parser(tokens, ParseOptions.tree());
        final CompletedMarker low = Pratt.expression(lowParser, table, PrattParsers::recordingAtom, 1);
        final OperatorTable maximumTable = OperatorTable.builder()
                .infixLeft(1000, kind(BINARY), kind(PLUS))
                .build();
        final Parser maximumParser = PrattParsers.parser(PrattParsers.buffer(
                piece(NUMBER, "1"), piece(PLUS, "+"), piece(NUMBER, "2")), ParseOptions.tree());
        final CompletedMarker maximum = Pratt.expression(
                maximumParser, maximumTable, PrattParsers::recordingAtom, 1000);

        assertAll(
                () -> assertThat(high).isNotNull(),
                () -> assertThat(highParser.position()).isEqualTo(3),
                () -> assertThat(low).isNotNull(),
                () -> assertThat(lowParser.position()).isEqualTo(5),
                () -> assertThat(maximum).isNotNull(),
                () -> assertThat(maximumParser.position()).isEqualTo(3),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> Pratt.expression(lowParser, table, PrattParsers::recordingAtom, -1))
                        .withMessage("minLevel must be in [0, 1000]: -1"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> Pratt.expression(lowParser, table, PrattParsers::recordingAtom, 1001))
                        .withMessage("minLevel must be in [0, 1000]: 1001"));
    }

    @Test
    @DisplayName("prefix operators apply at every minimum level while an operand is awaited")
    void appliesPrefixOperatorsRegardlessOfMinimumLevel() {
        final OperatorTable table = OperatorTable.builder()
                .prefix(1, kind(PREFIX), kind(MINUS))
                .infixLeft(1, kind(BINARY), kind(PLUS))
                .build();
        final TokenBuffer tokens = PrattParsers.buffer(piece(MINUS, "-"), piece(NUMBER, "1"));
        final ParseResult<Void> result = PrattParsers.treeResult(tokens, ParseOptions.tree(),
                parser -> Pratt.expression(parser, table, PrattParsers::recordingAtom, 1000));

        assertAll(
                () -> assertThat(result.endPosition()).isEqualTo(2),
                () -> assertThat(result.diagnostics()).isEmpty(),
                () -> assertThat(dump(result)).contains("PREFIX@0..2", "MINUS@0..1 \"-\""));
    }

    @Test
    @DisplayName("a level-one-thousand operator is admitted at the maximum minimum-level boundary")
    void acceptsMaximumMinimumLevelBoundary() {
        final OperatorTable table = OperatorTable.builder()
                .infixLeft(1000, kind(BINARY), kind(PLUS))
                .build();
        final TokenBuffer tokens = PrattParsers.buffer(
                piece(NUMBER, "1"), piece(PLUS, "+"), piece(NUMBER, "2"));

        final ParseResult<Void> result = PrattParsers.treeResult(tokens, ParseOptions.tree(),
                parser -> Pratt.expression(parser, table, PrattParsers::recordingAtom, 1000));

        assertAll(
                () -> assertThat(result.endPosition()).isEqualTo(3),
                () -> assertThat(result.diagnostics()).isEmpty(),
                () -> assertThat(dump(result)).contains("BINARY@0..3"));
    }

    @Test
    @DisplayName("a glued candidate ending at EOF falls back to its plain first-component operator")
    void fallsBackFromGluedCandidateAtEndOfInput() {
        final OperatorTable table = OperatorTable.builder()
                .infixLeft(1, kind(BINARY), kind(GT))
                .infixGlued(2, OperatorTable.Associativity.LEFT, kind(BINARY), kind(SHR),
                        kind(GT), kind(GT))
                .build();

        final ParseResult<Void> result = parse(table, PrattParsers::recordingAtom,
                piece(IDENT, "a"), piece(GT, ">"));

        assertAll(
                () -> assertThat(dump(result)).contains("GT@1..2 \">\"").doesNotContain("SHR@"),
                () -> assertThat(result.diagnostics()).hasSize(1),
                () -> assertThat(result.diagnostics().getFirst().code()).isEqualTo(ParseCodes.EXPECTED_TOKEN));
    }

    @Test
    @DisplayName("a reporting atom may consume null while the driver completes a partial node")
    void acceptsConsumingNullAtom() {
        final OperatorTable table = OperatorTable.builder()
                .infixLeft(1, kind(BINARY), kind(PLUS))
                .build();
        final Pratt.Atom atom = parser -> {
            if (parser.current().id() == kind(STAR).id()) {
                parser.bump();
                parser.expected("expression");
                parser.errorExpected();
                return null;
            }
            return PrattParsers.recordingAtom(parser);
        };

        final ParseResult<Void> result = parse(table, atom,
                piece(NUMBER, "1"), piece(PLUS, "+"), piece(STAR, "*"));

        assertAll(
                () -> assertThat(result.endPosition()).isEqualTo(3),
                () -> assertThat(result.diagnostics()).hasSize(1),
                () -> assertThat(result.diagnostics().getFirst().code()).isEqualTo(ParseCodes.EXPECTED_TOKEN),
                () -> assertThat(dump(result)).contains("BINARY@0..3", "STAR@2..3 \"*\""));
    }

    @Test
    @DisplayName("a non-consuming non-null atom terminates and leaves the current token for finalization")
    void acceptsEmptyAtomWithoutLooping() {
        final OperatorTable table = OperatorTable.builder()
                .infixLeft(1, kind(BINARY), kind(PLUS))
                .build();
        final Pratt.Atom atom = parser -> parser.open().complete(kind(PrattKind.LITERAL));

        final ParseResult<Void> result = parse(table, atom, piece(R_PAREN, ")"));

        assertAll(
                () -> assertThat(result.endPosition()).isZero(),
                () -> assertThat(result.diagnostics()).hasSize(1),
                () -> assertThat(result.diagnostics().getFirst().code())
                        .isEqualTo(ParseCodes.UNEXPECTED_TRAILING_INPUT),
                () -> assertThat(dump(result)).contains("LITERAL@0..0", "R_PAREN@0..1 \")\""));
    }

    @Test
    @DisplayName("delimited nesting overflow consumes the complete group inside the postfix node")
    void handlesDelimitedNestingOverflow() {
        final OperatorTable table = OperatorTable.builder()
                .postfixDelimited(1, kind(INDEX), kind(L_BRACKET), kind(R_BRACKET), parser -> {
                })
                .build();
        final TokenBuffer tokens = PrattParsers.buffer(
                piece(IDENT, "a"), piece(L_BRACKET, "["), piece(NUMBER, "1"), piece(R_BRACKET, "]"));

        final ParseResult<Void> result = PrattParsers.treeResult(tokens,
                ParseOptions.tree().withMaxNesting(1),
                parser -> Pratt.expression(parser, table, PrattParsers::recordingAtom));

        assertAll(
                () -> assertThat(result.endPosition()).isEqualTo(4),
                () -> assertThat(result.diagnostics()).hasSize(1),
                () -> assertThat(result.diagnostics().getFirst().code()).isEqualTo(ParseCodes.NESTING_TOO_DEEP),
                () -> assertThat(dump(result)).contains("INDEX@0..4", "ERROR@1..4"));
    }

    @Test
    @DisplayName("repeated unclosed delimited postfixes always consume their opening token")
    void progressesAcrossUnclosedDelimitedPostfixes() {
        final OperatorTable table = OperatorTable.builder()
                .postfixDelimited(1, kind(INDEX), kind(L_BRACKET), kind(R_BRACKET), parser -> {
                })
                .build();

        final ParseResult<Void> result = parse(table, PrattParsers::recordingAtom,
                piece(IDENT, "a"), piece(L_BRACKET, "["), piece(L_BRACKET, "["),
                piece(L_BRACKET, "["), piece(L_BRACKET, "["));

        assertAll(
                () -> assertThat(result.endPosition()).isEqualTo(5),
                () -> assertThat(result.diagnostics()).hasSize(4),
                () -> assertThat(dump(result)).contains("INDEX@0..5"));
    }

    @Test
    @DisplayName("a glued non-associative chain labels only each operator's first raw token")
    void labelsFirstRawTokenOfGluedNonAssociativeOperators() {
        final OperatorTable table = OperatorTable.builder()
                .infixGlued(1, OperatorTable.Associativity.NONE, kind(COMPARISON), kind(SHR),
                        kind(GT), kind(GT))
                .build();

        final ParseResult<Void> result = parse(table, PrattParsers::recordingAtom,
                piece(IDENT, "a"), piece(GT, ">"), piece(GT, ">"), piece(IDENT, "b"),
                piece(GT, ">"), piece(GT, ">"), piece(IDENT, "c"));
        final Diagnostic diagnostic = result.diagnostics().getFirst();

        assertAll(
                () -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("operator `>>` cannot be chained"),
                () -> assertThat(diagnostic.labels().get(0).span().start()).isEqualTo(4),
                () -> assertThat(diagnostic.labels().get(0).span().end()).isEqualTo(5),
                () -> assertThat(diagnostic.labels().get(1).span().start()).isEqualTo(1),
                () -> assertThat(diagnostic.labels().get(1).span().end()).isEqualTo(2),
                () -> assertThat(dump(result)).contains("SHR@1..3 \">>\"", "SHR@4..6 \">>\""));
    }

    @Test
    @DisplayName("public expression entry rejects null arguments and foreign tables")
    @SuppressWarnings({"NullAway", "DataFlowIssue"})
    void validatesEntryArguments() {
        final OperatorTable table = OperatorTable.builder()
                .infixLeft(1, kind(BINARY), kind(PLUS))
                .build();
        final Parser parser = PrattParsers.parser(PrattParsers.buffer(), ParseOptions.tree());
        final OperatorTable foreign = OperatorTable.builder(PrattParsers.ForeignKind.KINDS)
                .infixLeft(1, PrattParsers.ForeignKind.ROOT, PrattParsers.ForeignKind.OP)
                .build();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(
                        () -> Pratt.expression(null, table, PrattParsers::recordingAtom)).withMessage("parser"),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> Pratt.expression(parser, null, PrattParsers::recordingAtom)).withMessage("table"),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> Pratt.expression(parser, table, null)).withMessage("atom"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> Pratt.expression(parser, foreign, PrattParsers::recordingAtom))
                        .withMessage("operator table belongs to a different registry"));
    }

    @Test
    @DisplayName("tree and no-tree modes consume and diagnose the same non-associative input")
    void treeModesAreDifferentiallyEquivalent() {
        final OperatorTable table = OperatorTable.builder()
                .infixNonAssociative(1, kind(COMPARISON), kind(EQ_EQ))
                .build();
        final TokenBuffer tokens = PrattParsers.buffer(
                piece(IDENT, "a"), piece(EQ_EQ, "=="), piece(IDENT, "b"),
                piece(EQ_EQ, "=="), piece(IDENT, "c"));
        final ParseResult<CompletedMarker> events = Parsing.parse(tokens, ParseOptions.tree(), Diagnostics.create(),
                parser -> parser, parser -> Pratt.expression(parser, table, PrattParsers::recordingAtom));
        final ParseResult<CompletedMarker> none = Parsing.parse(tokens, ParseOptions.defaults(), Diagnostics.create(),
                parser -> parser, parser -> Pratt.expression(parser, table, PrattParsers::recordingAtom));

        assertAll(
                () -> assertThat(events.value()).isNotNull(),
                () -> assertThat(none.value()).isNotNull(),
                () -> assertThat(none.events()).isNull(),
                () -> assertThat(none.diagnostics()).isEqualTo(events.diagnostics()),
                () -> assertThat(none.suppressedDiagnostics()).isEqualTo(events.suppressedDiagnostics()),
                () -> assertThat(none.status()).isEqualTo(events.status()),
                () -> assertThat(none.endPosition()).isEqualTo(events.endPosition()));
    }

    @Test
    @DisplayName("nesting overflow returns null after consuming the balanced group and reports AN0202 once")
    void handlesNestingOverflow() {
        final OperatorTable table = OperatorTable.builder()
                .infixLeft(1, kind(BINARY), kind(PLUS))
                .build();
        final Pratt.Atom[] atom = new Pratt.Atom[1];
        atom[0] = parser -> {
            if (parser.current().id() != kind(L_PAREN).id()) {
                return PrattParsers.recordingAtom(parser);
            }
            final Marker marker = parser.open();
            parser.bump();
            final CompletedMarker nested = Pratt.expression(parser, table, atom[0]);
            parser.expect(kind(R_PAREN));
            if (nested == null) {
                return marker.complete(kind(PrattKind.PAREN));
            }
            return marker.complete(kind(PrattKind.PAREN));
        };
        final TokenBuffer tokens = PrattParsers.buffer(
                piece(L_PAREN, "("), piece(L_PAREN, "("), piece(NUMBER, "1"),
                piece(R_PAREN, ")"), piece(R_PAREN, ")"));
        final ParseResult<Void> result = PrattParsers.treeResult(tokens,
                ParseOptions.tree().withMaxNesting(1),
                parser -> Pratt.expression(parser, table, atom[0]));

        assertAll(
                () -> assertThat(result.diagnostics()).hasSize(1),
                () -> assertThat(result.diagnostics().getFirst().code()).isEqualTo(ParseCodes.NESTING_TOO_DEEP),
                () -> assertThat(dump(result)).contains("ERROR@1..4", "PAREN@0..5"));
    }

    @Test
    @DisplayName("missing-operand tree reduction cascades poll cancellation within one thousand twenty-four frames")
    void cancelsMissingOperandTreeReductionCascade() {
        final int operators = 2_048;
        final PrattParsers.Piece[] pieces = new PrattParsers.Piece[operators + 1];
        for (int index = 0; index < operators; index++) {
            pieces[index] = piece(MINUS, "-");
        }
        pieces[operators] = piece(R_PAREN, ")");
        final AtomicInteger checks = new AtomicInteger();
        final ParseOptions options = ParseOptions.forTests().withCancellation(
                () -> checks.incrementAndGet() >= 2);
        final Parser parser = PrattParsers.parser(PrattParsers.buffer(pieces), options);
        final OperatorTable table = OperatorTable.builder()
                .prefix(1, kind(PREFIX), kind(MINUS))
                .build();

        assertThatThrownBy(() -> Pratt.expression(parser, table, PrattParsers::recordingAtom))
                .isSameAs(CancelledException.shared());
        assertThat(checks).hasValue(2);
    }

    @Test
    @DisplayName("pure reduction cascades poll cancellation within one thousand twenty-four frames")
    void cancelsReductionCascade() {
        final int operators = 2_048;
        final PrattParsers.Piece[] pieces = new PrattParsers.Piece[operators + 1];
        for (int index = 0; index < operators; index++) {
            pieces[index] = piece(MINUS, "-");
        }
        pieces[operators] = piece(NUMBER, "1");
        final AtomicInteger checks = new AtomicInteger();
        final ParseOptions options = ParseOptions.forTests().withCancellation(
                () -> checks.incrementAndGet() >= 2);
        final Parser parser = PrattParsers.parser(PrattParsers.buffer(pieces), options);
        final OperatorTable table = OperatorTable.builder()
                .prefix(1, kind(PREFIX), kind(MINUS))
                .build();

        assertThatThrownBy(() -> Pratt.expression(parser, table, PrattParsers::recordingAtom))
                .isSameAs(CancelledException.shared());
        assertThat(checks).hasValue(2);
    }

    /**
     * Runs one tree-mode expression parse with the supplied atom.
     *
     * @param table the operator table
     * @param atom the primary callback
     * @param pieces literal input pieces
     * @return the immutable parse result
     */
    @NotNull
    private static ParseResult<Void> parse(@NotNull final OperatorTable table, @NotNull final Pratt.Atom atom,
                                           @NotNull final PrattParsers.Piece... pieces) {
        return PrattParsers.treeResult(PrattParsers.buffer(pieces), ParseOptions.tree(),
                parser -> Pratt.expression(parser, table, atom));
    }

    /**
     * Returns the event dump of one required tree-mode result.
     *
     * @param result the tree parse result
     * @return the deterministic event dump
     */
    @NotNull
    private static String dump(@NotNull final ParseResult<?> result) {
        final ParseEvents events = Objects.requireNonNull(result.events(), "events");
        return events.dump();
    }

    /**
     * Resolves one fixture declaration.
     *
     * @param declaration the declaration to resolve
     * @return the shared syntax kind
     */
    @NotNull
    private static SyntaxKind kind(@NotNull final PrattKind declaration) {
        return PrattParsers.kind(declaration);
    }

    /**
     * Creates one literal fixture token.
     *
     * @param declaration the token declaration
     * @param text the exact token spelling
     * @return a new literal piece
     */
    @NotNull
    private static PrattParsers.Piece piece(@NotNull final PrattKind declaration, @NotNull final String text) {
        return PrattParsers.piece(declaration, text);
    }
}
