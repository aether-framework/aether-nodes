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

import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests UTF-16 LSP position conversion and clamping.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PositionConverterTest {

    @Test
    @DisplayName("surrogate, CRLF and past-end positions follow line-map semantics")
    void convertsUtf16Positions() {
        final PositionConverter converter = PositionConverter.of(SourceText.of("x", "a𐐀b\r\nxy"));

        assertAll(
                () -> assertThat(converter.toOffset(new LspPosition(0, 2))).isEqualTo(1),
                () -> assertThat(converter.toOffset(new LspPosition(0, 3))).isEqualTo(3),
                () -> assertThat(converter.toOffset(new LspPosition(0, 100))).isEqualTo(4),
                () -> assertThat(converter.toOffset(new LspPosition(99, 0))).isEqualTo(8),
                () -> assertThat(converter.toOffset(new LspPosition(1, 1))).isEqualTo(7),
                () -> assertThat(converter.toPosition(5)).isEqualTo(new LspPosition(0, 4)),
                () -> assertThat(converter.toPosition(4)).isEqualTo(new LspPosition(0, 4)),
                () -> assertThat(converter.toPosition(2)).isEqualTo(new LspPosition(0, 2)));
    }

    @Test
    @DisplayName("empty and terminated texts clamp positions to their exact content ends")
    void convertsBoundaryTexts() {
        final PositionConverter empty = PositionConverter.of(SourceText.of("empty", ""));
        final PositionConverter terminated = PositionConverter.of(SourceText.of("terminated", "abc\n"));

        assertAll(
                () -> assertThat(empty.toOffset(new LspPosition(0, 5))).isZero(),
                () -> assertThat(empty.toOffset(new LspPosition(3, 0))).isZero(),
                () -> assertThat(empty.toPosition(0)).isEqualTo(new LspPosition(0, 0)),
                () -> assertThat(terminated.toOffset(new LspPosition(0, 100))).isEqualTo(3),
                () -> assertThat(terminated.toOffset(new LspPosition(1, 0))).isEqualTo(4),
                () -> assertThat(terminated.toOffset(new LspPosition(99, 0))).isEqualTo(4));
    }

    @Test
    @DisplayName("combining marks, BOM characters and lone carriage returns each occupy UTF-16 positions")
    void convertsLiteralUtf16Units() {
        final PositionConverter combining = PositionConverter.of(SourceText.of("combining", "éx"));
        final PositionConverter bom = PositionConverter.of(SourceText.of("bom", "﻿x"));
        final PositionConverter carriage = PositionConverter.of(SourceText.of("carriage", "a\rb"));

        assertAll(
                () -> assertThat(combining.toOffset(new LspPosition(0, 2))).isEqualTo(2),
                () -> assertThat(bom.toOffset(new LspPosition(0, 1))).isEqualTo(1),
                () -> assertThat(carriage.toOffset(new LspPosition(1, 0))).isEqualTo(2));
    }

    @Test
    @DisplayName("positions never expose an offset between CR and LF")
    void snapsCrLfInteriorToContentEnd() {
        final PositionConverter converter = PositionConverter.of(SourceText.of("x", "a\r\nb"));

        assertThat(converter.toPosition(2)).isEqualTo(new LspPosition(0, 1));
    }

    @Test
    @DisplayName("reversed protocol ranges become empty at their converted start")
    void clampsReversedRanges() {
        final PositionConverter converter = PositionConverter.of(SourceText.of("x", "abcdef"));

        assertThat(converter.toTextRange(new LspRange(
                new LspPosition(0, 3), new LspPosition(0, 1))))
                .isEqualTo(TextRange.of(3, 3));
    }

    @Test
    @DisplayName("source ranges convert literally and ranges beyond the text are rejected")
    void convertsSourceRanges() {
        final PositionConverter converter = PositionConverter.of(SourceText.of("x", "ab\ncd"));

        assertThat(converter.toRange(TextRange.of(1, 4))).isEqualTo(new LspRange(
                new LspPosition(0, 1), new LspPosition(1, 1)));
        assertThatThrownBy(() -> converter.toRange(TextRange.of(0, 6)))
                .isInstanceOf(IndexOutOfBoundsException.class)
                .hasMessage("range end 6 exceeds text length 5");
    }

    @Test
    @DisplayName("line-count sentinel distinguishes legal end from past-end positions")
    void recognizesPastEnd() {
        final PositionConverter converter = PositionConverter.of(SourceText.of("x", "ab"));

        assertAll(
                () -> assertThat(converter.isPastEnd(new LspPosition(0, 100))).isFalse(),
                () -> assertThat(converter.isPastEnd(new LspPosition(1, 0))).isFalse(),
                () -> assertThat(converter.isPastEnd(new LspPosition(1, 1))).isTrue(),
                () -> assertThat(converter.isPastEnd(new LspPosition(2, 0))).isTrue());
    }

    @Test
    @DisplayName("factory and reference arguments reject null values")
    void rejectsNulls() {
        final PositionConverter converter = PositionConverter.of(SourceText.of("x", "ab"));

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> PositionConverter.of(null))
                        .withMessage("text"),
                () -> assertThatNullPointerException().isThrownBy(() -> converter.toOffset(null))
                        .withMessage("position"),
                () -> assertThatNullPointerException().isThrownBy(() -> converter.toRange(null))
                        .withMessage("range"),
                () -> assertThatNullPointerException().isThrownBy(() -> converter.toTextRange(null))
                        .withMessage("range"),
                () -> assertThatNullPointerException().isThrownBy(() -> converter.isPastEnd(null))
                        .withMessage("position"));
    }

    @Test
    @DisplayName("converter retains its source and renders a bounded identity summary")
    void describesConverter() {
        final SourceText text = SourceText.of("unit", "abc");
        final PositionConverter converter = PositionConverter.of(text);
        final PositionConverter large = PositionConverter.of(SourceText.of("x".repeat(1_048_576), ""));

        assertThat(converter.text()).isSameAs(text);
        assertThat(converter).hasToString("PositionConverter[name=unit, length=3]");
        assertThat(large.toString()).hasSizeLessThan(400);
    }
}
