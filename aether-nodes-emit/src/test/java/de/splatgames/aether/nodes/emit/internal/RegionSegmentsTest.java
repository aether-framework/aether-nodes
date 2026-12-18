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

package de.splatgames.aether.nodes.emit.internal;

import de.splatgames.aether.nodes.emit.Mapping;
import de.splatgames.aether.nodes.source.Span;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies iterative flattening of nested generated regions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RegionSegmentsTest {

    @Test
    @DisplayName("nested mappings flatten into innermost and unmapped runs")
    void flattensNestedMappings() {
        final Mapping outer = new Mapping(0, 10, Span.of(0, 0, 1), null, 0);
        final Mapping inner = new Mapping(2, 4, Span.of(0, 1, 2), "x", 1);
        final RegionSegments runs = RegionSegments.of(List.of(outer, inner), 11);

        assertAll(
                () -> assertThat(runs.size()).isEqualTo(4),
                () -> assertThat(runs.offset(0)).isZero(),
                () -> assertThat(runs.end(0)).isEqualTo(2),
                () -> assertThat(runs.mapping(0)).isZero(),
                () -> assertThat(runs.offset(1)).isEqualTo(2),
                () -> assertThat(runs.end(1)).isEqualTo(4),
                () -> assertThat(runs.mapping(1)).isEqualTo(1),
                () -> assertThat(runs.offset(2)).isEqualTo(4),
                () -> assertThat(runs.end(2)).isEqualTo(10),
                () -> assertThat(runs.mapping(2)).isZero(),
                () -> assertThat(runs.offset(3)).isEqualTo(10),
                () -> assertThat(runs.end(3)).isEqualTo(11),
                () -> assertThat(runs.mapping(3)).isEqualTo(-1),
                () -> assertThat(runs.find(-1)).isEqualTo(-1),
                () -> assertThat(runs.find(3)).isEqualTo(1),
                () -> assertThat(runs.find(10)).isEqualTo(3),
                () -> assertThat(runs.find(11)).isEqualTo(-1));
    }

    @Test
    @DisplayName("identical extents select the more deeply nested mapping")
    void selectsInnermostIdenticalExtent() {
        final Mapping outer = new Mapping(0, 5, Span.of(0, 0, 1), null, 0);
        final Mapping inner = new Mapping(0, 5, Span.of(0, 1, 2), null, 1);
        final RegionSegments runs = RegionSegments.of(List.of(outer, inner), 5);

        assertAll(
                () -> assertThat(runs.size()).isOne(),
                () -> assertThat(runs.mapping(0)).isEqualTo(1),
                () -> assertThat(runs.end(0)).isEqualTo(5));
    }

    @Test
    @DisplayName("empty mappings never create runs")
    void ignoresEmptyMappings() {
        final List<Mapping> mappings = List.of(
                new Mapping(0, 0, Span.of(0, 0, 0), null, 0),
                new Mapping(3, 3, Span.of(0, 1, 1), null, 0));
        final RegionSegments runs = RegionSegments.of(mappings, 4);

        assertAll(
                () -> assertThat(runs.size()).isOne(),
                () -> assertThat(runs.offset(0)).isZero(),
                () -> assertThat(runs.end(0)).isEqualTo(4),
                () -> assertThat(runs.mapping(0)).isEqualTo(-1));
    }

    @Test
    @DisplayName("empty generated text has no runs")
    void handlesEmptyText() {
        final RegionSegments runs = RegionSegments.of(List.of(), 0);

        assertAll(
                () -> assertThat(runs.size()).isZero(),
                () -> assertThat(runs.find(0)).isEqualTo(-1));
    }

    @Test
    @DisplayName("crossing or out-of-bounds mappings are rejected")
    void rejectsInvalidMappingTables() {
        final Mapping first = new Mapping(0, 3, Span.of(0, 0, 1), null, 0);
        final Mapping crossing = new Mapping(2, 4, Span.of(0, 1, 2), null, 1);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> RegionSegments.of(List.of(first, crossing), 4))
                        .withMessageContaining("overlap"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> RegionSegments.of(List.of(first), 2))
                        .withMessageContaining("text length"));
    }
}
