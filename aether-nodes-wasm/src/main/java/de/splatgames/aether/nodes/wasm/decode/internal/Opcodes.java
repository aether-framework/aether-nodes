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

package de.splatgames.aether.nodes.wasm.decode.internal;

import de.splatgames.aether.nodes.wasm.code.MemoryOp;
import de.splatgames.aether.nodes.wasm.code.NumericOp;
import de.splatgames.aether.nodes.wasm.code.SimdOp;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Provides constant-time opcode metadata for every assigned WebAssembly 3.0 instruction.
 *
 * <p>Enum-backed numeric, scalar-memory and SIMD operations are indexed from their declared binary codes. Structural,
 * reference, GC and bulk-memory names fill the remaining fixed tables.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Opcodes {

    /**
     * Canonical names for legal one-byte opcodes.
     */
    private static final String @NotNull [] ONE = new String[256];

    /**
     * Numeric enum mapping for one-byte opcodes.
     */
    private static final NumericOp @NotNull [] ONE_NUMERIC = new NumericOp[256];

    /**
     * Scalar-memory enum mapping for one-byte opcodes.
     */
    private static final MemoryOp @NotNull [] ONE_MEMORY = new MemoryOp[256];

    /**
     * Canonical names for assigned {@code 0xFB} sub-opcodes.
     */
    private static final String @NotNull [] FB = new String[31];

    /**
     * Canonical names for assigned {@code 0xFC} sub-opcodes.
     */
    private static final String @NotNull [] FC = new String[18];

    /**
     * Numeric enum mapping for {@code 0xFC} sub-opcodes.
     */
    private static final NumericOp @NotNull [] FC_NUMERIC = new NumericOp[18];

    /**
     * Canonical names for assigned {@code 0xFD} sub-opcodes.
     */
    private static final String @NotNull [] FD = new String[276];

    /**
     * SIMD enum mapping for assigned {@code 0xFD} sub-opcodes except {@code v128.const}.
     */
    private static final SimdOp @NotNull [] FD_SIMD = new SimdOp[276];

    static {
        defineOne(0x00, "unreachable");
        defineOne(0x01, "nop");
        defineOne(0x02, "block");
        defineOne(0x03, "loop");
        defineOne(0x04, "if");
        defineOne(0x05, "else");
        defineOne(0x08, "throw");
        defineOne(0x0A, "throw_ref");
        defineOne(0x0B, "end");
        defineOne(0x0C, "br");
        defineOne(0x0D, "br_if");
        defineOne(0x0E, "br_table");
        defineOne(0x0F, "return");
        defineOne(0x10, "call");
        defineOne(0x11, "call_indirect");
        defineOne(0x12, "return_call");
        defineOne(0x13, "return_call_indirect");
        defineOne(0x14, "call_ref");
        defineOne(0x15, "return_call_ref");
        defineOne(0x1A, "drop");
        defineOne(0x1B, "select");
        defineOne(0x1C, "select");
        defineOne(0x1F, "try_table");
        defineOne(0x20, "local.get");
        defineOne(0x21, "local.set");
        defineOne(0x22, "local.tee");
        defineOne(0x23, "global.get");
        defineOne(0x24, "global.set");
        defineOne(0x25, "table.get");
        defineOne(0x26, "table.set");
        defineOne(0x3F, "memory.size");
        defineOne(0x40, "memory.grow");
        defineOne(0x41, "i32.const");
        defineOne(0x42, "i64.const");
        defineOne(0x43, "f32.const");
        defineOne(0x44, "f64.const");
        defineOne(0xD0, "ref.null");
        defineOne(0xD1, "ref.is_null");
        defineOne(0xD2, "ref.func");
        defineOne(0xD3, "ref.eq");
        defineOne(0xD4, "ref.as_non_null");
        defineOne(0xD5, "br_on_null");
        defineOne(0xD6, "br_on_non_null");

        for (final MemoryOp operation : MemoryOp.values()) {
            ONE[operation.code()] = operation.watName();
            ONE_MEMORY[operation.code()] = operation;
        }
        for (final NumericOp operation : NumericOp.values()) {
            if (operation.prefix() == 0) {
                ONE[operation.code()] = operation.watName();
                ONE_NUMERIC[operation.code()] = operation;
            } else if (operation.prefix() == 0xFC && operation.code() < FC.length) {
                FC[operation.code()] = operation.watName();
                FC_NUMERIC[operation.code()] = operation;
            }
        }

        final String[] gcNames = {
                "struct.new", "struct.new_default", "struct.get", "struct.get_s", "struct.get_u", "struct.set",
                "array.new", "array.new_default", "array.new_fixed", "array.new_data", "array.new_elem", "array.get",
                "array.get_s", "array.get_u", "array.set", "array.len", "array.fill", "array.copy",
                "array.init_data", "array.init_elem", "ref.test", "ref.test", "ref.cast", "ref.cast",
                "br_on_cast", "br_on_cast_fail", "any.convert_extern", "extern.convert_any", "ref.i31", "i31.get_s",
                "i31.get_u"
        };
        System.arraycopy(gcNames, 0, FB, 0, gcNames.length);

        final String[] bulkNames = {
                null, null, null, null, null, null, null, null,
                "memory.init", "data.drop", "memory.copy", "memory.fill", "table.init", "elem.drop", "table.copy",
                "table.grow", "table.size", "table.fill"
        };
        for (int code = 8; code < bulkNames.length; code++) {
            FC[code] = bulkNames[code];
        }

        FD[12] = "v128.const";
        for (final SimdOp operation : SimdOp.values()) {
            FD[operation.code()] = operation.watName();
            FD_SIMD[operation.code()] = operation;
        }
    }

    /**
     * Prevents construction of the opcode table.
     */
    private Opcodes() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns a legal one-byte opcode's canonical name.
     *
     * @param code the unsigned opcode byte
     * @return the canonical name, or {@code null} when unassigned
     */
    @Nullable
    static String oneName(final int code) {
        return code < 0 || code >= ONE.length ? null : ONE[code];
    }

    /**
     * Returns a one-byte numeric operation.
     *
     * @param code the unsigned opcode byte
     * @return the mapped enum constant, or {@code null}
     */
    @Nullable
    static NumericOp oneNumeric(final int code) {
        return code < 0 || code >= ONE_NUMERIC.length ? null : ONE_NUMERIC[code];
    }

    /**
     * Returns a one-byte scalar-memory operation.
     *
     * @param code the unsigned opcode byte
     * @return the mapped enum constant, or {@code null}
     */
    @Nullable
    static MemoryOp oneMemory(final int code) {
        return code < 0 || code >= ONE_MEMORY.length ? null : ONE_MEMORY[code];
    }

    /**
     * Returns a GC sub-opcode's canonical name.
     *
     * @param code the unsigned {@code 0xFB} sub-opcode
     * @return the canonical name, or {@code null} when unassigned
     */
    @Nullable
    static String fbName(final long code) {
        return code < 0 || code >= FB.length ? null : FB[(int) code];
    }

    /**
     * Returns a misc-prefix sub-opcode's canonical name.
     *
     * @param code the unsigned {@code 0xFC} sub-opcode
     * @return the canonical name, or {@code null} when unassigned
     */
    @Nullable
    static String fcName(final long code) {
        return code < 0 || code >= FC.length ? null : FC[(int) code];
    }

    /**
     * Returns a misc-prefix numeric operation.
     *
     * @param code the unsigned {@code 0xFC} sub-opcode
     * @return the mapped enum constant, or {@code null}
     */
    @Nullable
    static NumericOp fcNumeric(final long code) {
        return code < 0 || code >= FC_NUMERIC.length ? null : FC_NUMERIC[(int) code];
    }

    /**
     * Returns a SIMD sub-opcode's canonical name.
     *
     * @param code the unsigned {@code 0xFD} sub-opcode
     * @return the canonical name, or {@code null} when unassigned
     */
    @Nullable
    static String fdName(final long code) {
        return code < 0 || code >= FD.length ? null : FD[(int) code];
    }

    /**
     * Returns a SIMD operation enum constant.
     *
     * @param code the unsigned {@code 0xFD} sub-opcode
     * @return the mapped constant, or {@code null} for unassigned codes and {@code v128.const}
     */
    @Nullable
    static SimdOp fdSimd(final long code) {
        return code < 0 || code >= FD_SIMD.length ? null : FD_SIMD[(int) code];
    }

    /**
     * Adds one canonical one-byte name during static initialization.
     *
     * @param code the unsigned opcode byte
     * @param name the canonical name
     */
    private static void defineOne(final int code, @NotNull final String name) {
        ONE[code] = name;
    }
}
