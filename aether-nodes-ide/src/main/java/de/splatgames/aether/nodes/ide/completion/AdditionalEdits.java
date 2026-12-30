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
import de.splatgames.aether.nodes.ide.internal.EditTable;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Checks the changes that a completion item makes outside the completed word.
 *
 * <p>{@link CompletionItem} and {@link CompletionDetails} accept the same lists, so the rules live here once.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class AdditionalEdits {

    /**
     * Prevents construction of the static rules.
     */
    private AdditionalEdits() {
        throw new AssertionError("no instances");
    }

    /**
     * Copies edits in the order of their places and rejects those that conflict by
     * {@link TextReplacement#conflictsWith}.
     *
     * <p>After sorting only neighbours have to be compared, because every edit ends before the next one starts.
     *
     * @param edits edits in any order
     * @return an immutable sorted copy
     * @throws NullPointerException if the list or an edit is {@code null}
     * @throws IllegalArgumentException if two edits conflict
     */
    @NotNull
    @Unmodifiable
    static List<TextReplacement> copyOf(@NotNull final List<TextReplacement> edits) {
        final List<TextReplacement> sorted = new ArrayList<>(Objects.requireNonNull(edits, "edits"));
        for (final TextReplacement edit : sorted) {
            Objects.requireNonNull(edit, "edit");
        }
        sorted.sort(EditTable.BY_PLACE);
        for (int index = 1; index < sorted.size(); index++) {
            if (sorted.get(index - 1).conflictsWith(sorted.get(index))) {
                final TextRange left = sorted.get(index - 1).range();
                final TextRange right = sorted.get(index).range();
                throw new IllegalArgumentException("additional edits [" + left.start() + ", " + left.end() + ") and ["
                        + right.start() + ", " + right.end() + ") collide");
            }
        }
        return List.copyOf(sorted);
    }
}
