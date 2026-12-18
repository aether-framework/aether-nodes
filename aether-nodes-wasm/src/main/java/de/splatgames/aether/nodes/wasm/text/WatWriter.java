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

package de.splatgames.aether.nodes.wasm.text;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.emit.literal.WatLiterals;
import de.splatgames.aether.nodes.wasm.binary.CustomPlacement;
import de.splatgames.aether.nodes.wasm.code.SimdOp;
import de.splatgames.aether.nodes.wasm.debug.IndirectNameMap;
import de.splatgames.aether.nodes.wasm.debug.NameMap;
import de.splatgames.aether.nodes.wasm.debug.NameSection;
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
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.ValType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Streams one decoded module while owning identifier resolution, indentation and cancellation state.
 *
 * <p>Lookup maps are never iterated into output. Every emitted sequence follows the decoded model's stable order.
 * Declared-local runs are expanded only up to the public printer bound.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class WatWriter {

    /**
     * Work units between cooperative cancellation polls.
     */
    private static final int POLL_INTERVAL = 65_536;

    /**
     * Largest byte-string chunk passed to the literal renderer.
     */
    private static final int BYTE_CHUNK = 4_096;

    /**
     * Decoded immutable module.
     */
    @NotNull
    private final DecodedModule module;

    /**
     * Rendering switches.
     */
    @NotNull
    private final WatOptions options;

    /**
     * Caller-supplied character destination.
     */
    @NotNull
    private final Appendable out;

    /**
     * Cooperative cancellation token.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Interpreted name section used for identifiers, or {@code null}.
     */
    @Nullable
    private final NameSection names;

    /**
     * Function identifiers indexed across imports and definitions.
     */
    private final String @NotNull [] functionIds;

    /**
     * Type identifiers.
     */
    private final String @NotNull [] typeIds;

    /**
     * Table identifiers indexed across imports and definitions.
     */
    private final String @NotNull [] tableIds;

    /**
     * Memory identifiers indexed across imports and definitions.
     */
    private final String @NotNull [] memoryIds;

    /**
     * Global identifiers indexed across imports and definitions.
     */
    private final String @NotNull [] globalIds;

    /**
     * Tag identifiers indexed across imports and definitions.
     */
    private final String @NotNull [] tagIds;

    /**
     * Element-segment identifiers.
     */
    private final String @NotNull [] elementIds;

    /**
     * Data-segment identifiers.
     */
    private final String @NotNull [] dataIds;

    /**
     * Remaining charged work before the next poll.
     */
    private int countdown = POLL_INTERVAL;

    /**
     * Resolves bounded identifier tables for one print call.
     *
     * @param module decoded module
     * @param options rendering options
     * @param out destination
     * @param cancellation cancellation token
     * @throws NullPointerException if an argument is {@code null}
     */
    WatWriter(@NotNull final DecodedModule module,
            @NotNull final WatOptions options,
            @NotNull final Appendable out,
            @NotNull final Cancellation cancellation) {
        this.module = Objects.requireNonNull(module, "module");
        this.options = Objects.requireNonNull(options, "options");
        this.out = Objects.requireNonNull(out, "out");
        this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
        this.names = options.names() ? module.names() : null;
        this.functionIds = identifiers(
                this.names == null ? null : this.names.functionNames(),
                module.importCount(ExternKind.FUNC) + module.functions().size());
        this.typeIds = identifiers(this.names == null ? null : this.names.typeNames(), module.types().size());
        this.tableIds = identifiers(
                this.names == null ? null : this.names.tableNames(),
                module.importCount(ExternKind.TABLE) + module.tables().size());
        this.memoryIds = identifiers(
                this.names == null ? null : this.names.memoryNames(),
                module.importCount(ExternKind.MEMORY) + module.memories().size());
        this.globalIds = identifiers(
                this.names == null ? null : this.names.globalNames(),
                module.importCount(ExternKind.GLOBAL) + module.globals().size());
        this.tagIds = identifiers(
                this.names == null ? null : this.names.tagNames(),
                module.importCount(ExternKind.TAG) + module.tags().size());
        this.elementIds = identifiers(
                this.names == null ? null : this.names.elementNames(), module.elements().size());
        this.dataIds = identifiers(this.names == null ? null : this.names.dataNames(), module.data().size());
    }

    /**
     * Writes the complete module and final line feed.
     *
     * @throws IOException if the appendable rejects output
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    void write() throws IOException {
        this.out.append("(module");
        if (this.names != null && this.names.moduleName() != null && !this.names.moduleName().isEmpty()) {
            this.out.append(' ').append(WatLiterals.identifier(this.names.moduleName()));
        }
        this.out.append('\n');
        writeTypes();
        writeImports();
        writeFunctions();
        writeTables();
        writeMemories();
        writeTags();
        writeGlobals();
        writeExports();
        writeStart();
        writeElements();
        writeData();
        writeCustomSections();
        this.out.append(")\n");
    }

    /**
     * Writes recursion groups and type definitions.
     *
     * @throws IOException if output fails
     */
    private void writeTypes() throws IOException {
        for (final DecodedRecGroup group : this.module.recGroups()) {
            charge();
            if (group.types().isEmpty()) {
                line(1, "(rec)");
                continue;
            }
            if (group.types().size() == 1) {
                writeType(group.types().getFirst(), 1);
                continue;
            }
            line(1, "(rec");
            for (final DecodedType type : group.types()) {
                writeType(type, 2);
            }
            line(1, ")");
        }
    }

    /**
     * Writes one indexed type definition.
     *
     * @param type decoded type
     * @param level indentation level
     * @throws IOException if output fails
     */
    private void writeType(@NotNull final DecodedType type, final int level) throws IOException {
        charge();
        indent(level);
        this.out.append("(type ").append(definition(this.typeIds, type.index())).append(' ');
        WatTypes.appendDefined(this.out, type, this.module, this.typeIds, this::charge);
        this.out.append(")\n");
    }

    /**
     * Writes imports in binary order while assigning kind-local indices.
     *
     * @throws IOException if output fails
     */
    private void writeImports() throws IOException {
        final int[] indices = new int[ExternKind.values().length];
        for (final DecodedImport imported : this.module.imports()) {
            charge();
            final ExternKind kind = imported.kind();
            final int index = indices[kind.ordinal()]++;
            final String descriptor = switch (kind) {
                case FUNC -> "(func " + definition(this.functionIds, index)
                        + " (type " + typeRef(imported.typeIndex()) + "))";
                case TABLE -> "(table " + definition(this.tableIds, index) + ' '
                        + WatTypes.limits(Objects.requireNonNull(imported.table(), "table import").limits()) + ' '
                        + WatTypes.reference(imported.table().element(), this.module, this.typeIds) + ')';
                case MEMORY -> "(memory " + definition(this.memoryIds, index) + ' '
                        + WatTypes.limits(Objects.requireNonNull(imported.memory(), "memory import").limits()) + ')';
                case GLOBAL -> "(global " + definition(this.globalIds, index) + ' '
                        + WatTypes.global(Objects.requireNonNull(imported.global(), "global import"),
                        this.module, this.typeIds) + ')';
                case TAG -> "(tag " + definition(this.tagIds, index)
                        + " (type " + typeRef(imported.typeIndex()) + "))";
            };
            line(1, "(import " + WatLiterals.string(imported.module()) + ' '
                    + WatLiterals.string(imported.name()) + ' ' + descriptor + ')');
        }
    }

    /**
     * Writes every defined function, bounded locals and flat instructions.
     *
     * @throws IOException if output fails
     */
    private void writeFunctions() throws IOException {
        final int imported = this.module.importCount(ExternKind.FUNC);
        for (int position = 0; position < this.module.functions().size(); position++) {
            this.cancellation.checkCancelled();
            final DecodedFunction function = this.module.functions().get(position);
            final int functionIndex = imported + position;
            final FuncType type = functionType(function.typeIndex());
            final long totalLocals = (type == null ? 0L : type.params().size()) + function.localCount();
            final Map<Long, String> localIds = localIdentifiers(functionIndex, totalLocals);
            indent(1);
            this.out.append("(func ").append(definition(this.functionIds, functionIndex))
                    .append(" (type ").append(typeRef(function.typeIndex())).append(')');
            if (type != null) {
                for (int parameter = 0; parameter < type.params().size(); parameter++) {
                    charge();
                    this.out.append(" (param");
                    final String id = localIds.get((long) parameter);
                    if (id != null) {
                        this.out.append(' ').append(id);
                    }
                    this.out.append(' ').append(WatTypes.value(type.params().get(parameter), this.module, this.typeIds))
                            .append(')');
                }
                if (!type.results().isEmpty()) {
                    this.out.append(" (result");
                    for (final ValType result : type.results()) {
                        charge();
                        this.out.append(' ').append(WatTypes.value(result, this.module, this.typeIds));
                    }
                    this.out.append(')');
                }
            }
            this.out.append('\n');
            writeLocals(function, type == null ? 0 : type.params().size(), localIds);
            writeBody(function, localIds);
            line(1, ")");
        }
    }

    /**
     * Expands bounded declared-local runs without allocating per local.
     *
     * @param function decoded function
     * @param parameterCount parameter count when the type resolves
     * @param localIds unique local identifiers
     * @throws IOException if output fails
     */
    private void writeLocals(@NotNull final DecodedFunction function,
            final int parameterCount,
            @NotNull final Map<Long, String> localIds) throws IOException {
        final long permitted = Math.max(0L, (long) WatPrinter.MAX_PRINTED_LOCALS - parameterCount);
        long printed = 0;
        long localIndex = parameterCount;
        for (final DecodedFunction.LocalGroup group : function.localGroups()) {
            long inGroup = 0;
            StringBuilder unnamed = null;
            while (inGroup < group.count() && printed < permitted) {
                charge();
                final String id = localIds.get(localIndex);
                if (id == null) {
                    if (unnamed == null) {
                        unnamed = new StringBuilder("(local");
                    }
                    unnamed.append(' ').append(WatTypes.value(group.type(), this.module, this.typeIds));
                } else {
                    if (unnamed != null) {
                        line(2, unnamed.append(')').toString());
                        unnamed = null;
                    }
                    line(2, "(local " + id + ' '
                            + WatTypes.value(group.type(), this.module, this.typeIds) + ')');
                }
                localIndex++;
                inGroup++;
                printed++;
            }
            if (unnamed != null) {
                line(2, unnamed.append(')').toString());
            }
            if (printed >= permitted) {
                break;
            }
        }
        final long omitted = function.localCount() - printed;
        if (omitted > 0) {
            line(2, ";; " + Long.toUnsignedString(omitted) + " more locals not shown");
        }
    }

    /**
     * Writes every non-terminal body instruction with bounded nesting indentation.
     *
     * @param function decoded function
     * @param localIds unique local identifiers
     * @throws IOException if output fails
     */
    private void writeBody(@NotNull final DecodedFunction function,
            @NotNull final Map<Long, String> localIds) throws IOException {
        int depth = 0;
        int position = 0;
        final int count = function.body().instructionCount();
        for (final DecodedInstruction instruction : function.body()) {
            position++;
            if (position == count) {
                break;
            }
            charge();
            final String name = instruction.name();
            final int lineDepth;
            if (name.equals("end")) {
                depth = Math.max(0, depth - 1);
                lineDepth = depth;
            } else if (name.equals("else")) {
                lineDepth = Math.max(0, depth - 1);
            } else {
                lineDepth = depth;
            }
            final int level = 2 + Math.min(lineDepth, WatPrinter.MAX_INDENT_DEPTH);
            if (name.equals("br_table")) {
                indent(level);
                this.out.append(name);
                for (int index = 0; index < instruction.immediateCount(); index++) {
                    charge();
                    this.out.append(' ').append(Long.toUnsignedString(instruction.immediate(index)));
                }
                if (this.options.offsets()) {
                    this.out.append(" ;; @0x").append(Integer.toHexString(instruction.offset()));
                }
                this.out.append('\n');
            } else if (name.equals("try_table")) {
                writeTryTable(level, instruction);
            } else {
                String text = instructionText(instruction, localIds);
                if (this.options.offsets()) {
                    text += " ;; @0x" + Integer.toHexString(instruction.offset());
                }
                line(level, text);
            }
            if (name.equals("block") || name.equals("loop") || name.equals("if") || name.equals("try_table")) {
                depth++;
            }
        }
    }

    /**
     * Writes defined tables.
     *
     * @throws IOException if output fails
     */
    private void writeTables() throws IOException {
        final int imported = this.module.importCount(ExternKind.TABLE);
        for (int position = 0; position < this.module.tables().size(); position++) {
            charge();
            final DecodedTable table = this.module.tables().get(position);
            indent(1);
            this.out.append("(table ").append(definition(this.tableIds, imported + position)).append(' ')
                    .append(WatTypes.limits(table.type().limits())).append(' ')
                    .append(WatTypes.reference(table.type().element(), this.module, this.typeIds));
            if (table.init() != null) {
                this.out.append(' ');
                appendExpression(table.init(), Map.of());
            }
            this.out.append(")\n");
        }
    }

    /**
     * Writes defined memories.
     *
     * @throws IOException if output fails
     */
    private void writeMemories() throws IOException {
        final int imported = this.module.importCount(ExternKind.MEMORY);
        for (int position = 0; position < this.module.memories().size(); position++) {
            charge();
            final DecodedMemory memory = this.module.memories().get(position);
            line(1, "(memory " + definition(this.memoryIds, imported + position) + ' '
                    + WatTypes.limits(memory.type().limits()) + ')');
        }
    }

    /**
     * Writes defined exception tags.
     *
     * @throws IOException if output fails
     */
    private void writeTags() throws IOException {
        final int imported = this.module.importCount(ExternKind.TAG);
        for (int position = 0; position < this.module.tags().size(); position++) {
            charge();
            final DecodedTag tag = this.module.tags().get(position);
            line(1, "(tag " + definition(this.tagIds, imported + position)
                    + " (type " + typeRef(tag.typeIndex()) + "))");
        }
    }

    /**
     * Writes defined globals and their flat constant expressions.
     *
     * @throws IOException if output fails
     */
    private void writeGlobals() throws IOException {
        final int imported = this.module.importCount(ExternKind.GLOBAL);
        for (int position = 0; position < this.module.globals().size(); position++) {
            charge();
            final DecodedGlobal global = this.module.globals().get(position);
            indent(1);
            this.out.append("(global ").append(definition(this.globalIds, imported + position)).append(' ')
                    .append(WatTypes.global(global.type(), this.module, this.typeIds)).append(' ');
            appendExpression(global.init(), Map.of());
            this.out.append(")\n");
        }
    }

    /**
     * Writes exports in binary order.
     *
     * @throws IOException if output fails
     */
    private void writeExports() throws IOException {
        for (final DecodedExport export : this.module.exports()) {
            charge();
            line(1, "(export " + WatLiterals.string(export.name()) + " (" + export.kind() + ' '
                    + externalRef(export.kind(), export.index()) + "))");
        }
    }

    /**
     * Writes the optional start function.
     *
     * @throws IOException if output fails
     */
    private void writeStart() throws IOException {
        if (this.module.startFunction() >= 0) {
            line(1, "(start " + reference(this.functionIds, this.module.startFunction()) + ')');
        }
    }

    /**
     * Writes element segments in binary order.
     *
     * @throws IOException if output fails
     */
    private void writeElements() throws IOException {
        for (int index = 0; index < this.module.elements().size(); index++) {
            charge();
            final DecodedElement element = this.module.elements().get(index);
            indent(1);
            this.out.append("(elem ").append(definition(this.elementIds, index));
            if (element.mode() == SegmentMode.ACTIVE) {
                if (element.tableIndex() != 0) {
                    this.out.append(" (table ").append(reference(this.tableIds, element.tableIndex())).append(')');
                }
                this.out.append(" (offset ");
                appendExpression(element.offsetExpression(), Map.of());
                this.out.append(')');
            } else if (element.mode() == SegmentMode.DECLARATIVE) {
                this.out.append(" declare");
            }
            if (element.usesExpressions()) {
                this.out.append(' ').append(WatTypes.reference(element.type(), this.module, this.typeIds));
                for (int item = 0; item < element.itemCount(); item++) {
                    charge();
                    this.out.append(" (item ");
                    appendExpression(element.expression(item), Map.of());
                    this.out.append(')');
                }
            } else {
                this.out.append(" func");
                for (int item = 0; item < element.itemCount(); item++) {
                    charge();
                    this.out.append(' ').append(reference(this.functionIds, element.functionIndex(item)));
                }
            }
            this.out.append(")\n");
        }
    }

    /**
     * Writes data segments and bounded byte-string chunks.
     *
     * @throws IOException if output fails
     */
    private void writeData() throws IOException {
        for (int index = 0; index < this.module.data().size(); index++) {
            charge();
            final DecodedData data = this.module.data().get(index);
            indent(1);
            this.out.append("(data ").append(definition(this.dataIds, index));
            if (data.mode() == SegmentMode.ACTIVE) {
                if (data.memoryIndex() != 0) {
                    this.out.append(" (memory ").append(reference(this.memoryIds, data.memoryIndex())).append(')');
                }
                this.out.append(" (offset ");
                appendExpression(data.offsetExpression(), Map.of());
                this.out.append(')');
            }
            appendByteStrings(data.bytes());
            this.out.append(")\n");
        }
    }

    /**
     * Writes raw custom sections after all standard module fields.
     *
     * @throws IOException if output fails
     */
    private void writeCustomSections() throws IOException {
        boolean skippedName = false;
        for (final DecodedCustomSection custom : this.module.customSections()) {
            charge();
            if (this.names != null && !skippedName && custom.name().equals("name")) {
                skippedName = true;
                continue;
            }
            indent(1);
            this.out.append("(@custom ").append(WatLiterals.string(custom.name())).append(' ')
                    .append(placement(custom.placement()));
            appendByteStrings(custom.payload());
            this.out.append(")\n");
        }
    }

    /**
     * Streams one inline constant expression without its terminal {@code end}.
     *
     * @param expression decoded expression
     * @param localIds optional local identifiers
     * @throws IOException if output fails
     */
    private void appendExpression(@NotNull final DecodedExpression expression,
            @NotNull final Map<Long, String> localIds) throws IOException {
        int position = 0;
        final int count = expression.instructionCount();
        for (final DecodedInstruction instruction : expression) {
            position++;
            if (position == count) {
                break;
            }
            charge();
            if (position != 1) {
                this.out.append(' ');
            }
            if (instruction.name().equals("br_table")) {
                this.out.append("br_table");
                for (int index = 0; index < instruction.immediateCount(); index++) {
                    charge();
                    this.out.append(' ').append(Long.toUnsignedString(instruction.immediate(index)));
                }
            } else if (instruction.name().equals("try_table")) {
                appendTryTable(instruction);
            } else {
                this.out.append(instructionText(instruction, localIds));
            }
        }
    }

    /**
     * Renders one instruction and all text-order operands.
     *
     * @param instruction decoded instruction
     * @param localIds optional local identifiers
     * @return one instruction without indentation or offset comment
     */
    @NotNull
    private String instructionText(@NotNull final DecodedInstruction instruction,
            @NotNull final Map<Long, String> localIds) {
        final StringBuilder text = new StringBuilder(instruction.name());
        final String name = instruction.name();
        if (name.equals("block") || name.equals("loop") || name.equals("if")) {
            if (instruction.blockType() != null) {
                text.append(WatTypes.block(instruction.blockType(), this.module, this.typeIds));
            }
            return text.toString();
        }
        if (instruction.memoryOp() != null) {
            appendMemoryArgument(text, instruction, instruction.memoryOp().naturalAlign(), false);
            return text.toString();
        }
        if (instruction.simdOp() != null) {
            appendSimd(text, instruction, instruction.simdOp());
            return text.toString();
        }
        switch (name) {
            case "br", "br_if", "br_on_null", "br_on_non_null" -> appendUnsigned(text, instruction.immediate(0));
            case "br_table" -> {
                for (int index = 0; index < instruction.immediateCount(); index++) {
                    charge();
                    appendUnsigned(text, instruction.immediate(index));
                }
            }
            case "call", "return_call", "ref.func" ->
                    append(text, reference(this.functionIds, instruction.immediate(0)));
            case "call_indirect", "return_call_indirect" -> {
                if (instruction.immediate(1) != 0) {
                    append(text, reference(this.tableIds, instruction.immediate(1)));
                }
                append(text, "(type " + typeRef(instruction.immediate(0)) + ')');
            }
            case "call_ref", "return_call_ref" -> append(text, typeRef(instruction.immediate(0)));
            case "throw" -> append(text, reference(this.tagIds, instruction.immediate(0)));
            case "select" -> {
                if (instruction.code() == 0x1C) {
                    if (instruction.types().isEmpty()) {
                        append(text, "(result)");
                    } else {
                        for (final ValType type : instruction.types()) {
                            append(text, "(result " + WatTypes.value(type, this.module, this.typeIds) + ')');
                        }
                    }
                }
            }
            case "local.get", "local.set", "local.tee" ->
                    append(text, localIds.getOrDefault(instruction.immediate(0),
                            Long.toUnsignedString(instruction.immediate(0))));
            case "global.get", "global.set" ->
                    append(text, reference(this.globalIds, instruction.immediate(0)));
            case "table.get", "table.set", "table.size", "table.grow", "table.fill" ->
                    append(text, reference(this.tableIds, instruction.immediate(0)));
            case "table.copy" -> {
                append(text, reference(this.tableIds, instruction.immediate(0)));
                append(text, reference(this.tableIds, instruction.immediate(1)));
            }
            case "table.init" -> {
                append(text, reference(this.tableIds, instruction.immediate(1)));
                append(text, reference(this.elementIds, instruction.immediate(0)));
            }
            case "elem.drop" -> append(text, reference(this.elementIds, instruction.immediate(0)));
            case "data.drop" -> append(text, reference(this.dataIds, instruction.immediate(0)));
            case "memory.size", "memory.grow", "memory.fill" -> {
                if (instruction.immediate(0) != 0) {
                    append(text, reference(this.memoryIds, instruction.immediate(0)));
                }
            }
            case "memory.copy" -> {
                if (instruction.immediate(0) != 0 || instruction.immediate(1) != 0) {
                    append(text, reference(this.memoryIds, instruction.immediate(0)));
                    append(text, reference(this.memoryIds, instruction.immediate(1)));
                }
            }
            case "memory.init" -> {
                if (instruction.immediate(1) != 0) {
                    append(text, reference(this.memoryIds, instruction.immediate(1)));
                }
                append(text, reference(this.dataIds, instruction.immediate(0)));
            }
            case "i32.const" -> append(text, Integer.toString((int) instruction.immediate(0)));
            case "i64.const" -> append(text, Long.toString(instruction.immediate(0)));
            case "f32.const" -> append(text, WatLiterals.f32((int) instruction.immediate(0)));
            case "f64.const" -> append(text, WatLiterals.f64(instruction.immediate(0)));
            case "v128.const" -> appendV128(text, instruction);
            case "ref.null" -> append(text, WatTypes.heap(
                    ((RefType) instruction.types().getFirst()).heapType(), this.module, this.typeIds));
            case "ref.test", "ref.cast" -> append(text, WatTypes.reference(
                    (RefType) instruction.types().getFirst(), this.module, this.typeIds));
            case "br_on_cast", "br_on_cast_fail" -> {
                appendUnsigned(text, instruction.immediate(1));
                append(text, WatTypes.reference(
                        (RefType) instruction.types().get(0), this.module, this.typeIds));
                append(text, WatTypes.reference(
                        (RefType) instruction.types().get(1), this.module, this.typeIds));
            }
            case "struct.new", "struct.new_default", "array.new", "array.new_default",
                    "array.get", "array.get_s", "array.get_u", "array.set", "array.fill" ->
                    append(text, typeRef(instruction.immediate(0)));
            case "struct.get", "struct.get_s", "struct.get_u", "struct.set" -> {
                append(text, typeRef(instruction.immediate(0)));
                appendUnsigned(text, instruction.immediate(1));
            }
            case "array.new_fixed" -> {
                append(text, typeRef(instruction.immediate(0)));
                appendUnsigned(text, instruction.immediate(1));
            }
            case "array.new_data", "array.init_data" -> {
                append(text, typeRef(instruction.immediate(0)));
                append(text, reference(this.dataIds, instruction.immediate(1)));
            }
            case "array.new_elem", "array.init_elem" -> {
                append(text, typeRef(instruction.immediate(0)));
                append(text, reference(this.elementIds, instruction.immediate(1)));
            }
            case "array.copy" -> {
                append(text, typeRef(instruction.immediate(0)));
                append(text, typeRef(instruction.immediate(1)));
            }
            default -> {
                // Assigned instructions not listed here have no immediates.
            }
        }
        return text.toString();
    }

    /**
     * Writes one body-level try table without accumulating its unbounded catch clauses.
     *
     * @param level indentation level
     * @param instruction decoded try-table instruction
     * @throws IOException if output fails
     */
    private void writeTryTable(final int level, @NotNull final DecodedInstruction instruction) throws IOException {
        indent(level);
        appendTryTable(instruction);
        if (this.options.offsets()) {
            this.out.append(" ;; @0x").append(Integer.toHexString(instruction.offset()));
        }
        this.out.append('\n');
    }

    /**
     * Streams one try table and each catch clause from kind/tag/label triples.
     *
     * @param instruction decoded try-table instruction
     * @throws IOException if output fails
     */
    private void appendTryTable(@NotNull final DecodedInstruction instruction) throws IOException {
        this.out.append("try_table");
        if (instruction.blockType() != null) {
            this.out.append(WatTypes.block(instruction.blockType(), this.module, this.typeIds));
        }
        for (int index = 0; index < instruction.immediateCount(); index += 3) {
            charge();
            appendCatch(
                    instruction.immediate(index), instruction.immediate(index + 1), instruction.immediate(index + 2));
        }
    }

    /**
     * Streams one try-table catch clause.
     *
     * @param kind decoded catch kind
     * @param tag decoded tag index or ignored placeholder
     * @param label decoded label depth
     * @throws IOException if output fails
     */
    private void appendCatch(final long kind, final long tag, final long label) throws IOException {
        switch ((int) kind) {
            case 0 -> this.out.append(" (catch ").append(reference(this.tagIds, tag)).append(' ')
                    .append(Long.toUnsignedString(label)).append(')');
            case 1 -> this.out.append(" (catch_ref ").append(reference(this.tagIds, tag)).append(' ')
                    .append(Long.toUnsignedString(label)).append(')');
            case 2 -> this.out.append(" (catch_all ").append(Long.toUnsignedString(label)).append(')');
            case 3 -> this.out.append(" (catch_all_ref ").append(Long.toUnsignedString(label)).append(')');
            default -> this.out.append(" (catch_all ").append(Long.toUnsignedString(label)).append(')');
        }
    }

    /**
     * Appends a scalar or SIMD memory argument in text order.
     *
     * @param text instruction destination
     * @param instruction decoded instruction
     * @param naturalAlign natural alignment exponent
     * @param lane whether a trailing lane is present
     */
    private void appendMemoryArgument(@NotNull final StringBuilder text,
            @NotNull final DecodedInstruction instruction,
            final int naturalAlign,
            final boolean lane) {
        final long exponent = instruction.immediate(0);
        final long memory = instruction.immediate(1);
        final long offset = instruction.immediate(2);
        if (memory != 0) {
            append(text, reference(this.memoryIds, memory));
        }
        if (offset != 0) {
            append(text, "offset=" + Long.toUnsignedString(offset));
        }
        if (exponent != naturalAlign) {
            append(text, "align=" + Long.toUnsignedString(1L << (int) exponent));
        }
        if (lane) {
            appendUnsigned(text, instruction.immediate(3));
        }
    }

    /**
     * Appends SIMD immediates according to the operation descriptor.
     *
     * @param text instruction destination
     * @param instruction decoded instruction
     * @param operation SIMD descriptor
     */
    private void appendSimd(@NotNull final StringBuilder text,
            @NotNull final DecodedInstruction instruction,
            @NotNull final SimdOp operation) {
        if (instruction.name().equals("v128.const")) {
            appendV128(text, instruction);
            return;
        }
        switch (operation.immediate()) {
            case NONE -> {
            }
            case LANE -> appendUnsigned(text, instruction.immediate(0));
            case MEMORY -> appendMemoryArgument(text, instruction, operation.naturalAlign(), false);
            case MEMORY_LANE -> appendMemoryArgument(text, instruction, operation.naturalAlign(), true);
            case SHUFFLE -> {
                for (int index = 0; index < instruction.immediateCount(); index++) {
                    charge();
                    appendUnsigned(text, instruction.immediate(index));
                }
            }
            default -> throw new AssertionError("unhandled SIMD immediate " + operation.immediate());
        }
    }

    /**
     * Appends a vector constant as four fixed-width i32 lanes.
     *
     * @param text instruction destination
     * @param instruction decoded vector constant
     */
    private static void appendV128(@NotNull final StringBuilder text,
            @NotNull final DecodedInstruction instruction) {
        final long low = instruction.immediate(0);
        final long high = instruction.immediate(1);
        text.append(" i32x4 0x").append(hex8((int) low))
                .append(" 0x").append(hex8((int) (low >>> 32)))
                .append(" 0x").append(hex8((int) high))
                .append(" 0x").append(hex8((int) (high >>> 32)));
    }

    /**
     * Streams data or custom bytes as at most 4,096-byte literals.
     *
     * @param bytes exact payload bytes
     * @throws IOException if output fails
     */
    private void appendByteStrings(@NotNull final byte @NotNull [] bytes) throws IOException {
        if (bytes.length == 0) {
            this.out.append(" \"\"");
            return;
        }
        for (int offset = 0; offset < bytes.length; offset += BYTE_CHUNK) {
            final int end = Math.min(bytes.length, offset + BYTE_CHUNK);
            final byte[] chunk = Arrays.copyOfRange(bytes, offset, end);
            this.out.append(' ').append(WatLiterals.string(chunk));
            charge();
        }
    }

    /**
     * Resolves one decoded function type when the raw index is in range and function-shaped.
     *
     * @param index raw unsigned type index
     * @return function type or {@code null}
     */
    @Nullable
    private FuncType functionType(final long index) {
        if (index < 0 || index >= this.module.types().size()) {
            return null;
        }
        if (this.module.types().get((int) index).composite() instanceof final FuncType function) {
            return function;
        }
        return null;
    }

    /**
     * Resolves unique local identifiers for one function without sizing by its declared local count.
     *
     * @param functionIndex complete function index
     * @param localCount parameters plus declared locals
     * @return lookup-only identifier map
     */
    @NotNull
    private Map<Long, String> localIdentifiers(final int functionIndex, final long localCount) {
        if (this.names == null) {
            return Map.of();
        }
        final IndirectNameMap all = this.names.localNames();
        final NameMap local = all.find(functionIndex);
        if (local == null || local.isEmpty()) {
            return Map.of();
        }
        final Map<Long, String> result = new HashMap<>(Math.min(local.size(), 1_024));
        final Set<String> used = new HashSet<>(Math.min(local.size(), 1_024));
        for (int position = 0; position < local.size(); position++) {
            final long index = local.index(position);
            final String name = local.name(position);
            if (index < localCount && !name.isEmpty() && used.add(name)) {
                result.put(index, WatLiterals.identifier(name));
            }
        }
        return result;
    }

    /**
     * Builds identifiers for one finite module index space, keeping the first duplicate name.
     *
     * @param names sorted name map or {@code null}
     * @param size actual entity count
     * @return exact-size nullable identifier array
     */
    private static String @NotNull [] identifiers(@Nullable final NameMap names, final int size) {
        final String[] result = new String[size];
        if (names == null) {
            return result;
        }
        final Set<String> used = new HashSet<>(Math.min(names.size(), 1_024));
        for (int position = 0; position < names.size(); position++) {
            final long index = names.index(position);
            final String name = names.name(position);
            if (index < size && !name.isEmpty() && used.add(name)) {
                result[(int) index] = WatLiterals.identifier(name);
            }
        }
        return result;
    }

    /**
     * Renders a definition identifier followed by its mandatory index comment.
     *
     * @param identifiers optional identifiers by index
     * @param index existing definition index
     * @return definition prefix
     */
    @NotNull
    private static String definition(@NotNull final String @NotNull [] identifiers, final int index) {
        final String id = identifiers[index];
        return id == null ? "(;" + index + ";)" : id + " (;" + index + ";)";
    }

    /**
     * Resolves an external-space reference.
     *
     * @param kind external kind
     * @param index raw index
     * @return identifier or unsigned decimal index
     */
    @NotNull
    private String externalRef(@NotNull final ExternKind kind, final long index) {
        return switch (kind) {
            case FUNC -> reference(this.functionIds, index);
            case TABLE -> reference(this.tableIds, index);
            case MEMORY -> reference(this.memoryIds, index);
            case GLOBAL -> reference(this.globalIds, index);
            case TAG -> reference(this.tagIds, index);
        };
    }

    /**
     * Resolves an optional identifier or unsigned numeric index.
     *
     * @param identifiers optional identifiers by existing index
     * @param index raw unsigned index
     * @return identifier or unsigned decimal index
     */
    @NotNull
    private static String reference(@NotNull final String @NotNull [] identifiers, final long index) {
        if (index >= 0 && index < identifiers.length && identifiers[(int) index] != null) {
            return identifiers[(int) index];
        }
        return Long.toUnsignedString(index);
    }

    /**
     * Resolves an optional type identifier or raw index.
     *
     * @param index raw type index
     * @return identifier or unsigned decimal index
     */
    @NotNull
    private String typeRef(final long index) {
        return WatTypes.typeReference(index, this.typeIds);
    }

    /**
     * Maps a custom placement to accepted annotation syntax.
     *
     * @param placement decoded canonical placement
     * @return parenthesized text annotation
     */
    @NotNull
    private static String placement(@NotNull final CustomPlacement placement) {
        return switch (placement) {
            case FIRST -> "(before first)";
            case AFTER_TYPE -> "(after type)";
            case AFTER_IMPORT -> "(after import)";
            case AFTER_FUNCTION -> "(after func)";
            case AFTER_TABLE -> "(after table)";
            case AFTER_MEMORY -> "(after memory)";
            case AFTER_TAG -> "(after tag)";
            case AFTER_GLOBAL -> "(after global)";
            case AFTER_EXPORT -> "(after export)";
            case AFTER_START -> "(after start)";
            case AFTER_ELEMENT -> "(after elem)";
            case AFTER_DATA_COUNT -> "(before code)";
            case AFTER_CODE -> "(after code)";
            case LAST -> "(after data)";
        };
    }

    /**
     * Writes one indented line with a fixed line feed.
     *
     * @param level two-space indentation level
     * @param text line text without indentation or terminator
     * @throws IOException if output fails
     */
    private void line(final int level, @NotNull final String text) throws IOException {
        indent(level);
        this.out.append(text).append('\n');
    }

    /**
     * Writes fixed two-space indentation without allocating a field-sized text buffer.
     *
     * @param level two-space indentation level
     * @throws IOException if output fails
     */
    private void indent(final int level) throws IOException {
        this.out.append("  ".repeat(level));
    }

    /**
     * Appends one space and an operand.
     *
     * @param text instruction destination
     * @param operand operand text
     */
    private static void append(@NotNull final StringBuilder text, @NotNull final String operand) {
        text.append(' ').append(operand);
    }

    /**
     * Appends one unsigned decimal operand.
     *
     * @param text instruction destination
     * @param value raw unsigned value
     */
    private static void appendUnsigned(@NotNull final StringBuilder text, final long value) {
        append(text, Long.toUnsignedString(value));
    }

    /**
     * Produces exactly eight lower-case hexadecimal digits.
     *
     * @param value raw lane bits
     * @return fixed-width lower-case hexadecimal
     */
    @NotNull
    private static String hex8(final int value) {
        final String hex = Integer.toHexString(value);
        return "0".repeat(8 - hex.length()) + hex;
    }

    /**
     * Charges one unit and polls when the countdown reaches zero or below.
     *
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    private void charge() {
        this.countdown--;
        if (this.countdown <= 0) {
            this.cancellation.checkCancelled();
            this.countdown = POLL_INTERVAL;
        }
    }
}
