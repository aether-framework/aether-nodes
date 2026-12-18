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
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Catalogues scalar WebAssembly memory operations and their access widths.
 *
 * <p>Loads consume the selected memory's address type and produce {@link #valueType()}; stores consume the address
 * followed by the value type. {@link #naturalAlign()} is the base-two logarithm of the access width in bytes and is the
 * largest alignment accepted by the instruction builder. Declaration order follows opcode order. New standardized
 * constants may be appended in later releases, so exhaustive switches require a {@code default} arm.
 *
 * <h2>Thread safety</h2>
 * Constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MemArg
 */
public enum MemoryOp {
    /**
     * Implements {@code i32.load}.
     */
    I32_LOAD(0x28, "i32.load", 2, true, NumType.I32),
    /**
     * Implements {@code i64.load}.
     */
    I64_LOAD(0x29, "i64.load", 3, true, NumType.I64),
    /**
     * Implements {@code f32.load}.
     */
    F32_LOAD(0x2A, "f32.load", 2, true, NumType.F32),
    /**
     * Implements {@code f64.load}.
     */
    F64_LOAD(0x2B, "f64.load", 3, true, NumType.F64),
    /**
     * Implements {@code i32.load8_s}.
     */
    I32_LOAD8_S(0x2C, "i32.load8_s", 0, true, NumType.I32),
    /**
     * Implements {@code i32.load8_u}.
     */
    I32_LOAD8_U(0x2D, "i32.load8_u", 0, true, NumType.I32),
    /**
     * Implements {@code i32.load16_s}.
     */
    I32_LOAD16_S(0x2E, "i32.load16_s", 1, true, NumType.I32),
    /**
     * Implements {@code i32.load16_u}.
     */
    I32_LOAD16_U(0x2F, "i32.load16_u", 1, true, NumType.I32),
    /**
     * Implements {@code i64.load8_s}.
     */
    I64_LOAD8_S(0x30, "i64.load8_s", 0, true, NumType.I64),
    /**
     * Implements {@code i64.load8_u}.
     */
    I64_LOAD8_U(0x31, "i64.load8_u", 0, true, NumType.I64),
    /**
     * Implements {@code i64.load16_s}.
     */
    I64_LOAD16_S(0x32, "i64.load16_s", 1, true, NumType.I64),
    /**
     * Implements {@code i64.load16_u}.
     */
    I64_LOAD16_U(0x33, "i64.load16_u", 1, true, NumType.I64),
    /**
     * Implements {@code i64.load32_s}.
     */
    I64_LOAD32_S(0x34, "i64.load32_s", 2, true, NumType.I64),
    /**
     * Implements {@code i64.load32_u}.
     */
    I64_LOAD32_U(0x35, "i64.load32_u", 2, true, NumType.I64),
    /**
     * Implements {@code i32.store}.
     */
    I32_STORE(0x36, "i32.store", 2, false, NumType.I32),
    /**
     * Implements {@code i64.store}.
     */
    I64_STORE(0x37, "i64.store", 3, false, NumType.I64),
    /**
     * Implements {@code f32.store}.
     */
    F32_STORE(0x38, "f32.store", 2, false, NumType.F32),
    /**
     * Implements {@code f64.store}.
     */
    F64_STORE(0x39, "f64.store", 3, false, NumType.F64),
    /**
     * Implements {@code i32.store8}.
     */
    I32_STORE8(0x3A, "i32.store8", 0, false, NumType.I32),
    /**
     * Implements {@code i32.store16}.
     */
    I32_STORE16(0x3B, "i32.store16", 1, false, NumType.I32),
    /**
     * Implements {@code i64.store8}.
     */
    I64_STORE8(0x3C, "i64.store8", 0, false, NumType.I64),
    /**
     * Implements {@code i64.store16}.
     */
    I64_STORE16(0x3D, "i64.store16", 1, false, NumType.I64),
    /**
     * Implements {@code i64.store32}.
     */
    I64_STORE32(0x3E, "i64.store32", 2, false, NumType.I64);

    /**
     * One-byte binary opcode.
     */
    private final int code;

    /**
     * Canonical WebAssembly text name.
     */
    @NotNull
    private final String watName;

    /**
     * Base-two logarithm of the natural alignment in bytes.
     */
    private final int naturalAlign;

    /**
     * Whether the operation loads rather than stores.
     */
    private final boolean load;

    /**
     * Loaded or stored scalar type.
     */
    @NotNull
    private final NumType valueType;

    /**
     * Creates one immutable scalar memory operation descriptor.
     *
     * @param code one-byte opcode
     * @param watName canonical text-format name
     * @param naturalAlign base-two logarithm of the access width in bytes
     * @param load whether the operation loads rather than stores
     * @param valueType loaded or stored scalar type
     * @throws NullPointerException if {@code watName} or {@code valueType} is {@code null}
     */
    MemoryOp(final int code,
            @NotNull final String watName,
            final int naturalAlign,
            final boolean load,
            @NotNull final NumType valueType) {
        this.code = code;
        this.watName = Objects.requireNonNull(watName, "watName");
        this.naturalAlign = naturalAlign;
        this.load = load;
        this.valueType = Objects.requireNonNull(valueType, "valueType");
    }

    /**
     * Returns the one-byte binary opcode.
     *
     * @return a value from {@code 0x28} through {@code 0x3E}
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
     * Returns the natural alignment exponent.
     *
     * @return the base-two logarithm of the access width in bytes
     */
    @Range(from = 0, to = 3)
    @Contract(pure = true)
    public int naturalAlign() {
        return this.naturalAlign;
    }

    /**
     * Reports whether the operation reads from memory.
     *
     * @return {@code true} for a load and {@code false} for a store
     */
    @Contract(pure = true)
    public boolean isLoad() {
        return this.load;
    }

    /**
     * Returns the loaded or stored scalar type.
     *
     * @return the result type for a load or value operand type for a store
     */
    @NotNull
    @Contract(pure = true)
    public NumType valueType() {
        return this.valueType;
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
