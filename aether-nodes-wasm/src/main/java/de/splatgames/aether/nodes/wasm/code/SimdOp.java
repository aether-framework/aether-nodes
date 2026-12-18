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
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.ValType;
import de.splatgames.aether.nodes.wasm.type.VecType;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.List;
import java.util.Objects;

/**
 * Catalogues fixed-width WebAssembly SIMD operations and their immediate shapes.
 *
 * <p>The table contains every standardized fixed-width and relaxed SIMD operation except {@code v128.const}, which has
 * a dedicated builder member. Signatures of memory operations omit the selected memory's address operand. Declaration
 * order follows unsigned sub-opcode order. Relaxed operations, whose sub-opcodes range from 256 through 275, require
 * {@link WasmFeature#RELAXED_SIMD}. Further standardized constants may be appended, so exhaustive switches require a
 * {@code default} arm.
 *
 * <h2>Thread safety</h2>
 * Constants and their function signatures are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CodeBuilder
 */
public enum SimdOp {
    /**
     * Implements {@code v128.load}.
     */
    V128_LOAD(
            0, "v128.load", List.of(), VecType.V128, Immediate.MEMORY, 0, 4),
    /**
     * Implements {@code v128.load8x8_s}.
     */
    V128_LOAD8X8_S(
            1, "v128.load8x8_s", List.of(), VecType.V128, Immediate.MEMORY, 0, 3),
    /**
     * Implements {@code v128.load8x8_u}.
     */
    V128_LOAD8X8_U(
            2, "v128.load8x8_u", List.of(), VecType.V128, Immediate.MEMORY, 0, 3),
    /**
     * Implements {@code v128.load16x4_s}.
     */
    V128_LOAD16X4_S(
            3, "v128.load16x4_s", List.of(), VecType.V128, Immediate.MEMORY, 0, 3),
    /**
     * Implements {@code v128.load16x4_u}.
     */
    V128_LOAD16X4_U(
            4, "v128.load16x4_u", List.of(), VecType.V128, Immediate.MEMORY, 0, 3),
    /**
     * Implements {@code v128.load32x2_s}.
     */
    V128_LOAD32X2_S(
            5, "v128.load32x2_s", List.of(), VecType.V128, Immediate.MEMORY, 0, 3),
    /**
     * Implements {@code v128.load32x2_u}.
     */
    V128_LOAD32X2_U(
            6, "v128.load32x2_u", List.of(), VecType.V128, Immediate.MEMORY, 0, 3),
    /**
     * Implements {@code v128.load8_splat}.
     */
    V128_LOAD8_SPLAT(
            7, "v128.load8_splat", List.of(), VecType.V128, Immediate.MEMORY, 0, 0),
    /**
     * Implements {@code v128.load16_splat}.
     */
    V128_LOAD16_SPLAT(
            8, "v128.load16_splat", List.of(), VecType.V128, Immediate.MEMORY, 0, 1),
    /**
     * Implements {@code v128.load32_splat}.
     */
    V128_LOAD32_SPLAT(
            9, "v128.load32_splat", List.of(), VecType.V128, Immediate.MEMORY, 0, 2),
    /**
     * Implements {@code v128.load64_splat}.
     */
    V128_LOAD64_SPLAT(
            10, "v128.load64_splat", List.of(), VecType.V128, Immediate.MEMORY, 0, 3),
    /**
     * Implements {@code v128.store}.
     */
    V128_STORE(
            11, "v128.store", List.of(VecType.V128), null, Immediate.MEMORY, 0, 4),
    /**
     * Implements {@code i8x16.shuffle}.
     */
    I8X16_SHUFFLE(
            13, "i8x16.shuffle", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.SHUFFLE, 0, -1),
    /**
     * Implements {@code i8x16.swizzle}.
     */
    I8X16_SWIZZLE(
            14, "i8x16.swizzle", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i8x16.splat}.
     */
    I8X16_SPLAT(
            15, "i8x16.splat", List.of(NumType.I32), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.splat}.
     */
    I16X8_SPLAT(
            16, "i16x8.splat", List.of(NumType.I32), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.splat}.
     */
    I32X4_SPLAT(
            17, "i32x4.splat", List.of(NumType.I32), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i64x2.splat}.
     */
    I64X2_SPLAT(
            18, "i64x2.splat", List.of(NumType.I64), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f32x4.splat}.
     */
    F32X4_SPLAT(
            19, "f32x4.splat", List.of(NumType.F32), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f64x2.splat}.
     */
    F64X2_SPLAT(
            20, "f64x2.splat", List.of(NumType.F64), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i8x16.extract_lane_s}.
     */
    I8X16_EXTRACT_LANE_S(
            21, "i8x16.extract_lane_s", List.of(VecType.V128), NumType.I32, Immediate.LANE, 16, -1),
    /**
     * Implements {@code i8x16.extract_lane_u}.
     */
    I8X16_EXTRACT_LANE_U(
            22, "i8x16.extract_lane_u", List.of(VecType.V128), NumType.I32, Immediate.LANE, 16, -1),
    /**
     * Implements {@code i8x16.replace_lane}.
     */
    I8X16_REPLACE_LANE(
            23, "i8x16.replace_lane", List.of(VecType.V128, NumType.I32), VecType.V128, Immediate.LANE, 16, -1),
    /**
     * Implements {@code i16x8.extract_lane_s}.
     */
    I16X8_EXTRACT_LANE_S(
            24, "i16x8.extract_lane_s", List.of(VecType.V128), NumType.I32, Immediate.LANE, 8, -1),
    /**
     * Implements {@code i16x8.extract_lane_u}.
     */
    I16X8_EXTRACT_LANE_U(
            25, "i16x8.extract_lane_u", List.of(VecType.V128), NumType.I32, Immediate.LANE, 8, -1),
    /**
     * Implements {@code i16x8.replace_lane}.
     */
    I16X8_REPLACE_LANE(
            26, "i16x8.replace_lane", List.of(VecType.V128, NumType.I32), VecType.V128, Immediate.LANE, 8, -1),
    /**
     * Implements {@code i32x4.extract_lane}.
     */
    I32X4_EXTRACT_LANE(
            27, "i32x4.extract_lane", List.of(VecType.V128), NumType.I32, Immediate.LANE, 4, -1),
    /**
     * Implements {@code i32x4.replace_lane}.
     */
    I32X4_REPLACE_LANE(
            28, "i32x4.replace_lane", List.of(VecType.V128, NumType.I32), VecType.V128, Immediate.LANE, 4, -1),
    /**
     * Implements {@code i64x2.extract_lane}.
     */
    I64X2_EXTRACT_LANE(
            29, "i64x2.extract_lane", List.of(VecType.V128), NumType.I64, Immediate.LANE, 2, -1),
    /**
     * Implements {@code i64x2.replace_lane}.
     */
    I64X2_REPLACE_LANE(
            30, "i64x2.replace_lane", List.of(VecType.V128, NumType.I64), VecType.V128, Immediate.LANE, 2, -1),
    /**
     * Implements {@code f32x4.extract_lane}.
     */
    F32X4_EXTRACT_LANE(
            31, "f32x4.extract_lane", List.of(VecType.V128), NumType.F32, Immediate.LANE, 4, -1),
    /**
     * Implements {@code f32x4.replace_lane}.
     */
    F32X4_REPLACE_LANE(
            32, "f32x4.replace_lane", List.of(VecType.V128, NumType.F32), VecType.V128, Immediate.LANE, 4, -1),
    /**
     * Implements {@code f64x2.extract_lane}.
     */
    F64X2_EXTRACT_LANE(
            33, "f64x2.extract_lane", List.of(VecType.V128), NumType.F64, Immediate.LANE, 2, -1),
    /**
     * Implements {@code f64x2.replace_lane}.
     */
    F64X2_REPLACE_LANE(
            34, "f64x2.replace_lane", List.of(VecType.V128, NumType.F64), VecType.V128, Immediate.LANE, 2, -1),
    /**
     * Implements {@code i8x16.eq}.
     */
    I8X16_EQ(
            35, "i8x16.eq", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i8x16.ne}.
     */
    I8X16_NE(
            36, "i8x16.ne", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i8x16.lt_s}.
     */
    I8X16_LT_S(
            37, "i8x16.lt_s", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i8x16.lt_u}.
     */
    I8X16_LT_U(
            38, "i8x16.lt_u", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i8x16.gt_s}.
     */
    I8X16_GT_S(
            39, "i8x16.gt_s", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i8x16.gt_u}.
     */
    I8X16_GT_U(
            40, "i8x16.gt_u", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i8x16.le_s}.
     */
    I8X16_LE_S(
            41, "i8x16.le_s", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i8x16.le_u}.
     */
    I8X16_LE_U(
            42, "i8x16.le_u", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i8x16.ge_s}.
     */
    I8X16_GE_S(
            43, "i8x16.ge_s", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i8x16.ge_u}.
     */
    I8X16_GE_U(
            44, "i8x16.ge_u", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.eq}.
     */
    I16X8_EQ(
            45, "i16x8.eq", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.ne}.
     */
    I16X8_NE(
            46, "i16x8.ne", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.lt_s}.
     */
    I16X8_LT_S(
            47, "i16x8.lt_s", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.lt_u}.
     */
    I16X8_LT_U(
            48, "i16x8.lt_u", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.gt_s}.
     */
    I16X8_GT_S(
            49, "i16x8.gt_s", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.gt_u}.
     */
    I16X8_GT_U(
            50, "i16x8.gt_u", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.le_s}.
     */
    I16X8_LE_S(
            51, "i16x8.le_s", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.le_u}.
     */
    I16X8_LE_U(
            52, "i16x8.le_u", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.ge_s}.
     */
    I16X8_GE_S(
            53, "i16x8.ge_s", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.ge_u}.
     */
    I16X8_GE_U(
            54, "i16x8.ge_u", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.eq}.
     */
    I32X4_EQ(
            55, "i32x4.eq", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.ne}.
     */
    I32X4_NE(
            56, "i32x4.ne", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.lt_s}.
     */
    I32X4_LT_S(
            57, "i32x4.lt_s", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.lt_u}.
     */
    I32X4_LT_U(
            58, "i32x4.lt_u", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.gt_s}.
     */
    I32X4_GT_S(
            59, "i32x4.gt_s", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.gt_u}.
     */
    I32X4_GT_U(
            60, "i32x4.gt_u", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.le_s}.
     */
    I32X4_LE_S(
            61, "i32x4.le_s", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.le_u}.
     */
    I32X4_LE_U(
            62, "i32x4.le_u", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.ge_s}.
     */
    I32X4_GE_S(
            63, "i32x4.ge_s", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.ge_u}.
     */
    I32X4_GE_U(
            64, "i32x4.ge_u", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f32x4.eq}.
     */
    F32X4_EQ(
            65, "f32x4.eq", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f32x4.ne}.
     */
    F32X4_NE(
            66, "f32x4.ne", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f32x4.lt}.
     */
    F32X4_LT(
            67, "f32x4.lt", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f32x4.gt}.
     */
    F32X4_GT(
            68, "f32x4.gt", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f32x4.le}.
     */
    F32X4_LE(
            69, "f32x4.le", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f32x4.ge}.
     */
    F32X4_GE(
            70, "f32x4.ge", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f64x2.eq}.
     */
    F64X2_EQ(
            71, "f64x2.eq", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f64x2.ne}.
     */
    F64X2_NE(
            72, "f64x2.ne", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f64x2.lt}.
     */
    F64X2_LT(
            73, "f64x2.lt", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f64x2.gt}.
     */
    F64X2_GT(
            74, "f64x2.gt", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f64x2.le}.
     */
    F64X2_LE(
            75, "f64x2.le", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f64x2.ge}.
     */
    F64X2_GE(
            76, "f64x2.ge", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code v128.not}.
     */
    V128_NOT(
            77, "v128.not", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code v128.and}.
     */
    V128_AND(
            78, "v128.and", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code v128.andnot}.
     */
    V128_ANDNOT(
            79, "v128.andnot", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code v128.or}.
     */
    V128_OR(
            80, "v128.or", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code v128.xor}.
     */
    V128_XOR(
            81, "v128.xor", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code v128.bitselect}.
     */
    V128_BITSELECT(
            82, "v128.bitselect", List.of(VecType.V128, VecType.V128, VecType.V128), VecType.V128,
            Immediate.NONE, 0, -1),
    /**
     * Implements {@code v128.any_true}.
     */
    V128_ANY_TRUE(
            83, "v128.any_true", List.of(VecType.V128), NumType.I32, Immediate.NONE, 0, -1),
    /**
     * Implements {@code v128.load8_lane}.
     */
    V128_LOAD8_LANE(
            84, "v128.load8_lane", List.of(VecType.V128), VecType.V128, Immediate.MEMORY_LANE, 16, 0),
    /**
     * Implements {@code v128.load16_lane}.
     */
    V128_LOAD16_LANE(
            85, "v128.load16_lane", List.of(VecType.V128), VecType.V128, Immediate.MEMORY_LANE, 8, 1),
    /**
     * Implements {@code v128.load32_lane}.
     */
    V128_LOAD32_LANE(
            86, "v128.load32_lane", List.of(VecType.V128), VecType.V128, Immediate.MEMORY_LANE, 4, 2),
    /**
     * Implements {@code v128.load64_lane}.
     */
    V128_LOAD64_LANE(
            87, "v128.load64_lane", List.of(VecType.V128), VecType.V128, Immediate.MEMORY_LANE, 2, 3),
    /**
     * Implements {@code v128.store8_lane}.
     */
    V128_STORE8_LANE(
            88, "v128.store8_lane", List.of(VecType.V128), null, Immediate.MEMORY_LANE, 16, 0),
    /**
     * Implements {@code v128.store16_lane}.
     */
    V128_STORE16_LANE(
            89, "v128.store16_lane", List.of(VecType.V128), null, Immediate.MEMORY_LANE, 8, 1),
    /**
     * Implements {@code v128.store32_lane}.
     */
    V128_STORE32_LANE(
            90, "v128.store32_lane", List.of(VecType.V128), null, Immediate.MEMORY_LANE, 4, 2),
    /**
     * Implements {@code v128.store64_lane}.
     */
    V128_STORE64_LANE(
            91, "v128.store64_lane", List.of(VecType.V128), null, Immediate.MEMORY_LANE, 2, 3),
    /**
     * Implements {@code v128.load32_zero}.
     */
    V128_LOAD32_ZERO(
            92, "v128.load32_zero", List.of(), VecType.V128, Immediate.MEMORY, 0, 2),
    /**
     * Implements {@code v128.load64_zero}.
     */
    V128_LOAD64_ZERO(
            93, "v128.load64_zero", List.of(), VecType.V128, Immediate.MEMORY, 0, 3),
    /**
     * Implements {@code f32x4.demote_f64x2_zero}.
     */
    F32X4_DEMOTE_F64X2_ZERO(
            94, "f32x4.demote_f64x2_zero", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f64x2.promote_low_f32x4}.
     */
    F64X2_PROMOTE_LOW_F32X4(
            95, "f64x2.promote_low_f32x4", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i8x16.abs}.
     */
    I8X16_ABS(
            96, "i8x16.abs", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i8x16.neg}.
     */
    I8X16_NEG(
            97, "i8x16.neg", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i8x16.popcnt}.
     */
    I8X16_POPCNT(
            98, "i8x16.popcnt", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i8x16.all_true}.
     */
    I8X16_ALL_TRUE(
            99, "i8x16.all_true", List.of(VecType.V128), NumType.I32, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i8x16.bitmask}.
     */
    I8X16_BITMASK(
            100, "i8x16.bitmask", List.of(VecType.V128), NumType.I32, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i8x16.narrow_i16x8_s}.
     */
    I8X16_NARROW_I16X8_S(
            101, "i8x16.narrow_i16x8_s", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i8x16.narrow_i16x8_u}.
     */
    I8X16_NARROW_I16X8_U(
            102, "i8x16.narrow_i16x8_u", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f32x4.ceil}.
     */
    F32X4_CEIL(
            103, "f32x4.ceil", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f32x4.floor}.
     */
    F32X4_FLOOR(
            104, "f32x4.floor", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f32x4.trunc}.
     */
    F32X4_TRUNC(
            105, "f32x4.trunc", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f32x4.nearest}.
     */
    F32X4_NEAREST(
            106, "f32x4.nearest", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i8x16.shl}.
     */
    I8X16_SHL(
            107, "i8x16.shl", List.of(VecType.V128, NumType.I32), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i8x16.shr_s}.
     */
    I8X16_SHR_S(
            108, "i8x16.shr_s", List.of(VecType.V128, NumType.I32), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i8x16.shr_u}.
     */
    I8X16_SHR_U(
            109, "i8x16.shr_u", List.of(VecType.V128, NumType.I32), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i8x16.add}.
     */
    I8X16_ADD(
            110, "i8x16.add", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i8x16.add_sat_s}.
     */
    I8X16_ADD_SAT_S(
            111, "i8x16.add_sat_s", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i8x16.add_sat_u}.
     */
    I8X16_ADD_SAT_U(
            112, "i8x16.add_sat_u", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i8x16.sub}.
     */
    I8X16_SUB(
            113, "i8x16.sub", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i8x16.sub_sat_s}.
     */
    I8X16_SUB_SAT_S(
            114, "i8x16.sub_sat_s", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i8x16.sub_sat_u}.
     */
    I8X16_SUB_SAT_U(
            115, "i8x16.sub_sat_u", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f64x2.ceil}.
     */
    F64X2_CEIL(
            116, "f64x2.ceil", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f64x2.floor}.
     */
    F64X2_FLOOR(
            117, "f64x2.floor", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i8x16.min_s}.
     */
    I8X16_MIN_S(
            118, "i8x16.min_s", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i8x16.min_u}.
     */
    I8X16_MIN_U(
            119, "i8x16.min_u", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i8x16.max_s}.
     */
    I8X16_MAX_S(
            120, "i8x16.max_s", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i8x16.max_u}.
     */
    I8X16_MAX_U(
            121, "i8x16.max_u", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f64x2.trunc}.
     */
    F64X2_TRUNC(
            122, "f64x2.trunc", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i8x16.avgr_u}.
     */
    I8X16_AVGR_U(
            123, "i8x16.avgr_u", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.extadd_pairwise_i8x16_s}.
     */
    I16X8_EXTADD_PAIRWISE_I8X16_S(
            124, "i16x8.extadd_pairwise_i8x16_s", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.extadd_pairwise_i8x16_u}.
     */
    I16X8_EXTADD_PAIRWISE_I8X16_U(
            125, "i16x8.extadd_pairwise_i8x16_u", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.extadd_pairwise_i16x8_s}.
     */
    I32X4_EXTADD_PAIRWISE_I16X8_S(
            126, "i32x4.extadd_pairwise_i16x8_s", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.extadd_pairwise_i16x8_u}.
     */
    I32X4_EXTADD_PAIRWISE_I16X8_U(
            127, "i32x4.extadd_pairwise_i16x8_u", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.abs}.
     */
    I16X8_ABS(
            128, "i16x8.abs", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.neg}.
     */
    I16X8_NEG(
            129, "i16x8.neg", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.q15mulr_sat_s}.
     */
    I16X8_Q15MULR_SAT_S(
            130, "i16x8.q15mulr_sat_s", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.all_true}.
     */
    I16X8_ALL_TRUE(
            131, "i16x8.all_true", List.of(VecType.V128), NumType.I32, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.bitmask}.
     */
    I16X8_BITMASK(
            132, "i16x8.bitmask", List.of(VecType.V128), NumType.I32, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.narrow_i32x4_s}.
     */
    I16X8_NARROW_I32X4_S(
            133, "i16x8.narrow_i32x4_s", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.narrow_i32x4_u}.
     */
    I16X8_NARROW_I32X4_U(
            134, "i16x8.narrow_i32x4_u", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.extend_low_i8x16_s}.
     */
    I16X8_EXTEND_LOW_I8X16_S(
            135, "i16x8.extend_low_i8x16_s", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.extend_high_i8x16_s}.
     */
    I16X8_EXTEND_HIGH_I8X16_S(
            136, "i16x8.extend_high_i8x16_s", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.extend_low_i8x16_u}.
     */
    I16X8_EXTEND_LOW_I8X16_U(
            137, "i16x8.extend_low_i8x16_u", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.extend_high_i8x16_u}.
     */
    I16X8_EXTEND_HIGH_I8X16_U(
            138, "i16x8.extend_high_i8x16_u", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.shl}.
     */
    I16X8_SHL(
            139, "i16x8.shl", List.of(VecType.V128, NumType.I32), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.shr_s}.
     */
    I16X8_SHR_S(
            140, "i16x8.shr_s", List.of(VecType.V128, NumType.I32), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.shr_u}.
     */
    I16X8_SHR_U(
            141, "i16x8.shr_u", List.of(VecType.V128, NumType.I32), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.add}.
     */
    I16X8_ADD(
            142, "i16x8.add", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.add_sat_s}.
     */
    I16X8_ADD_SAT_S(
            143, "i16x8.add_sat_s", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.add_sat_u}.
     */
    I16X8_ADD_SAT_U(
            144, "i16x8.add_sat_u", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.sub}.
     */
    I16X8_SUB(
            145, "i16x8.sub", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.sub_sat_s}.
     */
    I16X8_SUB_SAT_S(
            146, "i16x8.sub_sat_s", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.sub_sat_u}.
     */
    I16X8_SUB_SAT_U(
            147, "i16x8.sub_sat_u", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f64x2.nearest}.
     */
    F64X2_NEAREST(
            148, "f64x2.nearest", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.mul}.
     */
    I16X8_MUL(
            149, "i16x8.mul", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.min_s}.
     */
    I16X8_MIN_S(
            150, "i16x8.min_s", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.min_u}.
     */
    I16X8_MIN_U(
            151, "i16x8.min_u", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.max_s}.
     */
    I16X8_MAX_S(
            152, "i16x8.max_s", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.max_u}.
     */
    I16X8_MAX_U(
            153, "i16x8.max_u", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.avgr_u}.
     */
    I16X8_AVGR_U(
            155, "i16x8.avgr_u", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.extmul_low_i8x16_s}.
     */
    I16X8_EXTMUL_LOW_I8X16_S(
            156, "i16x8.extmul_low_i8x16_s", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.extmul_high_i8x16_s}.
     */
    I16X8_EXTMUL_HIGH_I8X16_S(
            157, "i16x8.extmul_high_i8x16_s", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.extmul_low_i8x16_u}.
     */
    I16X8_EXTMUL_LOW_I8X16_U(
            158, "i16x8.extmul_low_i8x16_u", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i16x8.extmul_high_i8x16_u}.
     */
    I16X8_EXTMUL_HIGH_I8X16_U(
            159, "i16x8.extmul_high_i8x16_u", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.abs}.
     */
    I32X4_ABS(
            160, "i32x4.abs", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.neg}.
     */
    I32X4_NEG(
            161, "i32x4.neg", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.all_true}.
     */
    I32X4_ALL_TRUE(
            163, "i32x4.all_true", List.of(VecType.V128), NumType.I32, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.bitmask}.
     */
    I32X4_BITMASK(
            164, "i32x4.bitmask", List.of(VecType.V128), NumType.I32, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.extend_low_i16x8_s}.
     */
    I32X4_EXTEND_LOW_I16X8_S(
            167, "i32x4.extend_low_i16x8_s", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.extend_high_i16x8_s}.
     */
    I32X4_EXTEND_HIGH_I16X8_S(
            168, "i32x4.extend_high_i16x8_s", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.extend_low_i16x8_u}.
     */
    I32X4_EXTEND_LOW_I16X8_U(
            169, "i32x4.extend_low_i16x8_u", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.extend_high_i16x8_u}.
     */
    I32X4_EXTEND_HIGH_I16X8_U(
            170, "i32x4.extend_high_i16x8_u", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.shl}.
     */
    I32X4_SHL(
            171, "i32x4.shl", List.of(VecType.V128, NumType.I32), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.shr_s}.
     */
    I32X4_SHR_S(
            172, "i32x4.shr_s", List.of(VecType.V128, NumType.I32), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.shr_u}.
     */
    I32X4_SHR_U(
            173, "i32x4.shr_u", List.of(VecType.V128, NumType.I32), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.add}.
     */
    I32X4_ADD(
            174, "i32x4.add", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.sub}.
     */
    I32X4_SUB(
            177, "i32x4.sub", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.mul}.
     */
    I32X4_MUL(
            181, "i32x4.mul", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.min_s}.
     */
    I32X4_MIN_S(
            182, "i32x4.min_s", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.min_u}.
     */
    I32X4_MIN_U(
            183, "i32x4.min_u", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.max_s}.
     */
    I32X4_MAX_S(
            184, "i32x4.max_s", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.max_u}.
     */
    I32X4_MAX_U(
            185, "i32x4.max_u", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.dot_i16x8_s}.
     */
    I32X4_DOT_I16X8_S(
            186, "i32x4.dot_i16x8_s", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.extmul_low_i16x8_s}.
     */
    I32X4_EXTMUL_LOW_I16X8_S(
            188, "i32x4.extmul_low_i16x8_s", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.extmul_high_i16x8_s}.
     */
    I32X4_EXTMUL_HIGH_I16X8_S(
            189, "i32x4.extmul_high_i16x8_s", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.extmul_low_i16x8_u}.
     */
    I32X4_EXTMUL_LOW_I16X8_U(
            190, "i32x4.extmul_low_i16x8_u", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.extmul_high_i16x8_u}.
     */
    I32X4_EXTMUL_HIGH_I16X8_U(
            191, "i32x4.extmul_high_i16x8_u", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i64x2.abs}.
     */
    I64X2_ABS(
            192, "i64x2.abs", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i64x2.neg}.
     */
    I64X2_NEG(
            193, "i64x2.neg", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i64x2.all_true}.
     */
    I64X2_ALL_TRUE(
            195, "i64x2.all_true", List.of(VecType.V128), NumType.I32, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i64x2.bitmask}.
     */
    I64X2_BITMASK(
            196, "i64x2.bitmask", List.of(VecType.V128), NumType.I32, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i64x2.extend_low_i32x4_s}.
     */
    I64X2_EXTEND_LOW_I32X4_S(
            199, "i64x2.extend_low_i32x4_s", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i64x2.extend_high_i32x4_s}.
     */
    I64X2_EXTEND_HIGH_I32X4_S(
            200, "i64x2.extend_high_i32x4_s", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i64x2.extend_low_i32x4_u}.
     */
    I64X2_EXTEND_LOW_I32X4_U(
            201, "i64x2.extend_low_i32x4_u", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i64x2.extend_high_i32x4_u}.
     */
    I64X2_EXTEND_HIGH_I32X4_U(
            202, "i64x2.extend_high_i32x4_u", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i64x2.shl}.
     */
    I64X2_SHL(
            203, "i64x2.shl", List.of(VecType.V128, NumType.I32), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i64x2.shr_s}.
     */
    I64X2_SHR_S(
            204, "i64x2.shr_s", List.of(VecType.V128, NumType.I32), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i64x2.shr_u}.
     */
    I64X2_SHR_U(
            205, "i64x2.shr_u", List.of(VecType.V128, NumType.I32), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i64x2.add}.
     */
    I64X2_ADD(
            206, "i64x2.add", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i64x2.sub}.
     */
    I64X2_SUB(
            209, "i64x2.sub", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i64x2.mul}.
     */
    I64X2_MUL(
            213, "i64x2.mul", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i64x2.eq}.
     */
    I64X2_EQ(
            214, "i64x2.eq", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i64x2.ne}.
     */
    I64X2_NE(
            215, "i64x2.ne", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i64x2.lt_s}.
     */
    I64X2_LT_S(
            216, "i64x2.lt_s", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i64x2.gt_s}.
     */
    I64X2_GT_S(
            217, "i64x2.gt_s", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i64x2.le_s}.
     */
    I64X2_LE_S(
            218, "i64x2.le_s", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i64x2.ge_s}.
     */
    I64X2_GE_S(
            219, "i64x2.ge_s", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i64x2.extmul_low_i32x4_s}.
     */
    I64X2_EXTMUL_LOW_I32X4_S(
            220, "i64x2.extmul_low_i32x4_s", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i64x2.extmul_high_i32x4_s}.
     */
    I64X2_EXTMUL_HIGH_I32X4_S(
            221, "i64x2.extmul_high_i32x4_s", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i64x2.extmul_low_i32x4_u}.
     */
    I64X2_EXTMUL_LOW_I32X4_U(
            222, "i64x2.extmul_low_i32x4_u", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i64x2.extmul_high_i32x4_u}.
     */
    I64X2_EXTMUL_HIGH_I32X4_U(
            223, "i64x2.extmul_high_i32x4_u", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f32x4.abs}.
     */
    F32X4_ABS(
            224, "f32x4.abs", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f32x4.neg}.
     */
    F32X4_NEG(
            225, "f32x4.neg", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f32x4.sqrt}.
     */
    F32X4_SQRT(
            227, "f32x4.sqrt", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f32x4.add}.
     */
    F32X4_ADD(
            228, "f32x4.add", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f32x4.sub}.
     */
    F32X4_SUB(
            229, "f32x4.sub", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f32x4.mul}.
     */
    F32X4_MUL(
            230, "f32x4.mul", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f32x4.div}.
     */
    F32X4_DIV(
            231, "f32x4.div", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f32x4.min}.
     */
    F32X4_MIN(
            232, "f32x4.min", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f32x4.max}.
     */
    F32X4_MAX(
            233, "f32x4.max", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f32x4.pmin}.
     */
    F32X4_PMIN(
            234, "f32x4.pmin", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f32x4.pmax}.
     */
    F32X4_PMAX(
            235, "f32x4.pmax", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f64x2.abs}.
     */
    F64X2_ABS(
            236, "f64x2.abs", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f64x2.neg}.
     */
    F64X2_NEG(
            237, "f64x2.neg", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f64x2.sqrt}.
     */
    F64X2_SQRT(
            239, "f64x2.sqrt", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f64x2.add}.
     */
    F64X2_ADD(
            240, "f64x2.add", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f64x2.sub}.
     */
    F64X2_SUB(
            241, "f64x2.sub", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f64x2.mul}.
     */
    F64X2_MUL(
            242, "f64x2.mul", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f64x2.div}.
     */
    F64X2_DIV(
            243, "f64x2.div", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f64x2.min}.
     */
    F64X2_MIN(
            244, "f64x2.min", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f64x2.max}.
     */
    F64X2_MAX(
            245, "f64x2.max", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f64x2.pmin}.
     */
    F64X2_PMIN(
            246, "f64x2.pmin", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f64x2.pmax}.
     */
    F64X2_PMAX(
            247, "f64x2.pmax", List.of(VecType.V128, VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.trunc_sat_f32x4_s}.
     */
    I32X4_TRUNC_SAT_F32X4_S(
            248, "i32x4.trunc_sat_f32x4_s", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.trunc_sat_f32x4_u}.
     */
    I32X4_TRUNC_SAT_F32X4_U(
            249, "i32x4.trunc_sat_f32x4_u", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f32x4.convert_i32x4_s}.
     */
    F32X4_CONVERT_I32X4_S(
            250, "f32x4.convert_i32x4_s", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f32x4.convert_i32x4_u}.
     */
    F32X4_CONVERT_I32X4_U(
            251, "f32x4.convert_i32x4_u", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.trunc_sat_f64x2_s_zero}.
     */
    I32X4_TRUNC_SAT_F64X2_S_ZERO(
            252, "i32x4.trunc_sat_f64x2_s_zero", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i32x4.trunc_sat_f64x2_u_zero}.
     */
    I32X4_TRUNC_SAT_F64X2_U_ZERO(
            253, "i32x4.trunc_sat_f64x2_u_zero", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f64x2.convert_low_i32x4_s}.
     */
    F64X2_CONVERT_LOW_I32X4_S(
            254, "f64x2.convert_low_i32x4_s", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code f64x2.convert_low_i32x4_u}.
     */
    F64X2_CONVERT_LOW_I32X4_U(
            255, "f64x2.convert_low_i32x4_u", List.of(VecType.V128), VecType.V128, Immediate.NONE, 0, -1),
    /**
     * Implements {@code i8x16.relaxed_swizzle}.
     */
    I8X16_RELAXED_SWIZZLE(
            256, "i8x16.relaxed_swizzle", List.of(VecType.V128, VecType.V128), VecType.V128,
            Immediate.NONE, 0, -1, WasmFeature.RELAXED_SIMD),
    /**
     * Implements {@code i32x4.relaxed_trunc_f32x4_s}.
     */
    I32X4_RELAXED_TRUNC_F32X4_S(
            257, "i32x4.relaxed_trunc_f32x4_s", List.of(VecType.V128), VecType.V128,
            Immediate.NONE, 0, -1, WasmFeature.RELAXED_SIMD),
    /**
     * Implements {@code i32x4.relaxed_trunc_f32x4_u}.
     */
    I32X4_RELAXED_TRUNC_F32X4_U(
            258, "i32x4.relaxed_trunc_f32x4_u", List.of(VecType.V128), VecType.V128,
            Immediate.NONE, 0, -1, WasmFeature.RELAXED_SIMD),
    /**
     * Implements {@code i32x4.relaxed_trunc_f64x2_s_zero}.
     */
    I32X4_RELAXED_TRUNC_F64X2_S_ZERO(
            259, "i32x4.relaxed_trunc_f64x2_s_zero", List.of(VecType.V128), VecType.V128,
            Immediate.NONE, 0, -1, WasmFeature.RELAXED_SIMD),
    /**
     * Implements {@code i32x4.relaxed_trunc_f64x2_u_zero}.
     */
    I32X4_RELAXED_TRUNC_F64X2_U_ZERO(
            260, "i32x4.relaxed_trunc_f64x2_u_zero", List.of(VecType.V128), VecType.V128,
            Immediate.NONE, 0, -1, WasmFeature.RELAXED_SIMD),
    /**
     * Implements {@code f32x4.relaxed_madd}.
     */
    F32X4_RELAXED_MADD(
            261, "f32x4.relaxed_madd", List.of(VecType.V128, VecType.V128, VecType.V128), VecType.V128,
            Immediate.NONE, 0, -1, WasmFeature.RELAXED_SIMD),
    /**
     * Implements {@code f32x4.relaxed_nmadd}.
     */
    F32X4_RELAXED_NMADD(
            262, "f32x4.relaxed_nmadd", List.of(VecType.V128, VecType.V128, VecType.V128), VecType.V128,
            Immediate.NONE, 0, -1, WasmFeature.RELAXED_SIMD),
    /**
     * Implements {@code f64x2.relaxed_madd}.
     */
    F64X2_RELAXED_MADD(
            263, "f64x2.relaxed_madd", List.of(VecType.V128, VecType.V128, VecType.V128), VecType.V128,
            Immediate.NONE, 0, -1, WasmFeature.RELAXED_SIMD),
    /**
     * Implements {@code f64x2.relaxed_nmadd}.
     */
    F64X2_RELAXED_NMADD(
            264, "f64x2.relaxed_nmadd", List.of(VecType.V128, VecType.V128, VecType.V128), VecType.V128,
            Immediate.NONE, 0, -1, WasmFeature.RELAXED_SIMD),
    /**
     * Implements {@code i8x16.relaxed_laneselect}.
     */
    I8X16_RELAXED_LANESELECT(
            265, "i8x16.relaxed_laneselect", List.of(VecType.V128, VecType.V128, VecType.V128), VecType.V128,
            Immediate.NONE, 0, -1, WasmFeature.RELAXED_SIMD),
    /**
     * Implements {@code i16x8.relaxed_laneselect}.
     */
    I16X8_RELAXED_LANESELECT(
            266, "i16x8.relaxed_laneselect", List.of(VecType.V128, VecType.V128, VecType.V128), VecType.V128,
            Immediate.NONE, 0, -1, WasmFeature.RELAXED_SIMD),
    /**
     * Implements {@code i32x4.relaxed_laneselect}.
     */
    I32X4_RELAXED_LANESELECT(
            267, "i32x4.relaxed_laneselect", List.of(VecType.V128, VecType.V128, VecType.V128), VecType.V128,
            Immediate.NONE, 0, -1, WasmFeature.RELAXED_SIMD),
    /**
     * Implements {@code i64x2.relaxed_laneselect}.
     */
    I64X2_RELAXED_LANESELECT(
            268, "i64x2.relaxed_laneselect", List.of(VecType.V128, VecType.V128, VecType.V128), VecType.V128,
            Immediate.NONE, 0, -1, WasmFeature.RELAXED_SIMD),
    /**
     * Implements {@code f32x4.relaxed_min}.
     */
    F32X4_RELAXED_MIN(
            269, "f32x4.relaxed_min", List.of(VecType.V128, VecType.V128), VecType.V128,
            Immediate.NONE, 0, -1, WasmFeature.RELAXED_SIMD),
    /**
     * Implements {@code f32x4.relaxed_max}.
     */
    F32X4_RELAXED_MAX(
            270, "f32x4.relaxed_max", List.of(VecType.V128, VecType.V128), VecType.V128,
            Immediate.NONE, 0, -1, WasmFeature.RELAXED_SIMD),
    /**
     * Implements {@code f64x2.relaxed_min}.
     */
    F64X2_RELAXED_MIN(
            271, "f64x2.relaxed_min", List.of(VecType.V128, VecType.V128), VecType.V128,
            Immediate.NONE, 0, -1, WasmFeature.RELAXED_SIMD),
    /**
     * Implements {@code f64x2.relaxed_max}.
     */
    F64X2_RELAXED_MAX(
            272, "f64x2.relaxed_max", List.of(VecType.V128, VecType.V128), VecType.V128,
            Immediate.NONE, 0, -1, WasmFeature.RELAXED_SIMD),
    /**
     * Implements {@code i16x8.relaxed_q15mulr_s}.
     */
    I16X8_RELAXED_Q15MULR_S(
            273, "i16x8.relaxed_q15mulr_s", List.of(VecType.V128, VecType.V128), VecType.V128,
            Immediate.NONE, 0, -1, WasmFeature.RELAXED_SIMD),
    /**
     * Implements {@code i16x8.relaxed_dot_i8x16_i7x16_s}.
     */
    I16X8_RELAXED_DOT_I8X16_I7X16_S(
            274, "i16x8.relaxed_dot_i8x16_i7x16_s", List.of(VecType.V128, VecType.V128), VecType.V128,
            Immediate.NONE, 0, -1, WasmFeature.RELAXED_SIMD),
    /**
     * Implements {@code i32x4.relaxed_dot_i8x16_i7x16_add_s}.
     */
    I32X4_RELAXED_DOT_I8X16_I7X16_ADD_S(
            275, "i32x4.relaxed_dot_i8x16_i7x16_add_s",
            List.of(VecType.V128, VecType.V128, VecType.V128), VecType.V128,
            Immediate.NONE, 0, -1, WasmFeature.RELAXED_SIMD);

    /**
     * Classifies the immediate bytes required after a SIMD sub-opcode.
     *
     * <p>New immediate categories may be appended in later releases, so exhaustive switches require a
     * {@code default} arm.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Immediate {
        /**
         * No immediate follows the sub-opcode.
         */
        NONE,
        /**
         * One unsigned lane byte follows the sub-opcode.
         */
        LANE,
        /**
         * A memory argument follows the sub-opcode.
         */
        MEMORY,
        /**
         * A memory argument and then one unsigned lane byte follow the sub-opcode.
         */
        MEMORY_LANE,
        /**
         * Sixteen unsigned lane bytes follow the sub-opcode.
         */
        SHUFFLE
    }

    /**
     * Unsigned sub-opcode following prefix {@code 0xFD}.
     */
    private final int code;

    /**
     * Canonical WebAssembly text name.
     */
    @NotNull
    private final String watName;

    /**
     * Resolved signature excluding memory addresses.
     */
    @NotNull
    private final FuncType signature;

    /**
     * Immediate category.
     */
    @NotNull
    private final Immediate immediate;

    /**
     * Lane count for lane-bearing operations, otherwise zero.
     */
    private final int laneCount;

    /**
     * Natural alignment exponent for memory operations, otherwise negative one.
     */
    private final int naturalAlign;

    /**
     * Proposal feature that introduces the operation.
     */
    @NotNull
    private final WasmFeature feature;

    /**
     * Creates one fixed-width SIMD operation descriptor.
     *
     * @param code unsigned prefixed sub-opcode
     * @param watName canonical text-format name
     * @param params operand types, excluding a memory address
     * @param result optional single result type
     * @param immediate immediate category
     * @param laneCount valid lane count, or zero
     * @param naturalAlign natural alignment exponent, or negative one
     * @throws NullPointerException if {@code watName}, {@code params}, a parameter or {@code immediate} is {@code null}
     */
    SimdOp(final int code,
            @NotNull final String watName,
            @NotNull final List<ValType> params,
            @Nullable final ValType result,
            @NotNull final Immediate immediate,
            final int laneCount,
            final int naturalAlign) {
        this(code, watName, params, result, immediate, laneCount, naturalAlign, WasmFeature.SIMD);
    }

    /**
     * Creates one immutable SIMD operation descriptor with its proposal feature.
     *
     * @param code unsigned prefixed sub-opcode
     * @param watName canonical text-format name
     * @param params operand types, excluding a memory address
     * @param result optional single result type
     * @param immediate immediate category
     * @param laneCount valid lane count, or zero
     * @param naturalAlign natural alignment exponent, or negative one
     * @param feature proposal feature that introduces the operation
     * @throws NullPointerException if {@code watName}, {@code params}, a parameter, {@code immediate} or
     *         {@code feature} is {@code null}
     */
    SimdOp(final int code,
            @NotNull final String watName,
            @NotNull final List<ValType> params,
            @Nullable final ValType result,
            @NotNull final Immediate immediate,
            final int laneCount,
            final int naturalAlign,
            @NotNull final WasmFeature feature) {
        this.code = code;
        this.watName = Objects.requireNonNull(watName, "watName");
        this.signature = FuncType.of(params, result == null ? List.of() : List.of(result));
        this.immediate = Objects.requireNonNull(immediate, "immediate");
        this.laneCount = laneCount;
        this.naturalAlign = naturalAlign;
        this.feature = Objects.requireNonNull(feature, "feature");
    }

    /**
     * Returns the unsigned sub-opcode after prefix {@code 0xFD}.
     *
     * @return the non-negative sub-opcode
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    @Contract(pure = true)
    public int code() {
        return this.code;
    }

    /**
     * Returns the canonical WebAssembly text-format instruction name.
     *
     * @return the lower-case dotted instruction name
     */
    @NotNull
    @Contract(pure = true)
    public String watName() {
        return this.watName;
    }

    /**
     * Returns the stack signature excluding the address operand of memory operations.
     *
     * @return the immutable function-shaped stack signature
     */
    @NotNull
    @Contract(pure = true)
    public FuncType signature() {
        return this.signature;
    }

    /**
     * Returns the immediate category required by the binary encoding.
     *
     * @return the immediate category
     */
    @NotNull
    @Contract(pure = true)
    public Immediate immediate() {
        return this.immediate;
    }

    /**
     * Returns the number of lanes accepted by a lane immediate.
     *
     * @return 16, 8, 4 or 2 for lane-bearing operations; otherwise zero
     */
    @Range(from = 0, to = 16)
    @Contract(pure = true)
    public int laneCount() {
        return this.laneCount;
    }

    /**
     * Returns the natural memory-alignment exponent.
     *
     * @return zero through four for memory operations; otherwise negative one
     */
    @Range(from = -1, to = 4)
    @Contract(pure = true)
    public int naturalAlign() {
        return this.naturalAlign;
    }

    /**
     * Returns the proposal feature that introduces the operation.
     *
     * <p>Fixed-width operations return {@link WasmFeature#SIMD}; relaxed operations return
     * {@link WasmFeature#RELAXED_SIMD}. Code builders also require {@code SIMD} for every operation because it
     * introduces {@code v128}.
     *
     * @return the proposal feature that introduces the operation
     */
    @NotNull
    @Contract(pure = true)
    public WasmFeature feature() {
        return this.feature;
    }

    /**
     * Returns the canonical WebAssembly text-format name.
     *
     * @return {@link #watName()}
     */
    @NotNull
    @Override
    public String toString() {
        return this.watName;
    }
}
