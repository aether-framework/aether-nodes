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
import de.splatgames.aether.nodes.diagnostic.render.HumanRenderer;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.kit.lines.shape.CommentSyntax;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies streaming logical-line assembly, offsets, diagnostics, limits and built-in strategy scenarios.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LogicalLineReaderTest {

    @Test
    @DisplayName("backslash continuation joins pieces and maps marker and terminator gaps")
    void joinsBackslashPiecesAndMapsOffsets() {
        final ReadResult result = read("a\\\nb", Continuation.backslash(), LineLimits.defaults());
        final LogicalLine line = result.lines().getFirst();

        assertAll(
                () -> assertThat(result.lines()).hasSize(1),
                () -> assertThat(line.text()).isEqualTo("ab"),
                () -> assertThat(line.piece(0).start()).isZero(),
                () -> assertThat(line.piece(0).end()).isEqualTo(1),
                () -> assertThat(line.piece(1).start()).isEqualTo(3),
                () -> assertThat(line.piece(1).end()).isEqualTo(4),
                () -> assertThat(line.offsets().segmentCount()).isEqualTo(3),
                () -> assertThat(new int[]{line.toSourceOffset(0), line.toSourceOffset(1), line.toSourceOffset(2)})
                        .containsExactly(0, 3, 4),
                () -> assertThat(line.toSourceSpan(0, 2)).isEqualTo(result.unit().span(0, 4)),
                () -> assertThat(line.toSourceSpan(0, 1)).isEqualTo(result.unit().span(0, 1)),
                () -> assertThat(line.toSourceSpan(1, 2)).isEqualTo(result.unit().span(3, 4)),
                () -> assertThat(new int[]{line.toLogicalOffset(1), line.toLogicalOffset(2),
                        line.toLogicalOffset(3), line.toLogicalOffset(4)}).containsExactly(1, 1, 1, 2),
                () -> assertThat(line.sourceEnd()).isEqualTo(4),
                () -> assertThat(line.consumedEnd()).isEqualTo(4),
                () -> assertThat(line.lastPhysicalLine()).isEqualTo(1),
                () -> assertThat(result.diagnostics().all()).isEmpty());
    }

    @Test
    @DisplayName("CRLF and lone CR continuation map the second piece after the complete terminator")
    void preservesMixedTerminatorOffsets() {
        final LogicalLine crlf = read("a\\\r\nb", Continuation.backslash(), LineLimits.defaults())
                .lines().getFirst();
        final LogicalLine cr = read("a\\\rb", Continuation.backslash(), LineLimits.defaults())
                .lines().getFirst();

        assertAll(
                () -> assertThat(crlf.text()).isEqualTo("ab"),
                () -> assertThat(crlf.toSourceOffset(1)).isEqualTo(4),
                () -> assertThat(crlf.toLogicalOffset(3)).isEqualTo(1),
                () -> assertThat(crlf.consumedEnd()).isEqualTo(5),
                () -> assertThat(cr.text()).isEqualTo("ab"),
                () -> assertThat(cr.toSourceOffset(1)).isEqualTo(3));
    }

    @Test
    @DisplayName("trailing whitespace is ordinary content by default and a suggested deletion when configured")
    void handlesWhitespaceAfterMarker() {
        final ReadResult ordinary = read("a\\ \nb", Continuation.backslash(), LineLimits.defaults());
        final BackslashContinuation warningStrategy = BackslashContinuation.builder()
                .trailingWhitespace(BackslashContinuation.TrailingWhitespace.MARKER_WITH_WARNING)
                .build();
        final ReadResult warning = read("a\\ \t\nb", warningStrategy, LineLimits.defaults());
        final Diagnostic diagnostic = warning.diagnostics().all().getFirst();

        assertAll(
                () -> assertThat(texts(ordinary.lines())).containsExactly("a\\ ", "b"),
                () -> assertThat(ordinary.lines().getFirst().consumedEnd()).isEqualTo(4),
                () -> assertThat(ordinary.diagnostics().all()).isEmpty(),
                () -> assertThat(texts(warning.lines())).containsExactly("ab"),
                () -> assertThat(codes(warning.diagnostics())).containsExactly("AN1001"),
                () -> assertThat(diagnostic.labels().getFirst().span()).isEqualTo(warning.unit().span(2, 4)),
                () -> assertThat(diagnostic.suggestions()).hasSize(1),
                () -> assertThat(diagnostic.suggestions().getFirst().applicability())
                        .isSameAs(Applicability.MACHINE_APPLICABLE),
                () -> assertThat(diagnostic.suggestions().getFirst().edits().getFirst().span())
                        .isEqualTo(warning.unit().span(2, 4)),
                () -> assertThat(diagnostic.suggestions().getFirst().edits().getFirst().replacement()).isEmpty());
    }

    @Test
    @DisplayName("a final marker remains removed and reports one dangling continuation")
    void reportsDanglingContinuation() {
        final ReadResult withoutTerminator = read("a\\", Continuation.backslash(), LineLimits.defaults());
        final ReadResult withTerminator = read("a\\\n", Continuation.backslash(), LineLimits.defaults());

        assertAll(
                () -> assertThat(texts(withoutTerminator.lines())).containsExactly("a"),
                () -> assertThat(codes(withoutTerminator.diagnostics())).containsExactly("AN1000"),
                () -> assertThat(primarySpan(withoutTerminator.diagnostics()))
                        .isEqualTo(withoutTerminator.unit().span(1, 2)),
                () -> assertThat(withoutTerminator.lines().getFirst().sourceEnd()).isEqualTo(1),
                () -> assertThat(withoutTerminator.lines().getFirst().consumedEnd()).isEqualTo(2),
                () -> assertThat(texts(withTerminator.lines())).containsExactly("a"),
                () -> assertThat(codes(withTerminator.diagnostics())).containsExactly("AN1000"),
                () -> assertThat(withTerminator.lines().getFirst().consumedEnd()).isEqualTo(3));
    }

    @Test
    @DisplayName("odd-run policy distinguishes two and three terminal backslashes")
    void appliesBackslashRunPolicy() {
        final BackslashContinuation odd = BackslashContinuation.builder()
                .backslashRun(BackslashContinuation.Run.ODD)
                .build();

        assertAll(
                () -> assertThat(texts(read("a\\\\\nb", Continuation.backslash(), LineLimits.defaults()).lines()))
                        .containsExactly("a\\b"),
                () -> assertThat(texts(read("a\\\\\nb", odd, LineLimits.defaults()).lines()))
                        .containsExactly("a\\\\", "b"),
                () -> assertThat(texts(read("a\\\\\\\nb", odd, LineLimits.defaults()).lines()))
                        .containsExactly("a\\\\b"),
                () -> assertThat(texts(read("\\\n\\\\\nx", odd, LineLimits.defaults()).lines()))
                        .containsExactly("\\\\", "x"));
    }

    @Test
    @DisplayName("space-joined continuation skips configured comments and maps the joiner anchor")
    void skipsCommentsInsideBackslashContinuation() {
        final BackslashContinuation strategy = systemdStyle();
        final ReadResult result = read("k=v 3\\\n# x\n; y\n    w\n", strategy, LineLimits.defaults());
        final LogicalLine line = result.lines().getFirst();

        assertAll(
                () -> assertThat(texts(result.lines())).containsExactly("k=v 3 w"),
                () -> assertThat(line.piece(0).start()).isZero(),
                () -> assertThat(line.piece(0).end()).isEqualTo(5),
                () -> assertThat(line.piece(1).start()).isEqualTo(19),
                () -> assertThat(line.piece(1).end()).isEqualTo(20),
                () -> assertThat(line.toSourceOffset(5)).isEqualTo(5),
                () -> assertThat(line.toSourceOffset(6)).isEqualTo(19),
                () -> assertThat(line.toLogicalOffset(10)).isEqualTo(5),
                () -> assertThat(line.skippedLineCount()).isEqualTo(2),
                () -> assertThat(line.lastPhysicalLine()).isEqualTo(3),
                () -> assertThat(line.consumedEnd()).isEqualTo(21));
    }

    @Test
    @DisplayName("committed skipped comments preserve dangling markers and later joined values")
    void commitsSkippedCommentsOnlyWithPromisedContinuation() {
        final BackslashContinuation strategy = systemdStyle();
        final ReadResult dangling = read("k=v\\\n# c", strategy, LineLimits.defaults());
        final ReadResult joined = read("k=v\\\n# c\nw", strategy, LineLimits.defaults());

        assertAll(
                () -> assertThat(texts(dangling.lines())).containsExactly("k=v"),
                () -> assertThat(codes(dangling.diagnostics())).containsExactly("AN1000"),
                () -> assertThat(dangling.lines().getFirst().skippedLineCount()).isEqualTo(1),
                () -> assertThat(dangling.lines().getFirst().lastPhysicalLine()).isEqualTo(1),
                () -> assertThat(dangling.lines().getFirst().consumedEnd()).isEqualTo(8),
                () -> assertThat(texts(joined.lines())).containsExactly("k=v w"),
                () -> assertThat(joined.lines().getFirst().skippedLineCount()).isEqualTo(1));
    }

    @Test
    @DisplayName("indentation continuation joins deeper lines and rolls blank staging back or commits it")
    void joinsIndentedPiecesAndHandlesBlankLines() {
        final IndentationContinuation ending = IndentationContinuation.builder()
                .headPredicate(LogicalLineReaderTest::containsEquals)
                .build();
        final IndentationContinuation continuing = ending.toBuilder()
                .blankLines(IndentationContinuation.BlankLines.CONTINUE_IF_FOLLOWED)
                .build();
        final IndentationContinuation continuingWithoutPredicate = IndentationContinuation.builder()
                .blankLines(IndentationContinuation.BlankLines.CONTINUE_IF_FOLLOWED)
                .build();
        final String text = "k = a\n  b\n\n  c\nd = 1";

        assertAll(
                () -> assertThat(texts(read(text, ending, LineLimits.defaults()).lines()))
                        .containsExactly("k = a\nb", "", "  c", "d = 1"),
                () -> assertThat(texts(read(text, continuing, LineLimits.defaults()).lines()))
                        .containsExactly("k = a\nb\n\nc", "d = 1"),
                () -> assertThat(texts(read(
                        "k = a\n\n\nd = 1", continuing, LineLimits.defaults()).lines()))
                        .containsExactly("k = a", "", "", "d = 1"),
                () -> assertThat(texts(read(
                        "k\n   \n  b", continuingWithoutPredicate, LineLimits.defaults()).lines()))
                        .containsExactly("k\n\nb"));
    }

    @Test
    @DisplayName("skipped indentation comments stage without a marker and remain visible when no later piece joins")
    void stagesIndentationComments() {
        final CommentSyntax comments = CommentSyntax.lineComments("#");
        final IndentationContinuation skipped = IndentationContinuation.builder()
                .commentLines(comments, IndentationContinuation.CommentLines.SKIP)
                .build();
        final IndentationContinuation content = IndentationContinuation.builder()
                .commentLines(comments, IndentationContinuation.CommentLines.CONTENT)
                .build();

        assertAll(
                () -> assertThat(texts(read("k = a\n# c\nd = 1", skipped, LineLimits.defaults()).lines()))
                        .containsExactly("k = a", "# c", "d = 1"),
                () -> assertThat(texts(read("k = a\n# c\n  b", skipped, LineLimits.defaults()).lines()))
                        .containsExactly("k = a\nb"),
                () -> assertThat(read("k = a\n# c\n  b", skipped, LineLimits.defaults())
                        .lines().getFirst().skippedLineCount()).isEqualTo(1),
                () -> assertThat(texts(read("k = a\n# c", skipped, LineLimits.defaults()).lines()))
                        .containsExactly("k = a", "# c"),
                () -> assertThat(texts(read("k = a\n  # c", content, LineLimits.defaults()).lines()))
                        .containsExactly("k = a\n# c"),
                () -> assertThat(texts(read("k = a\n# c", content, LineLimits.defaults()).lines()))
                        .containsExactly("k = a", "# c"));
    }

    @Test
    @DisplayName("indentation compares tabs as one and does not continue equal indentation or comment heads")
    void appliesIndentationHeadRules() {
        final IndentationContinuation plain = Continuation.indentation();
        final IndentationContinuation comments = IndentationContinuation.builder()
                .commentLines(CommentSyntax.lineComments("#"), IndentationContinuation.CommentLines.SKIP)
                .build();

        assertAll(
                () -> assertThat(texts(read("k\n\tb", plain, LineLimits.defaults()).lines()))
                        .containsExactly("k\nb"),
                () -> assertThat(texts(read("  k\n  b", plain, LineLimits.defaults()).lines()))
                        .containsExactly("  k", "  b"),
                () -> assertThat(texts(read("# h\n  b", comments, LineLimits.defaults()).lines()))
                        .containsExactly("# h", "  b"));
    }

    @Test
    @DisplayName("none emits physical content only and ignores virtual final lines and non-LSP separators")
    void readsPhysicalLinesWithoutContinuation() {
        final ReadResult mixed = read("a\rb\r\nc\n", Continuation.none(), LineLimits.defaults());
        final ReadResult empty = read("", Continuation.none(), LineLimits.defaults());
        final ReadResult newline = read("\n", Continuation.none(), LineLimits.defaults());
        final ReadResult separator = read("a b", Continuation.none(), LineLimits.defaults());

        assertAll(
                () -> assertThat(texts(mixed.lines())).containsExactly("a", "b", "c"),
                () -> assertThat(mixed.lines().stream().map(LogicalLine::firstPhysicalLine))
                        .containsExactly(0, 1, 2),
                () -> assertThat(mixed.lines().stream().map(LogicalLine::consumedEnd))
                        .containsExactly(2, 5, 7),
                () -> assertThat(empty.lines()).isEmpty(),
                () -> assertThat(newline.lines()).hasSize(1),
                () -> assertThat(newline.lines().getFirst().text()).isEmpty(),
                () -> assertThat(newline.lines().getFirst().sourceStart()).isZero(),
                () -> assertThat(newline.lines().getFirst().sourceEnd()).isZero(),
                () -> assertThat(newline.lines().getFirst().consumedEnd()).isEqualTo(1),
                () -> assertThat(texts(separator.lines())).containsExactly("a b"));
    }

    @Test
    @DisplayName("length limits stop before the first joining piece over the bound and admit the exact bound")
    void enforcesLogicalLengthLimit() {
        final ReadResult over = read("abc\\\ndef", Continuation.backslash(), new LineLimits(5, 65_536));
        final ReadResult exact = read("abc\\\ndef", Continuation.backslash(), new LineLimits(6, 65_536));
        final ReadResult head = read("abc", Continuation.none(), new LineLimits(2, 65_536));

        assertAll(
                () -> assertThat(texts(over.lines())).containsExactly("abc", "def"),
                () -> assertThat(codes(over.diagnostics())).containsExactly("AN1002"),
                () -> assertThat(primarySpan(over.diagnostics())).isEqualTo(over.unit().span(5, 8)),
                () -> assertThat(over.lines().getFirst().sourceEnd()).isEqualTo(3),
                () -> assertThat(over.lines().getFirst().consumedEnd()).isEqualTo(5),
                () -> assertThat(texts(exact.lines())).containsExactly("abcdef"),
                () -> assertThat(exact.diagnostics().all()).isEmpty(),
                () -> assertThat(texts(head.lines())).containsExactly("abc"),
                () -> assertThat(codes(head.diagnostics())).containsExactly("AN1002"),
                () -> assertThat(primarySpan(head.diagnostics())).isEqualTo(head.unit().span(0, 3)));
    }

    @Test
    @DisplayName("piece limits stop before the first piece over the bound")
    void enforcesPieceLimit() {
        final ReadResult result = read("a\\\nb\\\nc", Continuation.backslash(), new LineLimits(100, 2));

        assertAll(
                () -> assertThat(texts(result.lines())).containsExactly("ab", "c"),
                () -> assertThat(codes(result.diagnostics())).containsExactly("AN1003"),
                () -> assertThat(primarySpan(result.diagnostics())).isEqualTo(result.unit().span(6, 7)),
                () -> assertThat(result.lines().getFirst().sourceEnd()).isEqualTo(4));
    }

    @Test
    @DisplayName("default logical length accepts the exact boundary and rejects one unit over")
    void checksDefaultLengthBoundary() {
        final String first = "a".repeat(524_288) + "\\\n";
        final ReadResult exact = read(
                first + "b".repeat(524_288), Continuation.backslash(), LineLimits.defaults());
        final ReadResult over = read(
                first + "b".repeat(524_289), Continuation.backslash(), LineLimits.defaults());

        assertAll(
                () -> assertThat(exact.lines()).hasSize(1),
                () -> assertThat(exact.lines().getFirst().length()).isEqualTo(1_048_576),
                () -> assertThat(exact.diagnostics().all()).isEmpty(),
                () -> assertThat(over.lines()).hasSize(2),
                () -> assertThat(over.lines().getFirst().length()).isEqualTo(524_288),
                () -> assertThat(codes(over.diagnostics())).containsExactly("AN1002"));
    }

    @Test
    @DisplayName("comment marker suppression keeps a comment head marker as ordinary text")
    void keepsMarkersOnSuppressedCommentHeads() {
        final BackslashContinuation strategy = BackslashContinuation.builder()
                .skipCommentLines(CommentSyntax.lineComments("#"))
                .markerOnCommentLines(false)
                .build();

        assertThat(texts(read("# a\\\nb", strategy, LineLimits.defaults()).lines()))
                .containsExactly("# a\\", "b");
    }

    @Test
    @DisplayName("supplementary characters retain UTF-16 length and piece offsets")
    void preservesSurrogatePairs() {
        final LogicalLine line = read("a😀\\\nb", Continuation.backslash(), LineLimits.defaults())
                .lines().getFirst();

        assertAll(
                () -> assertThat(line.text()).isEqualTo("a😀b"),
                () -> assertThat(line.length()).isEqualTo(4),
                () -> assertThat(line.piece(0).start()).isZero(),
                () -> assertThat(line.piece(0).end()).isEqualTo(3),
                () -> assertThat(line.piece(1).start()).isEqualTo(5),
                () -> assertThat(line.piece(1).end()).isEqualTo(6));
    }

    @Test
    @DisplayName("mixed terminators preserve line-map physical numbers across one continued line")
    void preservesPhysicalNumbersAcrossMixedTerminators() {
        final ReadResult result = read("a\\\rb\\\r\nc\nd", Continuation.backslash(), LineLimits.defaults());

        assertAll(
                () -> assertThat(texts(result.lines())).containsExactly("abc", "d"),
                () -> assertThat(result.lines().getFirst().firstPhysicalLine()).isZero(),
                () -> assertThat(result.lines().getFirst().lastPhysicalLine()).isEqualTo(2),
                () -> assertThat(result.lines().get(1).firstPhysicalLine()).isEqualTo(3));
    }

    @Test
    @DisplayName("a strategy may join while no marker is pending and anchors the joiner at the prior piece end")
    void joinsWithoutPendingMarker() {
        final Continuation strategy = new AlwaysJoinContinuation();
        final LogicalLine line = read("a\nb", strategy, LineLimits.defaults()).lines().getFirst();

        assertAll(
                () -> assertThat(line.text()).isEqualTo("a|b"),
                () -> assertThat(line.toSourceOffset(1)).isEqualTo(1),
                () -> assertThat(line.toSourceOffset(2)).isEqualTo(2));
    }

    @Test
    @DisplayName("a finished diagnostics collector fails emission and leaves the reader failed")
    void failsAfterFinishedCollectorRejectsDiagnostic() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("app.conf", "a\\"));
        final Diagnostics diagnostics = Diagnostics.create();
        diagnostics.finish();
        final LogicalLineReader reader = LogicalLineReader.open(
                unit, Continuation.backslash(), LineLimits.defaults(), diagnostics);

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(reader::next),
                () -> assertThatIllegalStateException()
                        .isThrownBy(reader::next)
                        .withMessage("the logical line reader failed on an earlier call"));
    }

    @Test
    @DisplayName("reader accessors count successful calls and keep returning null after end")
    void exposesProgressAndConfiguration() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("app.conf", "a\nb"));
        final Diagnostics diagnostics = Diagnostics.create();
        final Continuation continuation = Continuation.none();
        final LineLimits limits = LineLimits.defaults();
        final LogicalLineReader reader = LogicalLineReader.open(unit, continuation, limits, diagnostics);

        final LogicalLine first = reader.next();
        final LogicalLine second = reader.next();
        final LogicalLine end = reader.next();
        final LogicalLine endAgain = reader.next();

        assertAll(
                () -> assertThat(first).isNotNull(),
                () -> assertThat(second).isNotNull(),
                () -> assertThat(end).isNull(),
                () -> assertThat(endAgain).isNull(),
                () -> assertThat(reader.count()).isEqualTo(2),
                () -> assertThat(reader.unit()).isSameAs(unit),
                () -> assertThat(reader.continuation()).isSameAs(continuation),
                () -> assertThat(reader.limits()).isSameAs(limits),
                () -> assertThat(reader.toString())
                        .isEqualTo("LogicalLineReader[#0 app.conf, 2 lines read, next physical line 3]"));
    }

    @Test
    @DisplayName("joiner is read once and a rejecting head suppresses marker and follow callbacks")
    void callsOnlyRequiredStrategyMethods() {
        final CountingContinuation continuation = new CountingContinuation();
        final ReadResult result = read("a\nb", continuation, LineLimits.defaults());

        assertAll(
                () -> assertThat(texts(result.lines())).containsExactly("a", "b"),
                () -> assertThat(continuation.joinerCalls()).isEqualTo(1),
                () -> assertThat(continuation.canStartCalls()).isEqualTo(2),
                () -> assertThat(continuation.markerCalls()).isZero(),
                () -> assertThat(continuation.followCalls()).isZero());
    }

    @Test
    @DisplayName("marker warnings precede the dangling warning in emission order")
    void preservesDiagnosticOrder() {
        final BackslashContinuation strategy = BackslashContinuation.builder()
                .trailingWhitespace(BackslashContinuation.TrailingWhitespace.MARKER_WITH_WARNING)
                .build();
        final ReadResult result = read("a\\ ", strategy, LineLimits.defaults());

        assertThat(codes(result.diagnostics())).containsExactly("AN1001", "AN1000");
    }

    @Test
    @DisplayName("human rendering of dangling and whitespace warnings is stable")
    void rendersWarnings() {
        final ReadResult dangling = read("a\\", Continuation.backslash(), LineLimits.defaults());
        final BackslashContinuation strategy = BackslashContinuation.builder()
                .trailingWhitespace(BackslashContinuation.TrailingWhitespace.MARKER_WITH_WARNING)
                .build();
        final ReadResult whitespace = read("a\\ \nb\n", strategy, LineLimits.defaults());

        final String danglingText = HumanRenderer.forTesting()
                .renderToString(dangling.diagnostics(), dangling.unit().map());
        final String whitespaceText = HumanRenderer.forTesting()
                .renderToString(whitespace.diagnostics(), whitespace.unit().map());

        assertAll(
                () -> assertThat(danglingText).isEqualTo("""
                        warning[AN1000]: line continuation at end of input
                         --> app.conf:1:2
                          |
                        1 | a\\
                          |  ^

                        warning: 1 warning emitted
                        """),
                () -> assertThat(whitespaceText).isEqualTo("""
                        warning[AN1001]: whitespace after line continuation marker
                         --> app.conf:1:3
                          |
                        1 | a\\\s
                          |   ^ help: remove the whitespace: ``

                        warning: 1 warning emitted
                        """));
    }

    @Test
    @DisplayName("open rejects null references with parameter names")
    void rejectsNullOpenArguments() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("app.conf", "a"));
        final Diagnostics diagnostics = Diagnostics.create();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LogicalLineReader.open(
                                null, Continuation.none(), LineLimits.defaults(), diagnostics))
                        .withMessage("unit"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LogicalLineReader.open(
                                unit, null, LineLimits.defaults(), diagnostics))
                        .withMessage("continuation"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LogicalLineReader.open(unit, Continuation.none(), null, diagnostics))
                        .withMessage("limits"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LogicalLineReader.open(
                                unit, Continuation.none(), LineLimits.defaults(), null))
                        .withMessage("diagnostics"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LogicalLineReader.open(
                                unit, Continuation.none(), LineLimits.defaults(), diagnostics, null))
                        .withMessage("cancellation"));
    }

    /**
     * Reads all lines and finishes the diagnostic collector.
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
        assertThat(reader.next()).isNull();
        return new ReadResult(unit, List.copyOf(lines), diagnostics.finish());
    }

    /**
     * Extracts logical text in result order.
     */
    @NotNull
    private static List<String> texts(@NotNull final List<LogicalLine> lines) {
        return lines.stream().map(LogicalLine::text).toList();
    }

    /**
     * Extracts one code id per diagnostic in emission order.
     */
    @NotNull
    private static List<String> codes(@NotNull final DiagnosticList diagnostics) {
        return diagnostics.all().stream()
                .map(Diagnostic::code)
                .map(code -> Objects.requireNonNull(code, "test diagnostics are coded").id())
                .toList();
    }

    /**
     * Returns the first diagnostic's primary span.
     */
    @NotNull
    private static Span primarySpan(@NotNull final DiagnosticList diagnostics) {
        return diagnostics.all().getFirst().labels().getFirst().span();
    }

    /**
     * Creates the documented space-joined comment-skipping backslash strategy.
     */
    @NotNull
    private static BackslashContinuation systemdStyle() {
        return BackslashContinuation.builder()
                .joiner(" ")
                .skipCommentLines(CommentSyntax.lineComments("#", ";"))
                .stripLeadingWhitespace(true)
                .build();
    }

    /**
     * Tests whether a bounded physical line contains an equals sign.
     */
    private static boolean containsEquals(@NotNull final String text,
            final int start,
            final int contentEnd
    ) {
        final int found = text.indexOf('=', start);
        return found >= 0 && found < contentEnd;
    }

    /**
     * Holds one complete read for literal assertions.
     *
     * @param unit the source unit
     * @param lines the logical lines
     * @param diagnostics the finished diagnostic list
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ReadResult(@NotNull SourceUnit unit,
            @NotNull List<LogicalLine> lines,
            @NotNull DiagnosticList diagnostics
    ) {
    }

    /**
     * Joins every following line with a visible joiner without requiring a marker.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class AlwaysJoinContinuation implements Continuation {

        /**
         * Reports no marker.
         *
         * @param line the physical line
         * @return {@link Continuation#NO_MARKER}
         */
        @Override
        public int markerStart(@NotNull final PhysicalLine line) {
            Objects.requireNonNull(line, "line");
            return NO_MARKER;
        }

        /**
         * Joins until the reader reaches end of input.
         *
         * @param state the current state
         * @param next the following physical line
         * @return {@link Verdict#JOIN}
         */
        @NotNull
        @Override
        public Verdict follow(@NotNull final ContinuationState state, @NotNull final PhysicalLine next) {
            Objects.requireNonNull(state, "state");
            Objects.requireNonNull(next, "next");
            return Verdict.JOIN;
        }

        /**
         * Returns one visible joiner.
         *
         * @return a vertical bar
         */
        @NotNull
        @Override
        public String joiner() {
            return "|";
        }
    }

    /**
     * Counts callbacks while rejecting continuation for every head.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CountingContinuation implements Continuation {

        /**
         * Number of head decisions.
         */
        private int canStartCalls;

        /**
         * Number of marker decisions.
         */
        private int markerCalls;

        /**
         * Number of following-line decisions.
         */
        private int followCalls;

        /**
         * Number of joiner reads.
         */
        private int joinerCalls;

        /**
         * Rejects the head and increments its counter.
         *
         * @param head the physical head
         * @return always {@code false}
         */
        @Override
        public boolean canStart(@NotNull final PhysicalLine head) {
            Objects.requireNonNull(head, "head");
            this.canStartCalls++;
            return false;
        }

        /**
         * Counts an unexpected marker callback.
         *
         * @param line the physical line
         * @return no marker
         */
        @Override
        public int markerStart(@NotNull final PhysicalLine line) {
            Objects.requireNonNull(line, "line");
            this.markerCalls++;
            return NO_MARKER;
        }

        /**
         * Counts an unexpected follow callback.
         *
         * @param state the current state
         * @param next the following line
         * @return {@link Verdict#END}
         */
        @NotNull
        @Override
        public Verdict follow(@NotNull final ContinuationState state, @NotNull final PhysicalLine next) {
            Objects.requireNonNull(state, "state");
            Objects.requireNonNull(next, "next");
            this.followCalls++;
            return Verdict.END;
        }

        /**
         * Counts and returns the sole joiner read.
         *
         * @return the empty string
         */
        @NotNull
        @Override
        public String joiner() {
            this.joinerCalls++;
            return "";
        }

        /**
         * Returns the head decision count.
         */
        private int canStartCalls() {
            return this.canStartCalls;
        }

        /**
         * Returns the marker decision count.
         */
        private int markerCalls() {
            return this.markerCalls;
        }

        /**
         * Returns the follow decision count.
         */
        private int followCalls() {
            return this.followCalls;
        }

        /**
         * Returns the joiner read count.
         */
        private int joinerCalls() {
            return this.joinerCalls;
        }
    }
}
