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

package de.splatgames.aether.nodes.kit.config;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Orders a definition first by a coarse level and then by a signed normal-level value.
 *
 * <p>The total order is every {@link Level#DEFAULT} priority, then every {@link Level#NORMAL} priority ordered by its
 * signed value, then every {@link Level#FORCE} priority. Default and force priorities require a value of zero. Values
 * are
 * immutable and thread-safe, and natural ordering is consistent with equality.
 *
 * @param level the coarse priority level
 * @param value the signed value, required to be zero outside the normal level
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Definition#compareOrder(Definition)
 */
public record Priority(@NotNull Level level, int value) implements Comparable<Priority> {

    /**
     * The ordinary normal priority with value zero.
     */
    @NotNull
    public static final Priority NORMAL = new Priority(Level.NORMAL, 0);

    /**
     * The default-level priority, lower than every normal priority.
     */
    @NotNull
    public static final Priority LOWEST = new Priority(Level.DEFAULT, 0);

    /**
     * The force-level priority, greater than every normal priority.
     */
    @NotNull
    public static final Priority FORCE = new Priority(Level.FORCE, 0);

    /**
     * Validates and creates a priority.
     *
     * @throws NullPointerException if {@code level} is {@code null}
     * @throws IllegalArgumentException if {@code value} is nonzero for the default or force level
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Priority {
        Objects.requireNonNull(level, "level");
        if (value != 0 && level != Level.NORMAL) {
            throw new IllegalArgumentException("priority value must be 0 for level " + level + ", got " + value);
        }
    }

    /**
     * Creates a normal-level priority with the supplied signed value.
     *
     * @param value the signed normal-level value
     * @return a new normal priority
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    public static Priority of(final int value) {
        return new Priority(Level.NORMAL, value);
    }

    /**
     * Compares priorities by level declaration order and then signed normal value.
     *
     * @param other the priority to compare with
     * @return a negative value, zero, or a positive value as this priority is lower, equal, or greater
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Override
    @Contract(pure = true)
    public int compareTo(@NotNull final Priority other) {
        Objects.requireNonNull(other, "other");
        final int levelComparison = Integer.compare(this.level.ordinal(), other.level.ordinal());
        return levelComparison != 0 ? levelComparison : Integer.compare(this.value, other.value);
    }

    /**
     * Compares priorities by frozen level and signed value.
     *
     * @param other the candidate value
     * @return {@code true} when both priority components are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof final Priority priority
                && this.level == priority.level && this.value == priority.value;
    }

    /**
     * Returns a deterministic hash based on the frozen level declaration order and signed value.
     *
     * @return the structural priority hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return 31 * this.level.ordinal() + this.value;
    }

    /**
     * Returns a concise rendering used in definition and provenance text.
     *
     * @return {@code DEFAULT}, {@code FORCE}, or {@code NORMAL(value)}
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String toString() {
        return switch (this.level) {
            case DEFAULT -> "DEFAULT";
            case NORMAL -> "NORMAL(" + this.value + ")";
            case FORCE -> "FORCE";
        };
    }

    /**
     * Defines the frozen coarse ordering of configuration priorities.
     *
     * <p>The declaration order is the natural level order. Values are immutable and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Level {

        /**
         * Orders below every normal priority.
         */
        DEFAULT,

        /**
         * Uses the signed {@link Priority#value()} as a secondary key.
         */
        NORMAL,

        /**
         * Orders above every normal priority.
         */
        FORCE
    }
}
