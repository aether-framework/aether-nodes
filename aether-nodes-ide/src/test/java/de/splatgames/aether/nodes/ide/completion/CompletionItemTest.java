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

package de.splatgames.aether.nodes.ide.completion;

import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.navigation.Markup;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies the parts of one completion proposal.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class CompletionItemTest {

    @Test
    @DisplayName("a new item inserts and filters by its label")
    void defaultsToLabel() {
        final CompletionItem item = CompletionItem.of("port", CompletionKind.PROPERTY);

        assertThat(item.label()).isEqualTo("port");
        assertThat(item.kind()).isSameAs(CompletionKind.PROPERTY);
        assertThat(item.insertText()).isEqualTo("port");
        assertThat(item.filterText()).isEqualTo("port");
        assertThat(item.detail()).isNull();
        assertThat(item.documentation()).isNull();
        assertThat(item.edit()).isNull();
        assertThat(item.data()).isNull();
        assertThat(item.deprecated()).isFalse();
        assertThat(item.preselected()).isFalse();
        assertThat(item.additionalEdits()).isEmpty();
        assertThat(item.lazyEdits()).isFalse();
        assertThat(item.caret()).isNull();
    }

    @Test
    @DisplayName("the caret stays at its place until the text changes, and the end of the text is the default")
    void placesCaret() {
        final CompletionItem item = CompletionItem.of("max", CompletionKind.FUNCTION)
                .withInsertText("max()").withCaret(4);
        final CompletionItem changed = item.withDetail("d").withDocumentation(Markup.plaintext("d"))
                .withFilterText("f").withDeprecated(true).withPreselected(true).withData("k")
                .withAdditionalEdits(List.of()).withLazyEdits(true);

        assertThat(item.caret()).isEqualTo(4);
        assertThat(changed.caret()).isEqualTo(4);
        assertThat(item.withCaret(0).caret()).isZero();
        assertThat(item.withCaret(5).caret()).isNull();
        assertThat(item.withCaret(5)).isEqualTo(CompletionItem.of("max", CompletionKind.FUNCTION)
                .withInsertText("max()"));
        assertThat(item.withInsertText("max()").caret()).isNull();
        assertThat(item.withEdit(new TextReplacement(TextRange.of(0, 1), "max()")).caret()).isNull();
    }

    @Test
    @DisplayName("a caret outside the text or inside a character or a line break is rejected")
    void validatesCaret() {
        final CompletionItem item = CompletionItem.of("a", CompletionKind.TEXT).withInsertText("\uD83D\uDE00\r\n");

        assertThatIllegalArgumentException().isThrownBy(() -> item.withCaret(-1))
                .withMessage("caret -1 lies outside the insert text of length 4");
        assertThatIllegalArgumentException().isThrownBy(() -> item.withCaret(5))
                .withMessage("caret 5 lies outside the insert text of length 4");
        assertThatIllegalArgumentException().isThrownBy(() -> item.withCaret(1))
                .withMessage("caret 1 splits a surrogate pair or a line break");
        assertThatIllegalArgumentException().isThrownBy(() -> item.withCaret(3))
                .withMessage("caret 3 splits a surrogate pair or a line break");
        assertThat(item.withCaret(2).caret()).isEqualTo(2);
        assertThat(item.withInsertText("").withCaret(0).caret()).isNull();
    }

    @Test
    @DisplayName("additional edits are copied and sorted by place, and survive every later change of the item")
    void sortsAdditionalEdits() {
        final TextReplacement first = new TextReplacement(TextRange.of(0, 0), "use a\n");
        final TextReplacement second = new TextReplacement(TextRange.of(5, 7), "");
        final TextReplacement third = new TextReplacement(TextRange.of(7, 9), "x");
        final List<TextReplacement> edits = new ArrayList<>(List.of(third, first, second));
        final CompletionItem item = CompletionItem.of("port", CompletionKind.PROPERTY)
                .withAdditionalEdits(edits).withLazyEdits(true);
        edits.clear();
        final CompletionItem changed = item.withDetail("d").withDocumentation(Markup.plaintext("d"))
                .withInsertText("i").withEdit(new TextReplacement(TextRange.of(10, 11), "e")).withFilterText("f")
                .withDeprecated(true).withPreselected(true).withData("k");

        assertThat(item.additionalEdits()).containsExactly(first, second, third).isUnmodifiable();
        assertThat(changed.additionalEdits()).containsExactly(first, second, third);
        assertThat(changed.lazyEdits()).isTrue();
        assertThat(changed.withAdditionalEdits(List.of()).lazyEdits()).isTrue();
        assertThat(changed.withAdditionalEdits(List.of()).additionalEdits()).isEmpty();
        assertThat(changed.withLazyEdits(false).additionalEdits()).hasSize(3);
    }

    @ParameterizedTest
    @CsvSource({
            "0, 4, 3, 5",
            "0, 9, 3, 5",
            "3, 5, 3, 5",
            "3, 3, 3, 3",
            "3, 5, 4, 4"})
    @DisplayName("additional edits that conflict are rejected in either order")
    void rejectsCollidingEdits(final int start, final int end, final int otherStart, final int otherEnd) {
        final CompletionItem item = CompletionItem.of("a", CompletionKind.TEXT);
        final TextReplacement left = new TextReplacement(TextRange.of(start, end), "l");
        final TextReplacement right = new TextReplacement(TextRange.of(otherStart, otherEnd), "r");
        final String message = "additional edits [" + start + ", " + end + ") and [" + otherStart + ", " + otherEnd
                + ") collide";

        assertThatIllegalArgumentException().isThrownBy(() -> item.withAdditionalEdits(List.of(left, right)))
                .withMessage(message);
        assertThatIllegalArgumentException().isThrownBy(() -> item.withAdditionalEdits(List.of(right, left)))
                .withMessage(message);
        assertThatIllegalArgumentException().isThrownBy(
                () -> CompletionDetails.of().withAdditionalEdits(List.of(right, left))).withMessage(message);
    }

    @Test
    @DisplayName("an additional edit may insert at the start or the end of another one, as in every other edit")
    void acceptsTouchingInsertions() {
        final TextReplacement before = new TextReplacement(TextRange.empty(3), "b");
        final TextReplacement word = new TextReplacement(TextRange.of(3, 5), "w");
        final TextReplacement behind = new TextReplacement(TextRange.empty(5), "e");

        assertThat(CompletionItem.of("a", CompletionKind.TEXT).withAdditionalEdits(List.of(behind, word, before))
                .additionalEdits()).containsExactly(before, word, behind);
        assertThat(CompletionDetails.of().withAdditionalEdits(List.of(behind, word, before)).additionalEdits())
                .containsExactly(before, word, behind);
    }

    @Test
    @DisplayName("every part is set by its own method and keeps all others")
    void setsParts() {
        final TextReplacement edit = new TextReplacement(TextRange.of(1, 3), "'port'");
        final CompletionItem item = CompletionItem.of("port", CompletionKind.PROPERTY)
                .withDetail("int")
                .withDocumentation(Markup.plaintext("a port"))
                .withInsertText("port = ")
                .withFilterText("'port")
                .withDeprecated(true)
                .withPreselected(true)
                .withData("option:port")
                .withEdit(edit);

        assertThat(item.label()).isEqualTo("port");
        assertThat(item.kind()).isSameAs(CompletionKind.PROPERTY);
        assertThat(item.detail()).isEqualTo("int");
        assertThat(item.documentation()).isEqualTo(Markup.plaintext("a port"));
        assertThat(item.filterText()).isEqualTo("'port");
        assertThat(item.deprecated()).isTrue();
        assertThat(item.preselected()).isTrue();
        assertThat(item.data()).isEqualTo("option:port");
        assertThat(item.edit()).isEqualTo(edit);
        assertThat(item.withDeprecated(false).deprecated()).isFalse();
        assertThat(item.withPreselected(false).preselected()).isFalse();
    }

    @Test
    @DisplayName("insert text and own edit never disagree, whichever is set last")
    void keepsInsertTextAndEditTogether() {
        final CompletionItem item = CompletionItem.of("port", CompletionKind.PROPERTY)
                .withInsertText("first")
                .withEdit(new TextReplacement(TextRange.of(1, 3), "second"));

        assertThat(item.insertText()).isEqualTo("second");
        assertThat(item.withInsertText("third").insertText()).isEqualTo("third");
        assertThat(item.withInsertText("third").edit())
                .isEqualTo(new TextReplacement(TextRange.of(1, 3), "third"));
    }

    @Test
    @DisplayName("a label is not empty and stays on one line")
    void validatesLabel() {
        assertThatNullPointerException().isThrownBy(() -> CompletionItem.of(null, CompletionKind.TEXT))
                .withMessage("label");
        assertThatNullPointerException().isThrownBy(() -> CompletionItem.of("a", null)).withMessage("kind");
        assertThatIllegalArgumentException().isThrownBy(() -> CompletionItem.of("", CompletionKind.TEXT))
                .withMessage("a completion label must not be empty");
        assertThatIllegalArgumentException().isThrownBy(() -> CompletionItem.of("a\nb", CompletionKind.TEXT))
                .withMessage("a completion label must not contain a line break");
        assertThatIllegalArgumentException().isThrownBy(() -> CompletionItem.of("a\r", CompletionKind.TEXT))
                .withMessage("a completion label must not contain a line break");
    }

    @Test
    @DisplayName("an empty filter text is rejected, because no typed text would find the item")
    void rejectsEmptyFilterText() {
        final CompletionItem item = CompletionItem.of("a", CompletionKind.TEXT);

        assertThatIllegalArgumentException().isThrownBy(() -> item.withFilterText(""))
                .withMessage("a completion filter text must not be empty");
        assertThat(item.withFilterText(" ").filterText()).isEqualTo(" ");
    }

    @Test
    @DisplayName("data may have 4096 characters and not one more")
    void boundsData() {
        final CompletionItem item = CompletionItem.of("a", CompletionKind.TEXT);

        assertThat(item.withData("x".repeat(4_096)).data()).hasSize(4_096);
        assertThatIllegalArgumentException().isThrownBy(() -> item.withData("x".repeat(4_097)))
                .withMessage("completion data has 4097 characters, at most 4096 are allowed");
    }

    @Test
    @DisplayName("null parts are rejected by name")
    void rejectsNull() {
        final CompletionItem item = CompletionItem.of("a", CompletionKind.TEXT);

        assertThatNullPointerException().isThrownBy(() -> item.withDetail(null)).withMessage("detail");
        assertThatNullPointerException().isThrownBy(() -> item.withDocumentation(null)).withMessage("documentation");
        assertThatNullPointerException().isThrownBy(() -> item.withInsertText(null)).withMessage("text");
        assertThatNullPointerException().isThrownBy(() -> item.withFilterText(null)).withMessage("text");
        assertThatNullPointerException().isThrownBy(() -> item.withEdit(null)).withMessage("edit");
        assertThatNullPointerException().isThrownBy(() -> item.withData(null)).withMessage("data");
        assertThatNullPointerException().isThrownBy(() -> item.withAdditionalEdits(null)).withMessage("edits");
        assertThatNullPointerException().isThrownBy(
                () -> item.withAdditionalEdits(Collections.singletonList(null))).withMessage("edit");
    }

    @Test
    @DisplayName("items that differ in one part are unequal and hash apart")
    void comparesEveryPart() {
        final CompletionItem item = CompletionItem.of("a", CompletionKind.TEXT);
        final List<CompletionItem> different = List.of(
                item,
                CompletionItem.of("b", CompletionKind.TEXT),
                CompletionItem.of("a", CompletionKind.METHOD),
                item.withDetail("d"),
                item.withDocumentation(Markup.plaintext("d")),
                item.withInsertText("i"),
                item.withFilterText("f"),
                item.withEdit(new TextReplacement(TextRange.of(0, 1), "a")),
                item.withDeprecated(true),
                item.withPreselected(true),
                item.withData("d"),
                item.withAdditionalEdits(List.of(new TextReplacement(TextRange.of(0, 1), "a"))),
                item.withLazyEdits(true),
                item.withCaret(0));
        final Set<Integer> hashes = new HashSet<>();
        for (final CompletionItem value : different) {
            hashes.add(value.hashCode());
        }

        assertThat(new HashSet<>(different)).hasSize(14);
        assertThat(hashes).hasSize(14);
        assertThat(item).isEqualTo(CompletionItem.of("a", CompletionKind.TEXT))
                .hasSameHashCodeAs(CompletionItem.of("a", CompletionKind.TEXT))
                .isNotEqualTo(null);
    }

    @Test
    @DisplayName("the description shows label and kind only, with a bounded label")
    void describesWithoutUserText() {
        assertThat(CompletionItem.of("port", CompletionKind.PROPERTY).withInsertText("secret").withData("secret")
                .withDetail("secret").withDocumentation(Markup.plaintext("secret")))
                .hasToString("CompletionItem[label=port, kind=PROPERTY]");
        assertThat(CompletionItem.of("x".repeat(65), CompletionKind.TEXT))
                .hasToString("CompletionItem[label=" + "x".repeat(64) + ", kind=TEXT]");
    }
}
