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

import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.LexMode;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.ModeStack;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.source.Span;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies significant-token classification, raw token access and glued lookahead.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParserCursorTest {

    @Test
    @DisplayName("cursor queries skip trivia and clamp lookahead beyond the input to EOF")
    void queriesSignificantKinds() {
        final TokenBuffer tokens = TestParsers.buffer(
                TestParsers.piece(ParseKind.WHITESPACE, " "),
                TestParsers.piece(ParseKind.IDENT, "name"),
                TestParsers.piece(ParseKind.PLUS, "+"),
                TestParsers.piece(ParseKind.NUMBER, "1"));
        final Parser parser = TestParsers.parser(tokens, ParseOptions.defaults());
        final KindSet expressions = KindSet.of(
                TestParsers.kind(ParseKind.IDENT), TestParsers.kind(ParseKind.NUMBER));

        assertAll(
                () -> assertThat(parser.current()).isSameAs(TestParsers.kind(ParseKind.IDENT)),
                () -> assertThat(parser.nth(1)).isSameAs(TestParsers.kind(ParseKind.PLUS)),
                () -> assertThat(parser.nth(99)).isSameAs(TestParsers.kind(ParseKind.EOF)),
                () -> assertThat(parser.kindAt(99)).isSameAs(TestParsers.kind(ParseKind.EOF)),
                () -> assertThat(parser.at(TestParsers.kind(ParseKind.IDENT))).isTrue(),
                () -> assertThat(parser.atAny(expressions)).isTrue(),
                () -> assertThat(parser.nthAt(1, TestParsers.kind(ParseKind.PLUS))).isTrue(),
                () -> assertThat(parser.peekIs(2, TestParsers.kind(ParseKind.NUMBER))).isTrue(),
                () -> assertThat(parser.atEof()).isFalse(),
                () -> assertThat(parser.position()).isZero());
    }

    @Test
    @DisplayName("raw accessors use the current significant token's own text range and unit")
    void exposesCurrentRawToken() {
        final TokenBuffer tokens = TestParsers.buffer(
                TestParsers.piece(ParseKind.WHITESPACE, " "),
                TestParsers.piece(ParseKind.IDENT, "ab"));
        final Parser parser = TestParsers.parser(tokens, ParseOptions.defaults());

        assertAll(
                () -> assertThat(parser.currentStart()).isEqualTo(1),
                () -> assertThat(parser.currentEnd()).isEqualTo(3),
                () -> assertThat(parser.currentSpan()).isEqualTo(Span.of(0, 1, 3)),
                () -> assertThat(parser.currentText()).isEqualTo("ab"),
                () -> assertThat(parser.currentTextEquals("ab")).isTrue(),
                () -> assertThat(parser.currentTextEquals("a")).isFalse(),
                () -> assertThat(parser.currentFlags()).isNotNegative());
    }

    @Test
    @DisplayName("currentIndex follows significant tokens through trivia and reaches the EOF index")
    void exposesCurrentInputIndex() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(
                TestParsers.piece(ParseKind.IDENT, "a"),
                TestParsers.piece(ParseKind.WHITESPACE, "  "),
                TestParsers.piece(ParseKind.IDENT, "b")), ParseOptions.defaults());

        assertThat(parser.currentIndex()).isZero();
        parser.bump();
        assertThat(parser.currentIndex()).isEqualTo(2);
        parser.bump();
        assertThat(parser.currentIndex()).isEqualTo(3);
    }

    @Test
    @DisplayName("currentIndex follows rebuilt significant-token columns after relexing")
    void exposesRelexedInputIndex() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(
                TestParsers.piece(ParseKind.IDENT, "a"),
                TestParsers.piece(ParseKind.STAR, "/"),
                TestParsers.piece(ParseKind.IDENT, "b")),
                ParseOptions.defaults().withRelexing(true));
        final Lexer lexer = context -> {
            if (CharClass.ASCII_IDENT_START.contains(context.peekCodePoint())) {
                context.eatWhile(CharClass.ASCII_IDENT_PART);
                return TestParsers.kind(ParseKind.IDENT);
            }
            context.advanceCodePoint();
            return TestParsers.kind(ParseKind.WHITESPACE);
        };
        parser.bump();
        assertThat(parser.currentIndex()).isOne();

        parser.relexFrom(ModeStack.of(new CursorMode()), lexer);

        assertAll(
                () -> assertThat(parser.currentIndex()).isEqualTo(2),
                () -> assertThat(parser.current()).isSameAs(TestParsers.kind(ParseKind.IDENT)),
                () -> assertThat(parser.currentText()).isEqualTo("b"));
    }

    @Test
    @DisplayName("currentIndex consumes no parser fuel")
    void currentIndexBurnsNoFuel() {
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "a")),
                ParseOptions.defaults().withFuel(ParseOptions.MIN_FUEL));
        for (int index = 0; index < ParseOptions.MIN_FUEL * 2; index++) {
            assertThat(parser.currentIndex()).isZero();
        }
        for (int index = 0; index < ParseOptions.MIN_FUEL - 1; index++) {
            assertThat(parser.current()).isSameAs(TestParsers.kind(ParseKind.IDENT));
        }

        assertThatThrownBy(parser::current)
                .isInstanceOf(GrammarException.class)
                .extracting(failure -> ((GrammarException) failure).code())
                .isEqualTo(ParseCodes.OUT_OF_FUEL);
    }

    @Test
    @DisplayName("currentIndex rejects access after parser finish")
    void rejectsCurrentIndexAfterFinish() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(), ParseOptions.defaults());
        parser.finish();

        assertThatThrownBy(parser::currentIndex)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("parser already finished");
    }

    @Test
    @DisplayName("insertionSpan uses the current start before consumption and the preceding token end after it")
    void exposesInsertionSpanAtStartAndAfterToken() {
        final TokenBuffer tokens = TestParsers.buffer(
                TestParsers.piece(ParseKind.WHITESPACE, " "),
                TestParsers.piece(ParseKind.IDENT, "ab"),
                TestParsers.piece(ParseKind.WHITESPACE, "  "),
                TestParsers.piece(ParseKind.PLUS, "+"));
        final Parser parser = TestParsers.parser(tokens, ParseOptions.defaults());
        final Span atStart = parser.insertionSpan();
        parser.bump();
        final Span afterToken = parser.insertionSpan();

        assertAll(
                () -> assertThat(atStart).isEqualTo(Span.of(tokens.unit().id(), 1, 1)),
                () -> assertThat(afterToken).isEqualTo(Span.of(tokens.unit().id(), 3, 3)));
    }

    @Test
    @DisplayName("insertionSpan consumes no parser fuel")
    void insertionSpanBurnsNoFuel() {
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "a")),
                ParseOptions.defaults().withFuel(ParseOptions.MIN_FUEL));
        for (int index = 0; index < ParseOptions.MIN_FUEL * 2; index++) {
            assertThat(parser.insertionSpan()).isEqualTo(Span.of(parser.tokens().unitId(0), 0, 0));
        }
        for (int index = 0; index < ParseOptions.MIN_FUEL - 1; index++) {
            assertThat(parser.current()).isSameAs(TestParsers.kind(ParseKind.IDENT));
        }

        assertThatThrownBy(parser::current)
                .isInstanceOf(GrammarException.class)
                .extracting(failure -> ((GrammarException) failure).code())
                .isEqualTo(ParseCodes.OUT_OF_FUEL);
    }

    @Test
    @DisplayName("insertionSpan rejects access after parser finish")
    void rejectsInsertionSpanAfterFinish() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(), ParseOptions.defaults());
        parser.finish();

        assertThatThrownBy(parser::insertionSpan)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("parser already finished");
    }

    @Test
    @DisplayName("negative lookahead and kind positions are rejected")
    void rejectsNegativePositions() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(), ParseOptions.defaults());

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> parser.nth(-1)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> parser.nthAt(-1, TestParsers.kind(ParseKind.EOF))),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> parser.kindAt(-1)));
    }

    @Test
    @DisplayName("classification rejects kinds and sets from a foreign registry")
    void rejectsForeignRegistryValues() {
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "a")), ParseOptions.defaults());
        final SyntaxKind foreign = TestParsers.ForeignKind.KINDS.kind(TestParsers.ForeignKind.TOKEN);
        final KindSet foreignSet = KindSet.of(foreign);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> parser.at(foreign))
                        .withMessageContaining(foreign.qualifiedName()),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> parser.atAny(foreignSet))
                        .withMessageContaining("foreign"));
    }

    @Test
    @DisplayName("glued lookahead requires exact kinds and source adjacency")
    void recognizesGluedSequence() {
        final Parser adjacent = TestParsers.parser(TestParsers.buffer(
                TestParsers.piece(ParseKind.GT, ">"),
                TestParsers.piece(ParseKind.GT, ">")), ParseOptions.defaults());
        final Parser spaced = TestParsers.parser(TestParsers.buffer(
                TestParsers.piece(ParseKind.GT, ">"),
                TestParsers.piece(ParseKind.WHITESPACE, " "),
                TestParsers.piece(ParseKind.GT, ">")), ParseOptions.defaults());
        final Parser commented = TestParsers.parser(TestParsers.buffer(
                TestParsers.piece(ParseKind.GT, ">"),
                TestParsers.piece(ParseKind.COMMENT, "/*x*/"),
                TestParsers.piece(ParseKind.GT, ">")), ParseOptions.defaults());
        final Parser threeAdjacent = TestParsers.parser(TestParsers.buffer(
                TestParsers.piece(ParseKind.GT, ">"),
                TestParsers.piece(ParseKind.GT, ">"),
                TestParsers.piece(ParseKind.GT, ">")), ParseOptions.defaults());
        final Parser wrongThird = TestParsers.parser(TestParsers.buffer(
                TestParsers.piece(ParseKind.GT, ">"),
                TestParsers.piece(ParseKind.GT, ">"),
                TestParsers.piece(ParseKind.IDENT, "a")), ParseOptions.defaults());

        assertAll(
                () -> assertThat(adjacent.atGlued(TestParsers.kind(ParseKind.SHIFT_RIGHT),
                        TestParsers.kind(ParseKind.GT), TestParsers.kind(ParseKind.GT))).isTrue(),
                () -> assertThat(spaced.atGlued(TestParsers.kind(ParseKind.SHIFT_RIGHT),
                        TestParsers.kind(ParseKind.GT), TestParsers.kind(ParseKind.GT))).isFalse(),
                () -> assertThat(commented.atGlued(TestParsers.kind(ParseKind.SHIFT_RIGHT),
                        TestParsers.kind(ParseKind.GT), TestParsers.kind(ParseKind.GT))).isFalse(),
                () -> assertThat(threeAdjacent.atGlued(TestParsers.kind(ParseKind.SHIFT_RIGHT),
                        TestParsers.kind(ParseKind.GT), TestParsers.kind(ParseKind.GT),
                        TestParsers.kind(ParseKind.GT))).isTrue(),
                () -> assertThat(wrongThird.atGlued(TestParsers.kind(ParseKind.SHIFT_RIGHT),
                        TestParsers.kind(ParseKind.GT), TestParsers.kind(ParseKind.GT),
                        TestParsers.kind(ParseKind.GT))).isFalse());
    }

    @Test
    @DisplayName("glued lookahead validates arity, registry and token categories")
    void validatesGluedArguments() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(
                TestParsers.piece(ParseKind.GT, ">"),
                TestParsers.piece(ParseKind.GT, ">")), ParseOptions.defaults());
        final SyntaxKind foreign = TestParsers.ForeignKind.KINDS.kind(TestParsers.ForeignKind.TOKEN);

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> parser.atGlued(
                        TestParsers.kind(ParseKind.SHIFT_RIGHT), TestParsers.kind(ParseKind.GT))),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> parser.atGlued(
                        foreign, TestParsers.kind(ParseKind.GT), TestParsers.kind(ParseKind.GT))),
                () -> assertThat(parser.atGlued(TestParsers.kind(ParseKind.SHIFT_RIGHT),
                        TestParsers.kind(ParseKind.GT), TestParsers.kind(ParseKind.GT))).isTrue());
    }

    /**
     * Supplies the stateless base mode needed by the relexing fixture.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record CursorMode() implements LexMode {
    }
}
