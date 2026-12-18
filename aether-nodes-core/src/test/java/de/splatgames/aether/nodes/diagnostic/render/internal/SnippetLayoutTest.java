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
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertTimeout;

/**
 * Verifies bounded source windows, non-crossing message rows and multi-line lane allocation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SnippetLayoutTest {

    @Test
    @DisplayName("message placement shares rows only when text and connectors do not cross")
    void placesMessagesWithoutCrossing() {
        assertAll(
                () -> assertThat(SnippetLayout.placeMessages(new int[]{10}, new int[]{3}))
                        .containsExactly(0),
                () -> assertThat(SnippetLayout.placeMessages(new int[]{10, 0}, new int[]{2, 2}))
                        .containsExactly(0, 0),
                () -> assertThat(SnippetLayout.placeMessages(new int[]{10, 8}, new int[]{5, 5}))
                        .containsExactly(0, 1),
                () -> assertThat(SnippetLayout.placeMessages(new int[]{10, 10}, new int[]{1, 1}))
                        .containsExactly(0, 1),
                () -> assertThat(SnippetLayout.placeMessages(new int[]{20, 10, 0}, new int[]{10, 15, 12}))
                        .containsExactly(0, 1, 2));
    }

    @Test
    @DisplayName("message placement scales linearly with row depth for stacked labels")
    void placesThousandsOfStackedMessagesWithinTheRowDepthBudget() {
        final int count = 4_000;
        final int[] starts = new int[count];
        final int[] widths = new int[count];
        java.util.Arrays.fill(widths, 1);

        final Duration bound = Duration.ofSeconds(System.getenv("CI") == null ? 3 : 60);
        assertTimeout(bound, () -> assertThat(SnippetLayout.placeMessages(starts, widths))
                .containsExactly(java.util.stream.IntStream.range(0, count).toArray()));
    }

    @Test
    @DisplayName("lane allocation uses three nested lanes rejects a fourth and reuses ended lanes")
    void allocatesMultiLineLanes() {
        assertAll(
                () -> assertThat(SnippetLayout.allocateLanes(
                        new int[]{0, 1, 2, 3}, new int[]{10, 9, 8, 7}, 3))
                        .containsExactly(0, 1, 2, -1),
                () -> assertThat(SnippetLayout.allocateLanes(
                        new int[]{0, 3, 1}, new int[]{2, 4, 2}, 2))
                        .containsExactly(0, 0, 1));
    }

    @Test
    @DisplayName("long ASCII source is windowed around its annotation with both fold markers")
    void windowsLongLine() {
        final String source = "a".repeat(200);
        final LineCells cells = LineCells.prepare(source, 0, source.length(), 4, GlyphSet.ASCII);
        final SnippetLayout layout = SnippetLayout.of(cells,
                List.of(new SnippetLayout.Annotation(150, 153, true, null)), 40, GlyphSet.ASCII);

        assertAll(
                () -> assertThat(layout.windowStart()).isEqualTo(135),
                () -> assertThat(layout.windowWidth()).isEqualTo(40),
                () -> assertThat(layout.foldedLeft()).isTrue(),
                () -> assertThat(layout.foldedRight()).isTrue(),
                () -> assertThat(layout.lineText()).isEqualTo("..." + "a".repeat(34) + "..."),
                () -> assertThat(layout.underline()).isEqualTo(" ".repeat(18) + "^^^"),
                () -> assertThat(layout.messageRows()).isEmpty());
    }

    @Test
    @DisplayName("the rightmost eligible label message is placed inline")
    void selectsInlineMessage() {
        final LineCells cells = LineCells.prepare("abcdef", 0, 6, 4, GlyphSet.ASCII);
        final SnippetLayout layout = SnippetLayout.of(cells, List.of(
                new SnippetLayout.Annotation(0, 2, false, "left"),
                new SnippetLayout.Annotation(4, 6, true, "right")), 40, GlyphSet.ASCII);

        assertAll(
                () -> assertThat(layout.underline()).isEqualTo("--  ^^") ,
                () -> assertThat(layout.inlineMessageColumn()).isEqualTo(4),
                () -> assertThat(layout.inlineMessage()).isEqualTo("right"),
                () -> assertThat(layout.messageRows()).containsExactly("left"));
    }

    @Test
    @DisplayName("the later identical annotation message receives the inline position")
    void selectsLaterIdenticalAnnotationForInlineMessage() {
        final LineCells cells = LineCells.prepare("abc", 0, 3, 4, GlyphSet.ASCII);
        final SnippetLayout layout = SnippetLayout.of(cells, List.of(
                new SnippetLayout.Annotation(0, 3, true, "a"),
                new SnippetLayout.Annotation(0, 3, false, "b")), 40, GlyphSet.ASCII);

        assertAll(
                () -> assertThat(layout.inlineMessage()).isEqualTo("b"),
                () -> assertThat(layout.messageRows()).containsExactly("a"));
    }

    @Test
    @DisplayName("wide message text keeps later messages at their requested display columns")
    void placesWideMessagesByDisplayColumn() {
        final LineCells cells = LineCells.prepare("abcdefghijkl", 0, 12, 4, GlyphSet.UNICODE);
        final SnippetLayout layout = SnippetLayout.of(cells, List.of(
                new SnippetLayout.Annotation(0, 1, true, "中"),
                new SnippetLayout.Annotation(10, 11, false, "right"),
                new SnippetLayout.Annotation(11, 12, false, null)), 40, GlyphSet.UNICODE);

        assertThat(layout.messageRows()).containsExactly("中" + " ".repeat(8) + "right");
        assertThat(layout.inlineMessage()).isEmpty();
    }

    @Test
    @DisplayName("focus-only ranges keep a marker exactly at the first retained content column")
    void keepsMarkerAtWindowStartAfterFold() {
        final String source = "a".repeat(200);
        final LineCells cells = LineCells.prepare(source, 0, source.length(), 4, GlyphSet.ASCII);
        final SnippetLayout.Annotation marker = new SnippetLayout.Annotation(96, 96, true, null);
        final SnippetLayout.Annotation focus = new SnippetLayout.Annotation(100, 180, true, null);

        final SnippetLayout layout = SnippetLayout.of(cells, List.of(marker), List.of(focus), 40, GlyphSet.ASCII);

        assertAll(
                () -> assertThat(layout.windowStart()).isEqualTo(96),
                () -> assertThat(layout.lineText()).startsWith("...").endsWith("..."),
                () -> assertThat(layout.underline()).isEqualTo("   ^"));
    }

    @Test
    @DisplayName("a one-column budget retains content and fold markers without negative substring lengths")
    void clampsTinyWindowContentToOneColumn() {
        final LineCells cells = LineCells.prepare("abcdef", 0, 6, 4, GlyphSet.ASCII);

        final SnippetLayout layout = SnippetLayout.of(cells,
                List.of(new SnippetLayout.Annotation(5, 6, true, null)), 1, GlyphSet.ASCII);

        assertAll(
                () -> assertThat(layout.windowStart()).isEqualTo(5),
                () -> assertThat(layout.lineText()).isEqualTo("...f"),
                () -> assertThat(layout.underline()).isEqualTo("   ^"));
    }

    @Test
    @DisplayName("empty annotations at the line end retain a one-column marker")
    void widensEmptyAnnotation() {
        final LineCells cells = LineCells.prepare("abc", 0, 3, 4, GlyphSet.ASCII);
        final SnippetLayout layout = SnippetLayout.of(cells,
                List.of(new SnippetLayout.Annotation(3, 3, true, null)), 40, GlyphSet.ASCII);

        assertThat(layout.underline()).isEqualTo("   ^");
    }
}
