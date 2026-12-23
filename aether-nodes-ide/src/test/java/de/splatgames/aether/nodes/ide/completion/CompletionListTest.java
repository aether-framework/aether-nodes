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

import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies completion lists and the search for the word around the caret.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class CompletionListTest {

    /**
     * One proposal shared by the tests.
     */
    @NotNull
    private static final CompletionItem ITEM = CompletionItem.of("port", CompletionKind.PROPERTY);

    @Test
    @DisplayName("a list copies its items, keeps their order and is complete at first")
    void copiesItems() {
        final List<CompletionItem> items = new ArrayList<>(List.of(ITEM, ITEM.withDetail("int")));
        final CompletionList list = CompletionList.of(TextRange.of(1, 3), items);
        items.clear();

        assertThat(list.range()).isEqualTo(TextRange.of(1, 3));
        assertThat(list.items()).containsExactly(ITEM, ITEM.withDetail("int"));
        assertThat(list.isIncomplete()).isFalse();
        assertThat(list.withIncomplete(true).isIncomplete()).isTrue();
        assertThat(list.withIncomplete(true).items()).isEqualTo(list.items());
        assertThatThrownBy(() -> list.items().add(ITEM)).isInstanceOf(UnsupportedOperationException.class);
        assertThat(CompletionList.empty(7)).isEqualTo(CompletionList.of(TextRange.of(7, 7), List.of()));
    }

    @Test
    @DisplayName("null arguments and items are rejected")
    void rejectsNull() {
        assertThatNullPointerException().isThrownBy(() -> CompletionList.of(null, List.of())).withMessage("range");
        assertThatNullPointerException().isThrownBy(() -> CompletionList.of(TextRange.of(0, 0), null))
                .withMessage("items");
        assertThatNullPointerException().isThrownBy(
                () -> CompletionList.of(TextRange.of(0, 0), Arrays.asList(ITEM, null)));
        assertThatNullPointerException().isThrownBy(() -> CompletionList.wordRange(null, 0, part -> true))
                .withMessage("text");
        assertThatNullPointerException().isThrownBy(
                () -> CompletionList.wordRange(SourceText.of("a", "a"), 0, null)).withMessage("part");
    }

    @Test
    @DisplayName("lists compare by range, items and completeness")
    void comparesEveryPart() {
        final CompletionList list = CompletionList.of(TextRange.of(1, 3), List.of(ITEM));

        assertThat(list).isEqualTo(CompletionList.of(TextRange.of(1, 3), List.of(ITEM)))
                .hasSameHashCodeAs(CompletionList.of(TextRange.of(1, 3), List.of(ITEM)))
                .isNotEqualTo(CompletionList.of(TextRange.of(1, 2), List.of(ITEM)))
                .isNotEqualTo(CompletionList.of(TextRange.of(1, 3), List.of()))
                .isNotEqualTo(list.withIncomplete(true))
                .isNotEqualTo(null);
        assertThat(CompletionList.empty(1).hashCode()).isNotEqualTo(CompletionList.empty(2).hashCode());
    }

    @Test
    @DisplayName("the description counts items and does not show them")
    void describesWithoutItems() {
        assertThat(CompletionList.of(TextRange.of(1, 3), List.of(ITEM, ITEM)).withIncomplete(true))
                .hasToString("CompletionList[range=[1, 3), items=2, incomplete=true]");
    }

    @Test
    @DisplayName("the word range covers the word on both sides of the caret")
    void findsWord() {
        assertThat(word("a port b", 2)).as("start").isEqualTo(TextRange.of(2, 6));
        assertThat(word("a port b", 4)).as("middle").isEqualTo(TextRange.of(2, 6));
        assertThat(word("a port b", 6)).as("end").isEqualTo(TextRange.of(2, 6));
        assertThat(word("a  b", 2)).as("after the space").isEqualTo(TextRange.of(2, 2));
        assertThat(word("a   b", 2)).as("between two non-words").isEqualTo(TextRange.of(2, 2));
        assertThat(word("", 0)).as("empty text").isEqualTo(TextRange.of(0, 0));
        assertThat(word("port", 0)).as("start of text").isEqualTo(TextRange.of(0, 4));
        assertThat(word("port", 4)).as("end of text").isEqualTo(TextRange.of(0, 4));
    }

    @Test
    @DisplayName("a letter outside the basic plane is one step, and an emoji ends the word")
    void stepsByCodePoint() {
        assertThat(word("x\uD801\uDC00y", 0)).isEqualTo(TextRange.of(0, 4));
        assertThat(word("x\uD801\uDC00y", 4)).isEqualTo(TextRange.of(0, 4));
        assertThat(word("\uD83D\uDE00ab", 2)).isEqualTo(TextRange.of(2, 4));
        assertThat(word("ab\uD83D\uDE00", 2)).isEqualTo(TextRange.of(0, 2));
    }

    @Test
    @DisplayName("the word never crosses a line break, also when the rule accepts every character")
    void staysOnLine() {
        final SourceText text = SourceText.of("lines", "ab\r\ncd\nef\rgh");

        assertThat(CompletionList.wordRange(text, 1, part -> true)).isEqualTo(TextRange.of(0, 2));
        assertThat(CompletionList.wordRange(text, 3, part -> true)).isEqualTo(TextRange.of(3, 3));
        assertThat(CompletionList.wordRange(text, 4, part -> true)).isEqualTo(TextRange.of(4, 6));
        assertThat(CompletionList.wordRange(text, 7, part -> true)).isEqualTo(TextRange.of(7, 9));
        assertThat(CompletionList.wordRange(text, 12, part -> true)).isEqualTo(TextRange.of(10, 12));
    }

    @Test
    @DisplayName("an offset outside the text is rejected")
    void rejectsOffset() {
        assertThatIllegalArgumentException().isThrownBy(() -> word("ab", 3))
                .withMessage("offset 3 is outside text length 2");
        assertThatIllegalArgumentException().isThrownBy(() -> word("ab", -1))
                .withMessage("offset -1 is outside text length 2");
    }

    /**
     * Finds the Java identifier around an offset.
     *
     * @param text the text to search
     * @param offset the caret offset
     * @return the word range
     */
    @NotNull
    private static TextRange word(@NotNull final String text, final int offset) {
        return CompletionList.wordRange(SourceText.of("word", text), offset, Character::isJavaIdentifierPart);
    }
}
