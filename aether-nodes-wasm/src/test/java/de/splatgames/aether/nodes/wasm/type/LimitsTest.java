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

package de.splatgames.aether.nodes.wasm.type;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies unsigned limit factories, non-validation, text and deterministic hashes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LimitsTest {

    @Test
    @DisplayName("all four factories preserve address, minimum and maximum components")
    void exposesFactories() {
        assertAll(
                () -> assertThat(Limits.of(1)).isEqualTo(new Limits(1, null, AddressType.I32)),
                () -> assertThat(Limits.of(1, 2)).isEqualTo(new Limits(1, 2L, AddressType.I32)),
                () -> assertThat(Limits.of(AddressType.I64, 3))
                        .isEqualTo(new Limits(3, null, AddressType.I64)),
                () -> assertThat(Limits.of(AddressType.I64, 3, 4))
                        .isEqualTo(new Limits(3, 4L, AddressType.I64)));
    }

    @Test
    @DisplayName("unsigned maximum bit patterns render as unsigned decimal")
    void rendersUnsignedValues() {
        final Limits limits = Limits.of(AddressType.I64, 0, -1L);

        assertAll(
                () -> assertThat(limits.min()).isZero(),
                () -> assertThat(limits.max()).isEqualTo(-1L),
                () -> assertThat(limits.toString()).isEqualTo("i64 0 18446744073709551615"),
                () -> assertThat(Long.compareUnsigned(limits.max(), 65_536L)).isPositive());
    }

    @Test
    @DisplayName("semantically reversed limits remain representable for later validation")
    void representsReversedLimits() {
        assertThat(Limits.of(5, 3)).isEqualTo(new Limits(5, 3L, AddressType.I32));
    }

    @Test
    @DisplayName("text covers bounded and unbounded address widths")
    void rendersTextForms() {
        assertAll(
                () -> assertThat(Limits.of(1).toString()).isEqualTo("i32 1"),
                () -> assertThat(Limits.of(1, 2).toString()).isEqualTo("i32 1 2"),
                () -> assertThat(Limits.of(AddressType.I64, 0).toString()).isEqualTo("i64 0"));
    }

    @Test
    @DisplayName("hash formulas are pinned and distribute present and absent maxima")
    void hashesDeterministicallyAndApart() {
        final Set<Integer> hashes = new HashSet<>();
        for (int value = 0; value < 100; value++) {
            hashes.add(Limits.of(value).hashCode());
            hashes.add(Limits.of(0, value).hashCode());
        }

        assertAll(
                () -> assertThat(Limits.of(1).hashCode()).isEqualTo(510_348_492),
                () -> assertThat(Limits.of(1, 2).hashCode()).isEqualTo(1_023),
                () -> assertThat(hashes).hasSize(200),
                () -> assertThat(Limits.of(1)).isNotEqualTo(Limits.of(1, 0)));
    }

    @Test
    @DisplayName("a null address is rejected by every accepting entry point")
    @SuppressWarnings("NullAway")
    void rejectsNullAddress() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Limits(0, null, null))
                        .withMessage("address"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Limits.of(null, 0))
                        .withMessage("address"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Limits.of(null, 0, 1))
                        .withMessage("address"));
    }
}
