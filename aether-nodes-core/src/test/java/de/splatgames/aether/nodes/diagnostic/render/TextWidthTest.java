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

package de.splatgames.aether.nodes.diagnostic.render;

import de.splatgames.aether.nodes.diagnostic.render.internal.TextSanitizer;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies grapheme display-width classification and argument contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TextWidthTest {

    @ParameterizedTest(name = "{0} uses width {4}")
    @MethodSource("clusterCases")
    @DisplayName("cluster rules cover controls marks emoji wide text and escapes")
    void measuresClusters(@NotNull final String name, @NotNull final String text,
                          @NotNull final GlyphSet glyphs, final int column, final int expected) {
        assertThat(TextWidth.clusterWidth(text, 0, text.length(), column, 4, glyphs)).isEqualTo(expected);
    }

    @ParameterizedTest
    @MethodSource("tabLines")
    @DisplayName("tab stops depend on the accumulated display column")
    void measuresTabStops(final int tabWidth, final int expected) {
        assertThat(TextWidth.displayWidth("\tkey = 1", 0, 8, tabWidth)).isEqualTo(expected);
    }

    @Test
    @DisplayName("display width handles tabs wide characters and empty terminal ranges")
    void measuresCompleteRanges() {
        assertAll(
                () -> assertThat(TextWidth.displayWidth("ab\tc", 0, 4, 4)).isEqualTo(5),
                () -> assertThat(TextWidth.displayWidth("中文 = 1", 0, 6, 4)).isEqualTo(8),
                () -> assertThat(TextWidth.displayWidth("abc", 3, 3, 4)).isZero());
    }

    @Test
    @DisplayName("ranges ending or starting between surrogate code units expose the orphaned unit")
    void measuresSplitSurrogateRanges() {
        final String pair = "😀";

        assertAll(
                () -> assertThat(TextWidth.displayWidth(pair, 0, 1, 4)).isEqualTo(8),
                () -> assertThat(TextWidth.displayWidth(pair, 1, 2, 4)).isEqualTo(8),
                () -> assertThat(TextWidth.clusterWidth(pair, 0, 1, 0, 4)).isEqualTo(8),
                () -> assertThat(TextWidth.clusterWidth(pair, 1, 2, 0, 4)).isEqualTo(8),
                () -> assertThat(TextWidth.displayWidth(pair, 0, 2, 4)).isEqualTo(2));
    }

    @Test
    @DisplayName("escape classification covers controls formats noncharacters and invalid integers")
    void classifiesEscapes() {
        assertAll(
                () -> assertThat(TextWidth.requiresEscape(0x41)).isFalse(),
                () -> assertThat(TextWidth.requiresEscape(0x07)).isFalse(),
                () -> assertThat(TextWidth.requiresEscape(0x85)).isTrue(),
                () -> assertThat(TextWidth.requiresEscape(0xD800)).isTrue(),
                () -> assertThat(TextWidth.requiresEscape(0x200B)).isTrue(),
                () -> assertThat(TextWidth.requiresEscape(0x200D)).isTrue(),
                () -> assertThat(TextWidth.requiresEscape(0xFE0F)).isFalse(),
                () -> assertThat(TextWidth.requiresEscape(0xFDD0)).isTrue(),
                () -> assertThat(TextWidth.requiresEscape(0xFFFE)).isTrue(),
                () -> assertThat(TextWidth.requiresEscape(0x1FFFF)).isTrue(),
                () -> assertThat(TextWidth.requiresEscape(0x2028)).isTrue(),
                () -> assertThat(TextWidth.requiresEscape(0x110000)).isFalse(),
                () -> assertThat(TextWidth.requiresEscape(-1)).isFalse());
    }

    @Test
    @DisplayName("wide classification uses Unicode 16 range boundaries")
    void classifiesWideRanges() {
        final int[] wide = {0x1100, 0x115F, 0x231A, 0x232A, 0x2E80, 0x303E, 0x3041, 0x30FF,
                0x4E2D, 0xAC00, 0xD7A3, 0xFF01, 0xFFE6, 0x17000, 0x1F004, 0x1F600,
                0x20000, 0x2FFFD, 0x30000, 0x3FFFD};
        final int[] narrow = {0x10FF, 0x1160, 0x2319, 0x232B, 0x2764, 0xA4CF, 0x2FFFE, 0x3FFFE, 0x110000};

        for (final int value : wide) {
            assertThat(TextWidth.isWide(value)).isTrue();
        }
        for (final int value : narrow) {
            assertThat(TextWidth.isWide(value)).isFalse();
        }
        assertThat(TextWidth.unicodeVersion()).isEqualTo("16.0");
    }

    @Test
    @DisplayName("invalid ranges tab widths and null arguments are rejected")
    void rejectsApiMisuse() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> TextWidth.displayWidth("x", 0, 1, 0))
                        .withMessageContaining("tabWidth"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> TextWidth.displayWidth("x", 0, 1, 17))
                        .withMessageContaining("tabWidth"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> TextWidth.displayWidth("x", -1, 1, 4)),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> TextWidth.displayWidth("x", 0, 2, 4)),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> TextWidth.displayWidth("x", 1, 0, 4)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> TextWidth.displayWidth(null, 0, 0, 4))
                        .withMessage("text"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> TextWidth.displayWidth("", 0, 0, 4, null))
                        .withMessage("glyphs"));
    }

    @Test
    @DisplayName("whole-range width equals the literal sum of cluster widths")
    void agreesWithClusterSum() {
        final String text = "a\té中👨‍👩‍👧" + Character.toString(0x202E);
        final int[] starts = TextSanitizer.clusterStarts(text, 0, text.length());
        int sum = 0;
        for (int index = 0; index + 1 < starts.length; index++) {
            sum += TextWidth.clusterWidth(text, starts[index], starts[index + 1], sum, 4);
        }

        assertThat(TextWidth.displayWidth(text, 0, text.length(), 4)).isEqualTo(sum);
    }

    @NotNull
    private static Stream<Arguments> clusterCases() {
        return Stream.of(
                Arguments.of("empty", "", GlyphSet.UNICODE, 0, 0),
                Arguments.of("tab at zero", "\t", GlyphSet.UNICODE, 0, 4),
                Arguments.of("tab after two", "\t", GlyphSet.UNICODE, 2, 2),
                Arguments.of("plain", "a", GlyphSet.UNICODE, 0, 1),
                Arguments.of("combining", "é", GlyphSet.UNICODE, 0, 1),
                Arguments.of("orphan mark unicode", "́", GlyphSet.UNICODE, 0, 1),
                Arguments.of("orphan mark ascii", "́", GlyphSet.ASCII, 0, 8),
                Arguments.of("nul unicode", "\u0000", GlyphSet.UNICODE, 0, 1),
                Arguments.of("nul ascii", "\u0000", GlyphSet.ASCII, 0, 8),
                Arguments.of("del unicode", "\u007F", GlyphSet.UNICODE, 0, 1),
                Arguments.of("del ascii", "\u007F", GlyphSet.ASCII, 0, 8),
                Arguments.of("bidi escape", Character.toString(0x202E), GlyphSet.UNICODE, 0, 8),
                Arguments.of("lone high surrogate", "\uD83D", GlyphSet.UNICODE, 0, 8),
                Arguments.of("lone low surrogate", "\uDE00", GlyphSet.UNICODE, 0, 8),
                Arguments.of("wide", "中", GlyphSet.UNICODE, 0, 2),
                Arguments.of("heart text", "❤", GlyphSet.UNICODE, 0, 1),
                Arguments.of("heart emoji", "❤️", GlyphSet.UNICODE, 0, 2),
                Arguments.of("family emoji", "👨‍👩‍👧", GlyphSet.UNICODE, 0, 2),
                Arguments.of("regional-indicator pair", "🇩🇪", GlyphSet.UNICODE, 0, 2),
                Arguments.of("emoji tag sequence", "🏴󠁧󠁢󠁳󠁣"
                        + "󠁴󠁿", GlyphSet.UNICODE, 0, 2));
    }

    @NotNull
    private static Stream<Arguments> tabLines() {
        return Stream.of(
                Arguments.of(1, 8),
                Arguments.of(4, 11),
                Arguments.of(8, 15));
    }
}
