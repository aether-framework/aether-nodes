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
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies trivia-based newline, line-start and adjacency derivation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenBufferFlagsTest {

    @Test
    @DisplayName("newlines in trivia mark the next significant token as preceded and at line start")
    void derivesFlagsAcrossTriviaRun() {
        final TokenBuffer buffer = builder("x\n/* c */ #define")
                .add(kind(LexKind.IDENT), 0, 0)
                .add(kind(LexKind.NEWLINE), 1, 0)
                .add(kind(LexKind.LINE_COMMENT), 2, 0)
                .add(kind(LexKind.WHITESPACE), 9, 0)
                .add(kind(LexKind.PLUS), 10, 0)
                .add(kind(LexKind.IDENT), 11, 0)
                .build(17);

        assertAll(
                () -> assertThat(buffer.flags(4)).isEqualTo(
                        TokenFlags.PRECEDED_BY_NEWLINE | TokenFlags.AT_LINE_START | TokenFlags.JOINT_WITH_NEXT),
                () -> assertThat(buffer.flags(5) & TokenFlags.JOINT_WITH_NEXT).isEqualTo(TokenFlags.JOINT_WITH_NEXT));
    }

    @Test
    @DisplayName("newline inside comment trivia establishes a new logical line")
    void findsNewlineInsideCommentTrivia() {
        final TokenBuffer buffer = builder("/* a\nb */ #")
                .add(kind(LexKind.LINE_COMMENT), 0, 0)
                .add(kind(LexKind.WHITESPACE), 9, 0)
                .add(kind(LexKind.PLUS), 10, 0)
                .build(11);

        assertThat(buffer.flags(2)).isEqualTo(
                TokenFlags.PRECEDED_BY_NEWLINE | TokenFlags.AT_LINE_START | TokenFlags.JOINT_WITH_NEXT);
    }

    @Test
    @DisplayName("newline inside a significant string does not affect the following token")
    void ignoresNewlineInsideSignificantToken() {
        final TokenBuffer buffer = builder("\"a\nb\" #")
                .add(kind(LexKind.STRING), 0, 0)
                .add(kind(LexKind.WHITESPACE), 5, 0)
                .add(kind(LexKind.PLUS), 6, 0)
                .build(7);

        assertThat(buffer.flags(2)).isEqualTo(TokenFlags.JOINT_WITH_NEXT);
    }

    @Test
    @DisplayName("sub-range starting mid-line gives its first token no line flags")
    void startsSubRangeMidLine() {
        final SourceUnit unit = unit("x a b");
        final TokenBuffer buffer = TokenBuffer.builder(unit, LexKind.KINDS.vocabulary(), 2)
                .add(kind(LexKind.IDENT), 2, 0)
                .add(kind(LexKind.WHITESPACE), 3, 0)
                .add(kind(LexKind.IDENT), 4, 0)
                .build(5);

        assertThat(buffer.flags(0)).isZero();
    }

    @Test
    @DisplayName("sub-range starting after LF or CR marks line start but not preceding trivia newline")
    void startsSubRangeAfterTerminator() {
        final TokenBuffer afterLineFeed = TokenBuffer.builder(unit("x\na b"), LexKind.KINDS.vocabulary(), 2)
                .add(kind(LexKind.IDENT), 2, 0)
                .add(kind(LexKind.WHITESPACE), 3, 0)
                .add(kind(LexKind.IDENT), 4, 0)
                .build(5);
        final TokenBuffer afterCarriageReturn = TokenBuffer.builder(unit("x\ra b"), LexKind.KINDS.vocabulary(), 2)
                .add(kind(LexKind.IDENT), 2, 0)
                .add(kind(LexKind.WHITESPACE), 3, 0)
                .add(kind(LexKind.IDENT), 4, 0)
                .build(5);

        assertAll(
                () -> assertThat(afterLineFeed.flags(0)).isEqualTo(TokenFlags.AT_LINE_START),
                () -> assertThat(afterCarriageReturn.flags(0)).isEqualTo(TokenFlags.AT_LINE_START));
    }

    @Test
    @DisplayName("leading trivia at source start marks line start without inventing a preceding newline")
    void handlesLeadingTriviaWithoutNewline() {
        final TokenBuffer buffer = builder("  x")
                .add(kind(LexKind.WHITESPACE), 0, 0)
                .add(kind(LexKind.IDENT), 2, 0)
                .build(3);

        assertThat(buffer.flags(1)).isEqualTo(TokenFlags.AT_LINE_START | TokenFlags.JOINT_WITH_NEXT);
    }

    @Test
    @DisplayName("adjacent significant tokens are joint including the token immediately before EOF")
    void derivesJointFlagsForAdjacentTokens() {
        final TokenBuffer buffer = builder("x>>y")
                .add(kind(LexKind.IDENT), 0, 0)
                .add(kind(LexKind.PLUS), 1, 0)
                .add(kind(LexKind.PLUS), 2, 0)
                .add(kind(LexKind.IDENT), 3, 0)
                .build(4);

        assertAll(
                () -> assertThat(buffer.flags(0)).isEqualTo(
                        TokenFlags.AT_LINE_START | TokenFlags.JOINT_WITH_NEXT),
                () -> assertThat(buffer.flags(1)).isEqualTo(TokenFlags.JOINT_WITH_NEXT),
                () -> assertThat(buffer.flags(2)).isEqualTo(TokenFlags.JOINT_WITH_NEXT),
                () -> assertThat(buffer.flags(3)).isEqualTo(TokenFlags.JOINT_WITH_NEXT),
                () -> assertThat(buffer.flags(4)).isZero());
    }

    @Test
    @DisplayName("intervening trivia breaks jointness only across that trivia")
    void breaksJointnessAcrossTrivia() {
        final TokenBuffer buffer = builder("x> >y")
                .add(kind(LexKind.IDENT), 0, 0)
                .add(kind(LexKind.PLUS), 1, 0)
                .add(kind(LexKind.WHITESPACE), 2, 0)
                .add(kind(LexKind.PLUS), 3, 0)
                .add(kind(LexKind.IDENT), 4, 0)
                .build(5);

        assertAll(
                () -> assertThat(buffer.flags(0) & TokenFlags.JOINT_WITH_NEXT)
                        .isEqualTo(TokenFlags.JOINT_WITH_NEXT),
                () -> assertThat(buffer.flags(1) & TokenFlags.JOINT_WITH_NEXT).isZero(),
                () -> assertThat(buffer.flags(3) & TokenFlags.JOINT_WITH_NEXT)
                        .isEqualTo(TokenFlags.JOINT_WITH_NEXT));
    }

    @Test
    @DisplayName("single token is joint with EOF")
    void makesLastTokenJointWithEof() {
        final TokenBuffer buffer = builder("x").add(kind(LexKind.IDENT), 0, 0).build(1);

        assertThat(buffer.flags(0)).isEqualTo(TokenFlags.AT_LINE_START | TokenFlags.JOINT_WITH_NEXT);
    }

    @Test
    @DisplayName("newline trivia before EOF marks EOF as preceded and at line start")
    void marksEofAfterNewline() {
        final TokenBuffer buffer = builder("x\n")
                .add(kind(LexKind.IDENT), 0, 0)
                .add(kind(LexKind.NEWLINE), 1, 0)
                .build(2);

        assertThat(buffer.flags(2)).isEqualTo(TokenFlags.PRECEDED_BY_NEWLINE | TokenFlags.AT_LINE_START);
    }

    @Test
    @DisplayName("zero-width sub-range EOF retains its surrounding line-start state")
    void derivesLineStartForEmptySubRanges() {
        final TokenBuffer atStart = TokenBuffer.builder(
                unit("ab"), LexKind.KINDS.vocabulary(), 0).build(0);
        final TokenBuffer midLine = TokenBuffer.builder(
                unit("ab"), LexKind.KINDS.vocabulary(), 1).build(1);
        final TokenBuffer afterNewline = TokenBuffer.builder(
                unit("a\nb"), LexKind.KINDS.vocabulary(), 2).build(2);

        assertAll(
                () -> assertThat(atStart.flags(0)).isEqualTo(TokenFlags.AT_LINE_START),
                () -> assertThat(midLine.flags(0)).isZero(),
                () -> assertThat(afterNewline.flags(0)).isEqualTo(TokenFlags.AT_LINE_START));
    }

    @Test
    @DisplayName("CR LF and CRLF trivia all establish exactly the same next-token flags")
    void handlesAllLineTerminators() {
        assertAll(
                () -> assertThat(flagsAfterTrivia("a\nb", 1, 2)).isEqualTo(
                        TokenFlags.PRECEDED_BY_NEWLINE | TokenFlags.AT_LINE_START | TokenFlags.JOINT_WITH_NEXT),
                () -> assertThat(flagsAfterTrivia("a\rb", 1, 2)).isEqualTo(
                        TokenFlags.PRECEDED_BY_NEWLINE | TokenFlags.AT_LINE_START | TokenFlags.JOINT_WITH_NEXT),
                () -> assertThat(flagsAfterTrivia("a\r\nb", 1, 3)).isEqualTo(
                        TokenFlags.PRECEDED_BY_NEWLINE | TokenFlags.AT_LINE_START | TokenFlags.JOINT_WITH_NEXT));
    }

    @Test
    @DisplayName("building identical buffers yields identical flags")
    void derivesFlagsDeterministically() {
        final TokenBuffer first = builder(" a\nb")
                .add(kind(LexKind.WHITESPACE), 0, 0)
                .add(kind(LexKind.IDENT), 1, 0)
                .add(kind(LexKind.NEWLINE), 2, 0)
                .add(kind(LexKind.IDENT), 3, 0)
                .build(4);
        final TokenBuffer second = builder(" a\nb")
                .add(kind(LexKind.WHITESPACE), 0, 0)
                .add(kind(LexKind.IDENT), 1, 0)
                .add(kind(LexKind.NEWLINE), 2, 0)
                .add(kind(LexKind.IDENT), 3, 0)
                .build(4);

        for (int index = 0; index < first.size(); index++) {
            assertThat(first.flags(index)).isEqualTo(second.flags(index));
        }
    }

    /**
     * Returns flags of the significant token after one trivia token.
     *
     * @param text complete source text
     * @param triviaStart inclusive trivia start
     * @param significantStart inclusive final-token start
     * @return flags of the final significant token
     */
    private static int flagsAfterTrivia(@NotNull final String text, final int triviaStart,
                                        final int significantStart) {
        final TokenBuffer buffer = builder(text)
                .add(kind(LexKind.IDENT), 0, 0)
                .add(kind(LexKind.NEWLINE), triviaStart, 0)
                .add(kind(LexKind.IDENT), significantStart, 0)
                .build(text.length());
        return buffer.flags(2);
    }

    /**
     * Creates a builder over standalone text.
     *
     * @param text the complete source text
     * @return the empty builder
     */
    @NotNull
    private static TokenBuffer.Builder builder(@NotNull final String text) {
        return TokenBuffer.builder(unit(text), LexKind.KINDS.vocabulary());
    }

    /**
     * Creates a standalone source unit.
     *
     * @param text the complete source text
     * @return a new source unit
     */
    @NotNull
    private static SourceUnit unit(@NotNull final String text) {
        return SourceUnit.standalone(SourceText.of("flags.lex", text));
    }

    /**
     * Resolves a test kind declaration.
     *
     * @param declaration the declaration
     * @return the registered kind
     */
    @NotNull
    private static SyntaxKind kind(@NotNull final LexKind declaration) {
        return LexKind.KINDS.kind(declaration);
    }
}
