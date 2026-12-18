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

package de.splatgames.aether.nodes.ide.structure;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Identifies the purpose of a foldable source range.
 *
 * <p>{@link #COMMENT}, {@link #IMPORTS} and {@link #REGION} correspond to standard named folding categories.
 * {@link #OTHER} represents an unclassified fold and protocol adapters omit a kind for it. Languages can create custom
 * values with {@link #of(String)}.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FoldingRange
 */
public final class FoldingKind {

    /**
     * A comment block.
     */
    @NotNull
    public static final FoldingKind COMMENT = new FoldingKind("comment", true);

    /**
     * A group of imports or includes.
     */
    @NotNull
    public static final FoldingKind IMPORTS = new FoldingKind("imports", true);

    /**
     * A named source region.
     */
    @NotNull
    public static final FoldingKind REGION = new FoldingKind("region", true);

    /**
     * An unclassified fold that protocol adapters send without a kind.
     */
    @NotNull
    public static final FoldingKind OTHER = new FoldingKind("other", true);

    /**
     * Stable category name.
     */
    @NotNull
    private final String name;

    /**
     * Whether the value is one of the four framework constants.
     */
    private final boolean standard;

    /**
     * Creates one validated value.
     *
     * @param name the valid category name
     * @param standard whether the value is a framework constant
     */
    private FoldingKind(@NotNull final String name, final boolean standard) {
        this.name = name;
        this.standard = standard;
    }

    /**
     * Returns a standard constant or creates a custom category.
     *
     * <p>A name starts with an ASCII letter, continues with ASCII letters or digits and has at most 64 UTF-16 units.
     *
     * @param name the category wire name
     * @return the corresponding constant for a standard name, otherwise a new custom value
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if the name does not match the category grammar
     */
    @NotNull
    public static FoldingKind of(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        if (!validName(name)) {
            throw new IllegalArgumentException("invalid folding kind name: " + bounded(name));
        }
        return switch (name) {
            case "comment" -> COMMENT;
            case "imports" -> IMPORTS;
            case "region" -> REGION;
            case "other" -> OTHER;
            default -> new FoldingKind(name, false);
        };
    }

    /**
     * Returns the stable category name.
     *
     * @return the ASCII category name
     */
    @NotNull
    @Contract(pure = true)
    public String name() {
        return this.name;
    }

    /**
     * Reports whether the value is one of the framework constants.
     *
     * @return {@code true} for comment, imports, region and other
     */
    @Contract(pure = true)
    public boolean isStandard() {
        return this.standard;
    }

    /**
     * Compares category names.
     *
     * @param other the candidate value
     * @return {@code true} when both values have the same name
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof FoldingKind kind && this.name.equals(kind.name);
    }

    /**
     * Returns the deterministic name hash.
     *
     * @return {@link String#hashCode()} of the category name
     */
    @Override
    public int hashCode() {
        return this.name.hashCode();
    }

    /**
     * Returns a bounded category description.
     *
     * @return the complete validated category name
     */
    @NotNull
    @Override
    public String toString() {
        return "FoldingKind[" + this.name + "]";
    }

    /**
     * Checks the restricted category grammar.
     *
     * @param value the candidate name
     * @return {@code true} when the value is valid
     */
    private static boolean validName(@NotNull final String value) {
        if (value.isEmpty() || value.length() > 64 || !asciiLetter(value.charAt(0))) {
            return false;
        }
        for (int index = 1; index < value.length(); index++) {
            final char character = value.charAt(index);
            if (!asciiLetter(character) && (character < '0' || character > '9')) {
                return false;
            }
        }
        return true;
    }

    /**
     * Checks one ASCII letter.
     *
     * @param character the character to inspect
     * @return {@code true} for an upper- or lower-case ASCII letter
     */
    private static boolean asciiLetter(final char character) {
        return character >= 'a' && character <= 'z' || character >= 'A' && character <= 'Z';
    }

    /**
     * Bounds an invalid value for an exception message.
     *
     * @param value the rejected value
     * @return at most 64 UTF-16 units, including a truncation marker
     */
    @NotNull
    private static String bounded(@NotNull final String value) {
        if (value.length() <= 64) {
            return value;
        }
        int end = 61;
        if (Character.isHighSurrogate(value.charAt(end - 1)) && Character.isLowSurrogate(value.charAt(end))) {
            end--;
        }
        return value.substring(0, end) + "...";
    }
}
