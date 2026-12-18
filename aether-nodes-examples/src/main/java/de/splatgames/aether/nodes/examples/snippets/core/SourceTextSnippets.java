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

package de.splatgames.aether.nodes.examples.snippets.core;

import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.nodes.source.text.LineColumn;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.source.text.PositionEncoding;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;

/**
 * Supplies complete source-text examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SourceTextSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private SourceTextSnippets() {
    }

    /**
     * Formats a zero-based position as a one-based user-facing location.
     *
     * @return the location {@code input.calc:2:3}
     */
    @NotNull
    public static String location() {
        // @formatter:off
        // @start region="positions"
        final SourceText text = SourceText.of("input.calc", "1 +\n  * 2");
        final int offset = text.asString().indexOf('*');
        final LineColumn position = text.lines().lineColumn(offset, ColumnUnit.CODE_POINT);
        final String location = text.name() + ":" + (position.line() + 1) + ":" + (position.column() + 1);
        // "input.calc:2:3"
        return location;
        // @end
        // @formatter:on
    }

    /**
     * Extracts line contents independently of each line's terminator style.
     *
     * @return {@code ["alpha", "beta", "gamma", ""]}
     */
    @NotNull
    public static @Unmodifiable List<String> lineContents() {
        // @formatter:off
        // @start region="lineContents"
        final SourceText text = SourceText.of("list.txt", "alpha\r\nbeta\rgamma\n");
        final LineMap lines = text.lines();
        final List<String> contents = new ArrayList<>();
        for (int line = 0; line < lines.lineCount(); line++) {
            contents.add(text.slice(lines.lineStart(line), lines.lineContentEnd(line)));
        }
        // ["alpha", "beta", "gamma", ""]
        return List.copyOf(contents);
        // @end
        // @formatter:on
    }

    /**
     * Measures one end-of-line offset in every supported column unit.
     *
     * @return {@code {4, 3, 6, 3}}
     */
    @NotNull
    public static int[] columns() {
        // @formatter:off
        // @start region="columnUnits"
        final SourceText text = SourceText.of("emoji.txt", "a\uD83D\uDE00b");
        final LineMap lines = text.lines();
        final int offset = text.length();
        final int[] columns = {
                lines.column(offset, ColumnUnit.UTF16),
                lines.column(offset, ColumnUnit.CODE_POINT),
                lines.column(offset, ColumnUnit.UTF8),
                lines.column(offset, ColumnUnit.GRAPHEME)
        };
        // {4, 3, 6, 3}
        return columns;
        // @end
        // @formatter:on
    }

    /**
     * Negotiates UTF-8 positions and converts a protocol character value back to an offset.
     *
     * @return the round-tripped UTF-16 offset {@code 5}
     */
    public static int roundTrip() {
        // @formatter:off
        // @start region="positionEncoding"
        final PositionEncoding encoding = PositionEncoding.negotiate(
                List.of("utf-8", "utf-16"),
                EnumSet.of(PositionEncoding.UTF_8, PositionEncoding.UTF_16));
        final SourceText text = SourceText.of("words.txt", "gr\u00FC\u00DFe\nwelt");
        final LineMap lines = text.lines();
        final int character = lines.column(5, encoding.columnUnit());
        final int offset = lines.offsetOf(0, character, encoding.columnUnit());
        // character is 7 UTF-8 bytes; offset is 5 UTF-16 code units.
        return offset;
        // @end
        // @formatter:on
    }

    /**
     * Sorts packed ranges lexicographically without allocating comparator objects.
     *
     * @return the first sorted range, {@code [2, 3)}
     */
    @NotNull
    public static TextRange firstRange() {
        // @formatter:off
        // @start region="packedRanges"
        final long[] packed = {
                TextRange.pack(7, 9),
                TextRange.pack(2, 5),
                TextRange.pack(2, 3)
        };
        Arrays.sort(packed);
        // TextRange[start=2, end=3]
        return TextRange.unpack(packed[0]);
        // @end
        // @formatter:on
    }
}
