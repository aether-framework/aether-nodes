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

package de.splatgames.aether.nodes.diagnostic.render.internal;

import de.splatgames.aether.nodes.diagnostic.render.GlyphSet;
import java.util.Arrays;
import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Stores one prepared source line and bidirectional maps between source offsets, cells and prepared-text indices.
 *
 * <p>Printable ASCII without tabs uses no mapping arrays: source, prepared-text and column deltas are identical. Other
 * lines store three {@code int} arrays and one bit set over the cluster boundaries. Queries snap only at grapheme
 * boundaries and use binary search, so a combining sequence or surrogate pair is never split.
 *
 * <p>Instances are immutable and thread-safe after construction. The type is internal rendering infrastructure and is
 * not public API.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class LineCells {

    /**
     * Prepared printable text with no source terminator.
     */
    @NotNull
    private final String text;

    /**
     * Inclusive source range start.
     */
    private final int sourceStart;

    /**
     * Exclusive source range end.
     */
    private final int sourceEnd;

    /**
     * Total prepared display columns.
     */
    private final int width;

    /**
     * Number of grapheme clusters.
     */
    private final int clusterCount;

    /**
     * Cluster source starts plus the end sentinel, absent on the simple path.
     */
    @Nullable
    private final int[] sourceOffsets;

    /**
     * Cluster display columns plus the width sentinel, absent on the simple path.
     */
    @Nullable
    private final int[] columns;

    /**
     * Prepared string indices plus the length sentinel, absent on the simple path.
     */
    @Nullable
    private final int[] preparedIndices;

    /**
     * Escaped-cluster flags, absent on the simple path.
     */
    @Nullable
    private final long[] escaped;

    /**
     * Stores one already prepared line and optional general-path maps.
     *
     * @param text the prepared printable text
     * @param sourceStart the source range start
     * @param sourceEnd the source range end
     * @param width the total display width
     * @param clusterCount the grapheme-cluster count
     * @param sourceOffsets source boundary map, or {@code null} for simple ASCII
     * @param columns display-column boundary map, or {@code null} for simple ASCII
     * @param preparedIndices prepared-index boundary map, or {@code null} for simple ASCII
     * @param escaped escaped-cluster bit set, or {@code null} for simple ASCII
     */
    private LineCells(@NotNull final String text, final int sourceStart, final int sourceEnd, final int width,
                      final int clusterCount, @Nullable final int[] sourceOffsets, @Nullable final int[] columns,
                      @Nullable final int[] preparedIndices, @Nullable final long[] escaped) {
        this.text = text;
        this.sourceStart = sourceStart;
        this.sourceEnd = sourceEnd;
        this.width = width;
        this.clusterCount = clusterCount;
        this.sourceOffsets = sourceOffsets;
        this.columns = columns;
        this.preparedIndices = preparedIndices;
        this.escaped = escaped;
    }

    /**
     * Prepares a source range as one printable line.
     *
     * <p>The caller normally passes a line's content range without its terminator. Tabs expand from display column
     * zero; unsafe controls and formatting characters become visible. Work and retained storage are linear in the
     * UTF-16 range. A 100,000-cluster general-path line retains approximately 1.2 MB of mapping arrays, while a
     * printable ASCII line retains no arrays regardless of length.
     *
     * @param text the source text containing the line
     * @param start the inclusive line-content start
     * @param end the exclusive line-content end
     * @param tabWidth the tab stop width in {@code [1, 16]}
     * @param glyphs the renderer-owned glyph repertoire
     * @return a new immutable prepared line
     * @throws NullPointerException if {@code text} or {@code glyphs} is {@code null}
     * @throws IndexOutOfBoundsException if the endpoints do not satisfy
     *         {@code 0 <= start <= end <= text.length()}
     * @throws IllegalArgumentException if {@code tabWidth} is outside {@code [1, 16]}
     */
    @NotNull
    @Contract(value = "_, _, _, _, _ -> new", pure = true)
    public static LineCells prepare(@NotNull final CharSequence text, final int start, final int end,
                                    final int tabWidth, @NotNull final GlyphSet glyphs) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(glyphs, "glyphs");
        Objects.checkFromToIndex(start, end, text.length());
        if (tabWidth < 1 || tabWidth > 16) {
            throw new IllegalArgumentException("tabWidth must be in [1, 16]: " + tabWidth);
        }
        if (isSimple(text, start, end)) {
            final String prepared = text.subSequence(start, end).toString();
            return new LineCells(prepared, start, end, end - start, end - start,
                    null, null, null, null);
        }

        final int[] sourceOffsets = TextSanitizer.clusterStarts(text, start, end);
        final int count = sourceOffsets.length - 1;
        final int[] columns = new int[count + 1];
        final int[] preparedIndices = new int[count + 1];
        final long[] escaped = new long[(count + 64) >>> 6];
        final StringBuilder prepared = new StringBuilder(end - start);
        int column = 0;
        for (int index = 0; index < count; index++) {
            columns[index] = column;
            preparedIndices[index] = prepared.length();
            if (TextSanitizer.escapes(text, sourceOffsets[index], sourceOffsets[index + 1], glyphs)) {
                escaped[index >>> 6] |= 1L << (index & 63);
            }
            final int clusterWidth = TextSanitizer.appendCluster(prepared, text, sourceOffsets[index],
                    sourceOffsets[index + 1], column, tabWidth, glyphs);
            column = saturatedAdd(column, clusterWidth);
        }
        columns[count] = column;
        preparedIndices[count] = prepared.length();
        return new LineCells(prepared.toString(), start, end, column, count,
                sourceOffsets, columns, preparedIndices, escaped);
    }

    /**
     * Returns the prepared line without a source terminator, tab or unsafe raw control.
     *
     * @return the immutable prepared text
     */
    @NotNull
    @Contract(pure = true)
    public String text() {
        return this.text;
    }

    /**
     * Returns the line's total terminal-cell width.
     *
     * @return the display width, saturated at {@link Integer#MAX_VALUE}
     */
    @Contract(pure = true)
    public int width() {
        return this.width;
    }

    /**
     * Returns the number of grapheme clusters in the source range.
     *
     * @return the cluster count
     */
    @Contract(pure = true)
    public int clusterCount() {
        return this.clusterCount;
    }

    /**
     * Returns the source range's inclusive start offset.
     *
     * @return the original {@code start} argument
     */
    @Contract(pure = true)
    public int sourceStart() {
        return this.sourceStart;
    }

    /**
     * Maps a source offset to a display column, snapping inside a cluster to its left edge.
     *
     * <p>Offsets outside the prepared range clamp to the nearest boundary.
     *
     * @param offset the source offset to map
     * @return a display column in {@code [0, width()]}
     */
    @Contract(pure = true)
    public int columnAt(final int offset) {
        final int clamped = clamp(offset, this.sourceStart, this.sourceEnd);
        if (this.sourceOffsets == null) {
            return clamped - this.sourceStart;
        }
        final int found = Arrays.binarySearch(this.sourceOffsets, clamped);
        final int index = found >= 0 ? found : -found - 2;
        return this.requiredColumns()[index];
    }

    /**
     * Maps a source end offset to a display column, snapping inside a cluster to its right edge.
     *
     * <p>Offsets outside the prepared range clamp to the nearest boundary. An offset exactly on a cluster boundary is
     * not advanced.
     *
     * @param offset the source end offset to map
     * @return a display column in {@code [0, width()]}
     */
    @Contract(pure = true)
    public int endColumnAt(final int offset) {
        final int clamped = clamp(offset, this.sourceStart, this.sourceEnd);
        if (this.sourceOffsets == null) {
            return clamped - this.sourceStart;
        }
        final int found = Arrays.binarySearch(this.sourceOffsets, clamped);
        final int index = found >= 0 ? found : -found - 1;
        return this.requiredColumns()[index];
    }

    /**
     * Maps a display column to the prepared-text index at its cluster's left edge.
     *
     * <p>Columns outside the prepared width clamp to the nearest boundary. {@code width()} maps to
     * {@code text().length()}.
     *
     * @param column the display column to map
     * @return an index in the prepared string
     */
    @Contract(pure = true)
    public int indexAtColumn(final int column) {
        final int clamped = clamp(column, 0, this.width);
        if (this.columns == null) {
            return clamped;
        }
        final int found = Arrays.binarySearch(this.columns, clamped);
        final int index = found >= 0 ? found : -found - 2;
        return this.requiredPreparedIndices()[index];
    }

    /**
     * Returns one cluster boundary's source offset.
     *
     * <p>Index {@code clusterCount()} selects the terminal sentinel.
     *
     * @param index the cluster or terminal-boundary index
     * @return the source offset at that boundary
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, clusterCount()]}
     */
    @Contract(pure = true)
    public int offsetOfCluster(final int index) {
        Objects.checkIndex(index, this.clusterCount + 1);
        return this.sourceOffsets == null ? this.sourceStart + index : this.sourceOffsets[index];
    }

    /**
     * Returns one cluster boundary's display column.
     *
     * <p>Index {@code clusterCount()} selects the width sentinel.
     *
     * @param index the cluster or terminal-boundary index
     * @return the display column at that boundary
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, clusterCount()]}
     */
    @Contract(pure = true)
    public int columnOfCluster(final int index) {
        Objects.checkIndex(index, this.clusterCount + 1);
        return this.columns == null ? index : this.columns[index];
    }

    /**
     * Returns one cluster boundary's prepared-text index.
     *
     * <p>Index {@code clusterCount()} selects the string-length sentinel.
     *
     * @param index the cluster or terminal-boundary index
     * @return the prepared-text index at that boundary
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, clusterCount()]}
     */
    @Contract(pure = true)
    public int indexOfCluster(final int index) {
        Objects.checkIndex(index, this.clusterCount + 1);
        return this.preparedIndices == null ? index : this.preparedIndices[index];
    }

    /**
     * Reports whether one cluster is represented entirely by explicit Unicode escapes.
     *
     * @param index the cluster index
     * @return {@code true} when the prepared form contains one or more {@code <U+XXXX>} spellings
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, clusterCount())}
     */
    @Contract(pure = true)
    public boolean isEscaped(final int index) {
        Objects.checkIndex(index, this.clusterCount);
        return this.escaped != null && (this.escaped[index >>> 6] & 1L << (index & 63)) != 0L;
    }

    /**
     * Returns a bounded summary without dumping a long source line.
     *
     * @return width, cluster count and at most 64 prepared UTF-16 units
     */
    @NotNull
    @Override
    public String toString() {
        final String shown = this.text.length() <= 64 ? this.text : this.text.substring(0, 61) + "...";
        return "LineCells[width=" + this.width + ", clusters=" + this.clusterCount + ", text=" + shown + "]";
    }

    /**
     * Reports whether source and prepared cells have identical single-code-unit coordinates.
     *
     * @param text the text containing the validated range
     * @param start the inclusive range start
     * @param end the exclusive range end
     * @return {@code true} when every code unit is printable ASCII
     */
    @Contract(pure = true)
    private static boolean isSimple(@NotNull final CharSequence text, final int start, final int end) {
        for (int index = start; index < end; index++) {
            final char value = text.charAt(index);
            if (value < 0x20 || value > 0x7E) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns the general-path column array after an invariant established it is present.
     *
     * @return the non-null display-column map
     * @throws NullPointerException if construction invariants are broken
     */
    @NotNull
    private int[] requiredColumns() {
        return Objects.requireNonNull(this.columns, "columns");
    }

    /**
     * Returns the general-path prepared-index array after an invariant established it is present.
     *
     * @return the non-null prepared-index map
     * @throws NullPointerException if construction invariants are broken
     */
    @NotNull
    private int[] requiredPreparedIndices() {
        return Objects.requireNonNull(this.preparedIndices, "preparedIndices");
    }

    /**
     * Clamps one integer to inclusive bounds.
     *
     * @param value the value to clamp
     * @param minimum the inclusive lower bound
     * @param maximum the inclusive upper bound
     * @return the nearest in-range value
     */
    @Contract(pure = true)
    private static int clamp(final int value, final int minimum, final int maximum) {
        return Math.max(minimum, Math.min(value, maximum));
    }

    /**
     * Adds two non-negative widths without wrapping.
     *
     * @param left the first width
     * @param right the second width
     * @return the exact sum or {@link Integer#MAX_VALUE}
     */
    @Contract(pure = true)
    private static int saturatedAdd(final int left, final int right) {
        final long sum = (long) left + right;
        return sum >= Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) sum;
    }
}
