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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded cursor reads, scan primitives and current-token operations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LexContextTest {

    @Test
    @DisplayName("peeks and advances UTF-16 units and code points without crossing the range end")
    void readsBoundedCodePoints() {
        final LexContext context = context("a😀b", 0, 4);

        assertThat(context.peek()).isEqualTo('a');
        assertThat(context.advance()).isEqualTo('a');
        assertThat(context.peekCodePoint()).isEqualTo(0x1F600);
        assertThat(context.advanceCodePoint()).isEqualTo(0x1F600);
        assertThat(context.offset()).isEqualTo(3);
        assertThat(context.advance()).isEqualTo('b');
        assertAll(
                () -> assertThat(context.atEnd()).isTrue(),
                () -> assertThat(context.peek()).isEqualTo(-1),
                () -> assertThat(context.peekCodePoint()).isEqualTo(-1),
                () -> assertThat(context.advance()).isEqualTo(-1),
                () -> assertThat(context.advanceCodePoint()).isEqualTo(-1),
                () -> assertThat(context.offset()).isEqualTo(4));
    }

    @Test
    @DisplayName("a high surrogate at the selected range end remains a lone surrogate")
    void keepsBoundarySurrogateLone() {
        final LexContext context = context("😀", 0, 1);

        assertAll(
                () -> assertThat(context.peekCodePoint()).isEqualTo(55_357),
                () -> assertThat(context.advanceCodePoint()).isEqualTo(55_357),
                () -> assertThat(context.offset()).isEqualTo(1),
                () -> assertThat(context.atEnd()).isTrue());
    }

    @Test
    @DisplayName("lone low surrogates nulls noncharacters and byte-order marks are ordinary units")
    void acceptsUnusualUnits() {
        final String text = "\0￿\uDC00﻿";
        final LexContext context = context(text, 0, text.length());

        assertAll(
                () -> assertThat(context.advanceCodePoint()).isZero(),
                () -> assertThat(context.advanceCodePoint()).isEqualTo(0xFFFF),
                () -> assertThat(context.advanceCodePoint()).isEqualTo(0xDC00),
                () -> assertThat(context.advanceCodePoint()).isEqualTo(0xFEFF),
                () -> assertThat(context.atEnd()).isTrue());
    }

    @Test
    @DisplayName("large lookahead and advances clamp without integer overflow")
    void clampsLargeDistances() {
        final LexContext context = context("abcdef", 1, 5);

        assertThat(context.peek(Integer.MAX_VALUE)).isEqualTo(-1);
        context.advance(1_000);

        assertAll(
                () -> assertThat(context.offset()).isEqualTo(5),
                () -> assertThat(context.peek()).isEqualTo(-1),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> context.peek(-1)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> context.advance(-1)));
    }

    @Test
    @DisplayName("zero-unit advance changes neither cursor nor inspected extent")
    void zeroAdvanceIsNoOp() {
        final LexContext context = context("abc", 0, 3);
        final int before = context.lookaheadEnd();

        context.advance(0);

        assertAll(
                () -> assertThat(context.offset()).isZero(),
                () -> assertThat(context.lookaheadEnd()).isEqualTo(before));
    }

    @Test
    @DisplayName("literal operations match atomically and reject empty needles")
    void handlesLiteralOperations() {
        final LexContext context = context("abcdef", 0, 5);

        assertAll(
                () -> assertThat(context.lookingAt("abc")).isTrue(),
                () -> assertThat(context.offset()).isZero(),
                () -> assertThat(context.eat("abc")).isTrue(),
                () -> assertThat(context.offset()).isEqualTo(3),
                () -> assertThat(context.eat("def")).isFalse(),
                () -> assertThat(context.offset()).isEqualTo(3),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> context.eat(""))
                        .withMessage("expected must not be empty"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> context.lookingAt(""))
                        .withMessage("expected must not be empty"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> context.eatThrough(""))
                        .withMessage("terminator must not be empty"));
    }

    @Test
    @DisplayName("character-class and delimiter scans report consumed UTF-16 units")
    void scansClassesAndDelimiters() {
        final LexContext context = context("ab12 rest*/tail", 0, 15);

        assertAll(
                () -> assertThat(context.eatIf(CharClass.ASCII_LETTER)).isTrue(),
                () -> assertThat(context.eatWhile(CharClass.ASCII_LETTER)).isEqualTo(1),
                () -> assertThat(context.eatWhile(CharClass.ASCII_DIGIT)).isEqualTo(2),
                () -> assertThat(context.eatUntil('r')).isEqualTo(1),
                () -> assertThat(context.peek()).isEqualTo('r'),
                () -> assertThat(context.eatThrough("*/")).isTrue(),
                () -> assertThat(context.lexeme()).isEqualTo("ab12 rest*/"));
    }

    @Test
    @DisplayName("unterminated scans consume exactly to the configured range end")
    void consumesUnterminatedRegion() {
        final LexContext context = context("abcxyz", 0, 5);

        assertThat(context.eatUntil('\n')).isEqualTo(5);
        assertThat(context.atEnd()).isTrue();

        final LexContext through = context("abcxyz", 0, 5);
        assertAll(
                () -> assertThat(through.eatThrough("*/")).isFalse(),
                () -> assertThat(through.offset()).isEqualTo(5),
                () -> assertThat(through.atEnd()).isTrue());
    }

    @Test
    @DisplayName("reset stays within the consumed token and preserves furthest inspection")
    void resetsWithinCurrentToken() {
        final LexContext context = context("abcdef", 1, 6);
        context.advance(3);
        assertThat(context.peek(1)).isEqualTo('f');
        final int inspected = context.lookaheadEnd();

        context.reset(2);

        assertAll(
                () -> assertThat(context.offset()).isEqualTo(2),
                () -> assertThat(context.lookaheadEnd()).isEqualTo(inspected),
                () -> assertThatThrownBy(() -> context.reset(0))
                        .isInstanceOf(LexerContractException.class)
                        .hasMessageContaining("outside current token"),
                () -> assertThatThrownBy(() -> context.reset(3))
                        .isInstanceOf(LexerContractException.class)
                        .hasMessageContaining("outside current token"));
    }

    @Test
    @DisplayName("lexeme length and equality use the active consumed range")
    void exposesCurrentLexeme() {
        final LexContext context = context("xabcx", 1, 4);
        context.advance(3);

        assertAll(
                () -> assertThat(context.tokenStart()).isEqualTo(1),
                () -> assertThat(context.offset()).isEqualTo(4),
                () -> assertThat(context.tokenLength()).isEqualTo(3),
                () -> assertThat(context.lexeme()).isEqualTo("abc"),
                () -> assertThat(context.lexemeEquals("abc")).isTrue(),
                () -> assertThat(context.lexemeEquals("ab")).isFalse(),
                () -> assertThatNullPointerException().isThrownBy(() -> context.lexemeEquals(null))
                        .withMessage("expected"));
    }

    @Test
    @DisplayName("keyword lookup returns reserved kinds but excludes contextual text")
    void resolvesKeywords() {
        final LexContext reserved = keywordContext("if");
        reserved.advance(2);
        final LexContext contextual = keywordContext("when");
        contextual.advance(4);
        final SyntaxKind fallback = KeywordKind.KINDS.kind(KeywordKind.IDENT);

        assertAll(
                () -> assertThat(reserved.keywordOr(fallback))
                        .isSameAs(KeywordKind.KINDS.kind(KeywordKind.IF)),
                () -> assertThat(contextual.keywordOr(fallback)).isSameAs(fallback),
                () -> assertThat(keywordContext("").keywordOr(fallback)).isSameAs(fallback),
                () -> assertThatNullPointerException().isThrownBy(() -> reserved.keywordOr(null))
                        .withMessage("fallback"));
    }

    @Test
    @DisplayName("flags accumulate lexer bits and reject derived bits")
    void accumulatesFlags() {
        final LexContext context = context("x", 0, 1);

        context.flag(0);
        context.flag(TokenFlags.UNTERMINATED);
        context.flag(TokenFlags.USER_1);

        assertAll(
                () -> assertThat(context.pendingFlags())
                        .isEqualTo(TokenFlags.UNTERMINATED | TokenFlags.USER_1),
                () -> assertThatThrownBy(() -> context.flag(TokenFlags.AT_LINE_START))
                        .isInstanceOf(LexerContractException.class)
                        .hasMessageContaining("lexer-settable flag misuse"));
    }

    @Test
    @DisplayName("context accessors expose whole-unit coordinates and a bounded summary")
    void exposesRunContext() {
        final LexContext context = context("abcdef", 2, 5);

        assertAll(
                () -> assertThat(context.text()).isEqualTo("abcdef"),
                () -> assertThat(context.unit().text().asString()).isEqualTo("abcdef"),
                () -> assertThat(context.vocabulary()).isSameAs(LexKind.KINDS.vocabulary()),
                () -> assertThat(context.rangeStart()).isEqualTo(2),
                () -> assertThat(context.rangeEnd()).isEqualTo(5),
                () -> assertThat(context.toString())
                        .startsWith("LexContext[unit=0, token=2..2, mode=")
                        .hasSizeLessThanOrEqualTo(512));
    }

    @Test
    @DisplayName("reference scan primitives reject null by parameter name")
    void rejectsNullReferences() {
        final LexContext context = context("abc", 0, 3);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> context.eat((String) null))
                        .withMessage("expected"),
                () -> assertThatNullPointerException().isThrownBy(() -> context.eatIf(null))
                        .withMessage("chars"),
                () -> assertThatNullPointerException().isThrownBy(() -> context.eatWhile(null))
                        .withMessage("chars"),
                () -> assertThatNullPointerException().isThrownBy(() -> context.eatThrough(null))
                        .withMessage("terminator"),
                () -> assertThatNullPointerException().isThrownBy(() -> context.lookingAt(null))
                        .withMessage("expected"));
    }

    /**
     * Creates and begins one direct context over a fixture vocabulary.
     *
     * @param text the whole unit text
     * @param start the inclusive range start
     * @param end the exclusive range end
     * @return the active test context
     */
    @NotNull
    private static LexContext context(@NotNull final String text, final int start, final int end) {
        final LexContext context = new LexContext(TestLexers.unit(text), LexKind.KINDS.vocabulary(), start, end,
                TestLexers.baseModes(), LexOptions.DEFAULT_MAX_MODE_DEPTH, Cancellation.NONE);
        context.begin(start, 100);
        return context;
    }

    /**
     * Creates and begins a context over the keyword-specific vocabulary.
     *
     * @param text the complete unit text
     * @return the active test context
     */
    @NotNull
    private static LexContext keywordContext(@NotNull final String text) {
        final LexContext context = new LexContext(TestLexers.unit(text), KeywordKind.KINDS.vocabulary(), 0,
                text.length(), TestLexers.baseModes(), LexOptions.DEFAULT_MAX_MODE_DEPTH, Cancellation.NONE);
        context.begin(0, 100);
        return context;
    }

    /**
     * Declares reserved and contextual keyword fixtures.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum KeywordKind implements KindDeclaration {

        /**
         * Ordinary identifier fallback.
         */
        IDENT(KindSpec.token()),

        /**
         * Automatically resolved reserved keyword.
         */
        IF(KindSpec.keyword("if")),

        /**
         * Contextual text excluded from automatic lookup.
         */
        WHEN(KindSpec.contextual("when")),

        /**
         * Required error token.
         */
        ERROR_TOKEN(KindSpec.errorToken()),

        /**
         * Required EOF token.
         */
        EOF(KindSpec.eof()),

        /**
         * Ordinary root node.
         */
        ROOT(KindSpec.node()),

        /**
         * Required error node.
         */
        ERROR_NODE(KindSpec.errorNode());

        /**
         * Enum mapping and complete vocabulary.
         */
        private static final EnumKinds<KeywordKind> KINDS = EnumKinds.of(KeywordKind.class);

        /**
         * Immutable declaration properties.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one declaration.
         *
         * @param spec the immutable properties
         */
        KeywordKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns the properties copied during registration.
         *
         * @return the immutable specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }
}
