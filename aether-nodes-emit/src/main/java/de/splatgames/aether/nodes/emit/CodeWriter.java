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

package de.splatgames.aether.nodes.emit;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.format.Doc;
import de.splatgames.aether.nodes.format.DocPrintListener;
import de.splatgames.aether.nodes.format.DocPrinter;
import de.splatgames.aether.nodes.format.PrintPosition;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Objects;

/**
 * Builds normalized, indented generated text while recording source regions.
 *
 * <p>Every input LF, CRLF or lone CR becomes the configured line separator. A CR at the end of one call and an LF at
 * the beginning of the next become one line break. U+0085, U+2028 and U+2029 remain ordinary content. JavaScript
 * source-map consumers treat U+2028 and U+2029 as line breaks, so JavaScript text must escape those two characters
 * before source-map export. Indentation is
 * lazy: the indentation unit is repeated when the first non-terminator character of a line arrives, so blank lines
 * contain no indentation. A mapped region opened at a line start begins after that lazy indentation. Nested mappings,
 * including empty mappings, are always contained in their enclosing mapping.
 *
 * <h2>Usage</h2>
 * Mapped regions are intended for try-with-resources so that nested regions close in last-in, first-out order. The
 * writer remains usable after a source-map snapshot.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=writeWithRegions :
 * final SourceMap sources = SourceMap.create();
 * final SourceUnit unit = sources.addRoot(SourceText.of("hello.pk", "print 1\nprint 2\n"));
 * final CodeWriter out = CodeWriter.create();
 * out.line("function main() {").indent();
 * try (final MappedRegion _ = out.mapped(unit.span(0, 7), "print")) {
 *     out.line("console.log(1);");
 * }
 * try (final MappedRegion _ = out.mapped(unit.span(8, 15), "print")) {
 *     out.line("console.log(2);");
 * }
 * out.dedent().line("}");
 * return SourceMapV3Writer.write("hello.js", out.sourceMap(), sources, SourceMapV3Options.defaults());
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Printing documents</h2>
 * A {@link #print(Doc, DocPrinter)} call lays out a format document at the current generated column. Span annotations
 * become unnamed mapped regions, while {@link EmitAnnotation} values retain their optional source-map symbol name.
 * Printer line separators are normalized to the writer's separator, and continuation lines hang at the measured column
 * where the document began.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=printDocWithRegions :
 * final SourceMap sources = SourceMap.create();
 * final SourceUnit unit = sources.addRoot(SourceText.of("call.pk", "f(alpha, beta)"));
 * final Doc arguments = Docs.join(Docs.concat(Docs.text(","), Docs.line()), List.of(
 *         Docs.annotated(unit.span(2, 7), Docs.text("alpha")),
 *         Docs.annotated(unit.span(9, 13), Docs.text("beta"))));
 * final Doc call = Docs.annotated(new EmitAnnotation(unit.span(0, 14), "f"), Docs.group(
 *         Docs.text("f("), Docs.indent(Docs.softLine(), arguments), Docs.softLine(), Docs.text(");")));
 * final CodeWriter out = CodeWriter.create();
 * out.line("function main() {").indent();
 * out.print(call, DocPrinter.create(PrintOptions.defaults().withLineWidth(16)));
 * out.newline().dedent().line("}");
 * return out.toString();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Limits and performance</h2>
 * A write performs work linear in input plus indentation actually emitted. Region opening and closing are amortized
 * constant time. A snapshot copies the text and sorts mappings in {@code O(m log m)} worst-case time; already ordered
 * mappings are handled in linear time by the JDK's stable sort. A write that would cross
 * {@link CodeWriterOptions#maxLength()} throws before changing writer state. {@link #toString()} copies all generated
 * text on every call.
 *
 * <h2>Thread safety</h2>
 * Instances and their {@link MappedRegion} handles are confined to one thread. No runtime thread check is performed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see OutputSourceMap
 */
public final class CodeWriter implements Appendable {

    /**
     * Maximum number of mapped regions that may be open simultaneously.
     */
    public static final int MAX_OPEN_REGIONS = 65_535;

    /**
     * Maximum indentation level.
     */
    public static final int MAX_INDENT_LEVEL = 65_535;

    /**
     * JDK soft maximum used to cap growable region arrays.
     */
    private static final int MAX_ARRAY_LENGTH = Integer.MAX_VALUE - 8;

    /**
     * Maximum starting column accepted by the document printer.
     */
    private static final int MAX_PRINT_START_COLUMN = 10_000;

    /**
     * Event kind used for an annotated-region entry.
     */
    private static final byte PRINT_EVENT_ENTER = 1;

    /**
     * Event kind used for an annotated-region exit.
     */
    private static final byte PRINT_EVENT_EXIT = 2;

    /**
     * Stable generated-range ordering used by source-map snapshots.
     */
    @NotNull
    private static final Comparator<Mapping> MAPPING_ORDER = Comparator.comparingInt(Mapping::start)
            .thenComparing(Comparator.comparingInt(Mapping::end).reversed())
            .thenComparingInt(Mapping::nesting);

    /**
     * Immutable writer configuration.
     */
    @NotNull
    private final CodeWriterOptions options;

    /**
     * Generated text accumulated so far.
     */
    @NotNull
    private final StringBuilder text = new StringBuilder();

    /**
     * Zero-based current generated line.
     */
    private int line;

    /**
     * UTF-16 offset at which the current generated line begins.
     */
    private int lineStart;

    /**
     * Whether no content or indentation has yet been emitted for the current line.
     */
    private boolean atLineStart = true;

    /**
     * Whether the final input code unit of the prior write was a lone CR candidate.
     */
    private boolean pendingCr;

    /**
     * Current indentation level.
     */
    private int level;

    /**
     * Mapping start per region slot, or {@code -1} while indentation is pending.
     */
    @NotNull
    private int[] starts = new int[16];

    /**
     * Mapping end per region slot, or {@code -1} until close.
     */
    @NotNull
    private int[] ends = new int[16];

    /**
     * Open-region depth captured per region slot.
     */
    @NotNull
    private int[] nestings = new int[16];

    /**
     * Source span per region slot.
     */
    @NotNull
    private Span[] spans = new Span[16];

    /**
     * Optional symbol name per region slot.
     */
    @NotNull
    private String[] names = new String[16];

    /**
     * Number of allocated region slots, all closed when a source map is built.
     */
    private int regionCount;

    /**
     * Region-slot indices in open order.
     */
    @NotNull
    private int[] open = new int[16];

    /**
     * Number of active entries in {@link #open}.
     */
    private int openCount;

    /**
     * Closed empty region slots whose line-start position remains unresolved.
     */
    @NotNull
    private int[] pendingClosed = new int[16];

    /**
     * Number of active entries in {@link #pendingClosed}.
     */
    private int pendingClosedCount;

    /**
     * First open-stack position whose region start awaits indentation or a separator.
     */
    private int pendingFrom;

    /**
     * Creates an empty writer with validated options.
     *
     * @param options immutable writer configuration
     */
    private CodeWriter(@NotNull final CodeWriterOptions options) {
        this.options = options;
        Arrays.fill(this.starts, -1);
        Arrays.fill(this.ends, -1);
    }

    /**
     * Creates an empty writer with {@link CodeWriterOptions#defaults()}.
     *
     * @return a new thread-confined writer
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static CodeWriter create() {
        return new CodeWriter(CodeWriterOptions.defaults());
    }

    /**
     * Creates an empty writer with supplied immutable options.
     *
     * @param options the writer configuration
     * @return a new thread-confined writer
     * @throws NullPointerException if {@code options} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static CodeWriter create(@NotNull final CodeWriterOptions options) {
        return new CodeWriter(Objects.requireNonNull(options, "options"));
    }

    /**
     * Returns the immutable option value supplied at creation.
     *
     * @return the writer configuration
     */
    @NotNull
    @Contract(pure = true)
    public CodeWriterOptions options() {
        return this.options;
    }

    /**
     * Appends text while normalizing line endings and inserting lazy indentation.
     *
     * <p>The supplied sequence must not be modified during the call. Before any mutation, the writer checks the exact
     * resulting length whenever a conservative constant-time bound cannot prove it fits.
     *
     * @param text the character sequence to append
     * @return this writer
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalStateException if the resulting generated text would exceed the configured maximum length
     */
    @NotNull
    @Contract("_ -> this")
    public CodeWriter write(@NotNull final CharSequence text) {
        Objects.requireNonNull(text, "text");
        this.ensureWritable(text);
        this.writeUnchecked(text);
        return this;
    }

    /**
     * Prints a format document at the current generated column without cancellation.
     *
     * <p>The call is equivalent to {@link #print(Doc, DocPrinter, Cancellation)} with {@link Cancellation#NONE}.
     *
     * @param doc the immutable document to lay out
     * @param printer the printer whose layout and column-width options are used
     * @return this writer
     * @throws NullPointerException if {@code doc} or {@code printer} is {@code null}
     * @throws IllegalArgumentException if the printer output exceeds {@link Integer#MAX_VALUE} UTF-16 units
     * @throws IllegalStateException if the starting column cannot be represented by the printer, a column measure is
     *         negative, generated text would exceed {@link CodeWriterOptions#maxLength()}, too many regions would be
     *         open, or the mapped-region table reaches the JVM soft array-length limit
     * @see DocPrinter
     */
    @NotNull
    @Contract("_, _ -> this")
    public CodeWriter print(@NotNull final Doc doc, @NotNull final DocPrinter printer) {
        return this.print(doc, printer, Cancellation.NONE);
    }

    /**
     * Prints a format document at the current generated column with cooperative cancellation.
     *
     * <h4>Layout and normalization</h4>
     * The starting column is the printer's column measure applied to the current generated line, including lazy writer
     * indentation when the call starts at a line boundary. The first retained non-break character lands where
     * {@link #write(CharSequence)} would put it. Each printer separator becomes the writer's separator. Continuation
     * lines contain the printer's root spaces and document indentation rather than writer indentation, so ordinary
     * broken lines hang at the document's starting column, literal lines start at column zero, and blank lines contain
     * no whitespace. Root indentation is always spaces; writers using tab indentation normally use a printer configured
     * with {@link de.splatgames.aether.nodes.format.ColumnWidth#terminal(int)}.
     *
     * <p>A non-empty final line containing only spaces and tabs after a printed separator is dropped. The writer
     * remains at a line start, and a later write receives normal lazy writer indentation. Regions ending in discarded
     * whitespace close at that line start. Printed text never combines with a trailing CR from an earlier write and
     * never leaves a CR pending for a later write.
     *
     * <h4>Mapped annotations</h4>
     * Every {@link Span} annotation becomes an unnamed mapped region. Every {@link EmitAnnotation} becomes a region
     * with its supplied name, including an empty name. Other annotation values are ignored. Printed regions nest inside
     * any caller regions already open, and mapping offsets are derived from listener offsets in final generated text
     * rather than listener line or column values. An annotated empty document creates a zero-length region at the
     * current position under the same lazy-indentation rules as {@link #mapped(Span)}.
     *
     * <h4>Atomicity, limits, and cancellation</h4>
     * All output and annotation events are buffered before writer state changes. Any exception therefore leaves text,
     * position, indentation, pending-CR state, and existing regions unchanged. Cancellation is checked before
     * measuring the current column, by the printer at its documented cadence, and after printing. Transfer of the
     * checked buffer is not interrupted. The starting column may not exceed 10,000, and the simultaneous mapped-region
     * and generated-text limits are enforced before transfer. Buffer memory is linear in printer output; a retained
     * prefix that cannot fit after separator translation is rejected before the printer finishes.
     *
     * <h4>Performance and thread safety</h4>
     * The current line and pending indentation are measured in linear time, followed by printer work and a transfer
     * linear in printed output plus mapped regions. Repeated calls on one long line remeasure that line. The writer
     * stays confined to the calling thread; the document, printer, and cancellation token retain their own
     * thread-safety contracts. Column measures, annotation accessors, and cancellation checks execute on the calling
     * thread.
     *
     * @param doc the immutable document to lay out
     * @param printer the printer whose layout and column-width options are used
     * @param cancellation the token checked before, during, and after printing
     * @return this writer
     * @throws NullPointerException if {@code doc}, {@code printer}, or {@code cancellation} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested before transfer
     * @throws IllegalArgumentException if the printer output exceeds {@link Integer#MAX_VALUE} UTF-16 units
     * @throws IllegalStateException if the starting column exceeds 10,000, a column measure is negative, generated text
     *         would exceed {@link CodeWriterOptions#maxLength()}, more than {@link #MAX_OPEN_REGIONS} mapped regions
     *         would be open, or the mapped-region table reaches the JVM soft array-length limit
     * @see DocPrinter#print(Doc, Appendable, int, DocPrintListener, Cancellation)
     */
    @NotNull
    @Contract("_, _, _ -> this")
    public CodeWriter print(@NotNull final Doc doc, @NotNull final DocPrinter printer,
                            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(doc, "doc");
        Objects.requireNonNull(printer, "printer");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();

        final int startColumn = this.measurePrintStartColumn(printer);
        final long remaining = (long) this.options.maxLength() - this.text.length();
        final String printerSeparator = printer.options().lineSeparator();
        final PrintBuffer buffer = new PrintBuffer(this, 2L * remaining, printerSeparator);
        final PrintRecorder recorder = new PrintRecorder(this.openCount, this.regionCount);
        printer.print(doc, buffer, startColumn, recorder, cancellation);
        cancellation.checkCancelled();

        final int keptLength = buffer.keptLength(printerSeparator);
        this.ensurePrintedLength(buffer, keptLength, printerSeparator);
        this.ensureRegionCapacity(this.regionCount + recorder.regionCount());
        this.ensureOpenCapacity(this.openCount + recorder.maxDepth());
        this.transferPrinted(buffer, keptLength, printerSeparator, recorder);
        return this;
    }

    /**
     * Appends text and then one configured line separator.
     *
     * <p>The text write and explicit newline are sequential operations. If the text fits but the following separator
     * does not, the text remains written and the newline throws.
     *
     * @param text the character sequence to append before the line break
     * @return this writer
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalStateException if either operation would exceed the configured maximum length
     */
    @NotNull
    @Contract("_ -> this")
    public CodeWriter line(@NotNull final CharSequence text) {
        this.write(text);
        return this.newline();
    }

    /**
     * Appends one configured line separator without indentation.
     *
     * <p>A pending trailing CR from a prior write is not combined with this explicit newline. It already emitted one
     * separator, so the operation emits a second separator and clears pending CR state.
     *
     * @return this writer
     * @throws IllegalStateException if the separator would exceed the configured maximum length
     */
    @NotNull
    @Contract("-> this")
    public CodeWriter newline() {
        final long length = (long) this.text.length() + this.options.lineSeparator().length();
        if (length > this.options.maxLength()) {
            throw this.lengthExceeded();
        }
        this.emitSeparator(false);
        return this;
    }

    /**
     * Increases indentation for the next non-blank line content.
     *
     * @return this writer
     * @throws IllegalStateException if the indentation level is already {@link #MAX_INDENT_LEVEL}
     */
    @NotNull
    @Contract("-> this")
    public CodeWriter indent() {
        if (this.level == MAX_INDENT_LEVEL) {
            throw new IllegalStateException("at most " + MAX_INDENT_LEVEL + " indentation levels are allowed");
        }
        this.level++;
        return this;
    }

    /**
     * Decreases indentation for the next non-blank line content.
     *
     * @return this writer
     * @throws IllegalStateException if the indentation level is zero
     */
    @NotNull
    @Contract("-> this")
    public CodeWriter dedent() {
        if (this.level == 0) {
            throw new IllegalStateException("cannot dedent below indentation level 0");
        }
        this.level--;
        return this;
    }

    /**
     * Returns the indentation level used when the next line content arrives.
     *
     * @return a value from zero through {@link #MAX_INDENT_LEVEL}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = MAX_INDENT_LEVEL) int indentLevel() {
        return this.level;
    }

    /**
     * Opens a generated region associated with a source span and no symbol name.
     *
     * @param span the source span for generated text written before close
     * @return a closeable region owned by this writer
     * @throws NullPointerException if {@code span} is {@code null}
     * @throws IllegalStateException if {@link #MAX_OPEN_REGIONS} regions are already open or the region table has
     *         reached the JVM soft array-length limit
     */
    @NotNull
    @CheckReturnValue
    public MappedRegion mapped(@NotNull final Span span) {
        return this.mapped(span, null);
    }

    /**
     * Opens a generated region associated with a source span and optional symbol name.
     *
     * <p>If the writer is at a line start, the region begins after indentation when content arrives and before the
     * separator when a blank line arrives. An empty region remains pending until either event so that it stays within
     * an enclosing pending region; a snapshot with neither event resolves it at the current generated end. Closing
     * records the current generated length as the exclusive end, so closing after {@link #line(CharSequence)} includes
     * that line separator.
     *
     * @param span the source span for generated text written before close
     * @param name the optional Source Map v3 symbol name; an empty string is retained
     * @return a closeable region owned by this writer
     * @throws NullPointerException if {@code span} is {@code null}
     * @throws IllegalStateException if {@link #MAX_OPEN_REGIONS} regions are already open or the region table has
     *         reached the JVM soft array-length limit
     */
    @NotNull
    @CheckReturnValue
    public MappedRegion mapped(@NotNull final Span span, @Nullable final String name) {
        Objects.requireNonNull(span, "span");
        return new Region(this, this.openRegion(span, name));
    }

    /**
     * Returns the number of mapped regions awaiting close.
     *
     * @return a value from zero through {@link #MAX_OPEN_REGIONS}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = MAX_OPEN_REGIONS) int openRegions() {
        return this.openCount;
    }

    /**
     * Returns the current generated offset, line and UTF-16 column.
     *
     * <p>At a line start, lazy indentation has not yet been written and is not included in the position.
     *
     * @return a new position describing the current writer end
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public OutputPosition position() {
        final int length = this.text.length();
        return new OutputPosition(length, this.line, length - this.lineStart);
    }

    /**
     * Returns the number of generated UTF-16 code units.
     *
     * @return the current text length
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int length() {
        return this.text.length();
    }

    /**
     * Snapshots generated text and all closed mapped regions.
     *
     * <p>Mappings are stably ordered by start ascending, end descending and nesting ascending. Equal keys retain region
     * open order. A closed empty region whose line start is still pending resolves at the current generated end. The
     * writer remains usable; later writes and regions do not change an earlier snapshot.
     *
     * @return a new immutable output source map
     * @throws IllegalStateException if one or more mapped regions remain open
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public OutputSourceMap sourceMap() {
        if (this.openCount > 0) {
            throw new IllegalStateException(
                    "cannot build a source map while " + this.openCount + " mapped regions are open");
        }
        this.resolvePendingStarts(this.text.length());
        final ArrayList<Mapping> mappings = new ArrayList<>(this.regionCount);
        for (int index = 0; index < this.regionCount; index++) {
            mappings.add(new Mapping(
                    this.starts[index],
                    this.ends[index],
                    Objects.requireNonNull(this.spans[index], "closed region span"),
                    this.names[index],
                    this.nestings[index]));
        }
        mappings.sort(MAPPING_ORDER);
        return new OutputSourceMap(this.text.toString(), mappings);
    }

    /**
     * Copies and returns the complete generated text.
     *
     * @return a new string containing all generated text
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return this.text.toString();
    }

    /**
     * Appends a nullable sequence according to the {@link Appendable} contract.
     *
     * @param text the sequence to append; {@code null} appends the four characters {@code null}
     * @return this writer
     * @throws IllegalStateException if the resulting generated text would exceed the configured maximum length
     */
    @NotNull
    @Override
    @Contract("_ -> this")
    public CodeWriter append(@Nullable final CharSequence text) {
        return this.write(text == null ? "null" : text);
    }

    /**
     * Appends a subsequence according to the {@link Appendable} contract.
     *
     * @param text the source sequence; {@code null} is treated as the four characters {@code null}
     * @param start the inclusive subsequence index
     * @param end the exclusive subsequence index
     * @return this writer
     * @throws IndexOutOfBoundsException if the endpoints do not satisfy
     *         {@code 0 <= start <= end <= text.length()}
     * @throws IllegalStateException if the resulting generated text would exceed the configured maximum length
     */
    @NotNull
    @Override
    @Contract("_, _, _ -> this")
    public CodeWriter append(@Nullable final CharSequence text, final int start, final int end) {
        final CharSequence actual = text == null ? "null" : text;
        Objects.checkFromToIndex(start, end, actual.length());
        return this.write(actual.subSequence(start, end));
    }

    /**
     * Appends one character through the shared normalization state machine.
     *
     * @param character the UTF-16 code unit to append
     * @return this writer
     * @throws IllegalStateException if the resulting generated text would exceed the configured maximum length
     */
    @NotNull
    @Override
    @Contract("_ -> this")
    public CodeWriter append(final char character) {
        return this.write(String.valueOf(character));
    }

    /**
     * Measures the current output column with the selected printer's width policy.
     *
     * @param printer the printer whose column measure defines layout width
     * @return the accepted starting column
     * @throws IllegalStateException if the measure is negative or exceeds the printer's starting-column bound
     */
    private int measurePrintStartColumn(@NotNull final DocPrinter printer) {
        final String currentLine = this.text.substring(this.lineStart);
        final String measuredLine;
        if (this.atLineStart && this.level > 0) {
            final StringBuilder withIndentation = new StringBuilder(currentLine);
            for (int indentation = 0; indentation < this.level; indentation++) {
                withIndentation.append(this.options.indentUnit());
            }
            measuredLine = withIndentation.toString();
        } else {
            measuredLine = currentLine;
        }
        final int width = printer.options().columnWidth().width(measuredLine);
        if (width < 0) {
            throw new IllegalStateException("column measure returned a negative width: " + width);
        }
        if (width > MAX_PRINT_START_COLUMN) {
            throw new IllegalStateException(
                    "cannot print a document at column " + width
                            + ": the document printer accepts start columns up to 10000");
        }
        return width;
    }

    /**
     * Checks the exact translated output length before any visible writer mutation.
     *
     * @param buffer the complete printer output
     * @param keptLength the prefix retained after final-indentation removal
     * @param printerSeparator the separator to translate
     * @throws IllegalStateException if the translated output exceeds the configured length
     */
    private void ensurePrintedLength(@NotNull final PrintBuffer buffer, final int keptLength,
                                     @NotNull final String printerSeparator) {
        int separatorCount = 0;
        int searchFrom = 0;
        while (searchFrom < keptLength) {
            final int separator = buffer.indexOf(printerSeparator, searchFrom);
            if (separator < 0 || separator + printerSeparator.length() > keptLength) {
                break;
            }
            separatorCount++;
            searchFrom = separator + printerSeparator.length();
        }
        final boolean firstLineHasContent = keptLength > 0 && !buffer.startsWith(printerSeparator);
        final long indentation = this.atLineStart && firstLineHasContent
                ? (long) this.level * this.options.indentUnit().length()
                : 0L;
        final long translated = (long) keptLength
                - (long) separatorCount * printerSeparator.length()
                + (long) separatorCount * this.options.lineSeparator().length();
        if ((long) this.text.length() + translated + indentation > this.options.maxLength()) {
            throw this.lengthExceeded();
        }
    }

    /**
     * Replays buffered text and annotation events through the writer's normalization state.
     *
     * <p>The caller has already validated every limit and reserved all required region capacity, so replay cannot throw
     * a documented limit failure or observe cancellation midway.
     *
     * @param buffer the complete printer output
     * @param keptLength the retained output prefix
     * @param printerSeparator the printer separator translated during replay
     * @param recorder ordered mapped-annotation events
     */
    private void transferPrinted(@NotNull final PrintBuffer buffer, final int keptLength,
                                 @NotNull final String printerSeparator, @NotNull final PrintRecorder recorder) {
        final int[] slots = new int[recorder.maxDepth()];
        int slotCount = 0;
        int copied = 0;
        boolean firstLine = true;
        for (int event = 0; event < recorder.eventCount(); event++) {
            final int target = Math.min(recorder.offset(event), keptLength);
            firstLine = this.transferPrintedRange(buffer, copied, target, printerSeparator, firstLine);
            copied = target;
            if (recorder.kind(event) == PRINT_EVENT_ENTER) {
                slots[slotCount++] = this.openRegion(recorder.span(event), recorder.name(event));
            } else {
                this.closeRegion(slots[--slotCount]);
            }
        }
        this.transferPrintedRange(buffer, copied, keptLength, printerSeparator, firstLine);
    }

    /**
     * Copies one event-free printer-output range while translating complete separators.
     *
     * @param buffer the printer output
     * @param start the inclusive source offset
     * @param end the exclusive source offset
     * @param printerSeparator the complete separator sequence
     * @param firstLine whether no printer separator has yet been copied
     * @return whether the call remains on its first printed line
     */
    private boolean transferPrintedRange(@NotNull final PrintBuffer buffer, final int start, final int end,
                                         @NotNull final String printerSeparator, final boolean firstLine) {
        int position = start;
        boolean onFirstLine = firstLine;
        while (position < end) {
            int separator = buffer.indexOfInRange(printerSeparator, position, end);
            if (separator < 0 || separator + printerSeparator.length() > end) {
                separator = end;
            }
            if (separator > position) {
                this.pendingCr = false;
                if (this.atLineStart) {
                    if (onFirstLine) {
                        for (int indentation = 0; indentation < this.level; indentation++) {
                            this.text.append(this.options.indentUnit());
                        }
                    }
                    this.resolvePendingStarts(this.text.length());
                    this.atLineStart = false;
                }
                buffer.appendTo(this.text, position, separator);
                position = separator;
            }
            if (position < end) {
                this.emitSeparator(false);
                onFirstLine = false;
                position += printerSeparator.length();
            }
        }
        return onFirstLine;
    }

    /**
     * Allocates and opens one mapping slot without creating a public region handle.
     *
     * @param span the non-null source span associated with the slot
     * @param name the optional source-map symbol name
     * @return the allocated slot index
     * @throws IllegalStateException if the open-region or table limit has been reached
     */
    private int openRegion(@NotNull final Span span, @Nullable final String name) {
        if (this.openCount == MAX_OPEN_REGIONS) {
            throw new IllegalStateException("at most 65535 mapped regions may be open at once");
        }
        if (this.regionCount == MAX_ARRAY_LENGTH) {
            throw new IllegalStateException("the mapped region table has reached the JVM soft array-length limit");
        }
        this.ensureRegionCapacity(this.regionCount + 1);
        this.ensureOpenCapacity(this.openCount + 1);
        final int index = this.regionCount++;
        this.starts[index] = this.atLineStart ? -1 : this.text.length();
        this.ends[index] = -1;
        this.nestings[index] = this.openCount;
        this.spans[index] = span;
        this.names[index] = name;
        this.open[this.openCount++] = index;
        if (!this.atLineStart) {
            this.pendingFrom = this.openCount;
        }
        return index;
    }

    /**
     * Verifies atomically that one write fits the configured length.
     *
     * @param input the stable sequence to measure
     * @throws IllegalStateException if the exact normalized result exceeds the limit
     */
    private void ensureWritable(@NotNull final CharSequence input) {
        final int inputLength = input.length();
        final long indentation = (long) this.level * this.options.indentUnit().length();
        final long bound = this.text.length()
                + 2L * inputLength
                + (inputLength + 1L) * indentation;
        if (bound <= this.options.maxLength()) {
            return;
        }
        if (this.countResultLength(input) > this.options.maxLength()) {
            throw this.lengthExceeded();
        }
    }

    /**
     * Simulates normalization without changing any writer state.
     *
     * @param input the stable sequence to count
     * @return the exact resulting generated length
     */
    private long countResultLength(@NotNull final CharSequence input) {
        long length = this.text.length();
        boolean simulatedLineStart = this.atLineStart;
        boolean simulatedPendingCr = this.pendingCr;
        final long indentation = (long) this.level * this.options.indentUnit().length();
        final int separatorLength = this.options.lineSeparator().length();
        for (int index = 0; index < input.length(); index++) {
            final char character = input.charAt(index);
            if (character == '\n' && simulatedPendingCr) {
                simulatedPendingCr = false;
                continue;
            }
            if (character == '\r') {
                if (index + 1 < input.length() && input.charAt(index + 1) == '\n') {
                    index++;
                    simulatedPendingCr = false;
                } else {
                    simulatedPendingCr = true;
                }
                length += separatorLength;
                simulatedLineStart = true;
            } else if (character == '\n') {
                simulatedPendingCr = false;
                length += separatorLength;
                simulatedLineStart = true;
            } else {
                simulatedPendingCr = false;
                if (simulatedLineStart) {
                    length += indentation;
                    simulatedLineStart = false;
                }
                length++;
            }
        }
        return length;
    }

    /**
     * Applies the normalized write after its atomic length check.
     *
     * @param input the stable sequence to append
     */
    private void writeUnchecked(@NotNull final CharSequence input) {
        for (int index = 0; index < input.length(); index++) {
            final char character = input.charAt(index);
            if (character == '\n' && this.pendingCr) {
                this.pendingCr = false;
                continue;
            }
            if (character == '\r') {
                final boolean paired = index + 1 < input.length() && input.charAt(index + 1) == '\n';
                if (paired) {
                    index++;
                }
                this.emitSeparator(!paired);
            } else if (character == '\n') {
                this.emitSeparator(false);
            } else {
                this.pendingCr = false;
                if (this.atLineStart) {
                    for (int indentation = 0; indentation < this.level; indentation++) {
                        this.text.append(this.options.indentUnit());
                    }
                    this.resolvePendingStarts(this.text.length());
                    this.atLineStart = false;
                }
                this.text.append(character);
            }
        }
    }

    /**
     * Emits one normalized separator and advances writer coordinates.
     *
     * @param leavePendingCr whether a following leading LF must be dropped
     */
    private void emitSeparator(final boolean leavePendingCr) {
        this.resolvePendingStarts(this.text.length());
        this.text.append(this.options.lineSeparator());
        this.line++;
        this.lineStart = this.text.length();
        this.atLineStart = true;
        this.pendingFrom = this.openCount;
        this.pendingCr = leavePendingCr;
    }

    /**
     * Assigns a generated start to every region pending at the current line start.
     *
     * <p>A closed pending region receives a zero-length range at the same location. Resolving it together with its
     * enclosing open regions preserves nesting when lazy indentation is emitted after its close.
     *
     * @param value the first generated code offset after indentation, or the offset before a separator
     */
    private void resolvePendingStarts(final int value) {
        for (int stackIndex = this.pendingFrom; stackIndex < this.openCount; stackIndex++) {
            this.starts[this.open[stackIndex]] = value;
        }
        for (int index = 0; index < this.pendingClosedCount; index++) {
            final int region = this.pendingClosed[index];
            this.starts[region] = value;
            this.ends[region] = value;
        }
        this.pendingClosedCount = 0;
        this.pendingFrom = this.openCount;
    }

    /**
     * Closes one region after enforcing stack order.
     *
     * @param index the region slot to close
     * @throws IllegalStateException if another region is nested inside the requested region
     */
    private void closeRegion(final int index) {
        if (this.openCount == 0 || this.open[this.openCount - 1] != index) {
            throw new IllegalStateException("cannot close a mapped region while an inner region is still open");
        }
        this.openCount--;
        if (this.starts[index] < 0) {
            this.pendingClosed[this.pendingClosedCount++] = index;
        } else {
            this.ends[index] = this.text.length();
        }
        this.pendingFrom = Math.min(this.pendingFrom, this.openCount);
    }

    /**
     * Grows all per-region arrays together when a new slot does not fit.
     *
     * @param needed the required slot count
     * @throws IllegalStateException if the JVM soft array-length limit cannot hold {@code needed}
     */
    private void ensureRegionCapacity(final int needed) {
        if (needed <= this.starts.length) {
            return;
        }
        final int oldLength = this.starts.length;
        final int capacity = grow(oldLength, needed);
        this.starts = Arrays.copyOf(this.starts, capacity);
        this.ends = Arrays.copyOf(this.ends, capacity);
        Arrays.fill(this.starts, oldLength, capacity, -1);
        Arrays.fill(this.ends, oldLength, capacity, -1);
        this.nestings = Arrays.copyOf(this.nestings, capacity);
        this.spans = Arrays.copyOf(this.spans, capacity);
        this.names = Arrays.copyOf(this.names, capacity);
        this.pendingClosed = Arrays.copyOf(this.pendingClosed, capacity);
    }

    /**
     * Grows the bounded open-region stack.
     *
     * @param needed the required open count
     */
    private void ensureOpenCapacity(final int needed) {
        if (needed > this.open.length) {
            final int doubled = Math.min(MAX_OPEN_REGIONS, this.open.length * 2);
            this.open = Arrays.copyOf(this.open, Math.max(doubled, needed));
        }
    }

    /**
     * Computes a doubled array capacity with a soft-maximum cap.
     *
     * <p>This calculation mirrors the run-table capacity rule in
     * {@link de.splatgames.aether.nodes.emit.internal.RegionSegments}.
     *
     * @param current the current positive capacity
     * @param needed the required capacity
     * @return a capacity at least {@code needed}
     * @throws IllegalStateException if the required capacity exceeds the soft maximum
     */
    private static int grow(final int current, final int needed) {
        if (needed > MAX_ARRAY_LENGTH) {
            throw new IllegalStateException("the mapped region table has reached the JVM soft array-length limit");
        }
        final int doubled = current > MAX_ARRAY_LENGTH / 2 ? MAX_ARRAY_LENGTH : current * 2;
        return Math.max(doubled, needed);
    }

    /**
     * Creates the configured maximum-length failure.
     *
     * @return a new actionable exception
     */
    @NotNull
    private IllegalStateException lengthExceeded() {
        return new IllegalStateException(
                "generated text would exceed the maximum length of " + this.options.maxLength() + " chars");
    }

    /**
     * Buffers printer output and rejects a prefix that cannot fit after separator translation.
     *
     * <p>Only a spaces-and-tabs-only final line following a complete printer separator can be discarded. The
     * retained-prefix index therefore advances over every initial-line character and every final line containing
     * non-whitespace. Translating CRLF to LF can at most halve that retained prefix, so exceeding twice the remaining
     * writer capacity proves that the final output cannot fit without waiting for the whole document.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class PrintBuffer implements Appendable {

        /**
         * Writer that supplies the standard maximum-length failure.
         */
        @NotNull
        private final CodeWriter writer;

        /**
         * Largest retained printer prefix that might still fit after translation.
         */
        private final long retainedLimit;

        /**
         * Printer separator that identifies a potentially discarded final line.
         */
        @NotNull
        private final String separator;

        /**
         * Complete printer output accumulated so far.
         */
        @NotNull
        private final StringBuilder content = new StringBuilder();

        /**
         * Index after the final character which must remain in the transferred output.
         */
        private int kept;

        /**
         * End offset of the separator before the current final line, or {@code -1} for the initial line.
         */
        private int finalLineSeparatorEnd = -1;

        /**
         * Whether the current final line contains content other than spaces or tabs.
         */
        private boolean finalLineHasContent;

        /**
         * Creates an empty bounded buffer.
         *
         * @param writer the writer receiving successful output
         * @param retainedLimit twice the writer's remaining capacity
         * @param separator the printer separator that can precede a discarded final line
         */
        private PrintBuffer(@NotNull final CodeWriter writer, final long retainedLimit,
                            @NotNull final String separator) {
            this.writer = writer;
            this.retainedLimit = retainedLimit;
            this.separator = separator;
        }

        /**
         * Appends a nullable sequence according to the {@link Appendable} contract.
         *
         * @param sequence the sequence; {@code null} denotes the characters {@code null}
         * @return this buffer
         * @throws IllegalStateException if the retained prefix proves that writer capacity cannot suffice
         */
        @NotNull
        @Override
        public PrintBuffer append(@Nullable final CharSequence sequence) {
            final CharSequence actual = sequence == null ? "null" : sequence;
            return this.append(actual, 0, actual.length());
        }

        /**
         * Appends a nullable sequence range according to the {@link Appendable} contract.
         *
         * @param sequence the source sequence; {@code null} denotes the characters {@code null}
         * @param start the inclusive source index
         * @param end the exclusive source index
         * @return this buffer
         * @throws IndexOutOfBoundsException if the endpoints do not identify a source range
         * @throws IllegalStateException if the retained prefix proves that writer capacity cannot suffice
         */
        @NotNull
        @Override
        public PrintBuffer append(@Nullable final CharSequence sequence, final int start, final int end) {
            final CharSequence actual = sequence == null ? "null" : sequence;
            Objects.checkFromToIndex(start, end, actual.length());
            for (int index = start; index < end; index++) {
                this.content.append(actual.charAt(index));
                this.updateKept();
            }
            return this;
        }

        /**
         * Appends one printer output unit.
         *
         * @param character the UTF-16 code unit to append
         * @return this buffer
         * @throws IllegalStateException if the retained prefix proves that writer capacity cannot suffice
         */
        @NotNull
        @Override
        public PrintBuffer append(final char character) {
            this.content.append(character);
            this.updateKept();
            return this;
        }

        /**
         * Returns the retained prefix after removing printer indentation on a final whitespace-only line.
         *
         * @param separator the printer's non-empty separator
         * @return the output prefix length retained for transfer
         */
        private int keptLength(@NotNull final String separator) {
            final int separatorStart = this.content.lastIndexOf(separator);
            final int suffixStart = separatorStart < 0 ? -1 : separatorStart + separator.length();
            if (suffixStart >= 0 && suffixStart < this.content.length() && this.kept <= suffixStart) {
                return suffixStart;
            }
            return this.content.length();
        }

        /**
         * Locates a separator or returns {@code -1} when no occurrence starts at or after the requested offset.
         *
         * @param value the text to find
         * @param fromIndex the first candidate offset
         * @return the matching offset or {@code -1}
         */
        private int indexOf(@NotNull final String value, final int fromIndex) {
            return this.content.indexOf(value, fromIndex);
        }

        /**
         * Locates a complete separator within one bounded output range.
         *
         * <p>Event-bounded transfer ranges partition the buffered output. Searching only the current range keeps a
         * transfer over many annotations on one long line linear rather than repeatedly scanning the same suffix.
         *
         * @param value the non-empty separator to find
         * @param fromIndex the first candidate offset
         * @param endIndex the exclusive end of the searchable range
         * @return the matching offset or {@code -1} when no complete occurrence lies in the range
         */
        private int indexOfInRange(@NotNull final String value, final int fromIndex, final int endIndex) {
            final int lastStart = endIndex - value.length();
            for (int candidate = fromIndex; candidate <= lastStart; candidate++) {
                int valueIndex = 0;
                while (valueIndex < value.length()
                        && this.content.charAt(candidate + valueIndex) == value.charAt(valueIndex)) {
                    valueIndex++;
                }
                if (valueIndex == value.length()) {
                    return candidate;
                }
            }
            return -1;
        }

        /**
         * Reports whether buffered output begins with the requested sequence.
         *
         * @param value the non-empty prefix candidate
         * @return {@code true} when the output begins with {@code value}
         */
        private boolean startsWith(@NotNull final String value) {
            return this.content.indexOf(value) == 0;
        }

        /**
         * Appends one buffered range to the writer's builder without an intermediate string.
         *
         * @param destination the final writer text
         * @param start the inclusive buffer offset
         * @param end the exclusive buffer offset
         */
        private void appendTo(@NotNull final StringBuilder destination, final int start, final int end) {
            destination.append(this.content, start, end);
        }

        /**
         * Updates the mandatory output prefix and applies the conservative capacity bound.
         *
         * <p>A final whitespace run is eligible for removal only after a complete printer separator and before any
         * non-whitespace final-line content. Processing one appended unit at a time avoids growing the buffer by an
         * unbounded whitespace-only initial line before the bound can reject it.
         *
         * @throws IllegalStateException if even maximal separator shrinking cannot make the prefix fit
         */
        private void updateKept() {
            final int end = this.content.length();
            final char character = this.content.charAt(end - 1);
            if (this.endsWithSeparator(end)) {
                this.kept = end;
                this.finalLineSeparatorEnd = end;
                this.finalLineHasContent = false;
            } else if (this.finalLineSeparatorEnd < 0 || this.finalLineHasContent
                    || (character != ' ' && character != '\t')) {
                this.kept = end;
                if (character != ' ' && character != '\t') {
                    this.finalLineHasContent = true;
                }
            }
            if (this.kept > this.retainedLimit) {
                throw this.writer.lengthExceeded();
            }
        }

        /**
         * Reports whether the current buffer end completes one printer separator.
         *
         * @param end the exclusive output end to test
         * @return {@code true} when the output ending at {@code end} ends in the printer separator
         */
        private boolean endsWithSeparator(final int end) {
            if (end < this.separator.length()) {
                return false;
            }
            final int separatorStart = end - this.separator.length();
            for (int index = 0; index < this.separator.length(); index++) {
                if (this.content.charAt(separatorStart + index) != this.separator.charAt(index)) {
                    return false;
                }
            }
            return true;
        }
    }

    /**
     * Records mapped annotation events at printer-relative UTF-16 offsets.
     *
     * <p>Foreign annotation values are skipped without affecting mapped nesting. Region and depth limits are checked
     * while the writer is still untouched, and parallel arrays retain printer event order for exact replay.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class PrintRecorder implements DocPrintListener {

        /**
         * Number of caller regions already open before printing.
         */
        private final int callerDepth;

        /**
         * Number of mapping slots allocated before printing.
         */
        private final int existingRegions;

        /**
         * Event kinds in printer callback order.
         */
        @NotNull
        private byte[] kinds = new byte[16];

        /**
         * Printer-relative UTF-16 offsets in callback order.
         */
        @NotNull
        private int[] offsets = new int[16];

        /**
         * Source spans retained for each mapped event.
         */
        @NotNull
        private Span[] spans = new Span[16];

        /**
         * Optional source-map names retained for each mapped event.
         */
        @NotNull
        private String[] names = new String[16];

        /**
         * Number of mapped entry and exit events.
         */
        private int eventCount;

        /**
         * Number of mapped annotation occurrences.
         */
        private int regionCount;

        /**
         * Current mapped annotation depth.
         */
        private int depth;

        /**
         * Greatest mapped annotation depth observed.
         */
        private int maxDepth;

        /**
         * Creates an empty recorder relative to the writer's existing tables.
         *
         * @param callerDepth number of mapped caller regions already open
         * @param existingRegions number of mapping slots already allocated
         */
        private PrintRecorder(final int callerDepth, final int existingRegions) {
            this.callerDepth = callerDepth;
            this.existingRegions = existingRegions;
        }

        /**
         * Records the start of a recognized mapped annotation.
         *
         * @param annotation the opaque printer annotation
         * @param position the printer-relative start position
         * @throws IllegalStateException if mapped-region depth or table size would exceed its limit
         */
        @Override
        public void enter(@NotNull final Object annotation, @NotNull final PrintPosition position) {
            final AnnotationMapping mapping = mapping(annotation);
            if (mapping == null) {
                return;
            }
            final int nextDepth = this.depth + 1;
            if (this.callerDepth + nextDepth > MAX_OPEN_REGIONS) {
                throw new IllegalStateException("at most 65535 mapped regions may be open at once");
            }
            final int nextCount = this.regionCount + 1;
            if ((long) this.existingRegions + nextCount > MAX_ARRAY_LENGTH) {
                throw new IllegalStateException("the mapped region table has reached the JVM soft array-length limit");
            }
            this.appendEvent(PRINT_EVENT_ENTER, position.offset(), mapping.span(), mapping.name());
            this.depth = nextDepth;
            this.maxDepth = Math.max(this.maxDepth, nextDepth);
            this.regionCount = nextCount;
        }

        /**
         * Records the end of a recognized mapped annotation.
         *
         * @param annotation the opaque printer annotation
         * @param position the printer-relative exclusive end position
         * @throws IllegalStateException if the event arrays reach the JVM soft array-length limit
         */
        @Override
        public void exit(@NotNull final Object annotation, @NotNull final PrintPosition position) {
            final AnnotationMapping mapping = mapping(annotation);
            if (mapping == null) {
                return;
            }
            this.appendEvent(PRINT_EVENT_EXIT, position.offset(), mapping.span(), mapping.name());
            this.depth--;
        }

        /**
         * Returns the number of mapped annotation occurrences.
         *
         * @return the number of slots required for replay
         */
        private int regionCount() {
            return this.regionCount;
        }

        /**
         * Returns the maximum mapped annotation depth.
         *
         * @return the number of temporary slot-stack entries required for replay
         */
        private int maxDepth() {
            return this.maxDepth;
        }

        /**
         * Returns the number of recorded entry and exit events.
         *
         * @return the active event-array length
         */
        private int eventCount() {
            return this.eventCount;
        }

        /**
         * Returns one event kind.
         *
         * @param index the event index
         * @return {@link #PRINT_EVENT_ENTER} or {@link #PRINT_EVENT_EXIT}
         */
        private byte kind(final int index) {
            return this.kinds[index];
        }

        /**
         * Returns one printer-relative event offset.
         *
         * @param index the event index
         * @return a non-negative UTF-16 offset
         */
        private int offset(final int index) {
            return this.offsets[index];
        }

        /**
         * Returns the source span carried by one event.
         *
         * @param index the event index
         * @return the recognized source span
         */
        @NotNull
        private Span span(final int index) {
            return Objects.requireNonNull(this.spans[index], "print event span");
        }

        /**
         * Returns the optional source-map name carried by one event.
         *
         * @param index the event index
         * @return the name or {@code null}
         */
        @Nullable
        private String name(final int index) {
            return this.names[index];
        }

        /**
         * Appends one mapped event after reserving parallel-array capacity.
         *
         * @param kind the event kind
         * @param offset the printer-relative UTF-16 offset
         * @param span the source span
         * @param name the optional source-map name
         * @throws IllegalStateException if the event arrays reach the JVM soft array-length limit
         */
        private void appendEvent(final byte kind, final int offset, @NotNull final Span span,
                                 @Nullable final String name) {
            this.ensureEventCapacity();
            this.kinds[this.eventCount] = kind;
            this.offsets[this.eventCount] = offset;
            this.spans[this.eventCount] = span;
            this.names[this.eventCount] = name;
            this.eventCount++;
        }

        /**
         * Doubles the event arrays when the next event does not fit.
         *
         * @throws IllegalStateException if the arrays already use the JVM soft maximum
         */
        private void ensureEventCapacity() {
            if (this.eventCount < this.kinds.length) {
                return;
            }
            if (this.eventCount == MAX_ARRAY_LENGTH) {
                throw new IllegalStateException("the mapped region table has reached the JVM soft array-length limit");
            }
            final int capacity = grow(this.kinds.length, this.eventCount + 1);
            this.kinds = Arrays.copyOf(this.kinds, capacity);
            this.offsets = Arrays.copyOf(this.offsets, capacity);
            this.spans = Arrays.copyOf(this.spans, capacity);
            this.names = Arrays.copyOf(this.names, capacity);
        }

        /**
         * Extracts mapping data from a recognized annotation value.
         *
         * @param annotation the opaque annotation supplied by the printer
         * @return extracted mapping data, or {@code null} for a foreign annotation
         */
        @Nullable
        private static AnnotationMapping mapping(@NotNull final Object annotation) {
            return switch (annotation) {
                case Span span -> new AnnotationMapping(span, null);
                case EmitAnnotation emit -> new AnnotationMapping(emit.span(), emit.name());
                default -> null;
            };
        }
    }

    /**
     * Holds the source span and optional name extracted from one recognized annotation.
     *
     * @param span the non-null source span
     * @param name the optional source-map name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record AnnotationMapping(@NotNull Span span, @Nullable String name) {
    }

    /**
     * Tracks idempotent close state for one writer-owned region slot.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Region implements MappedRegion {

        /**
         * Writer whose arrays own the region slot.
         */
        @NotNull
        private final CodeWriter writer;

        /**
         * Slot index allocated at open time.
         */
        private final int index;

        /**
         * Whether close completed successfully.
         */
        private boolean closed;

        /**
         * Creates a handle for one newly opened region.
         *
         * @param writer the owning writer
         * @param index the allocated region slot
         */
        private Region(@NotNull final CodeWriter writer, final int index) {
            this.writer = writer;
            this.index = index;
        }

        /**
         * Closes the slot once, retaining the handle as an idempotent no-op afterwards.
         *
         * @throws IllegalStateException if a later region remains open
         */
        @Override
        public void close() {
            if (this.closed) {
                return;
            }
            this.writer.closeRegion(this.index);
            this.closed = true;
        }
    }
}
