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
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Tracks accepted edits for one representative source unit using neighbour conflict queries.
 *
 * <p>Non-empty ranges occupy a start-to-end interval; insertions occupy exact offsets. Insertions at either boundary
 * of a replacement remain legal, while insertions inside a replacement and duplicate insertions conflict.
 *
 * <p>The same conflict rule occurs in {@code isApplicable} of
 * {@code de.splatgames.aether.nodes.diagnostic.render.Provenance} and in
 * {@code de.splatgames.aether.nodes.ide.internal.EditTable}, whose results the tests of that module compare with
 * {@link FixApplier}. A change of the rule belongs in all three.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class EditTable {

    /**
     * Accepted non-empty ranges keyed by start.
     */
    private final TreeMap<Integer, Integer> occupied = new TreeMap<>();

    /**
     * Accepted insertion offsets.
     */
    private final TreeSet<Integer> insertions = new TreeSet<>();

    /**
     * Accepted edits in candidate order.
     */
    private final List<TextEdit> accepted = new ArrayList<>();

    /**
     * Reports whether an edit conflicts with already recorded edits.
     *
     * @param edit edit to test
     * @return {@code true} for a non-empty overlap, insertion in a replacement interior or duplicate insertion
     * @throws NullPointerException if {@code edit} is {@code null}
     */
    @Contract(pure = true)
    boolean conflicts(@NotNull final TextEdit edit) {
        Objects.requireNonNull(edit, "edit");
        final int start = edit.span().start();
        final int end = edit.span().end();
        if (start == end) {
            if (this.insertions.contains(start)) {
                return true;
            }
            final Map.Entry<Integer, Integer> floor = this.occupied.floorEntry(start);
            return floor != null && floor.getKey() < start && start < floor.getValue();
        }
        final Map.Entry<Integer, Integer> floor = this.occupied.floorEntry(start);
        if (floor != null && floor.getValue() > start) {
            return true;
        }
        final Map.Entry<Integer, Integer> ceiling = this.occupied.ceilingEntry(start);
        if (ceiling != null && ceiling.getKey() < end) {
            return true;
        }
        final Integer insertion = this.insertions.higher(start);
        return insertion != null && insertion < end;
    }

    /**
     * Records an edit known not to conflict.
     *
     * @param edit accepted edit
     * @throws NullPointerException if {@code edit} is {@code null}
     * @throws IllegalArgumentException if the edit conflicts with an existing one
     */
    void add(@NotNull final TextEdit edit) {
        Objects.requireNonNull(edit, "edit");
        if (this.conflicts(edit)) {
            throw new IllegalArgumentException("conflicting edit cannot be recorded: " + edit);
        }
        if (edit.span().isEmpty()) {
            this.insertions.add(edit.span().start());
        } else {
            this.occupied.put(edit.span().start(), edit.span().end());
        }
        this.accepted.add(edit);
    }

    /**
     * Returns accepted edits in candidate order.
     *
     * @return immutable accepted edit copy
     */
    @NotNull
    @Contract(pure = true)
    List<TextEdit> accepted() {
        return List.copyOf(this.accepted);
    }
}
