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

package de.splatgames.aether.nodes.wasm.binary;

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
 * Verifies offset-mark validation and value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class OffsetMarkTest {

    @Test
    @DisplayName("retains valid components and compares them by value")
    void retainsAndComparesComponents() {
        final Span span = Span.of(3, 4, 9);
        final OffsetMark first = new OffsetMark(7, span);
        final OffsetMark second = new OffsetMark(7, span);

        assertAll(
                () -> assertThat(first.bodyOffset()).isEqualTo(7),
                () -> assertThat(first.span()).isEqualTo(span),
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first).hasSameHashCodeAs(second));
    }

    @Test
    @DisplayName("rejects a negative offset and a null span")
    void rejectsInvalidComponents() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new OffsetMark(-1, Span.of(0, 0, 0)))
                        .withMessage("body offset must not be negative: -1"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new OffsetMark(0, null))
                        .withMessage("span"));
    }

    @Test
    @DisplayName("hashes apart offsets that share one span")
    void hashesApartOffsets() {
        final Span span = Span.of(0, 1, 2);
        final Set<Integer> hashes = new HashSet<>();
        for (int offset = 0; offset < 1_000; offset++) {
            hashes.add(new OffsetMark(offset, span).hashCode());
        }

        assertThat(hashes).hasSize(1_000);
    }

    @Test
    @DisplayName("hashes apart spans that share one offset")
    void hashesApartSpans() {
        final Set<Integer> hashes = new HashSet<>();
        for (int start = 0; start < 1_000; start++) {
            hashes.add(new OffsetMark(0, Span.of(0, start, start + 1)).hashCode());
        }

        assertThat(hashes).hasSize(1_000);
    }
}
