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

package de.splatgames.aether.nodes.preprocess.text;

import de.splatgames.aether.nodes.preprocess.text.internal.TextNames;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Stores immutable text-macro definitions sorted by their exact names.
 *
 * <p>{@link #find(String)} uses binary search in logarithmic time. {@link #with(TextMacro)} and
 * {@link #without(String)} copy an array and therefore cost linear time; bulk construction should use
 * {@link #of(Iterable)}, which sorts once in {@code O(n log n)} time. Names and macro lists use
 * {@link String#compareTo(String)} order.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. The table does not make mutable procedural macro implementations safe; a
 * shared implementation remains responsible for its own state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TextPreprocessor#run(de.splatgames.aether.nodes.preprocess.PreprocessRequest, TextMacroTable)
 */
public final class TextMacroTable {

    /**
     * Stores the shared empty table.
     */
    private static final TextMacroTable EMPTY = new TextMacroTable(new TextMacro[0]);

    /**
     * Sorts macros by their validated exact names.
     */
    @NotNull
    private static final Comparator<TextMacro> BY_NAME = Comparator.comparing(TextMacro::name);

    /**
     * Stores definitions in strictly ascending name order.
     */
    @NotNull
    private final TextMacro[] macros;

    /**
     * Stores an owned sorted definition array.
     *
     * @param macros the owned array in strictly ascending name order
     */
    private TextMacroTable(@NotNull final TextMacro[] macros) {
        this.macros = macros;
    }

    /**
     * Returns the shared empty table.
     *
     * @return one immutable table with no definitions
     */
    @NotNull
    @Contract(pure = true)
    public static TextMacroTable empty() {
        return EMPTY;
    }

    /**
     * Copies, validates, sorts, and stores an iterable of macros.
     *
     * @param macros the definitions to bulk-load in any order
     * @return a new sorted table, including a new empty table for empty input
     * @throws NullPointerException if {@code macros}, a macro, or a macro name is {@code null}
     * @throws IllegalArgumentException if a macro name is invalid or repeated
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static TextMacroTable of(@NotNull final Iterable<? extends TextMacro> macros) {
        Objects.requireNonNull(macros, "macros");
        final ArrayList<TextMacro> copied = new ArrayList<>();
        for (final TextMacro macro : macros) {
            final TextMacro checked = Objects.requireNonNull(macro, "macro");
            TextNames.requireMacroName("macro.name", checked.name());
            copied.add(checked);
        }
        if (copied.isEmpty()) {
            return new TextMacroTable(new TextMacro[0]);
        }
        copied.sort(BY_NAME);
        for (int index = 1; index < copied.size(); index++) {
            if (copied.get(index - 1).name().equals(copied.get(index).name())) {
                throw new IllegalArgumentException("duplicate macro name: " + copied.get(index).name());
            }
        }
        return new TextMacroTable(copied.toArray(TextMacro[]::new));
    }

    /**
     * Finds a macro by exact case-sensitive name.
     *
     * @param name the valid macro name
     * @return the stored definition, or {@code null} when absent
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is invalid
     */
    @Nullable
    @Contract(pure = true)
    public TextMacro find(@NotNull final String name) {
        final String checked = TextNames.requireMacroName("name", name);
        final int index = this.search(checked);
        return index >= 0 ? this.macros[index] : null;
    }

    /**
     * Returns an independent table that defines or replaces one macro.
     *
     * <p>A new table is returned even when the stored macro compares equal to {@code macro}.
     *
     * @param macro the definition to add or replace
     * @return a new sorted table
     * @throws NullPointerException if {@code macro} or its name is {@code null}
     * @throws IllegalArgumentException if the reported name is invalid
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public TextMacroTable with(@NotNull final TextMacro macro) {
        final TextMacro checked = Objects.requireNonNull(macro, "macro");
        final String name = TextNames.requireMacroName("macro.name", checked.name());
        final int found = this.search(name);
        if (found >= 0) {
            final TextMacro[] copy = this.macros.clone();
            copy[found] = checked;
            return new TextMacroTable(copy);
        }
        final int insertion = -found - 1;
        final TextMacro[] copy = new TextMacro[this.macros.length + 1];
        System.arraycopy(this.macros, 0, copy, 0, insertion);
        copy[insertion] = checked;
        System.arraycopy(this.macros, insertion, copy, insertion + 1, this.macros.length - insertion);
        return new TextMacroTable(copy);
    }

    /**
     * Returns a table without one exact macro name.
     *
     * @param name the valid macro name to remove
     * @return {@code this} when absent, otherwise a new table
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is invalid
     */
    @NotNull
    @Contract(pure = true)
    public TextMacroTable without(@NotNull final String name) {
        final String checked = TextNames.requireMacroName("name", name);
        final int found = this.search(checked);
        if (found < 0) {
            return this;
        }
        if (this.macros.length == 1) {
            return EMPTY;
        }
        final TextMacro[] copy = new TextMacro[this.macros.length - 1];
        System.arraycopy(this.macros, 0, copy, 0, found);
        System.arraycopy(this.macros, found + 1, copy, found, this.macros.length - found - 1);
        return new TextMacroTable(copy);
    }

    /**
     * Returns names in exact sort order.
     *
     * @return a newly copied unmodifiable sorted list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<String> names() {
        final ArrayList<String> names = new ArrayList<>(this.macros.length);
        for (final TextMacro macro : this.macros) {
            names.add(macro.name());
        }
        return List.copyOf(names);
    }

    /**
     * Returns definitions in exact name sort order.
     *
     * @return a newly copied unmodifiable sorted list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<TextMacro> macros() {
        return List.copyOf(Arrays.asList(this.macros.clone()));
    }

    /**
     * Returns the number of definitions.
     *
     * @return the non-negative table size
     */
    @Contract(pure = true)
    public int size() {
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
        if (!(other instanceof TextMacroTable table) || this.macros.length != table.macros.length) {
            return false;
        }
        for (int index = 0; index < this.macros.length; index++) {
            final TextMacro left = this.macros[index];
            final TextMacro right = table.macros[index];
            if (!left.name().equals(right.name()) || !left.equals(right)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Hashes stable macro data without relying on procedural implementation identity hashes.
     *
     * @return a deterministic hash consistent with equality
     */
    @Override
    public int hashCode() {
        int result = 1;
        for (final TextMacro macro : this.macros) {
            final int macroHash = macro instanceof TemplateTextMacro template
                    ? template.hashCode()
                    : macro.name().hashCode();
            result = 31 * result + macroHash;
        }
        return result;
    }

    /**
     * Returns a bounded summary listing at most 16 truncated names.
     *
     * @return the table size and a bounded name prefix
     */
    @NotNull
    @Override
    public String toString() {
        final StringBuilder result = new StringBuilder("TextMacroTable[size=")
                .append(this.macros.length)
                .append(", names=[");
        final int shown = Math.min(this.macros.length, 16);
        for (int index = 0; index < shown; index++) {
            if (index > 0) {
                result.append(", ");
            }
            result.append(truncate(this.macros[index].name()));
        }
        if (shown < this.macros.length) {
            result.append(", ...");
        }
        return result.append("]]").toString();
    }

    /**
     * Binary-searches the sorted array.
     *
     * @param name the validated exact macro name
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
     * Bounds one displayed name without splitting a surrogate pair.
     *
     * @param value the complete name
     * @return the value or a 64-unit prefix plus an ellipsis
     */
    @NotNull
    private static String truncate(@NotNull final String value) {
        if (value.length() <= 64) {
            return value;
        }
        int end = 64;
        if (Character.isHighSurrogate(value.charAt(end - 1))) {
            end--;
        }
        return value.substring(0, end) + "...";
    }
}
