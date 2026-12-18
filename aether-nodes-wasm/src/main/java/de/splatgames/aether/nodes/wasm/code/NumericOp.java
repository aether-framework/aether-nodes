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
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.List;
import java.util.Objects;

/**
 * Catalogues scalar WebAssembly numeric instructions and their checked stack signatures.
 *
 * <p>Declaration order follows binary opcode order. A zero {@link #prefix()} denotes a one-byte opcode; prefix
 * {@code 0xFC} denotes an unsigned sub-opcode. A {@code null} {@link #feature()} identifies a WebAssembly 1.0
 * operation.
 * New standardized constants may be appended in later releases, so exhaustive switches require a {@code default} arm.
 *
 * <h2>Thread safety</h2>
 * Constants and their function signatures are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CodeBuilder
 */
public enum NumericOp {
    /**
     * Implements {@code i32.eqz}.
     */
    I32_EQZ(0x00, 0x45, "i32.eqz", List.of(NumType.I32), NumType.I32, null),
    /**
     * Implements {@code i32.eq}.
     */
    I32_EQ(0x00, 0x46, "i32.eq", List.of(NumType.I32, NumType.I32), NumType.I32, null),
    /**
     * Implements {@code i32.ne}.
     */
    I32_NE(0x00, 0x47, "i32.ne", List.of(NumType.I32, NumType.I32), NumType.I32, null),
    /**
     * Implements {@code i32.lt_s}.
     */
    I32_LT_S(0x00, 0x48, "i32.lt_s", List.of(NumType.I32, NumType.I32), NumType.I32, null),
    /**
     * Implements {@code i32.lt_u}.
     */
    I32_LT_U(0x00, 0x49, "i32.lt_u", List.of(NumType.I32, NumType.I32), NumType.I32, null),
    /**
     * Implements {@code i32.gt_s}.
     */
    I32_GT_S(0x00, 0x4A, "i32.gt_s", List.of(NumType.I32, NumType.I32), NumType.I32, null),
    /**
     * Implements {@code i32.gt_u}.
     */
    I32_GT_U(0x00, 0x4B, "i32.gt_u", List.of(NumType.I32, NumType.I32), NumType.I32, null),
    /**
     * Implements {@code i32.le_s}.
     */
    I32_LE_S(0x00, 0x4C, "i32.le_s", List.of(NumType.I32, NumType.I32), NumType.I32, null),
    /**
     * Implements {@code i32.le_u}.
     */
    I32_LE_U(0x00, 0x4D, "i32.le_u", List.of(NumType.I32, NumType.I32), NumType.I32, null),
    /**
     * Implements {@code i32.ge_s}.
     */
    I32_GE_S(0x00, 0x4E, "i32.ge_s", List.of(NumType.I32, NumType.I32), NumType.I32, null),
    /**
     * Implements {@code i32.ge_u}.
     */
    I32_GE_U(0x00, 0x4F, "i32.ge_u", List.of(NumType.I32, NumType.I32), NumType.I32, null),
    /**
     * Implements {@code i64.eqz}.
     */
    I64_EQZ(0x00, 0x50, "i64.eqz", List.of(NumType.I64), NumType.I32, null),
    /**
     * Implements {@code i64.eq}.
     */
    I64_EQ(0x00, 0x51, "i64.eq", List.of(NumType.I64, NumType.I64), NumType.I32, null),
    /**
     * Implements {@code i64.ne}.
     */
    I64_NE(0x00, 0x52, "i64.ne", List.of(NumType.I64, NumType.I64), NumType.I32, null),
    /**
     * Implements {@code i64.lt_s}.
     */
    I64_LT_S(0x00, 0x53, "i64.lt_s", List.of(NumType.I64, NumType.I64), NumType.I32, null),
    /**
     * Implements {@code i64.lt_u}.
     */
    I64_LT_U(0x00, 0x54, "i64.lt_u", List.of(NumType.I64, NumType.I64), NumType.I32, null),
    /**
     * Implements {@code i64.gt_s}.
     */
    I64_GT_S(0x00, 0x55, "i64.gt_s", List.of(NumType.I64, NumType.I64), NumType.I32, null),
    /**
     * Implements {@code i64.gt_u}.
     */
    I64_GT_U(0x00, 0x56, "i64.gt_u", List.of(NumType.I64, NumType.I64), NumType.I32, null),
    /**
     * Implements {@code i64.le_s}.
     */
    I64_LE_S(0x00, 0x57, "i64.le_s", List.of(NumType.I64, NumType.I64), NumType.I32, null),
    /**
     * Implements {@code i64.le_u}.
     */
    I64_LE_U(0x00, 0x58, "i64.le_u", List.of(NumType.I64, NumType.I64), NumType.I32, null),
    /**
     * Implements {@code i64.ge_s}.
     */
    I64_GE_S(0x00, 0x59, "i64.ge_s", List.of(NumType.I64, NumType.I64), NumType.I32, null),
    /**
     * Implements {@code i64.ge_u}.
     */
    I64_GE_U(0x00, 0x5A, "i64.ge_u", List.of(NumType.I64, NumType.I64), NumType.I32, null),
    /**
     * Implements {@code f32.eq}.
     */
    F32_EQ(0x00, 0x5B, "f32.eq", List.of(NumType.F32, NumType.F32), NumType.I32, null),
    /**
     * Implements {@code f32.ne}.
     */
    F32_NE(0x00, 0x5C, "f32.ne", List.of(NumType.F32, NumType.F32), NumType.I32, null),
    /**
     * Implements {@code f32.lt}.
     */
    F32_LT(0x00, 0x5D, "f32.lt", List.of(NumType.F32, NumType.F32), NumType.I32, null),
    /**
     * Implements {@code f32.gt}.
     */
    F32_GT(0x00, 0x5E, "f32.gt", List.of(NumType.F32, NumType.F32), NumType.I32, null),
    /**
     * Implements {@code f32.le}.
     */
    F32_LE(0x00, 0x5F, "f32.le", List.of(NumType.F32, NumType.F32), NumType.I32, null),
    /**
     * Implements {@code f32.ge}.
     */
    F32_GE(0x00, 0x60, "f32.ge", List.of(NumType.F32, NumType.F32), NumType.I32, null),
    /**
     * Implements {@code f64.eq}.
     */
    F64_EQ(0x00, 0x61, "f64.eq", List.of(NumType.F64, NumType.F64), NumType.I32, null),
    /**
     * Implements {@code f64.ne}.
     */
    F64_NE(0x00, 0x62, "f64.ne", List.of(NumType.F64, NumType.F64), NumType.I32, null),
    /**
     * Implements {@code f64.lt}.
     */
    F64_LT(0x00, 0x63, "f64.lt", List.of(NumType.F64, NumType.F64), NumType.I32, null),
    /**
     * Implements {@code f64.gt}.
     */
    F64_GT(0x00, 0x64, "f64.gt", List.of(NumType.F64, NumType.F64), NumType.I32, null),
    /**
     * Implements {@code f64.le}.
     */
    F64_LE(0x00, 0x65, "f64.le", List.of(NumType.F64, NumType.F64), NumType.I32, null),
    /**
     * Implements {@code f64.ge}.
     */
    F64_GE(0x00, 0x66, "f64.ge", List.of(NumType.F64, NumType.F64), NumType.I32, null),
    /**
     * Implements {@code i32.clz}.
     */
    I32_CLZ(0x00, 0x67, "i32.clz", List.of(NumType.I32), NumType.I32, null),
    /**
     * Implements {@code i32.ctz}.
     */
    I32_CTZ(0x00, 0x68, "i32.ctz", List.of(NumType.I32), NumType.I32, null),
    /**
     * Implements {@code i32.popcnt}.
     */
    I32_POPCNT(0x00, 0x69, "i32.popcnt", List.of(NumType.I32), NumType.I32, null),
    /**
     * Implements {@code i32.add}.
     */
    I32_ADD(0x00, 0x6A, "i32.add", List.of(NumType.I32, NumType.I32), NumType.I32, null),
    /**
     * Implements {@code i32.sub}.
     */
    I32_SUB(0x00, 0x6B, "i32.sub", List.of(NumType.I32, NumType.I32), NumType.I32, null),
    /**
     * Implements {@code i32.mul}.
     */
    I32_MUL(0x00, 0x6C, "i32.mul", List.of(NumType.I32, NumType.I32), NumType.I32, null),
    /**
     * Implements {@code i32.div_s}.
     */
    I32_DIV_S(0x00, 0x6D, "i32.div_s", List.of(NumType.I32, NumType.I32), NumType.I32, null),
    /**
     * Implements {@code i32.div_u}.
     */
    I32_DIV_U(0x00, 0x6E, "i32.div_u", List.of(NumType.I32, NumType.I32), NumType.I32, null),
    /**
     * Implements {@code i32.rem_s}.
     */
    I32_REM_S(0x00, 0x6F, "i32.rem_s", List.of(NumType.I32, NumType.I32), NumType.I32, null),
    /**
     * Implements {@code i32.rem_u}.
     */
    I32_REM_U(0x00, 0x70, "i32.rem_u", List.of(NumType.I32, NumType.I32), NumType.I32, null),
    /**
     * Implements {@code i32.and}.
     */
    I32_AND(0x00, 0x71, "i32.and", List.of(NumType.I32, NumType.I32), NumType.I32, null),
    /**
     * Implements {@code i32.or}.
     */
    I32_OR(0x00, 0x72, "i32.or", List.of(NumType.I32, NumType.I32), NumType.I32, null),
    /**
     * Implements {@code i32.xor}.
     */
    I32_XOR(0x00, 0x73, "i32.xor", List.of(NumType.I32, NumType.I32), NumType.I32, null),
    /**
     * Implements {@code i32.shl}.
     */
    I32_SHL(0x00, 0x74, "i32.shl", List.of(NumType.I32, NumType.I32), NumType.I32, null),
    /**
     * Implements {@code i32.shr_s}.
     */
    I32_SHR_S(0x00, 0x75, "i32.shr_s", List.of(NumType.I32, NumType.I32), NumType.I32, null),
    /**
     * Implements {@code i32.shr_u}.
     */
    I32_SHR_U(0x00, 0x76, "i32.shr_u", List.of(NumType.I32, NumType.I32), NumType.I32, null),
    /**
     * Implements {@code i32.rotl}.
     */
    I32_ROTL(0x00, 0x77, "i32.rotl", List.of(NumType.I32, NumType.I32), NumType.I32, null),
    /**
     * Implements {@code i32.rotr}.
     */
    I32_ROTR(0x00, 0x78, "i32.rotr", List.of(NumType.I32, NumType.I32), NumType.I32, null),
    /**
     * Implements {@code i64.clz}.
     */
    I64_CLZ(0x00, 0x79, "i64.clz", List.of(NumType.I64), NumType.I64, null),
    /**
     * Implements {@code i64.ctz}.
     */
    I64_CTZ(0x00, 0x7A, "i64.ctz", List.of(NumType.I64), NumType.I64, null),
    /**
     * Implements {@code i64.popcnt}.
     */
    I64_POPCNT(0x00, 0x7B, "i64.popcnt", List.of(NumType.I64), NumType.I64, null),
    /**
     * Implements {@code i64.add}.
     */
    I64_ADD(0x00, 0x7C, "i64.add", List.of(NumType.I64, NumType.I64), NumType.I64, null),
    /**
     * Implements {@code i64.sub}.
     */
    I64_SUB(0x00, 0x7D, "i64.sub", List.of(NumType.I64, NumType.I64), NumType.I64, null),
    /**
     * Implements {@code i64.mul}.
     */
    I64_MUL(0x00, 0x7E, "i64.mul", List.of(NumType.I64, NumType.I64), NumType.I64, null),
    /**
     * Implements {@code i64.div_s}.
     */
    I64_DIV_S(0x00, 0x7F, "i64.div_s", List.of(NumType.I64, NumType.I64), NumType.I64, null),
    /**
     * Implements {@code i64.div_u}.
     */
    I64_DIV_U(0x00, 0x80, "i64.div_u", List.of(NumType.I64, NumType.I64), NumType.I64, null),
    /**
     * Implements {@code i64.rem_s}.
     */
    I64_REM_S(0x00, 0x81, "i64.rem_s", List.of(NumType.I64, NumType.I64), NumType.I64, null),
    /**
     * Implements {@code i64.rem_u}.
     */
    I64_REM_U(0x00, 0x82, "i64.rem_u", List.of(NumType.I64, NumType.I64), NumType.I64, null),
    /**
     * Implements {@code i64.and}.
     */
    I64_AND(0x00, 0x83, "i64.and", List.of(NumType.I64, NumType.I64), NumType.I64, null),
    /**
     * Implements {@code i64.or}.
     */
    I64_OR(0x00, 0x84, "i64.or", List.of(NumType.I64, NumType.I64), NumType.I64, null),
    /**
     * Implements {@code i64.xor}.
     */
    I64_XOR(0x00, 0x85, "i64.xor", List.of(NumType.I64, NumType.I64), NumType.I64, null),
    /**
     * Implements {@code i64.shl}.
     */
    I64_SHL(0x00, 0x86, "i64.shl", List.of(NumType.I64, NumType.I64), NumType.I64, null),
    /**
     * Implements {@code i64.shr_s}.
     */
    I64_SHR_S(0x00, 0x87, "i64.shr_s", List.of(NumType.I64, NumType.I64), NumType.I64, null),
    /**
     * Implements {@code i64.shr_u}.
     */
    I64_SHR_U(0x00, 0x88, "i64.shr_u", List.of(NumType.I64, NumType.I64), NumType.I64, null),
    /**
     * Implements {@code i64.rotl}.
     */
    I64_ROTL(0x00, 0x89, "i64.rotl", List.of(NumType.I64, NumType.I64), NumType.I64, null),
    /**
     * Implements {@code i64.rotr}.
     */
    I64_ROTR(0x00, 0x8A, "i64.rotr", List.of(NumType.I64, NumType.I64), NumType.I64, null),
    /**
     * Implements {@code f32.abs}.
     */
    F32_ABS(0x00, 0x8B, "f32.abs", List.of(NumType.F32), NumType.F32, null),
    /**
     * Implements {@code f32.neg}.
     */
    F32_NEG(0x00, 0x8C, "f32.neg", List.of(NumType.F32), NumType.F32, null),
    /**
     * Implements {@code f32.ceil}.
     */
    F32_CEIL(0x00, 0x8D, "f32.ceil", List.of(NumType.F32), NumType.F32, null),
    /**
     * Implements {@code f32.floor}.
     */
    F32_FLOOR(0x00, 0x8E, "f32.floor", List.of(NumType.F32), NumType.F32, null),
    /**
     * Implements {@code f32.trunc}.
     */
    F32_TRUNC(0x00, 0x8F, "f32.trunc", List.of(NumType.F32), NumType.F32, null),
    /**
     * Implements {@code f32.nearest}.
     */
    F32_NEAREST(0x00, 0x90, "f32.nearest", List.of(NumType.F32), NumType.F32, null),
    /**
     * Implements {@code f32.sqrt}.
     */
    F32_SQRT(0x00, 0x91, "f32.sqrt", List.of(NumType.F32), NumType.F32, null),
    /**
     * Implements {@code f32.add}.
     */
    F32_ADD(0x00, 0x92, "f32.add", List.of(NumType.F32, NumType.F32), NumType.F32, null),
    /**
     * Implements {@code f32.sub}.
     */
    F32_SUB(0x00, 0x93, "f32.sub", List.of(NumType.F32, NumType.F32), NumType.F32, null),
    /**
     * Implements {@code f32.mul}.
     */
    F32_MUL(0x00, 0x94, "f32.mul", List.of(NumType.F32, NumType.F32), NumType.F32, null),
    /**
     * Implements {@code f32.div}.
     */
    F32_DIV(0x00, 0x95, "f32.div", List.of(NumType.F32, NumType.F32), NumType.F32, null),
    /**
     * Implements {@code f32.min}.
     */
    F32_MIN(0x00, 0x96, "f32.min", List.of(NumType.F32, NumType.F32), NumType.F32, null),
    /**
     * Implements {@code f32.max}.
     */
    F32_MAX(0x00, 0x97, "f32.max", List.of(NumType.F32, NumType.F32), NumType.F32, null),
    /**
     * Implements {@code f32.copysign}.
     */
    F32_COPYSIGN(0x00, 0x98, "f32.copysign", List.of(NumType.F32, NumType.F32), NumType.F32, null),
    /**
     * Implements {@code f64.abs}.
     */
    F64_ABS(0x00, 0x99, "f64.abs", List.of(NumType.F64), NumType.F64, null),
    /**
     * Implements {@code f64.neg}.
     */
    F64_NEG(0x00, 0x9A, "f64.neg", List.of(NumType.F64), NumType.F64, null),
    /**
     * Implements {@code f64.ceil}.
     */
    F64_CEIL(0x00, 0x9B, "f64.ceil", List.of(NumType.F64), NumType.F64, null),
    /**
     * Implements {@code f64.floor}.
     */
    F64_FLOOR(0x00, 0x9C, "f64.floor", List.of(NumType.F64), NumType.F64, null),
    /**
     * Implements {@code f64.trunc}.
     */
    F64_TRUNC(0x00, 0x9D, "f64.trunc", List.of(NumType.F64), NumType.F64, null),
    /**
     * Implements {@code f64.nearest}.
     */
    F64_NEAREST(0x00, 0x9E, "f64.nearest", List.of(NumType.F64), NumType.F64, null),
    /**
     * Implements {@code f64.sqrt}.
     */
    F64_SQRT(0x00, 0x9F, "f64.sqrt", List.of(NumType.F64), NumType.F64, null),
    /**
     * Implements {@code f64.add}.
     */
    F64_ADD(0x00, 0xA0, "f64.add", List.of(NumType.F64, NumType.F64), NumType.F64, null),
    /**
     * Implements {@code f64.sub}.
     */
    F64_SUB(0x00, 0xA1, "f64.sub", List.of(NumType.F64, NumType.F64), NumType.F64, null),
    /**
     * Implements {@code f64.mul}.
     */
    F64_MUL(0x00, 0xA2, "f64.mul", List.of(NumType.F64, NumType.F64), NumType.F64, null),
    /**
     * Implements {@code f64.div}.
     */
    F64_DIV(0x00, 0xA3, "f64.div", List.of(NumType.F64, NumType.F64), NumType.F64, null),
    /**
     * Implements {@code f64.min}.
     */
    F64_MIN(0x00, 0xA4, "f64.min", List.of(NumType.F64, NumType.F64), NumType.F64, null),
    /**
     * Implements {@code f64.max}.
     */
    F64_MAX(0x00, 0xA5, "f64.max", List.of(NumType.F64, NumType.F64), NumType.F64, null),
    /**
     * Implements {@code f64.copysign}.
     */
    F64_COPYSIGN(0x00, 0xA6, "f64.copysign", List.of(NumType.F64, NumType.F64), NumType.F64, null),
    /**
     * Implements {@code i32.wrap_i64}.
     */
    I32_WRAP_I64(0x00, 0xA7, "i32.wrap_i64", List.of(NumType.I64), NumType.I32, null),
    /**
     * Implements {@code i32.trunc_f32_s}.
     */
    I32_TRUNC_F32_S(0x00, 0xA8, "i32.trunc_f32_s", List.of(NumType.F32), NumType.I32, null),
    /**
     * Implements {@code i32.trunc_f32_u}.
     */
    I32_TRUNC_F32_U(0x00, 0xA9, "i32.trunc_f32_u", List.of(NumType.F32), NumType.I32, null),
    /**
     * Implements {@code i32.trunc_f64_s}.
     */
    I32_TRUNC_F64_S(0x00, 0xAA, "i32.trunc_f64_s", List.of(NumType.F64), NumType.I32, null),
    /**
     * Implements {@code i32.trunc_f64_u}.
     */
    I32_TRUNC_F64_U(0x00, 0xAB, "i32.trunc_f64_u", List.of(NumType.F64), NumType.I32, null),
    /**
     * Implements {@code i64.extend_i32_s}.
     */
    I64_EXTEND_I32_S(0x00, 0xAC, "i64.extend_i32_s", List.of(NumType.I32), NumType.I64, null),
    /**
     * Implements {@code i64.extend_i32_u}.
     */
    I64_EXTEND_I32_U(0x00, 0xAD, "i64.extend_i32_u", List.of(NumType.I32), NumType.I64, null),
    /**
     * Implements {@code i64.trunc_f32_s}.
     */
    I64_TRUNC_F32_S(0x00, 0xAE, "i64.trunc_f32_s", List.of(NumType.F32), NumType.I64, null),
    /**
     * Implements {@code i64.trunc_f32_u}.
     */
    I64_TRUNC_F32_U(0x00, 0xAF, "i64.trunc_f32_u", List.of(NumType.F32), NumType.I64, null),
    /**
     * Implements {@code i64.trunc_f64_s}.
     */
    I64_TRUNC_F64_S(0x00, 0xB0, "i64.trunc_f64_s", List.of(NumType.F64), NumType.I64, null),
    /**
     * Implements {@code i64.trunc_f64_u}.
     */
    I64_TRUNC_F64_U(0x00, 0xB1, "i64.trunc_f64_u", List.of(NumType.F64), NumType.I64, null),
    /**
     * Implements {@code f32.convert_i32_s}.
     */
    F32_CONVERT_I32_S(0x00, 0xB2, "f32.convert_i32_s", List.of(NumType.I32), NumType.F32, null),
    /**
     * Implements {@code f32.convert_i32_u}.
     */
    F32_CONVERT_I32_U(0x00, 0xB3, "f32.convert_i32_u", List.of(NumType.I32), NumType.F32, null),
    /**
     * Implements {@code f32.convert_i64_s}.
     */
    F32_CONVERT_I64_S(0x00, 0xB4, "f32.convert_i64_s", List.of(NumType.I64), NumType.F32, null),
    /**
     * Implements {@code f32.convert_i64_u}.
     */
    F32_CONVERT_I64_U(0x00, 0xB5, "f32.convert_i64_u", List.of(NumType.I64), NumType.F32, null),
    /**
     * Implements {@code f32.demote_f64}.
     */
    F32_DEMOTE_F64(0x00, 0xB6, "f32.demote_f64", List.of(NumType.F64), NumType.F32, null),
    /**
     * Implements {@code f64.convert_i32_s}.
     */
    F64_CONVERT_I32_S(0x00, 0xB7, "f64.convert_i32_s", List.of(NumType.I32), NumType.F64, null),
    /**
     * Implements {@code f64.convert_i32_u}.
     */
    F64_CONVERT_I32_U(0x00, 0xB8, "f64.convert_i32_u", List.of(NumType.I32), NumType.F64, null),
    /**
     * Implements {@code f64.convert_i64_s}.
     */
    F64_CONVERT_I64_S(0x00, 0xB9, "f64.convert_i64_s", List.of(NumType.I64), NumType.F64, null),
    /**
     * Implements {@code f64.convert_i64_u}.
     */
    F64_CONVERT_I64_U(0x00, 0xBA, "f64.convert_i64_u", List.of(NumType.I64), NumType.F64, null),
    /**
     * Implements {@code f64.promote_f32}.
     */
    F64_PROMOTE_F32(0x00, 0xBB, "f64.promote_f32", List.of(NumType.F32), NumType.F64, null),
    /**
     * Implements {@code i32.reinterpret_f32}.
     */
    I32_REINTERPRET_F32(0x00, 0xBC, "i32.reinterpret_f32", List.of(NumType.F32), NumType.I32, null),
    /**
     * Implements {@code i64.reinterpret_f64}.
     */
    I64_REINTERPRET_F64(0x00, 0xBD, "i64.reinterpret_f64", List.of(NumType.F64), NumType.I64, null),
    /**
     * Implements {@code f32.reinterpret_i32}.
     */
    F32_REINTERPRET_I32(0x00, 0xBE, "f32.reinterpret_i32", List.of(NumType.I32), NumType.F32, null),
    /**
     * Implements {@code f64.reinterpret_i64}.
     */
    F64_REINTERPRET_I64(0x00, 0xBF, "f64.reinterpret_i64", List.of(NumType.I64), NumType.F64, null),
    /**
     * Implements {@code i32.extend8_s}.
     */
    I32_EXTEND8_S(0x00, 0xC0, "i32.extend8_s", List.of(NumType.I32), NumType.I32, WasmFeature.SIGN_EXTENSION),
    /**
     * Implements {@code i32.extend16_s}.
     */
    I32_EXTEND16_S(0x00, 0xC1, "i32.extend16_s", List.of(NumType.I32), NumType.I32, WasmFeature.SIGN_EXTENSION),
    /**
     * Implements {@code i64.extend8_s}.
     */
    I64_EXTEND8_S(0x00, 0xC2, "i64.extend8_s", List.of(NumType.I64), NumType.I64, WasmFeature.SIGN_EXTENSION),
    /**
     * Implements {@code i64.extend16_s}.
     */
    I64_EXTEND16_S(0x00, 0xC3, "i64.extend16_s", List.of(NumType.I64), NumType.I64, WasmFeature.SIGN_EXTENSION),
    /**
     * Implements {@code i64.extend32_s}.
     */
    I64_EXTEND32_S(0x00, 0xC4, "i64.extend32_s", List.of(NumType.I64), NumType.I64, WasmFeature.SIGN_EXTENSION),
    /**
     * Implements {@code i32.trunc_sat_f32_s}.
     */
    I32_TRUNC_SAT_F32_S(
            0xFC, 0x00, "i32.trunc_sat_f32_s", List.of(NumType.F32), NumType.I32,
            WasmFeature.NON_TRAPPING_FLOAT_TO_INT),
    /**
     * Implements {@code i32.trunc_sat_f32_u}.
     */
    I32_TRUNC_SAT_F32_U(
            0xFC, 0x01, "i32.trunc_sat_f32_u", List.of(NumType.F32), NumType.I32,
            WasmFeature.NON_TRAPPING_FLOAT_TO_INT),
    /**
     * Implements {@code i32.trunc_sat_f64_s}.
     */
    I32_TRUNC_SAT_F64_S(
            0xFC, 0x02, "i32.trunc_sat_f64_s", List.of(NumType.F64), NumType.I32,
            WasmFeature.NON_TRAPPING_FLOAT_TO_INT),
    /**
     * Implements {@code i32.trunc_sat_f64_u}.
     */
    I32_TRUNC_SAT_F64_U(
            0xFC, 0x03, "i32.trunc_sat_f64_u", List.of(NumType.F64), NumType.I32,
            WasmFeature.NON_TRAPPING_FLOAT_TO_INT),
    /**
     * Implements {@code i64.trunc_sat_f32_s}.
     */
    I64_TRUNC_SAT_F32_S(
            0xFC, 0x04, "i64.trunc_sat_f32_s", List.of(NumType.F32), NumType.I64,
            WasmFeature.NON_TRAPPING_FLOAT_TO_INT),
    /**
     * Implements {@code i64.trunc_sat_f32_u}.
     */
    I64_TRUNC_SAT_F32_U(
            0xFC, 0x05, "i64.trunc_sat_f32_u", List.of(NumType.F32), NumType.I64,
            WasmFeature.NON_TRAPPING_FLOAT_TO_INT),
    /**
     * Implements {@code i64.trunc_sat_f64_s}.
     */
    I64_TRUNC_SAT_F64_S(
            0xFC, 0x06, "i64.trunc_sat_f64_s", List.of(NumType.F64), NumType.I64,
            WasmFeature.NON_TRAPPING_FLOAT_TO_INT),
    /**
     * Implements {@code i64.trunc_sat_f64_u}.
     */
    I64_TRUNC_SAT_F64_U(
            0xFC, 0x07, "i64.trunc_sat_f64_u", List.of(NumType.F64), NumType.I64,
            WasmFeature.NON_TRAPPING_FLOAT_TO_INT);

    /**
     * Binary prefix, or zero for a one-byte opcode.
     */
    private final int prefix;

    /**
     * Opcode byte or unsigned prefixed sub-opcode.
     */
    private final int code;

    /**
     * Canonical WebAssembly text name.
     */
    @NotNull
    private final String watName;

    /**
     * Resolved operand and result signature.
     */
    @NotNull
    private final FuncType signature;

    /**
     * Optional proposal gate.
     */
    @Nullable
    private final WasmFeature feature;

    /**
     * Creates one immutable numeric operation descriptor.
     *
     * @param prefix binary prefix, or zero for a one-byte opcode
     * @param code opcode byte or unsigned sub-opcode
     * @param watName canonical text-format name
     * @param params operand types in stack order
     * @param result the single result type
     * @param feature optional feature gate
     * @throws NullPointerException if {@code watName}, {@code params}, a parameter or {@code result} is {@code null}
     */
    NumericOp(final int prefix,
            final int code,
            @NotNull final String watName,
            @NotNull final List<ValType> params,
            @NotNull final NumType result,
            @Nullable final WasmFeature feature) {
        this.prefix = prefix;
        this.code = code;
        this.watName = Objects.requireNonNull(watName, "watName");
        this.signature = FuncType.of(params, List.of(Objects.requireNonNull(result, "result")));
        this.feature = feature;
    }

    /**
     * Returns the binary opcode prefix.
     *
     * @return zero for a one-byte opcode, or {@code 0xFC}
     */
    @Range(from = 0, to = 255)
    @Contract(pure = true)
    public int prefix() {
        return this.prefix;
    }

    /**
     * Returns the opcode byte or unsigned prefixed sub-opcode.
     *
     * @return a value from zero through 255
     */
    @Range(from = 0, to = 255)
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
     * Returns the complete operand and single-result stack signature.
     *
     * @return the immutable function-shaped stack signature
     */
    @NotNull
    @Contract(pure = true)
    public FuncType signature() {
        return this.signature;
    }

    /**
     * Returns the proposal gate for this operation.
     *
     * @return the required feature, or {@code null} for a WebAssembly 1.0 operation
     */
    @Nullable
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
