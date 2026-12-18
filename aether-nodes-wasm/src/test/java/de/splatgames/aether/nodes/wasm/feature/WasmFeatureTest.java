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

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the stable WebAssembly feature declaration order and mask capacity.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WasmFeatureTest {

    @Test
    @DisplayName("features have the stable declaration order")
    void hasStableDeclarationOrder() {
        assertThat(Arrays.stream(WasmFeature.values()).map(Enum::name).toList()).containsExactly(
                "MUTABLE_GLOBALS",
                "SIGN_EXTENSION",
                "NON_TRAPPING_FLOAT_TO_INT",
                "MULTI_VALUE",
                "REFERENCE_TYPES",
                "BULK_MEMORY",
                "BULK_MEMORY_OPT",
                "CALL_INDIRECT_OVERLONG",
                "SIMD",
                "RELAXED_SIMD",
                "TAIL_CALL",
                "EXTENDED_CONST",
                "FUNCTION_REFERENCES",
                "GC",
                "MULTI_MEMORY",
                "EXCEPTIONS",
                "MEMORY64",
                "BRANCH_HINTING");
    }

    @Test
    @DisplayName("all declared features fit the one-long representation")
    void fitsMaskRepresentation() {
        assertAll(
                () -> assertThat(WasmFeature.values()).hasSize(18),
                () -> assertThat(WasmFeature.values().length).isLessThanOrEqualTo(Long.SIZE));
    }
}
