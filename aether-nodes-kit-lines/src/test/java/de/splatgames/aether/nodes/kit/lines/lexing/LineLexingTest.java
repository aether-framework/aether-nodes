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

package de.splatgames.aether.nodes.kit.lines.lexing;

import de.splatgames.aether.nodes.kit.lines.BackslashContinuation;
import de.splatgames.aether.nodes.kit.lines.Continuation;
import de.splatgames.aether.nodes.kit.lines.shape.CommentSyntax;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies physical line and continuation helpers for lossless lexers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LineLexingTest {

    @Test
    @DisplayName("recognizes LF, CRLF and CR terminators only")
    void recognizesPhysicalTerminators() {
        assertAll(
                () -> assertThat(LineLexing.terminatorLength("a\nb", 1)).isEqualTo(1),
                () -> assertThat(LineLexing.terminatorLength("a\r\nb", 1)).isEqualTo(2),
                () -> assertThat(LineLexing.terminatorLength("a\rb", 1)).isEqualTo(1),
                () -> assertThat(LineLexing.terminatorLength("a\r\nb", 2)).isEqualTo(1),
                () -> assertThat(LineLexing.terminatorLength("ab", 0)).isZero(),
                () -> assertThat(LineLexing.terminatorLength("a", 1)).isZero());
    }

    @Test
    @DisplayName("finds content ends without treating Unicode separators as terminators")
    void findsLineContentEnds() {
        final String unicodeSeparator = "a" + Character.toString(0x2028) + "b";
        assertAll(
                () -> assertThat(LineLexing.lineContentEnd("ab\ncd", 0)).isEqualTo(2),
                () -> assertThat(LineLexing.lineContentEnd("ab\ncd", 2)).isEqualTo(2),
                () -> assertThat(LineLexing.lineContentEnd("ab\ncd", 3)).isEqualTo(5),
                () -> assertThat(LineLexing.lineContentEnd("ab\r\ncd", 1)).isEqualTo(2),
                () -> assertThat(LineLexing.lineContentEnd("ab\r\ncd", 3)).isEqualTo(3),
                () -> assertThat(LineLexing.lineContentEnd("", 0)).isZero(),
                () -> assertThat(LineLexing.lineContentEnd(unicodeSeparator, 0)).isEqualTo(3));
    }

    @Test
    @DisplayName("classifies physical and virtual final line starts")
    void classifiesLineStarts() {
        final String unicodeSeparator = "a" + Character.toString(0x2028) + "b";
        assertAll(
                () -> assertThat(LineLexing.atLineStart("", 0)).isTrue(),
                () -> assertThat(LineLexing.atLineStart("a\nb", 2)).isTrue(),
                () -> assertThat(LineLexing.atLineStart("a\nb", 1)).isFalse(),
                () -> assertThat(LineLexing.atLineStart("a\r\nb", 2)).isFalse(),
                () -> assertThat(LineLexing.atLineStart("a\r\nb", 3)).isTrue(),
                () -> assertThat(LineLexing.atLineStart("a\rb", 2)).isTrue(),
                () -> assertThat(LineLexing.atLineStart("a\n", 2)).isTrue(),
                () -> assertThat(LineLexing.atLineStart(unicodeSeparator, 2)).isFalse());
    }

    @Test
    @DisplayName("counts only space and tab indentation at line starts")
    void countsIndentation() {
        assertAll(
                () -> assertThat(LineLexing.indentWidth(" \t x", 0)).isEqualTo(3),
                () -> assertThat(LineLexing.indentWidth("a", 0)).isZero(),
                () -> assertThat(LineLexing.indentWidth("   ", 0)).isEqualTo(3),
                () -> assertThat(LineLexing.indentWidth("  \n", 0)).isEqualTo(2),
                () -> assertThat(LineLexing.indentWidth("x\n  y", 2)).isEqualTo(2));
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> LineLexing.indentWidth("x\n  y", 3))
                        .withMessageContaining("lineStart 3"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> LineLexing.indentWidth("a\r\n b", 2))
                        .withMessageContaining("lineStart 2"));
    }

    @Test
    @DisplayName("matches backslash run and final-line marker rules")
    void measuresContinuationMarkers() {
        final BackslashContinuation odd = BackslashContinuation.builder()
                .backslashRun(BackslashContinuation.Run.ODD)
                .build();
        final BackslashContinuation any = BackslashContinuation.builder()
                .backslashRun(BackslashContinuation.Run.ANY)
                .build();
        assertAll(
                () -> assertThat(LineLexing.continuationLength("x\\\r\ny", 1, Continuation.backslash()))
                        .isEqualTo(3),
                () -> assertThat(LineLexing.continuationLength("x\\\r\n", 1, Continuation.backslash()))
                        .isEqualTo(1),
                () -> assertThat(LineLexing.continuationLength("x\\\r\ny", 0, Continuation.backslash())).isZero(),
                () -> assertThat(LineLexing.continuationLength("\\\\\n", 1, odd)).isZero(),
                () -> assertThat(LineLexing.continuationLength("\\\\\\\ny", 2, odd)).isEqualTo(2),
                () -> assertThat(LineLexing.continuationLength("\\\\\ny", 1, any)).isEqualTo(2),
                () -> assertThat(LineLexing.continuationLength("a\\ \nb", 1, Continuation.backslash())).isZero(),
                () -> assertThat(LineLexing.continuationLength("a\\", 1, Continuation.backslash())).isEqualTo(1),
                () -> assertThat(LineLexing.continuationLength("a\\\n", 1, Continuation.backslash())).isEqualTo(1),
                () -> assertThat(LineLexing.continuationLength("a\\\n\n", 1, Continuation.backslash())).isEqualTo(2));
    }

    @Test
    @DisplayName("applies trailing-whitespace and comment-line marker policies")
    void appliesMarkerPolicies() {
        final BackslashContinuation whitespace = BackslashContinuation.builder()
                .trailingWhitespace(BackslashContinuation.TrailingWhitespace.MARKER_WITH_WARNING)
                .build();
        final BackslashContinuation comments = BackslashContinuation.builder()
                .skipCommentLines(CommentSyntax.lineComments("#"))
                .markerOnCommentLines(false)
                .build();
        final String unicodeSeparator = "a\\" + Character.toString(0x2028) + "b";
        assertAll(
                () -> assertThat(LineLexing.continuationLength("a\\ \t\nb", 1, whitespace)).isEqualTo(4),
                () -> assertThat(LineLexing.continuationLength("a\\ x", 1, whitespace)).isZero(),
                () -> assertThat(LineLexing.continuationLength("a\\ ", 1, whitespace)).isEqualTo(2),
                () -> assertThat(LineLexing.continuationLength(unicodeSeparator, 1, whitespace)).isZero(),
                () -> assertThat(LineLexing.continuationLength("# c\\\nx", 3, comments)).isZero(),
                () -> assertThat(LineLexing.continuationLength("  # c\\\nx", 5, comments)).isZero(),
                () -> assertThat(LineLexing.continuationLength("a\\\nx", 1, comments)).isEqualTo(2));
    }

    @Test
    @DisplayName("consumes continuations and records the complete decision lookahead")
    void consumesContinuationWithLookahead() {
        final TokenBuffer lf = Tokenizer.tokenize(LexingTestSupport.unit("a\\\nb"),
                LexingTestSupport.VOCABULARY,
                LexingTestSupport.continuationLexer(Continuation.backslash()),
                LexOptions.defaults().withLookahead(true));
        final TokenBuffer crlf = Tokenizer.tokenize(LexingTestSupport.unit("a\\\r\nb"),
                LexingTestSupport.VOCABULARY,
                LexingTestSupport.continuationLexer(Continuation.backslash()),
                LexOptions.defaults().withLookahead(true));

        assertAll(
                () -> assertThat(LexingTestSupport.constants(lf)).containsExactly(
                        LexingTestSupport.TestKind.IDENT,
                        LexingTestSupport.TestKind.CONT,
                        LexingTestSupport.TestKind.IDENT,
                        LexingTestSupport.TestKind.EOF),
                () -> assertThat(lf.start(1)).isEqualTo(1),
                () -> assertThat(lf.end(1)).isEqualTo(3),
                () -> assertThat(lf.lookaheadEnd(1)).isEqualTo(4),
                () -> assertThat(LexingTestSupport.constants(crlf)).containsExactly(
                        LexingTestSupport.TestKind.IDENT,
                        LexingTestSupport.TestKind.CONT,
                        LexingTestSupport.TestKind.IDENT,
                        LexingTestSupport.TestKind.EOF),
                () -> assertThat(crlf.start(1)).isEqualTo(1),
                () -> assertThat(crlf.end(1)).isEqualTo(4),
                () -> assertThat(crlf.lookaheadEnd(1)).isEqualTo(5));
    }

    @Test
    @DisplayName("keeps a dangling terminator and records end-of-range lookahead")
    void handlesDanglingAndRangeBoundaries() {
        final TokenBuffer dangling = Tokenizer.tokenize(LexingTestSupport.unit("\\\n"),
                LexingTestSupport.VOCABULARY,
                LexingTestSupport.continuationLexer(Continuation.backslash()),
                LexOptions.defaults().withLookahead(true));
        final TokenBuffer loneCr = Tokenizer.tokenize(LexingTestSupport.unit("\\\rb"),
                LexingTestSupport.VOCABULARY,
                LexingTestSupport.continuationLexer(Continuation.backslash()),
                LexOptions.defaults().withLookahead(true));
        final TokenBuffer range = Tokenizer.tokenize(LexingTestSupport.unit("a\\\nb"),
                LexingTestSupport.VOCABULARY,
                LexingTestSupport.continuationLexer(Continuation.backslash()),
                LexOptions.defaults().withRange(0, 2).withLookahead(true));

        assertAll(
                () -> assertThat(dangling.start(0)).isZero(),
                () -> assertThat(dangling.end(0)).isEqualTo(1),
                () -> assertThat(dangling.lookaheadEnd(0)).isEqualTo(3),
                () -> assertThat(loneCr.end(0)).isEqualTo(2),
                () -> assertThat(loneCr.lookaheadEnd(0)).isEqualTo(3),
                () -> assertThat(range.start(1)).isEqualTo(1),
                () -> assertThat(range.end(1)).isEqualTo(2),
                () -> assertThat(range.lookaheadEnd(1)).isEqualTo(3));
    }

    @Test
    @DisplayName("uses whole-text parity and comment context before a lexing range")
    void usesLookBehindAcrossRangeStart() {
        final BackslashContinuation odd = BackslashContinuation.builder()
                .backslashRun(BackslashContinuation.Run.ODD)
                .build();
        final BackslashContinuation comments = BackslashContinuation.builder()
                .skipCommentLines(CommentSyntax.lineComments("#"))
                .markerOnCommentLines(false)
                .build();
        final TokenBuffer oddRun = Tokenizer.tokenize(LexingTestSupport.unit("\\\\\\\nx"),
                LexingTestSupport.VOCABULARY,
                LexingTestSupport.continuationLexer(odd),
                LexOptions.defaults().withRange(2, 5).withLookahead(true));
        final TokenBuffer evenRun = Tokenizer.tokenize(LexingTestSupport.unit("\\\\\n"),
                LexingTestSupport.VOCABULARY,
                LexingTestSupport.continuationLexer(odd),
                LexOptions.defaults().withRange(1, 3).withLookahead(true));
        final TokenBuffer commentLine = Tokenizer.tokenize(LexingTestSupport.unit("# x\\\nb"),
                LexingTestSupport.VOCABULARY,
                LexingTestSupport.continuationLexer(comments),
                LexOptions.defaults().withRange(3, 5).withLookahead(true));

        assertAll(
                () -> assertThat(oddRun.start(0)).isEqualTo(2),
                () -> assertThat(oddRun.end(0)).isEqualTo(4),
                () -> assertThat(LexingTestSupport.constants(oddRun).getFirst())
                        .isEqualTo(LexingTestSupport.TestKind.CONT),
                () -> assertThat(LexingTestSupport.constants(evenRun)).containsExactly(
                        LexingTestSupport.TestKind.OTHER,
                        LexingTestSupport.TestKind.NEWLINE,
                        LexingTestSupport.TestKind.EOF),
                () -> assertThat(LexingTestSupport.constants(commentLine)).containsExactly(
                        LexingTestSupport.TestKind.OTHER,
                        LexingTestSupport.TestKind.NEWLINE,
                        LexingTestSupport.TestKind.EOF));
    }

    @Test
    @DisplayName("records failed continuation scans without consuming text")
    void recordsFailedContinuationLookahead() {
        final BackslashContinuation whitespace = BackslashContinuation.builder()
                .trailingWhitespace(BackslashContinuation.TrailingWhitespace.MARKER_WITH_WARNING)
                .build();
        final TokenBuffer plain = Tokenizer.tokenize(LexingTestSupport.unit("\\ x"),
                LexingTestSupport.VOCABULARY,
                LexingTestSupport.continuationLexer(Continuation.backslash()),
                LexOptions.defaults().withLookahead(true));
        final TokenBuffer trailing = Tokenizer.tokenize(LexingTestSupport.unit("\\  x"),
                LexingTestSupport.VOCABULARY,
                LexingTestSupport.continuationLexer(whitespace),
                LexOptions.defaults().withLookahead(true));

        assertAll(
                () -> assertThat(plain.end(0)).isEqualTo(1),
                () -> assertThat(plain.lookaheadEnd(0)).isEqualTo(2),
                () -> assertThat(trailing.end(0)).isEqualTo(1),
                () -> assertThat(trailing.lookaheadEnd(0)).isEqualTo(4));
    }

    @Test
    @DisplayName("consumes CRLF, lone CR and LF as complete terminator tokens")
    void consumesTerminators() {
        final TokenBuffer crlf = tokenize("\r\nx");
        final TokenBuffer cr = tokenize("\rx");
        final TokenBuffer lf = tokenize("\n");

        assertAll(
                () -> assertThat(crlf.end(0)).isEqualTo(2),
                () -> assertThat(cr.end(0)).isEqualTo(1),
                () -> assertThat(cr.lookaheadEnd(0)).isEqualTo(2),
                () -> assertThat(lf.end(0)).isEqualTo(1));
    }

    @Test
    @DisplayName("rejects nulls and out-of-range offsets with public parameter names")
    void rejectsInvalidArguments() {
        assertAll(
                () -> assertThatThrownBy(() -> LineLexing.terminatorLength(null, 0))
                        .isInstanceOf(NullPointerException.class).hasMessage("text"),
                () -> assertThatThrownBy(() -> LineLexing.lineContentEnd(null, 0))
                        .isInstanceOf(NullPointerException.class).hasMessage("text"),
                () -> assertThatThrownBy(() -> LineLexing.atLineStart(null, 0))
                        .isInstanceOf(NullPointerException.class).hasMessage("text"),
                () -> assertThatThrownBy(() -> LineLexing.indentWidth(null, 0))
                        .isInstanceOf(NullPointerException.class).hasMessage("text"),
                () -> assertThatThrownBy(() -> LineLexing.continuationLength(null, 0, Continuation.backslash()))
                        .isInstanceOf(NullPointerException.class).hasMessage("text"),
                () -> assertThatThrownBy(() -> LineLexing.continuationLength("", 0, null))
                        .isInstanceOf(NullPointerException.class).hasMessage("strategy"),
                () -> assertThatThrownBy(() -> LineLexing.eatContinuation(null, Continuation.backslash()))
                        .isInstanceOf(NullPointerException.class).hasMessage("cx"),
                () -> assertThatThrownBy(() -> Tokenizer.tokenize(LexingTestSupport.unit("x"),
                        LexingTestSupport.VOCABULARY, Lexer.of(LexingTestSupport.KINDS, context -> {
                            LineLexing.eatContinuation(context, null);
                            return LexingTestSupport.TestKind.EOF;
                        }))).isInstanceOf(NullPointerException.class).hasMessage("strategy"),
                () -> assertThatThrownBy(() -> LineLexing.eatTerminator(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("cx"),
                () -> assertThatThrownBy(() -> LineLexing.terminatorLength("a", -1))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> LineLexing.terminatorLength("a", 2))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> LineLexing.lineContentEnd("a", -1))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> LineLexing.lineContentEnd("a", 2))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> LineLexing.atLineStart("a", -1))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> LineLexing.atLineStart("a", 2))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> LineLexing.indentWidth("a", -1))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> LineLexing.indentWidth("a", 2))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> LineLexing.continuationLength("a", -1, Continuation.backslash()))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> LineLexing.continuationLength("a", 2, Continuation.backslash()))
                        .isInstanceOf(IndexOutOfBoundsException.class));
    }

    /**
     * Tokenizes one physical text with lookahead recording enabled.
     *
     * @param text the physical text
     * @return the resulting token buffer
     */
    @NotNull
    private static TokenBuffer tokenize(@NotNull final String text) {
        return Tokenizer.tokenize(LexingTestSupport.unit(text), LexingTestSupport.VOCABULARY,
                LexingTestSupport.continuationLexer(Continuation.backslash()),
                LexOptions.defaults().withLookahead(true));
    }
}
