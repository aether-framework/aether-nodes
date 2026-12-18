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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.lines.shape.CommentSyntax;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies tentative-limit handling, marker restoration and continuation protocol failures.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LogicalLineReaderProtocolTest {

    @Test
    @DisplayName("staged overflow commits only fitting tentative pieces when a later line joins")
    void commitsStagedPrefixAtOverflow() {
        final IndentationContinuation continuation = IndentationContinuation.builder()
                .blankLines(IndentationContinuation.BlankLines.CONTINUE_IF_FOLLOWED)
                .build();
        final ReadResult threePieces = read("k\n\n\n  x", continuation, new LineLimits(100, 3));
        final ReadResult twoPieces = read("k\n\n\n  x", continuation, new LineLimits(100, 2));

        assertAll(
                () -> assertThat(texts(threePieces.lines())).containsExactly("k\n\n", "  x"),
                () -> assertThat(codes(threePieces.diagnostics())).containsExactly("AN1003"),
                () -> assertThat(primaryStart(threePieces.diagnostics())).isEqualTo(4),
                () -> assertThat(texts(twoPieces.lines())).containsExactly("k\n", "", "  x"),
                () -> assertThat(codes(twoPieces.diagnostics())).containsExactly("AN1003"),
                () -> assertThat(primaryStart(twoPieces.diagnostics())).isEqualTo(3));
    }

    @Test
    @DisplayName("staged overflow rolls back silently when no later line joins")
    void rollsBackUncommittedOverflow() {
        final IndentationContinuation continuation = IndentationContinuation.builder()
                .blankLines(IndentationContinuation.BlankLines.CONTINUE_IF_FOLLOWED)
                .build();
        final ReadResult result = read("k\n\n\nx", continuation, new LineLimits(100, 2));

        assertAll(
                () -> assertThat(texts(result.lines())).containsExactly("k", "", "", "x"),
                () -> assertThat(result.diagnostics().all()).isEmpty());
    }

    @Test
    @DisplayName("staged overflow commits skipped lines before the refused physical line")
    void commitsStagedSkipsBeforeOverflow() {
        final IndentationContinuation continuation = IndentationContinuation.builder()
                .blankLines(IndentationContinuation.BlankLines.CONTINUE_IF_FOLLOWED)
                .commentLines(CommentSyntax.lineComments("#"), IndentationContinuation.CommentLines.SKIP)
                .build();
        final ReadResult result = read("k = a\n\n# c\n\n  b", continuation, new LineLimits(100, 2));

        assertAll(
                () -> assertThat(texts(result.lines())).containsExactly("k = a\n", "", "  b"),
                () -> assertThat(result.lines().getFirst().skippedLineCount()).isOne(),
                () -> assertThat(result.lines().getFirst().lastPhysicalLine()).isEqualTo(2),
                () -> assertThat(codes(result.diagnostics())).containsExactly("AN1003"),
                () -> assertThat(primaryStart(result.diagnostics())).isEqualTo(11));
    }

    @Test
    @DisplayName("a marker is restored after END and after tentative end-of-input rollback")
    void restoresMarkerWhenContinuationDoesNotCommit() {
        final ReadResult ended = read(
                "a+\nb", new PlusContinuation(Continuation.Verdict.END), LineLimits.defaults());
        final ReadResult tentative = read(
                "a+\nb", new PlusContinuation(Continuation.Verdict.JOIN_TENTATIVELY), LineLimits.defaults());

        assertAll(
                () -> assertThat(texts(ended.lines())).containsExactly("a+", "b"),
                () -> assertThat(ended.diagnostics().all()).isEmpty(),
                () -> assertThat(texts(tentative.lines())).containsExactly("a+", "b"),
                () -> assertThat(tentative.diagnostics().all()).isEmpty());
    }

    @Test
    @DisplayName("marker restoration over the logical length limit keeps the marker removed and reports the head")
    void reportsMarkerRestorationOverLimit() {
        final ReadResult result = read(
                "a+\nb", new PlusContinuation(Continuation.Verdict.END), new LineLimits(1, 65_536));

        assertAll(
                () -> assertThat(texts(result.lines())).containsExactly("a", "b"),
                () -> assertThat(codes(result.diagnostics())).containsExactly("AN1002"),
                () -> assertThat(result.diagnostics().all().getFirst().labels().getFirst().span())
                        .isEqualTo(result.unit().span(0, 2)));
    }

    @Test
    @DisplayName("staged overflow keeps the state that later follow calls would see without limits")
    void keepsSpeculativeStateAfterTentativeOverflow() {
        final Continuation continuation = new StateAwarePlusContinuation();
        final ReadResult unlimited = read("a+\nt+\ntx\nz", continuation, LineLimits.defaults());
        final ReadResult limited = read("a+\nt+\ntx\nz", continuation, new LineLimits(100, 2));

        assertAll(
                () -> assertThat(texts(unlimited.lines())).containsExactly("a+", "t+", "tx", "z"),
                () -> assertThat(unlimited.diagnostics().all()).isEmpty(),
                () -> assertThat(texts(limited.lines())).containsExactly("a+", "t+", "tx", "z"),
                () -> assertThat(limited.diagnostics().all()).isEmpty());
    }

    @Test
    @DisplayName("an overflow commit preserves skips consumed before tentative staging")
    void preservesCommittedSkipsBeforeTentativeOverflow() {
        final ReadResult result = read(
                "a+\n#c\nt1\nz", new SkippingPlusContinuation(), new LineLimits(100, 1));

        assertAll(
                () -> assertThat(result.lines().getFirst().text()).isEqualTo("a"),
                () -> assertThat(result.lines().getFirst().skippedLineCount()).isOne(),
                () -> assertThat(result.lines().getFirst().lastPhysicalLine()).isOne());
    }

    @Test
    @DisplayName("a restored marker does not report a marker problem")
    void doesNotReportProblemForRestoredMarker() {
        final ReadResult result = read(
                "a+\ne", new PlusContinuation(
                        Continuation.Verdict.END, LineProblemKind.WHITESPACE_AFTER_MARKER), LineLimits.defaults());

        assertAll(
                () -> assertThat(texts(result.lines())).containsExactly("a+", "e"),
                () -> assertThat(result.diagnostics().all()).isEmpty());
    }

    @Test
    @DisplayName("piece ranges outside the physical line or crossing a marker fail the reader")
    void rejectsInvalidPieceRanges() {
        assertProtocolFailure(
                new BrokenContinuation(
                        MarkerMode.NONE, RangeMode.START_BEFORE, Continuation.Verdict.JOIN, null),
                "piece range");
        assertProtocolFailure(
                new BrokenContinuation(
                        MarkerMode.NONE, RangeMode.END_AFTER, Continuation.Verdict.JOIN, null),
                "piece range");
        assertProtocolFailure(
                new BrokenContinuation(
                        MarkerMode.NONE, RangeMode.REVERSED, Continuation.Verdict.JOIN, null),
                "piece range");
        assertProtocolFailure(
                new BrokenContinuation(
                        MarkerMode.AT_START,
                        RangeMode.END_AFTER_MARKER,
                        Continuation.Verdict.JOIN,
                        null),
                "crosses marker");
    }

    @Test
    @DisplayName("invalid marker offsets and null follow verdicts fail the reader")
    void rejectsInvalidMarkersAndVerdicts() {
        assertHeadProtocolFailure(
                new BrokenContinuation(
                        MarkerMode.AT_END, RangeMode.NORMAL, Continuation.Verdict.END, null),
                "markerStart returned");
        assertHeadProtocolFailure(
                new BrokenContinuation(
                        MarkerMode.BEFORE_START,
                        RangeMode.NORMAL,
                        Continuation.Verdict.END,
                        null),
                "markerStart returned");
        assertProtocolFailure(
                new BrokenContinuation(MarkerMode.NONE, RangeMode.NORMAL, null, null), "follow returned null");
    }

    @Test
    @DisplayName("unsupported marker problems fail the reader")
    void rejectsUnsupportedMarkerProblem() {
        final BrokenContinuation continuation = new BrokenContinuation(
                MarkerMode.AT_START,
                RangeMode.NORMAL,
                Continuation.Verdict.END,
                LineProblemKind.TOO_MANY_PIECES);
        final LogicalLineReader reader = open("a", continuation, Diagnostics.create());

        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(reader::next)
                        .withMessageContaining("app.conf")
                        .withMessageContaining("physical line 1")
                        .withMessageContaining("BrokenContinuation")
                        .withMessageContaining("unsupported kind TOO_MANY_PIECES"),
                () -> assertStickyFailure(reader));
    }

    @Test
    @DisplayName("a null strategy joiner is rejected while opening")
    void rejectsNullJoiner() {
        final Continuation continuation = new NullJoinerContinuation();
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("app.conf", "a"));

        assertThatIllegalStateException()
                .isThrownBy(() -> LogicalLineReader.open(
                        unit, continuation, LineLimits.defaults(), Diagnostics.create()))
                .withMessageContaining("null joiner")
                .withMessageContaining("NullJoinerContinuation");
    }

    @Test
    @DisplayName("a strategy Error propagates by identity and leaves the reader failed")
    void propagatesStrategyErrorAndFailsReader() {
        final AssertionError failure = new AssertionError("strategy failed");
        final ThrowingContinuation continuation = new ThrowingContinuation(failure);
        final LogicalLineReader reader = open("a\nb", continuation, Diagnostics.create());

        assertAll(
                () -> assertThatThrownBy(reader::next).isSameAs(failure),
                () -> assertStickyFailure(reader));
    }

    /**
     * Opens a default-limited reader for one test source.
     */
    @NotNull
    private static LogicalLineReader open(@NotNull final String text,
            @NotNull final Continuation continuation,
            @NotNull final Diagnostics diagnostics
    ) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("app.conf", text));
        return LogicalLineReader.open(unit, continuation, LineLimits.defaults(), diagnostics);
    }

    /**
     * Asserts a following-line protocol failure and its sticky reader state.
     */
    private static void assertProtocolFailure(@NotNull final Continuation continuation,
            @NotNull final String detail
    ) {
        final LogicalLineReader reader = open("a\nb", continuation, Diagnostics.create());
        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(reader::next)
                        .withMessageContaining("app.conf")
                        .withMessageContaining("physical line 2")
                        .withMessageContaining("BrokenContinuation")
                        .withMessageContaining(detail),
                () -> assertStickyFailure(reader));
    }

    /**
     * Asserts a head-line protocol failure and its sticky reader state.
     */
    private static void assertHeadProtocolFailure(@NotNull final Continuation continuation,
            @NotNull final String detail
    ) {
        final LogicalLineReader reader = open("a", continuation, Diagnostics.create());
        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(reader::next)
                        .withMessageContaining("app.conf")
                        .withMessageContaining("physical line 1")
                        .withMessageContaining("BrokenContinuation")
                        .withMessageContaining(detail),
                () -> assertStickyFailure(reader));
    }

    /**
     * Asserts the fixed failure message after an earlier escaped exception.
     */
    private static void assertStickyFailure(@NotNull final LogicalLineReader reader) {
        assertThatIllegalStateException()
                .isThrownBy(reader::next)
                .withMessage("the logical line reader failed on an earlier call");
    }

    /**
     * Reads every logical line and finishes diagnostics.
     */
    @NotNull
    private static ReadResult read(@NotNull final String text,
            @NotNull final Continuation continuation,
            @NotNull final LineLimits limits
    ) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("app.conf", text));
        final Diagnostics diagnostics = Diagnostics.create();
        final LogicalLineReader reader = LogicalLineReader.open(unit, continuation, limits, diagnostics);
        final List<LogicalLine> lines = new ArrayList<>();
        while (true) {
            final LogicalLine line = reader.next();
            if (line == null) {
                break;
            }
            lines.add(line);
        }
        return new ReadResult(unit, List.copyOf(lines), diagnostics.finish());
    }

    /**
     * Extracts logical texts in source order.
     */
    @NotNull
    private static List<String> texts(@NotNull final List<LogicalLine> lines) {
        return lines.stream().map(LogicalLine::text).toList();
    }

    /**
     * Extracts diagnostic code identifiers in emission order.
     */
    @NotNull
    private static List<String> codes(@NotNull final DiagnosticList diagnostics) {
        return diagnostics.all().stream()
                .map(Diagnostic::code)
                .map(code -> Objects.requireNonNull(code, "coded diagnostic").id())
                .toList();
    }

    /**
     * Returns the first diagnostic primary-label start.
     */
    private static int primaryStart(@NotNull final DiagnosticList diagnostics) {
        return diagnostics.all().getFirst().labels().getFirst().span().start();
    }

    /**
     * Holds one completed read.
     *
     * @param unit the source unit
     * @param lines the logical lines
     * @param diagnostics the finished diagnostics
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ReadResult(@NotNull SourceUnit unit,
            @NotNull List<LogicalLine> lines,
            @NotNull DiagnosticList diagnostics
    ) {
    }

    /**
     * Selects marker-offset behavior for the deterministic protocol fixture.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum MarkerMode {
        /**
         * Reports no marker.
         */
        NONE,
        /**
         * Reports the physical start.
         */
        AT_START,
        /**
         * Reports the forbidden content end.
         */
        AT_END,
        /**
         * Reports a value below the sentinel.
         */
        BEFORE_START
    }

    /**
     * Selects piece-range behavior for the deterministic protocol fixture.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum RangeMode {
        /**
         * Uses the complete content range.
         */
        NORMAL,
        /**
         * Places the start before the physical start.
         */
        START_BEFORE,
        /**
         * Places the end after the content end.
         */
        END_AFTER,
        /**
         * Places the end before the start.
         */
        REVERSED,
        /**
         * Crosses a marker at the physical start.
         */
        END_AFTER_MARKER
    }

    /**
     * Returns configurable invalid callback values with a stable string form.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class BrokenContinuation implements Continuation {

        /**
         * Marker callback behavior.
         */
        @NotNull
        private final MarkerMode markerMode;

        /**
         * Piece callback behavior.
         */
        @NotNull
        private final RangeMode rangeMode;

        /**
         * Follow result, including deliberate {@code null}.
         */
        @Nullable
        private final Verdict verdict;

        /**
         * Marker problem, including no problem.
         */
        @Nullable
        private final LineProblemKind problem;

        /**
         * Creates one fixture configuration.
         *
         * @param markerMode the marker behavior
         * @param rangeMode the range behavior
         * @param verdict the follow result, possibly {@code null}
         * @param problem the marker problem, possibly {@code null}
         */
        private BrokenContinuation(@NotNull final MarkerMode markerMode,
                @NotNull final RangeMode rangeMode,
                @Nullable final Verdict verdict,
                @Nullable final LineProblemKind problem
        ) {
            this.markerMode = Objects.requireNonNull(markerMode, "markerMode");
            this.rangeMode = Objects.requireNonNull(rangeMode, "rangeMode");
            this.verdict = verdict;
            this.problem = problem;
        }

        /**
         * Returns the configured marker value.
         *
         * @param line the physical line
         * @return a valid or deliberately invalid marker
         */
        @Override
        public int markerStart(@NotNull final PhysicalLine line) {
            return switch (this.markerMode) {
                case NONE -> NO_MARKER;
                case AT_START -> line.start();
                case AT_END -> line.contentEnd();
                case BEFORE_START -> -2;
            };
        }

        /**
         * Returns the configured marker problem.
         *
         * @param line the marked line
         * @return the configured problem or {@code null}
         */
        @Nullable
        @Override
        public LineProblemKind markerProblem(@NotNull final PhysicalLine line) {
            Objects.requireNonNull(line, "line");
            return this.problem;
        }

        /**
         * Returns the configured verdict, including deliberate {@code null}.
         *
         * @param state the logical state
         * @param next the next physical line
         * @return the configured verdict
         */
        @NotNull
        @Override
        @SuppressWarnings("NullAway")
        public Verdict follow(@NotNull final ContinuationState state, @NotNull final PhysicalLine next) {
            Objects.requireNonNull(state, "state");
            Objects.requireNonNull(next, "next");
            return this.verdict;
        }

        /**
         * Returns the configured piece start.
         *
         * @param state the logical state
         * @param next the next physical line
         * @return a valid or deliberately invalid start
         */
        @Override
        public int pieceStart(@NotNull final ContinuationState state, @NotNull final PhysicalLine next) {
            Objects.requireNonNull(state, "state");
            return switch (this.rangeMode) {
                case START_BEFORE -> next.start() - 1;
                case REVERSED -> next.contentEnd();
                default -> next.start();
            };
        }

        /**
         * Returns the configured piece end.
         *
         * @param state the logical state
         * @param next the next physical line
         * @return a valid or deliberately invalid end
         */
        @Override
        public int pieceEnd(@NotNull final ContinuationState state, @NotNull final PhysicalLine next) {
            Objects.requireNonNull(state, "state");
            return switch (this.rangeMode) {
                case END_AFTER -> next.contentEnd() + 1;
                case REVERSED -> next.start();
                case END_AFTER_MARKER -> next.contentEnd();
                default -> next.contentEnd();
            };
        }

        /**
         * Returns the empty joiner.
         *
         * @return the empty string
         */
        @NotNull
        @Override
        public String joiner() {
            return "";
        }

        /**
         * Returns a stable fixture name.
         *
         * @return the fixture name
         */
        @NotNull
        @Override
        public String toString() {
            return "BrokenContinuation";
        }
    }

    /**
     * Stages lines beginning with {@code t} and uses the pending marker to decide whether to end.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class StateAwarePlusContinuation implements Continuation {

        /**
         * Creates the stateless state-observing fixture.
         */
        private StateAwarePlusContinuation() {
        }

        /**
         * Recognizes one trailing plus as a marker.
         *
         * @param line the physical line
         * @return the plus offset or {@link #NO_MARKER}
         */
        @Override
        public int markerStart(@NotNull final PhysicalLine line) {
            final int end = line.contentEnd();
            return end > line.start() && line.text().charAt(end - 1) == '+' ? end - 1 : NO_MARKER;
        }

        /**
         * Stages {@code t}-prefixed lines only while a marker is pending.
         *
         * @param state the current logical state
         * @param next the candidate physical line
         * @return the verdict derived from the current state
         */
        @NotNull
        @Override
        public Verdict follow(@NotNull final ContinuationState state, @NotNull final PhysicalLine next) {
            Objects.requireNonNull(state, "state");
            Objects.requireNonNull(next, "next");
            if (!state.pendingMarker()) {
                return Verdict.END;
            }
            return next.start() < next.contentEnd() && next.text().charAt(next.start()) == 't'
                    ? Verdict.JOIN_TENTATIVELY
                    : Verdict.JOIN;
        }

        /**
         * Returns the empty joiner.
         *
         * @return the empty string
         */
        @NotNull
        @Override
        public String joiner() {
            return "";
        }
    }

    /**
     * Stages {@code t}-prefixed lines and immediately consumes hash-prefixed skips.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SkippingPlusContinuation implements Continuation {

        /**
         * Creates the stateless skip-preserving fixture.
         */
        private SkippingPlusContinuation() {
        }

        /**
         * Recognizes one trailing plus as a marker.
         *
         * @param line the physical line
         * @return the plus offset or {@link #NO_MARKER}
         */
        @Override
        public int markerStart(@NotNull final PhysicalLine line) {
            final int end = line.contentEnd();
            return end > line.start() && line.text().charAt(end - 1) == '+' ? end - 1 : NO_MARKER;
        }

        /**
         * Returns the fixture's skip, tentative or immediate-join verdict.
         *
         * @param state the current logical state
         * @param next the candidate physical line
         * @return the configured verdict for the first content character
         */
        @NotNull
        @Override
        public Verdict follow(@NotNull final ContinuationState state, @NotNull final PhysicalLine next) {
            Objects.requireNonNull(state, "state");
            Objects.requireNonNull(next, "next");
            if (next.start() < next.contentEnd()) {
                return switch (next.text().charAt(next.start())) {
                    case '#' -> Verdict.SKIP;
                    case 't' -> Verdict.JOIN_TENTATIVELY;
                    default -> Verdict.JOIN;
                };
            }
            return Verdict.JOIN;
        }

        /**
         * Returns the empty joiner.
         *
         * @return the empty string
         */
        @NotNull
        @Override
        public String joiner() {
            return "";
        }
    }

    /**
     * Recognizes a trailing plus and returns one configured verdict.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class PlusContinuation implements Continuation {

        /**
         * Verdict returned for every following line.
         */
        @NotNull
        private final Verdict verdict;

        /**
         * Optional problem reported for a recognized marker.
         */
        @Nullable
        private final LineProblemKind problem;

        /**
         * Creates one marker-restoration strategy without a marker problem.
         *
         * @param verdict the following-line verdict
         */
        private PlusContinuation(@NotNull final Verdict verdict) {
            this(verdict, null);
        }

        /**
         * Creates one marker-restoration strategy with an optional marker problem.
         *
         * @param verdict the following-line verdict
         * @param problem the optional marker problem
         */
        private PlusContinuation(@NotNull final Verdict verdict, @Nullable final LineProblemKind problem) {
            this.verdict = Objects.requireNonNull(verdict, "verdict");
            this.problem = problem;
        }

        /**
         * Recognizes a plus at the content end.
         *
         * @param line the physical line
         * @return the plus offset or {@link #NO_MARKER}
         */
        @Override
        public int markerStart(@NotNull final PhysicalLine line) {
            final int end = line.contentEnd();
            return end > line.start() && line.text().charAt(end - 1) == '+' ? end - 1 : NO_MARKER;
        }

        /**
         * Returns the configured marker problem.
         *
         * @param line the marked physical line
         * @return the configured problem or {@code null}
         */
        @Nullable
        @Override
        public LineProblemKind markerProblem(@NotNull final PhysicalLine line) {
            Objects.requireNonNull(line, "line");
            return this.problem;
        }

        /**
         * Returns the configured verdict.
         *
         * @param state the logical state
         * @param next the next physical line
         * @return the configured verdict
         */
        @NotNull
        @Override
        public Verdict follow(@NotNull final ContinuationState state, @NotNull final PhysicalLine next) {
            Objects.requireNonNull(state, "state");
            Objects.requireNonNull(next, "next");
            return this.verdict;
        }

        /**
         * Returns the empty joiner.
         *
         * @return the empty string
         */
        @NotNull
        @Override
        public String joiner() {
            return "";
        }
    }

    /**
     * Returns {@code null} from {@link #joiner()} to violate opening protocol.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NullJoinerContinuation implements Continuation {

        /**
         * Creates the stateless protocol fixture.
         */
        private NullJoinerContinuation() {
        }

        /**
         * Reports no marker.
         *
         * @param line the physical line
         * @return {@link #NO_MARKER}
         */
        @Override
        public int markerStart(@NotNull final PhysicalLine line) {
            Objects.requireNonNull(line, "line");
            return NO_MARKER;
        }

        /**
         * Ends continuation.
         *
         * @param state the logical state
         * @param next the next physical line
         * @return {@link Verdict#END}
         */
        @NotNull
        @Override
        public Verdict follow(@NotNull final ContinuationState state, @NotNull final PhysicalLine next) {
            Objects.requireNonNull(state, "state");
            Objects.requireNonNull(next, "next");
            return Verdict.END;
        }

        /**
         * Deliberately returns {@code null}.
         *
         * @return {@code null}
         */
        @Nullable
        @Override
        @SuppressWarnings("NullAway")
        public String joiner() {
            return null;
        }

        /**
         * Returns a stable fixture name.
         *
         * @return the fixture name
         */
        @NotNull
        @Override
        public String toString() {
            return "NullJoinerContinuation";
        }
    }

    /**
     * Throws one supplied throwable from its follow callback.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ThrowingContinuation implements Continuation {

        /**
         * Exact failure propagated by the reader.
         */
        @NotNull
        private final Throwable failure;

        /**
         * Creates the throwing fixture.
         *
         * @param failure the exact failure to throw
         */
        private ThrowingContinuation(@NotNull final Throwable failure) {
            this.failure = Objects.requireNonNull(failure, "failure");
        }

        /**
         * Reports no marker.
         *
         * @param line the physical line
         * @return {@link #NO_MARKER}
         */
        @Override
        public int markerStart(@NotNull final PhysicalLine line) {
            Objects.requireNonNull(line, "line");
            return NO_MARKER;
        }

        /**
         * Throws the configured failure.
         *
         * @param state the logical state
         * @param next the next physical line
         * @return never returns
         * @throws RuntimeException when the configured failure is unchecked
         * @throws Error when the configured failure is an error
         */
        @NotNull
        @Override
        public Verdict follow(@NotNull final ContinuationState state, @NotNull final PhysicalLine next) {
            Objects.requireNonNull(state, "state");
            Objects.requireNonNull(next, "next");
            return throwUnchecked(this.failure);
        }

        /**
         * Returns the empty joiner.
         *
         * @return the empty string
         */
        @NotNull
        @Override
        public String joiner() {
            return "";
        }
    }

    /**
     * Rethrows a fixture failure through a callback that cannot declare checked exceptions.
     *
     * @param <E> the inferred unchecked exception type
     * @param failure the failure to rethrow
     * @return never returns
     * @throws E always
     */
    @SuppressWarnings("unchecked")
    @NotNull
    private static <E extends Throwable> Continuation.Verdict throwUnchecked(@NotNull final Throwable failure
    ) throws E {
        throw (E) failure;
    }
}
