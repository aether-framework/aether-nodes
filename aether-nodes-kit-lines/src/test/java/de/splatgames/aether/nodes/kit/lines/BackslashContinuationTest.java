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
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies terminal-backslash recognition, comment skipping and builder snapshots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BackslashContinuationTest {

    @Test
    @DisplayName("ANY recognizes the final backslash of every non-empty terminal run")
    void recognizesAnyRun() {
        final BackslashContinuation strategy = BackslashContinuation.builder()
                .backslashRun(BackslashContinuation.Run.ANY)
                .build();

        assertAll(
                () -> assertThat(strategy.markerStart(line("\\", 0))).isZero(),
                () -> assertThat(strategy.markerStart(line(" \\", 0))).isEqualTo(1),
                () -> assertThat(strategy.markerStart(line("\\\\", 0))).isEqualTo(1),
                () -> assertThat(strategy.markerStart(line("\\\\\\", 0))).isEqualTo(2),
                () -> assertThat(strategy.markerStart(line("\\\\\\\\", 0))).isEqualTo(3));
    }

    @Test
    @DisplayName("ODD recognizes only odd-length terminal backslash runs")
    void recognizesOddRuns() {
        final BackslashContinuation strategy = BackslashContinuation.builder()
                .backslashRun(BackslashContinuation.Run.ODD)
                .build();

        assertAll(
                () -> assertThat(strategy.markerStart(line("\\", 0))).isZero(),
                () -> assertThat(strategy.markerStart(line("\\\\", 0))).isEqualTo(Continuation.NO_MARKER),
                () -> assertThat(strategy.markerStart(line("\\\\\\", 0))).isEqualTo(2),
                () -> assertThat(strategy.markerStart(line("\\\\\\\\", 0)))
                        .isEqualTo(Continuation.NO_MARKER));
    }

    @Test
    @DisplayName("trailing spaces and tabs are either ordinary content or a warned marker extent")
    void appliesTrailingWhitespacePolicy() {
        final BackslashContinuation ordinary = BackslashContinuation.builder().build();
        final BackslashContinuation warning = BackslashContinuation.builder()
                .trailingWhitespace(BackslashContinuation.TrailingWhitespace.MARKER_WITH_WARNING)
                .build();

        assertAll(
                () -> assertThat(ordinary.markerStart(line("\\ ", 0))).isEqualTo(Continuation.NO_MARKER),
                () -> assertThat(ordinary.markerStart(line("\\\t", 0))).isEqualTo(Continuation.NO_MARKER),
                () -> assertThat(ordinary.markerStart(line("\\ \t", 0))).isEqualTo(Continuation.NO_MARKER),
                () -> assertThat(warning.markerStart(line("\\ ", 0))).isZero(),
                () -> assertThat(warning.markerStart(line("\\\t", 0))).isZero(),
                () -> assertThat(warning.markerStart(line("\\ \t", 0))).isZero(),
                () -> assertThat(warning.markerStart(line(" \t", 0))).isEqualTo(Continuation.NO_MARKER),
                () -> assertThat(warning.markerProblem(line("\\ ", 0)))
                        .isSameAs(LineProblemKind.WHITESPACE_AFTER_MARKER),
                () -> assertThat(warning.markerProblem(line("\\", 0))).isNull(),
                () -> assertThat(ordinary.markerProblem(line("\\ ", 0))).isNull());
    }

    @Test
    @DisplayName("disabling markers on comment lines rejects comment heads and marker recognition")
    void suppressesMarkersOnComments() {
        final BackslashContinuation strategy = BackslashContinuation.builder()
                .skipCommentLines(CommentSyntax.lineComments("#"))
                .markerOnCommentLines(false)
                .build();
        final ReaderLine comment = line("  # x\\", 0);
        final ReaderLine content = line("x\\", 0);

        assertAll(
                () -> assertThat(strategy.canStart(comment)).isFalse(),
                () -> assertThat(strategy.markerStart(comment)).isEqualTo(Continuation.NO_MARKER),
                () -> assertThat(strategy.canStart(content)).isTrue(),
                () -> assertThat(strategy.markerStart(content)).isEqualTo(1));
    }

    @Test
    @DisplayName("follow ends without a marker skips configured comments and joins other lines including blanks")
    void followsPendingMarker() {
        final BackslashContinuation strategy = BackslashContinuation.builder()
                .skipCommentLines(CommentSyntax.lineComments("#"))
                .build();
        final FakeState pending = FakeState.of(0, true);
        final FakeState notPending = FakeState.of(0, false);

        assertAll(
                () -> assertThat(strategy.follow(notPending, line("x", 0)))
                        .isSameAs(Continuation.Verdict.END),
                () -> assertThat(strategy.follow(pending, line("# comment", 0)))
                        .isSameAs(Continuation.Verdict.SKIP),
                () -> assertThat(strategy.follow(pending, line("x", 0)))
                        .isSameAs(Continuation.Verdict.JOIN),
                () -> assertThat(strategy.follow(pending, line("\n", 0)))
                        .isSameAs(Continuation.Verdict.JOIN));
    }

    @Test
    @DisplayName("joined piece starts either retain or strip leading spaces and tabs")
    void selectsPieceStart() {
        final ReaderLine line = line(" \tx", 0);
        final FakeState state = FakeState.of(0, true);
        final BackslashContinuation retained = BackslashContinuation.builder().build();
        final BackslashContinuation stripped = BackslashContinuation.builder()
                .stripLeadingWhitespace(true)
                .build();

        assertAll(
                () -> assertThat(retained.pieceStart(state, line)).isZero(),
                () -> assertThat(stripped.pieceStart(state, line)).isEqualTo(2));
    }

    @Test
    @DisplayName("builder defaults and configured getters expose every immutable setting")
    void exposesBuilderSettings() {
        final BackslashContinuation defaults = BackslashContinuation.builder().build();
        final CommentSyntax comments = CommentSyntax.lineComments("#");
        final BackslashContinuation configured = BackslashContinuation.builder()
                .joiner(" ")
                .backslashRun(BackslashContinuation.Run.ODD)
                .trailingWhitespace(BackslashContinuation.TrailingWhitespace.MARKER_WITH_WARNING)
                .skipCommentLines(comments)
                .markerOnCommentLines(false)
                .stripLeadingWhitespace(true)
                .build();

        assertAll(
                () -> assertThat(defaults.joiner()).isEmpty(),
                () -> assertThat(defaults.backslashRun()).isSameAs(BackslashContinuation.Run.ANY),
                () -> assertThat(defaults.trailingWhitespace())
                        .isSameAs(BackslashContinuation.TrailingWhitespace.NOT_A_MARKER),
                () -> assertThat(defaults.skippedComments()).isNull(),
                () -> assertThat(defaults.markerOnCommentLines()).isTrue(),
                () -> assertThat(defaults.stripsLeadingWhitespace()).isFalse(),
                () -> assertThat(configured.joiner()).isEqualTo(" "),
                () -> assertThat(configured.backslashRun()).isSameAs(BackslashContinuation.Run.ODD),
                () -> assertThat(configured.trailingWhitespace())
                        .isSameAs(BackslashContinuation.TrailingWhitespace.MARKER_WITH_WARNING),
                () -> assertThat(configured.skippedComments()).isSameAs(comments),
                () -> assertThat(configured.markerOnCommentLines()).isFalse(),
                () -> assertThat(configured.stripsLeadingWhitespace()).isTrue());
    }

    @Test
    @DisplayName("marker suppression on comments requires comment syntax")
    void requiresCommentsForMarkerSuppression() {
        assertThatIllegalStateException()
                .isThrownBy(() -> BackslashContinuation.builder().markerOnCommentLines(false).build())
                .withMessageContaining("skipCommentLines");
    }

    @Test
    @DisplayName("a reusable builder creates independent snapshots")
    void reusesBuilderForIndependentSnapshots() {
        final BackslashContinuation.Builder builder = BackslashContinuation.builder().joiner("a");
        final BackslashContinuation first = builder.build();
        final BackslashContinuation second = builder.joiner("b").stripLeadingWhitespace(true).build();

        assertAll(
                () -> assertThat(first.joiner()).isEqualTo("a"),
                () -> assertThat(first.stripsLeadingWhitespace()).isFalse(),
                () -> assertThat(second.joiner()).isEqualTo("b"),
                () -> assertThat(second.stripsLeadingWhitespace()).isTrue());
    }

    @Test
    @DisplayName("toBuilder copies every setting and remains independent")
    void copiesSettingsToBuilder() {
        final CommentSyntax comments = CommentSyntax.lineComments("#");
        final BackslashContinuation original = BackslashContinuation.builder()
                .joiner(" ")
                .backslashRun(BackslashContinuation.Run.ODD)
                .trailingWhitespace(BackslashContinuation.TrailingWhitespace.MARKER_WITH_WARNING)
                .skipCommentLines(comments)
                .markerOnCommentLines(false)
                .stripLeadingWhitespace(true)
                .build();
        final BackslashContinuation copy = original.toBuilder().build();
        final BackslashContinuation changed = original.toBuilder().joiner("|").build();

        assertAll(
                () -> assertThat(copy.joiner()).isEqualTo(original.joiner()),
                () -> assertThat(copy.backslashRun()).isSameAs(original.backslashRun()),
                () -> assertThat(copy.trailingWhitespace()).isSameAs(original.trailingWhitespace()),
                () -> assertThat(copy.skippedComments()).isSameAs(original.skippedComments()),
                () -> assertThat(copy.markerOnCommentLines()).isEqualTo(original.markerOnCommentLines()),
                () -> assertThat(copy.stripsLeadingWhitespace()).isEqualTo(original.stripsLeadingWhitespace()),
                () -> assertThat(changed.joiner()).isEqualTo("|"),
                () -> assertThat(original.joiner()).isEqualTo(" "));
    }

    @Test
    @DisplayName("the configuration summary is deterministic and escapes the joiner")
    void summarizesConfiguration() {
        final BackslashContinuation strategy = BackslashContinuation.builder().build();

        assertThat(strategy.toString()).isEqualTo(
                "BackslashContinuation[joiner=\"\", run=ANY, trailingWhitespace=NOT_A_MARKER, "
                        + "skipComments=none, markerOnCommentLines=true, stripLeadingWhitespace=false]");
    }

    @Test
    @DisplayName("line-map boundaries keep CR LF and CRLF outside marker scanning")
    void scansContentBeforeMixedTerminators() {
        final String text = "a\\\rb\\\r\nc\\\nd";
        final BackslashContinuation strategy = Continuation.backslash();

        assertAll(
                () -> assertThat(strategy.markerStart(line(text, 0))).isEqualTo(1),
                () -> assertThat(strategy.markerStart(line(text, 1))).isEqualTo(4),
                () -> assertThat(strategy.markerStart(line(text, 2))).isEqualTo(8),
                () -> assertThat(strategy.markerStart(line(text, 3))).isEqualTo(Continuation.NO_MARKER));
    }

    @Test
    @DisplayName("builder and callback reference parameters reject null")
    void rejectsNullReferences() {
        final BackslashContinuation strategy = BackslashContinuation.builder().build();
        final ReaderLine line = line("a", 0);
        final FakeState state = FakeState.of(0, false);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> BackslashContinuation.builder().joiner(null)).withMessage("value"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> BackslashContinuation.builder().backslashRun(null)).withMessage("value"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> BackslashContinuation.builder().trailingWhitespace(null))
                        .withMessage("value"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> BackslashContinuation.builder().skipCommentLines(null))
                        .withMessage("value"),
                () -> assertThatNullPointerException().isThrownBy(() -> strategy.canStart(null)).withMessage("head"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> strategy.markerStart(null)).withMessage("line"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> strategy.markerProblem(null)).withMessage("line"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> strategy.follow(null, line)).withMessage("state"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> strategy.follow(state, null)).withMessage("next"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> strategy.pieceStart(null, line)).withMessage("state"));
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
