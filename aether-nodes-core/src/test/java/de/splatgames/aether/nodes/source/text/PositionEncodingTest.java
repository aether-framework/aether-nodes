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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies protocol names, column mappings and deterministic position negotiation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PositionEncodingTest {

    @Test
    @DisplayName("position encoding constants and their order are closed")
    void constantsAreClosed() {
        assertThat(PositionEncoding.values()).containsExactly(
                PositionEncoding.UTF_8,
                PositionEncoding.UTF_16,
                PositionEncoding.UTF_32);
    }

    @Test
    @DisplayName("every encoding exposes its exact wire name and column unit")
    void mapsWireNamesToColumnUnits() {
        assertAll(
                () -> assertThat(PositionEncoding.UTF_8.lspName()).isEqualTo("utf-8"),
                () -> assertThat(PositionEncoding.UTF_8.columnUnit()).isEqualTo(ColumnUnit.UTF8),
                () -> assertThat(PositionEncoding.UTF_16.lspName()).isEqualTo("utf-16"),
                () -> assertThat(PositionEncoding.UTF_16.columnUnit()).isEqualTo(ColumnUnit.UTF16),
                () -> assertThat(PositionEncoding.UTF_32.lspName()).isEqualTo("utf-32"),
                () -> assertThat(PositionEncoding.UTF_32.columnUnit()).isEqualTo(ColumnUnit.CODE_POINT));
    }

    @Test
    @DisplayName("wire-name lookup is exact and case-sensitive")
    void findsExactWireNames() {
        assertAll(
                () -> assertThat(PositionEncoding.findByLspName("utf-8"))
                        .isEqualTo(PositionEncoding.UTF_8),
                () -> assertThat(PositionEncoding.findByLspName("utf-16"))
                        .isEqualTo(PositionEncoding.UTF_16),
                () -> assertThat(PositionEncoding.findByLspName("utf-32"))
                        .isEqualTo(PositionEncoding.UTF_32),
                () -> assertThat(PositionEncoding.findByLspName("utf8")).isNull(),
                () -> assertThat(PositionEncoding.findByLspName("UTF-16")).isNull(),
                () -> assertThat(PositionEncoding.findByLspName("")).isNull(),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> PositionEncoding.findByLspName(null))
                        .withMessage("name"));
    }

    @Test
    @DisplayName("negotiation selects the first known preference supported by the server")
    void selectsFirstMutualPreference() {
        assertAll(
                () -> assertThat(PositionEncoding.negotiate(
                                List.of("utf-32", "utf-8"),
                                EnumSet.of(PositionEncoding.UTF_8, PositionEncoding.UTF_16)))
                        .isEqualTo(PositionEncoding.UTF_8),
                () -> assertThat(PositionEncoding.negotiate(
                                List.of("x-custom", "utf-32"),
                                EnumSet.allOf(PositionEncoding.class)))
                        .isEqualTo(PositionEncoding.UTF_32),
                () -> assertThat(PositionEncoding.negotiate(
                                List.of("utf-8", "utf-8", "utf-16"),
                                EnumSet.of(PositionEncoding.UTF_8, PositionEncoding.UTF_16)))
                        .isEqualTo(PositionEncoding.UTF_8));
    }

    @Test
    @DisplayName("negotiation defaults to UTF-16 when no exact supported name matches")
    void defaultsToUtf16() {
        assertAll(
                () -> assertThat(PositionEncoding.negotiate(List.of(), Set.of(PositionEncoding.UTF_16)))
                        .isEqualTo(PositionEncoding.UTF_16),
                () -> assertThat(PositionEncoding.negotiate(
                                List.of("UTF-8"),
                                EnumSet.of(PositionEncoding.UTF_8, PositionEncoding.UTF_16)))
                        .isEqualTo(PositionEncoding.UTF_16),
                () -> assertThat(PositionEncoding.negotiate(
                                List.of("utf-8"),
                                Set.of(PositionEncoding.UTF_16)))
                        .isEqualTo(PositionEncoding.UTF_16));
    }

    @Test
    @DisplayName("a server set without mandatory UTF-16 support is rejected")
    void rejectsSupportedSetWithoutUtf16() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> PositionEncoding.negotiate(
                        List.of("utf-8"), Set.of(PositionEncoding.UTF_8)))
                .withMessage(
                        "supported encodings must contain UTF_16: every language server supports utf-16");
    }

    @Test
    @DisplayName("null collections are rejected in parameter order")
    void rejectsNullCollections() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> PositionEncoding.negotiate(null, Set.of(PositionEncoding.UTF_16)))
                        .withMessage("clientPreference"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> PositionEncoding.negotiate(List.of(), null))
                        .withMessage("supported"));
    }

    @Test
    @DisplayName("every client element is validated before an earlier match is selected")
    void rejectsNullClientElementBeforeSelection() {
        final List<String> preferences = new ArrayList<>();
        preferences.add("utf-16");
        preferences.add(null);

        assertThatNullPointerException()
                .isThrownBy(() -> PositionEncoding.negotiate(
                        preferences, Set.of(PositionEncoding.UTF_16)))
                .withMessage("clientPreference contains null");
    }

    @Test
    @DisplayName("every supported element is validated without calling contains null")
    void rejectsNullSupportedElement() {
        final Set<PositionEncoding> supported = new HashSet<>();
        supported.add(PositionEncoding.UTF_16);
        supported.add(null);

        assertThatNullPointerException()
                .isThrownBy(() -> PositionEncoding.negotiate(List.of("utf-16"), supported))
                .withMessage("supported contains null");
    }

    @Test
    @DisplayName("negotiation does not modify mutable input collections")
    void leavesInputsUnmodified() {
        final List<String> preferences = new ArrayList<>(List.of("utf-8", "utf-16"));
        final EnumSet<PositionEncoding> supported = EnumSet.of(
                PositionEncoding.UTF_8, PositionEncoding.UTF_16);

        final PositionEncoding result = PositionEncoding.negotiate(preferences, supported);

        assertAll(
                () -> assertThat(result).isEqualTo(PositionEncoding.UTF_8),
                () -> assertThat(preferences).containsExactly("utf-8", "utf-16"),
                () -> assertThat(supported).containsExactlyInAnyOrder(
                        PositionEncoding.UTF_8, PositionEncoding.UTF_16));
    }

    @Test
    @DisplayName("negotiated UTF-8 columns round-trip through a line map")
    void negotiatedEncodingDrivesLineMapConversion() {
        final PositionEncoding encoding = PositionEncoding.negotiate(
                List.of("utf-8", "utf-16"),
                EnumSet.of(PositionEncoding.UTF_8, PositionEncoding.UTF_16));
        final LineMap lines = SourceText.of("words.txt", "gr\u00FC\u00DFe\nwelt").lines();

        assertAll(
                () -> assertThat(encoding).isEqualTo(PositionEncoding.UTF_8),
                () -> assertThat(lines.column(5, encoding.columnUnit())).isEqualTo(7),
                () -> assertThat(lines.offsetOf(0, 7, encoding.columnUnit())).isEqualTo(5));
    }
}
