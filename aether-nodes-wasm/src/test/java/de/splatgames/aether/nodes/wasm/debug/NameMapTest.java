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
 * Verifies compact direct name maps and their ordered builders.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NameMapTest {

    @Test
    @DisplayName("empty maps contain no entries")
    void emptyMap() {
        assertAll(
                () -> assertThat(NameMap.empty().size()).isZero(),
                () -> assertThat(NameMap.empty().isEmpty()).isTrue(),
                () -> assertThat(NameMap.empty().find(0)).isNull(),
                () -> assertThat(NameMap.empty().toString()).isEqualTo("NameMap[]"));
    }

    @Test
    @DisplayName("builders preserve ordered unsigned indices and support binary lookup")
    void buildsAndFindsUnsignedIndices() {
        final NameMap map = NameMap.builder()
                .add(0, "zero")
                .add(2_147_483_648L, "high")
                .add(4_294_967_295L, "last")
                .build();

        assertAll(
                () -> assertThat(map.isEmpty()).isFalse(),
                () -> assertThat(map.size()).isEqualTo(3),
                () -> assertThat(map.index(0)).isZero(),
                () -> assertThat(map.index(1)).isEqualTo(2_147_483_648L),
                () -> assertThat(map.index(2)).isEqualTo(4_294_967_295L),
                () -> assertThat(map.name(1)).isEqualTo("high"),
                () -> assertThat(map.find(2_147_483_648L)).isEqualTo("high"),
                () -> assertThat(map.find(1)).isNull(),
                () -> assertThat(map.find(-1)).isNull(),
                () -> assertThat(map.find(4_294_967_296L)).isNull(),
                () -> assertThatThrownBy(() -> map.index(3)).isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> map.name(-1)).isInstanceOf(IndexOutOfBoundsException.class));
    }

    @Test
    @DisplayName("builders reject invalid ordering, null names and reuse")
    void rejectsInvalidBuilderUse() {
        final NameMap.Builder builder = NameMap.builder().add(3, "three");

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> NameMap.builder().add(-1, "bad"))
                        .withMessageContaining("between 0 and 4294967295"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> NameMap.builder().add(4_294_967_296L, "bad"))
                        .withMessageContaining("between 0 and 4294967295"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> builder.add(3, "duplicate"))
                        .withMessageContaining("greater than previous index 3"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> builder.add(2, "backward"))
                        .withMessageContaining("greater than previous index 3"),
                () -> assertThatNullPointerException().isThrownBy(() -> NameMap.builder().add(0, null))
                        .withMessageContaining("name"));

        builder.build();
        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.add(4, "four"))
                        .withMessageContaining("already built"),
                () -> assertThatIllegalStateException().isThrownBy(builder::build)
                        .withMessageContaining("already built"));
    }

    @Test
    @DisplayName("equality and hashing include every entry and summaries stay bounded")
    void equalityHashSpreadAndBoundedSummary() {
        final NameMap first = NameMap.builder().add(0, "same").add(1, "alpha").build();
        final NameMap equal = NameMap.builder().add(0, "same").add(1, "alpha").build();
        final NameMap different = NameMap.builder().add(0, "same").add(1, "beta").build();
        final NameMap longName = NameMap.builder().add(0, "x".repeat(10_000)).build();

        assertAll(
                () -> assertThat(first).isEqualTo(equal).hasSameHashCodeAs(equal),
                () -> assertThat(first).isNotEqualTo(different),
                () -> assertThat(first.hashCode()).isNotEqualTo(different.hashCode()),
                () -> assertThat(longName.toString()).hasSizeLessThanOrEqualTo(256).endsWith("...]")
        );
    }
}
