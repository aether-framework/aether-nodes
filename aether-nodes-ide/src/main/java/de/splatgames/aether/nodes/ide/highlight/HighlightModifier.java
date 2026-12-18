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

package de.splatgames.aether.nodes.ide.highlight;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Identifies an orthogonal property of a highlight token.
 *
 * <p>Modifiers are the ten standard singleton values. Their stable bit positions form the mask carried by
 * {@link HighlightToken}; custom modifier values are intentionally unsupported.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable singletons and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HighlightToken#modifiers()
 */
public final class HighlightModifier {

    /**
     * Marks a declaration site, using bit 0.
     */
    @NotNull
    public static final HighlightModifier DECLARATION = new HighlightModifier("declaration", 0);

    /**
     * Marks a definition site, using bit 1.
     */
    @NotNull
    public static final HighlightModifier DEFINITION = new HighlightModifier("definition", 1);

    /**
     * Marks a read-only value, using bit 2.
     */
    @NotNull
    public static final HighlightModifier READONLY = new HighlightModifier("readonly", 2);

    /**
     * Marks a static member, using bit 3.
     */
    @NotNull
    public static final HighlightModifier STATIC = new HighlightModifier("static", 3);

    /**
     * Marks a deprecated construct, using bit 4.
     */
    @NotNull
    public static final HighlightModifier DEPRECATED = new HighlightModifier("deprecated", 4);

    /**
     * Marks an abstract declaration, using bit 5.
     */
    @NotNull
    public static final HighlightModifier ABSTRACT = new HighlightModifier("abstract", 5);

    /**
     * Marks asynchronous code, using bit 6.
     */
    @NotNull
    public static final HighlightModifier ASYNC = new HighlightModifier("async", 6);

    /**
     * Marks a write or mutation, using bit 7.
     */
    @NotNull
    public static final HighlightModifier MODIFICATION = new HighlightModifier("modification", 7);

    /**
     * Marks documentation text, using bit 8.
     */
    @NotNull
    public static final HighlightModifier DOCUMENTATION = new HighlightModifier("documentation", 8);

    /**
     * Marks a symbol supplied by the default library, using bit 9.
     */
    @NotNull
    public static final HighlightModifier DEFAULT_LIBRARY = new HighlightModifier("defaultLibrary", 9);

    /**
     * Mask containing every bit a highlight token may carry.
     */
    public static final int ALL_MASK = 0x3FF;

    /**
     * Standard modifiers in ascending bit order.
     */
    @NotNull
    private static final List<HighlightModifier> STANDARD = List.of(
            DECLARATION, DEFINITION, READONLY, STATIC, DEPRECATED, ABSTRACT, ASYNC, MODIFICATION, DOCUMENTATION,
            DEFAULT_LIBRARY);

    /**
     * Stable wire name.
     */
    @NotNull
    private final String name;

    /**
     * Stable bit position.
     */
    private final int bit;

    /**
     * Creates one standard singleton.
     *
     * @param name the stable wire name
     * @param bit the assigned bit position
     */
    private HighlightModifier(@NotNull final String name, final int bit) {
        this.name = name;
        this.bit = bit;
    }

    /**
     * Returns all standard modifiers in ascending bit order.
     *
     * @return the immutable ten-element modifier list
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public static List<HighlightModifier> standard() {
        return STANDARD;
    }

    /**
     * Combines modifier singletons into one token mask.
     *
     * @param modifiers the modifiers to combine; an empty array produces zero
     * @return the bitwise union of the modifiers' masks
     * @throws NullPointerException if the array or an element is {@code null}
     */
    public static int combine(@NotNull final HighlightModifier... modifiers) {
        Objects.requireNonNull(modifiers, "modifiers");
        int result = 0;
        for (int index = 0; index < modifiers.length; index++) {
            result |= Objects.requireNonNull(modifiers[index], "modifiers[" + index + "]").mask();
        }
        return result;
    }

    /**
     * Returns the stable wire name.
     *
     * @return the modifier name
     */
    @NotNull
    @Contract(pure = true)
    public String name() {
        return this.name;
    }

    /**
     * Returns the stable bit position.
     *
     * @return a value from 0 through 9
     */
    @Contract(pure = true)
    public @Range(from = 0, to = 31) int bit() {
        return this.bit;
    }

    /**
     * Returns the single-bit mask for the modifier.
     *
     * @return {@code 1 << bit()}
     */
    @Contract(pure = true)
    public int mask() {
        return 1 << this.bit;
    }

    /**
     * Preserves singleton identity equality explicitly for the paired hash override.
     *
     * @param other the candidate value
     * @return {@code true} only for the same singleton instance
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return super.equals(other);
    }

    /**
     * Returns a deterministic hash independent of object identity.
     *
     * @return the stable bit position
     */
    @Override
    public int hashCode() {
        return this.bit;
    }

    /**
     * Returns a bounded modifier description.
     *
     * @return the stable modifier name
     */
    @NotNull
    @Override
    public String toString() {
        return "HighlightModifier[" + this.name + "]";
    }
}
