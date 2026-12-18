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

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies generated range mappings.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MappingTest {

    @Test
    @DisplayName("mapping components and range helpers retain empty names")
    void retainsComponents() {
        final Span span = Span.of(2, 4, 9);
        final Mapping mapping = new Mapping(3, 8, span, "", 7);

        assertAll(
                () -> assertThat(mapping.start()).isEqualTo(3),
                () -> assertThat(mapping.end()).isEqualTo(8),
                () -> assertThat(mapping.span()).isSameAs(span),
                () -> assertThat(mapping.name()).isEmpty(),
                () -> assertThat(mapping.nesting()).isEqualTo(7),
                () -> assertThat(mapping.length()).isEqualTo(5),
                () -> assertThat(mapping.isEmpty()).isFalse(),
                () -> assertThat(new Mapping(3, 3, span, null, 0).isEmpty()).isTrue());
    }

    @Test
    @DisplayName("generated endpoint and nesting invariants are validated")
    void validatesRanges() {
        final Span span = Span.of(0, 0, 0);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Mapping(-1, 0, span, null, 0)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Mapping(2, 1, span, null, 0)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Mapping(0, 0, span, null, -1)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Mapping(0, 0, span, null, 65_536)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Mapping(0, 0, null, null, 0))
                        .withMessage("span"));
    }

    @Test
    @DisplayName("distinct generated starts contribute useful record hash dispersion")
    void hashesDifferentStartsApart() {
        final Span span = Span.of(0, 0, 1);
        final Set<Integer> hashes = new HashSet<>();
        for (int start = 0; start < 1_000; start++) {
            hashes.add(new Mapping(start, start + 1, span, "x", 0).hashCode());
        }

        assertThat(hashes).hasSizeGreaterThanOrEqualTo(990);
    }

    @Test
    @DisplayName("record equality and hashing include every mapping component")
    void suppliesRecordValueSemantics() {
        final Mapping mapping = new Mapping(3, 8, Span.of(2, 4, 9), "symbol", 7);
        final Mapping equal = new Mapping(3, 8, Span.of(2, 4, 9), "symbol", 7);

        assertAll(
                () -> assertThat(mapping).isEqualTo(equal),
                () -> assertThat(mapping.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(mapping).isNotEqualTo(new Mapping(4, 8, Span.of(2, 4, 9), "symbol", 7)),
                () -> assertThat(mapping).isNotEqualTo(new Mapping(3, 8, Span.of(2, 4, 9), "other", 7)),
                () -> assertThat(mapping).isNotEqualTo(new Mapping(3, 8, Span.of(2, 4, 9), "symbol", 8)));
    }
}
