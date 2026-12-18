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

import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies tokenizer overloads, successful runs, ranges, virtuals and derived flags.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenizerTest {

    @Test
    @DisplayName("empty input skips next calls invokes finish once and contains only EOF")
    void tokenizesEmptyInput() {
        final AtomicInteger nextCalls = new AtomicInteger();
        final AtomicInteger finishCalls = new AtomicInteger();
        final Lexer lexer = new CountingLexer(nextCalls, finishCalls);

        final TokenBuffer tokens = Tokenizer.tokenize(
                SourceText.of("empty.lex", ""), LexKind.KINDS.vocabulary(), lexer);

        assertAll(
                () -> assertThat(nextCalls).hasValue(0),
                () -> assertThat(finishCalls).hasValue(1),
                () -> assertThat(tokens.size()).isEqualTo(1),
                () -> assertThat(tokens.kind(0)).isSameAs(TestLexers.kind(LexKind.EOF)),
                () -> assertThat(tokens.dump()).isEqualTo("EOF@0..0 \"\" [AT_LINE_START]\n"),
                () -> assertThat(tokens.unit().index()).isZero());
    }

    @Test
    @DisplayName("all eager overloads produce the same lossless token sequence")
    void tokenizesThroughEveryOverload() {
        final SourceText text = SourceText.of("sample.lex", "alpha + 12");
        final SourceUnit unit = SourceUnit.standalone(text);
        final TokenBuffer fromText = Tokenizer.tokenize(text, LexKind.KINDS.vocabulary(), TestLexers.SIMPLE);
        final TokenBuffer fromUnit = Tokenizer.tokenize(unit, LexKind.KINDS.vocabulary(), TestLexers.SIMPLE);
        final TokenBuffer explicit = Tokenizer.tokenize(
                unit, LexKind.KINDS.vocabulary(), TestLexers.SIMPLE, LexOptions.defaults());

        assertAll(
                () -> assertThat(fromText.dump()).isEqualTo(fromUnit.dump()),
                () -> assertThat(explicit.dump()).isEqualTo(fromUnit.dump()),
                () -> assertThat(fromUnit.dump()).isEqualTo("""
                        IDENT@0..5 "alpha" [AT_LINE_START]
                        WHITESPACE@5..6 " "
                        PLUS@6..7 "+"
                        WHITESPACE@7..8 " "
                        NUMBER@8..10 "12" [JOINT_WITH_NEXT]
                        EOF@10..10 ""
                        """),
                () -> assertThat(fromUnit.unit()).isSameAs(unit));
    }

    @Test
    @DisplayName("virtuals from next precede the scanned token and finish virtuals precede EOF")
    void emitsVirtualTokensInOrder() {
        final Lexer lexer = new FinishVirtualLexer();

        final TokenBuffer tokens = Tokenizer.tokenize(
                TestLexers.unit("x"), LexKind.KINDS.vocabulary(), lexer);

        assertAll(
                () -> assertThat(tokens.asList()).extracting(token -> token.kind().name())
                        .containsExactly("INDENT", "IDENT", "INDENT", "INDENT", "EOF"),
                () -> assertThat(tokens.start(0)).isZero(),
                () -> assertThat(tokens.end(0)).isZero(),
                () -> assertThat(tokens.start(2)).isEqualTo(1),
                () -> assertThat(tokens.end(3)).isEqualTo(1));
    }

    @Test
    @DisplayName("driver leaves CRLF line and adjacency flags to token storage")
    void derivesFlags() {
        final TokenBuffer lines = Tokenizer.tokenize(
                TestLexers.unit("a\r\nb"), LexKind.KINDS.vocabulary(), TestLexers.SIMPLE);
        final TokenBuffer joint = Tokenizer.tokenize(
                TestLexers.unit("x++y"), LexKind.KINDS.vocabulary(), TestLexers.SIMPLE);
        final TokenBuffer separated = Tokenizer.tokenize(
                TestLexers.unit("x+ +y"), LexKind.KINDS.vocabulary(), TestLexers.SIMPLE);

        assertAll(
                () -> assertThat(lines.text(1)).isEqualTo("\r\n"),
                () -> assertThat(lines.flags(2) & (TokenFlags.PRECEDED_BY_NEWLINE | TokenFlags.AT_LINE_START))
                        .isEqualTo(TokenFlags.PRECEDED_BY_NEWLINE | TokenFlags.AT_LINE_START),
                () -> assertThat(joint.flags(1) & TokenFlags.JOINT_WITH_NEXT)
                        .isEqualTo(TokenFlags.JOINT_WITH_NEXT),
                () -> assertThat(separated.flags(1) & TokenFlags.JOINT_WITH_NEXT).isZero());
    }

    @Test
    @DisplayName("sub-range buffers retain unit offsets and derive physical line-start state")
    void tokenizesSubRanges() {
        final SourceUnit sameLine = TestLexers.unit("x a b");
        final SourceUnit nextLine = TestLexers.unit("x\na b");
        final LexOptions options = LexOptions.defaults().withRange(2, 5);

        final TokenBuffer same = Tokenizer.tokenize(
                sameLine, LexKind.KINDS.vocabulary(), TestLexers.SIMPLE, options);
        final TokenBuffer next = Tokenizer.tokenize(
                nextLine, LexKind.KINDS.vocabulary(), TestLexers.SIMPLE, options);

        assertAll(
                () -> assertThat(same.startOffset()).isEqualTo(2),
                () -> assertThat(same.endOffset()).isEqualTo(5),
                () -> assertThat(same.flags(0) & TokenFlags.AT_LINE_START).isZero(),
                () -> assertThat(next.flags(0) & TokenFlags.AT_LINE_START)
                        .isEqualTo(TokenFlags.AT_LINE_START));
    }

    @Test
    @DisplayName("finish diagnostics on empty input attach to EOF")
    void attachesEmptyFinishDiagnosticsToEof() {
        final TokenBuffer tokens = Tokenizer.tokenize(
                TestLexers.unit(""), LexKind.KINDS.vocabulary(), new FinishDiagnosticLexer());

        assertAll(
                () -> assertThat(tokens.size()).isEqualTo(1),
                () -> assertThat(tokens.diagnostics(0)).hasSize(1),
                () -> assertThat(tokens.diagnostics(0).getFirst().message().toPlainString())
                        .isEqualTo("finish diagnostic"));
    }

    @Test
    @DisplayName("finish diagnostics after source tokens attach to the final produced token")
    void attachesFinishDiagnosticsToLastToken() {
        final TokenBuffer tokens = Tokenizer.tokenize(
                TestLexers.unit("x"), LexKind.KINDS.vocabulary(), new FinishDiagnosticLexer());

        assertAll(
                () -> assertThat(tokens.diagnostics(0)).hasSize(1),
                () -> assertThat(tokens.diagnostics(1)).isEmpty());
    }

    @Test
    @DisplayName("range and initial mode depth are validated against the selected unit")
    void validatesRunBounds() {
        final SourceUnit unit = TestLexers.unit("abc");
        final ModeStack deep = TestLexers.baseModes().push(new TestLexers.Interpolation(1));

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Tokenizer.tokenize(
                        unit, LexKind.KINDS.vocabulary(), TestLexers.SIMPLE,
                        LexOptions.defaults().withRange(0, 4))).withMessageContaining("unit length 3"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Tokenizer.tokenize(
                        unit, LexKind.KINDS.vocabulary(), TestLexers.SIMPLE,
                        LexOptions.defaults().withInitialModes(deep).withMaxModeDepth(1)))
                        .withMessageContaining("initial mode depth 2"));
    }

    @Test
    @DisplayName("tokenizer overloads reject null reference arguments")
    void rejectsNulls() {
        final SourceUnit unit = TestLexers.unit("x");
        final SourceText text = unit.text();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> Tokenizer.tokenize(
                        (SourceText) null, LexKind.KINDS.vocabulary(), TestLexers.SIMPLE)).withMessage("text"),
                () -> assertThatNullPointerException().isThrownBy(() -> Tokenizer.tokenize(
                        text, null, TestLexers.SIMPLE)).withMessage("vocabulary"),
                () -> assertThatNullPointerException().isThrownBy(() -> Tokenizer.tokenize(
                        text, LexKind.KINDS.vocabulary(), null)).withMessage("lexer"),
                () -> assertThatNullPointerException().isThrownBy(() -> Tokenizer.tokenize(
                        (SourceUnit) null, LexKind.KINDS.vocabulary(), TestLexers.SIMPLE)).withMessage("unit"),
                () -> assertThatNullPointerException().isThrownBy(() -> Tokenizer.tokenize(
                        unit, LexKind.KINDS.vocabulary(), TestLexers.SIMPLE, null)).withMessage("options"),
                () -> assertThatNullPointerException().isThrownBy(() -> Tokenizer.stream(
                        unit, null, TestLexers.SIMPLE, LexOptions.defaults())).withMessage("vocabulary"));
    }

    /**
     * Counts scan and finish calls for empty-input behavior.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CountingLexer implements Lexer {

        /**
         * Mutable next-call counter owned by the test.
         */
        @NotNull
        private final AtomicInteger nextCalls;

        /**
         * Mutable finish-call counter owned by the test.
         */
        @NotNull
        private final AtomicInteger finishCalls;

        /**
         * Creates a counter-backed lexer.
         *
         * @param nextCalls the next-call counter
         * @param finishCalls the finish-call counter
         */
        private CountingLexer(@NotNull final AtomicInteger nextCalls,
                              @NotNull final AtomicInteger finishCalls) {
            this.nextCalls = nextCalls;
            this.finishCalls = finishCalls;
        }

        /**
         * Records and consumes one source unit.
         *
         * @param cx the active context
         * @return an identifier kind
         */
        @NotNull
        @Override
        public de.splatgames.aether.nodes.kind.SyntaxKind next(@NotNull final LexContext cx) {
            this.nextCalls.incrementAndGet();
            cx.advance();
            return TestLexers.kind(LexKind.IDENT);
        }

        /**
         * Records completion.
         *
         * @param cx the finish context
         */
        @Override
        public void finish(@NotNull final LexContext cx) {
            this.finishCalls.incrementAndGet();
        }
    }

    /**
     * Emits one virtual before the real token and two more during finish.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FinishVirtualLexer implements Lexer {

        /**
         * Emits and scans one token.
         *
         * @param cx the active context
         * @return an identifier kind
         */
        @NotNull
        @Override
        public de.splatgames.aether.nodes.kind.SyntaxKind next(@NotNull final LexContext cx) {
            cx.emitVirtual(TestLexers.kind(LexKind.INDENT));
            cx.advance();
            return TestLexers.kind(LexKind.IDENT);
        }

        /**
         * Emits two final virtual tokens.
         *
         * @param cx the finish context
         */
        @Override
        public void finish(@NotNull final LexContext cx) {
            cx.emitVirtual(TestLexers.kind(LexKind.INDENT));
            cx.emitVirtual(TestLexers.kind(LexKind.INDENT));
        }
    }

    /**
     * Reports one diagnostic during finish.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FinishDiagnosticLexer implements Lexer {

        /**
         * Scans one ordinary token.
         *
         * @param cx the active context
         * @return an identifier kind
         */
        @NotNull
        @Override
        public de.splatgames.aether.nodes.kind.SyntaxKind next(@NotNull final LexContext cx) {
            cx.advance();
            return TestLexers.kind(LexKind.IDENT);
        }

        /**
         * Reports a token-wide finish diagnostic.
         *
         * @param cx the finish context
         */
        @Override
        public void finish(@NotNull final LexContext cx) {
            cx.error(LexCodes.MALFORMED_NUMBER, Message.text("finish diagnostic"));
        }
    }
}
