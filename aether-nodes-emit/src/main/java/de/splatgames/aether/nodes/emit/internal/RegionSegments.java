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

package de.splatgames.aether.nodes.emit.internal;

import de.splatgames.aether.nodes.emit.Mapping;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Flattens properly nested mappings into maximal runs of one innermost mapping.
 *
 * <p>Empty mappings are deliberately absent because they cover no generated offset. Runs partition the complete text,
 * including unmapped gaps whose mapping index is {@code -1}. Construction sweeps already sorted mappings with an
 * explicit stack, so arbitrarily deep region nesting does not consume the Java call stack.
 *
 * <p>The type is an implementation detail shared by generated-map queries and export formats. Construction is linear in
 * the mapping count; lookup is logarithmic in the run count.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class RegionSegments {

    /**
     * Start offset of every non-empty run.
     */
    @NotNull
    private final int[] offsets;

    /**
     * Mapping-list index for every run, or {@code -1} for an unmapped run.
     */
    @NotNull
    private final int[] mappings;

    /**
     * Exclusive end of the final run.
     */
    private final int textLength;

    /**
     * Retains compact arrays produced by the sweep.
     *
     * @param offsets the strictly increasing run starts
     * @param mappings one mapping index per run
     * @param textLength the generated text length
     */
    private RegionSegments(@NotNull final int[] offsets, @NotNull final int[] mappings, final int textLength) {
        this.offsets = offsets;
        this.mappings = mappings;
        this.textLength = textLength;
    }

    /**
     * Flattens a sorted, properly nested mapping list.
     *
     * <p>The expected order is generated start ascending, end descending and nesting ascending. Every mapping end must
     * not exceed {@code textLength}. The caller retains responsibility for establishing proper nesting.
     *
     * @param sortedMappings mappings in generated-range order
     * @param textLength the non-negative generated text length
     * @return a new flattened run table, empty only when {@code textLength} is zero
     * @throws NullPointerException if {@code sortedMappings} or an element is {@code null}
     * @throws IllegalArgumentException if {@code textLength} is negative or a mapping exceeds the text
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static RegionSegments of(@NotNull final List<Mapping> sortedMappings,
                                    @Range(from = 0, to = Integer.MAX_VALUE) final int textLength) {
        Objects.requireNonNull(sortedMappings, "sortedMappings");
        if (textLength < 0) {
            throw new IllegalArgumentException("textLength must not be negative: " + textLength);
        }
        if (textLength == 0) {
            for (final Mapping mapping : sortedMappings) {
                final Mapping checked = Objects.requireNonNull(mapping, "sortedMappings element");
                if (checked.end() > 0) {
                    throw new IllegalArgumentException("mapping end exceeds text length: " + checked.end());
                }
            }
            return new RegionSegments(new int[0], new int[0], 0);
        }

        final Builder builder = new Builder(textLength);
        int[] stack = new int[Math.min(Math.max(sortedMappings.size(), 1), 16)];
        int stackSize = 0;
        int previousStart = -1;
        int previousEnd = Integer.MAX_VALUE;
        for (int index = 0; index < sortedMappings.size(); index++) {
            final Mapping mapping = Objects.requireNonNull(sortedMappings.get(index), "sortedMappings element");
            if (mapping.end() > textLength) {
                throw new IllegalArgumentException("mapping end exceeds text length: " + mapping.end());
            }
            if (mapping.start() < previousStart
                    || (mapping.start() == previousStart && mapping.end() > previousEnd)) {
                throw new IllegalArgumentException("mappings are not in generated-range order at index " + index);
            }
            previousStart = mapping.start();
            previousEnd = mapping.end();
            if (mapping.isEmpty()) {
                continue;
            }
            while (stackSize > 0
                    && sortedMappings.get(stack[stackSize - 1]).end() <= mapping.start()) {
                final Mapping ended = sortedMappings.get(stack[--stackSize]);
                builder.record(ended.end(), stackSize == 0 ? -1 : stack[stackSize - 1]);
            }
            if (stackSize > 0) {
                final Mapping enclosing = sortedMappings.get(stack[stackSize - 1]);
                if (mapping.end() > enclosing.end()) {
                    throw new IllegalArgumentException("mappings overlap without nesting at index " + index);
                }
            }
            builder.record(mapping.start(), index);
            if (stackSize == stack.length) {
                stack = Arrays.copyOf(stack, grow(stack.length));
            }
            stack[stackSize++] = index;
        }
        while (stackSize > 0) {
            final Mapping ended = sortedMappings.get(stack[--stackSize]);
            builder.record(ended.end(), stackSize == 0 ? -1 : stack[stackSize - 1]);
        }
        return builder.finish();
    }

    /**
     * Returns the number of non-empty runs.
     *
     * @return zero only for empty generated text
     */
    @Contract(pure = true)
    public int size() {
        return this.offsets.length;
    }

    /**
     * Returns a run's inclusive generated offset.
     *
     * @param run the run index
     * @return the run start
     * @throws IndexOutOfBoundsException if {@code run} is outside {@code [0, size())}
     */
    @Contract(pure = true)
    public int offset(final int run) {
        Objects.checkIndex(run, this.offsets.length);
        return this.offsets[run];
    }

    /**
     * Returns a run's exclusive generated offset.
     *
     * @param run the run index
     * @return the following run's start, or the complete text length for the final run
     * @throws IndexOutOfBoundsException if {@code run} is outside {@code [0, size())}
     */
    @Contract(pure = true)
    public int end(final int run) {
        Objects.checkIndex(run, this.offsets.length);
        return run + 1 < this.offsets.length ? this.offsets[run + 1] : this.textLength;
    }

    /**
     * Returns the sorted mapping-list index active for a run.
     *
     * @param run the run index
     * @return a non-negative mapping index, or {@code -1} for an unmapped run
     * @throws IndexOutOfBoundsException if {@code run} is outside {@code [0, size())}
     */
    @Contract(pure = true)
    public int mapping(final int run) {
        Objects.checkIndex(run, this.mappings.length);
        return this.mappings[run];
    }

    /**
     * Finds the run containing a generated offset.
     *
     * @param offset the generated offset; any {@code int} is accepted
     * @return the containing run, or {@code -1} outside {@code [0, textLength)}
     */
    @Contract(pure = true)
    public int find(final int offset) {
        if (offset < 0 || offset >= this.textLength) {
            return -1;
        }
        final int found = Arrays.binarySearch(this.offsets, offset);
        return found >= 0 ? found : -found - 2;
    }

    /**
     * Computes a doubled array capacity without exceeding the JDK soft maximum.
     *
     * <p>This calculation mirrors the mapped-region capacity rule in
     * {@link de.splatgames.aether.nodes.emit.CodeWriter}.
     *
     * @param current the positive current capacity
     * @return a larger capacity
     * @throws OutOfMemoryError if no larger reliable array is available
     */
    private static int grow(final int current) {
        final int maximum = Integer.MAX_VALUE - 8;
        if (current >= maximum) {
            throw new OutOfMemoryError("region segment table exceeds the JVM soft array-length limit");
        }
        return current > maximum / 2 ? maximum : current * 2;
    }

    /**
     * Records and coalesces run transitions during the mapping sweep.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Builder {

        /**
         * Complete generated text length.
         */
        private final int textLength;

        /**
         * Growing run-start buffer.
         */
        @NotNull
        private int[] offsets = new int[16];

        /**
         * Growing mapping-index buffer.
         */
        @NotNull
        private int[] mappings = new int[16];

        /**
         * Number of retained run transitions.
         */
        private int size = 1;

        /**
         * Starts with one unmapped run at offset zero.
         *
         * @param textLength the positive generated text length
         */
        private Builder(final int textLength) {
            this.textLength = textLength;
            this.mappings[0] = -1;
        }

        /**
         * Records one state change, replacing transitions at the same offset and merging equal neighbors.
         *
         * @param offset the transition offset
         * @param mapping the new active mapping index, or {@code -1}
         */
        private void record(final int offset, final int mapping) {
            if (offset == this.textLength) {
                return;
            }
            if (this.offsets[this.size - 1] == offset) {
                this.mappings[this.size - 1] = mapping;
                if (this.size > 1 && this.mappings[this.size - 2] == mapping) {
                    this.size--;
                }
                return;
            }
            if (this.mappings[this.size - 1] == mapping) {
                return;
            }
            if (this.size == this.offsets.length) {
                final int capacity = grow(this.offsets.length);
                this.offsets = Arrays.copyOf(this.offsets, capacity);
                this.mappings = Arrays.copyOf(this.mappings, capacity);
            }
            this.offsets[this.size] = offset;
            this.mappings[this.size] = mapping;
            this.size++;
        }

        /**
         * Trims buffers into the immutable result.
         *
         * @return a new compact run table
         */
        @NotNull
        private RegionSegments finish() {
            return new RegionSegments(
                    Arrays.copyOf(this.offsets, this.size),
                    Arrays.copyOf(this.mappings, this.size),
                    this.textLength);
        }
    }
}
