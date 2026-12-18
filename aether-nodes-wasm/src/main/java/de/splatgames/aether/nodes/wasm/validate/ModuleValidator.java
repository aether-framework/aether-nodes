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

package de.splatgames.aether.nodes.wasm.validate;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.wasm.WasmCodes;
import de.splatgames.aether.nodes.wasm.feature.WasmFeature;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.feature.WasmLimits;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedData;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedElement;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedExport;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedFunction;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedGlobal;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedImport;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedMemory;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedTable;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedTag;
import de.splatgames.aether.nodes.wasm.decode.module.ExternKind;
import de.splatgames.aether.nodes.wasm.decode.module.SegmentMode;
import de.splatgames.aether.nodes.wasm.decode.WasmProblem;
import de.splatgames.aether.nodes.wasm.type.AddressType;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.GlobalType;
import de.splatgames.aether.nodes.wasm.type.Limits;
import de.splatgames.aether.nodes.wasm.type.MemoryType;
import de.splatgames.aether.nodes.wasm.type.Mutability;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.TableType;
import de.splatgames.aether.nodes.wasm.type.ValType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Drives the deterministic validation phases of one decoded module.
 *
 * <p>Mirrors the module validity, feature-gate and limit rules of {@code ModuleState}; a rule changed in one is changed
 * in the other. Expression failures stop only the current expression, while the error cap and hard resource limits use
 * a separate stackless signal that is caught only by {@link #run()}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModuleValidator implements TypeContext.Reporter, CodeValidator.Reporter, LimitChecks.Reporter {

    /**
     * Work charged between cooperative cancellation polls.
     */
    private static final long CANCELLATION_INTERVAL = 65_536;

    /**
     * Largest valid minimum or maximum of a 32-bit memory in pages.
     */
    private static final long MAX_MEMORY32_PAGES = 65_536;

    /**
     * Largest valid minimum or maximum of a 64-bit memory in pages.
     */
    private static final long MAX_MEMORY64_PAGES = 1L << 48;

    /**
     * Largest valid minimum or maximum of a 32-bit table.
     */
    private static final long MAX_TABLE32_ENTRIES = 0xFFFF_FFFFL;

    /**
     * Immutable decoded module being validated.
     */
    @NotNull
    private final DecodedModule module;

    /**
     * Feature profile against which module-level rules are checked.
     */
    @NotNull
    private final WasmFeatures features;

    /**
     * JavaScript-interface and subtype-depth limits.
     */
    @NotNull
    private final WasmLimits limits;

    /**
     * Cooperative cancellation token supplied by the caller.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Problems in deterministic visiting order.
     */
    @NotNull
    private final List<WasmProblem> problems = new ArrayList<>();

    /**
     * Per-kind JavaScript-interface limit checks.
     */
    @NotNull
    private final LimitChecks limitChecks;

    /**
     * Number of recorded error-severity problems.
     */
    private int errorCount;

    /**
     * Work remaining before the next interval poll.
     */
    private long workRemaining = CANCELLATION_INTERVAL;

    /**
     * Flat module index spaces, initialized after type validation.
     */
    @Nullable
    private ModuleContext context;

    /**
     * Canonicalized module type definitions, initialized in the type phase.
     */
    @Nullable
    private TypeContext types;

    /**
     * Instruction validator initialized with both module contexts.
     */
    @Nullable
    private CodeValidator codeValidator;

    /**
     * Creates one confined validation driver.
     *
     * @param module decoded module
     * @param features selected validation features
     * @param limits selected implementation limits
     * @param limitsAsErrors whether JavaScript-interface limits are errors
     * @param cancellation cooperative cancellation token
     * @throws NullPointerException if an argument is {@code null}
     */
    ModuleValidator(@NotNull final DecodedModule module,
            @NotNull final WasmFeatures features,
            @NotNull final WasmLimits limits,
            final boolean limitsAsErrors,
            @NotNull final Cancellation cancellation) {
        this.module = Objects.requireNonNull(module, "module");
        this.features = Objects.requireNonNull(features, "features");
        this.limits = Objects.requireNonNull(limits, "limits");
        this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
        this.limitChecks = new LimitChecks(this, limitsAsErrors);
    }

    /**
     * Runs all validation phases and converts terminal control flow to an immutable result.
     *
     * @return problems recorded before completion, the error cap or a hard limit
     */
    @NotNull
    List<WasmProblem> run() {
        try {
            validateModule();
        } catch (final ValidationStop ignored) {
            // The problem that caused the stop is already the final list element.
        }
        return List.copyOf(this.problems);
    }

    /**
     * Runs the fixed module validation order.
     */
    private void validateModule() {
        this.limitChecks.check(
                LimitChecks.Kind.MODULE_SIZE,
                this.module.size(),
                this.limits.maxModuleBytes(),
                0);
        validateTypes();
        this.context = new ModuleContext(this.module);
        this.codeValidator = new CodeValidator(
                requireTypes(),
                requireContext(),
                this.features,
                this.limits,
                this.limitChecks,
                this);
        validateImports();
        validateFunctions();
        validateTables();
        validateMemories();
        validateTags();
        validateGlobals();
        validateExports();
        validateStart();
        validateElements();
        validateBodies();
        validateData();
    }

    /**
     * Validates and canonicalizes the type section before any index space uses it.
     */
    private void validateTypes() {
        final int sectionOffset = sectionOffset(1);
        this.limitChecks.check(
                LimitChecks.Kind.TYPES,
                this.module.types().size(),
                this.limits.maxTypes(),
                sectionOffset);
        this.limitChecks.check(
                LimitChecks.Kind.RECURSION_GROUPS,
                this.module.recGroups().size(),
                this.limits.maxRecGroups(),
                sectionOffset);
        this.types = new TypeContext(this.module, this.features, this.limits, this);
    }

    /**
     * Validates imports while assigning their combined index-space positions.
     */
    private void validateImports() {
        this.limitChecks.check(
                LimitChecks.Kind.IMPORTS,
                this.module.imports().size(),
                this.limits.maxImports(),
                sectionOffset(2));
        int function = 0;
        int table = 0;
        int memory = 0;
        int global = 0;
        int tag = 0;
        for (int position = 0; position < this.module.imports().size(); position++) {
            final DecodedImport imported = this.module.imports().get(position);
            tick(1);
            final String subject = "import " + position;
            switch (imported.kind()) {
                case FUNC -> {
                    if (functionType(subject, imported.typeIndex(), imported.offset()) == null) {
                        requireContext().invalidateFunction(function);
                    }
                    function++;
                }
                case TABLE -> {
                    final TableType type = Objects.requireNonNull(imported.table(), "decoded table import");
                    tableType("table " + table, table, type, imported.offset());
                    table++;
                }
                case MEMORY -> {
                    final MemoryType type = Objects.requireNonNull(imported.memory(), "decoded memory import");
                    memoryType("memory " + memory, memory, type, imported.offset());
                    memory++;
                }
                case GLOBAL -> {
                    final GlobalType type = Objects.requireNonNull(imported.global(), "decoded global import");
                    valueType(subject, type.type(), imported.offset());
                    if (type.mutability() == Mutability.VAR
                            && !this.features.has(WasmFeature.MUTABLE_GLOBALS)) {
                        feature(imported.offset(), "mutable global import", WasmFeature.MUTABLE_GLOBALS);
                    }
                    global++;
                }
                case TAG -> {
                    final FuncType type = functionType(subject, imported.typeIndex(), imported.offset());
                    if (type == null) {
                        requireContext().invalidateTag(tag);
                    } else if (!type.results().isEmpty()) {
                        invalid(
                                imported.offset(),
                                subject + ": tag type " + imported.typeIndex()
                                        + " has results; tag types must have none");
                        requireContext().invalidateTag(tag);
                    }
                    tag++;
                }
            }
        }
    }

    /**
     * Validates defined function declarations and their type indices.
     */
    private void validateFunctions() {
        this.limitChecks.check(
                LimitChecks.Kind.FUNCTIONS,
                this.module.functions().size(),
                this.limits.maxFunctions(),
                sectionOffset(3));
        final int imported = this.module.importCount(ExternKind.FUNC);
        for (int position = 0; position < this.module.functions().size(); position++) {
            final DecodedFunction function = this.module.functions().get(position);
            final int index = imported + position;
            tick(1);
            if (functionType("function " + index, function.typeIndex(), function.declarationOffset()) == null) {
                requireContext().invalidateFunction(index);
            }
        }
    }

    /**
     * Validates defined tables and their optional initializer expressions.
     */
    private void validateTables() {
        final int imported = this.module.importCount(ExternKind.TABLE);
        for (int position = 0; position < this.module.tables().size(); position++) {
            final DecodedTable table = this.module.tables().get(position);
            final int index = imported + position;
            tick(1);
            tableType("table " + index, index, table.type(), table.offset());
            final ValType element = table.type().element();
            if (table.init() == null && !table.type().element().nullable()) {
                invalid(
                        table.offset(),
                        "table " + index + " has the non-nullable element type " + element
                                + " and needs an initializer");
            } else if (table.init() != null) {
                requireCodeValidator().constant(
                        "table " + index + " initializer",
                        table.init(),
                        element,
                        requireContext().importedGlobals());
            }
        }
    }

    /**
     * Validates defined memories.
     */
    private void validateMemories() {
        final int imported = this.module.importCount(ExternKind.MEMORY);
        for (int position = 0; position < this.module.memories().size(); position++) {
            final DecodedMemory memory = this.module.memories().get(position);
            final int index = imported + position;
            tick(1);
            memoryType("memory " + index, index, memory.type(), memory.offset());
        }
    }

    /**
     * Validates defined exception tags.
     */
    private void validateTags() {
        this.limitChecks.check(
                LimitChecks.Kind.TAGS,
                this.module.tags().size(),
                this.limits.maxTags(),
                sectionOffset(13));
        final int imported = this.module.importCount(ExternKind.TAG);
        for (int position = 0; position < this.module.tags().size(); position++) {
            final DecodedTag tag = this.module.tags().get(position);
            final int index = imported + position;
            tick(1);
            final FuncType type = functionType("tag " + index, tag.typeIndex(), tag.offset());
            if (type == null) {
                requireContext().invalidateTag(index);
            } else if (!type.results().isEmpty()) {
                invalid(
                        tag.offset(),
                        "tag " + index + ": type " + tag.typeIndex()
                                + " has results; tag types must have none");
                requireContext().invalidateTag(index);
            }
        }
    }

    /**
     * Validates defined globals and initializer visibility in declaration order.
     */
    private void validateGlobals() {
        this.limitChecks.check(
                LimitChecks.Kind.GLOBALS,
                this.module.globals().size(),
                this.limits.maxGlobals(),
                sectionOffset(6));
        final int imported = requireContext().importedGlobals();
        for (int position = 0; position < this.module.globals().size(); position++) {
            final DecodedGlobal global = this.module.globals().get(position);
            final int index = imported + position;
            tick(1);
            valueType("global " + index, global.type().type(), global.offset());
            requireCodeValidator().constant(
                    "global " + index + " initializer",
                    global.init(),
                    global.type().type(),
                    imported + position);
        }
    }

    /**
     * Validates export indices, mutable-global gating and unique names.
     */
    private void validateExports() {
        this.limitChecks.check(
                LimitChecks.Kind.EXPORTS,
                this.module.exports().size(),
                this.limits.maxExports(),
                sectionOffset(7));
        final Map<String, Integer> names = new HashMap<>();
        for (int position = 0; position < this.module.exports().size(); position++) {
            final DecodedExport exported = this.module.exports().get(position);
            tick(1);
            final boolean valid = exportIndex(position, exported);
            if (valid && exported.kind() == ExternKind.FUNC) {
                requireContext().declareFunction(exported.index());
            }
            if (valid && exported.kind() == ExternKind.GLOBAL) {
                final GlobalType type = requireContext().global(exported.index());
                if (type != null && type.mutability() == Mutability.VAR
                        && !this.features.has(WasmFeature.MUTABLE_GLOBALS)) {
                    feature(exported.offset(), "mutable global export", WasmFeature.MUTABLE_GLOBALS);
                }
            }
            final Integer first = names.putIfAbsent(exported.name(), position);
            if (first != null) {
                invalid(exported.offset(), "export " + position + " repeats the name of export " + first);
            }
        }
    }

    /**
     * Validates the optional start function without adding it to the declared-reference set.
     */
    private void validateStart() {
        final long start = this.module.startFunction();
        if (start < 0) {
            return;
        }
        tick(1);
        final int offset = sectionOffset(8);
        if (start >= requireContext().functionCount()) {
            invalid(offset, "start function " + unsigned(start) + " is unknown");
            return;
        }
        final long typeIndex = requireContext().functionType(start);
        final FuncType type = requireTypes().functionType(typeIndex);
        if (type == null || !type.params().isEmpty() || !type.results().isEmpty()) {
            invalid(offset, "start function " + start + " must have type [] -> []");
        }
    }

    /**
     * Validates element modes, offsets and every initializer item.
     */
    private void validateElements() {
        for (int position = 0; position < this.module.elements().size(); position++) {
            final DecodedElement element = this.module.elements().get(position);
            tick(1);
            final String subject = "element segment " + position;
            valueType(subject, element.type(), element.offset());
            this.limitChecks.check(
                    LimitChecks.Kind.TABLE_INITIALIZATION_ENTRIES,
                    element.itemCount(),
                    this.limits.maxTableInitEntries(),
                    element.offset());
            if (element.mode() == SegmentMode.ACTIVE) {
                validateActiveElement(position, element);
            }
            for (int item = 0; item < element.itemCount(); item++) {
                tick(1);
                if (element.usesExpressions()) {
                    requireCodeValidator().elementItemConstant(
                            position,
                            item,
                            element.expression(item),
                            element.type(),
                            requireContext().globalCount());
                } else {
                    final String itemSubject = subject + " item " + item;
                    final long function = element.functionIndex(item);
                    if (function >= requireContext().functionCount()) {
                        invalid(
                                element.offset(),
                                itemSubject + ": unknown function " + unsigned(function));
                    } else {
                        requireContext().declareFunction(function);
                    }
                }
            }
        }
    }

    /**
     * Validates one active element segment against its destination table.
     *
     * @param position element-section position
     * @param element decoded active element segment
     */
    private void validateActiveElement(final int position, @NotNull final DecodedElement element) {
        final long tableIndex = element.tableIndex();
        final TableType table = requireContext().table(tableIndex);
        if (table == null) {
            invalid(
                    element.offset(),
                    "element segment " + position + ": unknown table " + unsigned(tableIndex));
            return;
        }
        if (!requireTypes().matches(element.type(), table.element())) {
            invalid(
                    element.offset(),
                    "element segment " + position + ": type " + element.type()
                            + " does not match the element type " + table.element() + " of table " + tableIndex);
        }
        requireCodeValidator().constant(
                "element segment " + position + " offset",
                Objects.requireNonNull(element.offsetExpression(), "active element offset"),
                address(table.limits()),
                requireContext().globalCount());
    }

    /**
     * Validates every defined function body in function-index order.
     */
    private void validateBodies() {
        final int imported = this.module.importCount(ExternKind.FUNC);
        for (int position = 0; position < this.module.functions().size(); position++) {
            final DecodedFunction function = this.module.functions().get(position);
            final int index = imported + position;
            this.cancellation.checkCancelled();
            final long typeIndex = requireContext().functionType(index);
            final FuncType type = requireTypes().functionType(typeIndex);
            if (type == null) {
                continue;
            }
            this.limitChecks.check(
                    LimitChecks.Kind.FUNCTION_BODY_SIZE,
                    function.bodyEnd() - function.bodyOffset(),
                    this.limits.maxFunctionBodyBytes(),
                    function.entryOffset());
            this.limitChecks.check(
                    LimitChecks.Kind.FUNCTION_LOCALS,
                    function.localCount() + type.params().size(),
                    this.limits.maxLocals(),
                    function.entryOffset());
            requireCodeValidator().body(index, function, type);
        }
    }

    /**
     * Validates active data offsets after all code bodies.
     */
    private void validateData() {
        this.limitChecks.check(
                LimitChecks.Kind.DATA_SEGMENTS,
                this.module.data().size(),
                this.limits.maxDataSegments(),
                sectionOffset(11));
        for (int position = 0; position < this.module.data().size(); position++) {
            final DecodedData data = this.module.data().get(position);
            tick(1);
            if (data.mode() != SegmentMode.ACTIVE) {
                continue;
            }
            final MemoryType memory = requireContext().memory(data.memoryIndex());
            if (memory == null) {
                invalid(
                        data.offset(),
                        "data segment " + position + ": unknown memory " + unsigned(data.memoryIndex()));
                continue;
            }
            requireCodeValidator().constant(
                    "data segment " + position + " offset",
                    Objects.requireNonNull(data.offsetExpression(), "active data offset"),
                    address(memory.limits()),
                    requireContext().globalCount());
        }
    }

    /**
     * Validates one table type and its feature and implementation limits.
     *
     * @param subject stable table subject
     * @param index combined table index
     * @param table table type
     * @param offset module-absolute entry offset
     */
    private void tableType(@NotNull final String subject,
            final int index,
            @NotNull final TableType table,
            final int offset) {
        valueType(subject, table.element(), offset);
        limitsOrder(subject, table.limits(), offset);
        if (table.limits().address() == AddressType.I32) {
            checkTableBound(subject, table.limits().min(), offset);
            if (table.limits().max() != null) {
                checkTableBound(subject, table.limits().max(), offset);
            }
        }
        if (index >= 1 && !this.features.has(WasmFeature.REFERENCE_TYPES)) {
            feature(offset, "multiple tables", WasmFeature.REFERENCE_TYPES);
        }
        if (index == this.limits.maxTables()) {
            this.limitChecks.check(
                    LimitChecks.Kind.TABLES,
                    requireContext().tableCount(),
                    this.limits.maxTables(),
                    offset);
        }
        this.limitChecks.check(
                LimitChecks.Kind.TABLE_SIZE,
                table.limits().min(),
                this.limits.maxTableSize(),
                offset);
    }

    /**
     * Validates one memory type and its feature and implementation limits.
     *
     * @param subject stable memory subject
     * @param index combined memory index
     * @param memory memory type
     * @param offset module-absolute entry offset
     */
    private void memoryType(@NotNull final String subject,
            final int index,
            @NotNull final MemoryType memory,
            final int offset) {
        limitsOrder(subject, memory.limits(), offset);
        checkMemoryBound(subject, memory.limits().min(), memory.limits().address(), offset);
        if (memory.limits().max() != null) {
            checkMemoryBound(subject, memory.limits().max(), memory.limits().address(), offset);
        }
        if (index >= 1 && !this.features.has(WasmFeature.MULTI_MEMORY)) {
            feature(offset, "multiple memories", WasmFeature.MULTI_MEMORY);
        }
        if (index == this.limits.maxMemories()) {
            this.limitChecks.check(
                    LimitChecks.Kind.MEMORIES,
                    requireContext().memoryCount(),
                    this.limits.maxMemories(),
                    offset);
        }
        final LimitChecks.Kind kind = memory.limits().address() == AddressType.I64
                ? LimitChecks.Kind.MEMORY_PAGES_64
                : LimitChecks.Kind.MEMORY_PAGES_32;
        final long maximum = memory.limits().address() == AddressType.I64
                ? this.limits.maxMemoryPages64()
                : this.limits.maxMemoryPages32();
        this.limitChecks.check(kind, memory.limits().min(), maximum, offset);
        if (memory.limits().max() != null) {
            this.limitChecks.check(kind, memory.limits().max(), maximum, offset);
        }
    }

    /**
     * Checks unsigned minimum-before-maximum ordering.
     *
     * @param subject stable declaration subject
     * @param limits decoded address limits
     * @param offset module-absolute declaration offset
     */
    private void limitsOrder(@NotNull final String subject,
            @NotNull final Limits limits,
            final int offset) {
        if (limits.max() != null && Long.compareUnsigned(limits.min(), limits.max()) > 0) {
            invalid(
                    offset,
                    subject + ": minimum " + Long.toUnsignedString(limits.min())
                            + " exceeds maximum " + Long.toUnsignedString(limits.max()));
        }
    }

    /**
     * Checks the WebAssembly 32-bit table bound.
     *
     * @param subject stable table subject
     * @param value minimum or maximum entry count
     * @param offset module-absolute declaration offset
     */
    private void checkTableBound(@NotNull final String subject, final long value, final int offset) {
        if (Long.compareUnsigned(value, MAX_TABLE32_ENTRIES) > 0) {
            invalid(
                    offset,
                    subject + ": " + Long.toUnsignedString(value)
                            + " entries exceed the 32-bit table bound " + MAX_TABLE32_ENTRIES);
        }
    }

    /**
     * Checks the address-width-specific WebAssembly memory page bound.
     *
     * @param subject stable memory subject
     * @param value minimum or maximum page count
     * @param address memory address width
     * @param offset module-absolute declaration offset
     */
    private void checkMemoryBound(@NotNull final String subject,
            final long value,
            @NotNull final AddressType address,
            final int offset) {
        final long maximum = address == AddressType.I64 ? MAX_MEMORY64_PAGES : MAX_MEMORY32_PAGES;
        if (Long.compareUnsigned(value, maximum) > 0) {
            final String width = address == AddressType.I64 ? "64-bit" : "32-bit";
            invalid(
                    offset,
                    subject + ": " + Long.toUnsignedString(value)
                            + " pages exceed the " + width + " memory bound " + maximum);
        }
    }

    /**
     * Validates one function type use and reports its exact module-level failure.
     *
     * @param subject stable declaration subject
     * @param index raw type index
     * @param offset module-absolute declaration offset
     * @return the function type, or {@code null} after a problem
     */
    @Nullable
    private FuncType functionType(@NotNull final String subject, final long index, final int offset) {
        if (index < 0 || index >= requireTypes().size()) {
            invalid(offset, subject + ": unknown type " + unsigned(index));
            return null;
        }
        final FuncType type = requireTypes().functionType(index);
        if (type == null) {
            invalid(offset, subject + ": type " + index + " is not a function type");
        }
        return type;
    }

    /**
     * Reports the first undefined indexed reference in one value type.
     *
     * @param subject stable declaration subject
     * @param type decoded value type
     * @param offset module-absolute declaration offset
     * @return whether every indexed reference is defined
     */
    private boolean valueType(@NotNull final String subject,
            @NotNull final ValType type,
            final int offset) {
        final long unknown = requireTypes().checkValType(type, requireTypes().size());
        if (unknown >= 0) {
            invalid(offset, subject + ": unknown type " + unsigned(unknown));
            return false;
        }
        return true;
    }

    /**
     * Checks one export index against the selected external index space.
     *
     * @param position export-section position
     * @param exported decoded export
     * @return whether the referenced external index exists
     */
    private boolean exportIndex(final int position, @NotNull final DecodedExport exported) {
        final long index = exported.index();
        final int count = switch (exported.kind()) {
            case FUNC -> requireContext().functionCount();
            case TABLE -> requireContext().tableCount();
            case MEMORY -> requireContext().memoryCount();
            case GLOBAL -> requireContext().globalCount();
            case TAG -> requireContext().tagCount();
        };
        if (index >= 0 && index < count) {
            return true;
        }
        final String kind = switch (exported.kind()) {
            case FUNC -> "function";
            case TABLE -> "table";
            case MEMORY -> "memory";
            case GLOBAL -> "global";
            case TAG -> "tag";
        };
        invalid(exported.offset(), "export " + position + ": unknown " + kind + " " + unsigned(index));
        return false;
    }

    /**
     * Returns the address operand type of one table or memory.
     *
     * @param limits decoded table or memory limits
     * @return {@code i32} or {@code i64}
     */
    @NotNull
    private static ValType address(@NotNull final Limits limits) {
        return limits.address() == AddressType.I64 ? NumType.I64 : NumType.I32;
    }

    /**
     * Returns a present section offset, or zero for a logically empty absent section.
     *
     * @param id standard section id
     * @return module-absolute section offset or zero
     */
    private int sectionOffset(final int id) {
        return Math.max(0, this.module.sectionOffset(id));
    }

    /**
     * Returns the initialized type context.
     *
     * @return initialized type context
     */
    @NotNull
    private TypeContext requireTypes() {
        return Objects.requireNonNull(this.types, "type context");
    }

    /**
     * Returns the initialized flat module context.
     *
     * @return initialized module context
     */
    @NotNull
    private ModuleContext requireContext() {
        return Objects.requireNonNull(this.context, "module context");
    }

    /**
     * Returns the initialized instruction validator.
     *
     * @return initialized instruction validator
     */
    @NotNull
    private CodeValidator requireCodeValidator() {
        return Objects.requireNonNull(this.codeValidator, "code validator");
    }

    /**
     * Records a type or module-level invalidity.
     *
     * @param offset module-absolute byte offset
     * @param detail bounded detail
     */
    @Override
    public void invalid(final int offset, @NotNull final String detail) {
        add(WasmCodes.INVALID_MODULE, offset, List.of(Arg.text("detail", detail)));
    }

    /**
     * Records a validation-level feature requirement.
     *
     * @param offset module-absolute byte offset
     * @param construct stable construct description
     * @param feature required feature
     */
    @Override
    public void feature(final int offset,
            @NotNull final String construct,
            @NotNull final WasmFeature feature) {
        add(WasmCodes.FEATURE_REQUIRED, offset, List.of(
                Arg.text("construct", construct),
                Arg.code("feature", feature.name())));
    }

    /**
     * Records a hard validation resource limit and stops the call.
     *
     * @param offset module-absolute byte offset
     * @param limit stable limit label
     * @param actual measured value
     * @param maximum configured maximum
     */
    @Override
    public void limit(final int offset,
            @NotNull final String limit,
            final long actual,
            final long maximum) {
        add(WasmCodes.VALIDATION_LIMIT_EXCEEDED, offset, List.of(
                Arg.text("limit", limit),
                Arg.number("actual", actual),
                Arg.number("maximum", maximum)));
        throw ValidationStop.INSTANCE;
    }

    /**
     * Checks one type-section JavaScript-interface limit.
     *
     * @param kind independently suppressed limit kind
     * @param actual measured value
     * @param maximum configured maximum
     * @param offset module-absolute first offending offset
     */
    @Override
    public void webLimit(@NotNull final LimitChecks.Kind kind,
            final long actual,
            final long maximum,
            final int offset) {
        this.limitChecks.check(kind, actual, maximum, offset);
    }

    /**
     * Charges work and polls at every crossed interval without using modulo arithmetic.
     *
     * @param amount non-negative work units
     */
    @Override
    public void tick(final long amount) {
        if (amount <= 0) {
            return;
        }
        long remaining = amount;
        while (remaining >= this.workRemaining) {
            remaining -= this.workRemaining;
            this.cancellation.checkCancelled();
            this.workRemaining = CANCELLATION_INTERVAL;
        }
        this.workRemaining -= remaining;
    }

    /**
     * Records one function-body error.
     *
     * @param function combined function index
     * @param offset module-absolute instruction offset
     * @param detail bounded failure detail
     */
    @Override
    public void invalidCode(final long function, final int offset, @NotNull final String detail) {
        add(WasmCodes.INVALID_CODE, offset, List.of(
                Arg.number("function", function),
                Arg.text("detail", detail)));
    }

    /**
     * Records one constant-expression error.
     *
     * @param offset module-absolute instruction offset
     * @param detail subject-prefixed bounded failure detail
     */
    @Override
    public void invalidModule(final int offset, @NotNull final String detail) {
        invalid(offset, detail);
    }

    /**
     * Records one implementation-limit warning or promoted error.
     *
     * @param code AN0760 or AN0761
     * @param offset module-absolute first offending offset
     * @param arguments complete diagnostic arguments
     */
    @Override
    public void report(@NotNull final WasmCodes code,
            final int offset,
            @NotNull final List<Arg> arguments) {
        add(code, offset, arguments);
    }

    /**
     * Adds one problem and stops immediately after the configured error cap.
     *
     * @param code diagnostic code
     * @param offset module-absolute problem offset
     * @param arguments complete diagnostic arguments
     */
    private void add(@NotNull final WasmCodes code,
            final int offset,
            @NotNull final List<Arg> arguments) {
        final WasmProblem problem = new WasmProblem(code, offset, arguments);
        this.problems.add(problem);
        if (problem.severity().isError()) {
            this.errorCount++;
            if (this.errorCount >= WasmValidator.MAX_ERRORS) {
                throw ValidationStop.INSTANCE;
            }
        }
    }

    /**
     * Renders raw unsigned indices deterministically.
     *
     * @param value raw index bits
     * @return unsigned decimal text
     */
    @NotNull
    private static String unsigned(final long value) {
        return value < 0 ? Long.toUnsignedString(value) : Long.toString(value);
    }
}
