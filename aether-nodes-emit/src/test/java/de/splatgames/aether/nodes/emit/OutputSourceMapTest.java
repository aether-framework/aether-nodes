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

package de.splatgames.aether.nodes.emit;

import de.splatgames.aether.nodes.source.Span;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable generated-text source-map queries and shifting.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class OutputSourceMapTest {

    @Test
    @DisplayName("empty map is shared and answers every lookup as unmapped")
    void suppliesSharedEmptyMap() {
        final OutputSourceMap map = OutputSourceMap.empty();

        assertAll(
                () -> assertThat(OutputSourceMap.empty()).isSameAs(map),
                () -> assertThat(map.text()).isEmpty(),
                () -> assertThat(map.mappings()).isEmpty(),
                () -> assertThat(map.originAt(0)).isNull(),
                () -> assertThat(map.originAt(0, 0)).isNull(),
                () -> assertThat(map.toString()).isEqualTo("OutputSourceMap[length=0, mappings=0]"));
    }

    @Test
    @DisplayName("offset lookup chooses the innermost non-empty mapping")
    void findsInnermostOrigins() {
        final Span outerSpan = Span.of(0, 0, 10);
        final Span innerSpan = Span.of(0, 2, 4);
        final Span emptySpan = Span.of(0, 5, 5);
        final OutputSourceMap map = new OutputSourceMap("abcdefghijk", List.of(
                new Mapping(0, 10, outerSpan, null, 0),
                new Mapping(2, 4, innerSpan, "x", 1),
                new Mapping(5, 5, emptySpan, null, 1)));

        assertAll(
                () -> assertThat(map.originAt(-1)).isNull(),
                () -> assertThat(map.originAt(0)).isEqualTo(outerSpan),
                () -> assertThat(map.originAt(3)).isEqualTo(innerSpan),
                () -> assertThat(map.originAt(5)).isEqualTo(outerSpan),
                () -> assertThat(map.originAt(10)).isNull(),
                () -> assertThat(map.originAt(11)).isNull());
    }

    @Test
    @DisplayName("line lookup includes terminators and rejects a column at line end")
    void findsLineColumnOrigins() {
        final Span span = Span.of(0, 0, 1);
        final OutputSourceMap map = new OutputSourceMap("x\r\ny\n", List.of(
                new Mapping(0, 5, span, null, 0)));

        assertAll(
                () -> assertThat(map.originAt(0, 0)).isEqualTo(span),
                () -> assertThat(map.originAt(0, 1)).isEqualTo(span),
                () -> assertThat(map.originAt(0, 2)).isEqualTo(span),
                () -> assertThat(map.originAt(0, 3)).isNull(),
                () -> assertThat(map.originAt(1, 1)).isEqualTo(span),
                () -> assertThat(map.originAt(1, 2)).isNull(),
                () -> assertThat(map.originAt(2, 0)).isNull(),
                () -> assertThat(map.originAt(-1, 0)).isNull(),
                () -> assertThat(map.originAt(0, -1)).isNull());
    }

    @Test
    @DisplayName("generatedFor uses unit identity and documented empty-span overlap")
    void findsGeneratedMappingsBySourceOverlap() {
        final Mapping first = new Mapping(0, 2, Span.of(0, 0, 2), null, 0);
        final Mapping emptySource = new Mapping(2, 2, Span.of(0, 2, 2), null, 0);
        final Mapping touching = new Mapping(2, 4, Span.of(0, 2, 4), null, 0);
        final Mapping otherUnit = new Mapping(4, 5, Span.of(1, 0, 2), null, 0);
        final OutputSourceMap map = new OutputSourceMap("abcde", List.of(
                first, touching, emptySource, otherUnit));

        assertAll(
                () -> assertThat(map.generatedFor(Span.of(0, 1, 2)))
                        .containsExactly(first, emptySource),
                () -> assertThat(map.generatedFor(Span.of(0, 2, 2)))
                        .containsExactly(first, touching, emptySource),
                () -> assertThat(map.generatedFor(Span.of(2, 0, 9))).isEmpty(),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> map.generatedFor(null))
                        .withMessage("span"));
    }

    @Test
    @DisplayName("shifted embeds text and moves only generated endpoints")
    void shiftsIntoEnclosingText() {
        final Span span = Span.of(0, 4, 5);
        final OutputSourceMap map = new OutputSourceMap("abc", List.of(
                new Mapping(1, 3, span, "n", 2)));
        final OutputSourceMap shifted = map.shifted(2, "--abc++");

        assertAll(
                () -> assertThat(shifted.text()).isEqualTo("--abc++"),
                () -> assertThat(shifted.mappings()).containsExactly(new Mapping(3, 5, span, "n", 2)),
                () -> assertThat(map.mappings()).containsExactly(new Mapping(1, 3, span, "n", 2)));
    }

    @Test
    @DisplayName("shifted validates offset bounds and exact embedded text")
    void rejectsInvalidShift() {
        final OutputSourceMap map = new OutputSourceMap("abc", List.of());

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> map.shifted(-1, "abc")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> map.shifted(2, "abc")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> map.shifted(1, "-abd")),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> map.shifted(0, null))
                        .withMessage("enclosingText"));
    }
}
