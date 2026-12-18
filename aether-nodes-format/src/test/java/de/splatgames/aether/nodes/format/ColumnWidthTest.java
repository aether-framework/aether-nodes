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

package de.splatgames.aether.nodes.format;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies built-in text-width units and terminal edge cases.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ColumnWidthTest {

    @Test
    @DisplayName("built-in measures produce the literal Unicode width table")
    void builtInsProduceWidthTable() {
        final ColumnWidth codePoints = ColumnWidth.codePoints();
        final ColumnWidth utf16 = ColumnWidth.utf16Units();
        final ColumnWidth terminal = ColumnWidth.terminal(4);

        assertAll(
                () -> assertThat(codePoints.width("日本")).isEqualTo(2),
                () -> assertThat(utf16.width("日本")).isEqualTo(2),
                () -> assertThat(terminal.width("日本")).isEqualTo(4),
                () -> assertThat(codePoints.width("a\tb")).isEqualTo(3),
                () -> assertThat(terminal.width("a\tb")).isEqualTo(5),
                () -> assertThat(codePoints.width("\t")).isEqualTo(1),
                () -> assertThat(terminal.width("\t")).isEqualTo(4),
                () -> assertThat(codePoints.width("é")).isEqualTo(2),
                () -> assertThat(terminal.width("é")).isEqualTo(1),
                () -> assertThat(codePoints.width("😀")).isEqualTo(1),
                () -> assertThat(utf16.width("😀")).isEqualTo(2),
                () -> assertThat(terminal.width("😀")).isEqualTo(2),
                () -> assertThat(codePoints.width("\uD800")).isEqualTo(1),
                () -> assertThat(terminal.width("\uD800")).isEqualTo(8),
                () -> assertThat(codePoints.width("")).isZero(),
                () -> assertThat(terminal.width("")).isZero());
    }

    @Test
    @DisplayName("terminal measures validate tab width eagerly and compare by value")
    void terminalMeasureIsAValidatedValue() {
        final ColumnWidth first = ColumnWidth.terminal(4);
        final ColumnWidth second = ColumnWidth.terminal(4);
        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ColumnWidth.terminal(0))
                        .withMessage("tabWidth must be in [1, 16]: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ColumnWidth.terminal(17))
                        .withMessage("tabWidth must be in [1, 16]: 17"));
    }

    @Test
    @DisplayName("built-in descriptions and shared identities are stable")
    void builtInDescriptionsAreStable() {
        assertAll(
                () -> assertThat(ColumnWidth.codePoints()).isSameAs(ColumnWidth.codePoints()),
                () -> assertThat(ColumnWidth.utf16Units()).isSameAs(ColumnWidth.utf16Units()),
                () -> assertThat(ColumnWidth.codePoints()).hasToString("ColumnWidth.codePoints()"),
                () -> assertThat(ColumnWidth.utf16Units()).hasToString("ColumnWidth.utf16Units()"),
                () -> assertThat(ColumnWidth.terminal(4)).hasToString("ColumnWidth.terminal(4)"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ColumnWidth.codePoints().width(null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ColumnWidth.terminal(4).width(null))
                        .withMessage("text"));
    }
}
