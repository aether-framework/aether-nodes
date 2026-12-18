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

package de.splatgames.aether.nodes.kit.lines.lexing;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.lines.Continuation;
import de.splatgames.aether.nodes.kit.lines.LineLimits;
import de.splatgames.aether.nodes.kit.lines.LogicalLine;
import de.splatgames.aether.nodes.kit.lines.LogicalLineReader;
import de.splatgames.aether.nodes.kit.lines.OffsetMap;
import de.splatgames.aether.nodes.source.ExpansionBuilder;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.LineMap;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Arrays;
import java.util.Objects;

/**
 * Joins a physical source unit into lexer-ready logical text while retaining exact physical offsets.
 *
 * <p>Each logical line contributes its copied pieces and configured joiners, followed by the physical terminator of its
 * last consumed line. LF, CRLF and CR are preserved verbatim. A dangling continuation marker remains removed while its
 * final terminator is retained, and a line-limit stop likewise retains the terminating boundary before the next logical
 * line. Diagnostics {@code AN1000} through {@code AN1003} are emitted by the underlying logical-line reader at physical
 * spans and in reader order.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=logicalTextRegister :
 * final SourceMap sources = SourceMap.create();
 * final SourceUnit physical = sources.addRoot(SourceText.of("app.conf", "key = va\\\nlue\n"));
 * final Diagnostics diagnostics = Diagnostics.create();
 * final LogicalText logical = LogicalText.of(
 *         physical, Continuation.backslash(), LineLimits.defaults(), diagnostics);
 * final SourceUnit joined = logical.register();
 * final Lexer lexer = Lexer.of(KINDS, (@NotNull final LexContext context) -> {
 *     if (context.atEnd()) {
 *         return Kind.EOF;
 *     }
 *     if (Character.isLetter(context.peek())) {
 *         do {
 *             context.advance();
 *         } while (Character.isLetter(context.peek()));
 *         return Kind.IDENT;
 *     }
 *     context.advance();
 *     return context.lexemeEquals(" ") ? Kind.WS : Kind.OTHER;
 * });
 * final TokenBuffer tokens = Tokenizer.tokenize(joined, KINDS.vocabulary(), lexer);
 * final Span physicalSpan = logical.toSourceSpan(tokens.start(4), tokens.end(4));
 * // logical.text() -> "key = value\n"
 * // physical span -> 6..13
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Registration</h2>
 * {@link #register()} returns the physical unit unchanged when the joined text is character-for-character identical.
 * Otherwise it records an expansion of kind {@link ExpansionKind#TEXT_TRANSFORM}: copied text has
 * {@link SegmentRole#ARGUMENT} provenance and non-empty joiners are synthesized at empty physical marker anchors. The
 * resulting unit can be tokenized by the core tokenizer, while diagnostics on copied text resolve to physical source.
 *
 * <h2>Mapping</h2>
 * {@link #toSourceSpan(int, int)} uses the retained {@link OffsetMap} and gives the exact physical extent, including
 * removed marker gaps between copied pieces.
 * {@link de.splatgames.aether.nodes.source.SourceMap#fileRange(Span)} agrees when both range endpoints lie in
 * copied text. A terminal empty piece after copied text leaves the joined end at that copied text's physical end, so
 * an EOF position agrees with the registered unit. An endpoint inside a non-empty synthesized joiner maps through the
 * source map to the entire expansion call site; the core human renderer instead displays that position at the joiner's
 * empty marker anchor.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Registration is thread-safe because it uses a local expansion builder and
 * the owning source map serializes publication.
 *
 * <h2>Performance</h2>
 * Construction takes time linear in the physical and logical text lengths. It stores one logical string, an offset map
 * and one primitive integer per logical line. The logical text must fit in a Java {@link String}; an insertion that
 * would make an offset-map length exceed {@link Integer#MAX_VALUE} is rejected.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LogicalLineReader
 * @see LineLexing
 */
@Debug.Renderer(text = "toString()")
public final class LogicalText {

    /**
     * Multiplier used by line-kit structural hashes.
     */
    private static final int HASH_MULTIPLIER = 0x9E3779B1;

    /**
     * Physical source from which the joined text was assembled.
     */
    @NotNull
    private final SourceUnit physicalUnit;

    /**
     * Joined source text, including the retained terminator after every emitted logical line.
     */
    @NotNull
    private final String text;

    /**
     * Bidirectional relation between joined offsets and physical source offsets.
     */
    @NotNull
    private final OffsetMap offsets;

    /**
     * Joined offset of each logical line, never exposed directly.
     */
    private final int[] lineStarts;

    /**
     * Whether any logical line contains more than one copied piece.
     */
    private final boolean joined;

    /**
     * Whether joined and physical text are character-for-character identical.
     */
    private final boolean identity;

    /**
     * Stores a completed assembly without exposing its mutable construction state.
     *
     * @param physicalUnit the physical source unit
     * @param text the joined text
     * @param offsets the joined-to-physical offset map
     * @param lineStarts the privately owned line-start array
     * @param joined whether any line joined multiple pieces
     */
    private LogicalText(@NotNull final SourceUnit physicalUnit, @NotNull final String text,
                        @NotNull final OffsetMap offsets, @NotNull final int[] lineStarts, final boolean joined) {
        this.physicalUnit = physicalUnit;
        this.text = text;
        this.offsets = offsets;
        this.lineStarts = lineStarts;
        this.joined = joined;
        this.identity = text.equals(physicalUnit.text().asString());
    }

    /**
     * Reads and joins all logical lines without explicit cancellation.
     *
     * <p>The overload is equivalent to calling
     * {@link #of(SourceUnit, Continuation, LineLimits, Diagnostics, Cancellation)} with {@link Cancellation#NONE}.
     * Malformed continuation input produces the logical-line diagnostics and a result rather than an exception.
     *
     * @param unit the physical source unit to read
     * @param continuation the strategy that chooses pieces and joiners
     * @param limits the maximum logical-line length and piece count
     * @param diagnostics the collector that receives physical line diagnostics
     * @return a new immutable logical text
     * @throws NullPointerException if any argument is {@code null}
     * @throws IllegalStateException if the continuation strategy violates its protocol or the collector is closed
     * @throws IllegalArgumentException if the resulting logical text exceeds the offset-map integer range
     * @see #of(SourceUnit, Continuation, LineLimits, Diagnostics, Cancellation)
     */
    @Contract(value = "_, _, _, _ -> new")
    @NotNull
    public static LogicalText of(@NotNull final SourceUnit unit, @NotNull final Continuation continuation,
                                 @NotNull final LineLimits limits, @NotNull final Diagnostics diagnostics) {
        return of(unit, continuation, limits, diagnostics, Cancellation.NONE);
    }

    /**
     * Reads and joins all logical lines with cooperative cancellation.
     *
     * <p>The reader checks cancellation at its bounded physical-line interval. Cancellation propagates without a
     * partial result. A continuation strategy's exception propagates unchanged. Logical-line diagnostics retain spans
     * and deterministic reader order. Empty physical text produces no logical lines and an empty identity offset map.
     *
     * @param unit the physical source unit to read
     * @param continuation the strategy that chooses pieces and joiners
     * @param limits the maximum logical-line length and piece count
     * @param diagnostics the collector that receives physical line diagnostics
     * @param cancellation the cancellation signal polled by the reader
     * @return a new immutable logical text
     * @throws NullPointerException if any argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed while reading
     * @throws IllegalStateException if the continuation strategy violates its protocol or the collector is closed
     * @throws IllegalArgumentException if the resulting logical text exceeds the offset-map integer range
     * @see LogicalLineReader#open(SourceUnit, Continuation, LineLimits, Diagnostics, Cancellation)
     */
    @Contract(value = "_, _, _, _, _ -> new")
    @NotNull
    public static LogicalText of(@NotNull final SourceUnit unit, @NotNull final Continuation continuation,
                                 @NotNull final LineLimits limits, @NotNull final Diagnostics diagnostics,
                                 @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(continuation, "continuation");
        Objects.requireNonNull(limits, "limits");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(cancellation, "cancellation");

        final LogicalLineReader reader = LogicalLineReader.open(unit, continuation, limits, diagnostics, cancellation);
        final Assembly assembly = new Assembly(unit.text().asString());
        LogicalLine line = reader.next();
        while (line != null) {
            assembly.append(line, unit.text().lines());
            line = reader.next();
        }
        return assembly.finish(unit);
    }

    /**
     * Returns the physical unit from which this text was assembled.
     *
     * @return the physical source unit
     */
    @Contract(pure = true)
    @NotNull
    public SourceUnit physicalUnit() {
        return this.physicalUnit;
    }

    /**
     * Returns the complete joined text, including retained physical terminators.
     *
     * @return the immutable joined string
     */
    @Contract(pure = true)
    @NotNull
    public String text() {
        return this.text;
    }

    /**
     * Returns the joined text length in UTF-16 code units.
     *
     * @return the joined text length
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int length() {
        return this.text.length();
    }

    /**
     * Returns the exact joined-to-physical offset map.
     *
     * @return the immutable offset map
     */
    @Contract(pure = true)
    @NotNull
    public OffsetMap offsets() {
        return this.offsets;
    }

    /**
     * Returns the number of emitted logical lines.
     *
     * <p>The virtual line after a final terminator is not emitted. Empty physical text has zero logical lines.
     *
     * @return the logical line count
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int lineCount() {
        return this.lineStarts.length;
    }

    /**
     * Returns the joined offset at which a logical line starts.
     *
     * <p>Starts are strictly increasing and are valid lexer restart boundaries.
     *
     * @param index the zero-based logical line index
     * @return the line's joined UTF-16 offset
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, lineCount())}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int lineStart(
            @Range(from = 0, to = Integer.MAX_VALUE) final int index) {
        Objects.checkIndex(index, this.lineStarts.length);
        return this.lineStarts[index];
    }

    /**
     * Reports whether any emitted logical line joins at least two copied pieces.
     *
     * <p>The result is informational and does not determine registration. A dangling marker can change text without a
     * join, while a joiner can reproduce the removed physical text exactly.
     *
     * @return {@code true} when at least one line joins pieces
     */
    @Contract(pure = true)
    public boolean hasJoins() {
        return this.joined;
    }

    /**
     * Reports whether joined and physical text are character-for-character identical.
     *
     * <p>When the result is {@code true}, every joined offset is the same physical offset and
     * {@link #register()} returns the physical unit itself.
     *
     * @return {@code true} when registration needs no transformed unit
     */
    @Contract(pure = true)
    public boolean isIdentity() {
        return this.identity;
    }

    /**
     * Maps a joined offset to its physical source offset.
     *
     * <p>An offset within inserted text maps to that insertion's empty physical anchor. When a terminal empty piece
     * follows copied text, the joined end remains at that copied text's physical end.
     *
     * @param logical the joined offset, in {@code [0, length()]}
     * @return the corresponding physical source offset
     * @throws IndexOutOfBoundsException if {@code logical} is outside {@code [0, length()]}
     */
    @Contract(pure = true)
    public int toSourceOffset(final int logical) {
        return this.offsets.toSource(logical);
    }

    /**
     * Maps a physical source offset to the nearest corresponding joined offset.
     *
     * <p>The offset map accepts every integer and clamps positions outside its covered physical interval. Removed gaps
     * map to the joined end of the preceding copied segment, before any following inserted joiner.
     *
     * @param sourceOffset any physical source offset
     * @return the corresponding or clamped joined offset
     */
    @Contract(pure = true)
    public int toLogicalOffset(final int sourceOffset) {
        return this.offsets.toLogical(sourceOffset);
    }

    /**
     * Maps a joined half-open range to its exact physical source span.
     *
     * <p>The end uses end-biased mapping so removed marker gaps between copied pieces are included. Empty ranges at a
     * copied boundary remain empty; an inserted joiner maps to its empty anchor. A terminal empty piece after copied
     * text does not advance the logical end past that copied text.
     *
     * @param logicalStart the inclusive joined start offset
     * @param logicalEnd the exclusive joined end offset
     * @return a span in {@link #physicalUnit()}
     * @throws IndexOutOfBoundsException if the range is not within {@code [0, length()]}
     * @see OffsetMap#toSourceEnd(int)
     */
    @Contract(pure = true)
    @NotNull
    public Span toSourceSpan(final int logicalStart, final int logicalEnd) {
        Objects.checkFromToIndex(logicalStart, logicalEnd, this.text.length());
        final int sourceStart = this.offsets.toSource(logicalStart);
        final int sourceEnd = Math.max(sourceStart, this.offsets.toSourceEnd(logicalEnd));
        return Span.of(this.physicalUnit.id(), sourceStart, sourceEnd);
    }

    /**
     * Registers the joined text in its physical unit's source map when transformation is necessary.
     *
     * <p>Identity text returns {@link #physicalUnit()} and does not mutate the map. Otherwise the result is an expanded
     * unit named by appending {@code " (joined)"} to the physical name. Equal registrations are interned by the source
     * map. A later registration with different content creates another version and leaves the earlier unit live
     * until source-map sweeping removes it.
     *
     * @return the physical unit for identity text, otherwise the registered joined unit
     * @throws IllegalArgumentException if the physical unit is no longer live in its source map
     * @throws IllegalStateException if registration occurs from the source map's sweep predicate
     * @throws de.splatgames.aether.nodes.source.SourceLimitException if expansion depth or joined unit length exceeds
     * the map limits
     * @see de.splatgames.aether.nodes.source.SourceMap#beginExpansion(Span, String, ExpansionKind)
     */
    @NotNull
    public SourceUnit register() {
        if (this.identity) {
            return this.physicalUnit;
        }
        final ExpansionBuilder builder = this.physicalUnit.map()
                .beginExpansion(this.physicalUnit.span(), "logical lines", ExpansionKind.TEXT_TRANSFORM)
                .unitName(this.physicalUnit.name() + " (joined)");
        for (int index = 0; index < this.offsets.segmentCount(); index++) {
            final int logicalStart = this.offsets.segmentLogicalStart(index);
            final int sourceStart = this.offsets.segmentSourceStart(index);
            final int segmentLength = this.offsets.segmentLength(index);
            if (segmentLength == 0) {
                continue;
            }
            if (this.offsets.isInserted(index)) {
                builder.appendSynthesized(this.text.substring(logicalStart, logicalStart + segmentLength),
                        Span.empty(this.physicalUnit.id(), sourceStart));
            } else {
                builder.appendCopied(Span.of(this.physicalUnit.id(), sourceStart, sourceStart + segmentLength),
                        SegmentRole.ARGUMENT);
            }
        }
        return builder.finish();
    }

    /**
     * Compares the physical unit by identity and all retained logical structure by value.
     *
     * @param other the value to compare
     * @return {@code true} when both logical texts have the same unit instance, text, map and line starts
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof LogicalText that)) {
            return false;
        }
        return this.physicalUnit == that.physicalUnit
                && this.text.equals(that.text)
                && this.offsets.equals(that.offsets)
                && Arrays.equals(this.lineStarts, that.lineStarts);
    }

    /**
     * Hashes the physical unit index, joined text, offset map and line starts deterministically.
     *
     * @return the structural hash code
     */
    @Override
    public int hashCode() {
        int hash = this.physicalUnit.index();
        hash = hash * HASH_MULTIPLIER + this.text.hashCode();
        hash = hash * HASH_MULTIPLIER + this.offsets.hashCode();
        hash = hash * HASH_MULTIPLIER + Arrays.hashCode(this.lineStarts);
        return hash;
    }

    /**
     * Returns a bounded summary without including source text.
     *
     * @return the physical id and name, length, line count and applicable state labels
     */
    @Override
    @NotNull
    public String toString() {
        return "LogicalText[" + this.physicalUnit.id() + ' ' + this.physicalUnit.name()
                + ", length=" + this.text.length() + ", lines=" + this.lineStarts.length
                + (this.joined ? ", joined" : "") + (this.identity ? ", identity" : "") + ']';
    }

    /**
     * Accumulates joined text, offset segments and primitive line starts in one pass.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Assembly {

        /**
         * Physical source text copied by every logical-line segment.
         */
        @NotNull
        private final String source;

        /**
         * Joined text under construction, presized to the physical length.
         */
        @NotNull
        private final StringBuilder text;

        /**
         * Offset-map builder receiving the same segments as the text builder.
         */
        @NotNull
        private OffsetMap.Builder offsets;

        /**
         * Geometrically grown primitive line-start storage.
         */
        private int[] lineStarts;

        /**
         * Number of initialized entries in {@link #lineStarts}.
         */
        private int lineCount;

        /**
         * Whether a logical line with multiple pieces has been observed.
         */
        private boolean joined;

        /**
         * Whether the last retained offset-map segment is an insertion.
         */
        private boolean offsetMapEndsWithInsertion;

        /**
         * Physical boundary at which the last retained offset-map segment ends.
         */
        private int offsetMapEndBoundary;

        /**
         * Starts an empty assembly for one physical source string.
         *
         * @param source the complete physical source text
         */
        private Assembly(@NotNull final String source) {
            this.source = source;
            this.text = new StringBuilder(source.length());
            this.offsets = OffsetMap.builder();
            this.lineStarts = new int[Math.min(8, Math.max(1, source.length()))];
        }

        /**
         * Appends one reader result and the terminator of its last consumed physical line.
         *
         * <p>Trailing empty segments after text without a retained terminator cannot represent a logical character.
         * They are omitted so the logical end stays at the preceding retained mapping boundary.
         *
         * @param line the logical line to append
         * @param lines the physical source line map
         */
        private void append(@NotNull final LogicalLine line, @NotNull final LineMap lines) {
            this.ensureLineCapacity();
            this.lineStarts[this.lineCount] = this.text.length();
            this.lineCount++;

            final OffsetMap lineOffsets = line.offsets();
            final int terminatorStart = lines.lineContentEnd(line.lastPhysicalLine());
            final int consumedEnd = line.consumedEnd();
            final boolean retainsTerminator = consumedEnd > terminatorStart;
            int lastNonEmptySegment = -1;
            for (int index = 0; index < lineOffsets.segmentCount(); index++) {
                if (lineOffsets.segmentLength(index) > 0) {
                    lastNonEmptySegment = index;
                }
            }
            boolean skippedTrailingEmptySegments = false;
            for (int index = 0; index < lineOffsets.segmentCount(); index++) {
                final int logicalStart = lineOffsets.segmentLogicalStart(index);
                final int sourceStart = lineOffsets.segmentSourceStart(index);
                final int segmentLength = lineOffsets.segmentLength(index);
                if (!retainsTerminator && lastNonEmptySegment >= 0 && index > lastNonEmptySegment
                        && segmentLength == 0) {
                    skippedTrailingEmptySegments = true;
                    continue;
                }
                if (lineOffsets.isInserted(index)) {
                    this.text.append(line.text(), logicalStart, logicalStart + segmentLength);
                    this.offsets = this.offsets.insert(sourceStart, segmentLength);
                    this.offsetMapEndsWithInsertion = true;
                    this.offsetMapEndBoundary = sourceStart;
                } else {
                    this.text.append(this.source, sourceStart, sourceStart + segmentLength);
                    this.offsets = this.offsets.copy(sourceStart, segmentLength);
                    this.offsetMapEndsWithInsertion = false;
                    this.offsetMapEndBoundary = sourceStart + segmentLength;
                }
            }
            if (skippedTrailingEmptySegments && this.offsetMapEndsWithInsertion) {
                this.offsets = this.offsets.copy(this.offsetMapEndBoundary, 0);
                this.offsetMapEndsWithInsertion = false;
            }
            if (retainsTerminator) {
                this.text.append(this.source, terminatorStart, consumedEnd);
                this.offsets = this.offsets.copy(terminatorStart, consumedEnd - terminatorStart);
                this.offsetMapEndsWithInsertion = false;
                this.offsetMapEndBoundary = consumedEnd;
            }
            this.joined |= line.pieceCount() > 1;
        }

        /**
         * Materializes the immutable value, using a direct identity map when no line was emitted or text was unchanged.
         *
         * @param unit the physical source unit
         * @return the completed logical text
         */
        @NotNull
        private LogicalText finish(@NotNull final SourceUnit unit) {
            final String completedText = this.text.toString();
            final OffsetMap map = this.lineCount == 0 || completedText.equals(this.source)
                    ? OffsetMap.identity(0, completedText.length())
                    : this.offsets.build();
            final int[] starts = Arrays.copyOf(this.lineStarts, this.lineCount);
            return new LogicalText(unit, completedText, map, starts, this.joined);
        }

        /**
         * Doubles line-start capacity before storing beyond the current array.
         */
        private void ensureLineCapacity() {
            if (this.lineCount == this.lineStarts.length) {
                this.lineStarts = Arrays.copyOf(this.lineStarts, this.lineStarts.length * 2);
            }
        }
    }
}
