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

package de.splatgames.aether.nodes.preprocess.token;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Stores immutable token-macro definitions sorted by their exact names.
 *
 * <p>{@link #find(String)} uses binary search in logarithmic time. {@link #with(MacroDefinition)} and
 * {@link #without(String)} copy an array and cost linear time; bulk construction uses {@link #of(Iterable)}, which
 * sorts once in {@code O(n log n)} time. Names and definitions use {@link String#compareTo(String)} order.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=macroTableOf :
 * final TokenBuffer bodyTokens = Tokenizer.tokenize(
 *         SourceText.of("<macro>", "42"), VOCABULARY, LEXER);
 * final ObjectMacro answer = ObjectMacro.of(
 *         "ANSWER", TokenSlice.of(bodyTokens, 0, bodyTokens.size() - 1));
 * final MacroTable predefined = MacroTable.of(List.of(answer));
 * return predefined;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. The table does not make mutable procedural implementations thread-safe; a
 * shared callback remains responsible for its own state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MacroDefinition
 */
public final class MacroTable {

    /**
     * Shared empty table returned by {@link #empty()} and last-element removal.
     */
    private static final MacroTable EMPTY = new MacroTable(new MacroDefinition[0]);

    /**
     * Sorts definitions by exact name.
     */
    @NotNull
    private static final Comparator<MacroDefinition> BY_NAME = Comparator.comparing(MacroDefinition::name);

    /**
     * Stores definitions in strictly ascending name order.
     */
    private final MacroDefinition @NotNull [] macros;

    /**
     * Stores an owned sorted definition array.
     *
     * @param macros the owned array in strict name order
     */
    private MacroTable(@NotNull final MacroDefinition[] macros) {
        this.macros = macros;
    }

    /**
     * Returns the shared empty table.
     *
     * @return one immutable table with no definitions
     */
    @NotNull
    @Contract(pure = true)
    public static MacroTable empty() {
        return EMPTY;
    }

    /**
     * Copies, validates, sorts, and stores an iterable of definitions.
     *
     * @param macros the definitions to bulk-load in any order
     * @return a new sorted table, including a distinct empty table for empty input
     * @throws NullPointerException if {@code macros}, a definition, or a definition name is {@code null}
     * @throws IllegalArgumentException if a name is empty or repeated
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static MacroTable of(@NotNull final Iterable<? extends MacroDefinition> macros) {
        Objects.requireNonNull(macros, "macros");
        final ArrayList<MacroDefinition> copied = new ArrayList<>();
        for (final MacroDefinition macro : macros) {
            final MacroDefinition checked = Objects.requireNonNull(macro, "macro");
            requireName(checked.name(), "macro.name");
            copied.add(checked);
        }
        if (copied.isEmpty()) {
            return new MacroTable(new MacroDefinition[0]);
        }
        copied.sort(BY_NAME);
        for (int index = 1; index < copied.size(); index++) {
            if (copied.get(index - 1).name().equals(copied.get(index).name())) {
                throw new IllegalArgumentException("duplicate macro name: " + copied.get(index).name());
            }
        }
        return new MacroTable(copied.toArray(MacroDefinition[]::new));
    }

    /**
     * Finds a definition by exact case-sensitive name.
     *
     * @param name the non-empty exact name
     * @return the stored definition, or {@code null} when absent
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is empty
     */
    @Nullable
    @Contract(pure = true)
    public MacroDefinition find(@NotNull final String name) {
        final int index = this.search(requireName(name, "name"));
        return index >= 0 ? this.macros[index] : null;
    }

    /**
     * Returns an independent table that defines or replaces one macro.
     *
     * @param macro the definition to add or replace
     * @return a new sorted table
     * @throws NullPointerException if {@code macro} or its name is {@code null}
     * @throws IllegalArgumentException if the name is empty
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public MacroTable with(@NotNull final MacroDefinition macro) {
        final MacroDefinition checked = Objects.requireNonNull(macro, "macro");
        final String name = requireName(checked.name(), "macro.name");
        final int found = this.search(name);
        if (found >= 0) {
            final MacroDefinition[] copy = this.macros.clone();
            copy[found] = checked;
            return new MacroTable(copy);
        }
        final int insertion = -found - 1;
        final MacroDefinition[] copy = new MacroDefinition[this.macros.length + 1];
        System.arraycopy(this.macros, 0, copy, 0, insertion);
        copy[insertion] = checked;
        System.arraycopy(this.macros, insertion, copy, insertion + 1, this.macros.length - insertion);
        return new MacroTable(copy);
    }

    /**
     * Returns a table without one exact macro name.
     *
     * @param name the non-empty name to remove
     * @return {@code this} when absent, the shared empty table after last removal, otherwise a new table
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is empty
     */
    @NotNull
    @Contract(pure = true)
    public MacroTable without(@NotNull final String name) {
        final int found = this.search(requireName(name, "name"));
        if (found < 0) {
            return this;
        }
        if (this.macros.length == 1) {
            return EMPTY;
        }
        final MacroDefinition[] copy = new MacroDefinition[this.macros.length - 1];
        System.arraycopy(this.macros, 0, copy, 0, found);
        System.arraycopy(this.macros, found + 1, copy, found, this.macros.length - found - 1);
        return new MacroTable(copy);
    }

    /**
     * Returns exact names in stable sort order.
     *
     * @return a newly copied unmodifiable sorted list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<String> names() {
        final ArrayList<String> names = new ArrayList<>(this.macros.length);
        for (final MacroDefinition macro : this.macros) {
            names.add(macro.name());
        }
        return List.copyOf(names);
    }

    /**
     * Returns definitions in exact name order.
     *
     * @return a newly copied unmodifiable sorted list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<MacroDefinition> macros() {
        return List.copyOf(Arrays.asList(this.macros.clone()));
    }

    /**
     * Returns the number of definitions.
     *
     * @return the non-negative table size
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int size() {
        return this.macros.length;
    }

    /**
     * Compares name-to-definition mappings structurally.
     *
     * @param other the candidate value
     * @return {@code true} when both sorted definition arrays compare equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof MacroTable table) || this.macros.length != table.macros.length) {
            return false;
        }
        for (int index = 0; index < this.macros.length; index++) {
            if (!this.macros[index].equals(table.macros[index])) {
                return false;
            }
        }
        return true;
    }

    /**
     * Hashes stable declarative data and procedural names without callback identity hashes.
     *
     * @return a deterministic hash consistent with equality
     */
    @Override
    public int hashCode() {
        int result = 1;
        for (final MacroDefinition macro : this.macros) {
            final int value = macro instanceof ProceduralMacro ? macro.name().hashCode() : macro.hashCode();
            result = 31 * result + value;
        }
        return result;
    }

    /**
     * Returns a bounded summary listing at most eight truncated names.
     *
     * @return the table size and bounded name prefix
     */
    @NotNull
    @Override
    public String toString() {
        final StringBuilder result = new StringBuilder("MacroTable[size=")
                .append(this.macros.length)
                .append(", names=[");
        final int shown = Math.min(this.macros.length, 8);
        for (int index = 0; index < shown; index++) {
            if (index > 0) {
                result.append(", ");
            }
            result.append(bounded(this.macros[index].name()));
        }
        if (shown < this.macros.length) {
            result.append(", ...");
        }
        return result.append("]]").toString();
    }

    /**
     * Binary-searches the sorted definition array.
     *
     * @param name the validated exact name
     * @return the matching index, or {@code -(insertion point) - 1}
     */
    private int search(@NotNull final String name) {
        int low = 0;
        int high = this.macros.length - 1;
        while (low <= high) {
            final int middle = (low + high) >>> 1;
            final int comparison = this.macros[middle].name().compareTo(name);
            if (comparison < 0) {
                low = middle + 1;
            } else if (comparison > 0) {
                high = middle - 1;
            } else {
                return middle;
            }
        }
        return -low - 1;
    }

    /**
     * Validates one table lookup name.
     *
     * @param name the candidate name
     * @param parameter the parameter named by a failure
     * @return the non-empty name
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is empty
     */
    @NotNull
    private static String requireName(@NotNull final String name, @NotNull final String parameter) {
        Objects.requireNonNull(name, parameter);
        if (name.isEmpty()) {
            throw new IllegalArgumentException(parameter + " must not be empty");
        }
        return name;
    }

    /**
     * Bounds a displayed name without splitting a surrogate pair.
     *
     * @param value the complete name
     * @return the name or a 64-unit prefix with an ellipsis
     */
    @NotNull
    private static String bounded(@NotNull final String value) {
        if (value.length() <= 64) {
            return value;
        }
        final int end = Character.isHighSurrogate(value.charAt(63)) ? 63 : 64;
        return value.substring(0, end) + "...";
    }
}
