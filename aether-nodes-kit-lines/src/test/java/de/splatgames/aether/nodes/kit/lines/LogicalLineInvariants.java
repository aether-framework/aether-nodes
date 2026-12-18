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
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Checks cross-type logical-line invariants independently from the reader's assembly algorithm.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LogicalLineInvariants {

    /**
     * Prevents construction of the stateless test helper.
     */
    private LogicalLineInvariants() {
        throw new AssertionError("no instances");
    }

    /**
     * Reads one text twice and verifies partitions, pieces, mappings, limits and determinism.
     *
     * @param text the arbitrary physical text
     * @param continuation the strategy under test
     * @param limits the configured limits
     * @return the first read for shape-specific assertions
     */
    @NotNull
    static Verification verify(@NotNull final String text,
            @NotNull final Continuation continuation,
            @NotNull final LineLimits limits
    ) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(continuation, "continuation");
        Objects.requireNonNull(limits, "limits");
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("fuzz.conf", text));
        final String joiner = Objects.requireNonNull(continuation.joiner(), "continuation joiner");
        final Verification first = read(unit, continuation, limits);
        final Verification second = read(unit, continuation, limits);

        check(first.lines().equals(second.lines()), "logical lines differ on repeat");
        check(first.diagnostics().all().equals(second.diagnostics().all()), "diagnostics differ on repeat");
        checkNoBug(first.diagnostics());
        checkNoBug(second.diagnostics());
        verifyStructure(unit, joiner, limits, first);
        return first;
    }

    /**
     * Verifies one completed read against line-map and source-substring observations.
     *
     * @param unit the shared source unit
     * @param joiner the independently read strategy joiner
     * @param limits the configured limits
     * @param verification the completed read
     */
    private static void verifyStructure(@NotNull final SourceUnit unit,
            @NotNull final String joiner,
            @NotNull final LineLimits limits,
            @NotNull final Verification verification
    ) {
        final String source = unit.text().asString();
        final LineMap lineMap = unit.text().lines();
        final int lineCount = lineMap.lineCount();
        final int physicalCount = lineMap.lineStart(lineCount - 1) == source.length()
                ? lineCount - 1
                : lineCount;
        int expectedPhysical = 0;
        for (int index = 0; index < verification.lines().size(); index++) {
            final LogicalLine line = verification.lines().get(index);
            check(line.index() == index, "logical indexes are not consecutive");
            check(line.firstPhysicalLine() == expectedPhysical, "physical partition has a gap or overlap");
            check(line.lastPhysicalLine() >= line.firstPhysicalLine(), "last physical line precedes first");
            check(line.lastPhysicalLine() < physicalCount, "last physical line is outside the source");
            check(line.consumedEnd() == lineMap.lineEnd(line.lastPhysicalLine()), "consumed end differs from line map");
            check(line.sourceStart() == lineMap.lineStart(line.firstPhysicalLine()), "head source start was stripped");
            verifyPieces(source, joiner, line, lineMap, limits, verification.diagnostics());
            expectedPhysical = line.lastPhysicalLine() + 1;
        }
        check(expectedPhysical == physicalCount, "physical lines are not fully partitioned");
    }

    /**
     * Verifies source ranges, reconstructed text, limits and both mapping directions for one result.
     *
     * @param source the complete source text
     * @param joiner the inserted text
     * @param line the logical line
     * @param lineMap the physical line map
     * @param limits the configured limits
     * @param diagnostics all diagnostics from the read
     */
    private static void verifyPieces(@NotNull final String source,
            @NotNull final String joiner,
            @NotNull final LogicalLine line,
            @NotNull final LineMap lineMap,
            @NotNull final LineLimits limits,
            @NotNull final DiagnosticList diagnostics
    ) {
        check(line.pieceCount() >= 1, "a logical line has no piece");
        check(line.pieceCount() <= limits.maxPiecesPerLine(), "a logical line exceeds the piece limit");
        if (!line.isSinglePiece()) {
            check(line.length() <= limits.maxLogicalLineLength(), "a multi-piece line exceeds the length limit");
        } else if (line.length() > limits.maxLogicalLineLength()) {
            check(hasHeadLengthDiagnostic(line, diagnostics), "an over-limit head lacks its diagnostic");
        }

        final StringBuilder reconstructed = new StringBuilder(line.length());
        int previousEnd = lineMap.lineStart(line.firstPhysicalLine());
        for (int pieceIndex = 0; pieceIndex < line.pieceCount(); pieceIndex++) {
            final TextRange piece = line.piece(pieceIndex);
            check(piece.start() >= previousEnd, "pieces overlap or move backwards");
            check(piece.end() >= piece.start(), "a piece has a reversed range");
            check(piece.end() <= source.length(), "a piece ends outside source");
            check(piece.start() >= lineMap.lineStart(line.firstPhysicalLine()), "a piece precedes its head");
            check(piece.end() <= lineMap.lineContentEnd(line.lastPhysicalLine()), "a piece follows consumed content");
            if (pieceIndex > 0) {
                reconstructed.append(joiner);
            }
            reconstructed.append(source, piece.start(), piece.end());
            verifyCopiedRoundTrip(line, pieceIndex, piece);
            previousEnd = piece.end();
        }
        check(line.text().contentEquals(reconstructed), "logical text differs from independently joined pieces");
        check(line.length() == reconstructed.length(), "logical length differs from reconstructed text");
        check(line.sourceEnd() == line.piece(line.pieceCount() - 1).end(), "source end differs from final piece");
        verifyMonotoneMappings(line);
    }

    /**
     * Verifies logical-to-source and source-to-logical round trips for every copied character.
     *
     * @param line the logical line
     * @param pieceIndex the copied piece index
     * @param piece the physical piece range
     */
    private static void verifyCopiedRoundTrip(@NotNull final LogicalLine line,
            final int pieceIndex,
            @NotNull final TextRange piece
    ) {
        final int logicalStart = line.offsets().segmentLogicalStart(pieceIndex * 2);
        for (int sourceOffset = piece.start(); sourceOffset < piece.end(); sourceOffset++) {
            final int logical = logicalStart + sourceOffset - piece.start();
            check(line.toSourceOffset(logical) == sourceOffset, "copied logical-to-source round trip failed");
            check(line.toLogicalOffset(sourceOffset) == logical, "copied source-to-logical round trip failed");
        }
    }

    /**
     * Verifies monotone start and end mapping over every logical boundary.
     *
     * @param line the logical line
     */
    private static void verifyMonotoneMappings(@NotNull final LogicalLine line) {
        int previousSource = Integer.MIN_VALUE;
        int previousEnd = Integer.MIN_VALUE;
        for (int logical = 0; logical <= line.length(); logical++) {
            final int source = line.offsets().toSource(logical);
            final int end = line.offsets().toSourceEnd(logical);
            check(source >= previousSource, "logical-to-source mapping is not monotone");
            check(end >= previousEnd, "logical-end-to-source mapping is not monotone");
            previousSource = source;
            previousEnd = end;
        }
    }

    /**
     * Finds the allowed head-length diagnostic for an over-limit one-piece line.
     *
     * @param line the over-limit head
     * @param diagnostics all emitted diagnostics
     * @return whether the matching error exists
     */
    private static boolean hasHeadLengthDiagnostic(@NotNull final LogicalLine line,
            @NotNull final DiagnosticList diagnostics
    ) {
        for (final Diagnostic diagnostic : diagnostics.all()) {
            if (diagnostic.code() != null
                    && diagnostic.code().id().equals("AN1002")
                    && diagnostic.labels().getFirst().span().start() == line.sourceStart()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Rejects any internal-bug diagnostic.
     *
     * @param diagnostics the completed diagnostics
     */
    private static void checkNoBug(@NotNull final DiagnosticList diagnostics) {
        for (final Diagnostic diagnostic : diagnostics.all()) {
            check(diagnostic.severity() != Severity.BUG, "reader emitted a BUG diagnostic");
        }
    }

    /**
     * Throws an assertion failure when one invariant is false.
     *
     * @param condition the invariant result
     * @param message the stable failure explanation
     */
    private static void check(final boolean condition, @NotNull final String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    /**
     * Reads every result and closes the collector into an immutable diagnostic list.
     *
     * @param unit the physical source unit
     * @param continuation the strategy
     * @param limits the limits
     * @return the complete immutable read
     */
    @NotNull
    private static Verification read(@NotNull final SourceUnit unit,
            @NotNull final Continuation continuation,
            @NotNull final LineLimits limits
    ) {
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
        check(reader.next() == null, "reader end is not stable");
        return new Verification(List.copyOf(lines), diagnostics.finish());
    }

    /**
     * Holds one completed deterministic read.
     *
     * @param lines the immutable logical lines
     * @param diagnostics the immutable diagnostics
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Verification(@NotNull List<LogicalLine> lines, @NotNull DiagnosticList diagnostics) {
    }
}
