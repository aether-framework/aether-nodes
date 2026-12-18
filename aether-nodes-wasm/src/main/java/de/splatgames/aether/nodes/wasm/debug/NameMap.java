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
 * Maps strictly increasing unsigned WebAssembly indices to symbolic names.
 *
 * <p>Entries preserve binary order and use compact parallel arrays. {@link #find(long)} uses binary search and returns
 * {@code null} for an absent or out-of-range index. Instances are immutable and thread-safe; a {@link Builder} is
 * confined to one thread and becomes unusable after {@link Builder#build()}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see IndirectNameMap
 */
public final class NameMap {

    /**
     * Maximum length of public debug summaries.
     */
    private static final int MAX_SUMMARY_LENGTH = 256;

    /**
     * Shared empty map.
     */
    @NotNull
    private static final NameMap EMPTY = new NameMap(new int[0], new String[0]);

    /**
     * Unsigned indices retained as raw 32-bit patterns.
     */
    private final int @NotNull [] indices;

    /**
     * Names parallel to {@link #indices}.
     */
    private final String @NotNull [] names;

    /**
     * Creates one immutable map from exact-size arrays owned by the caller.
     *
     * @param indices the sorted unsigned index patterns
     * @param names the parallel names
     */
    private NameMap(@NotNull final int @NotNull [] indices, @NotNull final String @NotNull [] names) {
        this.indices = indices;
        this.names = names;
    }

    /**
     * Returns the shared empty name map.
     *
     * @return an immutable map containing no entries
     */
    @NotNull
    @Contract(pure = true)
    public static NameMap empty() {
        return EMPTY;
    }

    /**
     * Starts a mutable, ordered name-map builder.
     *
     * @return a fresh builder confined to the calling thread
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns the number of name entries.
     *
     * @return the entry count
     */
    @Contract(pure = true)
    public int size() {
        return this.indices.length;
    }

    /**
     * Reports whether no entries are present.
     *
     * @return {@code true} when {@link #size()} is zero
     */
    @Contract(pure = true)
    public boolean isEmpty() {
        return this.indices.length == 0;
    }

    /**
     * Returns one entry's unsigned index.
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
     * Returns one entry's exact decoded name.
     *
     * @param position the zero-based entry position
     * @return the non-null name at that position
     * @throws IndexOutOfBoundsException if {@code position} is outside the map
     */
    @NotNull
    @Contract(pure = true)
    public String name(final int position) {
        return this.names[position];
    }

    /**
     * Finds the name assigned to an unsigned index.
     *
     * @param index the candidate index
     * @return the matching name, or {@code null} when absent or outside the unsigned 32-bit range
     */
    @Nullable
    @Contract(pure = true)
    public String find(final long index) {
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
                return this.names[middle];
            }
        }
        return null;
    }

    /**
     * Compares ordered index-name entries structurally.
     *
     * @param other the candidate value
     * @return {@code true} for another map with equal entries in the same order
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof NameMap map
                && Arrays.equals(this.indices, map.indices)
                && Arrays.equals(this.names, map.names);
    }

    /**
     * Returns a deterministic hash over every entry.
     *
     * @return the combined array hash
     */
    @Override
    public int hashCode() {
        return 31 * Arrays.hashCode(this.indices) + Arrays.hashCode(this.names);
    }

    /**
     * Returns at most eight entries followed by an omitted-entry count.
     *
     * @return a bounded ordered map description
     */
    @NotNull
    @Override
    public String toString() {
        final StringBuilder result = new StringBuilder("NameMap[");
        final int shown = Math.min(this.indices.length, 8);
        for (int index = 0; index < shown; index++) {
            if (index != 0) {
                result.append(", ");
            }
            result.append(Integer.toUnsignedLong(this.indices[index])).append('=');
            appendLimited(result, this.names[index], MAX_SUMMARY_LENGTH - 4);
            if (result.length() >= MAX_SUMMARY_LENGTH - 4) {
                break;
            }
        }
        if (shown < this.indices.length && result.length() < MAX_SUMMARY_LENGTH - 24) {
            if (shown != 0) {
                result.append(", ");
            }
            result.append("... (").append(this.indices.length).append(" entries)");
        }
        if (result.length() >= MAX_SUMMARY_LENGTH) {
            result.setLength(MAX_SUMMARY_LENGTH - 4);
            result.append("...");
        }
        return result.append(']').toString();
    }

    /**
     * Appends at most the available UTF-16 units from one untrusted debug name.
     *
     * @param target the bounded destination
     * @param text the source text
     * @param limit the exclusive destination length limit
     */
    static void appendLimited(@NotNull final StringBuilder target, @NotNull final String text, final int limit) {
        if (target.length() >= limit) {
            return;
        }
        final int available = limit - target.length();
        if (text.length() <= available) {
            target.append(text);
            return;
        }
        int end = available;
        if (end > 0 && Character.isHighSurrogate(text.charAt(end - 1))
                && end < text.length() && Character.isLowSurrogate(text.charAt(end))) {
            end--;
        }
        target.append(text, 0, end).append("...");
    }

    /**
     * Builds an ordered {@link NameMap} without per-entry object overhead.
     *
     * <p>Indices must be added in strictly increasing unsigned order. The builder is confined to one thread and can be
     * consumed exactly once.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see NameMap#builder()
     */
    public static final class Builder {

        /**
         * Initial capacity for ordinary small maps.
         */
        private static final int INITIAL_CAPACITY = 8;

        /**
         * Mutable unsigned index patterns.
         */
        private int @NotNull [] indices = new int[INITIAL_CAPACITY];

        /**
         * Mutable names parallel to {@link #indices}.
         */
        private String @NotNull [] names = new String[INITIAL_CAPACITY];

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
         * Appends one entry in strictly increasing unsigned-index order.
         *
         * @param index the unsigned index from zero through 4,294,967,295
         * @param name the exact symbolic name
         * @return this builder
         * @throws NullPointerException if {@code name} is {@code null}
         * @throws IllegalArgumentException if {@code index} is out of range or does not follow the previous index
         * @throws IllegalStateException if the builder was already consumed
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder add(@Range(from = 0, to = 4_294_967_295L) final long index, @NotNull final String name) {
            checkOpen();
            Objects.requireNonNull(name, "name");
            if (index < 0 || index > 0xFFFF_FFFFL) {
                throw new IllegalArgumentException("name index must be between 0 and 4294967295: " + index);
            }
            if (this.size != 0) {
                final long previous = Integer.toUnsignedLong(this.indices[this.size - 1]);
                if (index <= previous) {
                    throw new IllegalArgumentException(
                            "name index must be greater than previous index " + previous + ": " + index);
                }
            }
            ensureCapacity();
            this.indices[this.size] = (int) index;
            this.names[this.size] = name;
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
        public NameMap build() {
            checkOpen();
            this.built = true;
            return new NameMap(Arrays.copyOf(this.indices, this.size), Arrays.copyOf(this.names, this.size));
        }

        /**
         * Rejects operations after the terminal build call.
         *
         * @throws IllegalStateException if this builder is consumed
         */
        private void checkOpen() {
            if (this.built) {
                throw new IllegalStateException("name map builder was already built");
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
            this.names = Arrays.copyOf(this.names, capacity);
        }
    }
}
