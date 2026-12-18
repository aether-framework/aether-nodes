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

package de.splatgames.aether.nodes.source.text;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies UTF-16, code-point, UTF-8 and grapheme column conversion edge cases.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LineMapColumnTest {

    @Test
    @DisplayName("columns inside a surrogate pair snap in every unit except UTF-16")
    void convertsSurrogatePairColumns() {
        final SourceText text = SourceText.of("pair", "a\uD801\uDC00b");

        assertAll(
                () -> assertThat(columns(text, ColumnUnit.UTF16)).containsExactly(0, 1, 2, 3, 4),
                () -> assertThat(columns(text, ColumnUnit.CODE_POINT)).containsExactly(0, 1, 1, 2, 3),
                () -> assertThat(columns(text, ColumnUnit.UTF8)).containsExactly(0, 1, 1, 5, 6),
                () -> assertThat(columns(text, ColumnUnit.GRAPHEME)).containsExactly(0, 1, 1, 2, 3),
                () -> assertThat(text.lines().lineColumn(2, ColumnUnit.UTF16))
                        .isEqualTo(new LineColumn(0, 2)),
                () -> assertThat(text.lines().lineColumn(2, ColumnUnit.CODE_POINT))
                        .isEqualTo(new LineColumn(0, 1)));
    }

    @Test
    @DisplayName("inverse columns clamp and snap around a surrogate pair")
    void convertsColumnsBackAroundSurrogatePair() {
        final LineMap lines = SourceText.of("pair", "a\uD801\uDC00b").lines();

        assertAll(
                () -> assertThat(offsets(lines, 6, ColumnUnit.UTF16)).containsExactly(0, 1, 1, 3, 4, 4, 4),
                () -> assertThat(offsets(lines, 6, ColumnUnit.CODE_POINT)).containsExactly(0, 1, 3, 4, 4, 4, 4),
                () -> assertThat(offsets(lines, 6, ColumnUnit.UTF8)).containsExactly(0, 1, 1, 1, 1, 3, 4),
                () -> assertThat(offsets(lines, 6, ColumnUnit.GRAPHEME)).containsExactly(0, 1, 3, 4, 4, 4, 4));
    }

    @Test
    @DisplayName("lone surrogates count as one code point and three UTF-8 bytes")
    void countsLoneSurrogates() {
        final SourceText high = SourceText.of("high", "\uD800x");
        final SourceText low = SourceText.of("low", "x\uDC00");
        final SourceText mixed = SourceText.of("mixed", "\uD800\uD800\uDC00");

        assertAll(
                () -> assertThat(high.lines().column(1, ColumnUnit.UTF8)).isEqualTo(3),
                () -> assertThat(high.lines().column(2, ColumnUnit.UTF8)).isEqualTo(4),
                () -> assertThat(low.lines().column(2, ColumnUnit.UTF8)).isEqualTo(4),
                () -> assertThat(mixed.lines().column(2, ColumnUnit.CODE_POINT)).isEqualTo(1),
                () -> assertThat(mixed.lines().column(2, ColumnUnit.UTF8)).isEqualTo(3),
                () -> assertThat(mixed.lines().column(3, ColumnUnit.CODE_POINT)).isEqualTo(2),
                () -> assertThat(mixed.lines().column(3, ColumnUnit.UTF8)).isEqualTo(7));
    }

    @Test
    @DisplayName("combining and emoji ZWJ clusters snap to complete cluster boundaries")
    void convertsCombiningAndZwjSequence() {
        final SourceText text = SourceText.of(
                "clusters", "e\u0301\uD83D\uDC68\u200D\uD83D\uDC69x");
        final LineMap lines = text.lines();

        assertAll(
                () -> assertThat(columns(text, ColumnUnit.GRAPHEME))
                        .containsExactly(0, 0, 1, 1, 1, 1, 1, 2, 3),
                () -> assertThat(columns(text, ColumnUnit.UTF8))
                        .containsExactly(0, 1, 3, 3, 7, 10, 10, 14, 15),
                () -> assertThat(columns(text, ColumnUnit.CODE_POINT))
                        .containsExactly(0, 1, 2, 2, 3, 4, 4, 5, 6),
                () -> assertThat(new int[]{
                        lines.offsetOf(0, 0, ColumnUnit.GRAPHEME),
                        lines.offsetOf(0, 1, ColumnUnit.GRAPHEME),
                        lines.offsetOf(0, 2, ColumnUnit.GRAPHEME),
                        lines.offsetOf(0, 3, ColumnUnit.GRAPHEME),
                        lines.offsetOf(0, 4, ColumnUnit.GRAPHEME)
                }).containsExactly(0, 2, 7, 8, 8),
                () -> assertThat(new int[]{
                        lines.offsetOf(0, 2, ColumnUnit.UTF8),
                        lines.offsetOf(0, 3, ColumnUnit.UTF8),
                        lines.offsetOf(0, 7, ColumnUnit.UTF8),
                        lines.offsetOf(0, 14, ColumnUnit.UTF8),
                        lines.offsetOf(0, 15, ColumnUnit.UTF8)
                }).containsExactly(1, 2, 4, 7, 8));
    }

    @Test
    @DisplayName("UTF-8 conversion handles one-, two-, three- and four-byte code points")
    void convertsAllUtf8Widths() {
        final SourceText text = SourceText.of("widths", "x\u00E9\u20AC\uD83D\uDE00y");
        final LineMap lines = text.lines();

        assertAll(
                () -> assertThat(columns(text, ColumnUnit.UTF8)).containsExactly(0, 1, 3, 6, 6, 10, 11),
                () -> assertThat(new int[]{
                        lines.offsetOf(0, 2, ColumnUnit.UTF8),
                        lines.offsetOf(0, 5, ColumnUnit.UTF8),
                        lines.offsetOf(0, 9, ColumnUnit.UTF8),
                        lines.offsetOf(0, 10, ColumnUnit.UTF8),
                        lines.offsetOf(0, 11, ColumnUnit.UTF8)
                }).containsExactly(1, 2, 3, 5, 6),
                () -> assertThat(lines.isAsciiLine(0)).isFalse());
    }

    @Test
    @DisplayName("regional indicators pair into flags from left to right")
    void segmentsRegionalIndicators() {
        final SourceText four = SourceText.of(
                "flags", "\uD83C\uDDE9\uD83C\uDDEA\uD83C\uDDEB\uD83C\uDDF7");
        final SourceText three = SourceText.of("flags", "\uD83C\uDDE9\uD83C\uDDEA\uD83C\uDDEB");

        assertAll(
                () -> assertThat(four.lines().column(8, ColumnUnit.GRAPHEME)).isEqualTo(2),
                () -> assertThat(four.lines().column(6, ColumnUnit.GRAPHEME)).isEqualTo(1),
                () -> assertThat(three.lines().column(6, ColumnUnit.GRAPHEME)).isEqualTo(2));
    }

    @Test
    @DisplayName("Hangul syllables and Indic conjuncts each form one grapheme")
    void segmentsUnicodeClusters() {
        final SourceText hangul = SourceText.of("hangul", "\u1100\u1161\u11A8");
        final SourceText indic = SourceText.of("indic", "\u0915\u094D\u0937");

        assertAll(
                () -> assertThat(hangul.lines().column(1, ColumnUnit.GRAPHEME)).isZero(),
                () -> assertThat(hangul.lines().column(2, ColumnUnit.GRAPHEME)).isZero(),
                () -> assertThat(hangul.lines().column(3, ColumnUnit.GRAPHEME)).isEqualTo(1),
                () -> assertThat(indic.lines().column(3, ColumnUnit.GRAPHEME)).isEqualTo(1));
    }

    @Test
    @DisplayName("a grapheme cluster never crosses a line terminator")
    void boundsGraphemesToLineContent() {
        final LineMap lines = SourceText.of("prepend", "\u0600\nx").lines();

        assertAll(
                () -> assertThat(lines.column(1, ColumnUnit.GRAPHEME)).isEqualTo(1),
                () -> assertThat(lines.lineColumn(3, ColumnUnit.GRAPHEME))
                        .isEqualTo(new LineColumn(1, 1)));
    }

    @Test
    @DisplayName("ASCII controls form separate graphemes")
    void segmentsAsciiControls() {
        final LineMap nul = SourceText.of("nul", "a\u0000b").lines();
        final LineMap tab = SourceText.of("tab", "\t\u0301").lines();

        assertAll(
                () -> assertThat(nul.column(3, ColumnUnit.GRAPHEME)).isEqualTo(3),
                () -> assertThat(tab.column(2, ColumnUnit.GRAPHEME)).isEqualTo(2));
    }

    @Test
    @DisplayName("inverse conversion clamps huge columns and lines without int overflow")
    void clampsNonNegativePositions() {
        final LineMap lines = SourceText.of("clamp", "ab\ncd").lines();

        assertAll(
                () -> assertThat(lines.offsetOf(1, Integer.MAX_VALUE, ColumnUnit.UTF16)).isEqualTo(5),
                () -> assertThat(lines.offsetOf(0, 99, ColumnUnit.UTF16)).isEqualTo(2),
                () -> assertThat(lines.offsetOf(7, 0, ColumnUnit.UTF16)).isEqualTo(5),
                () -> assertThat(lines.offsetOf(
                                Integer.MAX_VALUE, Integer.MAX_VALUE, ColumnUnit.GRAPHEME))
                        .isEqualTo(5));
    }

    @Test
    @DisplayName("negative inverse positions are rejected in line then column order")
    void rejectsNegativePositions() {
        final LineMap lines = SourceText.of("n", "abc").lines();

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> lines.offsetOf(-1, 0, ColumnUnit.UTF16))
                        .withMessage("line must not be negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> lines.offsetOf(0, -1, ColumnUnit.UTF16))
                        .withMessage("column must not be negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> lines.offsetOf(-1, -1, ColumnUnit.UTF16))
                        .withMessage("line must not be negative: -1"));
    }

    @Test
    @DisplayName("null conversion arguments are rejected before numeric bounds")
    void rejectsNullConversionArguments() {
        final LineMap lines = SourceText.of("n", "abc").lines();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> lines.column(-1, null))
                        .withMessage("unit"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> lines.lineColumn(-1, null))
                        .withMessage("unit"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> lines.offsetOf(-1, -1, null))
                        .withMessage("unit"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> lines.offsetOf(null, ColumnUnit.UTF16))
                        .withMessage("position"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> lines.offsetOf(new LineColumn(0, 0), null))
                        .withMessage("unit"));
    }

    @Test
    @DisplayName("an offset inside CRLF clamps to the preceding content end in every unit")
    void clampsCrLfInterior() {
        final LineMap lines = SourceText.of("crlf", "a\r\nb").lines();

        assertAll(
                () -> assertThat(lines.lineOf(2)).isZero(),
                () -> assertThat(lines.column(2, ColumnUnit.UTF16)).isEqualTo(1),
                () -> assertThat(lines.column(2, ColumnUnit.CODE_POINT)).isEqualTo(1),
                () -> assertThat(lines.column(2, ColumnUnit.UTF8)).isEqualTo(1),
                () -> assertThat(lines.column(2, ColumnUnit.GRAPHEME)).isEqualTo(1),
                () -> assertThat(lines.offsetOf(0, 2, ColumnUnit.UTF16)).isEqualTo(1),
                () -> assertThat(lines.offsetOf(1, 0, ColumnUnit.UTF16)).isEqualTo(3),
                () -> assertThat(lines.offsetOf(2, 0, ColumnUnit.UTF16)).isEqualTo(4));
    }

    @Test
    @DisplayName("the documented emoji columns are 4 UTF-16, 3 code points, 6 UTF-8 and 3 graphemes")
    void measuresDocumentedEmojiColumns() {
        final LineMap lines = SourceText.of("emoji.txt", "a\uD83D\uDE00b").lines();

        assertThat(new int[]{
                lines.column(4, ColumnUnit.UTF16),
                lines.column(4, ColumnUnit.CODE_POINT),
                lines.column(4, ColumnUnit.UTF8),
                lines.column(4, ColumnUnit.GRAPHEME)
        }).containsExactly(4, 3, 6, 3);
    }

    @Test
    @DisplayName("inverse UTF-16 positions inside surrogate pairs snap to the pair start")
    void snapsInverseUtf16PositionsInsideSurrogatePairs() {
        final LineMap lines = SourceText.of("pair", "a𐐀b").lines();

        assertThat(lines.offsetOf(lines.lineColumn(2, ColumnUnit.UTF16), ColumnUnit.UTF16)).isEqualTo(1);
    }

    @Test
    @Tag("large-memory")
    @DisplayName("UTF-8 columns saturate (needs about 3 GiB heap; runs only with -Daether.test.largeMemory=true)")
    void utf8ColumnSaturates() {
        Assumptions.assumeTrue(Boolean.getBoolean("aether.test.largeMemory"));
        Assumptions.assumeTrue(Runtime.getRuntime().maxMemory() >= 3L << 30);
        final String value = "\u20AC".repeat(715_827_883);
        final LineMap lines = SourceText.of("large", value).lines();

        assertAll(
                () -> assertThat(lines.column(value.length(), ColumnUnit.UTF8))
                        .isEqualTo(Integer.MAX_VALUE),
                () -> assertThat(lines.column(715_827_882, ColumnUnit.UTF8))
                        .isEqualTo(2_147_483_646),
                () -> assertThat(lines.offsetOf(0, Integer.MAX_VALUE, ColumnUnit.UTF8))
                        .isEqualTo(715_827_882));
    }

    @NotNull
    private static int[] columns(@NotNull final SourceText text, @NotNull final ColumnUnit unit) {
        final int[] result = new int[text.length() + 1];
        for (int offset = 0; offset <= text.length(); offset++) {
            result[offset] = text.lines().column(offset, unit);
        }
        return result;
    }

    @NotNull
    private static int[] offsets(@NotNull final LineMap lines, final int maximumColumn,
                                 @NotNull final ColumnUnit unit) {
        final int[] result = new int[maximumColumn + 1];
        for (int column = 0; column <= maximumColumn; column++) {
            result[column] = lines.offsetOf(0, column, unit);
        }
        return result;
    }
}
