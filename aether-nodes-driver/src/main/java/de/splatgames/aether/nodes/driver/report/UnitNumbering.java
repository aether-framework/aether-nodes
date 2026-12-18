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

package de.splatgames.aether.nodes.driver.report;

import de.splatgames.aether.nodes.source.SourceId;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.ToIntFunction;

/**
 * Assigns dense output numbers to source units in first-query order.
 *
 * <p>The first call to {@link #applyAsInt(SourceId)} for an id assigns the current {@link #size()}; later calls return
 * that same number. Number zero is assigned first. {@link #find(int)} performs the inverse lookup without assigning a
 * number.
 *
 * <h2>Thread safety</h2>
 * Every state access is synchronized on the numbering instance. Concurrent callers therefore observe one consistent,
 * dense order, although the order itself depends on which first query acquires the monitor first.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class UnitNumbering implements ToIntFunction<SourceId> {

    /**
     * Maps every assigned source id to its dense output number.
     */
    @NotNull
    private final Map<SourceId, Integer> numbers = new HashMap<>();

    /**
     * Stores ids by assigned output number for constant-time inverse lookup.
     */
    @NotNull
    private final List<SourceId> units = new ArrayList<>();

    /**
     * Creates an empty numbering.
     */
    private UnitNumbering() {
    }

    /**
     * Creates an empty numbering whose first assigned number is zero.
     *
     * @return a new independent numbering
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static UnitNumbering create() {
        return new UnitNumbering();
    }

    /**
     * Returns the number assigned to a source id, assigning the next dense number on its first query.
     *
     * @param unit source id to query or assign
     * @return the stable non-negative number assigned to {@code unit}
     * @throws NullPointerException if {@code unit} is {@code null}
     */
    @Override
    public synchronized int applyAsInt(@NotNull final SourceId unit) {
        Objects.requireNonNull(unit, "unit");
        final Integer existing = this.numbers.get(unit);
        if (existing != null) {
            return existing;
        }
        final int number = this.units.size();
        this.units.add(unit);
        this.numbers.put(unit, number);
        return number;
    }

    /**
     * Finds the source id already assigned to an output number.
     *
     * <p>The lookup never changes the numbering. Negative and not-yet-assigned numbers return {@code null}.
     *
     * @param number output number to look up
     * @return the assigned source id, or {@code null} when no id has that number
     */
    @Nullable
    @Contract(pure = true)
    public synchronized SourceId find(final int number) {
        if (number < 0 || number >= this.units.size()) {
            return null;
        }
        return this.units.get(number);
    }

    /**
     * Returns the number of source ids assigned so far.
     *
     * @return the next number that a new source id will receive
     */
    @Contract(pure = true)
    public synchronized @Range(from = 0, to = Integer.MAX_VALUE) int size() {
        return this.units.size();
    }

    /**
     * Returns a bounded description containing only the assigned-unit count.
     *
     * @return text in the form {@code UnitNumbering[3 units]}
     */
    @NotNull
    @Override
    public synchronized String toString() {
        return "UnitNumbering[" + this.units.size() + " units]";
    }
}
