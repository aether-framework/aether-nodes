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

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.lines.BackslashContinuation;
import de.splatgames.aether.nodes.kit.lines.LineLimits;
import de.splatgames.aether.nodes.kit.lines.PhysicalLine;
import de.splatgames.aether.nodes.kit.lines.shape.CommentSyntax;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.LineMap;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.fail;

/**
 * Keeps the replicated lexer marker rule equal to logical-line reading across exhaustive short inputs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LineLexingDifferentialTest {

    /**
     * Alphabet covering content, marker, whitespace, comments and every physical terminator unit.
     */
    private static final char[] ALPHABET = {'a', '\\', ' ', '\t', '#', '\r', '\n'};

    /**
     * All texts through length five, in deterministic base-seven order.
     */
    private static final List<String> TEXTS = texts(5);

    /**
     * Prefix containing the 2,801 texts through length four for route agreement.
     */
    private static final List<String> ROUTE_TEXTS = TEXTS.subList(0, 2_801);

    /**
     * Marker-policy product used by the reader-equivalence table.
     */
    private static final List<BackslashContinuation> MARKER_STRATEGIES = markerStrategies();

    /**
     * Run, whitespace and joiner product used by route-equivalence checks.
     */
    private static final List<BackslashContinuation> ROUTE_STRATEGIES = routeStrategies();

    @Test
    @DisplayName("matches BackslashContinuation marker decisions on every short physical text")
    void matchesReaderMarkerDecisions() {
        for (final String text : TEXTS) {
            final LineMap lines = de.splatgames.aether.nodes.source.text.SourceText.of("table.lines", text).lines();
            final TestLine[] physicalLines = physicalLines(text, lines);
            for (final BackslashContinuation strategy : MARKER_STRATEGIES) {
                for (final TestLine line : physicalLines) {
                    final int marker = strategy.markerStart(line);
                    for (int offset = line.start(); offset < line.end(); offset++) {
                        final int measured = LineLexing.continuationLength(text, offset, strategy);
                        final boolean expectedMarker = marker == offset;
                        if ((measured > 0) != expectedMarker) {
                            fail("marker mismatch for text=" + escaped(text) + ", offset=" + offset
                                    + ", strategy=" + strategy + ": measured=" + measured + ", marker=" + marker);
                        }
                        if (measured > 0) {
                            final int expectedLength = line.contentEnd() - offset
                                    + (line.end() < text.length() ? lines.terminatorLength(line.number()) : 0);
                            if (measured != expectedLength) {
                                fail("length mismatch for text=" + escaped(text) + ", offset=" + offset
                                        + ": expected=" + expectedLength + ", measured=" + measured);
                            }
                        }
                    }
                }
                final int measuredAtEnd = LineLexing.continuationLength(text, text.length(), strategy);
                if (measuredAtEnd != 0) {
                    fail("marker mismatch at text end for text=" + escaped(text) + ", strategy=" + strategy
                            + ": measured=" + measuredAtEnd);
                }
            }
        }
    }

    @Test
    @DisplayName("produces the same joined text through physical-token and registered-text routes")
    void agreesAcrossLexingRoutes() {
        for (final String text : ROUTE_TEXTS) {
            final SourceUnit unit = LexingTestSupport.unit(text);
            for (final BackslashContinuation strategy : ROUTE_STRATEGIES) {
                assertRouteAgreement(text, unit, strategy);
            }
        }
    }

    /**
     * Compares one physical-token transformation with a logical-line assembly.
     *
     * @param text the physical source text
     * @param unit the reusable unit containing {@code text}
     * @param strategy the backslash-run, whitespace and joiner configuration
     */
    private static void assertRouteAgreement(@NotNull final String text,
                                             @NotNull final SourceUnit unit,
                                             @NotNull final BackslashContinuation strategy) {
        final TokenBuffer tokens = Tokenizer.tokenize(unit, LexingTestSupport.VOCABULARY,
                LexingTestSupport.continuationLexer(strategy));
        final StringBuilder lossless = new StringBuilder(text.length());
        for (int index = 0; index < tokens.size(); index++) {
            final LexingTestSupport.TestKind kind = LexingTestSupport.KINDS.require(tokens.kind(index));
            if (kind == LexingTestSupport.TestKind.EOF) {
                continue;
            }
            final int tokenStart = tokens.start(index);
            final int tokenEnd = tokens.end(index);
            if (kind == LexingTestSupport.TestKind.CONT) {
                if (tokenEnd > tokenStart) {
                    final char last = text.charAt(tokenEnd - 1);
                    if (last == '\r' || last == '\n') {
                        lossless.append(strategy.joiner());
                    }
                }
            } else {
                lossless.append(text, tokenStart, tokenEnd);
            }
        }
        final LogicalText logical = LogicalText.of(unit, strategy, LineLimits.defaults(), Diagnostics.create());
        if (!lossless.toString().equals(logical.text())) {
            fail("route mismatch for text=" + escaped(text) + ", strategy=" + strategy
                    + ": lossless=" + escaped(lossless.toString()) + ", logical=" + escaped(logical.text()));
        }
    }

    /**
     * Builds the eight marker strategies from run, whitespace and comment-line policy products.
     *
     * @return immutable marker strategies
     */
    @NotNull
    private static List<BackslashContinuation> markerStrategies() {
        final List<BackslashContinuation> result = new ArrayList<>(8);
        for (final BackslashContinuation.Run run : BackslashContinuation.Run.values()) {
            for (final BackslashContinuation.TrailingWhitespace trailing
                    : BackslashContinuation.TrailingWhitespace.values()) {
                result.add(BackslashContinuation.builder()
                        .backslashRun(run)
                        .trailingWhitespace(trailing)
                        .build());
                result.add(BackslashContinuation.builder()
                        .backslashRun(run)
                        .trailingWhitespace(trailing)
                        .skipCommentLines(CommentSyntax.lineComments("#"))
                        .markerOnCommentLines(false)
                        .build());
            }
        }
        return List.copyOf(result);
    }

    /**
     * Builds the eight route strategies from run, whitespace and joiner products.
     *
     * @return immutable route strategies
     */
    @NotNull
    private static List<BackslashContinuation> routeStrategies() {
        final List<BackslashContinuation> result = new ArrayList<>(8);
        for (final BackslashContinuation.Run run : BackslashContinuation.Run.values()) {
            for (final BackslashContinuation.TrailingWhitespace trailing
                    : BackslashContinuation.TrailingWhitespace.values()) {
                result.add(BackslashContinuation.builder()
                        .backslashRun(run)
                        .trailingWhitespace(trailing)
                        .build());
                result.add(BackslashContinuation.builder()
                        .backslashRun(run)
                        .trailingWhitespace(trailing)
                        .joiner(" ")
                        .build());
            }
        }
        return List.copyOf(result);
    }

    /**
     * Generates every string through a maximum length over {@link #ALPHABET}.
     *
     * @param maxLength the inclusive maximum length
     * @return immutable texts in deterministic length and base-seven order
     */
    @NotNull
    private static List<String> texts(final int maxLength) {
        final List<String> result = new ArrayList<>(19_608);
        int casesAtLength = 1;
        for (int length = 0; length <= maxLength; length++) {
            for (int value = 0; value < casesAtLength; value++) {
                int remainder = value;
                final char[] characters = new char[length];
                for (int index = 0; index < length; index++) {
                    characters[index] = ALPHABET[remainder % ALPHABET.length];
                    remainder /= ALPHABET.length;
                }
                result.add(new String(characters));
            }
            casesAtLength *= ALPHABET.length;
        }
        return List.copyOf(result);
    }

    /**
     * Adapts every non-virtual physical line to the continuation SPI once per table text.
     *
     * <p>Caching the adapters also lets each strategy compute its line-end marker once before every offset on that line
     * is compared, preserving the exhaustive table without repeating the reader's line-end scan.
     *
     * @param text the complete physical text
     * @param lines its line map
     * @return the physical-line adapters in source order
     */
    @NotNull
    private static TestLine[] physicalLines(@NotNull final String text, @NotNull final LineMap lines) {
        final int count = text.isEmpty() ? 0 : lines.lineOf(text.length() - 1) + 1;
        final TestLine[] result = new TestLine[count];
        for (int number = 0; number < count; number++) {
            final int start = lines.lineStart(number);
            final int contentEnd = lines.lineContentEnd(number);
            int indentEnd = start;
            while (indentEnd < contentEnd && (text.charAt(indentEnd) == ' ' || text.charAt(indentEnd) == '\t')) {
                indentEnd++;
            }
            result[number] = new TestLine(text, number, start, indentEnd, contentEnd, lines.lineEnd(number),
                    lines.lineEnd(number) == text.length());
        }
        return result;
    }

    /**
     * Escapes the small differential alphabet for actionable failure messages.
     *
     * @param text the text to render
     * @return a quoted single-line spelling
     */
    @NotNull
    private static String escaped(@NotNull final String text) {
        return '"' + text.replace("\\", "\\\\")
                .replace("\r", "\\r")
                .replace("\n", "\\n")
                .replace("\t", "\\t") + '"';
    }

    /**
     * Immutable physical-line adapter for exhaustive marker comparisons.
     *
     * @param text the complete source text
     * @param number the zero-based physical line number
     * @param start the line start
     * @param indentEnd the first non-indentation offset
     * @param contentEnd the offset before the terminator
     * @param end the offset after the terminator
     * @param last whether no physical text follows the line
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record TestLine(@NotNull String text, int number, int start, int indentEnd, int contentEnd, int end,
                            boolean last) implements PhysicalLine {

        /**
         * Returns the indentation width in UTF-16 units.
         *
         * @return the indentation width
         */
        @Override
        public int indentWidth() {
            return this.indentEnd - this.start;
        }

        /**
         * Reports whether the line contains no non-indentation content.
         *
         * @return {@code true} for a blank line
         */
        @Override
        public boolean isBlank() {
            return this.indentEnd == this.contentEnd;
        }

        /**
         * Reports whether no physical source text follows this line.
         *
         * @return {@code true} for the final physical line
         */
        @Override
        public boolean isLast() {
            return this.last;
        }
    }
}
