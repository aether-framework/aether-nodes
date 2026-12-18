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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticBuilder;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.kit.lines.internal.LineText;
import de.splatgames.aether.nodes.kit.lines.shape.ClassifiedLine;
import de.splatgames.aether.nodes.kit.lines.shape.CommentSyntax;
import de.splatgames.aether.nodes.kit.lines.shape.EntrySyntax;
import de.splatgames.aether.nodes.kit.lines.shape.LineClassifier;
import de.splatgames.aether.nodes.kit.lines.shape.LineShape;
import de.splatgames.aether.nodes.kit.lines.shape.SectionSyntax;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Combines continuation, classification, diagnostics and limits into the level-one line-format facade.
 *
 * <p>A format can stream raw {@link LogicalLine}s through {@link #reader(SourceUnit, Diagnostics)}, classify one line
 * or eagerly return every {@link ClassifiedLine}. Reader diagnostics for a logical line are emitted while that line is
 * assembled; classifier diagnostics follow in ascending logical offset order.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=lineFormatReadAll :
 * final CommentSyntax comments = CommentSyntax.builder()
 *         .lineComment("#")
 *         .lineComment(";")
 *         .inlineComment(";", CommentSyntax.InlineRule.AFTER_WHITESPACE)
 *         .build();
 * final LineFormat format = LineFormat.builder()
 *         .continuation(Continuation.backslash())
 *         .comments(comments)
 *         .sections(SectionSyntax.brackets())
 *         .entries(EntrySyntax.builder().delimiter("=").inlineComments(comments).build())
 *         .build();
 * final SourceUnit unit = SourceUnit.standalone(
 *         SourceText.of("app.conf", "[server]\nhost = example.org\nport = 8080 ; default\n"));
 * final Diagnostics diagnostics = Diagnostics.create();
 * final List<String> seen = new ArrayList<>();
 * for (final ClassifiedLine line : format.readAll(unit, diagnostics)) {
 *     switch (line.shape()) {
 *         case LineShape.Section section -> seen.add("section " + line.text(section.name()));
 *         case LineShape.Entry entry when entry.value() != null ->
 *                 seen.add(line.text(entry.key()) + " -> " + line.text(entry.value()));
 *         default -> { }
 *     }
 * }
 * // seen -> ["section server", "host -> example.org", "port -> 8080"]
 * }
 * <!-- @formatter:on -->
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=lineFormatCancellable :
 * final LineFormat format = LineFormat.plain();
 * final SourceUnit unit = SourceUnit.standalone(
 *         SourceText.of("generated.conf", "value\n".repeat(1_024)));
 * final Diagnostics diagnostics = Diagnostics.create();
 * final boolean requested;
 * final LineReadResult result;
 * try (CancellationSource source = CancellationSource.create()) {
 *     requested = source.cancel();
 *     result = format.readAll(unit, diagnostics, source.token());
 * }
 * final int completed = result.lines().size();
 * final boolean complete = result.isComplete();
 * // requested -> true
 * // completed -> 1023
 * // complete  -> false
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Indentation wiring</h2>
 * An {@link IndentationContinuation} without a head predicate is wired at build time to accept only physical lines that
 * classify as entries with delimiters. This prevents a section or bare text from absorbing a later indented entry. The
 * wired strategy is returned by {@link #continuation()}. A format without entry syntax must provide its own indentation
 * head predicate. Comment-line skipping remains an explicit continuation-strategy setting and is never inferred.
 *
 * <h2>Cancellation</h2>
 * Cancellable readers poll through {@link LogicalLineReader}. The cancellable eager overload catches only
 * {@link CancelledException} and returns an incomplete {@link LineReadResult}; strategy exceptions and reader protocol
 * failures propagate. Lines completed before cancellation and diagnostics already emitted remain available.
 *
 * <h2>Thread safety</h2>
 * Formats are immutable and thread-safe. Each reader is confined to one thread, and each diagnostics collector follows
 * its own single-threaded lifecycle. Builders are mutable and confined to one thread.
 *
 * <h2>Performance</h2>
 * Eager reads are linear in physical-line visits plus classification token checks and retain every classified line.
 * Streaming through {@link #reader(SourceUnit, Diagnostics)} retains only reader state and the caller's own results.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Builder
 * @see LineReadResult
 * @see LineClassifier
 */
public final class LineFormat {

    /**
     * Shared format with no continuation or classification syntax and default limits.
     */
    @NotNull
    private static final LineFormat PLAIN = new LineFormat(
            Continuation.none(), null, null, null, LineLimits.defaults(),
            LineClassifier.of(null, null, null));

    /**
     * Continuation strategy after any indentation-head wiring.
     */
    @NotNull
    private final Continuation continuation;

    /**
     * Optional comment syntax.
     */
    @Nullable
    private final CommentSyntax comments;

    /**
     * Optional section syntax.
     */
    @Nullable
    private final SectionSyntax sections;

    /**
     * Optional entry syntax.
     */
    @Nullable
    private final EntrySyntax entries;

    /**
     * Logical-line limits.
     */
    @NotNull
    private final LineLimits limits;

    /**
     * Classifier built from the three optional syntaxes.
     */
    @NotNull
    private final LineClassifier classifier;

    /**
     * Creates one immutable format snapshot.
     *
     * @param continuation the wired continuation strategy
     * @param comments the optional comment syntax
     * @param sections the optional section syntax
     * @param entries the optional entry syntax
     * @param limits the logical-line limits
     * @param classifier the classifier for the optional syntaxes
     */
    private LineFormat(@NotNull final Continuation continuation,
            @Nullable final CommentSyntax comments,
            @Nullable final SectionSyntax sections,
            @Nullable final EntrySyntax entries,
            @NotNull final LineLimits limits,
            @NotNull final LineClassifier classifier
    ) {
        this.continuation = continuation;
        this.comments = comments;
        this.sections = sections;
        this.entries = entries;
        this.limits = limits;
        this.classifier = classifier;
    }

    /**
     * Creates a reusable builder with no continuation or classification syntax and default limits.
     *
     * @return a new mutable builder
     */
    @Contract(value = "-> new", pure = true)
    @NotNull
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns the shared plain format.
     *
     * <p>The format uses {@link Continuation#none()}, has no comment, section or entry syntax, and uses
     * {@link LineLimits#defaults()}.
     *
     * @return the shared immutable plain format
     */
    @Contract(pure = true)
    @NotNull
    public static LineFormat plain() {
        return PLAIN;
    }

    /**
     * Returns the continuation strategy used by readers.
     *
     * <p>When automatic indentation wiring occurred, the value is the wired immutable snapshot rather than the instance
     * supplied to the builder. Every other strategy is retained by identity.
     *
     * @return the wired continuation strategy
     */
    @Contract(pure = true)
    @NotNull
    public Continuation continuation() {
        return this.continuation;
    }

    /**
     * Returns the comment syntax.
     *
     * @return the configured immutable syntax, or {@code null}
     */
    @Contract(pure = true)
    @Nullable
    public CommentSyntax comments() {
        return this.comments;
    }

    /**
     * Returns the section syntax.
     *
     * @return the configured immutable syntax, or {@code null}
     */
    @Contract(pure = true)
    @Nullable
    public SectionSyntax sections() {
        return this.sections;
    }

    /**
     * Returns the entry syntax.
     *
     * @return the configured immutable syntax, or {@code null}
     */
    @Contract(pure = true)
    @Nullable
    public EntrySyntax entries() {
        return this.entries;
    }

    /**
     * Returns the logical-line limits passed to every reader.
     *
     * @return the configured immutable limits
     */
    @Contract(pure = true)
    @NotNull
    public LineLimits limits() {
        return this.limits;
    }

    /**
     * Returns the classifier built from the format's optional syntaxes.
     *
     * @return the immutable shared classifier
     */
    @Contract(pure = true)
    @NotNull
    public LineClassifier classifier() {
        return this.classifier;
    }

    /**
     * Reads and classifies every logical line without cancellation.
     *
     * <p>An empty source returns an empty list. A source consisting of one physical terminator returns one blank line.
     * Reader and classifier diagnostics are emitted into {@code diagnostics}. Strategy exceptions and protocol failures
     * propagate unchanged.
     *
     * @param unit the immutable physical source unit
     * @param diagnostics the open single-threaded diagnostics collector
     * @return an unmodifiable input-order list of classified lines
     * @throws NullPointerException if {@code unit} or {@code diagnostics} is {@code null}
     * @throws IllegalStateException if source materialization, strategy protocol or diagnostics lifecycle validation
     *         fails
     */
    @NotNull
    public @Unmodifiable List<ClassifiedLine> readAll(@NotNull final SourceUnit unit,
            @NotNull final Diagnostics diagnostics
    ) {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(diagnostics, "diagnostics");
        final LogicalLineReader reader = this.reader(unit, diagnostics);
        final List<ClassifiedLine> lines = new ArrayList<>();
        while (true) {
            final LogicalLine line = reader.next();
            if (line == null) {
                break;
            }
            lines.add(this.classify(line, diagnostics));
        }
        return List.copyOf(lines);
    }

    /**
     * Reads and classifies logical lines until input ends or cancellation is observed.
     *
     * <p>Cancellation is polled by the reader after every
     * {@value LogicalLineReader#CANCELLATION_INTERVAL} physical-line visits. A pre-cancelled token therefore permits
     * 1,023 single-piece lines before the next visit aborts. Cancellation returns an incomplete result containing only
     * fully completed lines; every other failure propagates unchanged.
     *
     * @param unit the immutable physical source unit
     * @param diagnostics the open single-threaded diagnostics collector
     * @param cancellation the cancellation token
     * @return a new result containing completed lines and the completion flag
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if source materialization, strategy protocol or diagnostics lifecycle validation
     *         fails
     */
    @NotNull
    public LineReadResult readAll(@NotNull final SourceUnit unit,
            @NotNull final Diagnostics diagnostics,
            @NotNull final Cancellation cancellation
    ) {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(cancellation, "cancellation");
        final LogicalLineReader reader = this.reader(unit, diagnostics, cancellation);
        final List<ClassifiedLine> lines = new ArrayList<>();
        try {
            while (true) {
                final LogicalLine line = reader.next();
                if (line == null) {
                    return LineReadResult.of(lines, true);
                }
                lines.add(this.classify(line, diagnostics));
            }
        } catch (final CancelledException ignored) {
            return LineReadResult.of(lines, false);
        }
    }

    /**
     * Opens a logical-line reader that never observes cancellation.
     *
     * @param unit the immutable physical source unit
     * @param diagnostics the open single-threaded diagnostics collector
     * @return a new reader using {@link #continuation()} and {@link #limits()}
     * @throws NullPointerException if {@code unit} or {@code diagnostics} is {@code null}
     * @throws IllegalStateException if source materialization fails or the strategy returns a null joiner
     */
    @Contract("_, _ -> new")
    @NotNull
    public LogicalLineReader reader(@NotNull final SourceUnit unit, @NotNull final Diagnostics diagnostics) {
        return LogicalLineReader.open(
                Objects.requireNonNull(unit, "unit"),
                this.continuation,
                this.limits,
                Objects.requireNonNull(diagnostics, "diagnostics"));
    }

    /**
     * Opens a logical-line reader that polls a cancellation token at bounded physical-line visit intervals.
     *
     * @param unit the immutable physical source unit
     * @param diagnostics the open single-threaded diagnostics collector
     * @param cancellation the cancellation token
     * @return a new reader using {@link #continuation()} and {@link #limits()}
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if source materialization fails or the strategy returns a null joiner
     */
    @Contract("_, _, _ -> new")
    @NotNull
    public LogicalLineReader reader(@NotNull final SourceUnit unit,
            @NotNull final Diagnostics diagnostics,
            @NotNull final Cancellation cancellation
    ) {
        return LogicalLineReader.open(
                Objects.requireNonNull(unit, "unit"),
                this.continuation,
                this.limits,
                Objects.requireNonNull(diagnostics, "diagnostics"),
                Objects.requireNonNull(cancellation, "cancellation"));
    }

    /**
     * Classifies one logical line and emits each classification problem as a line-kit diagnostic.
     *
     * <p>Shape ranges remain logical. Diagnostic spans are mapped through
     * {@link LogicalLine#toSourceSpan(int, int)} to physical source. A malformed section, key or value still returns
     * its documented shape after reporting.
     *
     * @param line the immutable logical line
     * @param diagnostics the open single-threaded diagnostics collector
     * @return a new pairing of the line and its classified shape
     * @throws NullPointerException if {@code line} or {@code diagnostics} is {@code null}
     * @throws IllegalStateException if the diagnostics collector is not open
     */
    @NotNull
    public ClassifiedLine classify(@NotNull final LogicalLine line, @NotNull final Diagnostics diagnostics) {
        Objects.requireNonNull(line, "line");
        Objects.requireNonNull(diagnostics, "diagnostics");
        final LineShape shape = this.classifier.classify(line,
                (@NotNull final LineProblemKind kind, final int start, final int end) ->
                        this.reportClassificationProblem(line, diagnostics, kind, start, end));
        return new ClassifiedLine(line, shape);
    }

    /**
     * Emits one classification problem with typed arguments and contextual help.
     *
     * @param line the classified logical line
     * @param diagnostics the open collector
     * @param kind the classifier problem kind
     * @param start the inclusive logical problem start
     * @param end the exclusive logical problem end
     * @throws IllegalStateException if a reader-only problem kind is supplied
     */
    private void reportClassificationProblem(@NotNull final LogicalLine line,
            @NotNull final Diagnostics diagnostics,
            @NotNull final LineProblemKind kind,
            final int start,
            final int end
    ) {
        final String text = line.text();
        final Span span = line.toSourceSpan(start, end);
        switch (kind) {
            case UNTERMINATED_SECTION -> {
                final SectionSyntax sectionSyntax = Objects.requireNonNull(this.sections, "section syntax");
                final DiagnosticBuilder builder = diagnostics.build(
                        kind.code(), span, kind.code().template().bind());
                consumeProof(builder.help("add `" + LineText.excerpt(
                        sectionSyntax.close(), 0, sectionSyntax.close().length(), 60) + "`").emitError());
            }
            case TEXT_AFTER_SECTION, EMPTY_SECTION_NAME, UNRECOGNIZED_LINE ->
                    consumeProof(diagnostics.error(kind.code(), span));
            case EMPTY_KEY -> consumeProof(diagnostics.error(
                    kind.code(), span, Arg.code("delimiter", text.substring(start, end))));
            case BARE_KEY -> {
                final EntrySyntax entrySyntax = Objects.requireNonNull(this.entries, "entry syntax");
                final Message message = kind.code().template().bind(
                        Arg.symbol("key", LineText.rawExcerpt(text, start, end, 60)),
                        Arg.code("delimiter", entrySyntax.delimiterList().getFirst()));
                final DiagnosticBuilder builder = diagnostics.build(kind.code(), span, message);
                consumeProof(builder.help(delimiterHelp(entrySyntax.delimiterList())).emitError());
            }
            case CONTINUED_BARE_KEY -> {
                final int headEnd = line.piece(0).length() > start
                        ? Math.min(end, line.piece(0).length())
                        : end;
                final TextRange headKey = trim(text, start, headEnd);
                consumeProof(diagnostics.error(kind.code(), span, Arg.symbol(
                        "key", LineText.rawExcerpt(text, headKey.start(), headKey.end(), 60))));
            }
            case UNTERMINATED_QUOTE -> {
                final String quote = String.valueOf(text.charAt(start));
                final DiagnosticBuilder builder = diagnostics.build(
                        kind.code(), span, kind.code().template().bind());
                consumeProof(builder.help("add a closing `" + quote + "`").emitError());
            }
            case DANGLING_CONTINUATION, WHITESPACE_AFTER_MARKER, LOGICAL_LINE_TOO_LONG, TOO_MANY_PIECES ->
                    throw new IllegalStateException("reader problem reported by the classifier: " + kind.name());
        }
    }

    /**
     * Builds declaration-order help for a bare key.
     *
     * @param delimiters the non-empty configured delimiter list
     * @return a stable help sentence with escaped tokens
     */
    @NotNull
    private static String delimiterHelp(@NotNull final List<String> delimiters) {
        if (delimiters.size() == 1) {
            final String delimiter = delimiters.getFirst();
            return "expected `" + LineText.excerpt(delimiter, 0, delimiter.length(), 60) + '`';
        }
        final StringBuilder result = new StringBuilder("expected one of ");
        for (int index = 0; index < delimiters.size(); index++) {
            if (index > 0) {
                result.append(", ");
            }
            final String delimiter = delimiters.get(index);
            result.append('`').append(LineText.excerpt(delimiter, 0, delimiter.length(), 60)).append('`');
        }
        return result.toString();
    }

    /**
     * Trims spaces and tabs from both sides of one valid range.
     *
     * @param text the complete logical text
     * @param start the inclusive range start
     * @param end the exclusive range end
     * @return the trimmed logical range
     */
    @NotNull
    private static TextRange trim(@NotNull final String text, final int start, final int end) {
        int trimmedStart = start;
        while (trimmedStart < end && isBlank(text.charAt(trimmedStart))) {
            trimmedStart++;
        }
        int trimmedEnd = end;
        while (trimmedEnd > trimmedStart && isBlank(text.charAt(trimmedEnd - 1))) {
            trimmedEnd--;
        }
        return TextRange.of(trimmedStart, trimmedEnd);
    }

    /**
     * Reports whether one character is line-format blank space.
     *
     * @param character the UTF-16 code unit
     * @return {@code true} only for U+0020 or U+0009
     */
    @Contract(pure = true)
    private static boolean isBlank(final char character) {
        return character == ' ' || character == '\t';
    }

    /**
     * Marks one required error proof as deliberately consumed after emission.
     *
     * @param ignored the emitted diagnostic proof
     */
    private static void consumeProof(@NotNull final ErrorReported ignored) {
        // Emission is the facade's side effect; the proof is not needed by its caller.
    }

    /**
     * Returns a bounded deterministic configuration summary.
     *
     * @return every continuation, syntax and limit setting
     */
    @NotNull
    @Override
    public String toString() {
        return "LineFormat[continuation=" + this.continuation
                + ", comments=" + (this.comments == null ? "none" : this.comments)
                + ", sections=" + (this.sections == null ? "none" : this.sections)
                + ", entries=" + (this.entries == null ? "none" : this.entries)
                + ", limits=" + this.limits + ']';
    }

    /**
     * Collects format settings before creating immutable snapshots.
     *
     * <p>Every successful {@link #build()} creates an independent format without consuming the builder.
     *
     * <h2>Thread safety</h2>
     * Builders are mutable and confined to one thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @CheckReturnValue
    public static final class Builder {

        /**
         * No continuation by default.
         */
        @NotNull
        private Continuation continuation = Continuation.none();

        /**
         * Optional comment syntax.
         */
        @Nullable
        private CommentSyntax comments;

        /**
         * Optional section syntax.
         */
        @Nullable
        private SectionSyntax sections;

        /**
         * Optional entry syntax.
         */
        @Nullable
        private EntrySyntax entries;

        /**
         * Default logical-line limits.
         */
        @NotNull
        private LineLimits limits = LineLimits.defaults();

        /**
         * Creates a builder containing plain-format defaults.
         */
        private Builder() {
        }

        /**
         * Sets the continuation strategy.
         *
         * @param continuation the immutable strategy
         * @return this builder
         * @throws NullPointerException if {@code continuation} is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder continuation(@NotNull final Continuation continuation) {
            this.continuation = Objects.requireNonNull(continuation, "continuation");
            return this;
        }

        /**
         * Sets comment syntax used by full-line and section classification.
         *
         * <p>This setting does not configure comment skipping in a continuation strategy.
         *
         * @param comments the immutable comment syntax
         * @return this builder
         * @throws NullPointerException if {@code comments} is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder comments(@NotNull final CommentSyntax comments) {
            this.comments = Objects.requireNonNull(comments, "comments");
            return this;
        }

        /**
         * Sets section-header syntax.
         *
         * @param sections the immutable section syntax
         * @return this builder
         * @throws NullPointerException if {@code sections} is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder sections(@NotNull final SectionSyntax sections) {
            this.sections = Objects.requireNonNull(sections, "sections");
            return this;
        }

        /**
         * Sets entry syntax.
         *
         * @param entries the immutable entry syntax
         * @return this builder
         * @throws NullPointerException if {@code entries} is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder entries(@NotNull final EntrySyntax entries) {
            this.entries = Objects.requireNonNull(entries, "entries");
            return this;
        }

        /**
         * Sets logical-line length and piece limits.
         *
         * @param limits the immutable limits
         * @return this builder
         * @throws NullPointerException if {@code limits} is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder limits(@NotNull final LineLimits limits) {
            this.limits = Objects.requireNonNull(limits, "limits");
            return this;
        }

        /**
         * Builds an immutable format snapshot and wires an absent indentation head predicate when possible.
         *
         * @return a new immutable line format
         * @throws IllegalStateException if an indentation continuation has no head predicate and no entry syntax exists
         */
        @Contract("-> new")
        @NotNull
        public LineFormat build() {
            final LineClassifier classifier = LineClassifier.of(this.comments, this.sections, this.entries);
            final Continuation wired;
            if (this.continuation instanceof IndentationContinuation indentation
                    && indentation.headPredicate() == null) {
                if (this.entries == null) {
                    throw new IllegalStateException(
                            "an indentation continuation needs a head predicate or an entry syntax");
                }
                wired = indentation.toBuilder()
                        .headPredicate(new EntryHeadPredicate(classifier))
                        .build();
            } else {
                wired = this.continuation;
            }
            return new LineFormat(
                    wired,
                    this.comments,
                    this.sections,
                    this.entries,
                    this.limits,
                    classifier);
        }
    }
}
