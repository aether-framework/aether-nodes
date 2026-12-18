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

package de.splatgames.aether.nodes.source;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.UnmodifiableView;

import java.util.AbstractList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.RandomAccess;

/**
 * Stores the contiguous provenance segments covering one expanded source unit.
 *
 * <p>The struct-of-arrays table covers {@code [0, length())} without gaps. Every segment has a start, positive length,
 * {@link SegmentRole}, optional origin and optional resolved-at override. A virtual expansion can additionally retain
 * the text of synthesized segments that do not have a one-to-one origin.
 *
 * <h2>Location lookup</h2>
 * {@link #spellingOf(int, int)} maps only a range contained in one copied definition or argument segment and is
 * suitable for edits. {@link #coveringOrigin(int, int)} maps the endpoints of a display range through one-to-one
 * segments and can bridge intermediate removed or synthesized text. A synthesized anchor whose length equals its
 * segment length counts
 * as one-to-one for covering lookup, but never as a spelling.
 *
 * <p>Expanded units expose their table through {@link SourceUnit#segments()}.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. {@link #asList()} is an unmodifiable random-access view.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Segment
 * @see SourceOrigin.Expanded
 */
@Debug.Renderer(text = "toString()")
public final class SegmentMap {

    /**
     * Stable ordinal-to-role lookup detached from the mutable array returned by {@link SegmentRole#values()}.
     */
    @NotNull
    private static final SegmentRole[] ROLE_VALUES = SegmentRole.values();

    /**
     * Start offset of every segment, derived from preceding lengths.
     */
    @NotNull
    private final int[] starts;

    /**
     * Positive length of every segment.
     */
    @NotNull
    private final int[] lengths;

    /**
     * Ordinal-encoded role of every segment.
     */
    @NotNull
    private final byte[] roles;

    /**
     * Origin unit indices, with {@code -1} denoting no origin.
     */
    @NotNull
    private final int[] originUnits;

    /**
     * Origin start offsets, or zero when no origin exists.
     */
    @NotNull
    private final int[] originStarts;

    /**
     * Origin lengths, or zero when no origin exists.
     */
    @NotNull
    private final int[] originLengths;

    /**
     * Segment indices carrying sparse resolved-at overrides.
     */
    @NotNull
    private final int[] resolvedAtSegments;

    /**
     * Resolved-at spans corresponding positionally to {@link #resolvedAtSegments}.
     */
    @NotNull
    private final Span[] resolvedAt;

    /**
     * Concatenated virtual text for synthesized segments without one-to-one origins.
     */
    @Nullable
    private final String pool;

    /**
     * Start in {@link #pool} for each pooled segment, or {@code -1}; absent when no pool exists.
     */
    @Nullable
    private final int[] poolStarts;

    /**
     * Sum of all segment lengths and expanded-unit length.
     */
    private final int length;

    /**
     * Stores arrays validated by {@link #of(int[], byte[], int[], int[], int[], int[], Span[], String)}.
     *
     * @param starts derived segment starts
     * @param lengths positive segment lengths
     * @param roles encoded segment roles
     * @param originUnits encoded origin units
     * @param originStarts origin starts
     * @param originLengths origin lengths
     * @param resolvedAtSegments sparse override indices
     * @param resolvedAt sparse override spans
     * @param pool optional synthesized-text pool
     * @param poolStarts optional per-segment pool starts
     * @param length total table length
     */
    private SegmentMap(@NotNull final int[] starts, @NotNull final int[] lengths,
                       @NotNull final byte[] roles, @NotNull final int[] originUnits,
                       @NotNull final int[] originStarts, @NotNull final int[] originLengths,
                       @NotNull final int[] resolvedAtSegments, @NotNull final Span[] resolvedAt,
                       @Nullable final String pool, @Nullable final int[] poolStarts, final int length) {
        this.starts = starts;
        this.lengths = lengths;
        this.roles = roles;
        this.originUnits = originUnits;
        this.originStarts = originStarts;
        this.originLengths = originLengths;
        this.resolvedAtSegments = resolvedAtSegments;
        this.resolvedAt = resolvedAt;
        this.pool = pool;
        this.poolStarts = poolStarts;
        this.length = length;
    }

    /**
     * Creates a validated table and takes ownership of all supplied arrays.
     *
     * <p>Callers must not modify any array after the call returns. Segment starts and optional pool starts are
     * derived in segment order. Non-merged adjacent segments are accepted.
     *
     * @param lengths positive segment lengths
     * @param roles {@link SegmentRole} ordinals encoded as bytes
     * @param originUnits origin unit indices, or {@code -1}
     * @param originStarts non-negative origin starts, or zero without an origin
     * @param originLengths non-negative origin lengths, or zero without an origin
     * @param resolvedAtSegments sorted segment indices carrying overrides
     * @param resolvedAt override spans corresponding to {@code resolvedAtSegments}
     * @param pool concatenated text for synthesized segments without a one-to-one origin, or {@code null}
     * @return a new segment table taking ownership of the arrays
     * @throws NullPointerException if an array parameter is {@code null}
     * @throws IllegalArgumentException if arrays, segments, origins, override indices or the pool are inconsistent
     */
    @NotNull
    static SegmentMap of(@NotNull final int[] lengths, @NotNull final byte[] roles,
                         @NotNull final int[] originUnits, @NotNull final int[] originStarts,
                         @NotNull final int[] originLengths, @NotNull final int[] resolvedAtSegments,
                         @NotNull final Span[] resolvedAt, @Nullable final String pool) {
        Objects.requireNonNull(lengths, "lengths");
        Objects.requireNonNull(roles, "roles");
        Objects.requireNonNull(originUnits, "originUnits");
        Objects.requireNonNull(originStarts, "originStarts");
        Objects.requireNonNull(originLengths, "originLengths");
        Objects.requireNonNull(resolvedAtSegments, "resolvedAtSegments");
        Objects.requireNonNull(resolvedAt, "resolvedAt");

        final int size = lengths.length;
        if (roles.length != size || originUnits.length != size || originStarts.length != size
                || originLengths.length != size) {
            throw new IllegalArgumentException(
                    "per-segment array lengths differ: lengths=" + size + ", roles=" + roles.length
                            + ", originUnits=" + originUnits.length + ", originStarts=" + originStarts.length
                            + ", originLengths=" + originLengths.length);
        }
        if (resolvedAtSegments.length != resolvedAt.length) {
            throw new IllegalArgumentException(
                    "resolved-at array lengths differ: segments=" + resolvedAtSegments.length
                            + ", spans=" + resolvedAt.length);
        }

        long total = 0L;
        for (int index = 0; index < size; index++) {
            final int segmentLength = lengths[index];
            if (segmentLength < 1) {
                throw new IllegalArgumentException(
                        "segment length at index " + index + " must be positive: " + segmentLength);
            }
            total += segmentLength;
            if (total > Integer.MAX_VALUE) {
                throw new IllegalArgumentException(
                        "segment lengths exceed 2147483647 at index " + index + ": " + total);
            }

            final int role = roles[index];
            if (role < 0 || role >= ROLE_VALUES.length) {
                throw new IllegalArgumentException("segment role at index " + index + " is invalid: " + role);
            }
            final int originUnit = originUnits[index];
            final int originStart = originStarts[index];
            final int originLength = originLengths[index];
            if (originUnit < -1) {
                throw new IllegalArgumentException(
                        "origin unit at index " + index + " must be at least -1: " + originUnit);
            }
            if (originUnit == -1) {
                if (originStart != 0 || originLength != 0) {
                    throw new IllegalArgumentException(
                            "absent origin at index " + index + " requires start and length 0: "
                                    + originStart + ", " + originLength);
                }
            } else {
                if (originStart < 0 || originLength < 0) {
                    throw new IllegalArgumentException(
                            "origin range at index " + index + " must be non-negative: "
                                    + originStart + ", " + originLength);
                }
                if ((long) originStart + originLength > Integer.MAX_VALUE) {
                    throw new IllegalArgumentException(
                            "origin end at index " + index + " exceeds 2147483647: "
                                    + originStart + " + " + originLength);
                }
            }
            if ((ROLE_VALUES[role] == SegmentRole.DEFINITION || ROLE_VALUES[role] == SegmentRole.ARGUMENT)
                    && (originUnit < 0 || originLength != segmentLength)) {
                throw new IllegalArgumentException(
                        "copied segment at index " + index + " requires an equal-length origin: role="
                                + ROLE_VALUES[role] + ", length=" + segmentLength + ", originUnit=" + originUnit
                                + ", originLength=" + originLength);
            }
        }

        int previous = -1;
        for (int index = 0; index < resolvedAtSegments.length; index++) {
            final int segment = resolvedAtSegments[index];
            if (segment < 0 || segment >= size) {
                throw new IllegalArgumentException(
                        "resolved-at segment at index " + index + " outside [0, " + size + "): " + segment);
            }
            if (segment <= previous) {
                throw new IllegalArgumentException(
                        "resolved-at segments must increase at index " + index + ": " + previous + ", " + segment);
            }
            if (resolvedAt[index] == null) {
                throw new IllegalArgumentException("resolved-at span at index " + index + " is null");
            }
            previous = segment;
        }

        final int[] poolStarts;
        if (pool == null) {
            poolStarts = null;
        } else {
            poolStarts = new int[size];
            Arrays.fill(poolStarts, -1);
            int poolLength = 0;
            for (int index = 0; index < size; index++) {
                final boolean synthesized = ROLE_VALUES[roles[index]] == SegmentRole.SYNTHESIZED;
                final boolean oneToOne = originUnits[index] >= 0 && originLengths[index] == lengths[index];
                if (synthesized && !oneToOne) {
                    poolStarts[index] = poolLength;
                    poolLength += lengths[index];
                }
            }
            if (pool.length() != poolLength) {
                throw new IllegalArgumentException(
                        "synthesized text pool length differs: expected " + poolLength + ", actual " + pool.length());
            }
        }

        final int[] starts = new int[size];
        int start = 0;
        for (int index = 0; index < size; index++) {
            starts[index] = start;
            start += lengths[index];
        }
        return new SegmentMap(starts, lengths, roles, originUnits, originStarts, originLengths,
                resolvedAtSegments, resolvedAt, pool, poolStarts, (int) total);
    }

    /**
     * Returns the number of contiguous provenance segments.
     *
     * @return the segment count, which may be zero
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int size() {
        return this.lengths.length;
    }

    /**
     * Returns the expanded unit length covered by all segments.
     *
     * @return the sum of segment lengths in UTF-16 code units
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int length() {
        return this.length;
    }

    /**
     * Finds the segment containing an offset or adjoining the end position.
     *
     * <p>An offset on a segment boundary selects the later segment. The complete-table end selects the final segment.
     * An empty table returns {@code -1} for its sole valid offset, zero. Lookup takes logarithmic time.
     *
     * @param offset an offset in {@code [0, length()]}
     * @return the selected segment index, or {@code -1} for an empty table
     * @throws IndexOutOfBoundsException if {@code offset} lies outside {@code [0, length()]}
     */
    @Contract(pure = true)
    public int indexAt(@Range(from = 0, to = Integer.MAX_VALUE) final int offset) {
        if (offset < 0 || offset > this.length) {
            throw new IndexOutOfBoundsException(
                    "offset " + offset + " outside [0, " + this.length + "]");
        }
        if (this.lengths.length == 0) {
            return -1;
        }
        if (offset == this.length) {
            return this.lengths.length - 1;
        }
        final int found = Arrays.binarySearch(this.starts, offset);
        return found >= 0 ? found : -found - 2;
    }

    /**
     * Returns a segment's inclusive start offset.
     *
     * @param index the segment index
     * @return the sum of preceding segment lengths
     * @throws IndexOutOfBoundsException if {@code index} is not a segment index
     */
    @Contract(pure = true)
    public int start(final int index) {
        Objects.checkIndex(index, this.lengths.length);
        return this.starts[index];
    }

    /**
     * Returns a segment's positive length.
     *
     * @param index the segment index
     * @return the segment length in UTF-16 code units
     * @throws IndexOutOfBoundsException if {@code index} is not a segment index
     */
    @Contract(pure = true)
    public int segmentLength(final int index) {
        Objects.checkIndex(index, this.lengths.length);
        return this.lengths[index];
    }

    /**
     * Returns how a segment was produced.
     *
     * @param index the segment index
     * @return the stable role decoded from its ordinal
     * @throws IndexOutOfBoundsException if {@code index} is not a segment index
     */
    @NotNull
    @Contract(pure = true)
    public SegmentRole role(final int index) {
        Objects.checkIndex(index, this.lengths.length);
        return ROLE_VALUES[this.roles[index]];
    }

    /**
     * Returns a segment's copied spelling or anchor.
     *
     * @param index the segment index
     * @return a newly created origin span, or {@code null} when no origin exists
     * @throws IndexOutOfBoundsException if {@code index} is not a segment index
     */
    @Nullable
    @Contract(pure = true)
    public Span origin(final int index) {
        Objects.checkIndex(index, this.lengths.length);
        final int unit = this.originUnits[index];
        if (unit < 0) {
            return null;
        }
        final int start = this.originStarts[index];
        return Span.of(unit, start, start + this.originLengths[index]);
    }

    /**
     * Returns a sparse hygiene-resolution override.
     *
     * @param index the segment index
     * @return the override span, or {@code null} when ordinary resolution applies
     * @throws IndexOutOfBoundsException if {@code index} is not a segment index
     */
    @Nullable
    @Contract(pure = true)
    public Span resolvedAt(final int index) {
        Objects.checkIndex(index, this.lengths.length);
        final int found = Arrays.binarySearch(this.resolvedAtSegments, index);
        return found < 0 ? null : this.resolvedAt[found];
    }

    /**
     * Returns virtual text stored for a synthesized segment without a one-to-one origin.
     *
     * @param index the segment index
     * @return the segment's synthesized text, or {@code null} when it is not stored in the pool
     * @throws IndexOutOfBoundsException if {@code index} is not a segment index
     */
    @Nullable
    @Contract(pure = true)
    public String synthesizedText(final int index) {
        Objects.checkIndex(index, this.lengths.length);
        if (this.pool == null || this.poolStarts == null || this.poolStarts[index] < 0) {
            return null;
        }
        final int start = this.poolStarts[index];
        return this.pool.substring(start, start + this.lengths[index]);
    }

    /**
     * Reports whether one segment stores its virtual text in the synthesized pool.
     *
     * @param index the segment index
     * @return {@code true} when pooled text exists for the segment
     * @throws IndexOutOfBoundsException if {@code index} is not a segment index
     */
    boolean hasPooledText(final int index) {
        Objects.checkIndex(index, this.lengths.length);
        return this.pool != null && this.poolStarts != null && this.poolStarts[index] >= 0;
    }

    /**
     * Appends the stored virtual text of one pooled segment without allocating a substring.
     *
     * @param index the pooled segment index
     * @param out the destination receiving the segment characters
     * @throws NullPointerException if {@code out} is {@code null}
     * @throws IndexOutOfBoundsException if {@code index} is not a segment index
     * @throws IllegalStateException if the segment has no pooled text
     */
    void appendPooledText(final int index, @NotNull final StringBuilder out) {
        Objects.requireNonNull(out, "out");
        Objects.checkIndex(index, this.lengths.length);
        if (this.pool == null || this.poolStarts == null || this.poolStarts[index] < 0) {
            throw new IllegalStateException("segment " + index + " has no pooled synthesized text");
        }
        final int start = this.poolStarts[index];
        out.append(this.pool, start, start + this.lengths[index]);
    }

    /**
     * Creates the complete value view of one segment.
     *
     * @param index the segment index
     * @return a new segment value
     * @throws IndexOutOfBoundsException if {@code index} is not a segment index
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public Segment segment(final int index) {
        Objects.checkIndex(index, this.lengths.length);
        return new Segment(this.starts[index], this.lengths[index], this.role(index),
                this.origin(index), this.resolvedAt(index));
    }

    /**
     * Returns an unmodifiable random-access view that creates segment values on demand.
     *
     * @return a view backed by this immutable table
     */
    @NotNull
    @Contract(pure = true)
    public @UnmodifiableView List<Segment> asList() {
        return new SegmentList(this);
    }

    /**
     * Maps a range wholly inside one copied segment to its exact spelling.
     *
     * <p>Definition and argument segments are eligible. Synthesized text is excluded even when it has an equal-length
     * origin. An empty range maps through the segment selected by {@link #indexAt(int)}.
     *
     * @param start the inclusive expanded-unit offset
     * @param end the exclusive expanded-unit offset
     * @return the exact origin subspan, or {@code null} when the range crosses segments or is not copied
     * @throws IndexOutOfBoundsException if the endpoints do not satisfy {@code 0 <= start <= end <= length()}
     */
    @Nullable
    @Contract(pure = true)
    public Span spellingOf(final int start, final int end) {
        Objects.checkFromToIndex(start, end, this.length);
        if (this.lengths.length == 0) {
            return null;
        }
        final int index = this.indexAt(start);
        if (start < end && this.indexAt(end - 1) != index) {
            return null;
        }
        final SegmentRole role = ROLE_VALUES[this.roles[index]];
        if (role != SegmentRole.DEFINITION && role != SegmentRole.ARGUMENT) {
            return null;
        }
        final int mappedStart = this.originStarts[index] + start - this.starts[index];
        final int mappedEnd = this.originStarts[index] + end - this.starts[index];
        return Span.of(this.originUnits[index], mappedStart, mappedEnd);
    }

    /**
     * Maps the endpoints of a display range through one-to-one origin segments.
     *
     * <p>Intermediate segments are ignored. Both endpoint segments must be one-to-one, identify the same origin unit
     * and preserve non-decreasing origin order. Empty ranges use the segment selected by {@link #indexAt(int)}.
     *
     * @param start the inclusive expanded-unit offset
     * @param end the exclusive expanded-unit offset
     * @return the covering origin span, or {@code null} when the endpoints cannot form one ordered origin range
     * @throws IndexOutOfBoundsException if the endpoints do not satisfy {@code 0 <= start <= end <= length()}
     */
    @Nullable
    @Contract(pure = true)
    public Span coveringOrigin(final int start, final int end) {
        Objects.checkFromToIndex(start, end, this.length);
        if (this.lengths.length == 0) {
            return null;
        }
        final int first = this.indexAt(start);
        final int last = start == end ? first : this.indexAt(end - 1);
        if (!this.isOneToOne(first) || !this.isOneToOne(last)
                || this.originUnits[first] != this.originUnits[last]) {
            return null;
        }
        final int mappedStart = this.originStarts[first] + start - this.starts[first];
        final int mappedEnd = this.originStarts[last] + end - this.starts[last];
        if (mappedStart > mappedEnd) {
            return null;
        }
        return Span.of(this.originUnits[first], mappedStart, mappedEnd);
    }

    /**
     * Reports whether any segment overrides its ordinary hygiene resolution context.
     *
     * @return {@code true} when at least one resolved-at span is present
     */
    @Contract(pure = true)
    public boolean hasResolvedAtOverrides() {
        return this.resolvedAtSegments.length > 0;
    }

    /**
     * Reports whether the table carries synthesized text for a virtual layout.
     *
     * @return {@code true} when a pool was supplied, including an empty pool
     */
    boolean hasPool() {
        return this.pool != null;
    }

    /**
     * Compares all stored segment data and sparse overrides structurally.
     *
     * @param other the value to compare
     * @return {@code true} when every non-derived table component is equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof final SegmentMap that
                && Arrays.equals(this.lengths, that.lengths)
                && Arrays.equals(this.roles, that.roles)
                && Arrays.equals(this.originUnits, that.originUnits)
                && Arrays.equals(this.originStarts, that.originStarts)
                && Arrays.equals(this.originLengths, that.originLengths)
                && Arrays.equals(this.resolvedAtSegments, that.resolvedAtSegments)
                && Arrays.equals(this.resolvedAt, that.resolvedAt)
                && Objects.equals(this.pool, that.pool);
    }

    /**
     * Returns the structural hash of all non-derived table components.
     *
     * @return a hash consistent with {@link #equals(Object)}
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        int result = Arrays.hashCode(this.lengths);
        result = 31 * result + Arrays.hashCode(this.roles);
        result = 31 * result + Arrays.hashCode(this.originUnits);
        result = 31 * result + Arrays.hashCode(this.originStarts);
        result = 31 * result + Arrays.hashCode(this.originLengths);
        result = 31 * result + Arrays.hashCode(this.resolvedAtSegments);
        result = 31 * result + Arrays.hashCode(this.resolvedAt);
        result = 31 * result + Objects.hashCode(this.pool);
        return result;
    }

    /**
     * Returns a bounded summary without segment or source contents.
     *
     * @return the segment count and total length
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "SegmentMap[segments=" + this.lengths.length + ", length=" + this.length + "]";
    }

    /**
     * Reports whether one segment has an equal-length origin.
     *
     * @param index the validated segment index
     * @return {@code true} when the encoded origin exists and has the segment length
     */
    private boolean isOneToOne(final int index) {
        return this.originUnits[index] >= 0 && this.originLengths[index] == this.lengths[index];
    }

    /**
     * Adapts a segment table to the immutable {@link List} contract without materializing all record views.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SegmentList extends AbstractList<Segment> implements RandomAccess {

        /**
         * Table backing all list reads.
         */
        @NotNull
        private final SegmentMap map;

        /**
         * Creates a view over an immutable segment table.
         *
         * @param map the table to expose
         */
        private SegmentList(@NotNull final SegmentMap map) {
            this.map = map;
        }

        /**
         * Creates the requested segment record on demand.
         *
         * @param index the segment index
         * @return a new segment value
         * @throws IndexOutOfBoundsException if {@code index} is not a segment index
         */
        @NotNull
        @Override
        public Segment get(final int index) {
            return this.map.segment(index);
        }

        /**
         * Returns the backing table's segment count.
         *
         * @return the number of available segment values
         */
        @Override
        public int size() {
            return this.map.size();
        }
    }
}
