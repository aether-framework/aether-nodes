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

package de.splatgames.aether.nodes.emit.sourcemap;

import de.splatgames.aether.nodes.source.Span;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies explicit generated mapping values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GeneratedMappingTest {

    @Test
    @DisplayName("mapped and unmapped segments retain their coordinates")
    void retainsComponents() {
        final Span span = Span.of(0, 3, 4);
        final GeneratedMapping mapped = new GeneratedMapping(2, 9, span, "name");
        final GeneratedMapping unmapped = new GeneratedMapping(2, 10, null, null);

        assertAll(
                () -> assertThat(mapped.line()).isEqualTo(2),
                () -> assertThat(mapped.column()).isEqualTo(9),
                () -> assertThat(mapped.original()).isSameAs(span),
                () -> assertThat(mapped.name()).isEqualTo("name"),
                () -> assertThat(unmapped.original()).isNull());
    }

    @Test
    @DisplayName("coordinates are non-negative and a name requires an original")
    void validatesComponents() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new GeneratedMapping(-1, 0, null, null)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new GeneratedMapping(0, -1, null, null)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new GeneratedMapping(0, 0, null, "name"))
                        .withMessage("a name requires an original span"));
    }

    @Test
    @DisplayName("record equality and hashing include every generated mapping component")
    void suppliesRecordValueSemantics() {
        final GeneratedMapping mapping = new GeneratedMapping(2, 9, Span.of(0, 3, 4), "name");
        final GeneratedMapping equal = new GeneratedMapping(2, 9, Span.of(0, 3, 4), "name");

        assertAll(
                () -> assertThat(mapping).isEqualTo(equal),
                () -> assertThat(mapping.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(mapping).isNotEqualTo(new GeneratedMapping(3, 9, Span.of(0, 3, 4), "name")),
                () -> assertThat(mapping).isNotEqualTo(new GeneratedMapping(2, 10, Span.of(0, 3, 4), "name")),
                () -> assertThat(mapping).isNotEqualTo(new GeneratedMapping(2, 9, Span.of(0, 3, 4), "other")));
    }

    @Test
    @DisplayName("different generated columns retain useful record hash dispersion")
    void hashesDifferentColumnsApart() {
        final Set<Integer> hashes = new HashSet<>();
        final Span original = Span.of(0, 0, 1);
        for (int column = 0; column < 1_000; column++) {
            hashes.add(new GeneratedMapping(0, column, original, "name").hashCode());
        }

        assertThat(hashes).hasSizeGreaterThanOrEqualTo(990);
    }
}
