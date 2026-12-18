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

package de.splatgames.aether.nodes.emit.c;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the frozen exact-width C integer type table.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CIntTypeTest {

    @Test
    @DisplayName("constants retain their frozen declaration order and properties")
    void exposesFrozenTypeTable() {
        assertAll(
                () -> assertThat(CIntType.values()).containsExactly(
                        CIntType.INT8, CIntType.INT16, CIntType.INT32, CIntType.INT64,
                        CIntType.UINT8, CIntType.UINT16, CIntType.UINT32, CIntType.UINT64),
                () -> assertThat(CIntType.values()).extracting(CIntType::spelling).containsExactly(
                        "int8_t", "int16_t", "int32_t", "int64_t",
                        "uint8_t", "uint16_t", "uint32_t", "uint64_t"),
                () -> assertThat(CIntType.values()).extracting(CIntType::bits).containsExactly(
                        8, 16, 32, 64, 8, 16, 32, 64),
                () -> assertThat(CIntType.values()).extracting(CIntType::signed).containsExactly(
                        true, true, true, true, false, false, false, false));
    }

    @Test
    @DisplayName("signed and unsigned counterparts preserve exact width")
    void exposesCounterparts() {
        assertAll(
                () -> assertThat(CIntType.INT8.unsignedCounterpart()).isEqualTo(CIntType.UINT8),
                () -> assertThat(CIntType.INT16.unsignedCounterpart()).isEqualTo(CIntType.UINT16),
                () -> assertThat(CIntType.INT32.unsignedCounterpart()).isEqualTo(CIntType.UINT32),
                () -> assertThat(CIntType.INT64.unsignedCounterpart()).isEqualTo(CIntType.UINT64),
                () -> assertThat(CIntType.UINT8.unsignedCounterpart()).isEqualTo(CIntType.UINT8),
                () -> assertThat(CIntType.UINT16.signedCounterpart()).isEqualTo(CIntType.INT16),
                () -> assertThat(CIntType.UINT32.signedCounterpart()).isEqualTo(CIntType.INT32),
                () -> assertThat(CIntType.UINT64.signedCounterpart()).isEqualTo(CIntType.INT64));
    }

    @Test
    @DisplayName("range membership follows signed values and the UINT64 bit-pattern convention")
    void checksRanges() {
        assertAll(
                () -> assertThat(CIntType.INT8.contains(-128)).isTrue(),
                () -> assertThat(CIntType.INT8.contains(127)).isTrue(),
                () -> assertThat(CIntType.INT8.contains(-129)).isFalse(),
                () -> assertThat(CIntType.INT8.contains(128)).isFalse(),
                () -> assertThat(CIntType.UINT32.contains(4_294_967_295L)).isTrue(),
                () -> assertThat(CIntType.UINT32.contains(-1)).isFalse(),
                () -> assertThat(CIntType.UINT64.contains(-1)).isTrue());
    }
}
