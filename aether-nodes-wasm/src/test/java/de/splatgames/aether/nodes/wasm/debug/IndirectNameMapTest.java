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

package de.splatgames.aether.nodes.wasm.debug;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies compact indirect name maps and their ordered builders.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IndirectNameMapTest {

    @Test
    @DisplayName("empty indirect maps contain no entries")
    void emptyMap() {
        assertAll(
                () -> assertThat(IndirectNameMap.empty().size()).isZero(),
                () -> assertThat(IndirectNameMap.empty().isEmpty()).isTrue(),
                () -> assertThat(IndirectNameMap.empty().find(0)).isNull(),
                () -> assertThat(IndirectNameMap.empty().toString()).isEqualTo("IndirectNameMap[]"));
    }

    @Test
    @DisplayName("builders preserve unsigned outer indices and nested maps")
    void buildsAndFindsNestedMaps() {
        final NameMap zero = NameMap.builder().add(0, "parameter").build();
        final NameMap high = NameMap.builder().add(7, "local").build();
        final IndirectNameMap map = IndirectNameMap.builder()
                .add(0, zero)
                .add(4_294_967_295L, high)
                .build();

        assertAll(
                () -> assertThat(map.size()).isEqualTo(2),
                () -> assertThat(map.index(1)).isEqualTo(4_294_967_295L),
                () -> assertThat(map.names(0)).isSameAs(zero),
                () -> assertThat(map.find(4_294_967_295L)).isSameAs(high),
                () -> assertThat(map.find(-1)).isNull(),
                () -> assertThat(map.find(4_294_967_296L)).isNull(),
                () -> assertThatThrownBy(() -> map.index(2)).isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> map.names(-1)).isInstanceOf(IndexOutOfBoundsException.class));
    }

    @Test
    @DisplayName("builders reject invalid ordering, null maps and reuse")
    void rejectsInvalidBuilderUse() {
        final IndirectNameMap.Builder builder = IndirectNameMap.builder().add(3, NameMap.empty());

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> IndirectNameMap.builder().add(-1, NameMap.empty()))
                        .withMessageContaining("between 0 and 4294967295"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> builder.add(3, NameMap.empty()))
                        .withMessageContaining("greater than previous index 3"),
                () -> assertThatNullPointerException().isThrownBy(() -> IndirectNameMap.builder().add(0, null))
                        .withMessageContaining("names"));

        builder.build();
        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.add(4, NameMap.empty()))
                        .withMessageContaining("already built"),
                () -> assertThatIllegalStateException().isThrownBy(builder::build)
                        .withMessageContaining("already built"));
    }

    @Test
    @DisplayName("equality and hashing include nested entries and summaries stay bounded")
    void equalityHashSpreadAndBoundedSummary() {
        final NameMap firstNames = NameMap.builder().add(0, "same").add(1, "alpha").build();
        final NameMap otherNames = NameMap.builder().add(0, "same").add(1, "beta").build();
        final IndirectNameMap first = IndirectNameMap.builder().add(0, firstNames).build();
        final IndirectNameMap equal = IndirectNameMap.builder().add(0, firstNames).build();
        final IndirectNameMap different = IndirectNameMap.builder().add(0, otherNames).build();
        final NameMap longNames = NameMap.builder().add(0, "x".repeat(10_000)).build();
        final IndirectNameMap longMap = IndirectNameMap.builder().add(0, longNames).build();

        assertAll(
                () -> assertThat(first).isEqualTo(equal).hasSameHashCodeAs(equal),
                () -> assertThat(first).isNotEqualTo(different),
                () -> assertThat(first.hashCode()).isNotEqualTo(different.hashCode()),
                () -> assertThat(longMap.toString()).hasSizeLessThanOrEqualTo(256));
    }
}
