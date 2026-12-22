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
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.TreeSet;

/**
 * Collects replacements of one text that can all be applied together.
 *
 * <p>Two replacements conflict when they share a character, when one inserts inside the range of the other, or when
 * both insert at the same offset. An insertion at the start or the end of a replaced range is no conflict. The same
 * rule decides about a single edit, a fix that was moved to its file and the union of many fixes.
 *
 * <p>The same conflict rule occurs for {@code TextEdit} values in {@code isApplicable} of
 * {@code de.splatgames.aether.nodes.diagnostic.render.Provenance}, which checks one sorted suggestion, and in
 * {@code de.splatgames.aether.nodes.testkit.diagnostic.EditTable}, which stays independent because tests compare
 * both. A change of the rule belongs in all three.
 *
 * <p>The table is ordered by start and end. Because the replacements in it never conflict, a new one can only conflict
 * with its two neighbours, so each question costs {@code O(log n)}. Instances are confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class EditTable {

    /**
     * Accepted replacements by start, then end; an insertion therefore precedes a replacement at the same start.
     */
    @NotNull
    private final TreeSet<TextReplacement> accepted = new TreeSet<>(Comparator
            .comparingInt((final TextReplacement edit) -> edit.range().start())
            .thenComparingInt(edit -> edit.range().end()));

    /**
     * Creates an empty table.
     */
    public EditTable() {
    }

    /**
     * Adds one replacement unless it conflicts with an accepted one.
     *
     * @param edit the replacement to add
     * @return {@code false} when the replacement conflicts, or repeats an accepted range, and was not added
     * @throws NullPointerException if {@code edit} is {@code null}
     */
    public boolean add(@NotNull final TextReplacement edit) {
        Objects.requireNonNull(edit, "edit");
        return !this.conflicts(edit) && this.accepted.add(edit);
    }

    /**
     * Adds a group of replacements completely or not at all.
     *
     * <p>A replacement equal to an accepted one is no conflict and counts once: two fixes may both insert the same
     * missing line.
     *
     * @param edits replacements that do not conflict with each other
     * @return {@code false} when one of them conflicts with a different accepted replacement; the table is unchanged
     *         then
     * @throws NullPointerException if the list or an element is {@code null}
     */
    public boolean addAll(@NotNull final List<TextReplacement> edits) {
        Objects.requireNonNull(edits, "edits");
        for (final TextReplacement edit : edits) {
            if (!this.holds(edit) && this.conflicts(edit)) {
                return false;
            }
        }
        this.accepted.addAll(edits);
        return true;
    }

    /**
     * Returns the accepted replacements by start and end.
     *
     * @return an immutable copy
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<TextReplacement> edits() {
        return List.copyOf(this.accepted);
    }

    /**
     * Reports whether an equal replacement was accepted.
     *
     * @param edit the replacement to look up
     * @return whether range and new text equal those of an accepted replacement
     */
    private boolean holds(@NotNull final TextReplacement edit) {
        return edit.equals(this.accepted.floor(edit));
    }

    /**
     * Compares a replacement with its neighbours.
     *
     * @param edit the replacement to test
     * @return whether an accepted replacement conflicts with it, an equal one included
     */
    private boolean conflicts(@NotNull final TextReplacement edit) {
        final TextReplacement before = this.accepted.floor(edit);
        if (before != null && conflict(before, edit)) {
            return true;
        }
        final TextReplacement after = this.accepted.higher(edit);
        return after != null && conflict(edit, after);
    }

    /**
     * Applies the conflict rule to two replacements in table order.
     *
     * @param first the replacement that sorts first
     * @param second the replacement that sorts second, or equal
     * @return whether both cannot be applied together
     */
    private static boolean conflict(@NotNull final TextReplacement first, @NotNull final TextReplacement second) {
        return first.range().end() > second.range().start()
                || (first.range().isEmpty() && second.range().isEmpty()
                && first.range().start() == second.range().start());
    }

    /**
     * Returns the number of accepted replacements.
     *
     * @return a summary without any text
     */
    @NotNull
    @Override
    public String toString() {
        return "EditTable[" + this.accepted.size() + " edits]";
    }
}
