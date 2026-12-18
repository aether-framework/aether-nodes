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
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies prefix copying, suffix relexing, metadata matching and boundaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RelexFromTest {

    @Test
    @DisplayName("relexing any token boundary with the original lexer reproduces every stored column")
    void reproducesOriginalBuffer() {
        final SourceUnit unit = TestLexers.unit("alpha + 12\nbeta");
        final ModeStack base = TestLexers.baseModes();
        final ModeTable table = ModeTable.create(base);
        final LexOptions options = LexOptions.defaults().withInitialModes(base)
                .withStates(table).withLookahead(true);
        final TokenBuffer original = Tokenizer.tokenize(
                unit, LexKind.KINDS.vocabulary(), TestLexers.SIMPLE, options);

        for (int index = 0; index < original.size(); index++) {
            final TokenBuffer relexed = Tokenizer.relexFrom(
                    original, index, base, TestLexers.SIMPLE, options);
            assertEquivalent(original, relexed);
        }
    }

    @Test
    @DisplayName("relexing every boundary with queued virtuals reproduces every stored column")
    void reproducesVirtualTokenBuffer() {
        final ModeStack base = TestLexers.baseModes();
        final LexOptions options = LexOptions.defaults();
        final TokenBuffer scanVirtuals = Tokenizer.tokenize(
                TestLexers.unit("ab"), LexKind.KINDS.vocabulary(), TestLexers.VIRTUALS, options);
        final Lexer finishVirtuals = TestLexers.finishVirtuals(2);
        final TokenBuffer finalVirtuals = Tokenizer.tokenize(
                TestLexers.unit("ab"), LexKind.KINDS.vocabulary(), finishVirtuals, options);

        for (int index = 0; index < scanVirtuals.size(); index++) {
            assertEquivalent(scanVirtuals, Tokenizer.relexFrom(
                    scanVirtuals, index, base, TestLexers.VIRTUALS, options));
        }
        for (int index = 0; index < finalVirtuals.size(); index++) {
            assertEquivalent(finalVirtuals, Tokenizer.relexFrom(
                    finalVirtuals, index, base, finishVirtuals, options));
        }
    }

    @Test
    @DisplayName("relexing from EOF copies every real token and reproduces an equal buffer")
    void relexesEmptySuffix() {
        final ModeStack base = TestLexers.baseModes();
        final ModeTable table = ModeTable.create(base);
        final LexOptions options = LexOptions.defaults().withInitialModes(base).withStates(table);
        final TokenBuffer original = Tokenizer.tokenize(
                TestLexers.unit("abc"), LexKind.KINDS.vocabulary(), TestLexers.SIMPLE, options);

        final TokenBuffer relexed = Tokenizer.relexFrom(
                original, original.size() - 1, base, TestLexers.SIMPLE, options);

        assertEquivalent(original, relexed);
    }

    @Test
    @DisplayName("relexing from EOF preserves already materialized finish virtuals")
    void preservesFinishEffectsAtEof() {
        final Lexer lexer = TestLexers.finishVirtuals(2);
        final TokenBuffer original = Tokenizer.tokenize(
                TestLexers.unit("x"), LexKind.KINDS.vocabulary(), lexer);

        final TokenBuffer relexed = Tokenizer.relexFrom(
                original, original.size() - 1, TestLexers.baseModes(), lexer, LexOptions.defaults());

        assertAll(
                () -> assertThat(relexed.asList()).extracting(token -> token.kind().name())
                        .containsExactly("IDENT", "INDENT", "INDENT", "EOF"),
                () -> assertEquivalent(original, relexed));
    }

    @Test
    @DisplayName("relexing an aborted buffer from EOF preserves its terminal diagnostic exactly")
    void preservesAbortedEofDiagnostic() {
        final Lexer lexer = cx -> {
            cx.advance();
            return TestLexers.kind(LexKind.IDENT);
        };
        final LexOptions options = LexOptions.defaults().withMaxTokens(3);
        final TokenBuffer original = Tokenizer.tokenize(
                TestLexers.unit("abcdef"), LexKind.KINDS.vocabulary(), lexer, options);

        final TokenBuffer relexed = Tokenizer.relexFrom(
                original, original.size() - 1, TestLexers.baseModes(), lexer, options);

        assertEquivalent(original, relexed);
    }

    @Test
    @DisplayName("token index is checked against the complete buffer including EOF")
    void validatesTokenIndex() {
        final TokenBuffer tokens = Tokenizer.tokenize(
                TestLexers.unit("x"), LexKind.KINDS.vocabulary(), TestLexers.SIMPLE);

        assertAll(
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> Tokenizer.relexFrom(
                        tokens, -1, TestLexers.baseModes(), TestLexers.SIMPLE, LexOptions.defaults())),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> Tokenizer.relexFrom(
                        tokens, tokens.size(), TestLexers.baseModes(), TestLexers.SIMPLE, LexOptions.defaults())));
    }

    @Test
    @DisplayName("state and lookahead recording must match the existing buffer exactly")
    void validatesRecordingOptions() {
        final ModeStack base = TestLexers.baseModes();
        final ModeTable table = ModeTable.create(base);
        final LexOptions recorded = LexOptions.defaults().withInitialModes(base)
                .withStates(table).withLookahead(true);
        final TokenBuffer tokens = Tokenizer.tokenize(
                TestLexers.unit("x"), LexKind.KINDS.vocabulary(), TestLexers.SIMPLE, recorded);
        final ModeTable otherTable = ModeTable.create(base);

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Tokenizer.relexFrom(
                        tokens, 0, base, TestLexers.SIMPLE, recorded.withoutStates()))
                        .withMessageContaining("state recording mismatch"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Tokenizer.relexFrom(
                        tokens, 0, base, TestLexers.SIMPLE, recorded.withStates(otherTable)))
                        .withMessageContaining("state table mismatch"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Tokenizer.relexFrom(
                        tokens, 0, base, TestLexers.SIMPLE, recorded.withLookahead(false)))
                        .withMessageContaining("lookahead recording mismatch"));

        final TokenBuffer plain = Tokenizer.tokenize(
                TestLexers.unit("x"), LexKind.KINDS.vocabulary(), TestLexers.SIMPLE);
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Tokenizer.relexFrom(
                        plain, 0, base, TestLexers.SIMPLE, LexOptions.defaults().withStates(table))),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Tokenizer.relexFrom(
                        plain, 0, base, TestLexers.SIMPLE, LexOptions.defaults().withLookahead(true))));
    }

    @Test
    @DisplayName("a different suffix lexer preserves prefix diagnostics and recomputes derived flags")
    void preservesPrefixAndChangesSuffix() {
        final Lexer originalLexer = cx -> {
            cx.advance();
            if (cx.tokenStart() == 0) {
                cx.error(LexCodes.MALFORMED_NUMBER, Message.text("prefix diagnostic"));
            }
            return cx.lexemeEquals("+")
                    ? TestLexers.kind(LexKind.PLUS) : TestLexers.kind(LexKind.IDENT);
        };
        final TokenBuffer original = Tokenizer.tokenize(
                TestLexers.unit("x+y"), LexKind.KINDS.vocabulary(), originalLexer);
        final Lexer triviaSuffix = cx -> {
            cx.advance(cx.rangeEnd() - cx.offset());
            return TestLexers.kind(LexKind.WHITESPACE);
        };

        final TokenBuffer changed = Tokenizer.relexFrom(
                original, 1, TestLexers.baseModes(), triviaSuffix, LexOptions.defaults());

        assertAll(
                () -> assertThat(changed.kind(0)).isSameAs(original.kind(0)),
                () -> assertThat(changed.text(0)).isEqualTo("x"),
                () -> assertThat(changed.diagnostics(0)).isEqualTo(original.diagnostics(0)),
                () -> assertThat(changed.diagnostics()).hasSize(1),
                () -> assertThat(original.flags(0) & TokenFlags.JOINT_WITH_NEXT)
                        .isEqualTo(TokenFlags.JOINT_WITH_NEXT),
                () -> assertThat(changed.flags(0) & TokenFlags.JOINT_WITH_NEXT).isZero(),
                () -> assertThat(changed.kind(1)).isSameAs(TestLexers.kind(LexKind.WHITESPACE)),
                () -> assertThat(changed.text(1)).isEqualTo("+y"));
    }

    @Test
    @DisplayName("sub-range coverage survives suffix relexing even when option ranges differ")
    void preservesSubRange() {
        final TokenBuffer original = Tokenizer.tokenize(
                TestLexers.unit("x a b z"), LexKind.KINDS.vocabulary(), TestLexers.SIMPLE,
                LexOptions.defaults().withRange(2, 7));

        final TokenBuffer relexed = Tokenizer.relexFrom(
                original, 1, TestLexers.baseModes(), TestLexers.SIMPLE,
                LexOptions.defaults().withRange(0, 1));

        assertAll(
                () -> assertThat(relexed.startOffset()).isEqualTo(2),
                () -> assertThat(relexed.endOffset()).isEqualTo(7),
                () -> assertThat(relexed.dump()).isEqualTo(original.dump()));
    }

    @Test
    @DisplayName("copied tokens count against max tokens before suffix scanning")
    void countsCopiedPrefixAgainstLimit() {
        final TokenBuffer original = Tokenizer.tokenize(
                TestLexers.unit("a b"), LexKind.KINDS.vocabulary(), TestLexers.SIMPLE);

        final TokenBuffer limited = Tokenizer.relexFrom(
                original, 2, TestLexers.baseModes(), TestLexers.SIMPLE,
                LexOptions.defaults().withMaxTokens(2));

        assertAll(
                () -> assertThat(limited.asList()).extracting(token -> token.kind().name())
                        .containsExactly("IDENT", "WHITESPACE", "ERROR_TOKEN", "EOF"),
                () -> assertThat(limited.text(2)).isEqualTo("b"),
                () -> assertThat(limited.diagnostics(2).getFirst().code()).isSameAs(LexCodes.TOO_MANY_TOKENS));
    }

    @Test
    @DisplayName("throw policy propagates suffix contract failure without exposing a partial buffer")
    void throwsSuffixContractFailure() {
        final TokenBuffer original = Tokenizer.tokenize(
                TestLexers.unit("abc"), LexKind.KINDS.vocabulary(), TestLexers.SIMPLE);
        final Lexer broken = cx -> TestLexers.kind(LexKind.IDENT);

        assertThatThrownBy(() -> Tokenizer.relexFrom(
                original, 0, TestLexers.baseModes(), broken,
                LexOptions.defaults().withContractPolicy(GrammarBugPolicy.THROW)))
                .isInstanceOf(LexerContractException.class)
                .hasMessageContaining("made no progress");
    }

    @Test
    @DisplayName("relex rejects null reference arguments by parameter name")
    void rejectsNulls() {
        final TokenBuffer tokens = Tokenizer.tokenize(
                TestLexers.unit("x"), LexKind.KINDS.vocabulary(), TestLexers.SIMPLE);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> Tokenizer.relexFrom(
                        null, 0, TestLexers.baseModes(), TestLexers.SIMPLE, LexOptions.defaults()))
                        .withMessage("tokens"),
                () -> assertThatNullPointerException().isThrownBy(() -> Tokenizer.relexFrom(
                        tokens, 0, null, TestLexers.SIMPLE, LexOptions.defaults())).withMessage("modes"),
                () -> assertThatNullPointerException().isThrownBy(() -> Tokenizer.relexFrom(
                        tokens, 0, TestLexers.baseModes(), null, LexOptions.defaults())).withMessage("lexer"),
                () -> assertThatNullPointerException().isThrownBy(() -> Tokenizer.relexFrom(
                        tokens, 0, TestLexers.baseModes(), TestLexers.SIMPLE, null)).withMessage("options"));
    }

    /**
     * Compares every observable token-buffer column and diagnostic list literally.
     *
     * @param expected the original buffer
     * @param actual the relexed buffer
     */
    private static void assertEquivalent(@NotNull final TokenBuffer expected, @NotNull final TokenBuffer actual) {
        assertAll(
                () -> assertThat(actual.startOffset()).isEqualTo(expected.startOffset()),
                () -> assertThat(actual.endOffset()).isEqualTo(expected.endOffset()),
                () -> assertThat(actual.size()).isEqualTo(expected.size()),
                () -> assertThat(actual.dump()).isEqualTo(expected.dump()),
                () -> assertThat(actual.hasStates()).isEqualTo(expected.hasStates()),
                () -> assertThat(actual.hasLookahead()).isEqualTo(expected.hasLookahead()));
        for (int index = 0; index < expected.size(); index++) {
            final int token = index;
            assertAll(
                    () -> assertThat(actual.kind(token)).isSameAs(expected.kind(token)),
                    () -> assertThat(actual.start(token)).isEqualTo(expected.start(token)),
                    () -> assertThat(actual.end(token)).isEqualTo(expected.end(token)),
                    () -> assertThat(actual.flags(token)).isEqualTo(expected.flags(token)),
                    () -> {
                        if (expected.hasStates()) {
                            assertThat(actual.state(token)).isEqualTo(expected.state(token));
                        }
                    },
                    () -> {
                        if (expected.hasLookahead()) {
                            assertThat(actual.lookaheadEnd(token)).isEqualTo(expected.lookaheadEnd(token));
                        }
                    },
                    () -> assertThat(actual.diagnostics(token)).isEqualTo(expected.diagnostics(token)));
        }
    }
}
