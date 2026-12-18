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

package de.splatgames.aether.nodes.kit.lines;

import de.splatgames.aether.nodes.kit.lines.shape.CommentSyntax;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies indentation eligibility, following, piece stripping and builder snapshots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IndentationContinuationTest {

    @Test
    @DisplayName("a head must be non-blank non-comment and accepted by the optional predicate")
    void selectsEligibleHeads() {
        final CommentSyntax comments = CommentSyntax.lineComments("#");
        final LinePredicate equals = (@NotNull final String text, final int start, final int end) -> {
            final int found = text.indexOf('=', start);
            return found >= 0 && found < end;
        };
        final IndentationContinuation plain = IndentationContinuation.builder().build();
        final IndentationContinuation skipped = IndentationContinuation.builder()
                .commentLines(comments, IndentationContinuation.CommentLines.SKIP)
                .build();
        final IndentationContinuation content = IndentationContinuation.builder()
                .commentLines(comments, IndentationContinuation.CommentLines.CONTENT)
                .build();
        final IndentationContinuation filtered = IndentationContinuation.builder().headPredicate(equals).build();

        assertAll(
                () -> assertThat(plain.canStart(line("key", 0))).isTrue(),
                () -> assertThat(plain.canStart(line("   ", 0))).isFalse(),
                () -> assertThat(skipped.canStart(line("  # comment", 0))).isFalse(),
                () -> assertThat(content.canStart(line("  # comment", 0))).isFalse(),
                () -> assertThat(filtered.canStart(line("key = value", 0))).isTrue(),
                () -> assertThat(filtered.canStart(line("key value", 0))).isFalse());
    }

    @Test
    @DisplayName("blank lines either end or remain tentative")
    void appliesBlankLinePolicy() {
        final IndentationContinuation ending = IndentationContinuation.builder().build();
        final IndentationContinuation continuing = IndentationContinuation.builder()
                .blankLines(IndentationContinuation.BlankLines.CONTINUE_IF_FOLLOWED)
                .build();
        final FakeState state = FakeState.of(0, false);
        final ReaderLine blank = line(" \t", 0);

        assertAll(
                () -> assertThat(ending.follow(state, blank)).isSameAs(Continuation.Verdict.END),
                () -> assertThat(continuing.follow(state, blank))
                        .isSameAs(Continuation.Verdict.JOIN_TENTATIVELY));
    }

    @Test
    @DisplayName("SKIP comments ignore indentation while CONTENT comments use ordinary indentation")
    void appliesCommentPolicy() {
        final CommentSyntax comments = CommentSyntax.lineComments("#");
        final IndentationContinuation skipped = IndentationContinuation.builder()
                .commentLines(comments, IndentationContinuation.CommentLines.SKIP)
                .build();
        final IndentationContinuation content = IndentationContinuation.builder()
                .commentLines(comments, IndentationContinuation.CommentLines.CONTENT)
                .build();
        final FakeState headAtOne = FakeState.of(1, false);

        assertAll(
                () -> assertThat(skipped.follow(headAtOne, line("# shallow", 0)))
                        .isSameAs(Continuation.Verdict.SKIP),
                () -> assertThat(skipped.follow(headAtOne, line("   # deep", 0)))
                        .isSameAs(Continuation.Verdict.SKIP),
                () -> assertThat(content.follow(headAtOne, line("# shallow", 0)))
                        .isSameAs(Continuation.Verdict.END),
                () -> assertThat(content.follow(headAtOne, line("  # deep", 0)))
                        .isSameAs(Continuation.Verdict.JOIN));
    }

    @Test
    @DisplayName("ordinary content joins only when its indentation exceeds the head width")
    void comparesIndentationWithHead() {
        final IndentationContinuation strategy = IndentationContinuation.builder().build();
        final FakeState headAtTwo = FakeState.of(2, false);

        assertAll(
                () -> assertThat(strategy.follow(headAtTwo, line("   deeper", 0)))
                        .isSameAs(Continuation.Verdict.JOIN),
                () -> assertThat(strategy.follow(headAtTwo, line("  equal", 0)))
                        .isSameAs(Continuation.Verdict.END),
                () -> assertThat(strategy.follow(headAtTwo, line(" shallower", 0)))
                        .isSameAs(Continuation.Verdict.END),
                () -> assertThat(strategy.follow(FakeState.of(0, false), line("\tb", 0)))
                        .isSameAs(Continuation.Verdict.JOIN),
                () -> assertThat(strategy.follow(FakeState.of(1, false), line("\tb", 0)))
                        .isSameAs(Continuation.Verdict.END));
    }

    @Test
    @DisplayName("piece stripping removes leading and trailing spaces and tabs including blank content")
    void stripsJoinedPieces() {
        final IndentationContinuation stripped = IndentationContinuation.builder().build();
        final IndentationContinuation retained = IndentationContinuation.builder().stripPieces(false).build();
        final FakeState state = FakeState.of(0, false);
        final ReaderLine content = line(" \tvalue \t", 0);
        final ReaderLine blank = line(" \t", 0);

        assertAll(
                () -> assertThat(stripped.pieceStart(state, content)).isEqualTo(2),
                () -> assertThat(stripped.pieceEnd(state, content)).isEqualTo(7),
                () -> assertThat(stripped.pieceStart(state, blank)).isEqualTo(2),
                () -> assertThat(stripped.pieceEnd(state, blank)).isEqualTo(2),
                () -> assertThat(retained.pieceStart(state, content)).isZero(),
                () -> assertThat(retained.pieceEnd(state, content)).isEqualTo(9));
    }

    @Test
    @DisplayName("indentation continuation never reports an explicit marker")
    void hasNoMarker() {
        assertThat(Continuation.indentation().markerStart(line("value", 0)))
                .isEqualTo(Continuation.NO_MARKER);
    }

    @Test
    @DisplayName("builder defaults and configured getters expose every immutable setting")
    void exposesBuilderSettings() {
        final IndentationContinuation defaults = IndentationContinuation.builder().build();
        final CommentSyntax comments = CommentSyntax.lineComments("#");
        final LinePredicate predicate = (@NotNull final String text, final int start, final int end) -> start < end;
        final IndentationContinuation configured = IndentationContinuation.builder()
                .joiner(" ")
                .blankLines(IndentationContinuation.BlankLines.CONTINUE_IF_FOLLOWED)
                .commentLines(comments, IndentationContinuation.CommentLines.CONTENT)
                .headPredicate(predicate)
                .stripPieces(false)
                .build();

        assertAll(
                () -> assertThat(defaults.joiner()).isEqualTo("\n"),
                () -> assertThat(defaults.blankLines()).isSameAs(IndentationContinuation.BlankLines.END),
                () -> assertThat(defaults.comments()).isNull(),
                () -> assertThat(defaults.commentLines()).isNull(),
                () -> assertThat(defaults.headPredicate()).isNull(),
                () -> assertThat(defaults.stripsPieces()).isTrue(),
                () -> assertThat(configured.joiner()).isEqualTo(" "),
                () -> assertThat(configured.blankLines())
                        .isSameAs(IndentationContinuation.BlankLines.CONTINUE_IF_FOLLOWED),
                () -> assertThat(configured.comments()).isSameAs(comments),
                () -> assertThat(configured.commentLines()).isSameAs(IndentationContinuation.CommentLines.CONTENT),
                () -> assertThat(configured.headPredicate()).isSameAs(predicate),
                () -> assertThat(configured.stripsPieces()).isFalse());
    }

    @Test
    @DisplayName("a reusable builder creates independent snapshots and toBuilder copies settings")
    void snapshotsReusableBuilders() {
        final IndentationContinuation.Builder builder = IndentationContinuation.builder().joiner("a");
        final IndentationContinuation first = builder.build();
        final IndentationContinuation second = builder.joiner("b").stripPieces(false).build();
        final IndentationContinuation copied = second.toBuilder().build();
        final IndentationContinuation changed = second.toBuilder().joiner("c").build();

        assertAll(
                () -> assertThat(first.joiner()).isEqualTo("a"),
                () -> assertThat(first.stripsPieces()).isTrue(),
                () -> assertThat(second.joiner()).isEqualTo("b"),
                () -> assertThat(second.stripsPieces()).isFalse(),
                () -> assertThat(copied.joiner()).isEqualTo(second.joiner()),
                () -> assertThat(copied.stripsPieces()).isEqualTo(second.stripsPieces()),
                () -> assertThat(changed.joiner()).isEqualTo("c"),
                () -> assertThat(second.joiner()).isEqualTo("b"));
    }

    @Test
    @DisplayName("summary text reports predicate presence without rendering its runtime class")
    void summarizesConfiguration() {
        final LinePredicate predicate = (@NotNull final String text, final int start, final int end) -> true;
        final IndentationContinuation strategy = IndentationContinuation.builder()
                .headPredicate(predicate)
                .build();

        assertThat(strategy.toString()).isEqualTo(
                "IndentationContinuation[joiner=\"\\n\", blankLines=END, comments=none, "
                        + "stripPieces=true, headPredicate=set]");
    }

    @Test
    @DisplayName("builder and callback reference parameters reject null")
    void rejectsNullReferences() {
        final IndentationContinuation strategy = IndentationContinuation.builder().build();
        final ReaderLine line = line("a", 0);
        final FakeState state = FakeState.of(0, false);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> IndentationContinuation.builder().joiner(null)).withMessage("value"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> IndentationContinuation.builder().blankLines(null)).withMessage("value"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> IndentationContinuation.builder().commentLines(
                                null, IndentationContinuation.CommentLines.SKIP))
                        .withMessage("syntax"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> IndentationContinuation.builder().commentLines(
                                CommentSyntax.lineComments("#"), null))
                        .withMessage("policy"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> IndentationContinuation.builder().headPredicate(null))
                        .withMessage("predicate"),
                () -> assertThatNullPointerException().isThrownBy(() -> strategy.canStart(null)).withMessage("head"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> strategy.markerStart(null)).withMessage("line"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> strategy.follow(null, line)).withMessage("state"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> strategy.follow(state, null)).withMessage("next"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> strategy.pieceStart(null, line)).withMessage("state"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> strategy.pieceEnd(state, null)).withMessage("next"));
    }

    /**
     * Creates one positioned flyweight over the requested line of real line-map text.
     */
    @NotNull
    private static ReaderLine line(@NotNull final String text, final int number) {
        final LineMap lines = SourceText.of("test", text).lines();
        final int count = lines.lineStart(lines.lineCount() - 1) == text.length()
                ? lines.lineCount() - 1
                : lines.lineCount();
        final ReaderLine line = ReaderLine.create(text, lines, count);
        line.moveTo(number);
        return line;
    }
}
