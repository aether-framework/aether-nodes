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

import de.splatgames.aether.nodes.kind.SyntaxKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies ordinary, remapped, glued and conditional token consumption.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParserConsumeTest {

    @Test
    @DisplayName("ordinary and remapped consumption records the selected token kinds")
    void recordsOrdinaryAndRemappedTokens() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(
                TestParsers.piece(ParseKind.IDENT, "a"),
                TestParsers.piece(ParseKind.IDENT, "b")), ParseOptions.tree());
        final Marker root = parser.open();
        parser.bump();
        parser.bumpRemap(TestParsers.kind(ParseKind.NUMBER));
        root.complete(TestParsers.kind(ParseKind.ROOT));
        final ParseEvents events = parser.finish();

        assertThat(events.dump()).isEqualTo("""
                ROOT@0..2
                  IDENT@0..1 "a"
                  NUMBER@1..2 "b"
                  EOF@2..2 ""
                """);
    }

    @Test
    @DisplayName("glued consumption records one token covering two adjacent raw tokens")
    void recordsGluedToken() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(
                TestParsers.piece(ParseKind.GT, ">"),
                TestParsers.piece(ParseKind.GT, ">")), ParseOptions.tree());
        final Marker root = parser.open();
        parser.bumpGlued(TestParsers.kind(ParseKind.SHIFT_RIGHT), 2);
        root.complete(TestParsers.kind(ParseKind.ROOT));
        final ParseEvents events = parser.finish();

        assertThat(events.dump()).isEqualTo("""
                ROOT@0..2
                  SHIFT_RIGHT@0..2 ">>"
                  EOF@2..2 ""
                """);
    }

    @Test
    @DisplayName("glued consumption records one token covering three adjacent raw tokens")
    void recordsThreeTokenGluedToken() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(
                TestParsers.piece(ParseKind.GT, ">"),
                TestParsers.piece(ParseKind.GT, ">"),
                TestParsers.piece(ParseKind.GT, ">")), ParseOptions.tree());
        final Marker root = parser.open();
        parser.bumpGlued(TestParsers.kind(ParseKind.SHIFT_RIGHT), 3);
        root.complete(TestParsers.kind(ParseKind.ROOT));
        final ParseEvents events = parser.finish();

        assertThat(events.dump()).isEqualTo("""
                ROOT@0..3
                  SHIFT_RIGHT@0..3 ">>>"
                  EOF@3..3 ""
                """);
    }

    @Test
    @DisplayName("glued consumption rejects trivia-separated tokens and groups reaching EOF")
    void rejectsInvalidGlue() {
        final Parser separated = TestParsers.parser(TestParsers.buffer(
                TestParsers.piece(ParseKind.GT, ">"),
                TestParsers.piece(ParseKind.WHITESPACE, " "),
                TestParsers.piece(ParseKind.GT, ">")), ParseOptions.tree());
        final Parser tooShort = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.GT, ">")), ParseOptions.tree());

        assertAll(
                () -> assertThatThrownBy(() -> separated.bumpGlued(
                        TestParsers.kind(ParseKind.SHIFT_RIGHT), 2))
                        .isInstanceOfSatisfying(GrammarException.class,
                                exception -> assertThat(exception.code())
                                        .isSameAs(ParseCodes.GRAMMAR_CONTRACT_VIOLATED)),
                () -> assertThatThrownBy(() -> tooShort.bumpGlued(
                        TestParsers.kind(ParseKind.SHIFT_RIGHT), 2))
                        .isInstanceOfSatisfying(GrammarException.class,
                                exception -> assertThat(exception.code())
                                        .isSameAs(ParseCodes.GRAMMAR_CONTRACT_VIOLATED)),
                () -> assertThat(separated.position()).isZero(),
                () -> assertThat(tooShort.position()).isZero());
    }

    @Test
    @DisplayName("eat advances only on a matching non-EOF kind")
    void eatsConditionally() {
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "a")), ParseOptions.defaults());

        assertAll(
                () -> assertThat(parser.eat(TestParsers.kind(ParseKind.NUMBER))).isFalse(),
                () -> assertThat(parser.position()).isZero(),
                () -> assertThat(parser.eat(TestParsers.kind(ParseKind.IDENT))).isTrue(),
                () -> assertThat(parser.position()).isEqualTo(1),
                () -> assertThat(parser.eat(TestParsers.kind(ParseKind.EOF))).isFalse(),
                () -> assertThat(parser.position()).isEqualTo(1));
    }

    @Test
    @DisplayName("bump at EOF reports no progress and wrong kind categories report contract violations")
    void reportsConsumptionMisuse() {
        final Parser eof = TestParsers.parser(TestParsers.buffer(), ParseOptions.defaults());
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "a")), ParseOptions.defaults());

        assertAll(
                () -> assertThatThrownBy(eof::bump)
                        .isInstanceOfSatisfying(GrammarException.class,
                                exception -> assertThat(exception.code()).isSameAs(ParseCodes.NO_PROGRESS)),
                () -> assertThatThrownBy(() -> parser.bumpRemap(TestParsers.kind(ParseKind.ROOT)))
                        .isInstanceOfSatisfying(GrammarException.class,
                                exception -> assertThat(exception.code())
                                        .isSameAs(ParseCodes.GRAMMAR_CONTRACT_VIOLATED)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> parser.bumpRemap(
                        TestParsers.ForeignKind.KINDS.kind(TestParsers.ForeignKind.TOKEN))));
    }

    @Test
    @DisplayName("glued consumption validates its numeric arity before changing parser state")
    void validatesGlueArity() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(
                TestParsers.piece(ParseKind.GT, ">"),
                TestParsers.piece(ParseKind.GT, ">")), ParseOptions.defaults());
        final SyntaxKind glued = TestParsers.kind(ParseKind.SHIFT_RIGHT);

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> parser.bumpGlued(glued, 1)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> parser.bumpGlued(glued, 9)),
                () -> assertThat(parser.position()).isZero());
    }
}
