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
import de.splatgames.aether.nodes.wasm.decode.WasmProblem;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedRecGroup;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedType;
import de.splatgames.aether.nodes.wasm.feature.WasmFeature;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.type.AbsHeapType;
import de.splatgames.aether.nodes.wasm.type.AddressType;
import de.splatgames.aether.nodes.wasm.type.ArrayType;
import de.splatgames.aether.nodes.wasm.type.CompositeType;
import de.splatgames.aether.nodes.wasm.type.FieldType;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.GlobalType;
import de.splatgames.aether.nodes.wasm.type.HeapType;
import de.splatgames.aether.nodes.wasm.type.Limits;
import de.splatgames.aether.nodes.wasm.type.MemoryType;
import de.splatgames.aether.nodes.wasm.type.Mutability;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.PackedType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.StorageType;
import de.splatgames.aether.nodes.wasm.type.StructType;
import de.splatgames.aether.nodes.wasm.type.TableType;
import de.splatgames.aether.nodes.wasm.type.ValType;
import de.splatgames.aether.nodes.wasm.type.VecType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Decodes the WebAssembly 3.0 binary type grammar and applies encoding-level proposal gates.
 *
 * <p>Type indices are interned through one {@link TypeTable}, including forward and undefined references. Vector
 * storage
 * starts at at most 1,024 entries after {@link ByteReader#count()} has bounded the count by remaining bytes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TypeReader {

    /**
     * Per-module symbolic type table.
     */
    @NotNull
    private final TypeTable types;

    /**
     * Encoding-level feature checker.
     */
    @NotNull
    private final FeatureGates gates;

    /**
     * Shared cancellation countdown owner.
     */
    @Nullable
    private final ModuleDecoder decoder;

    /**
     * Creates a type reader sharing one module's tables and polling state.
     *
     * @param types the per-module type table
     * @param gates the feature checker
     * @param decoder the cancellation countdown owner, or {@code null} for lazy in-memory iteration
     * @throws NullPointerException if {@code types} or {@code gates} is {@code null}
     */
    TypeReader(@NotNull final TypeTable types, @NotNull final FeatureGates gates,
               @Nullable final ModuleDecoder decoder) {
        this.types = Objects.requireNonNull(types, "types");
        this.gates = Objects.requireNonNull(gates, "gates");
        this.decoder = decoder;
    }

    /**
     * Decodes one recursion group or one bare subtype.
     *
     * @param reader the enclosing type-section reader
     * @return the immutable decoded group
     * @throws DecodeFailure if the type grammar or a feature gate fails
     */
    @NotNull
    DecodedRecGroup recGroup(@NotNull final ByteReader reader) {
        final int offset = reader.position();
        final int firstTypeIndex = this.types.definedCount();
        if (reader.peekU8() != 0x4E) {
            final DecodedType member = subType(reader, firstTypeIndex);
            this.types.defineNext();
            tick();
            return new DecodedRecGroup(offset, firstTypeIndex, List.of(member));
        }
        reader.u8();
        this.gates.require(WasmFeature.GC, "recursion group", offset);
        final int count = reader.count();
        final List<DecodedType> members = new ArrayList<>(Math.min(count, 1024));
        for (int index = 0; index < count; index++) {
            members.add(subType(reader, firstTypeIndex + index));
            this.types.defineNext();
            tick();
        }
        return new DecodedRecGroup(offset, firstTypeIndex, members);
    }

    /**
     * Decodes one subtype whose handle was preallocated with its recursion group.
     *
     * @param reader the enclosing type-section reader
     * @param index the flattened non-negative type index
     * @return the immutable decoded type
     * @throws DecodeFailure if the subtype grammar or a feature gate fails
     */
    @NotNull
    private DecodedType subType(@NotNull final ByteReader reader, final int index) {
        final int offset = reader.position();
        final TypeHandle handle = this.types.handle(index);
        final List<TypeHandle> supertypes;
        final boolean finalType;
        final int lead = reader.peekU8();
        if (lead == 0x4F || lead == 0x50) {
            reader.u8();
            this.gates.require(WasmFeature.GC, "subtype declaration", offset);
            finalType = lead == 0x4F;
            final int count = reader.count();
            supertypes = new ArrayList<>(Math.min(count, 1024));
            for (int superIndex = 0; superIndex < count; superIndex++) {
                supertypes.add(this.types.handle(reader.u32()));
                tick();
            }
        } else {
            finalType = true;
            supertypes = List.of();
        }
        return new DecodedType(index, offset, handle, finalType, supertypes, composite(reader));
    }

    /**
     * Decodes a function, structure or array composite type.
     *
     * @param reader the current binary reader
     * @return the decoded composite value
     * @throws DecodeFailure if the leading byte, a field or a feature gate fails
     */
    @NotNull
    CompositeType composite(@NotNull final ByteReader reader) {
        final int offset = reader.position();
        final int code = reader.u8();
        return switch (code) {
            case 0x60 -> functionType(reader);
            case 0x5F -> {
                this.gates.require(WasmFeature.GC, "struct type", offset);
                final int count = reader.count();
                final List<FieldType> fields = new ArrayList<>(Math.min(count, 1024));
                for (int index = 0; index < count; index++) {
                    fields.add(field(reader));
                    tick();
                }
                yield new StructType(fields);
            }
            case 0x5E -> {
                this.gates.require(WasmFeature.GC, "array type", offset);
                yield new ArrayType(field(reader));
            }
            default -> throw malformed(offset, "malformed composite type " + hexByte(code));
        };
    }

    /**
     * Decodes parameter and result vectors of a function type.
     *
     * @param reader the current binary reader
     * @return the immutable function type
     * @throws DecodeFailure if a value type is malformed or gated
     */
    @NotNull
    private FuncType functionType(@NotNull final ByteReader reader) {
        final int parameterCount = reader.count();
        final List<ValType> parameters = parameterCount == 0
                ? List.of()
                : new ArrayList<>(Math.min(parameterCount, 1024));
        for (int index = 0; index < parameterCount; index++) {
            parameters.add(valueType(reader));
            tick();
        }
        final int resultCount = reader.count();
        if (parameterCount == 0 && resultCount == 0) {
            return FuncType.empty();
        }
        final List<ValType> results = resultCount == 0
                ? List.of()
                : new ArrayList<>(Math.min(resultCount, 1024));
        for (int index = 0; index < resultCount; index++) {
            results.add(valueType(reader));
            tick();
        }
        return FuncType.of(parameters, results);
    }

    /**
     * Decodes one GC field type.
     *
     * @param reader the current binary reader
     * @return the immutable storage and mutability pair
     * @throws DecodeFailure if storage or mutability is malformed
     */
    @NotNull
    FieldType field(@NotNull final ByteReader reader) {
        final StorageType storage = storageType(reader);
        final int mutabilityOffset = reader.position();
        final int encodedMutability = reader.u8();
        final Mutability mutability = switch (encodedMutability) {
            case 0 -> Mutability.CONST;
            case 1 -> Mutability.VAR;
            default -> throw malformed(
                    mutabilityOffset, "malformed mutability " + hexByte(encodedMutability));
        };
        return new FieldType(storage, mutability);
    }

    /**
     * Decodes packed or full-width field storage.
     *
     * @param reader the current binary reader
     * @return the immutable storage value
     * @throws DecodeFailure if the value type is malformed or gated
     */
    @NotNull
    StorageType storageType(@NotNull final ByteReader reader) {
        return switch (reader.peekU8()) {
            case 0x78 -> {
                reader.u8();
                yield new StorageType.Packed(PackedType.I8);
            }
            case 0x77 -> {
                reader.u8();
                yield new StorageType.Packed(PackedType.I16);
            }
            default -> new StorageType.Value(valueType(reader));
        };
    }

    /**
     * Decodes one non-bottom value type and applies its encoding gates.
     *
     * @param reader the current binary reader
     * @return the decoded value type
     * @throws DecodeFailure if the leading byte or a feature gate fails
     */
    @NotNull
    ValType valueType(@NotNull final ByteReader reader) {
        final int offset = reader.position();
        final int lead = reader.peekU8();
        final ValType type = switch (lead) {
            case 0x7F -> {
                reader.u8();
                yield NumType.I32;
            }
            case 0x7E -> {
                reader.u8();
                yield NumType.I64;
            }
            case 0x7D -> {
                reader.u8();
                yield NumType.F32;
            }
            case 0x7C -> {
                reader.u8();
                yield NumType.F64;
            }
            case 0x7B -> {
                reader.u8();
                yield VecType.V128;
            }
            case 0x63, 0x64, 0x69, 0x6A, 0x6B, 0x6C, 0x6D, 0x6E, 0x6F, 0x70, 0x71, 0x72, 0x73, 0x74 ->
                    referenceType(reader);
            default -> throw malformed(offset, "malformed value type " + hexByte(lead));
        };
        this.gates.requireValueType(type, offset);
        return type;
    }

    /**
     * Decodes one table or element reference type.
     *
     * @param reader the current binary reader
     * @return the decoded reference type
     * @throws DecodeFailure if the type is malformed or gated
     */
    @NotNull
    RefType elementType(@NotNull final ByteReader reader) {
        final int offset = reader.position();
        final RefType type = referenceType(reader);
        this.gates.requireElementType(type, offset);
        return type;
    }

    /**
     * Decodes a reference type without applying the caller-specific outer reference gate.
     *
     * @param reader the current binary reader
     * @return the decoded reference type
     * @throws DecodeFailure if the leading byte or heap type is malformed
     */
    @NotNull
    private RefType referenceType(@NotNull final ByteReader reader) {
        final int offset = reader.position();
        final int lead = reader.u8();
        final RefType type;
        if (lead == 0x63 || lead == 0x64) {
            this.gates.require(WasmFeature.FUNCTION_REFERENCES, "long-form reference type", offset);
            final HeapType heap = heapType(reader);
            type = heap instanceof HeapType.Indexed indexed
                    ? this.types.reference(indexed, lead == 0x63)
                    : new RefType(lead == 0x63, heap);
        } else {
            final AbsHeapType heap = abstractHeap(lead);
            if (heap == null) {
                throw malformed(offset, "malformed reference type " + hexByte(lead));
            }
            type = new RefType(true, heap);
        }
        return type;
    }

    /**
     * Decodes one abstract shorthand or non-negative signed-33 type index.
     *
     * @param reader the current binary reader
     * @return the decoded heap type
     * @throws DecodeFailure if a negative non-shorthand value or a feature gate fails
     */
    @NotNull
    HeapType heapType(@NotNull final ByteReader reader) {
        final int offset = reader.position();
        final int lead = reader.peekU8();
        final AbsHeapType abstractType = abstractHeap(lead);
        if (abstractType != null) {
            reader.u8();
            this.gates.requireHeapType(abstractType, offset);
            return abstractType;
        }
        final long index = reader.s33();
        if (index < 0) {
            throw malformed(offset, "malformed heap type " + hexByte(lead));
        }
        final HeapType indexed = this.types.heap(index);
        this.gates.requireHeapType(indexed, offset);
        return indexed;
    }

    /**
     * Decodes an empty, single-result or indexed structured block type.
     *
     * @param reader the current instruction reader
     * @return the decoded block type
     * @throws DecodeFailure if the form is malformed or gated
     */
    @NotNull
    BlockType blockType(@NotNull final ByteReader reader) {
        final int offset = reader.position();
        final int lead = reader.peekU8();
        if (lead == 0x40) {
            reader.u8();
            return BlockType.empty();
        }
        if (lead >= 0x69 && lead <= 0x74 || lead >= 0x7B && lead <= 0x7F || lead == 0x63 || lead == 0x64) {
            return BlockType.of(valueType(reader));
        }
        final long index = reader.s33();
        if (index < 0) {
            throw malformed(offset, "malformed block type " + hexByte(lead));
        }
        this.gates.require(WasmFeature.MULTI_VALUE, "block type index", offset);
        return BlockType.of(this.types.handle(index));
    }

    /**
     * Decodes one table type.
     *
     * @param reader the current binary reader
     * @return the immutable table type
     * @throws DecodeFailure if the reference type, limits or feature gates fail
     */
    @NotNull
    TableType tableType(@NotNull final ByteReader reader) {
        return new TableType(elementType(reader), limits(reader, true));
    }

    /**
     * Decodes one memory type.
     *
     * @param reader the current binary reader
     * @return the immutable memory type
     * @throws DecodeFailure if the limits or feature gates fail
     */
    @NotNull
    MemoryType memoryType(@NotNull final ByteReader reader) {
        return new MemoryType(limits(reader, false));
    }

    /**
     * Decodes one global type.
     *
     * @param reader the current binary reader
     * @return the immutable global type
     * @throws DecodeFailure if the value type or mutability is malformed
     */
    @NotNull
    GlobalType globalType(@NotNull final ByteReader reader) {
        final ValType type = valueType(reader);
        final int offset = reader.position();
        final int encoded = reader.u8();
        final Mutability mutability = switch (encoded) {
            case 0 -> Mutability.CONST;
            case 1 -> Mutability.VAR;
            default -> throw malformed(offset, "malformed mutability " + hexByte(encoded));
        };
        return new GlobalType(type, mutability);
    }

    /**
     * Decodes 32- or 64-bit address limits using the WebAssembly 3.0 flag byte grammar.
     *
     * @param reader the current binary reader
     * @param table whether the limits belong to a table rather than memory
     * @return the immutable raw limits
     * @throws DecodeFailure if flags, integers or memory64 gating fail
     */
    @NotNull
    Limits limits(@NotNull final ByteReader reader, final boolean table) {
        final int offset = reader.position();
        final int flags = reader.u8();
        if (flags != 0x00 && flags != 0x01 && flags != 0x04 && flags != 0x05) {
            throw malformed(offset, "malformed limits flags " + hexByte(flags));
        }
        final boolean memory64 = (flags & 0x04) != 0;
        if (memory64) {
            this.gates.require(
                    WasmFeature.MEMORY64,
                    table ? "64-bit table limits" : "64-bit memory limits",
                    offset);
        }
        final AddressType address = memory64 ? AddressType.I64 : AddressType.I32;
        final long minimum = reader.u64();
        if ((flags & 0x01) == 0) {
            return Limits.of(address, minimum);
        }
        return Limits.of(address, minimum, reader.u64());
    }

    /**
     * Maps an abstract heap shorthand byte to its value.
     *
     * @param code the unsigned candidate byte
     * @return the abstract type, or {@code null} when the byte is not a shorthand
     */
    @Nullable
    private static AbsHeapType abstractHeap(final int code) {
        for (final AbsHeapType type : AbsHeapType.values()) {
            if (type.byteCode() == code) {
                return type;
            }
        }
        return null;
    }

    /**
     * Advances the shared cancellation countdown when eager decoding is active.
     */
    private void tick() {
        final ModuleDecoder owner = this.decoder;
        if (owner != null) {
            owner.tick();
        }
    }

    /**
     * Creates one malformed-module failure.
     *
     * @param offset the malformed field offset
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
}
