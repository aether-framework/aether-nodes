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
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Comparator;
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
     * Order of the places in the text.
     */
    @NotNull
    private static final Comparator<TextReplacement> BY_PLACE = Comparator
            .<TextReplacement>comparingInt(edit -> edit.range().start())
            .thenComparingInt(edit -> edit.range().end());

    /**
     * Prevents construction of the static rules.
     */
    private AdditionalEdits() {
        throw new AssertionError("no instances");
    }

    /**
     * Copies edits in the order of their places and rejects those that collide.
     *
     * <p>After sorting only neighbours have to be compared, because every edit ends before the next one starts.
     *
     * @param edits edits in any order
     * @return an immutable sorted copy
     * @throws NullPointerException if the list or an edit is {@code null}
     * @throws IllegalArgumentException if two edits overlap or insert at the same place
     */
    @NotNull
    @Unmodifiable
    static List<TextReplacement> copyOf(@NotNull final List<TextReplacement> edits) {
        final List<TextReplacement> sorted = new ArrayList<>(Objects.requireNonNull(edits, "edits"));
        for (final TextReplacement edit : sorted) {
            Objects.requireNonNull(edit, "edit");
        }
        sorted.sort(BY_PLACE);
        for (int index = 1; index < sorted.size(); index++) {
            final TextRange left = sorted.get(index - 1).range();
            final TextRange right = sorted.get(index).range();
            if (collide(left, right)) {
                throw new IllegalArgumentException("additional edits [" + left.start() + ", " + left.end() + ") and ["
                        + right.start() + ", " + right.end() + ") collide");
            }
        }
        return List.copyOf(sorted);
    }

    /**
     * Reports whether two edits would touch the same place.
     *
     * <p>Two replaced ranges may stand next to each other. An insertion may not touch another edit, because the order
     * of the two texts would then be open.
     *
     * @param left one range
     * @param right the other range
     * @return whether the ranges overlap, or touch while one of them is empty
     */
    static boolean collide(@NotNull final TextRange left, @NotNull final TextRange right) {
        if (left.isEmpty() || right.isEmpty()) {
            return left.start() <= right.end() && right.start() <= left.end();
        }
        return left.start() < right.end() && right.start() < left.end();
    }
}
