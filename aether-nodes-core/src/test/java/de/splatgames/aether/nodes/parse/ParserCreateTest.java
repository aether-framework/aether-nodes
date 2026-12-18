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

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies parser construction validation, trivia filtering, diagnostics and cancellation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParserCreateTest {

    @Test
    @DisplayName("construction rejects null arguments by parameter name")
    void rejectsNullArguments() {
        final TokenBuffer tokens = TestParsers.buffer();
        final ParseOptions options = ParseOptions.defaults();
        final Diagnostics diagnostics = Diagnostics.create();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Parser.create(null, options, diagnostics))
                        .withMessage("tokens"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Parser.create(tokens, null, diagnostics))
                        .withMessage("options"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Parser.create(tokens, options, null))
                        .withMessage("diagnostics"));
    }

    @Test
    @DisplayName("construction rejects a token input whose last token is not EOF")
    void rejectsMissingEof() {
        final TokenInput input = new NonEofInput();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> Parser.create(input, ParseOptions.defaults(), Diagnostics.create()))
                .withMessageContaining("IDENT");
    }

    @Test
    @DisplayName("construction removes trivia while raw accessors retain original token offsets")
    void filtersTrivia() {
        final TokenBuffer tokens = TestParsers.buffer(
                TestParsers.piece(ParseKind.WHITESPACE, " "),
                TestParsers.piece(ParseKind.IDENT, "a"),
                TestParsers.piece(ParseKind.COMMENT, "/*x*/"),
                TestParsers.piece(ParseKind.NUMBER, "2"));
        final Parser parser = Parser.create(tokens, ParseOptions.defaults(), Diagnostics.create());

        assertAll(
                () -> assertThat(parser.position()).isZero(),
                () -> assertThat(parser.current()).isSameAs(TestParsers.kind(ParseKind.IDENT)),
                () -> assertThat(parser.currentStart()).isEqualTo(1),
                () -> assertThat(parser.nth(1)).isSameAs(TestParsers.kind(ParseKind.NUMBER)),
                () -> assertThat(parser.nth(2)).isSameAs(TestParsers.kind(ParseKind.EOF)));
    }

    @Test
    @DisplayName("construction emits attached lexer diagnostics in order and retains the latest error proof")
    void emitsLexerDiagnostics() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("parser.test", "a"));
        final Diagnostic diagnostic = Diagnostic.error(unit.span(0, 1), "bad token");
        final TokenBuffer tokens = TokenBuffer.builder(unit, ParseKind.KINDS.vocabulary())
                .add(TestParsers.kind(ParseKind.IDENT), 0, 0)
                .diagnostic(diagnostic)
                .build(1);
        final Diagnostics diagnostics = Diagnostics.create();
        final Parser parser = Parser.create(tokens, ParseOptions.defaults(), diagnostics);
        final DiagnosticList emitted = diagnostics.finish();

        assertAll(
                () -> assertThat(emitted.all()).containsExactly(diagnostic),
                () -> assertThat(parser.errorReported()).isNotNull(),
                () -> assertThat(parser.hasErrors()).isFalse());
    }

    @Test
    @DisplayName("lex-diagnostic suppression leaves the collector and proof empty")
    void suppressesLexerDiagnostics() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("parser.test", "a"));
        final Diagnostic diagnostic = Diagnostic.error(unit.span(0, 1), "bad token");
        final TokenBuffer tokens = TokenBuffer.builder(unit, ParseKind.KINDS.vocabulary())
                .add(TestParsers.kind(ParseKind.IDENT), 0, 0)
                .diagnostic(diagnostic)
                .build(1);
        final Diagnostics diagnostics = Diagnostics.create();
        final Parser parser = Parser.create(tokens,
                ParseOptions.defaults().withLexDiagnostics(false), diagnostics);

        assertAll(
                () -> assertThat(diagnostics.finish()).isEmpty(),
                () -> assertThat(parser.errorReported()).isNull());
    }

    @Test
    @DisplayName("a pre-cancelled construction aborts before inspecting raw token zero")
    void observesConstructionCancellation() {
        final ParseOptions options = ParseOptions.defaults().withCancellation(() -> true);

        assertThatThrownBy(() -> Parser.create(TestParsers.buffer(), options, Diagnostics.create()))
                .isSameAs(CancelledException.shared());
    }

    /**
     * Supplies one ordinary token without the mandatory EOF terminator.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NonEofInput implements TokenInput {

        /**
         * Returns the parser-test vocabulary.
         *
         * @return the shared vocabulary
         */
        @NotNull
        @Override
        public Vocabulary vocabulary() {
            return ParseKind.KINDS.vocabulary();
        }

        /**
         * Returns the sole non-EOF token count.
         *
         * @return one
         */
        @Override
        public int size() {
            return 1;
        }

        /**
         * Returns the sole identifier kind.
         *
         * @param index the required zero index
         * @return the identifier kind
         */
        @NotNull
        @Override
        public SyntaxKind kind(final int index) {
            requireZero(index);
            return TestParsers.kind(ParseKind.IDENT);
        }

        /**
         * Returns no token flags.
         *
         * @param index the required zero index
         * @return zero
         */
        @Override
        public int flags(final int index) {
            requireZero(index);
            return 0;
        }

        /**
         * Returns source unit zero.
         *
         * @param index the required zero index
         * @return zero
         */
        @Override
        public int unitId(final int index) {
            requireZero(index);
            return 0;
        }

        /**
         * Returns the sole token's start.
         *
         * @param index the required zero index
         * @return zero
         */
        @Override
        public int start(final int index) {
            requireZero(index);
            return 0;
        }

        /**
         * Returns the sole token's end.
         *
         * @param index the required zero index
         * @return one
         */
        @Override
        public int end(final int index) {
            requireZero(index);
            return 1;
        }

        /**
         * Returns the sole token spelling.
         *
         * @param index the required zero index
         * @return {@code a}
         */
        @NotNull
        @Override
        public String text(final int index) {
            requireZero(index);
            return "a";
        }

        /**
         * Rejects every index except zero.
         *
         * @param index the candidate index
         * @throws IndexOutOfBoundsException if {@code index} is not zero
         */
        private static void requireZero(final int index) {
            if (index != 0) {
                throw new IndexOutOfBoundsException(index);
            }
        }
    }
}
