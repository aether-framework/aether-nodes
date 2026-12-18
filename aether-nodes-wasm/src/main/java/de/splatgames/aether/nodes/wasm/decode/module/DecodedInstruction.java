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

package de.splatgames.aether.nodes.wasm.decode.module;

import de.splatgames.aether.nodes.wasm.code.BlockType;
import de.splatgames.aether.nodes.wasm.code.MemoryOp;
import de.splatgames.aether.nodes.wasm.code.NumericOp;
import de.splatgames.aether.nodes.wasm.code.SimdOp;
import de.splatgames.aether.nodes.wasm.type.ValType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Represents one lazily decoded WebAssembly instruction with normalized immediate values.
 *
 * <p>{@link #offset()} and {@link #length()} identify the original byte range. A one-byte opcode has prefix zero and
 * its
 * opcode byte as {@link #code()}; GC, misc and SIMD instructions expose {@code 0xFB}, {@code 0xFC} or {@code 0xFD}
 * as the
 * prefix and the decoded unsigned sub-opcode as the code. Equality is deliberately by object identity.
 *
 * <h2>Immediate layout</h2>
 * <table>
 * <caption>Normalized immediate arrays</caption>
 * <tr><th>Instruction family</th><th>{@link #immediates()}</th><th>Typed metadata</th></tr>
 * <tr><td>branch or one index</td><td>label or index</td><td>none</td></tr>
 * <tr><td>{@code br_table}</td><td>targets, then default</td><td>none</td></tr>
 * <tr><td>indirect call</td><td>type index, table index</td><td>none</td></tr>
 * <tr><td>scalar or SIMD memory</td><td>alignment, memory index, offset</td><td>operation enum</td></tr>
 * <tr><td>SIMD memory lane</td><td>alignment, memory index, offset, lane</td><td>{@link SimdOp}</td></tr>
 * <tr><td>integer or float constant</td><td>signed value or raw bits</td><td>none</td></tr>
 * <tr><td>{@code v128.const}</td><td>low 64 bits, high 64 bits</td><td>none</td></tr>
 * <tr><td>{@code try_table}</td><td>kind, tag or -1, label triples</td><td>{@link #blockType()}</td></tr>
 * <tr><td>typed select and reference casts</td><td>instruction-specific indices</td><td>{@link #types()}</td></tr>
 * </table>
 *
 * <p>Unsigned 32-bit indices are represented as non-negative {@code long} values. Unsigned 64-bit offsets retain their
 * raw {@code long} bit pattern. Returned arrays and lists cannot mutate the instruction. Instances are immutable and
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DecodedExpression
 */
public final class DecodedInstruction {

    /**
     * Module-absolute opcode or prefix-byte offset.
     */
    private final int offset;

    /**
     * Original encoded byte length including immediates.
     */
    private final int length;

    /**
     * Zero for one-byte opcodes, otherwise the prefix byte.
     */
    private final int prefix;

    /**
     * Opcode byte or decoded prefixed sub-opcode.
     */
    private final int code;

    /**
     * Canonical WebAssembly text mnemonic.
     */
    @NotNull
    private final String name;

    /**
     * Normalized immediate values in encoding order.
     */
    private final long @NotNull [] immediates;

    /**
     * Structured instruction block type.
     */
    @Nullable
    private final BlockType blockType;

    /**
     * Typed-select or reference immediate types.
     */
    @NotNull
    private final List<ValType> types;

    /**
     * Mapped numeric operation.
     */
    @Nullable
    private final NumericOp numericOp;

    /**
     * Mapped scalar-memory operation.
     */
    @Nullable
    private final MemoryOp memoryOp;

    /**
     * Mapped SIMD operation.
     */
    @Nullable
    private final SimdOp simdOp;

    /**
     * Creates one immutable instruction from a successful checked read.
     *
     * @param offset the non-negative opcode offset
     * @param length the positive encoded byte length
     * @param prefix zero or {@code 0xFB}, {@code 0xFC}, {@code 0xFD}
     * @param code the unsigned opcode or assigned sub-opcode
     * @param name the canonical text mnemonic
     * @param immediates normalized immediate values, copied before return
     * @param blockType the structured block type when applicable
     * @param types typed immediate values, copied before return
     * @param numericOp the mapped numeric operation
     * @param memoryOp the mapped scalar-memory operation
     * @param simdOp the mapped SIMD operation
     * @throws NullPointerException if a required reference or collection element is {@code null}
     * @throws IllegalArgumentException if offset, length, prefix or code is outside its structural range
     */
    @ApiStatus.Internal
    public DecodedInstruction(final int offset, final int length, final int prefix, final int code,
                       @NotNull final String name, @NotNull final long @NotNull [] immediates,
                       @Nullable final BlockType blockType, @NotNull final List<ValType> types,
                       @Nullable final NumericOp numericOp, @Nullable final MemoryOp memoryOp,
                       @Nullable final SimdOp simdOp) {
        if (offset < 0 || length <= 0 || code < 0
                || prefix != 0 && prefix != 0xFB && prefix != 0xFC && prefix != 0xFD) {
            throw new IllegalArgumentException(
                    "instruction offset, length, prefix and code must be structurally valid");
        }
        this.offset = offset;
        this.length = length;
        this.prefix = prefix;
        this.code = code;
        this.name = Objects.requireNonNull(name, "name");
        this.immediates = Objects.requireNonNull(immediates, "immediates").clone();
        this.blockType = blockType;
        this.types = List.copyOf(types);
        this.numericOp = numericOp;
        this.memoryOp = memoryOp;
        this.simdOp = simdOp;
    }

    /**
     * Returns the module-absolute opcode or prefix-byte offset.
     *
     * @return the module-absolute opcode or prefix-byte offset
     */
    @Contract(pure = true)
    public int offset() {
        return this.offset;
    }

    /**
     * Returns the original encoded length including all immediates.
     *
     * @return the original encoded length including all immediates
     */
    @Contract(pure = true)
    public int length() {
        return this.length;
    }

    /**
     * Returns zero for one-byte opcodes, otherwise {@code 0xFB}, {@code 0xFC} or {@code 0xFD}.
     *
     * @return zero for one-byte opcodes, otherwise {@code 0xFB}, {@code 0xFC} or {@code 0xFD}
     */
    @Contract(pure = true)
    public int prefix() {
        return this.prefix;
    }

    /**
     * Returns the opcode byte or decoded unsigned sub-opcode.
     *
     * @return the opcode byte or decoded unsigned sub-opcode
     */
    @Contract(pure = true)
    public int code() {
        return this.code;
    }

    /**
     * Returns the canonical WebAssembly text mnemonic.
     *
     * @return the canonical WebAssembly text mnemonic
     */
    @NotNull
    @Contract(pure = true)
    public String name() {
        return this.name;
    }

    /**
     * Returns the number of normalized immediate values.
     *
     * @return the number of normalized immediate values
     */
    @Contract(pure = true)
    public int immediateCount() {
        return this.immediates.length;
    }

    /**
     * Returns one normalized immediate.
     *
     * @param index the zero-based immediate position
     * @return the value in encoding order
     * @throws IndexOutOfBoundsException if {@code index} is outside the immediate array
     */
    @Contract(pure = true)
    public long immediate(final int index) {
        return this.immediates[index];
    }

    /**
     * Returns a fresh copy of normalized immediate values in encoding order.
     *
     * @return a fresh copy of normalized immediate values in encoding order
     */
    @Contract(value = "-> new", pure = true)
    public long @NotNull [] immediates() {
        return this.immediates.clone();
    }

    /**
     * Returns the structured block type for block, loop, if or try-table; otherwise {@code null}.
     *
     * @return the structured block type for block, loop, if or try-table; otherwise {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public BlockType blockType() {
        return this.blockType;
    }

    /**
     * Returns unmodifiable typed-select or reference immediate types in encoding order.
     *
     * @return unmodifiable typed-select or reference immediate types in encoding order
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<ValType> types() {
        return this.types;
    }

    /**
     * Returns the mapped numeric operation, or {@code null} for another instruction family.
     *
     * @return the mapped numeric operation, or {@code null} for another instruction family
     */
    @Nullable
    @Contract(pure = true)
    public NumericOp numericOp() {
        return this.numericOp;
    }

    /**
     * Returns the mapped scalar-memory operation, or {@code null} for another instruction family.
     *
     * @return the mapped scalar-memory operation, or {@code null} for another instruction family
     */
    @Nullable
    @Contract(pure = true)
    public MemoryOp memoryOp() {
        return this.memoryOp;
    }

    /**
     * Returns the mapped SIMD operation, or {@code null} for another instruction family.
     *
     * @return the mapped SIMD operation, or {@code null} for another instruction family
     */
    @Nullable
    @Contract(pure = true)
    public SimdOp simdOp() {
        return this.simdOp;
    }

    /**
     * Returns a bounded disassembly fragment beginning with the hexadecimal offset.
     *
     * @return at most 256 UTF-16 units in the form {@code @0x22 i32.const 5}
     */
    @NotNull
    @Override
    public String toString() {
        final StringBuilder result = new StringBuilder("@0x")
                .append(Integer.toHexString(this.offset)).append(' ').append(this.name);
        for (final long immediate : this.immediates) {
            final String value = Long.toString(immediate);
            if (result.length() + value.length() + 1 > 252) {
                result.append(" ...");
                break;
            }
            result.append(' ').append(value);
        }
        if (result.length() > 256) {
            return result.substring(0, 253) + "...";
        }
        return result.toString();
    }
}
