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

import de.splatgames.aether.nodes.wasm.type.NumType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the complete scalar memory opcode table.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MemoryOpTest {

    /**
     * Canonical names in opcode order.
     */
    private static final List<String> EXPECTED_NAMES = List.of(
            "i32.load", "i64.load", "f32.load", "f64.load",
            "i32.load8_s", "i32.load8_u", "i32.load16_s", "i32.load16_u",
            "i64.load8_s", "i64.load8_u", "i64.load16_s", "i64.load16_u",
            "i64.load32_s", "i64.load32_u", "i32.store", "i64.store",
            "f32.store", "f64.store", "i32.store8", "i32.store16",
            "i64.store8", "i64.store16", "i64.store32");

    /**
     * Natural alignment exponents in opcode order.
     */
    private static final int[] EXPECTED_ALIGNMENTS = {
            2, 3, 2, 3, 0, 0, 1, 1, 0, 0, 1, 1, 2, 2, 2, 3, 2, 3, 0, 1, 0, 1, 2};

    /**
     * Loaded or stored value types in opcode order.
     */
    private static final List<NumType> EXPECTED_TYPES = List.of(
            NumType.I32, NumType.I64, NumType.F32, NumType.F64,
            NumType.I32, NumType.I32, NumType.I32, NumType.I32,
            NumType.I64, NumType.I64, NumType.I64, NumType.I64,
            NumType.I64, NumType.I64, NumType.I32, NumType.I64,
            NumType.F32, NumType.F64, NumType.I32, NumType.I32,
            NumType.I64, NumType.I64, NumType.I64);

    @Test
    @DisplayName("contains every scalar memory opcode once in binary order")
    void containsCompleteOrderedTable() {
        final MemoryOp[] operations = MemoryOp.values();
        final List<String> names = Arrays.stream(operations).map(MemoryOp::watName).toList();
        final int[] codes = Arrays.stream(operations).mapToInt(MemoryOp::code).toArray();
        final int[] alignments = Arrays.stream(operations).mapToInt(MemoryOp::naturalAlign).toArray();
        final List<NumType> types = Arrays.stream(operations).map(MemoryOp::valueType).toList();

        assertAll(
                () -> assertThat(operations).hasSize(23),
                () -> assertThat(names).containsExactlyElementsOf(EXPECTED_NAMES),
                () -> assertThat(codes).containsExactly(
                        0x28, 0x29, 0x2A, 0x2B, 0x2C, 0x2D, 0x2E, 0x2F,
                        0x30, 0x31, 0x32, 0x33, 0x34, 0x35, 0x36, 0x37,
                        0x38, 0x39, 0x3A, 0x3B, 0x3C, 0x3D, 0x3E),
                () -> assertThat(alignments).containsExactly(EXPECTED_ALIGNMENTS),
                () -> assertThat(types).containsExactlyElementsOf(EXPECTED_TYPES),
                () -> assertThat(Arrays.stream(operations).limit(14).allMatch(MemoryOp::isLoad)).isTrue(),
                () -> assertThat(Arrays.stream(operations).skip(14).noneMatch(MemoryOp::isLoad)).isTrue(),
                () -> assertThat(Arrays.stream(operations)
                        .allMatch(operation -> operation.name().equals(
                                operation.watName().toUpperCase(Locale.ROOT).replace('.', '_')))).isTrue(),
                () -> assertThat(Arrays.stream(operations).map(MemoryOp::toString))
                        .containsExactlyElementsOf(names));
    }
}
