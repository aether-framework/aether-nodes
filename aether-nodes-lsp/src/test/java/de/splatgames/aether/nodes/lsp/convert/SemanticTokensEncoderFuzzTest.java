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
package de.splatgames.aether.nodes.lsp.convert;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.ide.highlight.HighlightKind;
import de.splatgames.aether.nodes.ide.highlight.HighlightLegend;
import de.splatgames.aether.nodes.ide.highlight.HighlightToken;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes semantic-token line splitting over ASCII, astral text and every supported line terminator.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SemanticTokensEncoderFuzzTest {

    /**
     * UTF-16 fragments selected by input bytes.
     */
    @NotNull
    private static final String[] ALPHABET = {"a", "b", "\r", "\n", "😀", "x", " ", "z"};

    /**
     * Maximum number of input bytes decoded into text.
     */
    private static final int MAX_INPUT_BYTES = 128;

    @FuzzTest
    @DisplayName("encoded pieces stay on line content and cover exactly non-terminator token text")
    void encodedPiecesPreserveCoverage(@NotNull final byte[] data) {
        Objects.requireNonNull(data, "data");
        final int inputLength = Math.min(data.length, MAX_INPUT_BYTES);
        final StringBuilder builder = new StringBuilder(inputLength);
        for (int index = 0; index < inputLength; index++) {
            builder.append(ALPHABET[Byte.toUnsignedInt(data[index]) & 7]);
        }
        final SourceText text = SourceText.of("fuzz", builder.toString());
        final List<HighlightToken> tokens = tokens(text.length(), data, inputLength);

        final int[] encoded = SemanticTokensEncoder.encode(tokens, text, HighlightLegend.standard());

        assertThat(encoded.length % 5).isZero();
        final boolean[] expected = expectedCoverage(text, tokens);
        final boolean[] actual = decodedCoverage(text, encoded);
        assertThat(actual).containsExactly(expected);
    }

    /**
     * Partitions the text into sorted, non-overlapping ranges with byte-selected gaps and lengths.
     *
     * @param length text length in UTF-16 units
     * @param data fuzz input controlling the partition
     * @param consumed bytes already used for text
     * @return sorted token ranges
     */
    @NotNull
    private static List<HighlightToken> tokens(final int length, @NotNull final byte @NotNull [] data,
                                                final int consumed) {
        final ArrayList<HighlightToken> tokens = new ArrayList<>();
        int cursor = 0;
        int choice = consumed;
        while (cursor < length) {
            final int skip = value(data, choice++) % 3;
            cursor = Math.min(length, cursor + skip);
            final int width = value(data, choice++) % 9;
            final int end = Math.min(length, cursor + width);
            tokens.add(new HighlightToken(cursor, end, HighlightKind.COMMENT, 0));
            cursor = end == cursor ? Math.min(length, cursor + 1) : end;
        }
        return List.copyOf(tokens);
    }

    /**
     * Reads one deterministic unsigned choice, including after the input is exhausted.
     *
     * @param data fuzz input
     * @param index logical choice index
     * @return a value in {@code [0, 255]}
     */
    private static int value(@NotNull final byte @NotNull [] data, final int index) {
        return data.length == 0 ? index : Byte.toUnsignedInt(data[index % data.length]);
    }

    /**
     * Marks every token-covered code unit except CR and LF terminator units.
     *
     * @param text decoded source text
     * @param tokens generated non-overlapping ranges
     * @return literal coverage bitmap
     */
    private static boolean @NotNull [] expectedCoverage(@NotNull final SourceText text,
                                                         @NotNull final List<HighlightToken> tokens) {
        final boolean[] covered = new boolean[text.length()];
        for (final HighlightToken token : tokens) {
            for (int offset = token.start(); offset < token.end(); offset++) {
                final char unit = text.charAt(offset);
                covered[offset] = unit != '\r' && unit != '\n';
            }
        }
        return covered;
    }

    /**
     * Decodes relative tuples and validates every piece against its line content.
     *
     * @param text decoded source text
     * @param encoded relative semantic-token data
     * @return coverage bitmap of emitted pieces
     */
    private static boolean @NotNull [] decodedCoverage(@NotNull final SourceText text,
                                                        @NotNull final int @NotNull [] encoded) {
        final boolean[] covered = new boolean[text.length()];
        final LineMap lines = text.lines();
        int previousLine = 0;
        int previousCharacter = 0;
        int previousEnd = -1;
        for (int index = 0; index < encoded.length; index += 5) {
            final int line = previousLine + encoded[index];
            final int character = encoded[index] == 0
                    ? previousCharacter + encoded[index + 1] : encoded[index + 1];
            final int start = lines.lineStart(line) + character;
            final int end = start + encoded[index + 2];
            assertThat(encoded[index + 2]).isPositive();
            assertThat(start).isGreaterThan(previousEnd);
            assertThat(end).isLessThanOrEqualTo(lines.lineContentEnd(line));
            for (int offset = start; offset < end; offset++) {
                assertThat(covered[offset]).isFalse();
                covered[offset] = true;
            }
            previousLine = line;
            previousCharacter = character;
            previousEnd = end - 1;
        }
        return covered;
    }
}
