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

package de.splatgames.aether.nodes.wasm.debug;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Arrays;
import java.util.Objects;

/**
 * Maps strictly increasing unsigned outer indices to nested {@link NameMap} values.
 *
 * <p>Local, label and field names use this two-level shape. Entries preserve binary order and use parallel arrays.
 * Instances are immutable and thread-safe; builders are confined to one thread and consumed by {@link Builder#build()}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see NameMap
 */
public final class IndirectNameMap {

    /**
     * Shared empty map.
     */
    @NotNull
    private static final IndirectNameMap EMPTY = new IndirectNameMap(new int[0], new NameMap[0]);

    /**
     * Unsigned outer indices retained as raw 32-bit patterns.
     */
    private final int @NotNull [] indices;

    /**
     * Nested maps parallel to {@link #indices}.
     */
    private final NameMap @NotNull [] maps;

    /**
     * Creates one immutable map from exact-size arrays owned by the caller.
     *
     * @param indices the sorted unsigned index patterns
     * @param maps the parallel nested maps
     */
    private IndirectNameMap(@NotNull final int @NotNull [] indices, @NotNull final NameMap @NotNull [] maps) {
        this.indices = indices;
        this.maps = maps;
    }

    /**
     * Returns the shared empty indirect map.
     *
     * @return an immutable map containing no entries
     */
    @NotNull
    @Contract(pure = true)
    public static IndirectNameMap empty() {
        return EMPTY;
    }

    /**
     * Starts a mutable ordered indirect-map builder.
     *
     * @return a fresh builder confined to the calling thread
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns the number of outer entries.
     *
     * @return the outer entry count
     */
    @Contract(pure = true)
    public int size() {
        return this.indices.length;
    }

    /**
     * Reports whether no outer entries are present.
     *
     * @return {@code true} when {@link #size()} is zero
     */
    @Contract(pure = true)
    public boolean isEmpty() {
        return this.indices.length == 0;
    }

    /**
     * Returns one entry's unsigned outer index.
     *
     * @param position the zero-based entry position
     * @return the index from zero through 4,294,967,295
     * @throws IndexOutOfBoundsException if {@code position} is outside the map
     */
    @Contract(pure = true)
    public long index(final int position) {
        return Integer.toUnsignedLong(this.indices[position]);
    }

    /**
     * Returns one entry's nested names.
     *
     * @param position the zero-based entry position
     * @return the immutable nested map at that position
     * @throws IndexOutOfBoundsException if {@code position} is outside the map
     */
    @NotNull
    @Contract(pure = true)
    public NameMap names(final int position) {
        return this.maps[position];
    }

    /**
     * Finds the nested map assigned to an unsigned outer index.
     *
     * @param index the candidate outer index
     * @return the matching map, or {@code null} when absent or outside the unsigned 32-bit range
     */
    @Nullable
    @Contract(pure = true)
    public NameMap find(final long index) {
        if (index < 0 || index > 0xFFFF_FFFFL) {
            return null;
        }
        int low = 0;
        int high = this.indices.length - 1;
        while (low <= high) {
            final int middle = (low + high) >>> 1;
            final int comparison = Integer.compareUnsigned(this.indices[middle], (int) index);
            if (comparison < 0) {
                low = middle + 1;
            } else if (comparison > 0) {
                high = middle - 1;
            } else {
                return this.maps[middle];
            }
        }
        return null;
    }

    /**
     * Compares ordered outer entries and nested maps structurally.
     *
     * @param other the candidate value
     * @return {@code true} for another indirect map with equal entries in the same order
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof IndirectNameMap map
                && Arrays.equals(this.indices, map.indices)
                && Arrays.equals(this.maps, map.maps);
    }

    /**
     * Returns a deterministic hash over every outer and nested entry.
     *
     * @return the combined array hash
     */
    @Override
    public int hashCode() {
        return 31 * Arrays.hashCode(this.indices) + Arrays.hashCode(this.maps);
    }

    /**
     * Returns at most eight outer entries followed by an omitted-entry count.
     *
     * @return a bounded ordered map description
     */
    @NotNull
    @Override
    public String toString() {
        final StringBuilder result = new StringBuilder("IndirectNameMap[");
        final int shown = Math.min(this.indices.length, 8);
        for (int index = 0; index < shown; index++) {
            if (index != 0) {
                result.append(", ");
            }
            result.append(Integer.toUnsignedLong(this.indices[index])).append('=');
            NameMap.appendLimited(result, this.maps[index].toString(), 252);
            if (result.length() >= 252) {
                break;
            }
        }
        if (shown < this.indices.length && result.length() < 232) {
            if (shown != 0) {
                result.append(", ");
            }
            result.append("... (").append(this.indices.length).append(" entries)");
        }
        if (result.length() >= 256) {
            result.setLength(252);
            result.append("...");
        }
        return result.append(']').toString();
    }

    /**
     * Builds an ordered {@link IndirectNameMap} without per-entry wrapper objects.
     *
     * <p>Indices must be added in strictly increasing unsigned order. The builder is confined to one thread and can be
     * consumed exactly once.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see IndirectNameMap#builder()
     */
    public static final class Builder {

        /**
         * Initial capacity for ordinary small maps.
         */
        private static final int INITIAL_CAPACITY = 8;

        /**
         * Mutable unsigned outer index patterns.
         */
        private int @NotNull [] indices = new int[INITIAL_CAPACITY];

        /**
         * Mutable nested maps parallel to {@link #indices}.
         */
        private NameMap @NotNull [] maps = new NameMap[INITIAL_CAPACITY];

        /**
         * Number of initialized entries.
         */
        private int size;

        /**
         * Whether {@link #build()} has consumed this builder.
         */
        private boolean built;

        /**
         * Creates an empty builder.
         */
        private Builder() {
        }

        /**
         * Appends one outer entry in strictly increasing unsigned-index order.
         *
         * @param index the unsigned outer index from zero through 4,294,967,295
         * @param names the immutable nested names
         * @return this builder
         * @throws NullPointerException if {@code names} is {@code null}
         * @throws IllegalArgumentException if {@code index} is out of range or does not follow the previous index
         * @throws IllegalStateException if the builder was already consumed
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder add(@Range(from = 0, to = 4_294_967_295L) final long index, @NotNull final NameMap names) {
            checkOpen();
            Objects.requireNonNull(names, "names");
            if (index < 0 || index > 0xFFFF_FFFFL) {
                throw new IllegalArgumentException("indirect name index must be between 0 and 4294967295: " + index);
            }
            if (this.size != 0) {
                final long previous = Integer.toUnsignedLong(this.indices[this.size - 1]);
                if (index <= previous) {
                    throw new IllegalArgumentException(
                            "indirect name index must be greater than previous index " + previous + ": " + index);
                }
            }
            ensureCapacity();
            this.indices[this.size] = (int) index;
            this.maps[this.size] = names;
            this.size++;
            return this;
        }

        /**
         * Consumes the builder and returns an immutable exact-size map.
         *
         * @return a new exact-size map, including when no entry was added
         * @throws IllegalStateException if the builder was already consumed
         */
        @NotNull
        @Contract("-> new")
        public IndirectNameMap build() {
            checkOpen();
            this.built = true;
            return new IndirectNameMap(Arrays.copyOf(this.indices, this.size), Arrays.copyOf(this.maps, this.size));
        }

        /**
         * Rejects operations after the terminal build call.
         *
         * @throws IllegalStateException if this builder is consumed
         */
        private void checkOpen() {
            if (this.built) {
                throw new IllegalStateException("indirect name map builder was already built");
            }
        }

        /**
         * Grows both arrays geometrically when the next entry would not fit.
         */
        private void ensureCapacity() {
            if (this.size < this.indices.length) {
                return;
            }
            final int capacity = this.indices.length * 2;
            this.indices = Arrays.copyOf(this.indices, capacity);
            this.maps = Arrays.copyOf(this.maps, capacity);
        }
    }
}
