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

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.wasm.WasmCodes;
import de.splatgames.aether.nodes.wasm.code.BlockType;
import de.splatgames.aether.nodes.wasm.code.MemoryOp;
import de.splatgames.aether.nodes.wasm.code.NumericOp;
import de.splatgames.aether.nodes.wasm.code.SimdOp;
import de.splatgames.aether.nodes.wasm.decode.DecodeLimits;
import de.splatgames.aether.nodes.wasm.decode.WasmProblem;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedExpression;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedInstruction;
import de.splatgames.aether.nodes.wasm.feature.WasmFeature;
import de.splatgames.aether.nodes.wasm.type.HeapType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.ValType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Decodes instruction immediates and checks iterative structured-control framing.
 *
 * <p>The eager reader checks feature gates, nesting, delimiters and data-index use while sharing the module
 * cancellation
 * countdown. A stateless no-poll copy re-decodes already checked instructions for lazy expression iterators.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class InstructionReader {

    /**
     * Frame marker for a block.
     */
    private static final byte BLOCK = 1;
    /**
     * Frame marker for a loop.
     */
    private static final byte LOOP = 2;
    /**
     * Frame marker for an if before its optional else.
     */
    private static final byte IF_THEN = 3;
    /**
     * Frame marker for an if after its else.
     */
    private static final byte IF_ELSE = 4;
    /**
     * Frame marker for a try-table.
     */
    private static final byte TRY_TABLE = 5;

    /**
     * Per-module type interning table.
     */
    @NotNull
    private final TypeTable types;

    /**
     * Type grammar reader in eager or lazy polling mode.
     */
    @NotNull
    private final TypeReader typeReader;

    /**
     * Encoding-level feature checker.
     */
    @NotNull
    private final FeatureGates gates;

    /**
     * Configured decoder resource limits.
     */
    @NotNull
    private final DecodeLimits limits;

    /**
     * Shared cancellation countdown owner for eager checking.
     */
    @Nullable
    private final ModuleDecoder decoder;

    /**
     * Stateless reader retained by expressions created during eager checking.
     */
    @Nullable
    private final InstructionReader lazyReader;

    /**
     * Whether the most recently checked expression used a data index.
     */
    private boolean usedDataIndex;

    /**
     * First data-index instruction offset in the most recently checked expression.
     */
    private int dataUseOffset = -1;

    /**
     * First data-index instruction name in the most recently checked expression.
     */
    @Nullable
    private String dataUseName;

    /**
     * Creates an eager or lazy instruction reader.
     *
     * @param types the per-module type table
     * @param gates the encoding-level feature checker
     * @param limits the decoder resource limits
     * @param decoder the eager countdown owner, or {@code null} for lazy iteration
     * @param lazyReader the stateless reader retained by eager expressions, or {@code null} for a lazy reader
     * @throws NullPointerException if {@code types}, {@code gates} or {@code limits} is {@code null}
     */
    InstructionReader(@NotNull final TypeTable types, @NotNull final FeatureGates gates,
                      @NotNull final DecodeLimits limits, @Nullable final ModuleDecoder decoder,
                      @Nullable final InstructionReader lazyReader) {
        this.types = Objects.requireNonNull(types, "types");
        this.gates = Objects.requireNonNull(gates, "gates");
        this.limits = Objects.requireNonNull(limits, "limits");
        this.decoder = decoder;
        this.lazyReader = lazyReader;
        this.typeReader = new TypeReader(types, gates, decoder);
    }

    /**
     * Checks one complete expression and records only its byte range and instruction count.
     *
     * @param reader the sized construct containing the expression
     * @return an immutable lazily iterable expression
     * @throws DecodeFailure if an opcode, immediate, frame or final end is malformed
     * @throws IllegalStateException if invoked on a lazy reader without an iterator reader
     */
    @NotNull
    DecodedExpression expression(@NotNull final ByteReader reader) {
        final InstructionReader iteratorReader = this.lazyReader;
        if (iteratorReader == null) {
            throw new IllegalStateException("a lazy instruction reader cannot create retained expressions");
        }
        final int offset = reader.position();
        byte[] frames = new byte[Math.min(16, this.limits.maxControlDepth())];
        int depth = 0;
        int instructionCount = 0;
        this.usedDataIndex = false;
        this.dataUseOffset = -1;
        this.dataUseName = null;
        while (true) {
            if (reader.atEnd()) {
                throw reader.missingFinalEnd();
            }
            final DecodedInstruction instruction = instruction(reader);
            instructionCount++;
            tick();
            if (instruction.prefix() == 0) {
                final int code = instruction.code();
                if (code == 0x02 || code == 0x03 || code == 0x04 || code == 0x1F) {
                    if (depth == this.limits.maxControlDepth()) {
                        throw limitExceeded(
                                instruction.offset(),
                                "control nesting depth",
                                (long) depth + 1,
                                this.limits.maxControlDepth());
                    }
                    if (depth == frames.length) {
                        frames = Arrays.copyOf(frames, Math.min(this.limits.maxControlDepth(), frames.length * 2));
                    }
                    frames[depth++] = switch (code) {
                        case 0x02 -> BLOCK;
                        case 0x03 -> LOOP;
                        case 0x04 -> IF_THEN;
                        case 0x1F -> TRY_TABLE;
                        default -> throw new AssertionError("unreachable frame opcode");
                    };
                } else if (code == 0x05) {
                    if (depth == 0) {
                        throw malformed(instruction.offset(), "else without an enclosing if");
                    }
                    final byte frame = frames[depth - 1];
                    if (frame == IF_ELSE) {
                        throw malformed(instruction.offset(), "second else in one if");
                    }
                    if (frame != IF_THEN) {
                        throw malformed(instruction.offset(), "else without an enclosing if");
                    }
                    frames[depth - 1] = IF_ELSE;
                } else if (code == 0x0B) {
                    if (depth == 0) {
                        final int end = reader.position();
                        final int count = instructionCount;
                        final byte[] source = reader.source();
                        return new DecodedExpression(offset, end, count, () -> new ExpressionIterator(
                                new ByteReader(source, offset, end, "decoded expression", offset, false),
                                iteratorReader,
                                count));
                    }
                    depth--;
                }
            }
        }
    }

    /**
     * Reports whether the last expression checked by {@link #expression(ByteReader)} used a data index.
     *
     * @return {@code true} after memory-init, data-drop, array-new-data or array-init-data
     */
    boolean usedDataIndex() {
        return this.usedDataIndex;
    }

    /**
     * Returns the first data-index instruction offset from the last checked expression.
     *
     * @return the module-absolute offset, or {@code -1} when no data index was used
     */
    int dataUseOffset() {
        return this.dataUseOffset;
    }

    /**
     * Returns the first data-index instruction name from the last checked expression.
     *
     * @return the canonical mnemonic, or {@code null} when no data index was used
     */
    @Nullable
    String dataUseName() {
        return this.dataUseName;
    }

    /**
     * Records the first data-index instruction in the current eager expression.
     *
     * @param offset the prefix-byte offset
     * @param name the canonical mnemonic
     */
    private void noteDataUse(final int offset, @NotNull final String name) {
        if (this.decoder == null) {
            return;
        }
        this.usedDataIndex = true;
        if (this.dataUseOffset < 0) {
            this.dataUseOffset = offset;
            this.dataUseName = name;
        }
    }

    /**
     * Decodes one instruction and all of its immediate bytes.
     *
     * @param reader the current expression reader
     * @return a fresh immutable instruction
     * @throws DecodeFailure if the opcode, immediate or encoding-level feature gate fails
     */
    @NotNull
    public DecodedInstruction instruction(@NotNull final ByteReader reader) {
        final int offset = reader.position();
        final int opcode = reader.u8();
        if (isLegacy(opcode)) {
            throw legacy(offset, opcode);
        }
        if (opcode == 0xFB || opcode == 0xFC || opcode == 0xFD) {
            return prefixed(reader, offset, opcode);
        }
        final String name = Opcodes.oneName(opcode);
        if (name == null) {
            throw malformed(offset, "illegal opcode " + hexByte(opcode));
        }
        gateOne(opcode, name, offset);

        BlockType blockType = null;
        List<ValType> typed = List.of();
        long[] immediates = new long[0];
        final MemoryOp memoryOp = Opcodes.oneMemory(opcode);
        final NumericOp numericOp = Opcodes.oneNumeric(opcode);
        if (numericOp != null && numericOp.feature() != null) {
            this.gates.requireInstruction(numericOp.feature(), name, offset);
        }
        if (memoryOp != null) {
            immediates = memoryArgument(reader, offset);
        } else {
            switch (opcode) {
                case 0x02, 0x03, 0x04 -> blockType = this.typeReader.blockType(reader);
                case 0x1F -> {
                    blockType = this.typeReader.blockType(reader);
                    immediates = catches(reader);
                }
                case 0x0C, 0x0D, 0x08, 0x10, 0x12, 0x14, 0x15,
                        0x20, 0x21, 0x22, 0x23, 0x24, 0x25, 0x26,
                        0x3F, 0x40, 0xD2, 0xD5, 0xD6 -> immediates = one(reader.u32());
                case 0x0E -> immediates = branchTable(reader);
                case 0x11 -> immediates = callIndirect(reader, offset, false);
                case 0x13 -> immediates = callIndirect(reader, offset, true);
                case 0x1C -> typed = valueTypes(reader);
                case 0x28, 0x29, 0x2A, 0x2B, 0x2C, 0x2D, 0x2E, 0x2F,
                        0x30, 0x31, 0x32, 0x33, 0x34, 0x35, 0x36, 0x37,
                        0x38, 0x39, 0x3A, 0x3B, 0x3C, 0x3D, 0x3E -> {
                    // Already decoded through the MemoryOp table above.
                }
                case 0x41 -> immediates = one(this.typeReaderValueS32(reader));
                case 0x42 -> immediates = one(reader.s64());
                case 0x43 -> immediates = one(Integer.toUnsignedLong(reader.f32Bits()));
                case 0x44 -> immediates = one(reader.f64Bits());
                case 0xD0 -> {
                    final HeapType heap = this.typeReader.heapType(reader);
                    typed = List.of(new RefType(true, heap));
                }
                default -> {
                    // The legal opcode has no immediate.
                }
            }
        }
        return new DecodedInstruction(
                offset,
                reader.position() - offset,
                0,
                opcode,
                name,
                immediates,
                blockType,
                typed,
                numericOp,
                memoryOp,
                null);
    }

    /**
     * Decodes one assigned prefixed instruction.
     *
     * @param reader the current expression reader
     * @param offset the prefix-byte offset
     * @param prefix the unsigned prefix byte
     * @return a fresh immutable instruction
     * @throws DecodeFailure if the sub-opcode, immediate or feature gate fails
     */
    @NotNull
    private DecodedInstruction prefixed(@NotNull final ByteReader reader, final int offset, final int prefix) {
        final long rawCode = reader.u32();
        final String name = switch (prefix) {
            case 0xFB -> Opcodes.fbName(rawCode);
            case 0xFC -> Opcodes.fcName(rawCode);
            case 0xFD -> Opcodes.fdName(rawCode);
            default -> throw new AssertionError("unexpected prefix " + prefix);
        };
        if (name == null) {
            throw malformed(offset, "illegal opcode " + hexByte(prefix) + ' ' + rawCode);
        }
        final int code = (int) rawCode;
        return switch (prefix) {
            case 0xFB -> gcInstruction(reader, offset, code, name);
            case 0xFC -> miscInstruction(reader, offset, code, name);
            case 0xFD -> simdInstruction(reader, offset, code, name);
            default -> throw new AssertionError("unexpected prefix " + prefix);
        };
    }

    /**
     * Decodes one GC-prefix instruction.
     *
     * @param reader the current expression reader
     * @param offset the prefix-byte offset
     * @param code the assigned sub-opcode
     * @param name the canonical mnemonic
     * @return the immutable instruction
     * @throws DecodeFailure if an immediate or feature gate fails
     */
    @NotNull
    private DecodedInstruction gcInstruction(@NotNull final ByteReader reader, final int offset, final int code,
                                             @NotNull final String name) {
        this.gates.requireInstruction(WasmFeature.GC, name, offset);
        long[] immediates = new long[0];
        List<ValType> typed = List.of();
        switch (code) {
            case 0, 1, 6, 7, 11, 12, 13, 14, 16 -> immediates = one(reader.u32());
            case 2, 3, 4, 5 -> immediates = two(reader.u32(), reader.u32());
            case 8 -> immediates = two(reader.u32(), reader.u32());
            case 9, 18 -> {
                immediates = two(reader.u32(), reader.u32());
                noteDataUse(offset, name);
            }
            case 10, 19 -> immediates = two(reader.u32(), reader.u32());
            case 17 -> immediates = two(reader.u32(), reader.u32());
            case 20, 21, 22, 23 -> {
                final HeapType heap = this.typeReader.heapType(reader);
                typed = List.of(new RefType(code == 21 || code == 23, heap));
            }
            case 24, 25 -> {
                final int flagOffset = reader.position();
                final int flags = reader.u8();
                if (flags > 3) {
                    throw malformed(flagOffset, "malformed cast flags " + hexByte(flags));
                }
                final long label = reader.u32();
                final HeapType source = this.typeReader.heapType(reader);
                final HeapType target = this.typeReader.heapType(reader);
                immediates = two(flags, label);
                typed = List.of(new RefType((flags & 1) != 0, source), new RefType((flags & 2) != 0, target));
            }
            default -> {
                // The assigned GC instruction has no immediate.
            }
        }
        return new DecodedInstruction(
                offset, reader.position() - offset, 0xFB, code, name, immediates, null, typed,
                null, null, null);
    }

    /**
     * Decodes one misc-prefix numeric, bulk-memory or table instruction.
     *
     * @param reader the current expression reader
     * @param offset the prefix-byte offset
     * @param code the assigned sub-opcode
     * @param name the canonical mnemonic
     * @return the immutable instruction
     * @throws DecodeFailure if an immediate or feature gate fails
     */
    @NotNull
    private DecodedInstruction miscInstruction(@NotNull final ByteReader reader, final int offset, final int code,
                                               @NotNull final String name) {
        final NumericOp numeric = Opcodes.fcNumeric(code);
        if (numeric != null) {
            final WasmFeature feature = numeric.feature();
            if (feature != null) {
                this.gates.requireInstruction(feature, name, offset);
            }
            return new DecodedInstruction(
                    offset, reader.position() - offset, 0xFC, code, name, new long[0], null, List.of(),
                    numeric, null, null);
        }
        final long[] immediates;
        switch (code) {
            case 8 -> {
                this.gates.requireInstruction(WasmFeature.BULK_MEMORY, name, offset);
                immediates = two(reader.u32(), reader.u32());
                noteDataUse(offset, name);
            }
            case 9 -> {
                this.gates.requireInstruction(WasmFeature.BULK_MEMORY, name, offset);
                immediates = one(reader.u32());
                noteDataUse(offset, name);
            }
            case 10 -> {
                this.gates.requireBulkMemoryOptInstruction(name, offset);
                immediates = two(reader.u32(), reader.u32());
            }
            case 11 -> {
                this.gates.requireBulkMemoryOptInstruction(name, offset);
                immediates = one(reader.u32());
            }
            case 12 -> {
                this.gates.requireInstruction(WasmFeature.BULK_MEMORY, name, offset);
                immediates = two(reader.u32(), reader.u32());
            }
            case 13 -> {
                this.gates.requireInstruction(WasmFeature.BULK_MEMORY, name, offset);
                immediates = one(reader.u32());
            }
            case 14 -> {
                this.gates.requireInstruction(WasmFeature.BULK_MEMORY, name, offset);
                immediates = two(reader.u32(), reader.u32());
            }
            case 15, 16, 17 -> {
                this.gates.requireInstruction(WasmFeature.REFERENCE_TYPES, name, offset);
                immediates = one(reader.u32());
            }
            default -> throw new AssertionError("unhandled misc opcode " + code);
        }
        return new DecodedInstruction(
                offset, reader.position() - offset, 0xFC, code, name, immediates, null, List.of(),
                null, null, null);
    }

    /**
     * Decodes one fixed-width or relaxed SIMD instruction.
     *
     * @param reader the current expression reader
     * @param offset the prefix-byte offset
     * @param code the assigned sub-opcode
     * @param name the canonical mnemonic
     * @return the immutable instruction
     * @throws DecodeFailure if an immediate or feature gate fails
     */
    @NotNull
    private DecodedInstruction simdInstruction(@NotNull final ByteReader reader, final int offset, final int code,
                                               @NotNull final String name) {
        this.gates.requireInstruction(WasmFeature.SIMD, name, offset);
        final SimdOp operation = Opcodes.fdSimd(code);
        final long[] immediates;
        if (code == 12) {
            final byte[] vector = reader.bytes16();
            immediates = two(littleLong(vector, 0), littleLong(vector, Long.BYTES));
        } else {
            if (operation == null) {
                throw new AssertionError("assigned SIMD opcode has no descriptor: " + code);
            }
            if (operation.feature() != WasmFeature.SIMD) {
                this.gates.requireInstruction(operation.feature(), name, offset);
            }
            immediates = switch (operation.immediate()) {
                case NONE -> new long[0];
                case LANE -> one(reader.u8());
                case MEMORY -> memoryArgument(reader, offset);
                case MEMORY_LANE -> append(memoryArgument(reader, offset), reader.u8());
                case SHUFFLE -> lanes(reader, 16);
                default -> throw new AssertionError("unhandled SIMD immediate " + operation.immediate());
            };
        }
        return new DecodedInstruction(
                offset, reader.position() - offset, 0xFD, code, name, immediates, null, List.of(),
                null, null, operation);
    }

    /**
     * Applies one-byte instruction feature gates before reading immediates.
     *
     * @param opcode the assigned one-byte opcode
     * @param name the canonical mnemonic
     * @param offset the opcode byte offset
     * @throws DecodeFailure if a required feature is disabled
     */
    private void gateOne(final int opcode, @NotNull final String name, final int offset) {
        switch (opcode) {
            case 0x08, 0x0A, 0x1F -> this.gates.requireInstruction(WasmFeature.EXCEPTIONS, name, offset);
            case 0x12, 0x13 -> this.gates.requireInstruction(WasmFeature.TAIL_CALL, name, offset);
            case 0x14, 0xD4, 0xD5, 0xD6 ->
                    this.gates.requireInstruction(WasmFeature.FUNCTION_REFERENCES, name, offset);
            case 0x15 -> {
                this.gates.requireInstruction(WasmFeature.TAIL_CALL, name, offset);
                this.gates.requireInstruction(WasmFeature.FUNCTION_REFERENCES, name, offset);
            }
            case 0x1C, 0x25, 0x26, 0xD0, 0xD1, 0xD2 ->
                    this.gates.requireInstruction(WasmFeature.REFERENCE_TYPES, name, offset);
            case 0xD3 -> this.gates.requireInstruction(WasmFeature.GC, name, offset);
            default -> {
                // The base instruction or enum-backed operation performs any remaining gate.
            }
        }
    }

    /**
     * Decodes a memory argument normalized to alignment, memory index and raw offset.
     *
     * @param reader the current expression reader
     * @param instructionOffset the opcode or prefix offset
     * @return the three normalized values
     * @throws DecodeFailure if flags, integer encodings or multi-memory gating fail
     */
    private long @NotNull [] memoryArgument(@NotNull final ByteReader reader, final int instructionOffset) {
        final int flagsOffset = reader.position();
        final long flags = reader.u32();
        if (flags >= 128) {
            throw malformed(flagsOffset, "malformed memory argument flags " + flags);
        }
        final long memoryIndex;
        if ((flags & 0x40) != 0) {
            this.gates.require(
                    WasmFeature.MULTI_MEMORY,
                    "memory index in a memory argument",
                    instructionOffset);
            memoryIndex = reader.u32();
        } else {
            memoryIndex = 0;
        }
        return new long[]{flags & 0x3F, memoryIndex, reader.u64()};
    }

    /**
     * Decodes an indirect-call type and table index.
     *
     * @param reader the current expression reader
     * @param offset the opcode offset
     * @param alwaysLeb whether the instruction always admits a full table-index LEB
     * @return type index followed by table index
     * @throws DecodeFailure if the base call-indirect zero byte or a feature gate fails
     */
    private long @NotNull [] callIndirect(@NotNull final ByteReader reader, final int offset,
                                          final boolean alwaysLeb) {
        final long typeIndex = reader.u32();
        if (alwaysLeb) {
            return two(typeIndex, reader.u32());
        }
        final int tableOffset = reader.position();
        if (reader.peekU8() == 0) {
            reader.u8();
            return two(typeIndex, 0);
        }
        this.gates.requireCallIndirectTableIndex("call_indirect table index encoding", tableOffset);
        return two(typeIndex, reader.u32());
    }

    /**
     * Decodes a branch-table target vector plus its default label.
     *
     * @param reader the current expression reader
     * @return targets followed by the default label
     * @throws DecodeFailure if the vector or a label is malformed
     */
    private long @NotNull [] branchTable(@NotNull final ByteReader reader) {
        final int count = reader.count();
        final LongValues values = new LongValues(Math.min(count + 1L, 1024));
        for (int index = 0; index < count; index++) {
            values.add(reader.u32());
            tick();
        }
        values.add(reader.u32());
        return values.toArray();
    }

    /**
     * Decodes a typed-select value-type vector without imposing validation arity.
     *
     * @param reader the current expression reader
     * @return the unmodifiable copied type sequence
     * @throws DecodeFailure if a type is malformed or gated
     */
    @NotNull
    private List<ValType> valueTypes(@NotNull final ByteReader reader) {
        final int count = reader.count();
        final List<ValType> result = new ArrayList<>(Math.min(count, 1024));
        for (int index = 0; index < count; index++) {
            result.add(this.typeReader.valueType(reader));
            tick();
        }
        return List.copyOf(result);
    }

    /**
     * Decodes try-table catches into kind, tag-or-minus-one and label triples.
     *
     * @param reader the current expression reader
     * @return normalized catch triples
     * @throws DecodeFailure if a catch kind or index is malformed
     */
    private long @NotNull [] catches(@NotNull final ByteReader reader) {
        final int count = reader.count();
        final LongValues values = new LongValues(Math.min((long) count * 3, 1024));
        for (int index = 0; index < count; index++) {
            final int offset = reader.position();
            final int kind = reader.u8();
            if (kind > 3) {
                throw malformed(offset, "malformed catch clause " + hexByte(kind));
            }
            values.add(kind);
            if (kind == 0 || kind == 1) {
                values.add(reader.u32());
            } else {
                values.add(-1);
            }
            values.add(reader.u32());
            tick();
        }
        return values.toArray();
    }

    /**
     * Decodes a fixed number of raw lane bytes.
     *
     * @param reader the current expression reader
     * @param count the fixed lane-byte count
     * @return one normalized value per lane byte
     */
    private static long @NotNull [] lanes(@NotNull final ByteReader reader, final int count) {
        final long[] result = new long[count];
        for (int index = 0; index < count; index++) {
            result[index] = reader.u8();
        }
        return result;
    }

    /**
     * Reconstructs one little-endian 64-bit half of a vector constant.
     *
     * @param bytes the sixteen-byte vector
     * @param offset the half offset, zero or eight
     * @return the raw 64-bit pattern
     */
    private static long littleLong(@NotNull final byte @NotNull [] bytes, final int offset) {
        long result = 0;
        for (int shift = 0; shift < Long.SIZE; shift += Byte.SIZE) {
            result |= (long) (bytes[offset + shift / Byte.SIZE] & 0xFF) << shift;
        }
        return result;
    }

    /**
     * Reads a signed i32 value while retaining its sign extension in a long immediate.
     *
     * @param reader the current expression reader
     * @return the sign-extended value
     */
    private long typeReaderValueS32(@NotNull final ByteReader reader) {
        return reader.s32();
    }

    /**
     * Advances the shared cancellation countdown when eager checking is active.
     */
    private void tick() {
        final ModuleDecoder owner = this.decoder;
        if (owner != null) {
            owner.tick();
        }
    }

    /**
     * Reports a decoder resource-limit violation.
     *
     * @param offset the construct offset
     * @param limit the bounded limit name
     * @param actual the observed value
     * @param maximum the configured maximum
     * @return the stackless failure to throw
     */
    @NotNull
    private static DecodeFailure limitExceeded(final int offset, @NotNull final String limit, final long actual,
                                               final long maximum) {
        return new DecodeFailure(new WasmProblem(
                WasmCodes.DECODE_LIMIT_EXCEEDED,
                offset,
                List.of(
                        Arg.text("limit", limit),
                        Arg.number("actual", actual),
                        Arg.number("maximum", maximum))));
    }

    /**
     * Reports one grammar violation.
     *
     * @param offset the malformed construct offset
     * @param detail the bounded grammar detail
     * @return the stackless failure to throw
     */
    @NotNull
    private static DecodeFailure malformed(final int offset, @NotNull final String detail) {
        return new DecodeFailure(new WasmProblem(
                WasmCodes.MALFORMED_MODULE,
                offset,
                List.of(Arg.text("detail", detail))));
    }

    /**
     * Reports one obsolete exception opcode with its former mnemonic.
     *
     * @param offset the opcode byte offset
     * @param opcode the obsolete unsigned byte
     * @return the stackless failure to throw
     */
    @NotNull
    private static DecodeFailure legacy(final int offset, final int opcode) {
        final String name = switch (opcode) {
            case 0x06 -> "try";
            case 0x07 -> "catch";
            case 0x09 -> "rethrow";
            case 0x18 -> "delegate";
            case 0x19 -> "catch_all";
            default -> throw new AssertionError("not a legacy exception opcode: " + opcode);
        };
        return new DecodeFailure(new WasmProblem(
                WasmCodes.LEGACY_EXCEPTION_OPCODE,
                offset,
                List.of(Arg.code("opcode", name + " (" + hexByte(opcode) + ')'))));
    }

    /**
     * Reports whether a byte belongs to the legacy exception proposal.
     *
     * @param opcode the unsigned one-byte opcode
     * @return {@code true} for the five obsolete opcodes
     */
    private static boolean isLegacy(final int opcode) {
        return opcode == 0x06 || opcode == 0x07 || opcode == 0x09 || opcode == 0x18 || opcode == 0x19;
    }

    /**
     * Wraps one immediate in a fresh array.
     *
     * @param value the single value
     * @return a fresh one-element array
     */
    private static long @NotNull [] one(final long value) {
        return new long[]{value};
    }

    /**
     * Wraps two immediates in a fresh array.
     *
     * @param first the first value
     * @param second the second value
     * @return a fresh two-element array
     */
    private static long @NotNull [] two(final long first, final long second) {
        return new long[]{first, second};
    }

    /**
     * Appends one value to an immutable immediate prefix.
     *
     * @param values the existing values
     * @param value the value to append
     * @return a fresh array
     */
    private static long @NotNull [] append(@NotNull final long @NotNull [] values, final long value) {
        final long[] result = Arrays.copyOf(values, values.length + 1);
        result[values.length] = value;
        return result;
    }

    /**
     * Renders one unsigned byte as a stable two-digit hexadecimal value.
     *
     * @param value the unsigned byte
     * @return text in the form {@code 0x0a}
     */
    @NotNull
    private static String hexByte(final int value) {
        final String digits = Integer.toHexString(value & 0xFF);
        return digits.length() == 1 ? "0x0" + digits : "0x" + digits;
    }

    /**
     * Accumulates counted immediates without sizing an allocation from an untrusted count.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class LongValues {

        /**
         * Mutable storage grown geometrically from a bounded initial capacity.
         */
        private long @NotNull [] values;

        /**
         * Number of initialized values.
         */
        private int size;

        /**
         * Creates an accumulator with a caller-bounded initial capacity.
         *
         * @param initialCapacity the capacity from zero through 1,024
         */
        LongValues(final long initialCapacity) {
            this.values = new long[(int) initialCapacity];
        }

        /**
         * Appends one immediate, growing geometrically when needed.
         *
         * @param value the immediate value
         */
        void add(final long value) {
            if (this.size == this.values.length) {
                final int capacity = this.values.length == 0 ? 1 : Math.multiplyExact(this.values.length, 2);
                this.values = Arrays.copyOf(this.values, capacity);
            }
            this.values[this.size++] = value;
        }

        /**
         * Returns a trimmed copy of initialized values.
         *
         * @return a fresh exact-size array
         */
        long @NotNull [] toArray() {
            return Arrays.copyOf(this.values, this.size);
        }
    }
}
