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
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticBuilder;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Streams logical lines assembled from one immutable source unit by a continuation strategy.
 *
 * <p>Opening materializes the source unit once, builds or reuses its line map and reads the strategy joiner once. Each
 * {@link #next()} then returns one {@link LogicalLine} or {@code null} at end of input. A trailing physical terminator
 * creates a virtual empty line in the core line map; the reader never emits that virtual line. LF, CRLF and lone CR are
 * the only physical terminators, and they are preserved in source while absent from logical text.
 *
 * <h2>Backslash continuation</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=logicalLineBackslash :
 * final SourceUnit unit = SourceUnit.standalone(
 *         SourceText.of("app.conf", "path = /usr/\\\n    local\nname = x\n"));
 * final Diagnostics diagnostics = Diagnostics.create();
 * final LogicalLineReader reader = LogicalLineReader.open(
 *         unit, Continuation.backslash(), LineLimits.defaults(), diagnostics);
 * final List<String> texts = new ArrayList<>();
 * while (true) {
 *     final LogicalLine line = reader.next();
 *     if (line == null) {
 *         break;
 *     }
 *     texts.add(line.text());
 * }
 * // texts -> ["path = /usr/    local", "name = x"]
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Indentation continuation</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=logicalLineIndentation :
 * final SourceUnit unit = SourceUnit.standalone(
 *         SourceText.of("app.conf", "message = first\n  second\nnext = value\n"));
 * final Diagnostics diagnostics = Diagnostics.create();
 * final IndentationContinuation continuation = IndentationContinuation.builder()
 *         .headPredicate((@NotNull final String text, final int start, final int end) -> {
 *             final int equals = text.indexOf('=', start);
 *             return equals >= 0 && equals < end;
 *         })
 *         .build();
 * final LogicalLineReader reader = LogicalLineReader.open(
 *         unit, continuation, LineLimits.defaults(), diagnostics);
 * final List<String> texts = new ArrayList<>();
 * while (true) {
 *     final LogicalLine line = reader.next();
 *     if (line == null) {
 *         break;
 *     }
 *     texts.add(line.text());
 * }
 * // texts -> ["message = first\nsecond", "next = value"]
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Diagnostics and limits</h2>
 * A committed marker at end of input reports {@code AN1000}. A strategy-reported whitespace problem emits
 * {@code AN1001} and a machine-applicable deletion of trailing spaces and tabs. A physical piece that would cross the
 * configured text or piece bound reports {@code AN1002} or {@code AN1003}; the refused physical line remains available
 * as the next logical head. A head that already exceeds the text limit is returned whole and reported, never truncated.
 *
 * <h2>Failure and cancellation</h2>
 * Strategy protocol violations throw {@link IllegalStateException}. Exceptions deliberately thrown by strategy code
 * propagate unchanged. The cancellable overload checks its token after every {@value #CANCELLATION_INTERVAL} physical
 * line visits. When requested, it throws {@link de.splatgames.aether.nodes.control.CancelledException}. After any
 * exception escapes {@link #next()}, the partially read line cannot be resumed: every later call throws
 * {@link IllegalStateException}.
 *
 * <h2>Thread safety</h2>
 * Readers are mutable and confined to one thread. Returned logical lines and configured built-in strategies are
 * immutable and thread-safe. A diagnostics collector follows its own single-threaded lifecycle.
 *
 * <h2>Performance</h2>
 * Character work is linear in copied and inspected text plus physical-line visits. Built-in strategies visit a
 * physical line at most twice. A user strategy that tentatively stages lines it also accepts as heads can cause
 * quadratic visits;
 * storage remains bounded by {@link LineLimits#maxPiecesPerLine()}, and cancellation counts every revisit. The reader
 * reuses flyweights and primitive work arrays and allocates no object per physical line.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Continuation
 * @see LogicalLine
 */
public final class LogicalLineReader {

    /**
     * Number of physical-line visits between cancellation polls.
     */
    public static final int CANCELLATION_INTERVAL = 1_024;

    /**
     * Initial number of reusable piece slots.
     */
    private static final int INITIAL_PIECES = 8;

    /**
     * Source unit whose physical text is read.
     */
    @NotNull
    private final SourceUnit unit;

    /**
     * Immutable strategy shared with the caller.
     */
    @NotNull
    private final Continuation continuation;

    /**
     * Limits applied before appending each physical piece.
     */
    @NotNull
    private final LineLimits limits;

    /**
     * Collector receiving warnings and limit errors.
     */
    @NotNull
    private final Diagnostics diagnostics;

    /**
     * Cancellation token polled at fixed visit thresholds.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Materialized source text retained for every callback and result.
     */
    @NotNull
    private final String source;

    /**
     * Core map that exclusively defines physical-line boundaries.
     */
    @NotNull
    private final LineMap lineMap;

    /**
     * Number of non-virtual physical lines.
     */
    private final int physicalCount;

    /**
     * Strategy joiner read once during opening.
     */
    @NotNull
    private final String joiner;

    /**
     * Repositioned physical-line callback view.
     */
    @NotNull
    private final ReaderLine line;

    /**
     * Repositioned logical-state callback view.
     */
    @NotNull
    private final State state;

    /**
     * Source starts of copied pieces in the current logical line.
     */
    @NotNull
    private int[] pieceStarts = new int[INITIAL_PIECES];

    /**
     * Source ends of copied pieces in the current logical line.
     */
    @NotNull
    private int[] pieceEnds = new int[INITIAL_PIECES];

    /**
     * Physical line number of each copied piece.
     */
    @NotNull
    private int[] pieceLines = new int[INITIAL_PIECES];

    /**
     * Marker offset of each copied piece or {@link Continuation#NO_MARKER}.
     */
    @NotNull
    private int[] pieceMarkers = new int[INITIAL_PIECES];

    /**
     * Content end aligned with each copied piece.
     */
    @NotNull
    private int[] pieceContentEnds = new int[INITIAL_PIECES];

    /**
     * Joiner anchor preceding each piece after the head.
     */
    @NotNull
    private int[] pieceJoinAnchors = new int[INITIAL_PIECES];

    /**
     * Marker returned while validating the current candidate piece.
     */
    private int candidateMarker;

    /**
     * Source start returned while validating the current candidate piece.
     */
    private int candidateStart;

    /**
     * Source end returned while validating the current candidate piece.
     */
    private int candidateEnd;

    /**
     * Content end of the physical line that supplied the current candidate piece.
     */
    private int candidateContentEnd;

    /**
     * Index of the next non-consumed physical line.
     */
    private int cursor;

    /**
     * Number of successfully returned logical lines.
     */
    private int count;

    /**
     * Number of physical-line visits across all calls.
     */
    private long visits;

    /**
     * Next visit count at which cancellation is checked.
     */
    private long nextCancellationCheck = CANCELLATION_INTERVAL;

    /**
     * Sticky state after an exception escapes {@link #next()}.
     */
    private boolean failed;

    /**
     * Current logical head line number.
     */
    private int currentHeadLine;

    /**
     * Current logical head source start.
     */
    private int currentHeadStart;

    /**
     * Current logical head indentation width.
     */
    private int currentHeadIndentWidth;

    /**
     * Current logical head content end.
     */
    private int currentHeadContentEnd;

    /**
     * Number of current copied pieces, including staged pieces.
     */
    private int currentPieceCount;

    /**
     * Current logical length, including staged pieces and joiners.
     */
    private int currentLogicalLength;

    /**
     * Current pending marker or {@link Continuation#NO_MARKER}.
     */
    private int currentPendingMarker;

    /**
     * Physical line containing {@link #currentPendingMarker}.
     */
    private int currentPendingLine;

    /**
     * Content end of {@link #currentPendingLine}.
     */
    private int currentPendingContentEnd;

    /**
     * Last physical line consumed if all current staging commits.
     */
    private int currentLastConsumed;

    /**
     * Number of skipped lines if all current staging commits.
     */
    private int currentSkippedCount;

    /**
     * Skipped-line count through the most recently appended piece.
     */
    private int skippedCountAtLastPiece;

    /**
     * Number of piece markers already inspected for problems.
     */
    private int reportedPieceCount;

    /**
     * Whether one or more physical lines are staged.
     */
    private boolean staging;

    /**
     * First staged physical line used as the rollback cursor.
     */
    private int stageFirstLine;

    /**
     * Piece count before current staging began.
     */
    private int stagePieceCount;

    /**
     * Logical length before current staging began.
     */
    private int stageLogicalLength;

    /**
     * Pending marker before current staging began.
     */
    private int stagePendingMarker;

    /**
     * Pending marker line before current staging began.
     */
    private int stagePendingLine;

    /**
     * Pending marker content end before current staging began.
     */
    private int stagePendingContentEnd;

    /**
     * Last consumed physical line before current staging began.
     */
    private int stageLastConsumed;

    /**
     * Skipped count before current staging began.
     */
    private int stageSkippedCount;

    /**
     * Skipped count through the last piece before current staging began.
     */
    private int stageSkippedCountAtLastPiece;

    /**
     * First staged physical line whose piece did not fit, or {@code -1}.
     */
    private int overflowLine = -1;

    /**
     * Limit kind attached to {@link #overflowLine}.
     */
    @Nullable
    private LineProblemKind overflowKind;

    /**
     * Number of stored pieces immediately before the first overflowing staged piece.
     */
    private int overflowPieceCount;

    /**
     * Logical length immediately before the first overflowing staged piece.
     */
    private int overflowLogicalLength;

    /**
     * Pending marker immediately before the first overflowing staged piece.
     */
    private int overflowPendingMarker;

    /**
     * Pending-marker line immediately before the first overflowing staged piece.
     */
    private int overflowPendingLine;

    /**
     * Pending-marker content end immediately before the first overflowing staged piece.
     */
    private int overflowPendingContentEnd;

    /**
     * Last committed-or-staged physical line immediately before the overflowing piece.
     */
    private int overflowLastConsumed;

    /**
     * Skipped-line count immediately before the first overflowing staged piece.
     */
    private int overflowSkippedCount;

    /**
     * Skipped-line count through the final stored piece before the overflowing piece.
     */
    private int overflowSkippedCountAtLastPiece;

    /**
     * Opens one reader after all references, source state and the strategy joiner were validated.
     *
     * @param unit the source unit
     * @param continuation the immutable strategy
     * @param limits the logical-line limits
     * @param diagnostics the open diagnostics collector
     * @param cancellation the cancellation token
     * @throws IllegalStateException if the strategy returned a null joiner
     */
    private LogicalLineReader(@NotNull final SourceUnit unit,
            @NotNull final Continuation continuation,
            @NotNull final LineLimits limits,
            @NotNull final Diagnostics diagnostics,
            @NotNull final Cancellation cancellation
    ) {
        this.unit = unit;
        this.continuation = continuation;
        this.limits = limits;
        this.diagnostics = diagnostics;
        this.cancellation = cancellation;
        final SourceText text = unit.text();
        this.source = text.asString();
        this.lineMap = text.lines();
        final int lineCount = this.lineMap.lineCount();
        this.physicalCount = this.lineMap.lineStart(lineCount - 1) == this.source.length()
                ? lineCount - 1
                : lineCount;
        final String configuredJoiner = continuation.joiner();
        if (configuredJoiner == null) {
            throw new IllegalStateException("continuation strategy returned a null joiner: " + continuation);
        }
        this.joiner = configuredJoiner;
        this.line = ReaderLine.create(this.source, this.lineMap, this.physicalCount);
        this.state = new State();
    }

    /**
     * Opens a reader that never observes cancellation.
     *
     * @param unit the immutable physical source unit
     * @param continuation the immutable strategy
     * @param limits the logical-line limits
     * @param diagnostics the open single-threaded diagnostics collector
     * @return a new reader positioned before the first physical line
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if source materialization fails or the strategy returns a null joiner
     */
    @Contract(value = "_, _, _, _ -> new")
    @NotNull
    public static LogicalLineReader open(@NotNull final SourceUnit unit,
            @NotNull final Continuation continuation,
            @NotNull final LineLimits limits,
            @NotNull final Diagnostics diagnostics
    ) {
        return open(unit, continuation, limits, diagnostics, Cancellation.NONE);
    }

    /**
     * Opens a reader that polls a cancellation token at bounded physical-line visit intervals.
     *
     * @param unit the immutable physical source unit
     * @param continuation the immutable strategy
     * @param limits the logical-line limits
     * @param diagnostics the open single-threaded diagnostics collector
     * @param cancellation the cancellation token
     * @return a new reader positioned before the first physical line
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if source materialization fails or the strategy returns a null joiner
     */
    @Contract(value = "_, _, _, _, _ -> new")
    @NotNull
    public static LogicalLineReader open(@NotNull final SourceUnit unit,
            @NotNull final Continuation continuation,
            @NotNull final LineLimits limits,
            @NotNull final Diagnostics diagnostics,
            @NotNull final Cancellation cancellation
    ) {
        return new LogicalLineReader(
                Objects.requireNonNull(unit, "unit"),
                Objects.requireNonNull(continuation, "continuation"),
                Objects.requireNonNull(limits, "limits"),
                Objects.requireNonNull(diagnostics, "diagnostics"),
                Objects.requireNonNull(cancellation, "cancellation"));
    }

    /**
     * Reads and returns the next logical line.
     *
     * <p>End of input returns {@code null} on every call. Warnings and limit errors already emitted before a failure
     * remain in the supplied collector.
     *
     * @return the next immutable logical line, or {@code null} at end of input
     * @throws IllegalStateException if the strategy violates its protocol, the diagnostics collector is not open, or an
     *         earlier call failed
     * @throws de.splatgames.aether.nodes.control.CancelledException if the configured token is observed cancelled
     */
    @Nullable
    public LogicalLine next() {
        if (this.failed) {
            throw new IllegalStateException("the logical line reader failed on an earlier call");
        }
        if (this.cursor >= this.physicalCount) {
            return null;
        }
        try {
            final LogicalLine result = this.readLine();
            this.count++;
            return result;
        } catch (final Throwable failure) {
            this.failed = true;
            return rethrowUnchecked(failure);
        }
    }

    /**
     * Returns the number of logical lines successfully returned so far.
     *
     * @return a monotonically increasing result count
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int count() {
        return this.count;
    }

    /**
     * Returns the physical source unit.
     *
     * @return the exact unit supplied at opening
     */
    @Contract(pure = true)
    @NotNull
    public SourceUnit unit() {
        return this.unit;
    }

    /**
     * Returns the continuation strategy.
     *
     * @return the exact strategy supplied at opening
     */
    @Contract(pure = true)
    @NotNull
    public Continuation continuation() {
        return this.continuation;
    }

    /**
     * Returns the logical-line limits.
     *
     * @return the exact limits supplied at opening
     */
    @Contract(pure = true)
    @NotNull
    public LineLimits limits() {
        return this.limits;
    }

    /**
     * Returns a bounded progress summary.
     *
     * @return source identity, logical result count and one-based next physical line
     */
    @NotNull
    @Override
    public String toString() {
        return "LogicalLineReader[" + this.unit.id() + ' ' + this.unit.name() + ", " + this.count
                + (this.count == 1 ? " line read, next physical line " : " lines read, next physical line ")
                + (this.cursor + 1) + ']';
    }

    /**
     * Reads one logical line from the current cursor.
     *
     * @return the immutable result
     */
    @NotNull
    private LogicalLine readLine() {
        this.resetCurrentLine();
        final int head = this.cursor;
        this.visit(head);
        this.line.moveTo(head);
        this.currentHeadLine = head;
        this.currentHeadStart = this.line.start();
        this.currentHeadContentEnd = this.line.contentEnd();
        this.currentLastConsumed = head;

        if (!this.continuation.canStart(this.line)) {
            this.appendHead(this.line.start(), this.line.contentEnd(), Continuation.NO_MARKER);
            this.cursor = head + 1;
            if (this.currentLogicalLength > this.limits.maxLogicalLineLength()) {
                this.reportLimit(LineProblemKind.LOGICAL_LINE_TOO_LONG, head);
            }
            return this.finishLine(head);
        }

        this.currentHeadIndentWidth = this.line.indentWidth();
        final int marker = this.checkedMarkerStart(this.line);
        final int headEnd = marker == Continuation.NO_MARKER ? this.line.contentEnd() : marker;
        this.appendHead(this.line.start(), headEnd, marker);
        this.cursor = head + 1;
        if (this.currentLogicalLength > this.limits.maxLogicalLineLength()) {
            this.reportCommittedMarkerProblems();
            this.reportLimit(LineProblemKind.LOGICAL_LINE_TOO_LONG, head);
            return this.finishLine(head);
        }

        while (true) {
            if (this.cursor == this.physicalCount) {
                final boolean rolledBack = this.staging;
                if (rolledBack) {
                    this.rollbackStaging();
                    this.restorePendingMarker();
                }
                this.reportCommittedMarkerProblems();
                if (!rolledBack && this.currentPendingMarker != Continuation.NO_MARKER) {
                    this.reportDanglingMarker();
                }
                break;
            }

            final int next = this.cursor;
            this.visit(next);
            this.line.moveTo(next);
            final Continuation.Verdict verdict = this.continuation.follow(this.state, this.line);
            if (verdict == null) {
                throw this.protocolViolation(next, "follow returned null");
            }
            switch (verdict) {
                case END -> {
                    if (this.staging) {
                        this.rollbackStaging();
                    }
                    this.restorePendingMarker();
                    this.reportCommittedMarkerProblems();
                    return this.finishLine(head);
                }
                case SKIP -> this.handleSkip(next);
                case JOIN_TENTATIVELY -> this.handleTentativeJoin(next);
                case JOIN -> {
                    if (this.handleJoin(next)) {
                        return this.finishLine(head);
                    }
                }
            }
        }
        return this.finishLine(head);
    }

    /**
     * Resets all reusable primitive state before reading one head.
     */
    private void resetCurrentLine() {
        this.currentPieceCount = 0;
        this.currentLogicalLength = 0;
        this.currentPendingMarker = Continuation.NO_MARKER;
        this.currentPendingLine = -1;
        this.currentPendingContentEnd = -1;
        this.currentSkippedCount = 0;
        this.skippedCountAtLastPiece = 0;
        this.reportedPieceCount = 0;
        this.staging = false;
        this.overflowLine = -1;
        this.overflowKind = null;
        this.overflowPieceCount = 0;
        this.overflowLogicalLength = 0;
        this.overflowPendingMarker = Continuation.NO_MARKER;
        this.overflowPendingLine = -1;
        this.overflowPendingContentEnd = -1;
        this.overflowLastConsumed = -1;
        this.overflowSkippedCount = 0;
        this.overflowSkippedCountAtLastPiece = 0;
    }

    /**
     * Handles a skipped line, staging it when continuation has not yet been proved.
     *
     * @param lineNumber the skipped physical line
     */
    private void handleSkip(final int lineNumber) {
        if (this.staging || this.currentPendingMarker == Continuation.NO_MARKER) {
            this.beginStaging(lineNumber);
        }
        this.currentSkippedCount++;
        this.currentLastConsumed = lineNumber;
        this.cursor = lineNumber + 1;
    }

    /**
     * Handles a tentative contributing line and remembers the first piece that does not fit.
     *
     * @param lineNumber the staged physical line
     */
    private void handleTentativeJoin(final int lineNumber) {
        this.beginStaging(lineNumber);
        if (this.overflowLine < 0) {
            final LineProblemKind overflow = this.tryAppendPiece(lineNumber);
            if (overflow != null) {
                this.rememberOverflow(overflow, lineNumber);
                this.appendPreparedSpeculativePiece();
            }
        } else {
            this.appendSpeculativePiece(lineNumber);
        }
        this.currentLastConsumed = lineNumber;
        this.cursor = lineNumber + 1;
    }

    /**
     * Records the stored state that remains when a later join commits only the staged prefix before an overflow.
     *
     * @param kind the configured bound it exceeded
     * @param lineNumber the first staged line that did not fit
     */
    private void rememberOverflow(@NotNull final LineProblemKind kind, final int lineNumber) {
        this.overflowLine = lineNumber;
        this.overflowKind = kind;
        this.overflowPieceCount = this.currentPieceCount;
        this.overflowLogicalLength = this.currentLogicalLength;
        this.overflowPendingMarker = this.currentPendingMarker;
        this.overflowPendingLine = this.currentPendingLine;
        this.overflowPendingContentEnd = this.currentPendingContentEnd;
        this.overflowLastConsumed = this.currentLastConsumed;
        this.overflowSkippedCount = this.currentSkippedCount;
        this.overflowSkippedCountAtLastPiece = this.skippedCountAtLastPiece;
    }

    /**
     * Handles an immediate join and reports whether reading this logical line must stop.
     *
     * @param lineNumber the candidate physical line
     * @return {@code true} when a limit stopped before a refused line
     */
    private boolean handleJoin(final int lineNumber) {
        if (this.overflowLine >= 0) {
            this.commitPrefixBeforeOverflow();
            this.reportCommittedMarkerProblems();
            this.reportLimit(Objects.requireNonNull(this.overflowKind, "overflowKind"), this.overflowLine);
            this.cursor = this.currentLastConsumed + 1;
            return true;
        }

        final LineProblemKind overflow = this.tryAppendPiece(lineNumber);
        if (overflow != null) {
            if (this.staging) {
                this.commitAllStaging();
            }
            this.reportCommittedMarkerProblems();
            this.reportLimit(overflow, lineNumber);
            this.cursor = lineNumber;
            return true;
        }

        this.currentLastConsumed = lineNumber;
        this.cursor = lineNumber + 1;
        if (this.staging) {
            this.commitAllStaging();
        }
        this.reportCommittedMarkerProblems();
        return false;
    }

    /**
     * Validates callbacks for one piece and appends it only when both limits admit it.
     *
     * @param lineNumber the currently positioned physical line
     * @return the first exceeded limit kind, or {@code null} after appending
     */
    @Nullable
    private LineProblemKind tryAppendPiece(final int lineNumber) {
        this.preparePiece(lineNumber);
        if (this.currentPieceCount + 1 > this.limits.maxPiecesPerLine()) {
            return LineProblemKind.TOO_MANY_PIECES;
        }
        final long length = this.lengthAfterCandidate();
        if (length > this.limits.maxLogicalLineLength()) {
            return LineProblemKind.LOGICAL_LINE_TOO_LONG;
        }
        this.appendPreparedPiece(lineNumber, (int) length);
        return null;
    }

    /**
     * Validates a later staged piece after the first staged overflow and records its hypothetical state.
     *
     * @param lineNumber the currently positioned physical line
     */
    private void appendSpeculativePiece(final int lineNumber) {
        this.preparePiece(lineNumber);
        this.appendPreparedSpeculativePiece();
    }

    /**
     * Updates callback state as if the currently prepared piece were committed without retaining its source range.
     */
    private void appendPreparedSpeculativePiece() {
        this.currentPieceCount++;
        this.currentLogicalLength = saturatedStateLength(this.lengthAfterCandidate());
        this.skippedCountAtLastPiece = this.currentSkippedCount;
        this.setPending(this.candidateMarker, this.line.number(), this.candidateContentEnd);
    }

    /**
     * Calls and validates the piece callbacks for the currently positioned physical line.
     *
     * @param lineNumber the currently positioned physical line
     */
    private void preparePiece(final int lineNumber) {
        this.candidateMarker = this.checkedMarkerStart(this.line);
        this.candidateStart = this.continuation.pieceStart(this.state, this.line);
        this.candidateEnd = this.continuation.pieceEnd(this.state, this.line);
        this.candidateContentEnd = this.line.contentEnd();
        if (this.candidateStart < this.line.start()
                || this.candidateEnd < this.candidateStart
                || this.candidateEnd > this.candidateContentEnd
                || (this.candidateMarker != Continuation.NO_MARKER && this.candidateEnd > this.candidateMarker)) {
            throw this.protocolViolation(
                    lineNumber,
                    "piece range " + this.candidateStart + ".." + this.candidateEnd + " is outside "
                            + this.line.start() + ".." + this.candidateContentEnd + " or crosses marker "
                            + this.candidateMarker);
        }
    }

    /**
     * Returns the logical length after adding the currently prepared piece and one joiner.
     *
     * @return the exact length as a {@code long}
     */
    private long lengthAfterCandidate() {
        return (long) this.currentLogicalLength + this.joiner.length() + this.candidateEnd - this.candidateStart;
    }

    /**
     * Stores the currently prepared piece after the configured limits accepted it.
     *
     * @param lineNumber the physical line contributing the piece
     * @param length the accepted logical length
     */
    private void appendPreparedPiece(final int lineNumber, final int length) {
        this.ensurePieceCapacity(this.currentPieceCount + 1);
        final int anchor = this.currentPendingMarker != Continuation.NO_MARKER
                ? this.currentPendingMarker
                : this.pieceEnds[this.currentPieceCount - 1];
        this.pieceJoinAnchors[this.currentPieceCount] = anchor;
        this.storePiece(
                this.currentPieceCount,
                this.candidateStart,
                this.candidateEnd,
                lineNumber,
                this.candidateMarker,
                this.candidateContentEnd);
        this.currentPieceCount++;
        this.currentLogicalLength = length;
        this.skippedCountAtLastPiece = this.currentSkippedCount;
        this.setPending(this.candidateMarker, lineNumber, this.candidateContentEnd);
    }

    /**
     * Narrows an uncommittable hypothetical length to the range exposed by {@link ContinuationState}.
     *
     * @param length the non-negative hypothetical length
     * @return the exact length when representable, otherwise {@link Integer#MAX_VALUE}
     */
    private static int saturatedStateLength(final long length) {
        return length > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) length;
    }

    /**
     * Stores the head piece without a preceding joiner.
     *
     * @param start the copied start
     * @param end the copied end
     * @param marker the marker or sentinel
     */
    private void appendHead(final int start, final int end, final int marker) {
        this.ensurePieceCapacity(1);
        this.storePiece(0, start, end, this.currentHeadLine, marker, this.currentHeadContentEnd);
        this.currentPieceCount = 1;
        this.currentLogicalLength = end - start;
        this.skippedCountAtLastPiece = this.currentSkippedCount;
        this.setPending(marker, this.currentHeadLine, this.currentHeadContentEnd);
    }

    /**
     * Writes one copied piece into aligned reusable arrays.
     *
     * @param index the piece index
     * @param start the copied source start
     * @param end the copied source end
     * @param lineNumber the physical line number
     * @param marker the marker or sentinel
     * @param contentEnd the physical content end
     */
    private void storePiece(final int index,
            final int start,
            final int end,
            final int lineNumber,
            final int marker,
            final int contentEnd
    ) {
        this.pieceStarts[index] = start;
        this.pieceEnds[index] = end;
        this.pieceLines[index] = lineNumber;
        this.pieceMarkers[index] = marker;
        this.pieceContentEnds[index] = contentEnd;
    }

    /**
     * Updates the pending-marker view from a contributing piece.
     *
     * @param marker the marker or sentinel
     * @param lineNumber the physical line number
     * @param contentEnd the physical content end
     */
    private void setPending(final int marker, final int lineNumber, final int contentEnd) {
        this.currentPendingMarker = marker;
        this.currentPendingLine = marker == Continuation.NO_MARKER ? -1 : lineNumber;
        this.currentPendingContentEnd = marker == Continuation.NO_MARKER ? -1 : contentEnd;
    }

    /**
     * Records the rollback state at the first staged physical line.
     *
     * @param firstLine the first staged line
     */
    private void beginStaging(final int firstLine) {
        if (this.staging) {
            return;
        }
        this.staging = true;
        this.stageFirstLine = firstLine;
        this.stagePieceCount = this.currentPieceCount;
        this.stageLogicalLength = this.currentLogicalLength;
        this.stagePendingMarker = this.currentPendingMarker;
        this.stagePendingLine = this.currentPendingLine;
        this.stagePendingContentEnd = this.currentPendingContentEnd;
        this.stageLastConsumed = this.currentLastConsumed;
        this.stageSkippedCount = this.currentSkippedCount;
        this.stageSkippedCountAtLastPiece = this.skippedCountAtLastPiece;
    }

    /**
     * Restores state and cursor to the first staged line.
     */
    private void rollbackStaging() {
        this.currentPieceCount = this.stagePieceCount;
        this.currentLogicalLength = this.stageLogicalLength;
        this.currentPendingMarker = this.stagePendingMarker;
        this.currentPendingLine = this.stagePendingLine;
        this.currentPendingContentEnd = this.stagePendingContentEnd;
        this.currentLastConsumed = this.stageLastConsumed;
        this.currentSkippedCount = this.stageSkippedCount;
        this.skippedCountAtLastPiece = this.stageSkippedCountAtLastPiece;
        this.cursor = this.stageFirstLine;
        this.staging = false;
        this.overflowLine = -1;
        this.overflowKind = null;
    }

    /**
     * Commits every currently staged line without changing already accumulated state.
     */
    private void commitAllStaging() {
        this.staging = false;
        this.overflowLine = -1;
        this.overflowKind = null;
    }

    /**
     * Commits staged content through the final fitting piece and restores later staged lines to the reader cursor.
     */
    private void commitPrefixBeforeOverflow() {
        this.currentPieceCount = this.overflowPieceCount;
        this.currentLogicalLength = this.overflowLogicalLength;
        this.currentPendingMarker = this.overflowPendingMarker;
        this.currentPendingLine = this.overflowPendingLine;
        this.currentPendingContentEnd = this.overflowPendingContentEnd;
        this.currentLastConsumed = this.overflowLastConsumed;
        this.currentSkippedCount = this.overflowSkippedCount;
        this.skippedCountAtLastPiece = this.overflowSkippedCountAtLastPiece;
        this.staging = false;
    }

    /**
     * Restores a pending marker as source text after continuation ends before the next physical line.
     */
    private void restorePendingMarker() {
        if (this.currentPendingMarker == Continuation.NO_MARKER) {
            return;
        }
        final int piece = this.currentPieceCount - 1;
        final int extension = this.currentPendingContentEnd - this.pieceEnds[piece];
        final long restoredLength = (long) this.currentLogicalLength + extension;
        if (restoredLength > this.limits.maxLogicalLineLength()) {
            this.reportCommittedMarkerProblems();
            this.reportLimit(LineProblemKind.LOGICAL_LINE_TOO_LONG, this.currentPendingLine);
            return;
        }
        this.pieceEnds[piece] = this.currentPendingContentEnd;
        this.currentLogicalLength = (int) restoredLength;
        this.pieceMarkers[piece] = Continuation.NO_MARKER;
        this.setPending(Continuation.NO_MARKER, -1, -1);
    }

    /**
     * Reports marker problems for every newly committed piece in physical line order.
     */
    private void reportCommittedMarkerProblems() {
        for (int piece = this.reportedPieceCount; piece < this.currentPieceCount; piece++) {
            final int marker = this.pieceMarkers[piece];
            if (marker != Continuation.NO_MARKER) {
                this.reportMarkerProblem(this.pieceLines[piece], marker);
            }
        }
        this.reportedPieceCount = this.currentPieceCount;
    }

    /**
     * Validates and reports the optional problem for one committed marker.
     *
     * @param lineNumber the marker's physical line
     * @param marker the validated marker offset
     */
    private void reportMarkerProblem(final int lineNumber, final int marker) {
        this.line.moveTo(lineNumber);
        final LineProblemKind problem = this.continuation.markerProblem(this.line);
        if (problem == null) {
            return;
        }
        if (problem != LineProblemKind.WHITESPACE_AFTER_MARKER) {
            throw this.protocolViolation(lineNumber, "markerProblem returned unsupported kind " + problem.name());
        }

        int whitespaceStart = this.line.contentEnd();
        while (whitespaceStart > marker + 1) {
            final char current = this.source.charAt(whitespaceStart - 1);
            if (current != ' ' && current != '\t') {
                break;
            }
            whitespaceStart--;
        }
        final Span span = this.unit.span(whitespaceStart, this.line.contentEnd());
        final Message message = KitLinesCodes.WHITESPACE_AFTER_MARKER.template().bind();
        final DiagnosticBuilder builder = this.diagnostics.build(
                KitLinesCodes.WHITESPACE_AFTER_MARKER, span, message);
        if (whitespaceStart < this.line.contentEnd()) {
            consumeProof(builder.suggest(Suggestion.of(
                    Message.text("remove the whitespace"),
                    Applicability.MACHINE_APPLICABLE,
                    List.of(TextEdit.delete(span)))).emit());
        } else {
            consumeProof(builder.emit());
        }
    }

    /**
     * Reports a dangling marker at its complete removed marker extent.
     */
    private void reportDanglingMarker() {
        this.diagnostics.report(
                KitLinesCodes.DANGLING_CONTINUATION,
                this.unit.span(this.currentPendingMarker, this.currentPendingContentEnd));
    }

    /**
     * Emits one configured limit error on the refused physical line's content.
     *
     * @param kind the text-length or piece-count problem
     * @param lineNumber the physical line whose piece did not fit
     * @throws IllegalArgumentException if {@code kind} is not a limit problem
     */
    private void reportLimit(@NotNull final LineProblemKind kind, final int lineNumber) {
        this.line.moveTo(lineNumber);
        final int limit;
        if (kind == LineProblemKind.LOGICAL_LINE_TOO_LONG) {
            limit = this.limits.maxLogicalLineLength();
        } else if (kind == LineProblemKind.TOO_MANY_PIECES) {
            limit = this.limits.maxPiecesPerLine();
        } else {
            throw new IllegalArgumentException("not a line limit problem: " + kind.name());
        }
        this.diagnostics.error(
                kind.code(),
                this.unit.span(this.line.start(), this.line.contentEnd()),
                Arg.number("limit", limit));
    }

    /**
     * Calls and validates the strategy marker callback for the positioned line.
     *
     * @param positioned the currently positioned physical line
     * @return the marker or {@link Continuation#NO_MARKER}
     */
    private int checkedMarkerStart(@NotNull final PhysicalLine positioned) {
        final int marker = this.continuation.markerStart(positioned);
        if (marker != Continuation.NO_MARKER
                && (marker < positioned.start() || marker >= positioned.contentEnd())) {
            throw this.protocolViolation(
                    positioned.number(),
                    "markerStart returned " + marker + " outside " + positioned.start() + ".."
                            + positioned.contentEnd());
        }
        return marker;
    }

    /**
     * Increments the physical-line visit count and polls cancellation at fixed thresholds.
     *
     * @param lineNumber the visited line, used only to keep call sites explicit
     */
    private void visit(final int lineNumber) {
        assert lineNumber >= 0 && lineNumber < this.physicalCount;
        this.visits++;
        if (this.visits >= this.nextCancellationCheck) {
            this.nextCancellationCheck += CANCELLATION_INTERVAL;
            this.cancellation.checkCancelled();
        }
    }

    /**
     * Constructs the immutable result and its canonical alternating offset map.
     *
     * @param head the first physical line
     * @return the completed logical line
     */
    @NotNull
    private LogicalLine finishLine(final int head) {
        final OffsetMap.Builder builder = OffsetMap.builder();
        appendCopy(builder, this.pieceStarts[0], this.pieceEnds[0]);
        for (int piece = 1; piece < this.currentPieceCount; piece++) {
            appendInsert(builder, this.pieceJoinAnchors[piece], this.joiner.length());
            appendCopy(builder, this.pieceStarts[piece], this.pieceEnds[piece]);
        }
        final OffsetMap offsets = builder.build();
        final int consumedEnd = this.lineMap.lineEnd(this.currentLastConsumed);
        return new LogicalLine(
                this.unit,
                this.source,
                this.count,
                head,
                this.currentLastConsumed,
                this.currentSkippedCount,
                consumedEnd,
                offsets,
                this.joiner);
    }

    /**
     * Rethrows a strategy failure while preserving its exact identity and type.
     *
     * @param <E> the inferred unchecked exception type
     * @param failure the escaped failure
     * @return never returns
     * @throws E always
     */
    @SuppressWarnings("unchecked")
    @NotNull
    private static <E extends Throwable> LogicalLine rethrowUnchecked(@NotNull final Throwable failure) throws E {
        throw (E) failure;
    }

    /**
     * Consumes the optional proof returned when warning policy promotes a warning to an error.
     *
     * @param proof the promoted-error proof, or {@code null} for an effective warning
     */
    private static void consumeProof(@Nullable final ErrorReported proof) {
        // Emission is the operation; callers do not need the optional severity proof.
    }

    /**
     * Uses and verifies the fluent copy result while keeping the build loop iterative.
     *
     * @param builder the offset-map builder
     * @param start the copied source start
     * @param end the copied source end
     */
    private static void appendCopy(@NotNull final OffsetMap.Builder builder, final int start, final int end) {
        if (builder.copy(start, end - start) != builder) {
            throw new AssertionError("offset map builder copy must return itself");
        }
    }

    /**
     * Uses and verifies the fluent insert result while keeping the build loop iterative.
     *
     * @param builder the offset-map builder
     * @param anchor the insertion anchor
     * @param length the inserted length
     */
    private static void appendInsert(@NotNull final OffsetMap.Builder builder, final int anchor, final int length) {
        if (builder.insert(anchor, length) != builder) {
            throw new AssertionError("offset map builder insert must return itself");
        }
    }

    /**
     * Grows all aligned reusable piece arrays geometrically.
     *
     * @param capacity the required piece count
     */
    private void ensurePieceCapacity(final int capacity) {
        if (capacity <= this.pieceStarts.length) {
            return;
        }
        final int grown = Math.max(capacity, this.pieceStarts.length * 2);
        this.pieceStarts = Arrays.copyOf(this.pieceStarts, grown);
        this.pieceEnds = Arrays.copyOf(this.pieceEnds, grown);
        this.pieceLines = Arrays.copyOf(this.pieceLines, grown);
        this.pieceMarkers = Arrays.copyOf(this.pieceMarkers, grown);
        this.pieceContentEnds = Arrays.copyOf(this.pieceContentEnds, grown);
        this.pieceJoinAnchors = Arrays.copyOf(this.pieceJoinAnchors, grown);
    }

    /**
     * Creates a strategy protocol exception with stable source and strategy context.
     *
     * @param lineNumber the zero-based physical line
     * @param detail the violated rule
     * @return the exception ready to throw
     */
    @NotNull
    private IllegalStateException protocolViolation(final int lineNumber, @NotNull final String detail) {
        return new IllegalStateException(
                "continuation protocol violation in " + this.unit.name() + " at physical line " + (lineNumber + 1)
                        + " for " + this.continuation + ": " + detail);
    }

    /**
     * Presents current primitive assembly fields through the public callback interface.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class State implements ContinuationState {

        /**
         * Creates the single flyweight state view owned by the reader.
         */
        private State() {
        }

        /**
         * Returns the current physical head number.
         *
         * @return the current zero-based head
         */
        @Override
        public int headLine() {
            return LogicalLineReader.this.currentHeadLine;
        }

        /**
         * Returns the current physical head start.
         *
         * @return the current source offset
         */
        @Override
        public int headStart() {
            return LogicalLineReader.this.currentHeadStart;
        }

        /**
         * Returns the current head indentation width.
         *
         * @return spaces and tabs in UTF-16 units
         */
        @Override
        public int headIndentWidth() {
            return LogicalLineReader.this.currentHeadIndentWidth;
        }

        /**
         * Returns the current head content end.
         *
         * @return the boundary before its terminator
         */
        @Override
        public int headContentEnd() {
            return LogicalLineReader.this.currentHeadContentEnd;
        }

        /**
         * Returns the current piece count including staged pieces.
         *
         * @return at least one while callbacks run
         */
        @Override
        public int pieceCount() {
            return LogicalLineReader.this.currentPieceCount;
        }

        /**
         * Reports whether the latest contributing line has a marker.
         *
         * @return whether a marker is pending
         */
        @Override
        public boolean pendingMarker() {
            return LogicalLineReader.this.currentPendingMarker != Continuation.NO_MARKER;
        }

        /**
         * Returns the latest marker or sentinel.
         *
         * @return the current marker state
         */
        @Override
        public int pendingMarkerStart() {
            return LogicalLineReader.this.currentPendingMarker;
        }

        /**
         * Returns the current logical length including staging.
         *
         * @return the UTF-16 unit count
         */
        @Override
        public int logicalLength() {
            return LogicalLineReader.this.currentLogicalLength;
        }

        /**
         * Reports whether physical lines are staged.
         *
         * @return the current tentative state
         */
        @Override
        public boolean isTentative() {
            return LogicalLineReader.this.staging;
        }
    }
}
