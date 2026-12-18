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
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies emission annotation values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EmitAnnotationTest {

    @Test
    @DisplayName("annotation retains source span and nullable name")
    void retainsComponents() {
        final Span span = Span.of(1, 2, 3);
        final EmitAnnotation named = new EmitAnnotation(span, "symbol");
        final EmitAnnotation unnamed = new EmitAnnotation(span, null);

        assertAll(
                () -> assertThat(named.span()).isSameAs(span),
                () -> assertThat(named.name()).isEqualTo("symbol"),
                () -> assertThat(unnamed.name()).isNull(),
                () -> assertThat(named).isEqualTo(new EmitAnnotation(span, "symbol")));
    }

    @Test
    @DisplayName("annotation rejects a null span")
    void rejectsNullSpan() {
        assertThatNullPointerException()
                .isThrownBy(() -> new EmitAnnotation(null, "symbol"))
                .withMessage("span");
    }

    @Test
    @DisplayName("record equality and hashing include the source span and nullable name")
    void suppliesRecordValueSemantics() {
        final EmitAnnotation annotation = new EmitAnnotation(Span.of(1, 2, 3), "symbol");
        final EmitAnnotation equal = new EmitAnnotation(Span.of(1, 2, 3), "symbol");

        assertAll(
                () -> assertThat(annotation).isEqualTo(equal),
                () -> assertThat(annotation.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(annotation).isNotEqualTo(new EmitAnnotation(Span.of(1, 2, 3), null)),
                () -> assertThat(annotation).isNotEqualTo(new EmitAnnotation(Span.of(1, 3, 4), "symbol")));
    }

    @Test
    @DisplayName("different annotation spans retain useful record hash dispersion")
    void hashesDifferentSpansApart() {
        final Set<Integer> hashes = new HashSet<>();
        for (int start = 0; start < 1_000; start++) {
            hashes.add(new EmitAnnotation(Span.of(0, start, start + 1), "symbol").hashCode());
        }

        assertThat(hashes).hasSizeGreaterThanOrEqualTo(990);
    }
}
