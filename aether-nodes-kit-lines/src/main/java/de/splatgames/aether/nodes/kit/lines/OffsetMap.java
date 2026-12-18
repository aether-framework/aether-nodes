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

package de.splatgames.aether.nodes.kit.lines;

import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Arrays;
import java.util.Objects;

/**
 * Maps offsets in assembled logical text back to copied source regions and inserted joiners.
 *
 * <p>A map is a non-empty ordered sequence of copied and inserted segments. Copied segments retain a source start and
 * advance through source and logical text together. Inserted segments represent joiners: every logical character in one
 * maps to its source anchor. Zero-length copied and inserted segments are retained, allowing empty physical pieces and
 * empty joiners to preserve their boundaries.
 *
 * <h2>Boundaries</h2>
 * {@link #toSource(int)} maps the character at a logical offset and maps the logical end to {@link #sourceEnd()}.
 * {@link #toSourceEnd(int)} maps an exclusive logical end through the segment containing its preceding character. The
 * distinction prevents a range ending immediately before an inserted joiner from swallowing removed source text.
 * Source offsets outside copied segments clamp through {@link #toLogical(int)}: offsets before the map become zero,
 * offsets in a removed-source gap become the logical end of the preceding copied segment, and offsets at or beyond the
 * source end become the logical length.
 *
 * <h2>Construction</h2>
 * {@link #identity(int, int)} creates one copied run. {@link #builder()} accepts monotone copied source regions and
 * inserted anchors, and merges adjacent contiguous copied runs. A builder starts and ends with a copied segment and is
 * consumed by its successful {@link Builder#build()} call. These constraints keep every built map monotone from
 * logical offsets to source offsets.
 *
 * <h2>Thread safety</h2>
 * Maps are immutable and thread-safe. Builders are mutable and confined to one thread.
 *
 * <h2>Performance</h2>
 * Both lookup directions use binary search over segments; a single copied segment uses direct arithmetic. A
 * multi-segment map stores three segment integers and one predecessor logical-end integer per segment.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Builder
 */
@Debug.Renderer(text = "toString()")
public final class OffsetMap {

    /**
     * Number of integers used by one multi-segment entry.
     */
    private static final int STRIDE = 3;

    /**
     * Deterministic multiplier used by the distribution-preserving hash.
     */
    private static final int HASH_MULTIPLIER = 0x9E3779B1;

    /**
     * Source start of the sole copied segment or the first segment.
     */
    private final int firstSourceStart;

    /**
     * Total logical length across copied and inserted segments.
     */
    private final int logicalLength;

    /**
     * Multi-segment triples, or {@code null} for one copied segment.
     */
    @Nullable
    private final int[] segments;

    /**
     * Logical end of the preceding copied segment for every multi-segment entry.
     */
    @Nullable
    private final int[] precedingCopiedLogicalEnds;

    /**
     * Creates the compact representation of one copied segment.
     *
     * @param sourceStart the copied source start
     * @param length the copied and logical length
     */
    private OffsetMap(final int sourceStart, final int length) {
        this.firstSourceStart = sourceStart;
        this.logicalLength = length;
        this.segments = null;
        this.precedingCopiedLogicalEnds = null;
    }

    /**
     * Creates a map from canonical segment triples owned exclusively by the new value.
     *
     * @param segments the canonical triples
     * @param logicalLength the total logical length
     */
    private OffsetMap(@NotNull final int[] segments, final int logicalLength) {
        this.firstSourceStart = segments[1];
        this.logicalLength = logicalLength;
        this.segments = segments;
        this.precedingCopiedLogicalEnds = precedingCopiedLogicalEnds(segments);
    }

    /**
     * Creates one copied segment that maps a logical range directly to a source range.
     *
     * <p>A zero length is valid and maps logical offset zero to {@code sourceStart}.
     *
     * @param sourceStart the non-negative source start
     * @param length the non-negative range length
     * @return a new one-segment map
     * @throws IllegalArgumentException if a value is negative or {@code sourceStart + length} exceeds
     *         {@link Integer#MAX_VALUE}
     */
    @Contract(value = "_, _ -> new", pure = true)
    @NotNull
    public static OffsetMap identity(
            @Range(from = 0, to = Integer.MAX_VALUE) final int sourceStart,
            @Range(from = 0, to = Integer.MAX_VALUE) final int length
    ) {
        validateSourceRange(sourceStart, length);
        return new OffsetMap(sourceStart, length);
    }

    /**
     * Creates an empty mutable builder.
     *
     * @return a new builder that must first receive a copied segment
     */
    @Contract(value = "-> new", pure = true)
    @NotNull
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns the number of UTF-16 units in the logical text.
     *
     * @return the sum of copied and inserted segment lengths
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int logicalLength() {
        return this.logicalLength;
    }

    /**
     * Returns the number of retained segments.
     *
     * @return at least one segment
     */
    @Contract(pure = true)
    public @Range(from = 1, to = Integer.MAX_VALUE) int segmentCount() {
        return this.segments == null ? 1 : this.segments.length / STRIDE;
    }

    /**
     * Returns a segment's inclusive logical start.
     *
     * @param segment the zero-based segment index
     * @return the sum of lengths preceding the segment
     * @throws IndexOutOfBoundsException if {@code segment} is outside {@code [0, segmentCount())}
     */
    @Contract(pure = true)
    public int segmentLogicalStart(final int segment) {
        this.checkSegment(segment);
        return this.segments == null ? 0 : this.segments[segment * STRIDE];
    }

    /**
     * Returns a segment's copied source start or inserted source anchor.
     *
     * @param segment the zero-based segment index
     * @return the copied start or joiner anchor
     * @throws IndexOutOfBoundsException if {@code segment} is outside {@code [0, segmentCount())}
     */
    @Contract(pure = true)
    public int segmentSourceStart(final int segment) {
        this.checkSegment(segment);
        return this.segments == null ? this.firstSourceStart : this.segments[segment * STRIDE + 1];
    }

    /**
     * Returns a segment's logical length.
     *
     * @param segment the zero-based segment index
     * @return the non-negative length with the insertion flag removed
     * @throws IndexOutOfBoundsException if {@code segment} is outside {@code [0, segmentCount())}
     */
    @Contract(pure = true)
    public int segmentLength(final int segment) {
        this.checkSegment(segment);
        if (this.segments == null) {
            return this.logicalLength;
        }
        final int encoded = this.segments[segment * STRIDE + 2];
        return encoded < 0 ? ~encoded : encoded;
    }

    /**
     * Reports whether a segment represents logical text absent from the source.
     *
     * @param segment the zero-based segment index
     * @return {@code true} for an inserted joiner
     * @throws IndexOutOfBoundsException if {@code segment} is outside {@code [0, segmentCount())}
     */
    @Contract(pure = true)
    public boolean isInserted(final int segment) {
        this.checkSegment(segment);
        return this.segments != null && this.segments[segment * STRIDE + 2] < 0;
    }

    /**
     * Maps a logical character offset to source or maps the logical end to the source end.
     *
     * <p>A character in a copied segment maps one-to-one. A character in an inserted segment maps to that segment's
     * anchor. The end of a zero-length map maps to its copied source start.
     *
     * @param logical an offset in {@code [0, logicalLength()]}
     * @return the corresponding source offset or joiner anchor
     * @throws IndexOutOfBoundsException if {@code logical} is outside {@code [0, logicalLength()]}
     */
    @Contract(pure = true)
    public int toSource(final int logical) {
        this.checkLogicalOffset(logical);
        if (logical == this.logicalLength) {
            return this.sourceEnd();
        }
        if (this.segments == null) {
            return this.firstSourceStart + logical;
        }
        final int segment = this.segmentContaining(logical);
        final int base = segment * STRIDE;
        final int encoded = this.segments[base + 2];
        if (encoded < 0) {
            return this.segments[base + 1];
        }
        return this.segments[base + 1] + logical - this.segments[base];
    }

    /**
     * Maps an exclusive logical end through the segment containing its preceding character.
     *
     * <p>Zero maps in the same way as {@link #toSource(int)}. A positive end inside or immediately after an inserted
     * segment maps to its anchor.
     *
     * @param logical an exclusive offset in {@code [0, logicalLength()]}
     * @return the corresponding exclusive source boundary or joiner anchor
     * @throws IndexOutOfBoundsException if {@code logical} is outside {@code [0, logicalLength()]}
     */
    @Contract(pure = true)
    public int toSourceEnd(final int logical) {
        this.checkLogicalOffset(logical);
        if (logical == 0) {
            return this.toSource(0);
        }
        if (this.segments == null) {
            return this.firstSourceStart + logical;
        }
        final int segment = this.segmentContaining(logical - 1);
        final int base = segment * STRIDE;
        final int encoded = this.segments[base + 2];
        if (encoded < 0) {
            return this.segments[base + 1];
        }
        return this.segments[base + 1] + logical - this.segments[base];
    }

    /**
     * Maps a source offset into logical text, clamping offsets outside copied regions.
     *
     * <p>An offset before the first copied segment maps to zero. An offset inside a copied segment maps exactly. An
     * offset in removed source between copied segments maps to the logical end of the preceding copied segment, before
     * any following inserted joiner. An offset at or beyond the final copied end maps to the logical length.
     *
     * @param source any source offset, including a negative value
     * @return an offset in {@code [0, logicalLength()]}
     */
    @Contract(pure = true)
    public int toLogical(final int source) {
        if (source < this.firstSourceStart) {
            return 0;
        }
        if (source >= this.sourceEnd()) {
            return this.logicalLength;
        }
        if (this.segments == null) {
            return source - this.firstSourceStart;
        }

        final int segment = this.segmentAfterSource(source);
        final int base = segment * STRIDE;
        final int encoded = this.segments[base + 2];
        final int[] predecessorEnds = Objects.requireNonNull(
                this.precedingCopiedLogicalEnds, "precedingCopiedLogicalEnds");
        if (encoded < 0 || source < this.segments[base + 1]) {
            return predecessorEnds[segment];
        }
        return this.segments[base] + source - this.segments[base + 1];
    }

    /**
     * Returns the source start of the first segment, which is always copied.
     *
     * @return the first copied source offset
     */
    @Contract(pure = true)
    public int sourceStart() {
        return this.firstSourceStart;
    }

    /**
     * Returns the exclusive source end of the last segment, which is always copied.
     *
     * @return the final copied source boundary
     */
    @Contract(pure = true)
    public int sourceEnd() {
        if (this.segments == null) {
            return this.firstSourceStart + this.logicalLength;
        }
        final int base = this.segments.length - STRIDE;
        return this.segments[base + 1] + this.segments[base + 2];
    }

    /**
     * Compares canonical segment sequences.
     *
     * @param other the value to compare
     * @return {@code true} when both maps contain the same copied and inserted segments
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof OffsetMap that)) {
            return false;
        }
        final int count = this.segmentCount();
        if (count != that.segmentCount()) {
            return false;
        }
        for (int segment = 0; segment < count; segment++) {
            if (this.segmentLogicalStart(segment) != that.segmentLogicalStart(segment)
                    || this.segmentSourceStart(segment) != that.segmentSourceStart(segment)
                    || this.segmentLength(segment) != that.segmentLength(segment)
                    || this.isInserted(segment) != that.isInserted(segment)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns a deterministic hash distributed across segment starts and lengths.
     *
     * @return a hash derived from the canonical segment sequence
     */
    @Override
    public int hashCode() {
        int hash = 1;
        final int count = this.segmentCount();
        for (int segment = 0; segment < count; segment++) {
            hash = hash * HASH_MULTIPLIER + this.segmentSourceStart(segment);
            final int length = this.segmentLength(segment);
            hash = hash * HASH_MULTIPLIER + (this.isInserted(segment) ? ~length : length);
        }
        return hash;
    }

    /**
     * Returns a bounded summary without dumping segment contents.
     *
     * @return the logical length and segment count
     */
    @NotNull
    @Override
    public String toString() {
        return "OffsetMap[length=" + this.logicalLength + ", segments=" + this.segmentCount() + ']';
    }

    /**
     * Finds the unique non-empty segment containing one logical character.
     *
     * @param logical a logical character offset below {@link #logicalLength}
     * @return the containing segment index
     */
    private int segmentContaining(final int logical) {
        int low = 0;
        int high = this.segmentCount();
        while (low < high) {
            final int middle = low + (high - low) / 2;
            if (this.segments[middle * STRIDE] <= logical) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        int segment = low - 1;
        while (this.segmentLengthUnchecked(segment) == 0) {
            segment--;
        }
        return segment;
    }

    /**
     * Finds the first segment whose source boundary lies strictly after an in-range source offset.
     *
     * <p>Copied segments end at their exclusive source end and inserted segments end at their source anchor. Builder
     * validation keeps these boundaries monotone, so a lower-bound search identifies the copied or inserted segment at
     * or after the offset; a predecessor end then resolves any removed-source gap.
     *
     * @param source a source offset in {@code [sourceStart(), sourceEnd())}
     * @return the first segment with a source boundary greater than {@code source}
     */
    private int segmentAfterSource(final int source) {
        int low = 0;
        int high = this.segmentCount();
        while (low < high) {
            final int middle = low + (high - low) / 2;
            if (this.segmentSourceEndUnchecked(middle) > source) {
                high = middle;
            } else {
                low = middle + 1;
            }
        }
        return low;
    }

    /**
     * Returns one segment's exclusive source boundary without a public bounds check.
     *
     * @param segment a known valid segment index
     * @return copied exclusive end or inserted anchor
     */
    private int segmentSourceEndUnchecked(final int segment) {
        final int base = segment * STRIDE;
        final int encoded = this.segments[base + 2];
        return encoded < 0 ? this.segments[base + 1] : this.segments[base + 1] + encoded;
    }

    /**
     * Builds predecessor logical ends for constant-time resolution after a source-boundary search.
     *
     * @param segments canonical source-monotone segment triples
     * @return one predecessor copied logical end per segment
     */
    @NotNull
    private static int[] precedingCopiedLogicalEnds(@NotNull final int[] segments) {
        final int count = segments.length / STRIDE;
        final int[] ends = new int[count];
        int precedingEnd = 0;
        for (int segment = 0; segment < count; segment++) {
            final int base = segment * STRIDE;
            ends[segment] = precedingEnd;
            final int encoded = segments[base + 2];
            if (encoded >= 0) {
                precedingEnd = segments[base] + encoded;
            }
        }
        return ends;
    }

    /**
     * Returns a segment length without repeating a checked public lookup.
     *
     * @param segment a known valid segment index
     * @return the decoded non-negative length
     */
    private int segmentLengthUnchecked(final int segment) {
        final int encoded = this.segments[segment * STRIDE + 2];
        return encoded < 0 ? ~encoded : encoded;
    }

    /**
     * Tests an insertion flag without repeating a checked public lookup.
     *
     * @param segment a known valid segment index
     * @return {@code true} for an inserted segment
     */
    private boolean isInsertedUnchecked(final int segment) {
        return this.segments[segment * STRIDE + 2] < 0;
    }

    /**
     * Checks a segment index before an accessor reads storage.
     *
     * @param segment the requested segment index
     * @throws IndexOutOfBoundsException if the index is outside the map
     */
    private void checkSegment(final int segment) {
        Objects.checkIndex(segment, this.segmentCount());
    }

    /**
     * Checks an inclusive logical boundary.
     *
     * @param logical the requested logical offset
     * @throws IndexOutOfBoundsException if the offset is outside the logical text
     */
    private void checkLogicalOffset(final int logical) {
        if (logical < 0 || logical > this.logicalLength) {
            throw new IndexOutOfBoundsException(
                    "logical offset " + logical + " outside [0, " + this.logicalLength + ']');
        }
    }

    /**
     * Validates one source range without overflowing integer arithmetic.
     *
     * @param sourceStart the requested start
     * @param length the requested length
     * @throws IllegalArgumentException if the values cannot represent a source range
     */
    private static void validateSourceRange(final int sourceStart, final int length) {
        if (sourceStart < 0) {
            throw new IllegalArgumentException("sourceStart must be non-negative: " + sourceStart);
        }
        if (length < 0) {
            throw new IllegalArgumentException("length must be non-negative: " + length);
        }
        final long end = (long) sourceStart + length;
        if (end > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(
                    "sourceStart + length exceeds " + Integer.MAX_VALUE + ": " + sourceStart + " + " + length);
        }
    }

    /**
     * Builds a canonical offset map from copied source regions and inserted logical regions.
     *
     * <p>The first and final segments must be copied. Copied source ranges and inserted anchors are source-monotone; a
     * copied segment also starts at or after every inserted anchor since the preceding copy. Adjacent contiguous copied
     * ranges merge. A successful build consumes the builder, and every later operation throws
     * {@link IllegalStateException}.
     *
     * <h2>Thread safety</h2>
     * Builders are mutable and confined to one thread. A built map owns a defensive copy of their storage.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @CheckReturnValue
    public static final class Builder {

        /**
         * Initial storage for four segment triples.
         */
        private static final int INITIAL_CAPACITY = 4 * STRIDE;

        /**
         * Mutable triples in the same format as a built multi-segment map.
         */
        @NotNull
        private int[] entries = new int[INITIAL_CAPACITY];

        /**
         * Number of retained segments.
         */
        private int count;

        /**
         * Sum of all retained logical lengths.
         */
        private int length;

        /**
         * Exclusive end of the most recently appended copied segment.
         */
        private int lastCopiedEnd;

        /**
         * Greatest inserted anchor since the most recent copied segment.
         */
        private int maximumAnchor;

        /**
         * Whether a successful build has consumed the mutable state.
         */
        private boolean built;

        /**
         * Creates an empty builder through {@link OffsetMap#builder()}.
         */
        private Builder() {
        }

        /**
         * Appends a copied source range, merging it with an immediately preceding contiguous copied segment.
         *
         * @param sourceStart the non-negative source start
         * @param length the non-negative copied length
         * @return this builder
         * @throws IllegalArgumentException if the range overflows, moves backwards, or begins before an inserted anchor
         * @throws IllegalStateException if {@link #build()} already succeeded
         */
        @Contract("_, _ -> this")
        @NotNull
        public Builder copy(final int sourceStart, final int length) {
            this.ensureOpen();
            validateSourceRange(sourceStart, length);
            if (this.count > 0 && sourceStart < this.lastCopiedEnd) {
                throw new IllegalArgumentException(
                        "sourceStart " + sourceStart + " is before previous copied end " + this.lastCopiedEnd);
            }
            if (this.count > 0 && sourceStart < this.maximumAnchor) {
                throw new IllegalArgumentException(
                        "sourceStart " + sourceStart + " is before inserted anchor " + this.maximumAnchor);
            }
            this.checkLogicalGrowth(length);

            if (this.count > 0 && !this.lastIsInserted() && sourceStart == this.lastCopiedEnd) {
                final int lengthIndex = (this.count - 1) * STRIDE + 2;
                this.entries[lengthIndex] += length;
                this.length += length;
                this.lastCopiedEnd = sourceStart + length;
                this.maximumAnchor = this.lastCopiedEnd;
                return this;
            }

            this.append(sourceStart, length);
            this.lastCopiedEnd = sourceStart + length;
            this.maximumAnchor = this.lastCopiedEnd;
            return this;
        }

        /**
         * Appends an inserted logical region anchored in source.
         *
         * @param anchor the source anchor at or after the preceding copied end and inserted anchor
         * @param length the non-negative inserted logical length
         * @return this builder
         * @throws IllegalArgumentException if a value is negative, the anchor moves backwards, or the total logical
         *         length overflows
         * @throws IllegalStateException if there is no preceding copied segment or {@link #build()} already succeeded
         */
        @Contract("_, _ -> this")
        @NotNull
        public Builder insert(final int anchor, final int length) {
            this.ensureOpen();
            if (this.count == 0) {
                throw new IllegalStateException("an offset map starts with a copied segment");
            }
            if (anchor < 0) {
                throw new IllegalArgumentException("anchor must be non-negative: " + anchor);
            }
            if (length < 0) {
                throw new IllegalArgumentException("length must be non-negative: " + length);
            }
            if (anchor < this.lastCopiedEnd) {
                throw new IllegalArgumentException(
                        "anchor " + anchor + " is before previous copied end " + this.lastCopiedEnd);
            }
            if (anchor < this.maximumAnchor) {
                throw new IllegalArgumentException(
                        "anchor " + anchor + " is before previous inserted anchor " + this.maximumAnchor);
            }
            this.checkLogicalGrowth(length);
            this.append(anchor, ~length);
            this.maximumAnchor = Math.max(this.maximumAnchor, anchor);
            return this;
        }

        /**
         * Builds an immutable map and consumes the builder.
         *
         * @return a new map with a defensive copy of the canonical segments
         * @throws IllegalStateException if no segment exists, the final segment is inserted, or the builder was
         *         consumed
         */
        @Contract("-> new")
        @NotNull
        public OffsetMap build() {
            this.ensureOpen();
            if (this.count == 0) {
                throw new IllegalStateException("an offset map contains at least one copied segment");
            }
            if (this.lastIsInserted()) {
                throw new IllegalStateException("an offset map ends with a copied segment");
            }
            this.built = true;
            if (this.count == 1) {
                return new OffsetMap(this.entries[1], this.entries[2]);
            }
            return new OffsetMap(Arrays.copyOf(this.entries, this.count * STRIDE), this.length);
        }

        /**
         * Appends one encoded triple after ensuring mutable capacity.
         *
         * @param sourceStart the copied start or insertion anchor
         * @param encodedLength a copied length or complemented inserted length
         */
        private void append(final int sourceStart, final int encodedLength) {
            this.ensureCapacity(this.count + 1);
            final int base = this.count * STRIDE;
            this.entries[base] = this.length;
            this.entries[base + 1] = sourceStart;
            this.entries[base + 2] = encodedLength;
            this.length += encodedLength < 0 ? ~encodedLength : encodedLength;
            this.count++;
        }

        /**
         * Grows the mutable storage geometrically without exceeding the requested logical segment capacity.
         *
         * @param segmentCapacity the required number of segment triples
         */
        private void ensureCapacity(final int segmentCapacity) {
            final int required = segmentCapacity * STRIDE;
            if (required <= this.entries.length) {
                return;
            }
            final int grown = Math.max(required, this.entries.length * 2);
            this.entries = Arrays.copyOf(this.entries, grown);
        }

        /**
         * Checks the total logical length in widened arithmetic.
         *
         * @param addition the non-negative length to add
         * @throws IllegalArgumentException if the total would exceed {@link Integer#MAX_VALUE}
         */
        private void checkLogicalGrowth(final int addition) {
            final long result = (long) this.length + addition;
            if (result > Integer.MAX_VALUE) {
                throw new IllegalArgumentException(
                        "logical length exceeds " + Integer.MAX_VALUE + ": " + this.length + " + " + addition);
            }
        }

        /**
         * Reports whether the final retained segment is inserted.
         *
         * @return {@code true} when the final encoded length is complemented
         */
        private boolean lastIsInserted() {
            return this.entries[(this.count - 1) * STRIDE + 2] < 0;
        }

        /**
         * Rejects every operation after a successful build.
         *
         * @throws IllegalStateException if the builder has been consumed
         */
        private void ensureOpen() {
            if (this.built) {
                throw new IllegalStateException("the offset map builder has already built a map");
            }
        }
    }
}
