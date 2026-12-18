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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies source-id validation, caching and value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SourceIdTest {

    @Test
    @DisplayName("low indices are cached while larger ids retain value equality")
    void cachesOnlyLowIndices() {
        final SourceId cached = SourceId.of(1_023);
        final SourceId firstLarge = SourceId.of(1_024);
        final SourceId secondLarge = SourceId.of(1_024);

        assertAll(
                () -> assertThat(SourceId.of(1_023)).isSameAs(cached),
                () -> assertThat(secondLarge).isNotSameAs(firstLarge),
                () -> assertThat(secondLarge).isEqualTo(firstLarge),
                () -> assertThat(secondLarge.hashCode()).isEqualTo(firstLarge.hashCode()));
    }

    @Test
    @DisplayName("negative indices are rejected by the constructor and factory")
    void rejectsNegativeIndices() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new SourceId(-1))
                        .withMessage("source id index must not be negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SourceId.of(-1))
                        .withMessage("source id index must not be negative: -1"));
    }

    @Test
    @DisplayName("ids compare by index and render with a hash prefix")
    void comparesAndRendersByIndex() {
        assertAll(
                () -> assertThat(SourceId.of(3).compareTo(SourceId.of(4))).isNegative(),
                () -> assertThat(SourceId.of(4).compareTo(SourceId.of(4))).isZero(),
                () -> assertThat(SourceId.of(5).compareTo(SourceId.of(4))).isPositive(),
                () -> assertThat(SourceId.of(1_024).toString()).isEqualTo("#1024"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SourceId.of(0).compareTo(null))
                        .withMessage("other"));
    }
}
