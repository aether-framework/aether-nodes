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
import de.splatgames.aether.nodes.source.SourceUnit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies pull-token state, metadata, terminal handling and eager differential behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenStreamTest {

    @Test
    @DisplayName("every accessor fails before the first successful advance")
    void rejectsAccessBeforeFirstToken() {
        final TokenStream stream = stream("x", TestLexers.SIMPLE, LexOptions.defaults());

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(stream::kind).withMessage("no current token"),
                () -> assertThatIllegalStateException().isThrownBy(stream::start),
                () -> assertThatIllegalStateException().isThrownBy(stream::end),
                () -> assertThatIllegalStateException().isThrownBy(stream::flags),
                () -> assertThatIllegalStateException().isThrownBy(stream::state),
                () -> assertThatIllegalStateException().isThrownBy(stream::isRestartable),
                () -> assertThatIllegalStateException().isThrownBy(stream::lookaheadEnd),
                () -> assertThatIllegalStateException().isThrownBy(stream::modes),
                () -> assertThatIllegalStateException().isThrownBy(stream::diagnostics),
                () -> assertThat(stream.toString()).contains("before first token"));
    }

    @Test
    @DisplayName("empty stream delivers EOF exactly once and retains it after exhaustion")
    void deliversEmptyEofOnce() {
        final TokenStream stream = stream("", TestLexers.SIMPLE, LexOptions.defaults());

        assertThat(stream.advance()).isTrue();
        assertAll(
                () -> assertThat(stream.kind()).isSameAs(TestLexers.kind(LexKind.EOF)),
                () -> assertThat(stream.start()).isZero(),
                () -> assertThat(stream.end()).isZero(),
                () -> assertThat(stream.flags()).isZero(),
                () -> assertThat(stream.lookaheadEnd()).isZero(),
                () -> assertThat(stream.diagnostics()).isEmpty(),
                () -> assertThat(stream.advance()).isFalse(),
                () -> assertThat(stream.kind()).isSameAs(TestLexers.kind(LexKind.EOF)));
    }

    @Test
    @DisplayName("virtual tokens are delivered before their scan token and finish virtuals before EOF")
    void ordersVirtualTokens() {
        final TokenStream stream = stream("x", new StreamVirtualLexer(), LexOptions.defaults());
        final List<String> names = new ArrayList<>();
        final List<Integer> widths = new ArrayList<>();

        while (stream.advance()) {
            names.add(stream.kind().name());
            widths.add(stream.end() - stream.start());
        }

        assertAll(
                () -> assertThat(names).containsExactly("INDENT", "IDENT", "INDENT", "EOF"),
                () -> assertThat(widths).containsExactly(0, 1, 0, 0));
    }

    @Test
    @DisplayName("stream and eager tokenization agree on kinds ranges and lexer flags")
    void agreesWithEagerTokenization() {
        final SourceUnit unit = TestLexers.unit("a + 12\nb");
        final LexOptions options = LexOptions.defaults().withLookahead(true);
        final TokenBuffer eager = Tokenizer.tokenize(
                unit, LexKind.KINDS.vocabulary(), TestLexers.SIMPLE, options);
        final TokenStream stream = Tokenizer.stream(
                unit, LexKind.KINDS.vocabulary(), TestLexers.SIMPLE, options);
        int index = 0;
        while (stream.advance()) {
            final int current = index;
            assertAll(
                    () -> assertThat(stream.kind()).isSameAs(eager.kind(current)),
                    () -> assertThat(stream.start()).isEqualTo(eager.start(current)),
                    () -> assertThat(stream.end()).isEqualTo(eager.end(current)),
                    () -> assertThat(stream.flags())
                            .isEqualTo(eager.flags(current) & TokenFlags.LEXER_SETTABLE),
                    () -> assertThat(stream.lookaheadEnd()).isEqualTo(eager.lookaheadEnd(current)));
            index++;
        }
        assertThat(index).isEqualTo(eager.size());
    }

    @Test
    @DisplayName("stream exposes full modes and state-table exhaustion without aborting")
    void exposesModesAndUninternedStates() {
        final ModeStack base = TestLexers.baseModes();
        final ModeTable table = ModeTable.create(base, 1);
        final LexOptions options = LexOptions.defaults().withInitialModes(base).withStates(table);
        final TokenStream stream = stream("{x", TestLexers.MODES, options);

        assertThat(stream.advance()).isTrue();
        final int firstState = stream.state();
        final ModeStack firstModes = stream.modes();
        assertThat(stream.advance()).isTrue();
        final int secondState = stream.state();
        final ModeStack secondModes = stream.modes();

        assertAll(
                () -> assertThat(firstState).isZero(),
                () -> assertThat(firstModes).isEqualTo(base),
                () -> assertThat(secondState).isEqualTo(ModeTable.UNINTERNED),
                () -> assertThat(secondModes.depth()).isEqualTo(2),
                () -> assertThat(stream.isRestartable()).isFalse());
    }

    @Test
    @DisplayName("EOF retains the uninterned buffer state even with recorded modes")
    void exposesUninternedEofState() {
        final ModeStack base = TestLexers.baseModes();
        final ModeTable table = ModeTable.create(base);
        final LexOptions options = LexOptions.defaults().withInitialModes(base).withStates(table);
        final TokenBuffer eager = Tokenizer.tokenize(
                TestLexers.unit("{"), LexKind.KINDS.vocabulary(), TestLexers.MODES, options);
        final TokenStream stream = stream("{", TestLexers.MODES, options);

        while (stream.advance() && !stream.kind().isEof()) {
            // Advance to the terminal EOF token.
        }

        assertAll(
                () -> assertThat(eager.state(eager.size() - 1)).isEqualTo(ModeTable.UNINTERNED),
                () -> assertThat(stream.kind()).isSameAs(TestLexers.kind(LexKind.EOF)),
                () -> assertThat(stream.state()).isEqualTo(ModeTable.UNINTERNED));
    }

    @Test
    @DisplayName("unrecorded lookahead equals token end while recorded lookahead includes probes")
    void exposesLookaheadSetting() {
        final Lexer lexer = cx -> {
            cx.peek(2);
            cx.advance();
            return TestLexers.kind(LexKind.IDENT);
        };
        final TokenStream plain = stream("abcd", lexer, LexOptions.defaults());
        final TokenStream recorded = stream("abcd", lexer, LexOptions.defaults().withLookahead(true));

        plain.advance();
        recorded.advance();

        assertAll(
                () -> assertThat(plain.lookaheadEnd()).isEqualTo(plain.end()),
                () -> assertThat(recorded.lookaheadEnd()).isEqualTo(3));
    }

    @Test
    @DisplayName("reported contract violation delivers a diagnostic error token and then EOF")
    void reportsContractViolation() {
        final TokenStream stream = stream("abc", cx -> TestLexers.kind(LexKind.IDENT), LexOptions.defaults());

        assertThat(stream.advance()).isTrue();
        assertAll(
                () -> assertThat(stream.kind()).isSameAs(TestLexers.kind(LexKind.ERROR_TOKEN)),
                () -> assertThat(stream.start()).isZero(),
                () -> assertThat(stream.end()).isEqualTo(3),
                () -> assertThat(stream.diagnostics()).hasSize(1),
                () -> assertThat(stream.diagnostics().getFirst().code())
                        .isSameAs(LexCodes.LEXER_CONTRACT_VIOLATED));
        assertThat(stream.advance()).isTrue();
        assertThat(stream.kind()).isSameAs(TestLexers.kind(LexKind.EOF));
        assertThat(stream.advance()).isFalse();
    }

    @Test
    @DisplayName("throwing contract policy propagates from advance")
    void throwsContractViolation() {
        final TokenStream stream = stream("x", cx -> TestLexers.kind(LexKind.IDENT),
                LexOptions.defaults().withContractPolicy(GrammarBugPolicy.THROW));

        assertThatThrownBy(stream::advance)
                .isInstanceOf(LexerContractException.class)
                .hasMessageContaining("made no progress");
    }

    @Test
    @DisplayName("token limits deliver the accepted prefix fallback error and EOF")
    void deliversLimitFallback() {
        final TokenStream stream = stream("ab", cx -> {
            cx.advance();
            return TestLexers.kind(LexKind.IDENT);
        }, LexOptions.defaults().withMaxTokens(1));
        final List<String> names = new ArrayList<>();
        final List<String> diagnostics = new ArrayList<>();

        while (stream.advance()) {
            names.add(stream.kind().name());
            for (final de.splatgames.aether.nodes.diagnostic.Diagnostic diagnostic : stream.diagnostics()) {
                diagnostics.add(diagnostic.code().id());
            }
        }

        assertAll(
                () -> assertThat(names).containsExactly("IDENT", "ERROR_TOKEN", "EOF"),
                () -> assertThat(diagnostics).containsExactly("AN0106"));
    }

    @Test
    @DisplayName("string form follows before-current and current token states")
    void rendersBoundedProgress() {
        final TokenStream stream = stream("x", TestLexers.SIMPLE, LexOptions.defaults());
        assertThat(stream.toString()).isEqualTo("TokenStream[unit=0, before first token]");

        stream.advance();

        assertThat(stream.toString()).isEqualTo("TokenStream[unit=0, at=0..1, kind=IDENT]");
    }

    /**
     * Creates a pull cursor over one standalone fixture source.
     *
     * @param text the complete source text
     * @param lexer the lexer callback
     * @param options the run settings
     * @return a stream before its first token
     */
    @NotNull
    private static TokenStream stream(@NotNull final String text, @NotNull final Lexer lexer,
                                      @NotNull final LexOptions options) {
        return Tokenizer.stream(TestLexers.unit(text), LexKind.KINDS.vocabulary(), lexer, options);
    }

    /**
     * Emits one virtual during scanning and another during finish.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class StreamVirtualLexer implements Lexer {

        /**
         * Emits a virtual and scans one source unit.
         *
         * @param cx the active context
         * @return an identifier kind
         */
        @NotNull
        @Override
        public SyntaxKind next(@NotNull final LexContext cx) {
            cx.emitVirtual(TestLexers.kind(LexKind.INDENT));
            cx.advance();
            return TestLexers.kind(LexKind.IDENT);
        }

        /**
         * Emits one final virtual token.
         *
         * @param cx the finish context
         */
        @Override
        public void finish(@NotNull final LexContext cx) {
            cx.emitVirtual(TestLexers.kind(LexKind.INDENT));
        }
    }
}
