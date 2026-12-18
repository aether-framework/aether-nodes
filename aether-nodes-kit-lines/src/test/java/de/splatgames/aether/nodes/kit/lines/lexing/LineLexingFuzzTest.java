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

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.lines.BackslashContinuation;
import de.splatgames.aether.nodes.kit.lines.LineLimits;
import de.splatgames.aether.nodes.kit.lines.PhysicalLine;
import de.splatgames.aether.nodes.kit.lines.shape.CommentSyntax;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Fuzzes the forward lexer marker scan against line-end marker detection and logical text assembly.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LineLexingFuzzTest {

    /**
     * Maximum number of decoded text atoms in one input.
     */
    private static final int MAX_ATOMS = 256;

    /**
     * Alphabet shared with logical-text fuzzing, including a surrogate pair.
     */
    private static final String[] ALPHABET = {
            "a", " ", "\t", "\\", "#", ";", "=", "[", "]", "\"", "\r", "\n", "😀"
    };

    /**
     * Classpath directory containing committed replay seeds.
     */
    private static final String SEED_RESOURCE_DIRECTORY = "LineLexingFuzzTestInputs/agreesWithReader/";

    @FuzzTest
    @DisplayName("agrees with physical-line marker detection and logical text on arbitrary bounded input")
    void agreesWithReader(@NotNull final byte[] data) {
        verify(decode(data));
    }

    @Test
    @DisplayName("committed fuzz seeds reach empty, parity, whitespace and dangling-marker shapes")
    void seedRecipesReachExpectedShapes() {
        final Input empty = decode(readSeed("empty"));
        final Input oddRun = decode(readSeed("odd-run"));
        final Input whitespace = decode(readSeed("whitespace-marker"));
        final Input dangling = decode(readSeed("dangling-crlf"));

        assertThat(empty.text()).isEmpty();
        assertThat(LineLexing.continuationLength(oddRun.text(), 1, oddRun.markerStrategy())).isZero();
        assertThat(LineLexing.continuationLength(whitespace.text(), 1, whitespace.markerStrategy())).isEqualTo(3);
        assertThat(LineLexing.continuationLength(dangling.text(), 1, dangling.markerStrategy())).isEqualTo(1);
        verify(empty);
        verify(oddRun);
        verify(whitespace);
        verify(dangling);
    }

    /**
     * Reads one committed Jazzer replay seed from the matching classpath resource.
     *
     * @param name the seed file name below {@link #SEED_RESOURCE_DIRECTORY}
     * @return the exact committed seed bytes
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws AssertionError if the resource is absent or cannot be read
     */
    @NotNull
    private static byte[] readSeed(@NotNull final String name) {
        final String path = SEED_RESOURCE_DIRECTORY + Objects.requireNonNull(name, "name");
        final InputStream resource = LineLexingFuzzTest.class.getResourceAsStream(path);
        if (resource == null) {
            throw new AssertionError("missing fuzz seed: " + path);
        }
        try (resource) {
            return resource.readAllBytes();
        } catch (final IOException exception) {
            throw new AssertionError("cannot read fuzz seed: " + path, exception);
        }
    }

    /**
     * Checks marker equivalence at every offset and compares both lexing routes.
     *
     * @param input the decoded fuzz input
     */
    private static void verify(@NotNull final Input input) {
        final String text = input.text();
        final LineMap lines = SourceText.of("fuzz.lines", text).lines();
        for (int offset = 0; offset <= text.length(); offset++) {
            final int measured = LineLexing.continuationLength(text, offset, input.markerStrategy());
            final TestLine line = offset < text.length() ? physicalLine(text, lines, offset) : null;
            final int marker = line == null
                    ? BackslashContinuation.NO_MARKER
                    : input.markerStrategy().markerStart(line);
            if ((measured > 0) != (marker == offset)) {
                fail("forward marker decision differs from the physical-line strategy");
            }
            if (measured > 0) {
                final int expectedLength = line.contentEnd() - offset
                        + (line.end() < text.length() ? lines.terminatorLength(line.number()) : 0);
                if (measured != expectedLength) {
                    fail("forward marker extent differs from the physical-line strategy");
                }
            }
        }

        final SourceUnit unit = LexingTestSupport.unit(text);
        final TokenBuffer tokens = Tokenizer.tokenize(unit, LexingTestSupport.VOCABULARY,
                LexingTestSupport.continuationLexer(input.routeStrategy()));
        final StringBuilder lossless = new StringBuilder(text.length());
        for (int index = 0; index < tokens.size(); index++) {
            final LexingTestSupport.TestKind kind = LexingTestSupport.KINDS.require(tokens.kind(index));
            if (kind == LexingTestSupport.TestKind.EOF) {
                continue;
            }
            if (kind == LexingTestSupport.TestKind.CONT) {
                final String markerText = tokens.text(index);
                if (!markerText.isEmpty()) {
                    final char last = markerText.charAt(markerText.length() - 1);
                    if (last == '\r' || last == '\n') {
                        lossless.append(input.routeStrategy().joiner());
                    }
                }
            } else {
                lossless.append(tokens.text(index));
            }
        }
        final LogicalText logical = LogicalText.of(unit, input.routeStrategy(), LineLimits.defaults(),
                Diagnostics.create());
        if (!lossless.toString().equals(logical.text())) {
            fail("lossless continuation replacement differs from logical text assembly");
        }
    }

    /**
     * Decodes strategy flags and bounded text atoms from a fuzzer input.
     *
     * @param data the fuzzer bytes
     * @return the decoded input
     */
    @NotNull
    private static Input decode(@NotNull final byte[] data) {
        final int flags = data.length == 0 ? 0 : Byte.toUnsignedInt(data[0]);
        final BackslashContinuation.Run run = (flags & 1) == 0
                ? BackslashContinuation.Run.ODD : BackslashContinuation.Run.ANY;
        final BackslashContinuation.TrailingWhitespace trailing = (flags & 2) == 0
                ? BackslashContinuation.TrailingWhitespace.NOT_A_MARKER
                : BackslashContinuation.TrailingWhitespace.MARKER_WITH_WARNING;
        final String joiner = (flags & 8) == 0 ? "" : " ";
        final BackslashContinuation route = BackslashContinuation.builder()
                .backslashRun(run)
                .trailingWhitespace(trailing)
                .joiner(joiner)
                .build();
        final BackslashContinuation marker;
        if ((flags & 4) == 0) {
            marker = route;
        } else {
            marker = route.toBuilder()
                    .skipCommentLines(CommentSyntax.lineComments("#"))
                    .markerOnCommentLines(false)
                    .build();
        }
        final StringBuilder text = new StringBuilder(Math.min(MAX_ATOMS, Math.max(0, data.length - 1)));
        final int end = Math.min(data.length, MAX_ATOMS + 1);
        for (int index = 1; index < end; index++) {
            text.append(ALPHABET[Byte.toUnsignedInt(data[index]) % ALPHABET.length]);
        }
        return new Input(marker, route, text.toString());
    }

    /**
     * Adapts the physical line containing an offset to the continuation SPI.
     *
     * @param text the complete physical text
     * @param lines its physical line map
     * @param offset an offset within the text
     * @return the containing line
     */
    @NotNull
    private static TestLine physicalLine(@NotNull final String text, @NotNull final LineMap lines, final int offset) {
        final int number = lines.lineOf(offset);
        final int start = lines.lineStart(number);
        final int contentEnd = lines.lineContentEnd(number);
        int indentEnd = start;
        while (indentEnd < contentEnd && (text.charAt(indentEnd) == ' ' || text.charAt(indentEnd) == '\t')) {
            indentEnd++;
        }
        return new TestLine(text, number, start, indentEnd, contentEnd, lines.lineEnd(number),
                lines.lineEnd(number) == text.length());
    }

    /**
     * Holds the comment-aware marker strategy, route-compatible strategy and physical text.
     *
     * @param markerStrategy the strategy used for marker-equivalence checks
     * @param routeStrategy the strategy without skipped comments used by both lexing routes
     * @param text the bounded physical source text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Input(@NotNull BackslashContinuation markerStrategy,
                         @NotNull BackslashContinuation routeStrategy,
                         @NotNull String text) {
    }

    /**
     * Immutable physical-line adapter for marker checks.
     *
     * @param text the complete source text
     * @param number the zero-based line number
     * @param start the line start
     * @param indentEnd the first non-indentation offset
     * @param contentEnd the offset before the terminator
     * @param end the offset after the terminator
     * @param last whether no physical text follows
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
         * Reports whether the line has no non-indentation content.
         *
         * @return {@code true} for a blank line
         */
        @Override
        public boolean isBlank() {
            return this.indentEnd == this.contentEnd;
        }

        /**
         * Reports whether no physical source text follows the line.
         *
         * @return {@code true} for the last physical line
         */
        @Override
        public boolean isLast() {
            return this.last;
        }
    }
}
