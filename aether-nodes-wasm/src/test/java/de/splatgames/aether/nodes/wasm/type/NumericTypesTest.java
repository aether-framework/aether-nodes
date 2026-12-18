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

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies scalar and vector value-type bytes and text keywords.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NumericTypesTest {

    @Test
    @DisplayName("numeric types expose exact bytes and text keywords")
    void exposesNumericEncodings() {
        assertAll(
                () -> assertThat(NumType.I32.byteCode()).isEqualTo(0x7F),
                () -> assertThat(NumType.I64.byteCode()).isEqualTo(0x7E),
                () -> assertThat(NumType.F32.byteCode()).isEqualTo(0x7D),
                () -> assertThat(NumType.F64.byteCode()).isEqualTo(0x7C),
                () -> assertThat(NumType.I32.toString()).isEqualTo("i32"),
                () -> assertThat(NumType.I64.toString()).isEqualTo("i64"),
                () -> assertThat(NumType.F32.toString()).isEqualTo("f32"),
                () -> assertThat(NumType.F64.toString()).isEqualTo("f64"));
    }

    @Test
    @DisplayName("the vector type exposes its exact byte and keyword")
    void exposesVectorEncoding() {
        assertAll(
                () -> assertThat(VecType.values()).containsExactly(VecType.V128),
                () -> assertThat(VecType.V128.byteCode()).isEqualTo(0x7B),
                () -> assertThat(VecType.V128.toString()).isEqualTo("v128"));
    }
}
