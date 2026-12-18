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

package de.splatgames.aether.nodes.source.text;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Describes a half-open range of UTF-16 offsets in one source text.
 *
 * <p>A range contains offsets from {@link #start()} inclusive to {@link #end()} exclusive. Both endpoints are
 * non-negative and the start never exceeds the end. The range carries neither source identity nor an alternative unit;
 * callers combine only ranges belonging to the same source text.
 *
 * <h2>Packed representation</h2>
 * {@link #pack(int, int)} stores both non-negative endpoints in one non-negative {@code long}. Signed numeric ordering
 * of packed valid ranges is lexicographic by start and then end. Ordinary {@link java.util.Arrays#sort(long[])} can
 * therefore sort them without allocating record instances.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=packedRanges :
 * final long[] packed = {
 *         TextRange.pack(7, 9),
 *         TextRange.pack(2, 5),
 *         TextRange.pack(2, 3)
 * };
 * Arrays.sort(packed);
 * // TextRange[start=2, end=3]
 * return TextRange.unpack(packed[0]);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * The record is immutable and thread-safe.
 *
 * @param start the inclusive UTF-16 start offset
 * @param end the exclusive UTF-16 end offset
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SourceText#slice(TextRange)
 */
public record TextRange(@Range(from = 0, to = Integer.MAX_VALUE) int start,
                        @Range(from = 0, to = Integer.MAX_VALUE) int end) {

    /**
     * Validates and creates a half-open range.
     *
     * @throws IllegalArgumentException if the endpoints do not satisfy {@code 0 <= start <= end}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public TextRange {
        validate(start, end);
    }

    /**
     * Creates a half-open range with the given endpoints.
     *
     * @param start the inclusive UTF-16 start offset
     * @param end the exclusive UTF-16 end offset
     * @return a new range {@code [start, end)}
     * @throws IllegalArgumentException if the endpoints do not satisfy {@code 0 <= start <= end}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static TextRange of(@Range(from = 0, to = Integer.MAX_VALUE) final int start,
                               @Range(from = 0, to = Integer.MAX_VALUE) final int end) {
        return new TextRange(start, end);
    }

    /**
     * Creates an empty range at an offset.
     *
     * @param offset the non-negative start and end offset
     * @return a new range {@code [offset, offset)}
     * @throws IllegalArgumentException if {@code offset} is negative
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static TextRange empty(@Range(from = 0, to = Integer.MAX_VALUE) final int offset) {
        return new TextRange(offset, offset);
    }

    /**
     * Returns the number of UTF-16 code units covered by the range.
     *
     * @return {@code end - start}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int length() {
        return this.end - this.start;
    }

    /**
     * Reports whether both endpoints are equal.
     *
     * @return {@code true} when the range contains no offset
     */
    @Contract(pure = true)
    public boolean isEmpty() {
        return this.start == this.end;
    }

    /**
     * Reports whether an offset lies inside the half-open range.
     *
     * <p>Negative offsets and the exclusive end are not contained. An empty range contains no offset.
     *
     * @param offset the offset to test; any {@code int} is accepted
     * @return {@code true} if {@code start <= offset < end}
     */
    @Contract(pure = true)
    public boolean contains(final int offset) {
        return this.start <= offset && offset < this.end;
    }

    /**
     * Reports whether another range lies wholly within this range.
     *
     * <p>An empty range at this range's exclusive end is contained because both of its endpoints are on the boundary.
     *
     * @param other the range to test
     * @return {@code true} if both endpoints of {@code other} lie within this range's closed endpoint interval
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Contract(pure = true)
    public boolean contains(@NotNull final TextRange other) {
        Objects.requireNonNull(other, "other");
        return this.start <= other.start && other.end <= this.end;
    }

    /**
     * Reports whether this range and another range have a non-empty overlap.
     *
     * <p>Touching ranges and empty ranges do not intersect.
     *
     * @param other the range to test
     * @return {@code true} if the intersection contains at least one offset
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Contract(pure = true)
    public boolean intersects(@NotNull final TextRange other) {
        Objects.requireNonNull(other, "other");
        return Math.max(this.start, other.start) < Math.min(this.end, other.end);
    }

    /**
     * Returns the smallest range covering this range and another range.
     *
     * <p>If the ranges are disjoint, the returned range includes the gap between them.
     *
     * @param other the range to cover together with this range
     * @return a new range from the lesser start to the greater end
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public TextRange cover(@NotNull final TextRange other) {
        Objects.requireNonNull(other, "other");
        return new TextRange(Math.min(this.start, other.start), Math.max(this.end, other.end));
    }

    /**
     * Returns a range translated by a signed number of UTF-16 code units.
     *
     * <p>Both additions are evaluated without {@code int} overflow. Shifting by zero returns an equal range.
     *
     * @param delta the signed displacement applied to both endpoints
     * @return a new shifted range
     * @throws IllegalArgumentException if either shifted endpoint leaves {@code [0, 2147483647]}
     */
    @NotNull
    @Contract(pure = true)
    public TextRange shift(final int delta) {
        final long shiftedStart = (long) this.start + delta;
        final long shiftedEnd = (long) this.end + delta;
        if (shiftedStart < 0L || shiftedEnd > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(
                    "cannot shift [" + this.start + ", " + this.end + ") by " + delta
                            + ": the result leaves [0, 2147483647]");
        }
        return new TextRange((int) shiftedStart, (int) shiftedEnd);
    }

    /**
     * Encodes the range in the packed representation.
     *
     * @return the same value as {@code pack(start(), end())}
     */
    @Contract(pure = true)
    public long packed() {
        return ((long) this.start << 32) | (long) this.end;
    }

    /**
     * Encodes two valid endpoints in one non-negative {@code long}.
     *
     * <p>The high 32 bits contain {@code start} and the low 32 bits contain {@code end}. For valid ranges,
     * {@link Long#compare(long, long)} has the sign of lexicographic endpoint comparison. The result is zero only for
     * {@code [0, 0)}.
     *
     * @param start the inclusive UTF-16 start offset
     * @param end the exclusive UTF-16 end offset
     * @return the packed endpoints
     * @throws IllegalArgumentException if the endpoints do not satisfy {@code 0 <= start <= end}
     */
    @Contract(pure = true)
    public static long pack(@Range(from = 0, to = Integer.MAX_VALUE) final int start,
                            @Range(from = 0, to = Integer.MAX_VALUE) final int end) {
        validate(start, end);
        return ((long) start << 32) | (long) end;
    }

    /**
     * Extracts the signed high 32-bit field of a packed value.
     *
     * <p>No validation is performed. A value not produced by {@link #pack(int, int)} may therefore yield a negative or
     * otherwise invalid range start.
     *
     * @param packed the bit pattern to inspect
     * @return the high 32 bits interpreted as an {@code int}
     */
    @Contract(pure = true)
    public static int startOf(final long packed) {
        return (int) (packed >>> 32);
    }

    /**
     * Extracts the signed low 32-bit field of a packed value.
     *
     * <p>No validation is performed. A value not produced by {@link #pack(int, int)} may therefore yield a negative or
     * otherwise invalid range end.
     *
     * @param packed the bit pattern to inspect
     * @return the low 32 bits interpreted as an {@code int}
     */
    @Contract(pure = true)
    public static int endOf(final long packed) {
        return (int) packed;
    }

    /**
     * Decodes and validates a packed range.
     *
     * @param packed the bit pattern whose high and low fields are the endpoints
     * @return a new range containing the extracted endpoints
     * @throws IllegalArgumentException if the extracted endpoints do not satisfy {@code 0 <= start <= end}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static TextRange unpack(final long packed) {
        return new TextRange(startOf(packed), endOf(packed));
    }

    /**
     * Enforces the endpoint invariant for every construction and encoding path.
     *
     * @param start the proposed inclusive start
     * @param end the proposed exclusive end
     * @throws IllegalArgumentException if the endpoints do not satisfy {@code 0 <= start <= end}
     */
    private static void validate(final int start, final int end) {
        if (start < 0 || end < start) {
            throw new IllegalArgumentException(
                    "invalid text range [" + start + ", " + end + "): requires 0 <= start <= end");
        }
    }
}
