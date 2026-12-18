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

package de.splatgames.aether.nodes.analysis.lattice;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Represents a flat lattice with no information, one known value or conflicting information.
 *
 * <p>{@link Bottom} is the least element, each {@link Known} value is incomparable with every unequal known value, and
 * {@link Top} is the greatest element. Value comparison uses {@link Object#equals(Object)} exactly; for example,
 * {@link Double} values distinguish positive and negative zero while equal NaN values remain equal.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=analysisFlatLattice :
 * final Lattice<Flat<Integer>> lattice = Flat.lattice();
 * final Flat<Integer> joined = lattice.join(Flat.known(1), Flat.known(2));
 * final Flat<Integer> met = lattice.meet(Flat.known(1), Flat.known(2));
 * final String answer = (joined instanceof Flat.Top<Integer> ? "top" : "other")
 *         + "/" + (met instanceof Flat.Bottom<Integer> ? "bottom" : "other");
 * }
 * <!-- @formatter:on -->
 *
 * <p>Values have structural equality. Bottom and top compare equal across generic type arguments and use distinct
 * deterministic literal hashes. Instances are immutable and thread-safe when known values are immutable and
 * thread-safe. The lattice returned by {@link #lattice()} is stateless, shared and thread-safe under the same
 * condition.
 *
 * @param <T> the known value type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Lattice
 */
public sealed interface Flat<T> permits Flat.Bottom, Flat.Known, Flat.Top {

    /**
     * Creates the least flat-lattice element.
     *
     * @param <T> the known value type
     * @return a bottom value equal to every other bottom value
     */
    @NotNull
    @Contract(pure = true)
    static <T> Flat<T> bottom() {
        return new Bottom<>();
    }

    /**
     * Creates an element carrying one known value.
     *
     * @param <T> the known value type
     * @param value the non-null known value
     * @return a new known element
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static <T> Flat<T> known(@NotNull final T value) {
        return new Known<>(Objects.requireNonNull(value, "value"));
    }

    /**
     * Creates the greatest flat-lattice element.
     *
     * @param <T> the known value type
     * @return a top value equal to every other top value
     */
    @NotNull
    @Contract(pure = true)
    static <T> Flat<T> top() {
        return new Top<>();
    }

    /**
     * Returns the shared flat-lattice operations.
     *
     * @param <T> the known value type
     * @return an immutable stateless lattice
     */
    @NotNull
    @Contract(pure = true)
    @SuppressWarnings("unchecked")
    static <T> Lattice<Flat<T>> lattice() {
        return (Lattice<Flat<T>>) (Lattice<?>) FlatLattice.INSTANCE;
    }

    /**
     * Represents no information or an unreached analysis state.
     *
     * @param <T> the known value type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Bottom<T>() implements Flat<T> {

        /**
         * Stable hash distinct from both an empty record and {@link Top}.
         */
        private static final int HASH = 0x0B07_7031;

        /**
         * Compares equal to every bottom value regardless of its generic argument.
         *
         * @param other the value to compare
         * @return {@code true} exactly for another {@link Bottom}
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return other instanceof Bottom<?>;
        }

        /**
         * Returns the deterministic bottom discriminator.
         *
         * @return {@value #HASH}
         */
        @Override
        public int hashCode() {
            return HASH;
        }
    }

    /**
     * Represents exactly one known analysis value.
     *
     * @param <T> the known value type
     * @param value the non-null known value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Known<T>(@NotNull T value) implements Flat<T> {

        /**
         * Validates that a known element actually carries a value.
         *
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Known {
            Objects.requireNonNull(value, "value");
        }
    }

    /**
     * Represents conflicting or maximally imprecise information.
     *
     * @param <T> the known value type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Top<T>() implements Flat<T> {

        /**
         * Stable hash distinct from both an empty record and {@link Bottom}.
         */
        private static final int HASH = 0x7090_0070;

        /**
         * Compares equal to every top value regardless of its generic argument.
         *
         * @param other the value to compare
         * @return {@code true} exactly for another {@link Top}
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return other instanceof Top<?>;
        }

        /**
         * Returns the deterministic top discriminator.
         *
         * @return {@value #HASH}
         */
        @Override
        public int hashCode() {
            return HASH;
        }
    }
}
