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

package de.splatgames.aether.nodes.ide.internal;

import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies the conflict rule for replacements of one text.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class EditTableTest {

    @ParameterizedTest(name = "[{0},{1}) against accepted [10,20) and an insertion at 30: fits = {2}")
    @CsvSource({
            "5, 10, true", "5, 11, false", "10, 10, true", "10, 12, false", "12, 14, false", "15, 15, false",
            "19, 25, false", "20, 20, true", "20, 30, true", "9, 21, false", "29, 31, false", "30, 30, false",
            "30, 35, true", "25, 30, true", "0, 40, false"
    })
    @DisplayName("shared characters and inner insertions conflict, touching ranges do not")
    void decidesConflicts(final int start, final int end, final boolean fits) {
        final EditTable table = new EditTable();
        assertThat(table.add(edit(10, 20, "a"))).isTrue();
        assertThat(table.add(edit(30, 30, "b"))).isTrue();

        assertThat(table.add(edit(start, end, "c"))).isEqualTo(fits);
        assertThat(table.edits()).hasSize(fits ? 3 : 2);
    }

    @Test
    @DisplayName("an insertion comes before a replacement at the same start, whatever was added first")
    void ordersInsertionFirst() {
        final EditTable table = new EditTable();
        table.add(edit(4, 6, "new"));
        table.add(edit(4, 4, "in"));
        table.add(edit(0, 1, "z"));

        assertThat(table.edits()).containsExactly(edit(0, 1, "z"), edit(4, 4, "in"), edit(4, 6, "new"));
    }

    @Test
    @DisplayName("a group goes in completely or not at all, and an equal replacement counts once")
    void addsGroups() {
        final EditTable table = new EditTable();
        assertThat(table.addAll(List.of(edit(0, 0, "import a\n"), edit(5, 8, "x")))).isTrue();

        assertThat(table.addAll(List.of(edit(0, 0, "import a\n"), edit(9, 10, "y")))).isTrue();
        assertThat(table.addAll(List.of(edit(20, 21, "free"), edit(0, 0, "import b\n")))).isFalse();
        assertThat(table.addAll(List.of(edit(5, 8, "other text")))).isFalse();

        assertThat(table.edits())
                .containsExactly(edit(0, 0, "import a\n"), edit(5, 8, "x"), edit(9, 10, "y"));
        assertThat(table).hasToString("EditTable[3 edits]");
    }

    @Test
    @DisplayName("rejects null arguments")
    void rejectsNulls() {
        final EditTable table = new EditTable();

        assertThatNullPointerException().isThrownBy(() -> table.add(null)).withMessage("edit");
        assertThatNullPointerException().isThrownBy(() -> table.addAll(null)).withMessage("edits");
    }

    /**
     * Creates one replacement.
     *
     * @param start the start of the range
     * @param end the end of the range
     * @param text the new text
     * @return the replacement
     */
    @NotNull
    private static TextReplacement edit(final int start, final int end, @NotNull final String text) {
        return new TextReplacement(TextRange.of(start, end), text);
    }
}
