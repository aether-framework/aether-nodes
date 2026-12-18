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

import de.splatgames.aether.nodes.wasm.binary.CustomPlacement;
import de.splatgames.aether.nodes.wasm.code.BlockType;
import de.splatgames.aether.nodes.wasm.code.SimdOp;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedCustomSection;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedData;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedElement;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedExport;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedExpression;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedFunction;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedGlobal;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedImport;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedInstruction;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedMemory;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedRecGroup;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedTable;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedTag;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedType;
import de.splatgames.aether.nodes.wasm.decode.module.ExternKind;
import de.splatgames.aether.nodes.wasm.decode.module.SegmentMode;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.internal.ByteSink;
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
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.StorageType;
import de.splatgames.aether.nodes.wasm.type.StructType;
import de.splatgames.aether.nodes.wasm.type.TableType;
import de.splatgames.aether.nodes.wasm.type.ValType;
import de.splatgames.aether.nodes.wasm.type.VecType;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;

/**
 * Writes the deterministic canonical binary form of one successfully decoded module.
 *
 * <p>All integer fields use minimal LEB128. Type and reference shorthands, memory arguments and section presence are
 * normalized while original segment grammar flags and local grouping are retained. The encoder is confined to one call.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ModuleEncoder {

    /**
     * Immutable decoded source model.
     */
    @NotNull
    private final DecodedModule module;

    /**
     * Final module output.
     */
    @NotNull
    private final ByteSink output = new ByteSink();

    /**
     * Reusable standard-section payload sink.
     */
    @NotNull
    private final ByteSink section = new ByteSink();

    /**
     * Creates an encoder for one immutable module.
     *
     * @param module the successfully decoded source model
     * @throws NullPointerException if {@code module} is {@code null}
     */
    public ModuleEncoder(@NotNull final DecodedModule module) {
        this.module = Objects.requireNonNull(module, "module");
    }

    /**
     * Writes all standard slots and custom sections in canonical order.
     *
     * @return a fresh exact-size byte array
     * @throws IllegalStateException if model invariants are internally inconsistent
     */
    public byte @NotNull [] encode() {
        this.output.bytes(new byte[]{0x00, 0x61, 0x73, 0x6D, 0x01, 0x00, 0x00, 0x00});
        custom(CustomPlacement.FIRST);
        typeSection();
        custom(CustomPlacement.AFTER_TYPE);
        importSection();
        custom(CustomPlacement.AFTER_IMPORT);
        functionSection();
        custom(CustomPlacement.AFTER_FUNCTION);
        tableSection();
        custom(CustomPlacement.AFTER_TABLE);
        memorySection();
        custom(CustomPlacement.AFTER_MEMORY);
        tagSection();
        custom(CustomPlacement.AFTER_TAG);
        globalSection();
        custom(CustomPlacement.AFTER_GLOBAL);
        exportSection();
        custom(CustomPlacement.AFTER_EXPORT);
        startSection();
        custom(CustomPlacement.AFTER_START);
        elementSection();
        custom(CustomPlacement.AFTER_ELEMENT);
        dataCountSection();
        custom(CustomPlacement.AFTER_DATA_COUNT);
        codeSection();
        custom(CustomPlacement.AFTER_CODE);
        dataSection();
        custom(CustomPlacement.LAST);
        final byte[] encoded = this.output.toByteArray();
        if (encoded.length > this.module.size()) {
            throw new IllegalStateException(
                    "canonical encoding grew from " + this.module.size() + " to " + encoded.length + " bytes");
        }
        return encoded;
    }

    /**
     * Writes the type section when at least one recursion group exists.
     */
    private void typeSection() {
        final List<DecodedRecGroup> groups = this.module.recGroups();
        if (groups.isEmpty()) {
            return;
        }
        this.section.u32(groups.size());
        for (final DecodedRecGroup group : groups) {
            if (group.types().size() == 1) {
                subType(group.types().getFirst());
            } else {
                this.section.u8(0x4E).u32(group.types().size());
                for (final DecodedType type : group.types()) {
                    subType(type);
                }
            }
        }
        finishSection(SectionIds.TYPE);
    }

    /**
     * Writes one canonical subtype wrapper and composite.
     *
     * @param type the decoded type entry
     */
    private void subType(@NotNull final DecodedType type) {
        if (!type.isFinal() || !type.supertypes().isEmpty()) {
            this.section.u8(type.isFinal() ? 0x4F : 0x50).u32(type.supertypes().size());
            for (final TypeHandle supertype : type.supertypes()) {
                this.section.u32(requireTypeIndex(supertype));
            }
        }
        composite(type.composite());
    }

    /**
     * Writes one function, structure or array composite type.
     *
     * @param type the immutable composite value
     */
    private void composite(@NotNull final CompositeType type) {
        switch (type) {
            case final FuncType function -> {
                this.section.u8(0x60).u32(function.params().size());
                for (final ValType parameter : function.params()) {
                    valueType(this.section, parameter);
                }
                this.section.u32(function.results().size());
                for (final ValType result : function.results()) {
                    valueType(this.section, result);
                }
            }
            case final StructType structure -> {
                this.section.u8(0x5F).u32(structure.fields().size());
                for (final FieldType field : structure.fields()) {
                    field(this.section, field);
                }
            }
            case final ArrayType array -> {
                this.section.u8(0x5E);
                field(this.section, array.element());
            }
        }
    }

    /**
     * Writes the import section when non-empty.
     */
    private void importSection() {
        if (this.module.imports().isEmpty()) {
            return;
        }
        this.section.u32(this.module.imports().size());
        for (final DecodedImport entry : this.module.imports()) {
            this.section.name(entry.module()).name(entry.name()).u8(entry.kind().byteCode());
            switch (entry.kind()) {
                case FUNC, TAG -> {
                    if (entry.kind() == ExternKind.TAG) {
                        this.section.u8(0);
                    }
                    this.section.u32(entry.typeIndex());
                }
                case TABLE -> tableType(this.section, entry.table());
                case MEMORY -> memoryType(this.section, entry.memory());
                case GLOBAL -> globalType(this.section, entry.global());
                default -> throw new AssertionError("unhandled import kind " + entry.kind());
            }
        }
        finishSection(SectionIds.IMPORT);
    }

    /**
     * Writes type indices of defined functions when non-empty.
     */
    private void functionSection() {
        if (this.module.functions().isEmpty()) {
            return;
        }
        this.section.u32(this.module.functions().size());
        for (final DecodedFunction function : this.module.functions()) {
            this.section.u32(function.typeIndex());
        }
        finishSection(SectionIds.FUNCTION);
    }

    /**
     * Writes short and extended table definitions when non-empty.
     */
    private void tableSection() {
        if (this.module.tables().isEmpty()) {
            return;
        }
        this.section.u32(this.module.tables().size());
        for (final DecodedTable table : this.module.tables()) {
            if (table.init() != null) {
                this.section.u8(0x40).u8(0);
            }
            tableType(this.section, table.type());
            if (table.init() != null) {
                expression(this.section, table.init());
            }
        }
        finishSection(SectionIds.TABLE);
    }

    /**
     * Writes defined memories when non-empty.
     */
    private void memorySection() {
        if (this.module.memories().isEmpty()) {
            return;
        }
        this.section.u32(this.module.memories().size());
        for (final DecodedMemory memory : this.module.memories()) {
            memoryType(this.section, memory.type());
        }
        finishSection(SectionIds.MEMORY);
    }

    /**
     * Writes defined exception tags when non-empty.
     */
    private void tagSection() {
        if (this.module.tags().isEmpty()) {
            return;
        }
        this.section.u32(this.module.tags().size());
        for (final DecodedTag tag : this.module.tags()) {
            this.section.u8(0).u32(tag.typeIndex());
        }
        finishSection(SectionIds.TAG);
    }

    /**
     * Writes defined globals when non-empty.
     */
    private void globalSection() {
        if (this.module.globals().isEmpty()) {
            return;
        }
        this.section.u32(this.module.globals().size());
        for (final DecodedGlobal global : this.module.globals()) {
            globalType(this.section, global.type());
            expression(this.section, global.init());
        }
        finishSection(SectionIds.GLOBAL);
    }

    /**
     * Writes exports when non-empty.
     */
    private void exportSection() {
        if (this.module.exports().isEmpty()) {
            return;
        }
        this.section.u32(this.module.exports().size());
        for (final DecodedExport entry : this.module.exports()) {
            this.section.name(entry.name()).u8(entry.kind().byteCode()).u32(entry.index());
        }
        finishSection(SectionIds.EXPORT);
    }

    /**
     * Writes the optional start function.
     */
    private void startSection() {
        if (this.module.startFunction() < 0) {
            return;
        }
        this.section.u32(this.module.startFunction());
        finishSection(SectionIds.START);
    }

    /**
     * Writes all original element grammar forms when non-empty.
     */
    private void elementSection() {
        if (this.module.elements().isEmpty()) {
            return;
        }
        this.section.u32(this.module.elements().size());
        for (final DecodedElement element : this.module.elements()) {
            final int flags = element.flags();
            this.section.u32(flags);
            if (flags == 2 || flags == 6) {
                this.section.u32(element.tableIndex());
            }
            if (element.mode() == SegmentMode.ACTIVE) {
                expression(this.section, element.offsetExpression());
            }
            if (flags >= 1 && flags <= 3) {
                this.section.u8(0);
            } else if (flags >= 5) {
                referenceType(this.section, element.type());
            }
            this.section.u32(element.itemCount());
            for (int item = 0; item < element.itemCount(); item++) {
                if (element.usesExpressions()) {
                    expression(this.section, element.expression(item));
                } else {
                    this.section.u32(element.functionIndex(item));
                }
            }
        }
        finishSection(SectionIds.ELEMENT);
    }

    /**
     * Writes the optional data-count section.
     */
    private void dataCountSection() {
        if (this.module.dataCount() < 0) {
            return;
        }
        this.section.u32(this.module.dataCount());
        finishSection(SectionIds.DATA_COUNT);
    }

    /**
     * Writes code entries and preserves local grouping when functions are present.
     */
    private void codeSection() {
        if (this.module.functions().isEmpty()) {
            return;
        }
        this.section.u32(this.module.functions().size());
        for (final DecodedFunction function : this.module.functions()) {
            final ByteSink body = new ByteSink();
            body.u32(function.localGroups().size());
            for (final DecodedFunction.LocalGroup group : function.localGroups()) {
                body.u32(group.count());
                valueType(body, group.type());
            }
            expression(body, function.body());
            this.section.u32(body.size()).append(body);
        }
        finishSection(SectionIds.CODE);
    }

    /**
     * Writes data segments and exact payload bytes when non-empty.
     */
    private void dataSection() {
        if (this.module.data().isEmpty()) {
            return;
        }
        this.section.u32(this.module.data().size());
        for (final DecodedData segment : this.module.data()) {
            this.section.u32(segment.flags());
            if (segment.flags() == 2) {
                this.section.u32(segment.memoryIndex());
            }
            if (segment.mode() == SegmentMode.ACTIVE) {
                expression(this.section, segment.offsetExpression());
            }
            this.section.sizedBytes(segment.payloadBytes());
        }
        finishSection(SectionIds.DATA);
    }

    /**
     * Writes every custom section assigned to one standard-section slot in original order.
     *
     * @param placement the slot currently being emitted
     */
    private void custom(@NotNull final CustomPlacement placement) {
        for (final DecodedCustomSection custom : this.module.customSections()) {
            if (custom.placement() == placement) {
                final ByteSink payload = new ByteSink();
                payload.name(custom.name()).bytes(custom.payloadBytes());
                this.output.u8(SectionIds.CUSTOM).u32(payload.size()).append(payload);
            }
        }
    }

    /**
     * Appends one prepared standard section and clears its reusable payload sink.
     *
     * @param id the standard section id
     */
    private void finishSection(final int id) {
        this.output.u8(id).u32(this.section.size()).append(this.section);
        this.section.clear();
    }

    /**
     * Writes one decoded expression instruction by instruction.
     *
     * @param target the destination sink
     * @param expression the non-null checked expression
     */
    private void expression(@NotNull final ByteSink target, @NotNull final DecodedExpression expression) {
        for (final DecodedInstruction instruction : expression) {
            instruction(target, instruction);
        }
    }

    /**
     * Writes one canonical opcode and normalized immediate sequence.
     *
     * @param target the destination sink
     * @param instruction the decoded instruction
     */
    private void instruction(@NotNull final ByteSink target, @NotNull final DecodedInstruction instruction) {
        if (instruction.prefix() == 0) {
            target.u8(instruction.code());
            oneByteImmediate(target, instruction);
        } else {
            target.u8(instruction.prefix()).u32(instruction.code());
            prefixedImmediate(target, instruction);
        }
    }

    /**
     * Writes canonical immediates for one one-byte opcode.
     *
     * @param target the destination sink
     * @param instruction the decoded instruction
     */
    private void oneByteImmediate(@NotNull final ByteSink target, @NotNull final DecodedInstruction instruction) {
        final int code = instruction.code();
        if (instruction.memoryOp() != null) {
            memoryArgument(target, instruction);
            return;
        }
        switch (code) {
            case 0x02, 0x03, 0x04 -> blockType(target, instruction.blockType());
            case 0x1F -> {
                blockType(target, instruction.blockType());
                target.u32(instruction.immediateCount() / 3);
                for (int index = 0; index < instruction.immediateCount(); index += 3) {
                    final long kind = instruction.immediate(index);
                    target.u8((int) kind);
                    if (kind == 0 || kind == 1) {
                        target.u32(instruction.immediate(index + 1));
                    }
                    target.u32(instruction.immediate(index + 2));
                }
            }
            case 0x0C, 0x0D, 0x08, 0x10, 0x12, 0x14, 0x15,
                    0x20, 0x21, 0x22, 0x23, 0x24, 0x25, 0x26,
                    0x3F, 0x40, 0xD2, 0xD5, 0xD6 -> target.u32(instruction.immediate(0));
            case 0x0E -> {
                target.u32(instruction.immediateCount() - 1L);
                for (int index = 0; index < instruction.immediateCount(); index++) {
                    target.u32(instruction.immediate(index));
                }
            }
            case 0x11, 0x13 -> target.u32(instruction.immediate(0)).u32(instruction.immediate(1));
            case 0x1C -> {
                target.u32(instruction.types().size());
                for (final ValType type : instruction.types()) {
                    valueType(target, type);
                }
            }
            case 0x41 -> target.s32((int) instruction.immediate(0));
            case 0x42 -> target.s64(instruction.immediate(0));
            case 0x43 -> target.f32Bits((int) instruction.immediate(0));
            case 0x44 -> target.f64Bits(instruction.immediate(0));
            case 0xD0 -> heapType(target, ((RefType) instruction.types().getFirst()).heapType());
            default -> {
                // The instruction has no immediate.
            }
        }
    }

    /**
     * Writes canonical immediates for a prefixed instruction.
     *
     * @param target the destination sink
     * @param instruction the decoded instruction
     */
    private void prefixedImmediate(@NotNull final ByteSink target, @NotNull final DecodedInstruction instruction) {
        switch (instruction.prefix()) {
            case 0xFB -> gcImmediate(target, instruction);
            case 0xFC -> miscImmediate(target, instruction);
            case 0xFD -> simdImmediate(target, instruction);
            default -> throw new AssertionError("unexpected prefix " + instruction.prefix());
        }
    }

    /**
     * Writes one GC instruction's canonical immediate.
     *
     * @param target the destination sink
     * @param instruction the decoded instruction
     */
    private void gcImmediate(@NotNull final ByteSink target, @NotNull final DecodedInstruction instruction) {
        final int code = instruction.code();
        switch (code) {
            case 0, 1, 6, 7, 11, 12, 13, 14, 16 -> target.u32(instruction.immediate(0));
            case 2, 3, 4, 5, 8, 9, 10, 17, 18, 19 ->
                    target.u32(instruction.immediate(0)).u32(instruction.immediate(1));
            case 20, 21, 22, 23 ->
                    heapType(target, ((RefType) instruction.types().getFirst()).heapType());
            case 24, 25 -> {
                target.u8((int) instruction.immediate(0)).u32(instruction.immediate(1));
                heapType(target, ((RefType) instruction.types().get(0)).heapType());
                heapType(target, ((RefType) instruction.types().get(1)).heapType());
            }
            default -> {
                // The instruction has no immediate.
            }
        }
    }

    /**
     * Writes one misc-prefix instruction's canonical immediate.
     *
     * @param target the destination sink
     * @param instruction the decoded instruction
     */
    private static void miscImmediate(@NotNull final ByteSink target,
                                      @NotNull final DecodedInstruction instruction) {
        switch (instruction.code()) {
            case 8, 10, 12, 14 ->
                    target.u32(instruction.immediate(0)).u32(instruction.immediate(1));
            case 9, 11, 13, 15, 16, 17 -> target.u32(instruction.immediate(0));
            default -> {
                // Saturating conversions have no immediate.
            }
        }
    }

    /**
     * Writes one SIMD instruction's canonical immediate.
     *
     * @param target the destination sink
     * @param instruction the decoded instruction
     * @throws IllegalStateException if a checked SIMD instruction lacks its operation descriptor
     */
    private void simdImmediate(@NotNull final ByteSink target, @NotNull final DecodedInstruction instruction) {
        if (instruction.code() == 12) {
            target.f64Bits(instruction.immediate(0)).f64Bits(instruction.immediate(1));
            return;
        }
        final SimdOp operation = instruction.simdOp();
        if (operation == null) {
            throw new IllegalStateException("SIMD instruction lacks its operation descriptor");
        }
        switch (operation.immediate()) {
            case NONE -> {
                // No bytes follow.
            }
            case LANE -> target.u8((int) instruction.immediate(0));
            case MEMORY -> memoryArgument(target, instruction);
            case MEMORY_LANE -> {
                memoryArgument(target, instruction);
                target.u8((int) instruction.immediate(3));
            }
            case SHUFFLE -> {
                for (int index = 0; index < instruction.immediateCount(); index++) {
                    target.u8((int) instruction.immediate(index));
                }
            }
            default -> throw new AssertionError("unhandled SIMD immediate " + operation.immediate());
        }
    }

    /**
     * Writes normalized memory arguments, omitting bit six and memory index zero canonically.
     *
     * @param target the destination sink
     * @param instruction the decoded memory instruction
     */
    private static void memoryArgument(@NotNull final ByteSink target,
                                       @NotNull final DecodedInstruction instruction) {
        final long alignment = instruction.immediate(0);
        final long memoryIndex = instruction.immediate(1);
        target.u32(alignment | (memoryIndex == 0 ? 0 : 0x40));
        if (memoryIndex != 0) {
            target.u32(memoryIndex);
        }
        target.u64(instruction.immediate(2));
    }

    /**
     * Writes an empty, single-result or indexed block type.
     *
     * @param target the destination sink
     * @param type the non-null decoded block type
     */
    private void blockType(@NotNull final ByteSink target, @NotNull final BlockType type) {
        switch (type) {
            case BlockType.Empty.INSTANCE -> target.u8(0x40);
            case final BlockType.Single single -> valueType(target, single.type());
            case final BlockType.Typed typed -> target.s33(requireTypeIndex(typed.type()));
        }
    }

    /**
     * Writes one non-bottom value type in canonical form.
     *
     * @param target the destination sink
     * @param type the decoded value type
     * @throws IllegalStateException if the stack-only bottom marker occurs in a decoded module
     */
    private void valueType(@NotNull final ByteSink target, @NotNull final ValType type) {
        switch (type) {
            case final NumType number -> target.u8(number.byteCode());
            case VecType.V128 -> target.u8(0x7B);
            case final RefType reference -> referenceType(target, reference);
            case ValType.Bottom.INSTANCE -> throw new IllegalStateException("bottom cannot occur in a decoded module");
        }
    }

    /**
     * Writes a canonical reference type, using shorthand only for nullable abstract heaps.
     *
     * @param target the destination sink
     * @param type the decoded reference type
     */
    private void referenceType(@NotNull final ByteSink target, @NotNull final RefType type) {
        if (type.nullable() && type.heapType() instanceof AbsHeapType abstractType) {
            target.u8(abstractType.byteCode());
            return;
        }
        target.u8(type.nullable() ? 0x63 : 0x64);
        heapType(target, type.heapType());
    }

    /**
     * Writes an abstract shorthand or indexed signed-33 heap type.
     *
     * @param target the destination sink
     * @param type the decoded heap type
     */
    private void heapType(@NotNull final ByteSink target, @NotNull final HeapType type) {
        switch (type) {
            case final AbsHeapType abstractType -> target.u8(abstractType.byteCode());
            case final HeapType.Indexed indexed -> target.s33(requireTypeIndex(indexed.type()));
        }
    }

    /**
     * Writes one GC field type.
     *
     * @param target the destination sink
     * @param field the decoded field
     */
    private void field(@NotNull final ByteSink target, @NotNull final FieldType field) {
        switch (field.storage()) {
            case final StorageType.Value value -> valueType(target, value.type());
            case final StorageType.Packed packed -> target.u8(packed.type().byteCode());
        }
        target.u8(field.mutability().ordinal());
    }

    /**
     * Writes one table type.
     *
     * @param target the destination sink
     * @param type the non-null table type
     */
    private void tableType(@NotNull final ByteSink target, @NotNull final TableType type) {
        referenceType(target, type.element());
        limits(target, type.limits());
    }

    /**
     * Writes one memory type.
     *
     * @param target the destination sink
     * @param type the non-null memory type
     */
    private void memoryType(@NotNull final ByteSink target, @NotNull final MemoryType type) {
        limits(target, type.limits());
    }

    /**
     * Writes one global type.
     *
     * @param target the destination sink
     * @param type the non-null global type
     */
    private void globalType(@NotNull final ByteSink target, @NotNull final GlobalType type) {
        valueType(target, type.type());
        target.u8(type.mutability().ordinal());
    }

    /**
     * Writes a canonical WebAssembly 3.0 limits flag and raw unsigned values.
     *
     * @param target the destination sink
     * @param limits the decoded limits
     */
    private static void limits(@NotNull final ByteSink target, @NotNull final Limits limits) {
        int flags = limits.address() == AddressType.I64 ? 0x04 : 0;
        if (limits.max() != null) {
            flags |= 0x01;
        }
        target.u8(flags).u64(limits.min());
        if (limits.max() != null) {
            target.u64(limits.max());
        }
    }

    /**
     * Maps one decoder-owned type handle to its non-negative signed-33 index.
     *
     * @param handle the symbolic type handle
     * @return the raw unsigned index
     * @throws IllegalStateException if the model contains a foreign handle
     */
    private long requireTypeIndex(@NotNull final TypeHandle handle) {
        final long index = this.module.typeIndex(handle);
        if (index < 0) {
            throw new IllegalStateException("decoded module contains a foreign type handle: " + handle);
        }
        return index;
    }
}
