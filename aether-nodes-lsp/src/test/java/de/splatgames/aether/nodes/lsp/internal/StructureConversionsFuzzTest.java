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
package de.splatgames.aether.nodes.lsp.internal;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.structure.FoldingKind;
import de.splatgames.aether.nodes.ide.structure.FoldingRange;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.ClientCapabilities;
import de.splatgames.aether.nodes.lsp.convert.PositionConverter;
import de.splatgames.aether.nodes.lsp.protocol.structure.LspFoldingRange;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes folding conversion across mixed line terminators and arbitrary in-bounds ranges.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StructureConversionsFuzzTest {

    /**
     * Maximum source units derived from one fuzz input.
     */
    private static final int MAX_TEXT_LENGTH = 512;

    /**
     * Maximum number of fold ranges derived from one fuzz input.
     */
    private static final int MAX_RANGES = 16;

    /**
     * Client that accepts only whole-line folding ranges.
     */
    @NotNull
    private static final ClientCapabilities LINE_ONLY = ClientCapabilities.of(JsonFields.requireObject(Json.parse(
            "{\"textDocument\":{\"foldingRange\":{\"lineFoldingOnly\":true}}}")));

    @FuzzTest
    @SuppressWarnings("ReferenceEquality")
    void foldingStaysValid(@NotNull final byte @NotNull [] data) {
        final String text = text(data);
        final PositionConverter positions = PositionConverter.of(SourceText.of("fuzz", text));
        final List<FoldingRange> ranges = ranges(data, text.length());

        verify(StructureConversions.foldingRanges(ranges, positions, LINE_ONLY, Cancellation.NONE),
                positions, ranges.size(), true);
        verify(StructureConversions.foldingRanges(
                ranges, positions, ClientCapabilities.empty(), Cancellation.NONE),
                positions, ranges.size(), false);
    }

    /**
     * Derives bounded text over ordinary characters, white space and all supported line terminators.
     *
     * @param data fuzz bytes
     * @return bounded source text
     */
    @NotNull
    private static String text(@NotNull final byte @NotNull [] data) {
        final int length = Math.min(data.length, MAX_TEXT_LENGTH);
        final StringBuilder result = new StringBuilder(length);
        for (int index = 0; index < length; index++) {
            final char value = switch (Byte.toUnsignedInt(data[index]) % 6) {
                case 0 -> 'a';
                case 1 -> ' ';
                case 2 -> '\n';
                case 3 -> '\r';
                case 4 -> '{';
                default -> '}';
            };
            result.append(value);
        }
        return result.toString();
    }

    /**
     * Derives, sorts and deduplicates up to sixteen in-bounds half-open fold ranges.
     *
     * @param data fuzz bytes
     * @param textLength derived text length
     * @return ranges in IDE normalization order
     */
    @NotNull
    private static List<FoldingRange> ranges(@NotNull final byte @NotNull [] data,
            final int textLength) {
        final List<FoldingRange> values = new ArrayList<>();
        final int pairCount = Math.min(data.length / 2, MAX_RANGES);
        for (int index = 0; index < pairCount; index++) {
            final int start = Byte.toUnsignedInt(data[index * 2]) % (textLength + 1);
            final int length = Byte.toUnsignedInt(data[index * 2 + 1]) % (textLength - start + 1);
            final int end = start + length;
            final FoldingRange range = new FoldingRange(start, end, FoldingKind.OTHER, null);
            if (!values.contains(range)) {
                values.add(range);
            }
        }
        values.sort(Comparator.comparingInt(FoldingRange::start)
                .thenComparing(Comparator.comparingInt(FoldingRange::end).reversed()));
        return List.copyOf(values);
    }

    /**
     * Checks line bounds, ordering, mode shape and output-size invariants.
     *
     * @param ranges converted protocol ranges
     * @param positions source positions
     * @param inputSize normalized input range count
     * @param lineOnly whether whole-line output was requested
     */
    private static void verify(@NotNull final List<LspFoldingRange> ranges,
            @NotNull final PositionConverter positions,
            final int inputSize,
            final boolean lineOnly) {
        assertThat(ranges).hasSizeLessThanOrEqualTo(inputSize);
        int previousLine = -1;
        int previousCharacter = -1;
        for (final LspFoldingRange range : ranges) {
            assertThat(range.startLine()).isLessThan(range.endLine());
            assertThat(range.endLine()).isLessThan(positions.text().lines().lineCount());
            final int character = range.startCharacter() == null ? -1 : range.startCharacter();
            assertThat(range.startLine() > previousLine
                    || range.startLine() == previousLine && character >= previousCharacter).isTrue();
            if (lineOnly) {
                assertThat(range.startLine()).isGreaterThan(previousLine);
                assertThat(range.startCharacter()).isNull();
                assertThat(range.endCharacter()).isNull();
            }
            previousLine = range.startLine();
            previousCharacter = character;
        }
    }
}
