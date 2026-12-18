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

package de.splatgames.aether.nodes.format.cst;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded line-based edit calculation and its round-trip invariant.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TextDiffTest {

    /**
     * Source unit used by literal edit expectations.
     */
    @NotNull
    private static final SourceId UNIT = SourceId.of(7);

    @Test
    @DisplayName("identical, inserted and deleted complete inputs use the smallest literal edit shapes")
    void handlesEmptyAndIdenticalInputs() {
        assertAll(
                () -> assertThat(TextDiff.minimalEdits(UNIT, "", "")).isEmpty(),
                () -> assertThat(TextDiff.minimalEdits(UNIT, "", "a"))
                        .containsExactly(new TextEdit(Span.of(UNIT, 0, 0), "a")),
                () -> assertThat(TextDiff.minimalEdits(UNIT, "a", ""))
                        .containsExactly(new TextEdit(Span.of(UNIT, 0, 1), "")));
    }

    @Test
    @DisplayName("separated changed lines produce separate sorted edits")
    void producesSeparatedHunks() {
        final String oldText = "a\nb\nc\n";
        final String newText = "a\nB\nc\nd\n";
        final List<TextEdit> edits = TextDiff.minimalEdits(UNIT, oldText, newText);

        assertAll(
                () -> assertThat(edits).containsExactly(
                        new TextEdit(Span.of(UNIT, 2, 4), "B\n"),
                        new TextEdit(Span.of(UNIT, 6, 6), "d\n")),
                () -> assertThat(apply(oldText, edits)).isEqualTo(newText),
                () -> assertSortedAndNonOverlapping(edits));
    }

    @Test
    @DisplayName("adjacent changed lines coalesce into one edit through the final unterminated line")
    void coalescesAdjacentChangesAndHandlesUnterminatedLastLine() {
        final String oldText = "keep\na\nb";
        final String newText = "keep\nA\nB";
        final List<TextEdit> edits = TextDiff.minimalEdits(UNIT, oldText, newText);

        assertThat(edits).containsExactly(new TextEdit(Span.of(UNIT, 5, 8), "A\nB"));
        assertThat(apply(oldText, edits)).isEqualTo(newText);
    }

    @Test
    @DisplayName("terminators remain part of lines and CRLF is never split")
    void keepsTerminatorsInsideEditBoundaries() {
        final List<TextEdit> crlf = TextDiff.minimalEdits(UNIT, "a\r\nb", "a\nb");
        final List<TextEdit> cr = TextDiff.minimalEdits(UNIT, "a\rb\r", "a\rB\r");

        assertAll(
                () -> assertThat(crlf).containsExactly(new TextEdit(Span.of(UNIT, 0, 3), "a\n")),
                () -> assertThat(cr).containsExactly(new TextEdit(Span.of(UNIT, 2, 4), "B\r")),
                () -> assertThat(apply("a\r\nb", crlf)).isEqualTo("a\nb"),
                () -> assertThat(apply("a\rb\r", cr)).isEqualTo("a\rB\r"));
    }

    @Test
    @DisplayName("the documented tie break deletes the first line and inserts it at the end")
    void usesDeterministicTieBreaking() {
        final List<TextEdit> edits = TextDiff.minimalEdits(UNIT, "a\nb\n", "b\na\n");

        assertThat(edits).containsExactly(
                new TextEdit(Span.of(UNIT, 0, 2), ""),
                new TextEdit(Span.of(UNIT, 4, 4), "a\n"));
    }

    @Test
    @DisplayName("line boundaries preserve surrogate pairs and do not treat U+2028 as a terminator")
    void preservesUnicodeInsideLines() {
        final String oldText = "x😀 a\nkeep\n";
        final String newText = "x😀 b\nkeep\n";
        final List<TextEdit> edits = TextDiff.minimalEdits(UNIT, oldText, newText);

        assertAll(
                () -> assertThat(edits).containsExactly(
                        new TextEdit(Span.of(UNIT, 0, 6), "x😀 b\n")),
                () -> assertThat(apply(oldText, edits)).isEqualTo(newText));
    }

    @Test
    @DisplayName("one thousand separated deletions retain Myers hunks at the inclusive limit")
    void retainsHunksAtOperationLimit() {
        final TextPair texts = alternatingDeletionTexts(TextDiff.MAX_EDIT_OPERATIONS);
        final List<TextEdit> edits = TextDiff.minimalEdits(UNIT, texts.oldText, texts.newText);

        assertAll(
                () -> assertThat(edits).hasSize(1_000),
                () -> assertThat(apply(texts.oldText, edits)).isEqualTo(texts.newText),
                () -> assertSortedAndNonOverlapping(edits));
    }

    @Test
    @DisplayName("one thousand and one separated deletions use one unmatched-middle replacement")
    void fallsBackAboveOperationLimit() {
        final TextPair texts = alternatingDeletionTexts(TextDiff.MAX_EDIT_OPERATIONS + 1);
        final List<TextEdit> edits = TextDiff.minimalEdits(UNIT, texts.oldText, texts.newText);

        assertAll(
                () -> assertThat(edits).hasSize(1),
                () -> assertThat(apply(texts.oldText, edits)).isEqualTo(texts.newText));
    }

    @Test
    @DisplayName("ten thousand wholly changed lines use the bounded fallback")
    void boundsLargeChangedInput() {
        final String oldText = "old\n".repeat(10_000);
        final String newText = "new\n".repeat(10_000);
        final List<TextEdit> edits = TextDiff.minimalEdits(UNIT, oldText, newText);

        assertThat(edits).containsExactly(new TextEdit(Span.of(UNIT, 0, 40_000), newText));
    }

    @Test
    @DisplayName("the returned list is unmodifiable")
    void returnsUnmodifiableList() {
        final List<TextEdit> edits = TextDiff.minimalEdits(UNIT, "a", "b");

        assertThatThrownBy(() -> edits.add(new TextEdit(Span.of(UNIT, 0, 0), "x")))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("the cancellation overload checks before work and during the Myers search")
    void observesCancellation() {
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation duringMyers = () -> polls.incrementAndGet() >= 41;

        assertAll(
                () -> assertThatThrownBy(() -> TextDiff.minimalEdits(UNIT, "a", "b", () -> true))
                        .isInstanceOf(CancelledException.class),
                () -> assertThatThrownBy(() -> TextDiff.minimalEdits(
                        UNIT, "a\n".repeat(20_000), "b\n".repeat(20_000), duringMyers))
                        .isInstanceOf(CancelledException.class),
                () -> assertThat(polls).hasValue(41));
    }

    @Test
    @DisplayName("the short overload is equivalent to explicit no cancellation")
    void shortOverloadUsesNoCancellation() {
        assertThat(TextDiff.minimalEdits(UNIT, "a\nb\n", "a\nB\n"))
                .isEqualTo(TextDiff.minimalEdits(UNIT, "a\nb\n", "a\nB\n", Cancellation.NONE));
    }

    @Test
    @DisplayName("every reference argument is required")
    void rejectsNullArguments() {
        assertAll(
                () -> assertThatThrownBy(() -> TextDiff.minimalEdits(null, "", ""))
                        .isInstanceOf(NullPointerException.class).hasMessage("unit"),
                () -> assertThatThrownBy(() -> TextDiff.minimalEdits(UNIT, null, ""))
                        .isInstanceOf(NullPointerException.class).hasMessage("oldText"),
                () -> assertThatThrownBy(() -> TextDiff.minimalEdits(UNIT, "", null))
                        .isInstanceOf(NullPointerException.class).hasMessage("newText"),
                () -> assertThatThrownBy(() -> TextDiff.minimalEdits(UNIT, "", "", null))
                        .isInstanceOf(NullPointerException.class).hasMessage("cancellation"));
    }

    /**
     * Applies source-coordinate edits from the end so earlier offsets remain valid.
     *
     * @param oldText original text
     * @param edits sorted non-overlapping edits
     * @return complete edited text
     */
    @NotNull
    static String apply(@NotNull final String oldText, @NotNull final List<TextEdit> edits) {
        final StringBuilder result = new StringBuilder(oldText);
        for (int index = edits.size() - 1; index >= 0; index--) {
            final TextEdit edit = edits.get(index);
            result.replace(edit.span().start(), edit.span().end(), edit.replacement());
        }
        return result.toString();
    }

    /**
     * Asserts ascending, non-overlapping source spans.
     *
     * @param edits edits to inspect
     */
    static void assertSortedAndNonOverlapping(@NotNull final List<TextEdit> edits) {
        int previousEnd = 0;
        for (final TextEdit edit : edits) {
            assertThat(edit.span().start()).isGreaterThanOrEqualTo(previousEnd);
            previousEnd = edit.span().end();
        }
    }

    /**
     * Builds distinct alternating removed and retained lines.
     *
     * @param deletions number of removed lines
     * @return original and filtered texts
     */
    @NotNull
    private static TextPair alternatingDeletionTexts(final int deletions) {
        final StringBuilder oldText = new StringBuilder();
        final StringBuilder newText = new StringBuilder();
        for (int index = 0; index < deletions; index++) {
            oldText.append("drop-").append(index).append('\n');
            oldText.append("keep-").append(index).append('\n');
            newText.append("keep-").append(index).append('\n');
        }
        return new TextPair(oldText.toString(), newText.toString());
    }

    /**
     * Stores one generated old/new text pair for operation-limit tests.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TextPair {

        /**
         * Original alternating text.
         */
        @NotNull
        private final String oldText;

        /**
         * Filtered retained-line text.
         */
        @NotNull
        private final String newText;

        /**
         * Captures generated texts.
         *
         * @param oldText original text
         * @param newText filtered text
         */
        TextPair(@NotNull final String oldText, @NotNull final String newText) {
            this.oldText = oldText;
            this.newText = newText;
        }
    }
}
