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

package de.splatgames.aether.nodes.source;

import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies source-bound half-open span operations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SpanTest {

    @Test
    @DisplayName("construction validates the unit before endpoint order")
    void validatesConstructionOrder() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Span(null, 5, 4))
                        .withMessage("unit"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Span(SourceId.of(3), 5, 4))
                        .withMessage("invalid span #3:[5, 4): requires 0 <= start <= end"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Span.of(-1, 0, 0))
                        .withMessage("source id index must not be negative: -1"));
    }

    @Test
    @DisplayName("factories preserve unit identity and text-range endpoints")
    void createsFromAllFactoryForms() {
        final SourceId unit = SourceId.of(2);

        assertAll(
                () -> assertThat(Span.of(unit, 3, 7)).isEqualTo(new Span(unit, 3, 7)),
                () -> assertThat(Span.of(2, 3, 7)).isEqualTo(new Span(unit, 3, 7)),
                () -> assertThat(Span.of(unit, TextRange.of(3, 7))).isEqualTo(new Span(unit, 3, 7)),
                () -> assertThat(Span.empty(unit, 4)).isEqualTo(new Span(unit, 4, 4)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Span.of((SourceId) null, TextRange.empty(0)))
                        .withMessage("unit"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Span.of(unit, (TextRange) null))
                        .withMessage("range"));
    }

    @Test
    @DisplayName("length range and containment use half-open endpoints")
    void appliesHalfOpenOperations() {
        final Span span = Span.of(3, 5, 6);

        assertAll(
                () -> assertThat(span.length()).isOne(),
                () -> assertThat(span.isEmpty()).isFalse(),
                () -> assertThat(span.range()).isEqualTo(TextRange.of(5, 6)),
                () -> assertThat(span.contains(5)).isTrue(),
                () -> assertThat(span.contains(6)).isFalse(),
                () -> assertThat(Span.empty(SourceId.of(3), 5).contains(5)).isFalse(),
                () -> assertThat(span.toString()).isEqualTo("#3:5..6"));
    }

    @Test
    @DisplayName("span containment requires the same source unit")
    void containsOnlySameUnitSpans() {
        final Span outer = Span.of(1, 0, 5);

        assertAll(
                () -> assertThat(outer.contains(Span.of(1, 1, 2))).isTrue(),
                () -> assertThat(outer.contains(Span.empty(SourceId.of(1), 5))).isTrue(),
                () -> assertThat(outer.contains(Span.of(2, 1, 2))).isFalse(),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> outer.contains((Span) null))
                        .withMessage("other"));
    }

    @Test
    @DisplayName("cover includes gaps but rejects spans from another unit")
    void coversOnlySameUnitSpans() {
        final Span left = Span.of(1, 0, 2);

        assertAll(
                () -> assertThat(left.cover(Span.of(1, 5, 7))).isEqualTo(Span.of(1, 0, 7)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> left.cover(Span.of(2, 0, 1)))
                        .withMessage("cannot cover spans of different units: #1:0..2 and #2:0..1"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> left.cover(null))
                        .withMessage("other"));
    }

    @Test
    @DisplayName("the standalone snippet locates and extracts one operator")
    void supportsStandaloneSpanUsage() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("input.calc", "1 + * 2"));
        final Span star = unit.span(4, 5);

        assertThat(star + " " + unit.map().text(star)).isEqualTo("#0:4..5 *");
    }
}
