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

package de.splatgames.aether.nodes.ide;

import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies edits of several files: order, conflicts and value semantics.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class WorkspaceEditTest {

    /**
     * First file.
     */
    @NotNull
    private static final FileId A = new FileId(3);

    /**
     * Second file.
     */
    @NotNull
    private static final FileId B = new FileId(1);

    @Test
    @DisplayName("keeps files in the order of first mention and sorts the edits of each file")
    void ordersFilesAndEdits() {
        final WorkspaceEdit edit = WorkspaceEdit.builder()
                .replace(A, TextRange.of(5, 6), "late")
                .replace(B, TextRange.of(0, 0), "other")
                .replace(A, TextRange.of(5, 5), "insert")
                .replace(A, TextRange.of(1, 2), "")
                .build();

        assertThat(edit.files()).containsExactly(A, B);
        assertThat(edit.edits(A)).containsExactly(
                new TextReplacement(TextRange.of(1, 2), ""),
                new TextReplacement(TextRange.of(5, 5), "insert"),
                new TextReplacement(TextRange.of(5, 6), "late"));
        assertThat(edit.edits(B)).containsExactly(new TextReplacement(TextRange.of(0, 0), "other"));
        assertThat(edit.edits(new FileId(9))).isEmpty();
        assertThat(edit.isEmpty()).isFalse();
        assertThat(edit).hasToString("WorkspaceEdit[2 files, 4 edits]");
        assertThatThrownBy(() -> edit.edits(A).clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> edit.files().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("rejects a shared character, an inner insertion, two insertions at one offset and a no-op")
    void rejectsConflicts() {
        assertRejected("the edit of [4, 6) in file 3 conflicts with another one of that file",
                range(2, 5), range(4, 6));
        assertRejected("the edit of [3, 3) in file 3 conflicts with another one of that file",
                range(2, 5), range(3, 3));
        assertRejected("the edit of [2, 2) in file 3 conflicts with another one of that file",
                range(2, 2), range(2, 2));
        assertRejected("the edit of [2, 5) in file 3 conflicts with another one of that file",
                range(2, 5), range(2, 5));
        assertThatIllegalArgumentException().isThrownBy(() -> WorkspaceEdit.builder()
                        .replace(A, TextRange.of(7, 7), "").build())
                .withMessage("an empty text at the empty range [7, 7) in file 3 changes nothing");
    }

    @Test
    @DisplayName("accepts touching edits, and the same range in two files")
    void acceptsTouchingEdits() {
        final WorkspaceEdit edit = WorkspaceEdit.builder()
                .replace(A, TextRange.of(2, 4), "x")
                .replace(A, TextRange.of(4, 6), "x")
                .replace(A, TextRange.of(6, 6), "x")
                .replace(B, TextRange.of(2, 4), "x")
                .build();

        assertThat(edit.edits(A)).hasSize(3);
        assertThat(edit.edits(B)).hasSize(1);
    }

    @Test
    @DisplayName("an edit without replacements is empty")
    void buildsEmptyEdits() {
        assertThat(WorkspaceEdit.builder().build().isEmpty()).isTrue();
        assertThat(WorkspaceEdit.of(A, List.of())).isEqualTo(WorkspaceEdit.builder().build());
        assertThat(WorkspaceEdit.of(A, List.of()).files()).isEmpty();
    }

    @Test
    @DisplayName("a builder stays usable and does not change an edit it has built")
    void reusesBuilder() {
        final WorkspaceEdit.Builder builder = WorkspaceEdit.builder().replace(A, TextRange.of(0, 1), "a");
        final WorkspaceEdit first = builder.build();
        final WorkspaceEdit second = builder.replace(A, TextRange.of(2, 3), "b").build();

        assertThat(first.edits(A)).hasSize(1);
        assertThat(second.edits(A)).hasSize(2);
    }

    @Test
    @DisplayName("equality ignores the order of files and additions, and edits in other places hash apart")
    void comparesByContent() {
        final WorkspaceEdit one = WorkspaceEdit.builder()
                .replace(A, TextRange.of(0, 1), "a").replace(B, TextRange.of(0, 1), "b").build();
        final WorkspaceEdit other = WorkspaceEdit.builder()
                .replace(B, TextRange.of(0, 1), "b").replace(A, TextRange.of(0, 1), "a").build();
        final Set<Integer> hashes = new HashSet<>();
        for (int file = 0; file < 40; file++) {
            for (int start = 0; start < 40; start++) {
                hashes.add(WorkspaceEdit.of(new FileId(file),
                        List.of(new TextReplacement(TextRange.of(start, start + 1), "same"))).hashCode());
            }
        }

        assertThat(one).isEqualTo(other).hasSameHashCodeAs(other);
        assertThat(one).isNotEqualTo(WorkspaceEdit.of(A, List.of(new TextReplacement(TextRange.of(0, 1), "a"))));
        assertThat(one).isNotEqualTo("edit").isNotEqualTo(null);
        assertThat(hashes).hasSizeGreaterThan(1_590);
    }

    @Test
    @DisplayName("rejects null arguments with their names")
    void rejectsNulls() {
        final WorkspaceEdit.Builder builder = WorkspaceEdit.builder();

        assertThatNullPointerException().isThrownBy(() -> WorkspaceEdit.of(null, List.of())).withMessage("file");
        assertThatNullPointerException().isThrownBy(() -> WorkspaceEdit.of(A, null)).withMessage("edits");
        assertThatNullPointerException().isThrownBy(() -> WorkspaceEdit.of(A, Arrays.asList((TextReplacement) null)))
                .withMessage("edits[0]");
        assertThatNullPointerException().isThrownBy(() -> builder.build().edits(null)).withMessage("file");
        assertThatNullPointerException().isThrownBy(() -> builder.replace(null, TextRange.of(0, 0), "a"))
                .withMessage("file");
        assertThatNullPointerException().isThrownBy(() -> builder.replace(A, null, "a")).withMessage("range");
        assertThatNullPointerException().isThrownBy(() -> builder.replace(A, TextRange.of(0, 0), null))
                .withMessage("newText");
    }

    /**
     * Requires two replacements of one file to be rejected in both orders of addition.
     *
     * @param message the message for the order given
     * @param first the first range
     * @param second the second range
     */
    private static void assertRejected(@NotNull final String message, @NotNull final TextReplacement first,
                                       @NotNull final TextReplacement second) {
        assertThatIllegalArgumentException().isThrownBy(() -> WorkspaceEdit.of(A, List.of(first, second)))
                .withMessage(message);
        assertThatIllegalArgumentException().isThrownBy(() -> WorkspaceEdit.of(A, List.of(second, first)));
    }

    /**
     * Creates a replacement by the text {@code x}.
     *
     * @param start the start of the range
     * @param end the end of the range
     * @return the replacement
     */
    @NotNull
    private static TextReplacement range(final int start, final int end) {
        return new TextReplacement(TextRange.of(start, end), "x");
    }
}
