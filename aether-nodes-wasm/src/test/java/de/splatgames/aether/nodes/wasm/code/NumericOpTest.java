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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the complete scalar numeric opcode table.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NumericOpTest {

    /**
     * Canonical names in binary opcode order.
     */
    private static final List<String> EXPECTED_NAMES = List.of(
            "i32.eqz",
            "i32.eq",
            "i32.ne",
            "i32.lt_s",
            "i32.lt_u",
            "i32.gt_s",
            "i32.gt_u",
            "i32.le_s",
            "i32.le_u",
            "i32.ge_s",
            "i32.ge_u",
            "i64.eqz",
            "i64.eq",
            "i64.ne",
            "i64.lt_s",
            "i64.lt_u",
            "i64.gt_s",
            "i64.gt_u",
            "i64.le_s",
            "i64.le_u",
            "i64.ge_s",
            "i64.ge_u",
            "f32.eq",
            "f32.ne",
            "f32.lt",
            "f32.gt",
            "f32.le",
            "f32.ge",
            "f64.eq",
            "f64.ne",
            "f64.lt",
            "f64.gt",
            "f64.le",
            "f64.ge",
            "i32.clz",
            "i32.ctz",
            "i32.popcnt",
            "i32.add",
            "i32.sub",
            "i32.mul",
            "i32.div_s",
            "i32.div_u",
            "i32.rem_s",
            "i32.rem_u",
            "i32.and",
            "i32.or",
            "i32.xor",
            "i32.shl",
            "i32.shr_s",
            "i32.shr_u",
            "i32.rotl",
            "i32.rotr",
            "i64.clz",
            "i64.ctz",
            "i64.popcnt",
            "i64.add",
            "i64.sub",
            "i64.mul",
            "i64.div_s",
            "i64.div_u",
            "i64.rem_s",
            "i64.rem_u",
            "i64.and",
            "i64.or",
            "i64.xor",
            "i64.shl",
            "i64.shr_s",
            "i64.shr_u",
            "i64.rotl",
            "i64.rotr",
            "f32.abs",
            "f32.neg",
            "f32.ceil",
            "f32.floor",
            "f32.trunc",
            "f32.nearest",
            "f32.sqrt",
            "f32.add",
            "f32.sub",
            "f32.mul",
            "f32.div",
            "f32.min",
            "f32.max",
            "f32.copysign",
            "f64.abs",
            "f64.neg",
            "f64.ceil",
            "f64.floor",
            "f64.trunc",
            "f64.nearest",
            "f64.sqrt",
            "f64.add",
            "f64.sub",
            "f64.mul",
            "f64.div",
            "f64.min",
            "f64.max",
            "f64.copysign",
            "i32.wrap_i64",
            "i32.trunc_f32_s",
            "i32.trunc_f32_u",
            "i32.trunc_f64_s",
            "i32.trunc_f64_u",
            "i64.extend_i32_s",
            "i64.extend_i32_u",
            "i64.trunc_f32_s",
            "i64.trunc_f32_u",
            "i64.trunc_f64_s",
            "i64.trunc_f64_u",
            "f32.convert_i32_s",
            "f32.convert_i32_u",
            "f32.convert_i64_s",
            "f32.convert_i64_u",
            "f32.demote_f64",
            "f64.convert_i32_s",
            "f64.convert_i32_u",
            "f64.convert_i64_s",
            "f64.convert_i64_u",
            "f64.promote_f32",
            "i32.reinterpret_f32",
            "i64.reinterpret_f64",
            "f32.reinterpret_i32",
            "f64.reinterpret_i64",
            "i32.extend8_s",
            "i32.extend16_s",
            "i64.extend8_s",
            "i64.extend16_s",
            "i64.extend32_s",
            "i32.trunc_sat_f32_s",
            "i32.trunc_sat_f32_u",
            "i32.trunc_sat_f64_s",
            "i32.trunc_sat_f64_u",
            "i64.trunc_sat_f32_s",
            "i64.trunc_sat_f32_u",
            "i64.trunc_sat_f64_s",
            "i64.trunc_sat_f64_u");

    /**
     * Prefix and code pairs in binary order.
     */
    private static final int[] EXPECTED_KEYS = {
            0x0045,
            0x0046,
            0x0047,
            0x0048,
            0x0049,
            0x004A,
            0x004B,
            0x004C,
            0x004D,
            0x004E,
            0x004F,
            0x0050,
            0x0051,
            0x0052,
            0x0053,
            0x0054,
            0x0055,
            0x0056,
            0x0057,
            0x0058,
            0x0059,
            0x005A,
            0x005B,
            0x005C,
            0x005D,
            0x005E,
            0x005F,
            0x0060,
            0x0061,
            0x0062,
            0x0063,
            0x0064,
            0x0065,
            0x0066,
            0x0067,
            0x0068,
            0x0069,
            0x006A,
            0x006B,
            0x006C,
            0x006D,
            0x006E,
            0x006F,
            0x0070,
            0x0071,
            0x0072,
            0x0073,
            0x0074,
            0x0075,
            0x0076,
            0x0077,
            0x0078,
            0x0079,
            0x007A,
            0x007B,
            0x007C,
            0x007D,
            0x007E,
            0x007F,
            0x0080,
            0x0081,
            0x0082,
            0x0083,
            0x0084,
            0x0085,
            0x0086,
            0x0087,
            0x0088,
            0x0089,
            0x008A,
            0x008B,
            0x008C,
            0x008D,
            0x008E,
            0x008F,
            0x0090,
            0x0091,
            0x0092,
            0x0093,
            0x0094,
            0x0095,
            0x0096,
            0x0097,
            0x0098,
            0x0099,
            0x009A,
            0x009B,
            0x009C,
            0x009D,
            0x009E,
            0x009F,
            0x00A0,
            0x00A1,
            0x00A2,
            0x00A3,
            0x00A4,
            0x00A5,
            0x00A6,
            0x00A7,
            0x00A8,
            0x00A9,
            0x00AA,
            0x00AB,
            0x00AC,
            0x00AD,
            0x00AE,
            0x00AF,
            0x00B0,
            0x00B1,
            0x00B2,
            0x00B3,
            0x00B4,
            0x00B5,
            0x00B6,
            0x00B7,
            0x00B8,
            0x00B9,
            0x00BA,
            0x00BB,
            0x00BC,
            0x00BD,
            0x00BE,
            0x00BF,
            0x00C0,
            0x00C1,
            0x00C2,
            0x00C3,
            0x00C4,
            0xFC00,
            0xFC01,
            0xFC02,
            0xFC03,
            0xFC04,
            0xFC05,
            0xFC06,
            0xFC07};

    @Test
    @DisplayName("contains every numeric opcode once in binary order")
    void containsCompleteOrderedTable() {
        final NumericOp[] operations = NumericOp.values();
        final List<String> names = Arrays.stream(operations).map(NumericOp::watName).toList();
        final int[] keys = Arrays.stream(operations)
                .mapToInt(operation -> operation.prefix() << 8 | operation.code())
                .toArray();

        assertAll(
                () -> assertThat(operations).hasSize(136),
                () -> assertThat(names).containsExactlyElementsOf(EXPECTED_NAMES),
                () -> assertThat(keys).containsExactly(EXPECTED_KEYS),
                () -> assertThat(Arrays.stream(keys).distinct()).hasSize(136),
                () -> assertThat(Arrays.stream(operations)
                        .allMatch(operation -> operation.name().equals(
                                operation.watName().toUpperCase(Locale.ROOT).replace('.', '_')))).isTrue(),
                () -> assertThat(Arrays.stream(operations).map(NumericOp::toString))
                        .containsExactlyElementsOf(names));
    }

    @Test
    @DisplayName("exposes literal operand signatures and feature gates")
    void exposesSignaturesAndFeatures() {
        assertAll(
                () -> assertThat(NumericOp.I32_ADD.signature().params())
                        .containsExactly(NumType.I32, NumType.I32),
                () -> assertThat(NumericOp.I32_ADD.signature().results()).containsExactly(NumType.I32),
                () -> assertThat(NumericOp.I64_EQZ.signature().params()).containsExactly(NumType.I64),
                () -> assertThat(NumericOp.I64_EQZ.signature().results()).containsExactly(NumType.I32),
                () -> assertThat(NumericOp.F32_DEMOTE_F64.signature().params()).containsExactly(NumType.F64),
                () -> assertThat(NumericOp.F32_DEMOTE_F64.signature().results()).containsExactly(NumType.F32),
                () -> assertThat(NumericOp.I32_ADD.feature()).isNull(),
                () -> assertThat(NumericOp.I32_EXTEND8_S.feature())
                        .isEqualTo(WasmFeature.SIGN_EXTENSION),
                () -> assertThat(NumericOp.I64_TRUNC_SAT_F64_U.feature())
                        .isEqualTo(WasmFeature.NON_TRAPPING_FLOAT_TO_INT));
    }
}
