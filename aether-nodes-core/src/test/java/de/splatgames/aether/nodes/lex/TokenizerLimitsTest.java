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
import de.splatgames.aether.nodes.kind.SyntaxKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies absolute token, mode-depth and per-token diagnostic limits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenizerLimitsTest {

    @Test
    @DisplayName("token limit retains accepted tokens and closes the remaining source losslessly")
    void closesRemainderAtTokenLimit() {
        final TokenBuffer tokens = Tokenizer.tokenize(
                TestLexers.unit("a b c d"), LexKind.KINDS.vocabulary(), TestLexers.SIMPLE,
                LexOptions.defaults().withMaxTokens(3));

        assertAll(
                () -> assertThat(tokens.asList()).extracting(token -> token.kind().name())
                        .containsExactly("IDENT", "WHITESPACE", "IDENT", "ERROR_TOKEN", "EOF"),
                () -> assertThat(tokens.text(0)).isEqualTo("a"),
                () -> assertThat(tokens.text(1)).isEqualTo(" "),
                () -> assertThat(tokens.text(2)).isEqualTo("b"),
                () -> assertThat(tokens.text(3)).isEqualTo(" c d"),
                () -> assertThat(tokens.diagnostics(3)).hasSize(1),
                () -> assertThat(tokens.diagnostics(3).getFirst().code()).isSameAs(LexCodes.TOO_MANY_TOKENS),
                () -> assertThat(tokens.diagnostics(3).getFirst().message().toPlainString())
                        .isEqualTo("too many tokens (limit 3)"),
                () -> assertThat(tokenText(tokens)).isEqualTo("a b c d"));
    }

    @Test
    @DisplayName("finishing at an exactly filled token budget reports no limit diagnostic")
    void completesAtExactTokenLimit() {
        final AtomicBoolean finished = new AtomicBoolean();
        final TokenBuffer tokens = Tokenizer.tokenize(
                TestLexers.unit("a"), LexKind.KINDS.vocabulary(), new FinishAwareLexer(finished),
                LexOptions.defaults().withMaxTokens(1));

        assertAll(
                () -> assertThat(tokens.asList()).extracting(token -> token.kind().name())
                        .containsExactly("IDENT", "EOF"),
                () -> assertThat(tokens.diagnostics()).isEmpty(),
                () -> assertThat(finished).isTrue());
    }

    @Test
    @DisplayName("finish virtuals fill an exact token budget without a limit diagnostic")
    void completesFinishVirtualAtExactTokenLimit() {
        final AtomicBoolean finished = new AtomicBoolean();
        final TokenBuffer tokens = Tokenizer.tokenize(
                TestLexers.unit("abc"), LexKind.KINDS.vocabulary(), new FinishAwareLexer(finished, 1),
                LexOptions.defaults().withMaxTokens(4));

        assertAll(
                () -> assertThat(tokens.asList()).extracting(token -> token.kind().name())
                        .containsExactly("IDENT", "IDENT", "IDENT", "INDENT", "EOF"),
                () -> assertThat(tokens.diagnostics()).isEmpty(),
                () -> assertThat(finished).isTrue());
    }

    @Test
    @DisplayName("a virtual token consumes the final budget slot before its real token")
    void countsVirtualsAgainstLimit() {
        final TokenBuffer tokens = Tokenizer.tokenize(
                TestLexers.unit("x"), LexKind.KINDS.vocabulary(), TestLexers.VIRTUALS,
                LexOptions.defaults().withMaxTokens(1));

        assertAll(
                () -> assertThat(tokens.asList()).extracting(token -> token.kind().name())
                        .containsExactly("INDENT", "ERROR_TOKEN", "EOF"),
                () -> assertThat(tokens.start(0)).isZero(),
                () -> assertThat(tokens.end(0)).isZero(),
                () -> assertThat(tokens.text(1)).isEqualTo("x"),
                () -> assertThat(tokens.diagnostics(1).getFirst().code()).isSameAs(LexCodes.TOO_MANY_TOKENS));
    }

    @Test
    @DisplayName("a virtual-only limit step retains diagnostics emitted before its discarded real token")
    void retainsDiagnosticsFromVirtualOnlyLimitStep() {
        final Lexer lexer = cx -> {
            cx.push(new TestLexers.Interpolation(1));
            cx.emitVirtual(TestLexers.kind(LexKind.INDENT));
            cx.advance();
            return TestLexers.kind(LexKind.IDENT);
        };
        final LexOptions options = LexOptions.defaults().withMaxModeDepth(1).withMaxTokens(1);
        final TokenBuffer tokens = Tokenizer.tokenize(
                TestLexers.unit("abc"), LexKind.KINDS.vocabulary(), lexer, options);
        final TokenStream stream = Tokenizer.stream(
                TestLexers.unit("abc"), LexKind.KINDS.vocabulary(), lexer, options);
        final List<String> streamDiagnostics = new ArrayList<>();
        while (stream.advance()) {
            for (final var diagnostic : stream.diagnostics()) {
                streamDiagnostics.add(diagnostic.code().id());
            }
        }

        assertAll(
                () -> assertThat(tokens.asList()).extracting(token -> token.kind().name())
                        .containsExactly("INDENT", "ERROR_TOKEN", "EOF"),
                () -> assertThat(tokens.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("AN0107", "AN0106"),
                () -> assertThat(streamDiagnostics).containsExactly("AN0107", "AN0106"));
    }

    @Test
    @DisplayName("mode depth never exceeds its limit and reports overflow once")
    void boundsModeDepth() {
        final ModeStack base = TestLexers.baseModes();
        final TokenBuffer tokens = Tokenizer.tokenize(
                TestLexers.unit("abcd"), LexKind.KINDS.vocabulary(), new PushingLexer(),
                LexOptions.defaults().withInitialModes(base).withMaxModeDepth(2));

        assertAll(
                () -> assertThat(tokens.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("AN0107"),
                () -> assertThat(tokens.diagnostics().getFirst().message().toPlainString())
                        .isEqualTo("lexer modes nested too deeply (limit 2)"),
                () -> assertThat(tokenText(tokens)).isEqualTo("abcd"));
    }

    @Test
    @DisplayName("one token retains the first sixty-four diagnostics and ignores the rest")
    void boundsDiagnosticsPerToken() {
        final Lexer lexer = cx -> {
            for (int index = 0; index < 100; index++) {
                cx.error(LexCodes.MALFORMED_NUMBER, Message.text("diagnostic " + index));
            }
            cx.advance();
            return TestLexers.kind(LexKind.IDENT);
        };

        final TokenBuffer tokens = Tokenizer.tokenize(
                TestLexers.unit("x"), LexKind.KINDS.vocabulary(), lexer);

        assertAll(
                () -> assertThat(tokens.diagnostics(0)).hasSize(64),
                () -> assertThat(tokens.diagnostics(0).getFirst().message().toPlainString())
                        .isEqualTo("diagnostic 0"),
                () -> assertThat(tokens.diagnostics(0).getLast().message().toPlainString())
                        .isEqualTo("diagnostic 63"));
    }

    @Test
    @DisplayName("finish virtual overflow reports the token limit on EOF in eager and pull paths")
    void reportsFinishVirtualOverflowAtEof() {
        final AtomicBoolean finished = new AtomicBoolean();
        final Lexer lexer = new FinishAwareLexer(finished, 1);
        final LexOptions options = LexOptions.defaults().withMaxTokens(3);
        final TokenBuffer tokens = Tokenizer.tokenize(
                TestLexers.unit("abc"), LexKind.KINDS.vocabulary(), lexer, options);
        final TokenStream stream = Tokenizer.stream(
                TestLexers.unit("abc"), LexKind.KINDS.vocabulary(), lexer, options);
        final List<String> streamKinds = new ArrayList<>();
        final List<String> streamDiagnostics = new ArrayList<>();
        while (stream.advance()) {
            streamKinds.add(stream.kind().name());
            for (final var diagnostic : stream.diagnostics()) {
                streamDiagnostics.add(diagnostic.code().id());
            }
        }

        assertAll(
                () -> assertThat(tokens.asList()).extracting(token -> token.kind().name())
                        .containsExactly("IDENT", "IDENT", "IDENT", "EOF"),
                () -> assertThat(tokens.diagnostics(tokens.size() - 1))
                        .extracting(diagnostic -> diagnostic.code().id()).containsExactly("AN0106"),
                () -> assertThat(streamKinds).containsExactly("IDENT", "IDENT", "IDENT", "EOF"),
                () -> assertThat(streamDiagnostics).containsExactly("AN0106"),
                () -> assertThat(finished).isTrue());
    }

    @Test
    @DisplayName("token-limit abort skips finish when source remains")
    void skipsFinishWhenSourceRemainsAtLimit() {
        final AtomicBoolean finished = new AtomicBoolean();
        final Lexer lexer = new FinishAwareLexer(finished);

        final TokenBuffer tokens = Tokenizer.tokenize(
                TestLexers.unit("xy"), LexKind.KINDS.vocabulary(), lexer,
                LexOptions.defaults().withMaxTokens(1));

        assertAll(
                () -> assertThat(tokens.asList()).extracting(token -> token.kind().name())
                        .containsExactly("IDENT", "ERROR_TOKEN", "EOF"),
                () -> assertThat(finished).isFalse());
    }

    /**
     * Concatenates real token spellings while EOF and virtuals contribute empty strings.
     *
     * @param tokens the complete token buffer
     * @return the covered source text
     */
    @NotNull
    private static String tokenText(@NotNull final TokenBuffer tokens) {
        final StringBuilder result = new StringBuilder();
        for (int index = 0; index < tokens.size(); index++) {
            result.append(tokens.text(index));
        }
        return result.toString();
    }

    /**
     * Pushes a nested frame on every consumed unit.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class PushingLexer implements Lexer {

        /**
         * Counter used only to distinguish immutable mode values.
         */
        private int depth;

        /**
         * Consumes one unit and attempts one push.
         *
         * @param cx the active context
         * @return an identifier kind
         */
        @NotNull
        @Override
        public SyntaxKind next(@NotNull final LexContext cx) {
            cx.push(new TestLexers.Interpolation(this.depth++));
            cx.advance();
            return TestLexers.kind(LexKind.IDENT);
        }
    }

    /**
     * Records whether the finish callback was invoked.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FinishAwareLexer implements Lexer {

        /**
         * Completion marker owned by the test.
         */
        @NotNull
        private final AtomicBoolean finished;

        /**
         * Number of virtual tokens emitted by completion.
         */
        private final int finishVirtuals;

        /**
         * Creates the lexer with a completion marker and no virtual completion tokens.
         *
         * @param finished the marker to set from finish
         */
        private FinishAwareLexer(@NotNull final AtomicBoolean finished) {
            this(finished, 0);
        }

        /**
         * Creates the lexer with a completion marker and final virtual tokens.
         *
         * @param finished the marker to set from finish
         * @param finishVirtuals the non-negative number of indentation virtuals to emit
         */
        private FinishAwareLexer(@NotNull final AtomicBoolean finished, final int finishVirtuals) {
            this.finished = finished;
            this.finishVirtuals = finishVirtuals;
        }

        /**
         * Consumes one identifier unit.
         *
         * @param cx the active context
         * @return an identifier kind
         */
        @NotNull
        @Override
        public SyntaxKind next(@NotNull final LexContext cx) {
            cx.advance();
            return TestLexers.kind(LexKind.IDENT);
        }

        /**
         * Records successful completion.
         *
         * @param cx the finish context
         */
        @Override
        public void finish(@NotNull final LexContext cx) {
            this.finished.set(true);
            for (int index = 0; index < this.finishVirtuals; index++) {
                cx.emitVirtual(TestLexers.kind(LexKind.INDENT));
            }
        }
    }
}
