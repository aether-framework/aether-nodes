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

package de.splatgames.aether.nodes.diagnostic.render.internal;

import de.splatgames.aether.nodes.diagnostic.render.GlyphSet;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies prepared-line text and source, cell and string-index boundary maps.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LineCellsTest {

    @Test
    @DisplayName("tabs expand from accumulated columns and preserve untouched prefix mappings")
    void expandsTabs() {
        final LineCells leading = LineCells.prepare("\tkey = 1", 0, 8, 4, GlyphSet.UNICODE);
        final LineCells middle = LineCells.prepare("ab\tc", 0, 4, 4, GlyphSet.UNICODE);

        assertAll(
                () -> assertThat(leading.text()).isEqualTo("    key = 1"),
                () -> assertThat(leading.width()).isEqualTo(11),
                () -> assertThat(leading.columnAt(1)).isEqualTo(4),
                () -> assertThat(middle.text()).isEqualTo("ab  c"),
                () -> assertThat(middle.columnAt(2)).isEqualTo(2),
                () -> assertThat(middle.columnAt(3)).isEqualTo(4),
                () -> assertThat(middle.width()).isEqualTo(5));
    }

    @Test
    @DisplayName("wide characters and combining clusters map source offsets to display cells")
    void mapsUnicodeClusters() {
        final LineCells wide = LineCells.prepare("中文 = 1", 0, 6, 4, GlyphSet.UNICODE);
        final LineCells combining = LineCells.prepare("éx", 0, 3, 4, GlyphSet.UNICODE);

        assertAll(
                () -> assertThat(wide.width()).isEqualTo(8),
                () -> assertThat(wide.columnAt(0)).isZero(),
                () -> assertThat(wide.columnAt(1)).isEqualTo(2),
                () -> assertThat(wide.columnAt(2)).isEqualTo(4),
                () -> assertThat(wide.columnAt(3)).isEqualTo(5),
                () -> assertThat(combining.clusterCount()).isEqualTo(2),
                () -> assertThat(combining.columnAt(1)).isZero(),
                () -> assertThat(combining.endColumnAt(1)).isEqualTo(1),
                () -> assertThat(combining.columnAt(2)).isEqualTo(1));
    }

    @Test
    @DisplayName("offsets inside surrogate pairs snap left for starts and right for ends")
    void snapsInsideSurrogatePair() {
        final LineCells cells = LineCells.prepare("a😀b", 0, 4, 4, GlyphSet.UNICODE);

        assertAll(
                () -> assertThat(cells.columnAt(2)).isEqualTo(1),
                () -> assertThat(cells.endColumnAt(2)).isEqualTo(3),
                () -> assertThat(cells.columnAt(-10)).isZero(),
                () -> assertThat(cells.endColumnAt(99)).isEqualTo(4),
                () -> assertThat(cells.columnAt(4)).isEqualTo(4));
    }

    @Test
    @DisplayName("a range ending between surrogate units prepares the orphaned high surrogate as an escape")
    void preparesSplitSurrogateRange() {
        final LineCells high = LineCells.prepare("😀", 0, 1, 4, GlyphSet.UNICODE);
        final LineCells low = LineCells.prepare("😀", 1, 2, 4, GlyphSet.UNICODE);

        assertAll(
                () -> assertThat(high.text()).isEqualTo("<U+D83D>"),
                () -> assertThat(high.width()).isEqualTo(8),
                () -> assertThat(high.isEscaped(0)).isTrue(),
                () -> assertThat(low.text()).isEqualTo("<U+DE00>"),
                () -> assertThat(low.width()).isEqualTo(8),
                () -> assertThat(low.isEscaped(0)).isTrue());
    }

    @Test
    @DisplayName("column lookup round trips every cluster boundary")
    void roundTripsClusterBoundaries() {
        final LineCells cells = LineCells.prepare("a中é" + Character.toString(0x202E), 0, 5, 4, GlyphSet.UNICODE);

        for (int index = 0; index <= cells.clusterCount(); index++) {
            assertThat(cells.indexAtColumn(cells.columnOfCluster(index)))
                    .isEqualTo(cells.indexOfCluster(index));
        }
        assertAll(
                () -> assertThat(cells.indexAtColumn(-1)).isZero(),
                () -> assertThat(cells.indexAtColumn(cells.width())).isEqualTo(cells.text().length()),
                () -> assertThat(cells.indexAtColumn(Integer.MAX_VALUE)).isEqualTo(cells.text().length()));
    }

    @Test
    @DisplayName("escape flags distinguish bidi escapes from Unicode control pictures")
    void marksEscapedClusters() {
        final String source = "a" + Character.toString(0x202E) + "\u0000b";
        final LineCells unicode = LineCells.prepare(source, 0, 4, 4, GlyphSet.UNICODE);
        final LineCells ascii = LineCells.prepare(source, 0, 4, 4, GlyphSet.ASCII);

        assertAll(
                () -> assertThat(unicode.text()).isEqualTo("a<U+202E>␀b"),
                () -> assertThat(unicode.isEscaped(0)).isFalse(),
                () -> assertThat(unicode.isEscaped(1)).isTrue(),
                () -> assertThat(unicode.isEscaped(2)).isFalse(),
                () -> assertThat(ascii.text()).isEqualTo("a<U+202E><U+0000>b"),
                () -> assertThat(ascii.isEscaped(2)).isTrue());
    }

    @Test
    @DisplayName("simple ASCII lines expose direct maps and bounded summaries")
    void usesSimpleAsciiMaps() {
        final String text = "x".repeat(100_000);
        final LineCells cells = LineCells.prepare(text, 0, text.length(), 4, GlyphSet.UNICODE);

        assertAll(
                () -> assertThat(cells.width()).isEqualTo(100_000),
                () -> assertThat(cells.clusterCount()).isEqualTo(100_000),
                () -> assertThat(cells.columnAt(80_000)).isEqualTo(80_000),
                () -> assertThat(cells.indexAtColumn(90_000)).isEqualTo(90_000),
                () -> assertThat(cells.toString()).hasSizeLessThan(120));
    }

    @Test
    @DisplayName("cluster accessors reject indices outside their sentinel contracts")
    void rejectsInvalidClusterIndices() {
        final LineCells cells = LineCells.prepare("a", 0, 1, 4, GlyphSet.UNICODE);

        assertAll(
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> cells.offsetOfCluster(2)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> cells.columnOfCluster(-1)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> cells.indexOfCluster(2)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> cells.isEscaped(1)));
    }
}
