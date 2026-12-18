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
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Arrays;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Maps UTF-16 source offsets to lines and columns and back.
 *
 * <h2>Usage</h2>
 * A line's content excludes its terminator, while its end includes the terminator. These two boundaries make it
 * possible to extract either representation without recognizing line endings again.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=lineContents :
 * final SourceText text = SourceText.of("list.txt", "alpha\r\nbeta\rgamma\n");
 * final LineMap lines = text.lines();
 * final List<String> contents = new ArrayList<>();
 * for (int line = 0; line < lines.lineCount(); line++) {
 *     contents.add(text.slice(lines.lineStart(line), lines.lineContentEnd(line)));
 * }
 * // ["alpha", "beta", "gamma", ""]
 * return List.copyOf(contents);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Line model</h2>
 * The recognized terminators are LF, CRLF as one terminator, and lone CR. U+0085, U+2028 and U+2029 remain ordinary
 * content. Every text has at least one line, and a terminator at the end creates an empty final line. The end-of-text
 * offset belongs to the final line. An offset between CR and LF belongs to the preceding line; column conversion clamps
 * it to that line's content end.
 *
 * <h2>Columns</h2>
 * Columns are computed in a requested {@link ColumnUnit}; they are never stored in the map. Non-UTF-16 units snap an
 * offset inside a surrogate pair to the pair's start, and grapheme columns also snap inside a cluster. UTF-8 columns
 * saturate at {@link Integer#MAX_VALUE}. Inverse conversion clamps a line beyond the map to end of text, clamps a
 * column beyond a line to its content end. A column inside a code point, pair or cluster snaps to that unit's start.
 *
 * <p>For an offset outside a terminator and, for UTF-16, code-point and UTF-8 units, not between the high and low
 * surrogates of a pair, {@code offsetOf(lineColumn(offset, unit), unit) == offset}. For grapheme units, the guarantee
 * instead requires a cluster boundary. The exception is a UTF-8 column whose exact byte count exceeds
 * {@link Integer#MAX_VALUE}, because the forward value is saturated. These rules are compatible with Language Server
 * Protocol position handling when {@link PositionEncoding#columnUnit()} selects the unit.
 *
 * <h2>Thread safety</h2>
 * Instances are logically immutable and thread-safe. A racy last-line hint stores only valid indices and affects only
 * lookup speed. The lazily computed ASCII index is fully constructed before publication; concurrent first callers may
 * perform the same deterministic scan more than once.
 *
 * <h2>Performance</h2>
 * Construction performs one bounded linear pass over the retained in-memory {@link String} and stores four bytes per
 * line start. General line lookup is logarithmic in the line count, with constant-time hits for the last and following
 * line. Column conversion is linear in the relevant line prefix. Grapheme conversion also scans the complete cluster
 * containing a requested offset that is not already a cluster boundary. The first ASCII query scans the complete text
 * and, when it finds non-ASCII content, performs a second scan to index individual lines. Afterwards every column unit
 * on an ASCII line is answered in constant time.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SourceText#lines()
 * @see LineColumn
 */
public final class LineMap {

    /**
     * Matches one extended grapheme cluster using the running JDK's Unicode rules.
     *
     * <p>{@link Pattern} is immutable and safe to share; each conversion creates its own short-lived matcher and limits
     * it to one line's content, avoiding a substring and avoiding segmentation of the unused suffix.
     */
    @NotNull
    private static final Pattern GRAPHEME_CLUSTER = Pattern.compile("\\X");

    /**
     * Caps the line-start array at the JDK collections implementation's soft maximum array length.
     *
     * <p>The value is {@link Integer#MAX_VALUE} minus eight, mirroring the headroom used by JDK array growth code.
     */
    private static final int MAX_LINE_COUNT = Integer.MAX_VALUE - 8;

    /**
     * Retains the immutable text whose offsets the map describes.
     */
    @NotNull
    private final String text;

    /**
     * Stores one strictly increasing UTF-16 start per line, beginning with zero.
     */
    @NotNull
    private final int[] lineStarts;

    /**
     * Hints the most recent {@link #lineOf(int)} result for repeated and sequential access.
     *
     * <p>Only valid line indices are written. Java guarantees atomic reads and writes of {@code int}; a racing caller
     * therefore observes only a valid hint, and a stale hint falls back to binary search without changing the answer.
     */
    private int lastLine;

    /**
     * Publishes the whole-text flag and per-line bits together after their lazy scan completes.
     */
    @Nullable
    private volatile AsciiIndex ascii;

    /**
     * Builds a map for an immutable string retained by {@link SourceText}.
     *
     * @param text the complete source text
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws OutOfMemoryError if the line count exceeds the JVM's reliable soft array-length limit
     */
    LineMap(@NotNull final String text) {
        this.text = Objects.requireNonNull(text, "text");
        this.lineStarts = new LineStartsBuilder(this.text).scan();
    }

    /**
     * Returns the number of lines, including an empty final line after a trailing terminator.
     *
     * @return at least one
     */
    @Contract(pure = true)
    public @Range(from = 1, to = Integer.MAX_VALUE) int lineCount() {
        return this.lineStarts.length;
    }

    /**
     * Returns the zero-based line containing an offset.
     *
     * <p>The end-of-text offset belongs to the final line. A position between CR and LF belongs to the CR's line.
     *
     * @param offset a UTF-16 offset in {@code [0, text length]}
     * @return the greatest line index whose start does not exceed {@code offset}
     * @throws IndexOutOfBoundsException if {@code offset} lies outside {@code [0, text length]}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int lineOf(
            @Range(from = 0, to = Integer.MAX_VALUE) final int offset) {
        this.checkOffset(offset);

        final int cached = this.lastLine;
        final int count = this.lineStarts.length;
        if (this.lineStarts[cached] <= offset
                && (cached + 1 == count || offset < this.lineStarts[cached + 1])) {
            return cached;
        }

        final int following = cached + 1;
        if (this.lineStarts[cached] <= offset
                && following < count
                && this.lineStarts[following] <= offset
                && (following + 1 == count || offset < this.lineStarts[following + 1])) {
            this.lastLine = following;
            return following;
        }

        final int found = Arrays.binarySearch(this.lineStarts, offset);
        final int answer = found >= 0 ? found : -found - 2;
        if (answer != cached) {
            this.lastLine = answer;
        }
        return answer;
    }

    /**
     * Returns a line's inclusive UTF-16 start offset.
     *
     * @param line the zero-based line index
     * @return the first offset belonging to the line
     * @throws IndexOutOfBoundsException if {@code line} is outside {@code [0, lineCount())}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int lineStart(
            @Range(from = 0, to = Integer.MAX_VALUE) final int line) {
        this.checkLine(line);
        return this.lineStarts[line];
    }

    /**
     * Returns a line's exclusive UTF-16 end offset including its terminator.
     *
     * @param line the zero-based line index
     * @return the following line's start, or the text length for the final line
     * @throws IndexOutOfBoundsException if {@code line} is outside {@code [0, lineCount())}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int lineEnd(
            @Range(from = 0, to = Integer.MAX_VALUE) final int line) {
        this.checkLine(line);
        return line + 1 < this.lineStarts.length ? this.lineStarts[line + 1] : this.text.length();
    }

    /**
     * Returns a line's exclusive UTF-16 content end before its terminator.
     *
     * @param line the zero-based line index
     * @return the end offset excluding LF, CRLF or lone CR
     * @throws IndexOutOfBoundsException if {@code line} is outside {@code [0, lineCount())}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int lineContentEnd(
            @Range(from = 0, to = Integer.MAX_VALUE) final int line) {
        this.checkLine(line);
        final int end = line + 1 < this.lineStarts.length ? this.lineStarts[line + 1] : this.text.length();
        return end - this.terminatorLengthUnchecked(line, end);
    }

    /**
     * Returns the number of UTF-16 code units in a line's terminator.
     *
     * @param line the zero-based line index
     * @return {@code 0} for the final line, {@code 2} for CRLF, or {@code 1} for LF or lone CR
     * @throws IndexOutOfBoundsException if {@code line} is outside {@code [0, lineCount())}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = 2) int terminatorLength(
            @Range(from = 0, to = Integer.MAX_VALUE) final int line) {
        this.checkLine(line);
        final int end = line + 1 < this.lineStarts.length ? this.lineStarts[line + 1] : this.text.length();
        return this.terminatorLengthUnchecked(line, end);
    }

    /**
     * Reports whether a line's content consists only of UTF-16 units below U+0080.
     *
     * <p>The terminator is excluded. The first ASCII query scans the complete text and, for non-ASCII text, scans line
     * contents to publish all individual answers together.
     *
     * @param line the zero-based line index
     * @return {@code true} if every content code unit is ASCII
     * @throws IndexOutOfBoundsException if {@code line} is outside {@code [0, lineCount())}
     */
    @Contract(pure = true)
    public boolean isAsciiLine(@Range(from = 0, to = Integer.MAX_VALUE) final int line) {
        this.checkLine(line);
        final AsciiIndex index = this.asciiIndex();
        if (index.allAscii) {
            return true;
        }
        final long[] bits = index.lineBits;
        return bits != null && (bits[line >>> 6] & (1L << (line & 63))) != 0L;
    }

    /**
     * Reports whether every UTF-16 unit in the text is below U+0080.
     *
     * <p>The first ASCII query scans the complete text and builds individual line answers when needed.
     *
     * @return {@code true} if the complete text is ASCII
     */
    @Contract(pure = true)
    public boolean isAscii() {
        return this.asciiIndex().allAscii;
    }

    /**
     * Converts an offset to its zero-based line and column.
     *
     * <p>An offset in a terminator maps to the preceding line's content-end column. Unit-specific snapping follows the
     * rules documented by {@link ColumnUnit}.
     *
     * @param offset a UTF-16 offset in {@code [0, text length]}
     * @param unit the unit in which to count the column
     * @return a new line-column value
     * @throws NullPointerException if {@code unit} is {@code null}
     * @throws IndexOutOfBoundsException if {@code offset} lies outside {@code [0, text length]}
     */
    @NotNull
    @Contract(pure = true)
    public LineColumn lineColumn(@Range(from = 0, to = Integer.MAX_VALUE) final int offset,
                                 @NotNull final ColumnUnit unit) {
        Objects.requireNonNull(unit, "unit");
        this.checkOffset(offset);
        final int line = this.lineOf(offset);
        return new LineColumn(line, this.columnOnLine(line, offset, unit));
    }

    /**
     * Converts an offset to a zero-based column on its containing line.
     *
     * <p>An offset in a terminator maps to the preceding line's content-end column. A UTF-8 result greater than
     * {@link Integer#MAX_VALUE} is saturated to that value.
     *
     * @param offset a UTF-16 offset in {@code [0, text length]}
     * @param unit the unit in which to count the column
     * @return the column measured from the containing line's start
     * @throws NullPointerException if {@code unit} is {@code null}
     * @throws IndexOutOfBoundsException if {@code offset} lies outside {@code [0, text length]}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int column(
            @Range(from = 0, to = Integer.MAX_VALUE) final int offset, @NotNull final ColumnUnit unit) {
        Objects.requireNonNull(unit, "unit");
        this.checkOffset(offset);
        final int line = this.lineOf(offset);
        return this.columnOnLine(line, offset, unit);
    }

    /**
     * Converts a non-negative line and column to a UTF-16 source offset.
     *
     * <p>A line beyond the map returns the text length. A column beyond the line returns its content end. A column that
     * falls inside a UTF-16 pair, UTF-8 sequence or grapheme cluster returns that unit's start. The method never throws
     * for non-negative line and column values.
     *
     * @param line the zero-based line, or any larger non-negative value to request end of text
     * @param column the non-negative column measured in {@code unit}
     * @param unit the unit in which {@code column} is expressed
     * @return an offset in the selected line's content, or the text length for a line beyond the map
     * @throws NullPointerException if {@code unit} is {@code null}
     * @throws IllegalArgumentException if {@code line} or {@code column} is negative
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int offsetOf(
            @Range(from = 0, to = Integer.MAX_VALUE) final int line,
            @Range(from = 0, to = Integer.MAX_VALUE) final int column,
            @NotNull final ColumnUnit unit) {
        Objects.requireNonNull(unit, "unit");
        if (line < 0) {
            throw new IllegalArgumentException("line must not be negative: " + line);
        }
        if (column < 0) {
            throw new IllegalArgumentException("column must not be negative: " + column);
        }
        if (line >= this.lineStarts.length) {
            return this.text.length();
        }

        final int start = this.lineStarts[line];
        final int contentEnd = this.lineContentEnd(line);
        final int width = contentEnd - start;
        return switch (unit) {
            case UTF16 -> {
                final int offset = column >= width ? contentEnd : start + column;
                yield start < offset
                        && offset < contentEnd
                        && this.isHighLowPair(offset - 1)
                        ? offset - 1
                        : offset;
            }
            case CODE_POINT -> {
                if (this.isAsciiLine(line)) {
                    yield column >= width ? contentEnd : start + column;
                }
                int offset = start;
                int remaining = column;
                while (offset < contentEnd && remaining > 0) {
                    offset += this.isHighLowPair(offset) && offset + 1 < contentEnd ? 2 : 1;
                    remaining--;
                }
                yield offset;
            }
            case UTF8 -> {
                if (this.isAsciiLine(line)) {
                    yield column >= width ? contentEnd : start + column;
                }
                int offset = start;
                long consumed = 0L;
                while (offset < contentEnd) {
                    final char current = this.text.charAt(offset);
                    final boolean pair = Character.isHighSurrogate(current)
                            && offset + 1 < contentEnd
                            && Character.isLowSurrogate(this.text.charAt(offset + 1));
                    final int bytes;
                    if (current < 0x80) {
                        bytes = 1;
                    } else if (current < 0x800) {
                        bytes = 2;
                    } else if (pair) {
                        bytes = 4;
                    } else {
                        bytes = 3;
                    }
                    if (consumed + bytes > column) {
                        break;
                    }
                    consumed += bytes;
                    offset += pair ? 2 : 1;
                }
                yield offset;
            }
            case GRAPHEME -> {
                if (this.isAsciiLine(line)) {
                    yield column >= width ? contentEnd : start + column;
                }
                final Matcher matcher = GRAPHEME_CLUSTER.matcher(this.text).region(start, contentEnd);
                int offset = start;
                int remaining = column;
                while (remaining > 0 && matcher.find()) {
                    offset = matcher.end();
                    remaining--;
                }
                yield offset;
            }
        };
    }

    /**
     * Converts a line-column value to a UTF-16 source offset.
     *
     * <p>The position does not store its unit; callers must pass the same unit that produced it. Clamping and snapping
     * are identical to {@link #offsetOf(int, int, ColumnUnit)}.
     *
     * @param position the non-negative line and column
     * @param unit the unit in which {@code position.column()} is expressed
     * @return an offset in the selected line's content, or the text length for a line beyond the map
     * @throws NullPointerException if {@code position} or {@code unit} is {@code null}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int offsetOf(@NotNull final LineColumn position,
                                                                 @NotNull final ColumnUnit unit) {
        Objects.requireNonNull(position, "position");
        return this.offsetOf(position.line(), position.column(), unit);
    }

    /**
     * Compares maps by the exact text from which their line starts are derived.
     *
     * @param other the value to compare
     * @return {@code true} if {@code other} maps equal text
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final LineMap that && this.text.equals(that.text));
    }

    /**
     * Returns the retained text's structural hash.
     *
     * @return a hash consistent with {@link #equals(Object)}
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return this.text.hashCode();
    }

    /**
     * Returns a bounded summary containing line count and UTF-16 length but not the text.
     *
     * @return a locale-independent summary in the form {@code LineMap[lines=n, length=m]}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "LineMap[lines=" + this.lineStarts.length + ", length=" + this.text.length() + "]";
    }

    /**
     * Rejects an offset outside the map's closed position interval.
     *
     * @param offset the offset to validate
     * @throws IndexOutOfBoundsException if {@code offset} lies outside {@code [0, text length]}
     */
    private void checkOffset(final int offset) {
        if (offset < 0 || offset > this.text.length()) {
            throw new IndexOutOfBoundsException(
                    "offset " + offset + " outside [0, " + this.text.length() + "]");
        }
    }

    /**
     * Rejects a line outside the map's half-open line interval.
     *
     * @param line the line to validate
     * @throws IndexOutOfBoundsException if {@code line} lies outside {@code [0, lineCount())}
     */
    private void checkLine(final int line) {
        if (line < 0 || line >= this.lineStarts.length) {
            throw new IndexOutOfBoundsException(
                    "line " + line + " outside [0, " + this.lineStarts.length + ")");
        }
    }

    /**
     * Returns a validated line's terminator length using its already computed end.
     *
     * @param line a valid line index
     * @param end the line end including any terminator
     * @return zero, one or two code units
     */
    private @Range(from = 0, to = 2) int terminatorLengthUnchecked(final int line, final int end) {
        if (line + 1 == this.lineStarts.length) {
            return 0;
        }
        return this.text.charAt(end - 1) == '\n'
                && end - 2 >= this.lineStarts[line]
                && this.text.charAt(end - 2) == '\r'
                ? 2
                : 1;
    }

    /**
     * Computes a column after the caller has validated and located the offset's line.
     *
     * @param line the valid line containing {@code offset}
     * @param offset a validated source offset
     * @param unit the non-null requested unit
     * @return the zero-based column, with UTF-8 saturation
     */
    private @Range(from = 0, to = Integer.MAX_VALUE) int columnOnLine(final int line,
            final int offset,
            @NotNull final ColumnUnit unit) {
        final int start = this.lineStarts[line];
        final int contentEnd = this.lineContentEnd(line);
        final int unclampedEnd = Math.min(offset, contentEnd);
        if (unit == ColumnUnit.UTF16) {
            return unclampedEnd - start;
        }
        final int end = start < unclampedEnd
                && unclampedEnd < contentEnd
                && this.isHighLowPair(unclampedEnd - 1)
                ? unclampedEnd - 1
                : unclampedEnd;
        if (end == start) {
            return 0;
        }
        if (this.isAsciiLine(line)) {
            return end - start;
        }
        return switch (unit) {
            case UTF16 -> unclampedEnd - start;
            case CODE_POINT -> this.text.codePointCount(start, end);
            case UTF8 -> this.utf8Column(start, end);
            case GRAPHEME -> this.graphemeColumn(start, contentEnd, end);
        };
    }

    /**
     * Counts UTF-8 bytes over a line prefix, treating a lone surrogate as U+FFFD.
     *
     * @param start the inclusive line start
     * @param end the snapped exclusive prefix end
     * @return the byte count saturated at {@link Integer#MAX_VALUE}
     */
    private @Range(from = 0, to = Integer.MAX_VALUE) int utf8Column(final int start, final int end) {
        long bytes = 0L;
        int offset = start;
        while (offset < end) {
            final char current = this.text.charAt(offset);
            if (current < 0x80) {
                bytes++;
                offset++;
            } else if (current < 0x800) {
                bytes += 2L;
                offset++;
            } else if (Character.isHighSurrogate(current)
                    && offset + 1 < end
                    && Character.isLowSurrogate(this.text.charAt(offset + 1))) {
                bytes += 4L;
                offset += 2;
            } else {
                bytes += 3L;
                offset++;
            }
        }
        return (int) Math.min(bytes, Integer.MAX_VALUE);
    }

    /**
     * Counts complete grapheme-cluster matches ending within a snapped line prefix.
     *
     * @param start the inclusive line start
     * @param contentEnd the exclusive line content end used as the matcher region
     * @param end the snapped exclusive prefix end
     * @return the number of clusters whose end does not exceed {@code end}
     */
    private @Range(from = 0, to = Integer.MAX_VALUE) int graphemeColumn(final int start,
            final int contentEnd,
            final int end) {
        final Matcher matcher = GRAPHEME_CLUSTER.matcher(this.text).region(start, contentEnd);
        int clusters = 0;
        while (matcher.find()) {
            if (matcher.end() > end) {
                break;
            }
            clusters++;
            if (matcher.end() == end) {
                break;
            }
        }
        return clusters;
    }

    /**
     * Returns the complete lazily computed ASCII index, accepting duplicate racing computation.
     *
     * @return the published or newly built index
     */
    @NotNull
    private AsciiIndex asciiIndex() {
        final AsciiIndex cached = this.ascii;
        if (cached != null) {
            return cached;
        }
        final AsciiIndex built = this.buildAsciiIndex();
        this.ascii = built;
        return built;
    }

    /**
     * Scans the text and builds whole-text and per-line ASCII answers as one publication unit.
     *
     * @return a complete deterministic ASCII index
     */
    @NotNull
    private AsciiIndex buildAsciiIndex() {
        int accumulator = 0;
        for (int offset = 0; offset < this.text.length(); offset++) {
            accumulator |= this.text.charAt(offset);
        }
        if (accumulator < 0x80) {
            return new AsciiIndex(true, null);
        }

        final long[] bits = new long[(this.lineStarts.length + 63) >>> 6];
        for (int line = 0; line < this.lineStarts.length; line++) {
            final int end = this.lineContentEnd(line);
            if (this.isAsciiContent(this.lineStarts[line], end)) {
                bits[line >>> 6] |= 1L << (line & 63);
            }
        }
        return new AsciiIndex(false, bits);
    }

    /**
     * Scans one content range for a UTF-16 unit at or above U+0080.
     *
     * @param start the inclusive content start
     * @param end the exclusive content end
     * @return {@code true} if the complete range is ASCII
     */
    private boolean isAsciiContent(final int start, final int end) {
        int accumulator = 0;
        for (int offset = start; offset < end; offset++) {
            accumulator |= this.text.charAt(offset);
        }
        return accumulator < 0x80;
    }

    /**
     * Reports whether an index begins a valid high-low surrogate pair in the retained text.
     *
     * @param indexOfHigh the proposed high-surrogate index
     * @return {@code true} if that code unit is high and the following code unit is low
     */
    private boolean isHighLowPair(final int indexOfHigh) {
        return indexOfHigh >= 0
                && indexOfHigh + 1 < this.text.length()
                && Character.isHighSurrogate(this.text.charAt(indexOfHigh))
                && Character.isLowSurrogate(this.text.charAt(indexOfHigh + 1));
    }

    /**
     * Publishes related ASCII cache data atomically through one volatile reference.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class AsciiIndex {

        /**
         * Records whether the entire text is ASCII, in which case no bit array is needed.
         */
        private final boolean allAscii;

        /**
         * Marks ASCII lines by bit when the text contains at least one non-ASCII unit.
         */
        @Nullable
        private final long[] lineBits;

        /**
         * Creates one complete publication unit.
         *
         * @param allAscii whether every text code unit is ASCII
         * @param lineBits per-line bits, or {@code null} when {@code allAscii} is {@code true}
         */
        private AsciiIndex(final boolean allAscii, @Nullable final long[] lineBits) {
            this.allAscii = allAscii;
            this.lineBits = lineBits;
        }
    }

    /**
     * Builds exact line-start storage while keeping mutable scan cursors out of the immutable map.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class LineStartsBuilder {

        /**
         * Retains the immutable text only for the duration of construction.
         */
        @NotNull
        private final String text;

        /**
         * Holds the growable line starts until trimmed to their exact count.
         */
        @NotNull
        private int[] starts;

        /**
         * Counts initialized entries in {@link #starts}.
         */
        private int count;

        /**
         * Points to the next unconsumed LF, or {@code -1} when none remains.
         */
        private int lf;

        /**
         * Points to the next unconsumed CR, or {@code -1} when none remains.
         */
        private int cr;

        /**
         * Initializes line zero and both independent terminator cursors.
         *
         * @param text the complete source text
         */
        private LineStartsBuilder(@NotNull final String text) {
            this.text = text;
            this.starts = new int[Math.min(text.length() / 40 + 2, 65_536)];
            this.starts[0] = 0;
            this.count = 1;
            this.lf = text.indexOf('\n');
            this.cr = text.indexOf('\r');
        }

        /**
         * Consumes terminators in source order and returns exact-length start storage.
         *
         * @return one strictly increasing start for every line
         * @throws OutOfMemoryError if another line would exceed {@link #MAX_LINE_COUNT}
         */
        @NotNull
        private int[] scan() {
            while (this.lf >= 0 || this.cr >= 0) {
                final int next = this.nextStart();
                this.append(next);
                if (this.lf >= 0 && this.lf < next) {
                    this.lf = this.text.indexOf('\n', next);
                }
                if (this.cr >= 0 && this.cr < next) {
                    this.cr = this.text.indexOf('\r', next);
                }
            }
            return this.count == this.starts.length
                    ? this.starts
                    : Arrays.copyOf(this.starts, this.count);
        }

        /**
         * Finds the start immediately after the earliest pending terminator.
         *
         * <p>A CR followed by LF consumes both cursors as one terminator.
         *
         * @return the next strictly greater line start
         */
        private int nextStart() {
            if (this.cr < 0 || (this.lf >= 0 && this.lf < this.cr)) {
                return this.lf + 1;
            }
            final int afterCr = this.cr + 1;
            return afterCr < this.text.length() && this.text.charAt(afterCr) == '\n' ? afterCr + 1 : afterCr;
        }

        /**
         * Adds one line start, doubling storage without crossing the soft array cap.
         *
         * @param start the next strictly greater line start
         * @throws OutOfMemoryError if another line would exceed {@link #MAX_LINE_COUNT}
         */
        private void append(final int start) {
            if (this.count == MAX_LINE_COUNT) {
                throw new OutOfMemoryError("line count exceeds " + MAX_LINE_COUNT);
            }
            if (this.count == this.starts.length) {
                final int grown = (int) Math.min((long) this.starts.length * 2L, MAX_LINE_COUNT);
                this.starts = Arrays.copyOf(this.starts, grown);
            }
            this.starts[this.count] = start;
            this.count++;
        }
    }
}
