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

package de.splatgames.aether.nodes.ide.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Answers for ascending pieces of a text whether they share a character with a range of a highlight filter.
 *
 * <p>The ranges are validated, sorted and merged once, in packed form. Because the highlighter visits its pieces in
 * document order, one index that only moves forward answers all questions in linear total time and without an
 * allocation. An instance therefore serves a single walk and is confined to its thread.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class UncolouredRanges {

    /**
     * Disjoint non-empty ranges in ascending order, packed by {@link TextRange#packed()}; only the first
     * {@link #size} entries are in use.
     */
    @NotNull
    private final long[] ranges;

    /**
     * Number of merged ranges.
     */
    private final int size;

    /**
     * Index of the first range that does not end at or before the start of the last piece asked about.
     */
    private int next;

    /**
     * Takes ownership of merged ranges.
     *
     * @param ranges the packed ascending ranges
     * @param size the number of entries in use
     */
    private UncolouredRanges(@NotNull final long[] ranges, final int size) {
        this.ranges = ranges;
        this.size = size;
    }

    /**
     * Creates the ranges of a language without a filter.
     *
     * @return ranges that no piece touches
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    static UncolouredRanges none() {
        return new UncolouredRanges(new long[0], 0);
    }

    /**
     * Validates, sorts and merges the result of a filter.
     *
     * @param provided the ranges in any order
     * @param textLength the length of the text they belong to
     * @param cancellation cancellation polled at most every 1,024 ranges
     * @return ranges for one ascending walk
     * @throws NullPointerException if {@code provided}, an element or {@code cancellation} is {@code null}
     * @throws IllegalArgumentException if a range ends beyond the text
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Contract("_, _, _ -> new")
    static UncolouredRanges of(@NotNull final List<TextRange> provided, final int textLength,
                               @NotNull final Cancellation cancellation) {
        final List<TextRange> copy = List.copyOf(Objects.requireNonNull(provided, "provided"));
        Objects.requireNonNull(cancellation, "cancellation");
        final long[] packed = new long[copy.size()];
        int count = 0;
        for (int index = 0; index < copy.size(); index++) {
            if ((index & FeatureRunner.POLL_MASK) == 0) {
                cancellation.checkCancelled();
            }
            final TextRange range = copy.get(index);
            if (range.end() > textLength) {
                throw new IllegalArgumentException(
                        "uncoloured range ends beyond text length: " + range.end() + " > " + textLength);
            }
            if (!range.isEmpty()) {
                packed[count++] = range.packed();
            }
        }
        Arrays.sort(packed, 0, count);
        int merged = 0;
        for (int index = 0; index < count; index++) {
            if ((index & FeatureRunner.POLL_MASK) == 0) {
                cancellation.checkCancelled();
            }
            final int start = TextRange.startOf(packed[index]);
            final int end = TextRange.endOf(packed[index]);
            if (merged > 0 && start <= TextRange.endOf(packed[merged - 1])) {
                final long previous = packed[merged - 1];
                packed[merged - 1] = TextRange.pack(
                        TextRange.startOf(previous), Math.max(TextRange.endOf(previous), end));
            } else {
                packed[merged++] = packed[index];
            }
        }
        return new UncolouredRanges(packed, merged);
    }

    /**
     * Reports whether a non-empty piece shares a character with a range.
     *
     * @param start the inclusive piece start, not before the start of the previous call
     * @param end the exclusive piece end
     * @return whether the piece gets no syntactic colour
     */
    boolean intersects(final int start, final int end) {
        while (this.next < this.size && TextRange.endOf(this.ranges[this.next]) <= start) {
            this.next++;
        }
        return this.next < this.size && TextRange.startOf(this.ranges[this.next]) < end;
    }
}
