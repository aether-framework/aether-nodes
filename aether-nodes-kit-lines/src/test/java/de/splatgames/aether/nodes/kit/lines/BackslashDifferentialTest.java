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
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.SplittableRandom;

/**
 * Differentially compares both backslash-run policies with a direct physical-line reference implementation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BackslashDifferentialTest {

    /**
     * Generator alphabet including both physical terminators and marker runs.
     */
    @NotNull
    private static final char[] ALPHABET = {'a', 'b', ' ', '\\', '\\', '\r', '\n'};

    @Test
    @DisplayName("ANY and ODD backslash policies match a naive scanner on twenty thousand generated inputs")
    void matchesNaiveReference() {
        final SplittableRandom random = new SplittableRandom(0xBACC_51A5L);
        for (final BackslashContinuation.Run run : BackslashContinuation.Run.values()) {
            final BackslashContinuation strategy = BackslashContinuation.builder().backslashRun(run).build();
            for (int sample = 0; sample < 10_000; sample++) {
                final String text = generate(random);
                final Reference expected = reference(text, run);
                final Actual actual = actual(text, strategy);
                checkEqual(expected, actual);
            }
        }
    }

    /**
     * Compares one reference and production observation.
     *
     * @param expected the direct scanner result
     * @param actual the reader result
     */
    private static void checkEqual(@NotNull final Reference expected, @NotNull final Actual actual) {
        if (expected.lines().size() != actual.lines().size()) {
            throw new AssertionError("logical line count differs");
        }
        for (int index = 0; index < expected.lines().size(); index++) {
            final ReferenceLine expectedLine = expected.lines().get(index);
            final LogicalLine actualLine = actual.lines().get(index);
            if (!expectedLine.text().equals(actualLine.text())) {
                throw new AssertionError("logical text differs at line " + index);
            }
            final List<TextRange> actualPieces = new ArrayList<>();
            for (int piece = 0; piece < actualLine.pieceCount(); piece++) {
                actualPieces.add(actualLine.piece(piece));
            }
            if (!expectedLine.pieces().equals(actualPieces)) {
                throw new AssertionError("piece ranges differ at line " + index);
            }
        }
        if (!expected.dangling().equals(actual.dangling())) {
            throw new AssertionError("dangling-marker spans differ");
        }
    }

    /**
     * Reads one text with the production reader.
     *
     * @param text the generated source
     * @param strategy the configured backslash strategy
     * @return logical lines and dangling-marker ranges
     */
    @NotNull
    private static Actual actual(@NotNull final String text, @NotNull final Continuation strategy) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("diff.conf", text));
        final Diagnostics diagnostics = Diagnostics.create();
        final LogicalLineReader reader = LogicalLineReader.open(
                unit, strategy, LineLimits.defaults(), diagnostics);
        final List<LogicalLine> lines = new ArrayList<>();
        while (true) {
            final LogicalLine line = reader.next();
            if (line == null) {
                break;
            }
            lines.add(line);
        }
        final DiagnosticList finished = diagnostics.finish();
        final List<TextRange> dangling = new ArrayList<>();
        for (final Diagnostic diagnostic : finished.all()) {
            final String id = Objects.requireNonNull(diagnostic.code(), "coded diagnostic").id();
            if (!id.equals("AN1000")) {
                throw new AssertionError("unexpected differential diagnostic " + id);
            }
            final de.splatgames.aether.nodes.source.Span span = diagnostic.labels().getFirst().span();
            dangling.add(TextRange.of(span.start(), span.end()));
        }
        return new Actual(List.copyOf(lines), List.copyOf(dangling));
    }

    /**
     * Scans one source directly without using the core line map or continuation implementation.
     *
     * @param text the generated source
     * @param run the marker-run policy
     * @return reference logical lines and dangling-marker ranges
     */
    @NotNull
    private static Reference reference(@NotNull final String text,
            @NotNull final BackslashContinuation.Run run
    ) {
        final List<Physical> physical = physicalLines(text);
        final List<ReferenceLine> lines = new ArrayList<>();
        final List<TextRange> dangling = new ArrayList<>();
        int cursor = 0;
        while (cursor < physical.size()) {
            final StringBuilder logical = new StringBuilder();
            final List<TextRange> pieces = new ArrayList<>();
            while (true) {
                final Physical line = physical.get(cursor);
                final int marker = markerStart(text, line, run);
                final int pieceEnd = marker == Continuation.NO_MARKER ? line.contentEnd() : marker;
                pieces.add(TextRange.of(line.start(), pieceEnd));
                logical.append(text, line.start(), pieceEnd);
                cursor++;
                if (marker == Continuation.NO_MARKER) {
                    break;
                }
                if (cursor == physical.size()) {
                    dangling.add(TextRange.of(marker, line.contentEnd()));
                    break;
                }
            }
            lines.add(new ReferenceLine(logical.toString(), List.copyOf(pieces)));
        }
        return new Reference(List.copyOf(lines), List.copyOf(dangling));
    }

    /**
     * Splits only LF, CRLF and lone CR physical terminators.
     *
     * @param text the generated source
     * @return non-virtual physical lines
     */
    @NotNull
    private static List<Physical> physicalLines(@NotNull final String text) {
        final List<Physical> lines = new ArrayList<>();
        int cursor = 0;
        while (cursor < text.length()) {
            final int start = cursor;
            while (cursor < text.length() && text.charAt(cursor) != '\r' && text.charAt(cursor) != '\n') {
                cursor++;
            }
            final int contentEnd = cursor;
            if (cursor < text.length()) {
                if (text.charAt(cursor) == '\r'
                        && cursor + 1 < text.length()
                        && text.charAt(cursor + 1) == '\n') {
                    cursor += 2;
                } else {
                    cursor++;
                }
            }
            lines.add(new Physical(start, contentEnd));
        }
        return List.copyOf(lines);
    }

    /**
     * Finds a terminal marker according to the selected run policy.
     *
     * @param text the complete source
     * @param line the physical content bounds
     * @param run the marker-run policy
     * @return the marker offset or {@link Continuation#NO_MARKER}
     */
    private static int markerStart(@NotNull final String text,
            @NotNull final Physical line,
            @NotNull final BackslashContinuation.Run run
    ) {
        final int candidate = line.contentEnd() - 1;
        if (candidate < line.start() || text.charAt(candidate) != '\\') {
            return Continuation.NO_MARKER;
        }
        if (run == BackslashContinuation.Run.ANY) {
            return candidate;
        }
        int start = candidate;
        while (start > line.start() && text.charAt(start - 1) == '\\') {
            start--;
        }
        return (candidate - start + 1) % 2 == 1 ? candidate : Continuation.NO_MARKER;
    }

    /**
     * Generates one bounded source.
     *
     * @param random the deterministic random stream
     * @return the generated source
     */
    @NotNull
    private static String generate(@NotNull final SplittableRandom random) {
        final int length = random.nextInt(101);
        final StringBuilder text = new StringBuilder(length);
        for (int index = 0; index < length; index++) {
            text.append(ALPHABET[random.nextInt(ALPHABET.length)]);
        }
        return text.toString();
    }

    /**
     * Stores one physical content range.
     *
     * @param start the inclusive source start
     * @param contentEnd the exclusive content end
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Physical(int start, int contentEnd) {
    }

    /**
     * Stores one reference logical text and its copied ranges.
     *
     * @param text the assembled text
     * @param pieces the copied ranges
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ReferenceLine(@NotNull String text, @NotNull List<TextRange> pieces) {
    }

    /**
     * Stores one complete reference observation.
     *
     * @param lines the reference logical lines
     * @param dangling the dangling marker ranges
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Reference(@NotNull List<ReferenceLine> lines, @NotNull List<TextRange> dangling) {
    }

    /**
     * Stores one complete production observation.
     *
     * @param lines the reader's logical lines
     * @param dangling the diagnostic marker ranges
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Actual(@NotNull List<LogicalLine> lines, @NotNull List<TextRange> dangling) {
    }
}
