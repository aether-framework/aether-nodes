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

package de.splatgames.aether.nodes.testkit.diagnostic;

import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the edit conflict truth table.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EditTableTest {

    @Test
    @DisplayName("permits adjacency and insertions at replacement boundaries")
    void permitsBoundaries() {
        final EditTable table = new EditTable();
        table.add(edit(5, 8));

        assertThat(table.conflicts(edit(0, 5))).isFalse();
        assertThat(table.conflicts(edit(8, 10))).isFalse();
        assertThat(table.conflicts(edit(5, 5))).isFalse();
        assertThat(table.conflicts(edit(8, 8))).isFalse();
    }

    @Test
    @DisplayName("retains accepted edits in candidate order")
    void retainsAcceptedEdits() {
        final EditTable table = new EditTable();
        final TextEdit later = edit(2, 3);
        final TextEdit earlier = edit(0, 1);

        table.add(later);
        table.add(earlier);

        assertThat(table.accepted()).containsExactly(later, earlier);
    }

    @Test
    @DisplayName("rejects overlap, containment and insertion interiors")
    void rejectsOverlaps() {
        final EditTable table = new EditTable();
        table.add(edit(5, 8));

        assertThat(table.conflicts(edit(4, 6))).isTrue();
        assertThat(table.conflicts(edit(6, 7))).isTrue();
        assertThat(table.conflicts(edit(6, 9))).isTrue();
        assertThat(table.conflicts(edit(6, 6))).isTrue();
    }

    @Test
    @DisplayName("rejects duplicate insertion offsets")
    void rejectsDuplicateInsertions() {
        final EditTable table = new EditTable();
        table.add(edit(5, 5));

        assertThat(table.conflicts(edit(5, 5))).isTrue();
        assertThat(table.conflicts(edit(4, 4))).isFalse();
        assertThat(table.conflicts(edit(6, 6))).isFalse();
    }

    @NotNull
    private static TextEdit edit(final int start, final int end) {
        return new TextEdit(Span.of(SourceId.of(0), start, end), "x");
    }
}
