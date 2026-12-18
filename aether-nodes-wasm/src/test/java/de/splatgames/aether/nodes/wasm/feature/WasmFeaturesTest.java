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

package de.splatgames.aether.nodes.wasm.feature;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable explicit feature sets, standard profiles and deterministic masks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WasmFeaturesTest {

    @Test
    @DisplayName("standard profiles contain their exact feature sets")
    void exposesExactPresets() {
        assertAll(
                () -> assertThat(WasmFeatures.wasm1().asSet()).isEqualTo(EnumSet.of(
                        WasmFeature.MUTABLE_GLOBALS)),
                () -> assertThat(WasmFeatures.wasm2().asSet()).isEqualTo(EnumSet.of(
                        WasmFeature.MUTABLE_GLOBALS,
                        WasmFeature.SIGN_EXTENSION,
                        WasmFeature.NON_TRAPPING_FLOAT_TO_INT,
                        WasmFeature.MULTI_VALUE,
                        WasmFeature.REFERENCE_TYPES,
                        WasmFeature.BULK_MEMORY,
                        WasmFeature.BULK_MEMORY_OPT,
                        WasmFeature.CALL_INDIRECT_OVERLONG,
                        WasmFeature.SIMD)),
                () -> assertThat(WasmFeatures.wasm3().asSet()).isEqualTo(EnumSet.allOf(WasmFeature.class)),
                () -> assertThat(WasmFeatures.lime1().asSet()).isEqualTo(EnumSet.of(
                        WasmFeature.MUTABLE_GLOBALS,
                        WasmFeature.SIGN_EXTENSION,
                        WasmFeature.NON_TRAPPING_FLOAT_TO_INT,
                        WasmFeature.MULTI_VALUE,
                        WasmFeature.BULK_MEMORY_OPT,
                        WasmFeature.EXTENDED_CONST,
                        WasmFeature.CALL_INDIRECT_OVERLONG)));
    }

    @Test
    @DisplayName("membership changes return fresh values and leave the source unchanged")
    void changesMembershipImmutably() {
        final WasmFeatures source = WasmFeatures.wasm1();
        final WasmFeatures added = source.with(WasmFeature.GC);
        final WasmFeatures addedAgain = added.with(WasmFeature.GC);
        final WasmFeatures removed = source.without(WasmFeature.GC);

        assertAll(
                () -> assertThat(source.has(WasmFeature.GC)).isFalse(),
                () -> assertThat(added.has(WasmFeature.GC)).isTrue(),
                () -> assertThat(added.asSet()).containsExactly(WasmFeature.MUTABLE_GLOBALS, WasmFeature.GC),
                () -> assertThat(addedAgain).isNotSameAs(added).isEqualTo(added),
                () -> assertThat(removed).isNotSameAs(source).isEqualTo(source));
    }

    @Test
    @DisplayName("adding a feature has no implication closure")
    void hasNoImplicationClosure() {
        final WasmFeatures features = WasmFeatures.wasm1()
                .without(WasmFeature.MUTABLE_GLOBALS)
                .with(WasmFeature.GC);

        assertAll(
                () -> assertThat(features.asSet()).containsExactly(WasmFeature.GC),
                () -> assertThat(features.has(WasmFeature.FUNCTION_REFERENCES)).isFalse(),
                () -> assertThat(features.has(WasmFeature.REFERENCE_TYPES)).isFalse());
    }

    @Test
    @DisplayName("set snapshots are fresh, unmodifiable and declaration ordered")
    void returnsOrderedUnmodifiableSnapshots() {
        final Set<WasmFeature> first = WasmFeatures.wasm2().asSet();
        final Set<WasmFeature> second = WasmFeatures.wasm2().asSet();

        assertAll(
                () -> assertThat(first).isNotSameAs(second),
                () -> assertThat(first).containsExactly(
                        WasmFeature.MUTABLE_GLOBALS,
                        WasmFeature.SIGN_EXTENSION,
                        WasmFeature.NON_TRAPPING_FLOAT_TO_INT,
                        WasmFeature.MULTI_VALUE,
                        WasmFeature.REFERENCE_TYPES,
                        WasmFeature.BULK_MEMORY,
                        WasmFeature.BULK_MEMORY_OPT,
                        WasmFeature.CALL_INDIRECT_OVERLONG,
                        WasmFeature.SIMD),
                () -> assertThatThrownBy(() -> first.add(WasmFeature.GC))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("equality, hashes and text derive only from the deterministic mask")
    void hasDeterministicValueSemantics() {
        final WasmFeatures one = WasmFeatures.wasm1();
        final WasmFeatures equal = WasmFeatures.wasm1().with(WasmFeature.MUTABLE_GLOBALS);
        final WasmFeatures empty = one.without(WasmFeature.MUTABLE_GLOBALS);

        assertAll(
                () -> assertThat(one).isEqualTo(equal).hasSameHashCodeAs(equal),
                () -> assertThat(one.hashCode()).isEqualTo(1),
                () -> assertThat(one).isNotEqualTo(empty).isNotEqualTo(null).isNotEqualTo("MUTABLE_GLOBALS"),
                () -> assertThat(one.toString()).isEqualTo("WasmFeatures[MUTABLE_GLOBALS]"),
                () -> assertThat(empty.toString()).isEqualTo("WasmFeatures[]"));
    }

    @Test
    @DisplayName("the first ten feature subsets have distinct hashes")
    void hashesFirstTenFeatureSubsetsApart() {
        final Set<Integer> hashes = new HashSet<>();
        final WasmFeature[] features = WasmFeature.values();
        for (int subset = 0; subset < 1 << 10; subset++) {
            WasmFeatures value = WasmFeatures.wasm1().without(WasmFeature.MUTABLE_GLOBALS);
            for (int bit = 0; bit < 10; bit++) {
                if ((subset & 1 << bit) != 0) {
                    value = value.with(features[bit]);
                }
            }
            hashes.add(value.hashCode());
        }

        assertThat(hashes).hasSize(1_024);
    }

    @Test
    @DisplayName("reference-taking operations reject null by parameter name")
    @SuppressWarnings("NullAway")
    void rejectsNullFeatures() {
        final WasmFeatures features = WasmFeatures.wasm1();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> features.has(null)).withMessage("feature"),
                () -> assertThatNullPointerException().isThrownBy(() -> features.with(null)).withMessage("feature"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> features.without(null))
                        .withMessage("feature"));
    }
}
