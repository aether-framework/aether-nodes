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

import de.splatgames.aether.nodes.kit.lines.internal.LineText;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Represents one immutable logical line assembled from copied physical pieces and inserted joiners.
 *
 * <p>Piece ranges address the original source text and exclude removed continuation markers, physical terminators,
 * skipped lines and stripped whitespace. They are strictly ordered and non-overlapping. The offset map additionally
 * represents every inserted joiner, including zero-length joiners, so a source span crossing a join covers removed
 * source between its copied endpoints.
 *
 * <h2>Offsets</h2>
 * Logical and source offsets are UTF-16 indices. {@link #toSourceOffset(int)} maps a logical character or the logical
 * end through {@link OffsetMap#toSource(int)}. {@link #toSourceSpan(int, int)} uses end-aware mapping and clamps a
 * reversed
 * mapped end to the mapped start, so it always returns a valid contiguous span in {@link #unit()}.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=logicalLineOffsets :
 * final SourceUnit unit = SourceUnit.standalone(SourceText.of("value.conf", "a\\\nb"));
 * final Diagnostics diagnostics = Diagnostics.create();
 * final LogicalLineReader reader = LogicalLineReader.open(
 *         unit, Continuation.backslash(), LineLimits.defaults(), diagnostics);
 * final LogicalLine line = reader.next();
 * final TextRange first = line.piece(0);
 * final TextRange second = line.piece(1);
 * final Span whole = line.toSourceSpan(0, line.length());
 * // line.text()                  -> "ab"
 * // first.start(), first.end()   -> 0, 1
 * // second.start(), second.end() -> 3, 4
 * // whole.start(), whole.end()   -> 0, 4
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. The complete logical text is cached through a benign race: concurrent first
 * callers may construct equal immutable strings, and every later observation is valid.
 *
 * <h2>Performance</h2>
 * Accessors and piece lookup are constant-time. Offset conversion follows {@link OffsetMap}. The first {@link #text()}
 * call copies the logical length for a multi-piece line; later calls return the cached string. {@link #toString()}
 * copies at most 61 UTF-16 units and never materializes an uncached long line.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LogicalLineReader
 * @see OffsetMap
 */
@Debug.Renderer(text = "toString()")
public final class LogicalLine {

    /**
     * Maximum unescaped UTF-16 units included in the bounded summary.
     */
    private static final int SUMMARY_UNITS = 60;

    /**
     * Deterministic multiplier used by the distribution-preserving hash.
     */
    private static final int HASH_MULTIPLIER = 0x9E3779B1;

    /**
     * Physical source unit owning every copied piece.
     */
    @NotNull
    private final SourceUnit unit;

    /**
     * Complete immutable source text retained independently of lazy unit access.
     */
    @NotNull
    private final String source;

    /**
     * Zero-based logical-line index in its reader.
     */
    private final int index;

    /**
     * First physical line consumed for the logical line.
     */
    private final int firstPhysicalLine;

    /**
     * Last physical line consumed, including committed skips.
     */
    private final int lastPhysicalLine;

    /**
     * Number of committed skipped physical lines.
     */
    private final int skippedLineCount;

    /**
     * End including the terminator of the last consumed physical line.
     */
    private final int consumedEnd;

    /**
     * Immutable copied and inserted segment map.
     */
    @NotNull
    private final OffsetMap offsets;

    /**
     * Text inserted between every pair of pieces.
     */
    @NotNull
    private final String joiner;

    /**
     * Lazily assembled complete logical text.
     */
    @Nullable
    private String cachedText;

    /**
     * Creates one result from state validated by the reader.
     *
     * @param unit the physical source unit
     * @param source the complete immutable source string
     * @param index the zero-based logical-line index
     * @param firstPhysicalLine the first consumed physical line
     * @param lastPhysicalLine the last consumed physical line
     * @param skippedLineCount the number of committed skipped lines
     * @param consumedEnd the consumed source end including the last terminator
     * @param offsets the immutable segment map
     * @param joiner the inserted text represented by every odd segment
     * @throws NullPointerException if a reference is {@code null}
     */
    LogicalLine(@NotNull final SourceUnit unit,
            @NotNull final String source,
            final int index,
            final int firstPhysicalLine,
            final int lastPhysicalLine,
            final int skippedLineCount,
            final int consumedEnd,
            @NotNull final OffsetMap offsets,
            @NotNull final String joiner
    ) {
        this.unit = Objects.requireNonNull(unit, "unit");
        this.source = Objects.requireNonNull(source, "source");
        this.index = index;
        this.firstPhysicalLine = firstPhysicalLine;
        this.lastPhysicalLine = lastPhysicalLine;
        this.skippedLineCount = skippedLineCount;
        this.consumedEnd = consumedEnd;
        this.offsets = Objects.requireNonNull(offsets, "offsets");
        this.joiner = Objects.requireNonNull(joiner, "joiner");
    }

    /**
     * Returns the physical source unit containing every piece.
     *
     * @return the reader's source unit
     */
    @Contract(pure = true)
    @NotNull
    public SourceUnit unit() {
        return this.unit;
    }

    /**
     * Returns the zero-based logical-line index assigned by its reader.
     *
     * @return the number of earlier logical lines from the reader
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int index() {
        return this.index;
    }

    /**
     * Returns the first zero-based physical line consumed by this result.
     *
     * @return the head's line-map index
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int firstPhysicalLine() {
        return this.firstPhysicalLine;
    }

    /**
     * Returns the last zero-based physical line consumed by this result.
     *
     * <p>The value includes committed skipped lines after the final copied piece.
     *
     * @return the final consumed line-map index
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int lastPhysicalLine() {
        return this.lastPhysicalLine;
    }

    /**
     * Returns the number of consumed physical lines that contributed no piece.
     *
     * @return the committed skip count
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int skippedLineCount() {
        return this.skippedLineCount;
    }

    /**
     * Returns the logical text length in UTF-16 units.
     *
     * @return copied piece lengths plus inserted joiner lengths
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int length() {
        return this.offsets.logicalLength();
    }

    /**
     * Returns the complete assembled logical text.
     *
     * <p>Physical terminators, removed marker extents, skipped lines and stripped whitespace are absent. The configured
     * joiner appears between every adjacent piece. Repeated calls return the same cached {@link String} instance after
     * the first call completes.
     *
     * @return the assembled immutable text
     */
    @Contract(pure = true)
    @NotNull
    public String text() {
        final String cached = this.cachedText;
        if (cached != null) {
            return cached;
        }
        final String assembled;
        if (this.isSinglePiece()) {
            assembled = this.source.substring(this.sourceStart(), this.sourceEnd());
        } else {
            final StringBuilder result = new StringBuilder(this.length());
            final int count = this.pieceCount();
            for (int piece = 0; piece < count; piece++) {
                if (piece > 0) {
                    result.append(this.joiner);
                }
                final TextRange range = this.piece(piece);
                result.append(this.source, range.start(), range.end());
            }
            assembled = result.toString();
        }
        this.cachedText = assembled;
        return assembled;
    }

    /**
     * Reports whether the logical line contains only its physical head piece.
     *
     * @return {@code true} when {@link #pieceCount()} is one
     */
    @Contract(pure = true)
    public boolean isSinglePiece() {
        return this.pieceCount() == 1;
    }

    /**
     * Returns the number of copied physical pieces.
     *
     * @return at least one; skipped lines are not pieces
     */
    @Contract(pure = true)
    public @Range(from = 1, to = Integer.MAX_VALUE) int pieceCount() {
        return (this.offsets.segmentCount() + 1) / 2;
    }

    /**
     * Returns one copied source range in logical order.
     *
     * @param index the zero-based piece index
     * @return a range in {@link #unit()}'s physical text
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, pieceCount())}
     */
    @Contract(pure = true)
    @NotNull
    public TextRange piece(@Range(from = 0, to = Integer.MAX_VALUE) final int index) {
        Objects.checkIndex(index, this.pieceCount());
        final int segment = index * 2;
        final int start = this.offsets.segmentSourceStart(segment);
        return TextRange.of(start, start + this.offsets.segmentLength(segment));
    }

    /**
     * Returns the source start of the head piece.
     *
     * @return the first copied source offset
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int sourceStart() {
        return this.offsets.sourceStart();
    }

    /**
     * Returns the exclusive source end of the final copied piece.
     *
     * <p>The value excludes a removed final marker and the final physical terminator.
     *
     * @return the final copied source boundary
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int sourceEnd() {
        return this.offsets.sourceEnd();
    }

    /**
     * Returns the source end consumed by the logical line, including the final physical terminator.
     *
     * @return the line-map end of {@link #lastPhysicalLine()}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int consumedEnd() {
        return this.consumedEnd;
    }

    /**
     * Returns the immutable logical-to-source map.
     *
     * @return the map whose copied even-numbered segments are {@link #piece(int)} ranges
     */
    @Contract(pure = true)
    @NotNull
    public OffsetMap offsets() {
        return this.offsets;
    }

    /**
     * Maps a logical character offset or the logical end to physical source.
     *
     * @param logical an offset in {@code [0, length()]}
     * @return the copied source offset, joiner anchor or source end
     * @throws IndexOutOfBoundsException if {@code logical} is outside {@code [0, length()]}
     */
    @Contract(pure = true)
    public int toSourceOffset(final int logical) {
        return this.offsets.toSource(logical);
    }

    /**
     * Maps one logical range to a valid contiguous span in the physical source unit.
     *
     * @param logicalStart the inclusive logical start
     * @param logicalEnd the exclusive logical end
     * @return a span whose end is never less than its start
     * @throws IndexOutOfBoundsException if {@code 0 <= logicalStart <= logicalEnd <= length()} does not hold
     */
    @Contract(pure = true)
    @NotNull
    public Span toSourceSpan(final int logicalStart, final int logicalEnd) {
        Objects.checkFromToIndex(logicalStart, logicalEnd, this.length());
        final int start = this.offsets.toSource(logicalStart);
        final int end = Math.max(start, this.offsets.toSourceEnd(logicalEnd));
        return Span.of(this.unit.id(), start, end);
    }

    /**
     * Maps one packed logical range to a valid contiguous span in the physical source unit.
     *
     * @param logicalRange a range inside {@code [0, length()]}
     * @return the same result as {@link #toSourceSpan(int, int)}
     * @throws NullPointerException if {@code logicalRange} is {@code null}
     * @throws IndexOutOfBoundsException if the range lies outside the logical text
     */
    @Contract(pure = true)
    @NotNull
    public Span toSourceSpan(@NotNull final TextRange logicalRange) {
        Objects.requireNonNull(logicalRange, "logicalRange");
        return this.toSourceSpan(logicalRange.start(), logicalRange.end());
    }

    /**
     * Maps a physical source offset into logical text with gap and outer clamping.
     *
     * @param sourceOffset any source offset, including a negative value
     * @return an offset in {@code [0, length()]}
     */
    @Contract(pure = true)
    public int toLogicalOffset(final int sourceOffset) {
        return this.offsets.toLogical(sourceOffset);
    }

    /**
     * Compares source identity, line identity, consumption, mapping and inserted text.
     *
     * @param other the value to compare
     * @return {@code true} when both values describe the same result from the same source-unit object
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof LogicalLine that
                && this.unit == that.unit
                && this.index == that.index
                && this.firstPhysicalLine == that.firstPhysicalLine
                && this.lastPhysicalLine == that.lastPhysicalLine
                && this.skippedLineCount == that.skippedLineCount
                && this.consumedEnd == that.consumedEnd
                && this.offsets.equals(that.offsets)
                && this.joiner.equals(that.joiner);
    }

    /**
     * Returns a deterministic hash mixed from source-unit index, logical index, consumption and mapping.
     *
     * @return a deterministic structural hash
     */
    @Override
    public int hashCode() {
        int hash = 1;
        hash = hash * HASH_MULTIPLIER + this.unit.index();
        hash = hash * HASH_MULTIPLIER + this.index;
        hash = hash * HASH_MULTIPLIER + this.consumedEnd;
        return hash * HASH_MULTIPLIER + this.offsets.hashCode();
    }

    /**
     * Returns a bounded summary with physical line range and escaped logical-text excerpt.
     *
     * @return a representation containing at most 60 unescaped logical-text units
     */
    @NotNull
    @Override
    public String toString() {
        final int physicalCount = this.lastPhysicalLine - this.firstPhysicalLine + 1;
        return "LogicalLine[" + physicalCount + (physicalCount == 1 ? " line " : " lines ")
                + (this.firstPhysicalLine + 1) + ".." + (this.lastPhysicalLine + 1) + ' '
                + this.quotedExcerpt() + ']';
    }

    /**
     * Produces the bounded text excerpt without materializing an uncached multi-piece line.
     *
     * @return an escaped quoted excerpt
     */
    @NotNull
    private String quotedExcerpt() {
        final String cached = this.cachedText;
        if (cached != null) {
            return LineText.quoted(cached, SUMMARY_UNITS);
        }
        final int target = Math.min(this.length(), SUMMARY_UNITS + 1);
        final StringBuilder excerpt = new StringBuilder(target);
        final int count = this.pieceCount();
        for (int piece = 0; piece < count && excerpt.length() < target; piece++) {
            if (piece > 0) {
                appendBounded(excerpt, this.joiner, 0, this.joiner.length(), target);
            }
            if (excerpt.length() < target) {
                final TextRange range = this.piece(piece);
                appendBounded(excerpt, this.source, range.start(), range.end(), target);
            }
        }
        return LineText.quoted(excerpt.toString(), SUMMARY_UNITS);
    }

    /**
     * Appends at most the remaining bounded UTF-16 units from one source range.
     *
     * @param destination the excerpt destination
     * @param text the immutable source string
     * @param start the inclusive range start
     * @param end the exclusive range end
     * @param target the maximum destination length
     */
    private static void appendBounded(@NotNull final StringBuilder destination,
            @NotNull final String text,
            final int start,
            final int end,
            final int target
    ) {
        final int available = target - destination.length();
        final int boundedEnd = start + Math.min(available, end - start);
        destination.append(text, start, boundedEnd);
    }
}
