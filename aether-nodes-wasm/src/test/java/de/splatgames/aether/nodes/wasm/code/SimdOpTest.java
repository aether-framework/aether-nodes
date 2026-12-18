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

package de.splatgames.aether.nodes.wasm.code;

import de.splatgames.aether.nodes.wasm.feature.WasmFeature;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.VecType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the complete fixed-width and relaxed SIMD opcode table.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SimdOpTest {

    /**
     * Reserved or dedicated sub-opcodes absent from the fixed-width operation table.
     */
    private static final Set<Integer> MISSING_CODES = Set.of(
            12, 154, 162, 165, 166, 175, 176, 178, 179, 180, 187,
            194, 197, 198, 207, 208, 210, 211, 212, 226, 238);

    @Test
    @DisplayName("contains every fixed-width and relaxed SIMD operation once in sub-opcode order")
    void containsCompleteOrderedTable() {
        final SimdOp[] operations = SimdOp.values();
        final int[] actualCodes = Arrays.stream(operations).mapToInt(SimdOp::code).toArray();
        final int[] expectedCodes = IntStream.rangeClosed(0, 275)
                .filter(code -> !MISSING_CODES.contains(code))
                .toArray();

        assertAll(
                () -> assertThat(operations).hasSize(255),
                () -> assertThat(actualCodes).containsExactly(expectedCodes),
                () -> assertThat(Arrays.stream(actualCodes).distinct()).hasSize(255),
                () -> assertThat(Arrays.stream(operations)
                        .noneMatch(operation -> operation.watName().equals("v128.const"))).isTrue(),
                () -> assertThat(Arrays.stream(operations)
                        .allMatch(operation -> operation.name().equals(
                                operation.watName().toUpperCase(Locale.ROOT).replace('.', '_')))).isTrue(),
                () -> assertThat(Arrays.stream(operations).filter(operation -> operation.code() < 256)
                        .map(SimdOp::feature).distinct()).containsExactly(WasmFeature.SIMD),
                () -> assertThat(Arrays.stream(operations).filter(operation -> operation.code() >= 256))
                        .hasSize(20).allMatch(operation -> operation.feature() == WasmFeature.RELAXED_SIMD));
    }

    @Test
    @DisplayName("classifies immediate forms, lane counts and natural alignments")
    void classifiesImmediates() {
        assertAll(
                () -> assertThat(SimdOp.V128_LOAD.immediate()).isEqualTo(SimdOp.Immediate.MEMORY),
                () -> assertThat(SimdOp.V128_LOAD.naturalAlign()).isEqualTo(4),
                () -> assertThat(SimdOp.V128_LOAD8_SPLAT.naturalAlign()).isZero(),
                () -> assertThat(SimdOp.V128_LOAD8_LANE.immediate())
                        .isEqualTo(SimdOp.Immediate.MEMORY_LANE),
                () -> assertThat(SimdOp.V128_LOAD8_LANE.laneCount()).isEqualTo(16),
                () -> assertThat(SimdOp.V128_STORE64_LANE.laneCount()).isEqualTo(2),
                () -> assertThat(SimdOp.I8X16_EXTRACT_LANE_S.immediate())
                        .isEqualTo(SimdOp.Immediate.LANE),
                () -> assertThat(SimdOp.I8X16_SHUFFLE.immediate()).isEqualTo(SimdOp.Immediate.SHUFFLE),
                () -> assertThat(SimdOp.I8X16_ADD.immediate()).isEqualTo(SimdOp.Immediate.NONE),
                () -> assertThat(SimdOp.I8X16_ADD.naturalAlign()).isEqualTo(-1));
    }

    @Test
    @DisplayName("exposes representative scalar and vector stack signatures")
    void exposesSignatures() {
        assertAll(
                () -> assertThat(SimdOp.I8X16_SPLAT.signature().params()).containsExactly(NumType.I32),
                () -> assertThat(SimdOp.I8X16_SPLAT.signature().results()).containsExactly(VecType.V128),
                () -> assertThat(SimdOp.I64X2_EXTRACT_LANE.signature().params())
                        .containsExactly(VecType.V128),
                () -> assertThat(SimdOp.I64X2_EXTRACT_LANE.signature().results())
                        .containsExactly(NumType.I64),
                () -> assertThat(SimdOp.V128_BITSELECT.signature().params())
                        .containsExactly(VecType.V128, VecType.V128, VecType.V128),
                () -> assertThat(SimdOp.V128_STORE.signature().results()).isEmpty());
    }

    @Test
    @DisplayName("describes relaxed SIMD operations with their signatures and metadata")
    void describesRelaxedOperations() {
        assertAll(
                () -> assertThat(SimdOp.I8X16_RELAXED_SWIZZLE.code()).isEqualTo(256),
                () -> assertThat(SimdOp.I8X16_RELAXED_SWIZZLE.signature().params())
                        .containsExactly(VecType.V128, VecType.V128),
                () -> assertThat(SimdOp.I8X16_RELAXED_SWIZZLE.signature().results())
                        .containsExactly(VecType.V128),
                () -> assertThat(SimdOp.I8X16_RELAXED_SWIZZLE.immediate()).isEqualTo(SimdOp.Immediate.NONE),
                () -> assertThat(SimdOp.I8X16_RELAXED_SWIZZLE.laneCount()).isZero(),
                () -> assertThat(SimdOp.I8X16_RELAXED_SWIZZLE.naturalAlign()).isEqualTo(-1),
                () -> assertThat(SimdOp.I32X4_RELAXED_TRUNC_F64X2_U_ZERO.signature().params())
                        .containsExactly(VecType.V128),
                () -> assertThat(SimdOp.F32X4_RELAXED_MADD.signature().params())
                        .containsExactly(VecType.V128, VecType.V128, VecType.V128),
                () -> assertThat(SimdOp.I32X4_RELAXED_DOT_I8X16_I7X16_ADD_S.code()).isEqualTo(275),
                () -> assertThat(SimdOp.I32X4_RELAXED_DOT_I8X16_I7X16_ADD_S.signature().params())
                        .containsExactly(VecType.V128, VecType.V128, VecType.V128),
                () -> assertThat(SimdOp.I8X16_RELAXED_SWIZZLE.toString())
                        .isEqualTo("i8x16.relaxed_swizzle"));
    }
}
