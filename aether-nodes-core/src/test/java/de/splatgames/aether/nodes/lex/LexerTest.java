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

package de.splatgames.aether.nodes.lex;

import de.splatgames.aether.nodes.kind.SyntaxKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies lexer defaults and enum-adapter delegation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LexerTest {

    @Test
    @DisplayName("default restartability accepts exactly base mode stacks")
    void defaultsToBaseRestartability() {
        final Lexer lexer = TestLexers.SIMPLE;
        final ModeStack base = TestLexers.baseModes();
        final ModeStack nested = base.push(new TestLexers.Interpolation(1));

        assertAll(
                () -> assertThat(lexer.isRestartable(base)).isTrue(),
                () -> assertThat(lexer.isRestartable(nested)).isFalse(),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> lexer.isRestartable(null)).withMessage("modes"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> lexer.finish(null)).withMessage("cx"));
    }

    @Test
    @DisplayName("enum adapter maps next and delegates finish and restart checks")
    void adaptsEnumLexer() {
        final AtomicBoolean finished = new AtomicBoolean();
        final EnumLexer<LexKind> delegate = new RecordingEnumLexer(finished);
        final Lexer lexer = Lexer.of(LexKind.KINDS, delegate);
        final TokenBuffer tokens = Tokenizer.tokenize(TestLexers.unit("x"), LexKind.KINDS.vocabulary(), lexer);

        assertAll(
                () -> assertThat(tokens.kind(0)).isSameAs(TestLexers.kind(LexKind.IDENT)),
                () -> assertThat(finished).isTrue(),
                () -> assertThat(lexer.isRestartable(TestLexers.baseModes())).isTrue());
    }

    @Test
    @DisplayName("enum adapter turns a null declaration into a contract violation")
    void rejectsNullDeclaration() {
        final EnumLexer<LexKind> delegate = cx -> {
            cx.advance();
            return null;
        };
        final Lexer lexer = Lexer.of(LexKind.KINDS, delegate);
        final LexOptions options = LexOptions.defaults().withContractPolicy(GrammarBugPolicy.THROW);

        assertThat(org.assertj.core.api.Assertions.catchThrowable(() -> Tokenizer.tokenize(
                TestLexers.unit("x"), LexKind.KINDS.vocabulary(), lexer, options)))
                .isInstanceOf(LexerContractException.class)
                .hasMessageContaining("lexer returned null");
    }

    @Test
    @DisplayName("adapter factory rejects null arguments by parameter name")
    void rejectsNullFactoryArguments() {
        final EnumLexer<LexKind> lexer = cx -> LexKind.IDENT;

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Lexer.of(null, lexer)).withMessage("kinds"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Lexer.of(LexKind.KINDS, null)).withMessage("lexer"));
    }

    @Test
    @DisplayName("two adapters over the same inputs are independent and behave identically")
    void adaptersHoldNoRunState() {
        final EnumLexer<LexKind> delegate = cx -> {
            cx.advance();
            return LexKind.IDENT;
        };
        final Lexer first = Lexer.of(LexKind.KINDS, delegate);
        final Lexer second = Lexer.of(LexKind.KINDS, delegate);
        final SyntaxKind firstKind = Tokenizer.tokenize(
                TestLexers.unit("x"), LexKind.KINDS.vocabulary(), first).kind(0);
        final SyntaxKind secondKind = Tokenizer.tokenize(
                TestLexers.unit("x"), LexKind.KINDS.vocabulary(), second).kind(0);

        assertAll(
                () -> assertThat(first).isNotSameAs(second),
                () -> assertThat(firstKind).isSameAs(secondKind));
    }

    /**
     * Records enum-lexer finish delegation and accepts every restart state.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RecordingEnumLexer implements EnumLexer<LexKind> {

        /**
         * Completion marker owned by the test.
         */
        @NotNull
        private final AtomicBoolean finished;

        /**
         * Creates the recording callback.
         *
         * @param finished the completion marker
         */
        private RecordingEnumLexer(@NotNull final AtomicBoolean finished) {
            this.finished = finished;
        }

        /**
         * Consumes one unit and returns an identifier declaration.
         *
         * @param cx the active context
         * @return the identifier declaration
         */
        @NotNull
        @Override
        public LexKind next(@NotNull final LexContext cx) {
            cx.advance();
            return LexKind.IDENT;
        }

        /**
         * Records successful completion.
         *
         * @param cx the finish context
         */
        @Override
        public void finish(@NotNull final LexContext cx) {
            this.finished.set(cx.atEnd());
        }

        /**
         * Accepts every mode stack for restart.
         *
         * @param modes the candidate stack
         * @return {@code true}
         */
        @Override
        public boolean isRestartable(@NotNull final ModeStack modes) {
            return true;
        }
    }

}
