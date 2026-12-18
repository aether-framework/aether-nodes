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

package de.splatgames.aether.nodes.wasm.internal.module;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.wasm.DeferredFunction;
import de.splatgames.aether.nodes.wasm.WasmBuildException;
import de.splatgames.aether.nodes.wasm.binary.BuildId;
import de.splatgames.aether.nodes.wasm.binary.CustomPlacement;
import de.splatgames.aether.nodes.wasm.binary.DebugOptions;
import de.splatgames.aether.nodes.wasm.binary.WasmBinary;
import de.splatgames.aether.nodes.wasm.code.CodeBuilder;
import de.splatgames.aether.nodes.wasm.code.ConstExprBuilder;
import de.splatgames.aether.nodes.wasm.feature.WasmFeature;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.feature.WasmLimits;
import de.splatgames.aether.nodes.wasm.handle.DataHandle;
import de.splatgames.aether.nodes.wasm.handle.ElemHandle;
import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import de.splatgames.aether.nodes.wasm.handle.GlobalHandle;
import de.splatgames.aether.nodes.wasm.handle.MemoryHandle;
import de.splatgames.aether.nodes.wasm.handle.TableHandle;
import de.splatgames.aether.nodes.wasm.handle.TagHandle;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.handle.WasmHandle;
import de.splatgames.aether.nodes.wasm.internal.ByteSink;
import de.splatgames.aether.nodes.wasm.internal.DebugNames;
import de.splatgames.aether.nodes.wasm.internal.NameEncoder;
import de.splatgames.aether.nodes.wasm.internal.NameSectionWriter;
import de.splatgames.aether.nodes.wasm.internal.body.BodyContext;
import de.splatgames.aether.nodes.wasm.internal.body.BodyEncoder;
import de.splatgames.aether.nodes.wasm.internal.body.ConstContext;
import de.splatgames.aether.nodes.wasm.internal.body.ConstExpr;
import de.splatgames.aether.nodes.wasm.internal.body.ConstExprEncoder;
import de.splatgames.aether.nodes.wasm.internal.body.ConstOp;
import de.splatgames.aether.nodes.wasm.internal.body.EncodedBody;
import de.splatgames.aether.nodes.wasm.internal.section.BranchHintSection;
import de.splatgames.aether.nodes.wasm.internal.section.DebugSections;
import de.splatgames.aether.nodes.wasm.internal.section.EncodedSection;
import de.splatgames.aether.nodes.wasm.internal.section.ModuleWriter;
import de.splatgames.aether.nodes.wasm.internal.section.SectionEncoder;
import de.splatgames.aether.nodes.wasm.type.AbsHeapType;
import de.splatgames.aether.nodes.wasm.type.AddressType;
import de.splatgames.aether.nodes.wasm.type.ArrayType;
import de.splatgames.aether.nodes.wasm.type.CompositeType;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.GlobalType;
import de.splatgames.aether.nodes.wasm.type.HeapType;
import de.splatgames.aether.nodes.wasm.type.Limits;
import de.splatgames.aether.nodes.wasm.type.MemoryType;
import de.splatgames.aether.nodes.wasm.type.Mutability;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.RecGroupBuilder;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.StructType;
import de.splatgames.aether.nodes.wasm.type.TableType;
import de.splatgames.aether.nodes.wasm.type.ValType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Owns all mutable declarations, lifecycle, concurrency and final assembly for one module builder.
 *
 * <p>Its module validity and feature rules mirror {@code ModuleValidator}; a rule changed in one is changed in the
 * other.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ModuleState implements ConstContext, BodyContext {

    /**
     * Distinct builder identity source, beginning at one.
     */
    private static final AtomicLong NEXT_BUILDER_ID = new AtomicLong(1);

    /**
     * Largest valid 32-bit memory page count.
     */
    private static final long MAX_MEMORY32_PAGES = 65_536L;

    /**
     * Largest valid 64-bit memory page count.
     */
    private static final long MAX_MEMORY64_PAGES = 1L << 48;

    /**
     * Largest valid 32-bit table entry count.
     */
    private static final long MAX_TABLE32_ENTRIES = 0xFFFF_FFFFL;

    /**
     * Builder identity carried by every symbolic handle.
     */
    private final long builderId;

    /**
     * Enabled feature profile.
     */
    @NotNull
    private final WasmFeatures features;

    /**
     * Thread permitted to make module-level calls.
     */
    @NotNull
    private final Thread owner;

    /**
     * Monitor guarding all shared mutable state.
     */
    @NotNull
    private final Object lock = new Object();

    /**
     * Canonical type registry.
     */
    @NotNull
    private final TypeRegistry types;

    /**
     * Symbolic declaration and index table.
     */
    @NotNull
    private final HandleTable handles;

    /**
     * Imports in cross-kind declaration order.
     */
    @NotNull
    private final List<ModuleEntries.Importable> imports = new ArrayList<>();

    /**
     * Defined functions in definition order.
     */
    @NotNull
    private final List<ModuleEntries.Function> functions = new ArrayList<>();

    /**
     * Defined tables in definition order.
     */
    @NotNull
    private final List<ModuleEntries.Table> tables = new ArrayList<>();

    /**
     * Defined memories in definition order.
     */
    @NotNull
    private final List<ModuleEntries.Memory> memories = new ArrayList<>();

    /**
     * Defined tags in definition order.
     */
    @NotNull
    private final List<ModuleEntries.Tag> tags = new ArrayList<>();

    /**
     * Defined globals in definition order.
     */
    @NotNull
    private final List<ModuleEntries.Global> globals = new ArrayList<>();

    /**
     * Exports in declaration order.
     */
    @NotNull
    private final List<ModuleEntries.Export> exports = new ArrayList<>();

    /**
     * User element segments in declaration order.
     */
    @NotNull
    private final List<ModuleEntries.Elem> elements = new ArrayList<>();

    /**
     * Data segments in declaration order.
     */
    @NotNull
    private final List<ModuleEntries.Data> data = new ArrayList<>();

    /**
     * Custom sections in registration order.
     */
    @NotNull
    private final List<ModuleEntries.Custom> customs = new ArrayList<>();

    /**
     * Export-name membership set; never iterated into output.
     */
    @NotNull
    private final Set<String> exportNames = new HashSet<>();

    /**
     * Final function indices referenced by encoded bodies.
     */
    @NotNull
    private final BitSet bodyReferences = new BitSet();

    /**
     * Whether implementation-limit diagnostics become build errors.
     */
    private boolean limitsAsErrors;

    /**
     * Next cross-kind builder-local handle serial.
     */
    private int nextSerial;

    /**
     * Optional start function.
     */
    @Nullable
    private FuncHandle start;

    /**
     * Whether imports have frozen at the first body start.
     */
    private boolean frozen;

    /**
     * Debug name of the first function body to freeze imports.
     */
    @Nullable
    private String frozenBy;

    /**
     * Whether an encoded body used a data-segment index.
     */
    private boolean dataUsedInCode;

    /**
     * Debug and provenance sections selected for the next build.
     */
    @NotNull
    private DebugOptions debugOptions = DebugOptions.none();

    /**
     * Whether final build has begun.
     */
    private boolean built;

    /**
     * Creates an empty owner-thread-confined module state.
     *
     * @param features enabled feature profile
     * @throws NullPointerException if {@code features} is {@code null}
     */
    public ModuleState(@NotNull final WasmFeatures features) {
        this.builderId = nextBuilderId();
        this.features = Objects.requireNonNull(features, "features");
        this.owner = Thread.currentThread();
        this.types = new TypeRegistry(this.builderId, features, this::nextSerial, this.lock);
        this.handles = new HandleTable(this.builderId, this.types);
    }

    /**
     * Selects warning or error treatment for JavaScript API limits.
     *
     * @param errors whether excesses become errors
     */
    public void limitsAsErrors(final boolean errors) {
        requireModuleCall("limitsAsErrors");
        synchronized (this.lock) {
            this.limitsAsErrors = errors;
        }
    }

    /**
     * Replaces the debug and provenance selection for the eventual build.
     *
     * @param options complete immutable selection
     * @throws NullPointerException if {@code options} is {@code null}
     * @throws IllegalStateException if build already started
     * @throws WasmBuildException if unconditional data count lacks bulk memory or another thread calls
     */
    public void debug(@NotNull final DebugOptions options) {
        requireModuleCall("debug");
        final DebugOptions checked = Objects.requireNonNull(options, "options");
        if (checked.alwaysDataCount() && !this.features.has(WasmFeature.BULK_MEMORY)) {
            throw WasmBuildException.of("an unconditional data-count section requires the BULK_MEMORY feature");
        }
        synchronized (this.lock) {
            this.debugOptions = checked;
        }
    }

    /**
     * Declares one imported function.
     *
     * @param module import module name
     * @param name import field name
     * @param type function type
     * @return symbolic imported-function handle
     */
    @NotNull
    public FuncHandle importFunction(@NotNull final String module,
            @NotNull final String name,
            @NotNull final FuncType type) {
        requireModuleCall("importFunction");
        validateImportNames(module, name);
        synchronized (this.lock) {
            requireImportsOpen(module, name);
            this.types.requireFuncType(type, "imported function " + module + '.' + name);
            final TypeHandle typeHandle = this.types.internFunctionType(type);
            return importFunction(module, name, type, typeHandle);
        }
    }

    /**
     * Declares one imported function with an existing defined function type.
     *
     * @param module import module name
     * @param name import field name
     * @param type committed function-type handle
     * @return symbolic imported-function handle
     */
    @NotNull
    public FuncHandle importFunction(@NotNull final String module,
            @NotNull final String name,
            @NotNull final TypeHandle type) {
        requireModuleCall("importFunction");
        validateImportNames(module, name);
        synchronized (this.lock) {
            requireImportsOpen(module, name);
            final FuncType functionType = requireFunctionType(type, "imported function " + module + '.' + name);
            return importFunction(module, name, functionType, type);
        }
    }

    /**
     * Registers one imported function after its signature and type handle have been resolved.
     *
     * @param module validated import module name
     * @param name validated import field name
     * @param type resolved function signature
     * @param typeHandle committed type handle retained by the declaration
     * @return symbolic imported-function handle
     */
    @NotNull
    private FuncHandle importFunction(@NotNull final String module,
            @NotNull final String name,
            @NotNull final FuncType type,
            @NotNull final TypeHandle typeHandle) {
        final FuncHandle handle = new FuncHandle(
                this.builderId, nextSerial(), module + '.' + name, type);
        final int ordinal = this.handles.importCount(ModuleEntries.ExternKind.FUNCTION);
        final ModuleEntries.Function entry = new ModuleEntries.Function(
                handle, typeHandle, new ModuleEntries.ImportName(module, name), ordinal);
        this.handles.add(entry);
        this.imports.add(entry);
        return handle;
    }

    /**
     * Declares one imported table.
     *
     * @param module import module name
     * @param name import field name
     * @param type table type
     * @return symbolic imported-table handle
     */
    @NotNull
    public TableHandle importTable(@NotNull final String module,
            @NotNull final String name,
            @NotNull final TableType type) {
        requireModuleCall("importTable");
        validateImportNames(module, name);
        synchronized (this.lock) {
            requireImportsOpen(module, name);
            requireTableType(type, "imported table " + module + '.' + name, false);
            final TableHandle handle = new TableHandle(
                    this.builderId, nextSerial(), module + '.' + name, type);
            final int ordinal = this.handles.importCount(ModuleEntries.ExternKind.TABLE);
            final ModuleEntries.Table entry = new ModuleEntries.Table(
                    handle, new ModuleEntries.ImportName(module, name), ordinal, null);
            this.handles.add(entry);
            this.imports.add(entry);
            return handle;
        }
    }

    /**
     * Declares one imported memory.
     *
     * @param module import module name
     * @param name import field name
     * @param type memory type
     * @return symbolic imported-memory handle
     */
    @NotNull
    public MemoryHandle importMemory(@NotNull final String module,
            @NotNull final String name,
            @NotNull final MemoryType type) {
        requireModuleCall("importMemory");
        validateImportNames(module, name);
        synchronized (this.lock) {
            requireImportsOpen(module, name);
            requireMemoryType(type, "imported memory " + module + '.' + name);
            final MemoryHandle handle = new MemoryHandle(
                    this.builderId, nextSerial(), module + '.' + name, type);
            final int ordinal = this.handles.importCount(ModuleEntries.ExternKind.MEMORY);
            final ModuleEntries.Memory entry = new ModuleEntries.Memory(
                    handle, new ModuleEntries.ImportName(module, name), ordinal);
            this.handles.add(entry);
            this.imports.add(entry);
            return handle;
        }
    }

    /**
     * Declares one imported global.
     *
     * @param module import module name
     * @param name import field name
     * @param type global type
     * @return symbolic imported-global handle
     */
    @NotNull
    public GlobalHandle importGlobal(@NotNull final String module,
            @NotNull final String name,
            @NotNull final GlobalType type) {
        requireModuleCall("importGlobal");
        validateImportNames(module, name);
        synchronized (this.lock) {
            requireImportsOpen(module, name);
            this.types.requireValType(type.type(), "imported global " + module + '.' + name);
            if (type.mutability() == Mutability.VAR) {
                requireFeature("imported mutable global " + module + '.' + name, WasmFeature.MUTABLE_GLOBALS);
            }
            final GlobalHandle handle = new GlobalHandle(
                    this.builderId, nextSerial(), module + '.' + name, type);
            final int ordinal = this.handles.importCount(ModuleEntries.ExternKind.GLOBAL);
            final ModuleEntries.Global entry = new ModuleEntries.Global(
                    handle, new ModuleEntries.ImportName(module, name), ordinal, null);
            this.handles.add(entry);
            this.imports.add(entry);
            return handle;
        }
    }

    /**
     * Declares one imported exception tag.
     *
     * @param module import module name
     * @param name import field name
     * @param type tag function type
     * @return symbolic imported-tag handle
     */
    @NotNull
    public TagHandle importTag(@NotNull final String module,
            @NotNull final String name,
            @NotNull final FuncType type) {
        requireModuleCall("importTag");
        validateImportNames(module, name);
        synchronized (this.lock) {
            requireImportsOpen(module, name);
            requireTagType(type, "tag " + DebugNames.render(module + '.' + name));
            final TypeHandle typeHandle = this.types.internFunctionType(type);
            final TagHandle handle = new TagHandle(
                    this.builderId, nextSerial(), module + '.' + name, type);
            final int ordinal = this.handles.importCount(ModuleEntries.ExternKind.TAG);
            final ModuleEntries.Tag entry = new ModuleEntries.Tag(
                    handle, typeHandle, new ModuleEntries.ImportName(module, name), ordinal);
            this.handles.add(entry);
            this.imports.add(entry);
            return handle;
        }
    }

    /**
     * Interns one function type.
     *
     * @param type function type
     * @return canonical symbolic type handle
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @NotNull
    public TypeHandle functionType(@NotNull final FuncType type) {
        Objects.requireNonNull(type, "type");
        requireModuleCall("functionType");
        synchronized (this.lock) {
            this.types.requireFuncType(type, "function type " + type);
            return this.types.internFunctionType(type);
        }
    }

    /**
     * Runs and commits one recursion-group callback.
     *
     * @param group recursion-group declaration callback
     * @return immutable handles in group order
     * @throws NullPointerException if {@code group} is {@code null}
     * @throws IllegalStateException if build already started, including during the callback
     */
    @NotNull
    @Unmodifiable
    public List<TypeHandle> recGroup(@NotNull final Consumer<RecGroupBuilder> group) {
        Objects.requireNonNull(group, "group");
        requireModuleCall("recGroup");
        final TypeRegistry.GroupDraft draft;
        synchronized (this.lock) {
            draft = this.types.openGroup();
        }
        boolean completed = false;
        try {
            group.accept(draft);
            completed = true;
        } finally {
            if (!completed) {
                draft.close();
            }
        }
        synchronized (this.lock) {
            if (this.built) {
                draft.close();
                throw new IllegalStateException("the module was already built");
            }
            return this.types.commitGroup(draft);
        }
    }

    /**
     * Declares and immediately encodes one function body.
     *
     * @param debugName diagnostic function name
     * @param type function type
     * @param body body encoding callback
     * @return symbolic defined-function handle
     * @throws NullPointerException if {@code debugName}, {@code type} or {@code body} is {@code null}
     */
    @NotNull
    public FuncHandle function(@NotNull final String debugName,
            @NotNull final FuncType type,
            @NotNull final Consumer<CodeBuilder> body) {
        Objects.requireNonNull(body, "body");
        final ModuleEntries.Function entry = declareFunction(debugName, type, "function");
        encodeBody(entry, body);
        return entry.handle();
    }

    /**
     * Declares and immediately encodes one function body with an existing defined function type.
     *
     * @param debugName diagnostic function name
     * @param type committed function-type handle
     * @param body body encoding callback
     * @return symbolic defined-function handle
     * @throws NullPointerException if a reference argument is {@code null}
     */
    @NotNull
    public FuncHandle function(@NotNull final String debugName,
            @NotNull final TypeHandle type,
            @NotNull final Consumer<CodeBuilder> body) {
        Objects.requireNonNull(body, "body");
        final ModuleEntries.Function entry = declareFunction(debugName, type, "function");
        encodeBody(entry, body);
        return entry.handle();
    }

    /**
     * Wraps one declared entry into the capability that supplies its body later.
     *
     * @param entry pending function entry
     * @return deferred body controller
     */
    @NotNull
    private DeferredFunction deferred(@NotNull final ModuleEntries.Function entry) {
        return new DeferredFunction(entry.handle(),
                (final Consumer<CodeBuilder> body) -> encodeBody(entry, body));
    }

    /**
     * Declares one function whose body may be supplied from any thread.
     *
     * @param debugName diagnostic function name
     * @param type function type
     * @return deferred body controller
     */
    @NotNull
    public DeferredFunction deferredFunction(@NotNull final String debugName, @NotNull final FuncType type) {
        return deferred(declareFunction(debugName, type, "deferredFunction"));
    }

    /**
     * Declares one typed function whose body may be supplied from any thread.
     *
     * @param debugName diagnostic function name
     * @param type committed function-type handle
     * @return deferred body controller
     */
    @NotNull
    public DeferredFunction deferredFunction(@NotNull final String debugName, @NotNull final TypeHandle type) {
        return deferred(declareFunction(debugName, type, "deferredFunction"));
    }

    /**
     * Encodes exactly one body, potentially on a non-owner thread.
     *
     * @param entry function entry owned by this state
     * @param body body callback
     * @throws NullPointerException if {@code entry} or {@code body} is {@code null}
     * @throws IllegalStateException if the body is not pending or the module is being or has been built
     */
    public void encodeBody(@NotNull final ModuleEntries.Function entry,
            @NotNull final Consumer<CodeBuilder> body) {
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(body, "body");
        final int functionIndex;
        synchronized (this.lock) {
            if (this.built) {
                throw new IllegalStateException("the module was already built");
            }
            switch (entry.state()) {
                case ENCODING -> throw new IllegalStateException(
                        "the body of function " + DebugNames.render(entry.handle().debugName())
                                + " is already being encoded");
                case DONE -> throw new IllegalStateException(
                        "the body of function " + DebugNames.render(entry.handle().debugName())
                                + " was already encoded");
                case FAILED -> throw new IllegalStateException(
                        "the body of function " + DebugNames.render(entry.handle().debugName())
                                + " failed and cannot be encoded again");
                case PENDING -> {
                }
            }
            if (!this.frozen) {
                this.frozen = true;
                this.frozenBy = entry.handle().debugName();
            }
            entry.state(ModuleEntries.BodyState.ENCODING);
            functionIndex = this.handles.functionIndex(entry.handle());
        }

        final BodyEncoder encoder = new BodyEncoder(
                this, functionIndex, entry.handle().debugName(), entry.handle().type());
        EncodedBody result = null;
        boolean completed = false;
        try {
            body.accept(encoder.builder());
            result = encoder.finish();
            completed = true;
        } finally {
            if (!completed) {
                encoder.close();
                synchronized (this.lock) {
                    entry.state(ModuleEntries.BodyState.FAILED);
                }
            }
        }
        synchronized (this.lock) {
            if (this.built) {
                entry.state(ModuleEntries.BodyState.FAILED);
                throw new IllegalStateException(
                        "the module was built while the body of function "
                                + DebugNames.render(entry.handle().debugName()) + " was being encoded");
            }
            entry.body(Objects.requireNonNull(result, "result"));
            entry.state(ModuleEntries.BodyState.DONE);
        }
    }

    /**
     * Declares a nullable table without an explicit initializer.
     *
     * @param debugName diagnostic table name
     * @param type table type
     * @return symbolic defined-table handle
     * @throws NullPointerException if {@code debugName} or {@code type} is {@code null}
     */
    @NotNull
    public TableHandle table(@NotNull final String debugName, @NotNull final TableType type) {
        Objects.requireNonNull(debugName, "debugName");
        Objects.requireNonNull(type, "type");
        requireModuleCall("table");
        synchronized (this.lock) {
            requireTableType(type, "table " + DebugNames.render(debugName), false);
            if (!type.element().nullable()) {
                throw WasmBuildException.of(
                        "table " + DebugNames.render(debugName) + " has the non-nullable element type "
                                + type.element() + " and needs an initializer");
            }
            return registerTable(debugName, type, null);
        }
    }

    /**
     * Declares a table with an explicit initializer expression.
     *
     * @param debugName diagnostic table name
     * @param type table type
     * @param init initializer callback
     * @return symbolic defined-table handle
     * @throws NullPointerException if {@code debugName}, {@code type} or {@code init} is {@code null}
     */
    @NotNull
    public TableHandle table(@NotNull final String debugName,
            @NotNull final TableType type,
            @NotNull final Consumer<ConstExprBuilder> init) {
        Objects.requireNonNull(debugName, "debugName");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(init, "init");
        requireModuleCall("table");
        synchronized (this.lock) {
            requireTableType(type, "table " + DebugNames.render(debugName), true);
        }
        final ConstExpr expression = runConstExpr(
                "the initializer of table " + DebugNames.render(debugName), type.element(), false, init);
        synchronized (this.lock) {
            return registerTable(debugName, type, expression);
        }
    }

    /**
     * Declares one memory.
     *
     * @param debugName diagnostic memory name
     * @param type memory type
     * @return symbolic defined-memory handle
     * @throws NullPointerException if {@code debugName} or {@code type} is {@code null}
     */
    @NotNull
    public MemoryHandle memory(@NotNull final String debugName, @NotNull final MemoryType type) {
        Objects.requireNonNull(debugName, "debugName");
        Objects.requireNonNull(type, "type");
        requireModuleCall("memory");
        synchronized (this.lock) {
            requireMemoryType(type, "memory " + DebugNames.render(debugName));
            requireCount(this.memories.size(), "defined memories");
            final int ordinal = this.memories.size();
            final MemoryHandle handle = new MemoryHandle(this.builderId, nextSerial(), debugName, type);
            final ModuleEntries.Memory entry = new ModuleEntries.Memory(handle, null, ordinal);
            this.handles.add(entry);
            this.memories.add(entry);
            return handle;
        }
    }

    /**
     * Declares one exception tag.
     *
     * @param debugName diagnostic tag name
     * @param type tag function type
     * @return symbolic defined-tag handle
     * @throws NullPointerException if {@code debugName} or {@code type} is {@code null}
     */
    @NotNull
    public TagHandle tag(@NotNull final String debugName, @NotNull final FuncType type) {
        Objects.requireNonNull(debugName, "debugName");
        Objects.requireNonNull(type, "type");
        requireModuleCall("tag");
        synchronized (this.lock) {
            requireTagType(type, "tag " + DebugNames.render(debugName));
            final TypeHandle typeHandle = this.types.internFunctionType(type);
            requireCount(this.tags.size(), "defined tags");
            final int ordinal = this.tags.size();
            final TagHandle handle = new TagHandle(this.builderId, nextSerial(), debugName, type);
            final ModuleEntries.Tag entry = new ModuleEntries.Tag(handle, typeHandle, null, ordinal);
            this.handles.add(entry);
            this.tags.add(entry);
            return handle;
        }
    }

    /**
     * Declares one global after checking its initializer.
     *
     * @param debugName diagnostic global name
     * @param type global type
     * @param init initializer callback
     * @return symbolic defined-global handle
     * @throws NullPointerException if {@code debugName}, {@code type} or {@code init} is {@code null}
     */
    @NotNull
    public GlobalHandle global(@NotNull final String debugName,
            @NotNull final GlobalType type,
            @NotNull final Consumer<ConstExprBuilder> init) {
        Objects.requireNonNull(debugName, "debugName");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(init, "init");
        requireModuleCall("global");
        synchronized (this.lock) {
            this.types.requireValType(type.type(), "global " + DebugNames.render(debugName));
        }
        final ConstExpr expression = runConstExpr(
                "the initializer of global " + DebugNames.render(debugName), type.type(), true, init);
        synchronized (this.lock) {
            requireNotBuilt();
            requireCount(this.globals.size(), "defined globals");
            final int ordinal = this.globals.size();
            final GlobalHandle handle = new GlobalHandle(this.builderId, nextSerial(), debugName, type);
            final ModuleEntries.Global entry = new ModuleEntries.Global(handle, null, ordinal, expression);
            this.handles.add(entry);
            this.globals.add(entry);
            return handle;
        }
    }

    /**
     * Declares one active data segment after checking its offset.
     *
     * @param memory target memory
     * @param offset offset expression callback
     * @param bytes initial bytes
     * @return symbolic data-segment handle
     * @throws NullPointerException if {@code memory}, {@code offset} or {@code bytes} is {@code null}
     */
    @NotNull
    public DataHandle activeData(@NotNull final MemoryHandle memory,
            @NotNull final Consumer<ConstExprBuilder> offset,
            @NotNull final byte @NotNull [] bytes) {
        Objects.requireNonNull(memory, "memory");
        Objects.requireNonNull(offset, "offset");
        final byte[] copy = Objects.requireNonNull(bytes, "bytes").clone();
        requireModuleCall("activeData");
        final MemoryType memoryType;
        final int expectedOrdinal;
        synchronized (this.lock) {
            memoryType = this.handles.memory(memory).handle().type();
            expectedOrdinal = this.data.size();
        }
        final ValType offsetType = addressType(memoryType.limits().address());
        final ConstExpr expression = runConstExpr(
                "the offset of data segment " + expectedOrdinal, offsetType, true, offset);
        synchronized (this.lock) {
            requireNotBuilt();
            requireCount(this.data.size(), "data segments");
            final int ordinal = this.data.size();
            final DataHandle handle = new DataHandle(this.builderId, nextSerial(), "data" + ordinal);
            final ModuleEntries.Data entry = new ModuleEntries.Data(handle, ordinal, memory, expression, copy);
            this.handles.add(entry);
            this.data.add(entry);
            return handle;
        }
    }

    /**
     * Declares one passive data segment.
     *
     * @param bytes segment bytes
     * @return symbolic data-segment handle
     * @throws NullPointerException if {@code bytes} is {@code null}
     */
    @NotNull
    public DataHandle passiveData(@NotNull final byte @NotNull [] bytes) {
        final byte[] copy = Objects.requireNonNull(bytes, "bytes").clone();
        requireModuleCall("passiveData");
        synchronized (this.lock) {
            requireFeature("a passive data segment", WasmFeature.BULK_MEMORY);
            requireCount(this.data.size(), "data segments");
            final int ordinal = this.data.size();
            final DataHandle handle = new DataHandle(this.builderId, nextSerial(), "data" + ordinal);
            final ModuleEntries.Data entry = new ModuleEntries.Data(handle, ordinal, null, null, copy);
            this.handles.add(entry);
            this.data.add(entry);
            return handle;
        }
    }

    /**
     * Declares one active function-list element segment.
     *
     * @param table target table
     * @param offset offset expression callback
     * @param functions functions in segment order
     * @return symbolic element-segment handle
     * @throws NullPointerException if {@code table}, {@code offset}, {@code functions} or an element is {@code null}
     */
    @NotNull
    public ElemHandle activeElements(@NotNull final TableHandle table,
            @NotNull final Consumer<ConstExprBuilder> offset,
            @NotNull final List<FuncHandle> functions) {
        Objects.requireNonNull(table, "table");
        Objects.requireNonNull(offset, "offset");
        final List<FuncHandle> functionCopy = List.copyOf(functions);
        requireModuleCall("activeElements");
        final TableType tableType;
        final List<RefType> functionTypes = new ArrayList<>(functionCopy.size());
        final int expectedOrdinal;
        synchronized (this.lock) {
            tableType = this.handles.table(table).handle().type();
            for (final FuncHandle function : functionCopy) {
                functionTypes.add(functionReferenceType(function));
            }
            expectedOrdinal = this.elements.size();
        }
        final ConstExpr expression = runConstExpr(
                "the offset of element segment " + expectedOrdinal,
                addressType(tableType.limits().address()), true, offset);
        synchronized (this.lock) {
            requireNotBuilt();
            for (int index = 0; index < functionCopy.size(); index++) {
                if (!this.types.matches(functionTypes.get(index), tableType.element())) {
                    throw WasmBuildException.of(
                            "function " + DebugNames.render(functionCopy.get(index).debugName()) + " of type "
                                    + functionTypes.get(index) + " does not match the element type "
                                    + tableType.element() + " of table " + DebugNames.render(table.debugName()));
                }
            }
            requireCount(this.elements.size(), "element segments");
            final int ordinal = this.elements.size();
            final ElemHandle handle = new ElemHandle(this.builderId, nextSerial(), "elem" + ordinal);
            final ModuleEntries.Elem entry;
            if (this.types.matches(new RefType(false, AbsHeapType.FUNC), tableType.element())) {
                entry = ModuleEntries.Elem.functions(
                        handle, ordinal, ModuleEntries.ElemMode.ACTIVE,
                        table, expression, RefType.FUNCREF, functionCopy);
            } else {
                final List<ConstExpr> items = new ArrayList<>(functionCopy.size());
                for (int index = 0; index < functionCopy.size(); index++) {
                    final FuncHandle function = functionCopy.get(index);
                    items.add(new ConstExpr(
                            List.of(new ConstOp.RefFunc(function)), functionTypes.get(index), List.of(function)));
                }
                entry = ModuleEntries.Elem.items(
                        handle, ordinal, ModuleEntries.ElemMode.ACTIVE,
                        table, expression, tableType.element(), items);
            }
            this.handles.add(entry);
            this.elements.add(entry);
            return handle;
        }
    }

    /**
     * Declares one passive expression-form element segment.
     *
     * @param type segment reference type
     * @param items item expression callbacks
     * @return symbolic element-segment handle
     * @throws NullPointerException if {@code type}, {@code items} or an element is {@code null}
     */
    @NotNull
    public ElemHandle passiveElements(@NotNull final RefType type,
            @NotNull final List<Consumer<ConstExprBuilder>> items) {
        Objects.requireNonNull(type, "type");
        final List<Consumer<ConstExprBuilder>> itemCopy = List.copyOf(items);
        requireModuleCall("passiveElements");
        final int expectedOrdinal;
        synchronized (this.lock) {
            requireFeature("a passive element segment", WasmFeature.BULK_MEMORY);
            this.types.requireElementType(type, "a passive element segment");
            expectedOrdinal = this.elements.size();
        }
        final List<ConstExpr> expressions = new ArrayList<>(itemCopy.size());
        for (int index = 0; index < itemCopy.size(); index++) {
            expressions.add(runConstExpr(
                    "item " + index + " of element segment " + expectedOrdinal,
                    type, true, itemCopy.get(index)));
        }
        synchronized (this.lock) {
            requireNotBuilt();
            requireCount(this.elements.size(), "element segments");
            final int ordinal = this.elements.size();
            final ElemHandle handle = new ElemHandle(this.builderId, nextSerial(), "elem" + ordinal);
            final ModuleEntries.Elem entry = ModuleEntries.Elem.items(
                    handle, ordinal, ModuleEntries.ElemMode.PASSIVE,
                    null, null, type, expressions);
            this.handles.add(entry);
            this.elements.add(entry);
            return handle;
        }
    }

    /**
     * Declares one declarative function-list element segment.
     *
     * @param functions functions in segment order
     * @return symbolic element-segment handle
     */
    @NotNull
    public ElemHandle declarativeElements(@NotNull final List<FuncHandle> functions) {
        final List<FuncHandle> functionCopy = List.copyOf(functions);
        requireModuleCall("declarativeElements");
        synchronized (this.lock) {
            requireFeature("a declarative element segment", WasmFeature.REFERENCE_TYPES);
            for (final FuncHandle function : functionCopy) {
                this.handles.function(function);
            }
            requireCount(this.elements.size(), "element segments");
            final int ordinal = this.elements.size();
            final ElemHandle handle = new ElemHandle(this.builderId, nextSerial(), "elem" + ordinal);
            final ModuleEntries.Elem entry = ModuleEntries.Elem.functions(
                    handle, ordinal, ModuleEntries.ElemMode.DECLARATIVE,
                    null, null, RefType.FUNCREF, functionCopy);
            this.handles.add(entry);
            this.elements.add(entry);
            return handle;
        }
    }

    /**
     * Registers one uniquely named export.
     *
     * @param name export name
     * @param kind external kind
     * @param handle exported declaration
     * @throws NullPointerException if {@code name}, {@code kind} or {@code handle} is {@code null}
     */
    public void export(@NotNull final String name,
            @NotNull final ModuleEntries.ExternKind kind,
            @NotNull final WasmHandle handle) {
        requireModuleCall("export");
        validateName(name, "name");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(handle, "handle");
        synchronized (this.lock) {
            if (this.exportNames.contains(name)) {
                final ModuleEntries.Export previous = this.exports.stream()
                        .filter(export -> export.name().equals(name)).findFirst().orElseThrow();
                throw WasmBuildException.of(
                        "export name \"" + name + "\" is already used by "
                                + exportSubject(previous.kind(), previous.handle()));
            }
            requireExportTarget(kind, handle);
            if (handle instanceof final GlobalHandle global && global.type().mutability() == Mutability.VAR) {
                requireFeature("exported mutable global " + DebugNames.render(global.debugName()),
                        WasmFeature.MUTABLE_GLOBALS);
            }
            requireCount(this.exports.size(), "exports");
            this.exportNames.add(name);
            this.exports.add(new ModuleEntries.Export(name, kind, handle));
        }
    }

    /**
     * Selects the module start function.
     *
     * @param function start function
     * @throws NullPointerException if {@code function} is {@code null}
     */
    public void start(@NotNull final FuncHandle function) {
        Objects.requireNonNull(function, "function");
        requireModuleCall("start");
        synchronized (this.lock) {
            this.handles.function(function);
            if (this.start != null) {
                throw WasmBuildException.of(
                        "the start function is already " + DebugNames.render(this.start.debugName()));
            }
            if (!function.type().params().isEmpty() || !function.type().results().isEmpty()) {
                throw WasmBuildException.of(
                        "the start function " + DebugNames.render(function.debugName()) + " has type "
                                + function.type() + "; it must take and return nothing");
            }
            this.start = function;
        }
    }

    /**
     * Registers one custom section after validating its name.
     *
     * @param name custom-section name
     * @param placement requested placement
     * @param payload section payload
     * @throws NullPointerException if {@code name}, {@code placement} or {@code payload} is {@code null}
     */
    public void customSection(@NotNull final String name,
            @NotNull final CustomPlacement placement,
            @NotNull final byte @NotNull [] payload) {
        requireModuleCall("customSection");
        validateName(name, "name");
        Objects.requireNonNull(placement, "placement");
        final byte[] copy = Objects.requireNonNull(payload, "payload").clone();
        if (isReservedCustomName(name)) {
            throw WasmBuildException.of(
                    "custom section name \"" + name + "\" is reserved for sections the builder writes");
        }
        synchronized (this.lock) {
            requireCount(this.customs.size(), "custom sections");
            this.customs.add(new ModuleEntries.Custom(name, placement, copy));
        }
    }

    /**
     * Builds the immutable binary and permanently spends this state.
     *
     * @return the finished binary and warning diagnostics
     */
    @NotNull
    public WasmBinary build() {
        requireModuleCall("build");
        synchronized (this.lock) {
            this.built = true;
            for (final ModuleEntries.Function function : this.functions) {
                switch (function.state()) {
                    case PENDING -> throw WasmBuildException.of(
                            "function " + DebugNames.render(function.handle().debugName())
                                    + " has no body: its deferred body was never encoded");
                    case ENCODING -> throw WasmBuildException.of(
                            "function " + DebugNames.render(function.handle().debugName())
                                    + " is still being encoded");
                    case FAILED -> throw WasmBuildException.of(
                            "function " + DebugNames.render(function.handle().debugName())
                                    + " has no body: encoding its body failed");
                    case DONE -> {
                    }
                }
            }

            final List<ModuleEntries.Elem> buildElements = elementsWithAutomaticReferences();
            final ModuleSnapshot snapshot = new ModuleSnapshot(
                    this.imports, this.functions, this.tables, this.memories, this.tags, this.globals,
                    this.exports, this.start, buildElements,
                    this.dataUsedInCode || this.debugOptions.alwaysDataCount(), this.data, this.customs);
            final List<EncodedSection> sections = SectionEncoder.encode(snapshot, this.types, this.handles);
            final List<EncodedBody> bodies = this.functions.stream()
                    .map(function -> Objects.requireNonNull(function.body(), "function.body"))
                    .toList();
            final List<ModuleEntries.Custom> buildCustoms = new ArrayList<>(this.customs);
            if (this.features.has(WasmFeature.BRANCH_HINTING)) {
                final byte[] branchHints = BranchHintSection.payload(bodies);
                if (branchHints != null) {
                    buildCustoms.add(new ModuleEntries.Custom(
                            BranchHintSection.NAME,
                            CustomPlacement.AFTER_DATA_COUNT,
                            branchHints));
                }
            }
            final byte[] namePayload = NameSectionWriter.payload(
                    DebugSections.nameModel(this.debugOptions, snapshot, this.types, this.handles, bodies));
            if (namePayload.length != 0) {
                buildCustoms.add(new ModuleEntries.Custom("name", CustomPlacement.LAST, namePayload));
            }
            if (!this.debugOptions.producerEntries().isEmpty()) {
                buildCustoms.add(new ModuleEntries.Custom(
                        "producers", CustomPlacement.LAST, DebugSections.producersPayload(this.debugOptions)));
            }
            final String sourceMappingUrl = this.debugOptions.sourceMappingUrl();
            if (sourceMappingUrl != null) {
                buildCustoms.add(new ModuleEntries.Custom(
                        "sourceMappingURL", CustomPlacement.LAST,
                        DebugSections.sourceMappingUrlPayload(sourceMappingUrl)));
            }
            final BuildId buildId = this.debugOptions.buildId();
            if (buildId != null) {
                buildCustoms.add(new ModuleEntries.Custom(
                        "build_id", CustomPlacement.LAST, DebugSections.buildIdPayload(buildId)));
            }
            final ModuleWriter.Layout layout = ModuleWriter.write(sections, bodies, buildCustoms);
            if (buildId instanceof BuildId.Content) {
                layout.replaceSuffix(DebugSections.contentId(layout.bytes()));
            }
            final LimitFacts facts = limitFacts(snapshot, layout, bodies);
            final List<Diagnostic> diagnostics = JsApiLimitChecker.check(
                    facts, WasmLimits.jsApi(), this.limitsAsErrors);
            if (this.limitsAsErrors && !diagnostics.isEmpty()) {
                throw WasmBuildException.limits(diagnostics);
            }
            return new WasmBinary(
                    layout.bytes(), layout.codeSectionPayloadStart(), layout.functions(), diagnostics);
        }
    }

    /**
     * Resolves a function index for body encoding under the module lock.
     *
     * @param function symbolic function handle
     * @return final function index
     */
    @Override
    public int functionIndex(@NotNull final FuncHandle function) {
        synchronized (this.lock) {
            requireIndicesFrozen();
            return this.handles.functionIndex(function);
        }
    }

    /**
     * Resolves a table index for body encoding under the module lock.
     *
     * @param table symbolic table handle
     * @return final table index
     */
    @Override
    public int tableIndex(@NotNull final TableHandle table) {
        synchronized (this.lock) {
            requireIndicesFrozen();
            return this.handles.tableIndex(table);
        }
    }

    /**
     * Resolves a memory index for body encoding under the module lock.
     *
     * @param memory symbolic memory handle
     * @return final memory index
     */
    @Override
    public int memoryIndex(@NotNull final MemoryHandle memory) {
        synchronized (this.lock) {
            requireIndicesFrozen();
            return this.handles.memoryIndex(memory);
        }
    }

    /**
     * Resolves a global index for body encoding under the module lock.
     *
     * @param global symbolic global handle
     * @return final global index
     */
    @Override
    public int globalIndex(@NotNull final GlobalHandle global) {
        synchronized (this.lock) {
            requireIndicesFrozen();
            return this.handles.globalIndex(global);
        }
    }

    /**
     * Resolves a tag index for body encoding under the module lock.
     *
     * @param tag symbolic tag handle
     * @return final tag index
     */
    @Override
    public int tagIndex(@NotNull final TagHandle tag) {
        synchronized (this.lock) {
            requireIndicesFrozen();
            return this.handles.tagIndex(tag);
        }
    }

    /**
     * Resolves a canonical type index for body encoding under the module lock.
     *
     * @param type symbolic type handle
     * @return canonical type index
     */
    @Override
    public int typeIndex(@NotNull final TypeHandle type) {
        synchronized (this.lock) {
            requireIndicesFrozen();
            return this.types.typeIndex(type);
        }
    }

    /**
     * Returns the number of committed canonical types under the module lock.
     *
     * @return committed canonical type count
     */
    int typeCount() {
        synchronized (this.lock) {
            return this.types.typeCount();
        }
    }

    /**
     * Resolves a data-segment index for body encoding under the module lock.
     *
     * @param data symbolic data-segment handle
     * @return data-segment index
     */
    @Override
    public int dataIndex(@NotNull final DataHandle data) {
        synchronized (this.lock) {
            requireIndicesFrozen();
            return this.handles.dataIndex(data);
        }
    }

    /**
     * Resolves an element-segment index for body encoding under the module lock.
     *
     * @param element symbolic element-segment handle
     * @return element-segment index
     */
    @Override
    public int elemIndex(@NotNull final ElemHandle element) {
        synchronized (this.lock) {
            requireIndicesFrozen();
            return this.handles.elemIndex(element);
        }
    }

    /**
     * Resolves a committed composite type under the module lock.
     *
     * @param type symbolic type handle
     * @return canonical composite type
     */
    @NotNull
    @Override
    public CompositeType composite(@NotNull final TypeHandle type) {
        synchronized (this.lock) {
            return this.types.composite(type);
        }
    }

    /**
     * Resolves the hierarchy root of one heap type under the module lock.
     *
     * @param type abstract or indexed heap type
     * @return hierarchy root
     */
    @NotNull
    @Override
    public AbsHeapType topHeapType(@NotNull final HeapType type) {
        synchronized (this.lock) {
            return this.types.topHeapType(type);
        }
    }

    /**
     * Resolves an element segment's declared type under the module lock.
     *
     * @param segment symbolic element-segment handle
     * @return declared reference type
     */
    @NotNull
    @Override
    public RefType elementType(@NotNull final ElemHandle segment) {
        synchronized (this.lock) {
            return this.handles.elem(segment).type();
        }
    }

    /**
     * Returns a final function index to instruction encoding after imports freeze.
     *
     * @param function symbolic function handle
     * @return final function index
     * @throws NullPointerException if {@code function} is {@code null}
     */
    int functionIndexForBody(@NotNull final FuncHandle function) {
        return functionIndex(function);
    }

    /**
     * Records one body-level function reference for automatic declaration.
     *
     * @param function referenced function
     * @throws NullPointerException if {@code function} is {@code null}
     */
    @Override
    public void declareBodyReference(@NotNull final FuncHandle function) {
        Objects.requireNonNull(function, "function");
        synchronized (this.lock) {
            requireIndicesFrozen();
            this.bodyReferences.set(this.handles.functionIndex(function));
        }
    }

    /**
     * Records body use of the data-segment index space.
     */
    @Override
    public void recordDataIndexUse() {
        synchronized (this.lock) {
            requireIndicesFrozen();
            this.dataUsedInCode = true;
        }
    }

    /**
     * Returns the immutable enabled feature profile.
     *
     * @return immutable enabled feature profile
     */
    @NotNull
    @Override
    public WasmFeatures features() {
        return this.features;
    }

    /**
     * Returns the owner-confined canonical type registry.
     *
     * @return owner-confined canonical type registry
     */
    @NotNull
    @Override
    public TypeRegistry types() {
        return this.types;
    }

    /**
     * Resolves whether a global is imported.
     *
     * @param global global handle
     * @return whether the declaration is imported
     */
    @Override
    public boolean isImportedGlobal(@NotNull final GlobalHandle global) {
        synchronized (this.lock) {
            return this.handles.global(global).importName() != null;
        }
    }

    /**
     * Resolves one function's canonical type.
     *
     * @param function function handle
     * @return canonical function-type handle
     */
    @NotNull
    @Override
    public TypeHandle functionTypeHandle(@NotNull final FuncHandle function) {
        synchronized (this.lock) {
            return this.handles.function(function).type();
        }
    }

    /**
     * Validates one body-local value type under the lock.
     *
     * @param type value type
     * @param subject diagnostic subject
     */
    @Override
    public void requireValType(@NotNull final ValType type, @NotNull final String subject) {
        synchronized (this.lock) {
            this.types.requireValType(type, subject);
        }
    }

    /**
     * Validates one body-local heap type under the lock.
     *
     * @param type heap type
     * @param subject diagnostic subject
     */
    @Override
    public void requireHeapType(@NotNull final HeapType type, @NotNull final String subject) {
        synchronized (this.lock) {
            this.types.requireHeapType(type, subject);
        }
    }

    /**
     * Encodes one body-local heap type under the lock.
     *
     * @param sink destination buffer
     * @param type heap type
     */
    @Override
    public void encodeHeapType(@NotNull final ByteSink sink, @NotNull final HeapType type) {
        synchronized (this.lock) {
            this.types.encodeHeapType(sink, type);
        }
    }

    /**
     * Encodes one body-local value type under the lock.
     *
     * @param sink destination buffer
     * @param type value type
     */
    @Override
    public void encodeValType(@NotNull final ByteSink sink, @NotNull final ValType type) {
        synchronized (this.lock) {
            this.types.encodeValType(sink, type);
        }
    }

    /**
     * Tests body-local value-type assignability under the lock.
     *
     * @param sub actual type
     * @param sup required type
     * @return whether the actual type matches the required type
     */
    @Override
    public boolean matches(@NotNull final ValType sub, @NotNull final ValType sup) {
        synchronized (this.lock) {
            return this.types.matches(sub, sup);
        }
    }

    /**
     * Returns a bounded count-only state description.
     *
     * @return function count and built state
     */
    @NotNull
    @Override
    public String toString() {
        synchronized (this.lock) {
            return "WasmModuleBuilder[functions=" + this.functions.size() + ", built=" + this.built + ']';
        }
    }

    /**
     * Declares a pending function under owner-thread rules.
     *
     * @param debugName diagnostic function name
     * @param type function type
     * @param operation caller operation name
     * @return pending function entry
     * @throws NullPointerException if {@code debugName} or {@code type} is {@code null}
     */
    @NotNull
    private ModuleEntries.Function declareFunction(@NotNull final String debugName,
            @NotNull final FuncType type,
            @NotNull final String operation) {
        Objects.requireNonNull(debugName, "debugName");
        Objects.requireNonNull(type, "type");
        requireModuleCall(operation);
        synchronized (this.lock) {
            this.types.requireFuncType(type, "function " + DebugNames.render(debugName));
            final TypeHandle typeHandle = this.types.internFunctionType(type);
            return declareFunction(debugName, type, typeHandle);
        }
    }

    /**
     * Declares a pending function from an existing committed function type.
     *
     * @param debugName diagnostic function name
     * @param type committed function-type handle
     * @param operation caller operation name
     * @return pending function entry
     * @throws NullPointerException if a reference argument is {@code null}
     */
    @NotNull
    private ModuleEntries.Function declareFunction(@NotNull final String debugName,
            @NotNull final TypeHandle type,
            @NotNull final String operation) {
        Objects.requireNonNull(debugName, "debugName");
        Objects.requireNonNull(type, "type");
        requireModuleCall(operation);
        synchronized (this.lock) {
            final FuncType functionType = requireFunctionType(type, "function " + DebugNames.render(debugName));
            return declareFunction(debugName, functionType, type);
        }
    }

    /**
     * Registers a pending function after its signature and type handle have been resolved.
     *
     * @param debugName diagnostic function name
     * @param type resolved function signature
     * @param typeHandle committed type handle retained by the declaration
     * @return pending function entry
     */
    @NotNull
    private ModuleEntries.Function declareFunction(@NotNull final String debugName,
            @NotNull final FuncType type,
            @NotNull final TypeHandle typeHandle) {
        requireCount(this.functions.size(), "defined functions");
        final int ordinal = this.functions.size();
        final FuncHandle handle = new FuncHandle(this.builderId, nextSerial(), debugName, type);
        final ModuleEntries.Function entry = new ModuleEntries.Function(handle, typeHandle, null, ordinal);
        this.handles.add(entry);
        this.functions.add(entry);
        return entry;
    }

    /**
     * Resolves a committed type handle and requires a function composite.
     *
     * @param type candidate committed type handle
     * @param subject declaration subject
     * @return the resolved function signature
     */
    @NotNull
    private FuncType requireFunctionType(@NotNull final TypeHandle type,
            @NotNull final String subject) {
        final CompositeType composite = this.types.composite(type);
        if (composite instanceof final FuncType functionType) {
            return functionType;
        }
        throw WasmBuildException.of(
                subject + " needs a function type, but " + type + " is "
                        + compositeKindWithArticle(composite) + " type");
    }

    /**
     * Returns the diagnostic kind of one composite type with its indefinite article.
     *
     * @param composite the resolved composite
     * @return {@code a function}, {@code a struct} or {@code an array}
     */
    @NotNull
    private static String compositeKindWithArticle(@NotNull final CompositeType composite) {
        return switch (composite) {
            case final FuncType _ -> "a function";
            case final StructType _ -> "a struct";
            case final ArrayType _ -> "an array";
        };
    }

    /**
     * Registers a table after any initializer callback has completed.
     *
     * @param debugName diagnostic table name
     * @param type table type
     * @param init optional initializer expression
     * @return symbolic table handle
     */
    @NotNull
    private TableHandle registerTable(@NotNull final String debugName,
            @NotNull final TableType type,
            @Nullable final ConstExpr init) {
        requireNotBuilt();
        requireTableType(type, "table " + DebugNames.render(debugName), init != null);
        requireCount(this.tables.size(), "defined tables");
        final int ordinal = this.tables.size();
        final TableHandle handle = new TableHandle(this.builderId, nextSerial(), debugName, type);
        final ModuleEntries.Table entry = new ModuleEntries.Table(handle, null, ordinal, init);
        this.handles.add(entry);
        this.tables.add(entry);
        return handle;
    }

    /**
     * Runs one constant-expression callback without holding the module lock.
     *
     * @param subject diagnostic subject
     * @param expected expected expression result type
     * @param definedGlobalsVisible whether defined globals are visible
     * @param expression expression encoding callback
     * @return checked constant expression
     */
    @NotNull
    private ConstExpr runConstExpr(@NotNull final String subject,
            @NotNull final ValType expected,
            final boolean definedGlobalsVisible,
            @NotNull final Consumer<ConstExprBuilder> expression) {
        final ConstExprEncoder encoder = new ConstExprEncoder(
                this, subject, expected, definedGlobalsVisible);
        boolean completed = false;
        try {
            expression.accept(encoder);
            final ConstExpr result = encoder.finish();
            completed = true;
            return result;
        } finally {
            if (!completed) {
                encoder.close();
            }
        }
    }

    /**
     * Checks table features, element type and limits.
     *
     * @param type table type
     * @param subject diagnostic subject
     * @param explicitInitializer whether the table has an explicit initializer
     * @throws NullPointerException if {@code type} is {@code null}
     */
    private void requireTableType(@NotNull final TableType type,
            @NotNull final String subject,
            final boolean explicitInitializer) {
        Objects.requireNonNull(type, "type");
        this.types.requireElementType(type.element(), subject);
        if (this.handles.importCount(ModuleEntries.ExternKind.TABLE) + this.tables.size() >= 1) {
            requireFeature("a second table", WasmFeature.REFERENCE_TYPES);
        }
        if (explicitInitializer) {
            requireFeature(subject + " with an explicit initializer", WasmFeature.FUNCTION_REFERENCES);
        }
        final boolean table64 = type.limits().address() == AddressType.I64;
        if (table64) {
            requireFeature(subject, WasmFeature.MEMORY64);
        }
        requireLimits(type.limits(), table64 ? -1L : MAX_TABLE32_ENTRIES,
                subject, "entries", table64 ? "a 64-bit table" : "a 32-bit table");
    }

    /**
     * Checks memory features and limits.
     *
     * @param type memory type
     * @param subject diagnostic subject
     * @throws NullPointerException if {@code type} is {@code null}
     */
    private void requireMemoryType(@NotNull final MemoryType type, @NotNull final String subject) {
        Objects.requireNonNull(type, "type");
        if (this.handles.importCount(ModuleEntries.ExternKind.MEMORY) + this.memories.size() >= 1) {
            requireFeature("a second memory", WasmFeature.MULTI_MEMORY);
        }
        final boolean memory64 = type.limits().address() == AddressType.I64;
        if (memory64) {
            requireFeature(subject, WasmFeature.MEMORY64);
        }
        requireLimits(type.limits(), memory64 ? MAX_MEMORY64_PAGES : MAX_MEMORY32_PAGES,
                subject, "pages", memory64 ? "a 64-bit memory" : "a 32-bit memory");
    }

    /**
     * Checks exception-tag feature and result arity.
     *
     * @param type tag function type
     * @param subject diagnostic subject
     */
    private void requireTagType(@NotNull final FuncType type, @NotNull final String subject) {
        requireFeature(subject, WasmFeature.EXCEPTIONS);
        this.types.requireFuncType(type, subject);
        if (!type.results().isEmpty()) {
            throw WasmBuildException.of(
                    subject + " has results " + type.results() + "; tag types must have none");
        }
    }

    /**
     * Checks unsigned limit ordering and a width-specific bound.
     *
     * @param limits declared limits
     * @param bound largest permitted value
     * @param subject diagnostic subject
     * @param unit limit unit name
     * @param kind width-specific declaration kind
     */
    private static void requireLimits(@NotNull final Limits limits,
            final long bound,
            @NotNull final String subject,
            @NotNull final String unit,
            @NotNull final String kind) {
        if (limits.address() == AddressType.I32 && Long.compareUnsigned(limits.min(), bound) > 0
                || limits.address() == AddressType.I64 && !kind.equals("a 64-bit table")
                && Long.compareUnsigned(limits.min(), bound) > 0) {
            throw WasmBuildException.of(
                    subject + " has minimum " + Long.toUnsignedString(limits.min())
                            + ", above the maximum " + Long.toUnsignedString(bound) + ' ' + unit + " for " + kind);
        }
        if (limits.max() != null) {
            if (limits.address() == AddressType.I32 && Long.compareUnsigned(limits.max(), bound) > 0
                    || limits.address() == AddressType.I64 && !kind.equals("a 64-bit table")
                    && Long.compareUnsigned(limits.max(), bound) > 0) {
                throw WasmBuildException.of(
                        subject + " has maximum " + Long.toUnsignedString(limits.max())
                                + ", above the maximum " + Long.toUnsignedString(bound) + ' ' + unit + " for " + kind);
            }
            if (Long.compareUnsigned(limits.min(), limits.max()) > 0) {
                throw WasmBuildException.of(
                        subject + " has maximum " + Long.toUnsignedString(limits.max())
                                + " below its minimum " + Long.toUnsignedString(limits.min()));
            }
        }
    }

    /**
     * Returns one function's non-null indexed reference type.
     *
     * @param function function handle
     * @return non-null indexed reference type
     */
    @NotNull
    private RefType functionReferenceType(@NotNull final FuncHandle function) {
        final TypeHandle type = this.handles.function(function).type();
        return new RefType(false, new HeapType.Indexed(type));
    }

    /**
     * Resolves and validates an export target of the selected kind.
     *
     * @param kind expected external kind
     * @param handle exported handle
     */
    private void requireExportTarget(@NotNull final ModuleEntries.ExternKind kind,
            @NotNull final WasmHandle handle) {
        switch (kind) {
            case FUNCTION -> this.handles.function(requireHandle(handle, FuncHandle.class, "function"));
            case TABLE -> this.handles.table(requireHandle(handle, TableHandle.class, "table"));
            case MEMORY -> this.handles.memory(requireHandle(handle, MemoryHandle.class, "memory"));
            case GLOBAL -> this.handles.global(requireHandle(handle, GlobalHandle.class, "global"));
            case TAG -> this.handles.tag(requireHandle(handle, TagHandle.class, "tag"));
        }
    }

    /**
     * Casts an export handle with an actionable kind mismatch.
     *
     * @param <T> expected handle type
     * @param handle exported handle
     * @param type expected handle class
     * @param kind expected external kind name
     * @return handle cast to the expected type
     */
    @NotNull
    private static <T extends WasmHandle> T requireHandle(@NotNull final WasmHandle handle,
            @NotNull final Class<T> type,
            @NotNull final String kind) {
        if (!type.isInstance(handle)) {
            throw WasmBuildException.of(
                    "export kind " + kind + " does not match " + handle);
        }
        return type.cast(handle);
    }

    /**
     * Returns a prior export target for duplicate-name diagnostics.
     *
     * @param kind external kind
     * @param handle exported handle
     * @return rendered export target
     */
    @NotNull
    private static String exportSubject(@NotNull final ModuleEntries.ExternKind kind,
            @NotNull final WasmHandle handle) {
        final String word = switch (kind) {
            case FUNCTION -> "function";
            case TABLE -> "table";
            case MEMORY -> "memory";
            case GLOBAL -> "global";
            case TAG -> "tag";
        };
        return word + ' ' + DebugNames.render(handle.debugName());
    }

    /**
     * Adds automatic declarative references absent from explicit roots.
     *
     * @return immutable final element-segment list
     */
    @NotNull
    private List<ModuleEntries.Elem> elementsWithAutomaticReferences() {
        final BitSet rooted = new BitSet();
        for (final ModuleEntries.Export export : this.exports) {
            if (export.kind() == ModuleEntries.ExternKind.FUNCTION) {
                rooted.set(this.handles.functionIndex((FuncHandle) export.handle()));
            }
        }
        for (final ModuleEntries.Table table : this.tables) {
            collectReferences(table.init(), rooted);
        }
        for (final ModuleEntries.Global global : this.globals) {
            collectReferences(global.init(), rooted);
        }
        for (final ModuleEntries.Elem element : this.elements) {
            for (final FuncHandle function : element.functions()) {
                rooted.set(this.handles.functionIndex(function));
            }
            for (final ConstExpr item : element.items()) {
                collectReferences(item, rooted);
            }
        }
        final BitSet missing = (BitSet) this.bodyReferences.clone();
        missing.andNot(rooted);
        if (missing.isEmpty()) {
            return List.copyOf(this.elements);
        }
        final List<FuncHandle> functionsByIndex = functionsByIndex();
        final List<FuncHandle> undeclared = new ArrayList<>();
        for (int index = missing.nextSetBit(0); index >= 0; index = missing.nextSetBit(index + 1)) {
            undeclared.add(functionsByIndex.get(index));
        }
        final List<ModuleEntries.Elem> result = new ArrayList<>(this.elements);
        result.add(ModuleEntries.Elem.functions(
                null, result.size(), ModuleEntries.ElemMode.DECLARATIVE,
                null, null, RefType.FUNCREF, undeclared));
        return List.copyOf(result);
    }

    /**
     * Records expression-level function references into a bit set.
     *
     * @param expression optional constant expression
     * @param references destination function-index bit set
     */
    private void collectReferences(@Nullable final ConstExpr expression, @NotNull final BitSet references) {
        if (expression == null) {
            return;
        }
        for (final FuncHandle function : expression.referencedFunctions()) {
            references.set(this.handles.functionIndex(function));
        }
    }

    /**
     * Returns every imported then defined function in final index order.
     *
     * @return function handles in final index order
     */
    @NotNull
    private List<FuncHandle> functionsByIndex() {
        final List<FuncHandle> result = new ArrayList<>();
        for (final ModuleEntries.Importable entry : this.imports) {
            if (entry instanceof final ModuleEntries.Function function) {
                result.add(function.handle());
            }
        }
        for (final ModuleEntries.Function function : this.functions) {
            result.add(function.handle());
        }
        return result;
    }

    /**
     * Gathers JavaScript API facts from the final snapshot and layout.
     *
     * @param snapshot immutable module snapshot
     * @param layout completed module layout
     * @param bodies encoded function bodies
     * @return collected implementation-limit facts
     */
    @NotNull
    private LimitFacts limitFacts(@NotNull final ModuleSnapshot snapshot,
            @NotNull final ModuleWriter.Layout layout,
            @NotNull final List<EncodedBody> bodies) {
        final List<LimitFacts.Item> recGroupSizes = new ArrayList<>();
        for (final TypeRegistry.GroupInfo group : this.types.groups()) {
            recGroupSizes.add(new LimitFacts.Item(
                    "the recursion group at type index " + group.firstTypeIndex(), group.size()));
        }
        final List<LimitFacts.Item> tableSizes = new ArrayList<>();
        int tableIndex = 0;
        for (final ModuleEntries.Importable entry : this.imports) {
            if (entry instanceof final ModuleEntries.Table table) {
                tableSizes.add(new LimitFacts.Item("table " + tableIndex++, table.handle().type().limits().min()));
            }
        }
        for (final ModuleEntries.Table table : this.tables) {
            tableSizes.add(new LimitFacts.Item("table " + tableIndex++, table.handle().type().limits().min()));
        }
        final List<LimitFacts.Item> tableInitEntries = new ArrayList<>();
        for (int index = 0; index < snapshot.elements().size(); index++) {
            final ModuleEntries.Elem element = snapshot.elements().get(index);
            final long size = element.functionForm() ? element.functions().size() : element.items().size();
            tableInitEntries.add(new LimitFacts.Item("element segment " + index, size));
        }
        final List<LimitFacts.Item> memoryPages32 = new ArrayList<>();
        final List<LimitFacts.Item> memoryPages64 = new ArrayList<>();
        int memoryIndex = 0;
        for (final ModuleEntries.Importable entry : this.imports) {
            if (entry instanceof final ModuleEntries.Memory memory) {
                addMemoryFacts(memory.handle().type(), memoryIndex++, memoryPages32, memoryPages64);
            }
        }
        for (final ModuleEntries.Memory memory : this.memories) {
            addMemoryFacts(memory.handle().type(), memoryIndex++, memoryPages32, memoryPages64);
        }
        final List<LimitFacts.Item> params = new ArrayList<>();
        final List<LimitFacts.Item> results = new ArrayList<>();
        final List<LimitFacts.Item> structFields = new ArrayList<>();
        final List<CompositeType> composites = this.types.definedComposites();
        for (int index = 0; index < composites.size(); index++) {
            final CompositeType composite = composites.get(index);
            if (composite instanceof final FuncType functionType) {
                params.add(new LimitFacts.Item("function type " + index, functionType.params().size()));
                results.add(new LimitFacts.Item("function type " + index, functionType.results().size()));
            } else if (composite instanceof final StructType structure) {
                structFields.add(new LimitFacts.Item("struct type " + index, structure.fields().size()));
            }
        }
        final List<LimitFacts.Item> bodySizes = new ArrayList<>();
        final List<LimitFacts.Item> locals = new ArrayList<>();
        final List<LimitFacts.Item> arrayNewFixedOperands = new ArrayList<>();
        for (final EncodedBody body : bodies) {
            final String subject = "function " + body.functionIndex() + ' ' + DebugNames.render(body.debugName());
            bodySizes.add(new LimitFacts.Item(subject, body.size()));
            locals.add(new LimitFacts.Item(subject, body.localCount()));
            if (body.maxArrayNewFixed() > 0) {
                arrayNewFixedOperands.add(new LimitFacts.Item(subject, body.maxArrayNewFixed()));
            }
        }
        int globalIndex = this.handles.importCount(ModuleEntries.ExternKind.GLOBAL);
        for (final ModuleEntries.Global global : this.globals) {
            if (global.init().maxArrayNewFixed() > 0) {
                arrayNewFixedOperands.add(
                        new LimitFacts.Item("global " + globalIndex, global.init().maxArrayNewFixed()));
            }
            globalIndex++;
        }
        int definedTableIndex = this.handles.importCount(ModuleEntries.ExternKind.TABLE);
        for (final ModuleEntries.Table table : this.tables) {
            if (table.init() != null && table.init().maxArrayNewFixed() > 0) {
                arrayNewFixedOperands.add(
                        new LimitFacts.Item("table " + definedTableIndex, table.init().maxArrayNewFixed()));
            }
            definedTableIndex++;
        }
        for (int index = 0; index < this.elements.size(); index++) {
            int maximum = 0;
            for (final ConstExpr item : this.elements.get(index).items()) {
                maximum = Math.max(maximum, item.maxArrayNewFixed());
            }
            if (maximum > 0) {
                arrayNewFixedOperands.add(new LimitFacts.Item("element segment " + index, maximum));
            }
        }
        return new LimitFacts(
                layout.bytes().length, this.types.typeCount(), this.types.groupCount(), recGroupSizes,
                this.functions.size(), this.imports.size(), this.exports.size(), this.globals.size(), this.tags.size(),
                this.data.size(), tableSizes.size(), tableSizes, tableInitEntries,
                this.handles.importCount(ModuleEntries.ExternKind.MEMORY) + this.memories.size(),
                memoryPages32, memoryPages64,
                params, results, bodySizes, locals, structFields, arrayNewFixedOperands);
    }

    /**
     * Adds minimum and optional maximum facts for one memory.
     *
     * @param memory memory type
     * @param index final memory index
     * @param pages32 32-bit memory facts destination
     * @param pages64 64-bit memory facts destination
     */
    private static void addMemoryFacts(@NotNull final MemoryType memory,
            final int index,
            @NotNull final List<LimitFacts.Item> pages32,
            @NotNull final List<LimitFacts.Item> pages64) {
        final List<LimitFacts.Item> target = memory.limits().address() == AddressType.I64 ? pages64 : pages32;
        target.add(new LimitFacts.Item("memory " + index + " minimum", memory.limits().min()));
        if (memory.limits().max() != null) {
            target.add(new LimitFacts.Item("memory " + index + " maximum", memory.limits().max()));
        }
    }

    /**
     * Validates one import module and field name strictly.
     *
     * @param module import module name
     * @param name import field name
     */
    private static void validateImportNames(@NotNull final String module, @NotNull final String name) {
        validateName(module, "module");
        validateName(name, "name");
    }

    /**
     * Validates one strict UTF-8 name.
     *
     * @param value name value
     * @param parameter parameter name for diagnostics
     * @throws NullPointerException if {@code value} is {@code null}
     */
    private static void validateName(@NotNull final String value, @NotNull final String parameter) {
        Objects.requireNonNull(value, parameter);
        NameEncoder.encode(value);
    }

    /**
     * Rejects an import after the first body has started.
     *
     * @param module import module name
     * @param name import field name
     */
    private void requireImportsOpen(@NotNull final String module, @NotNull final String name) {
        if (this.frozen) {
            throw WasmBuildException.of(
                    "cannot import " + module + '.' + name + ": imports are frozen since the body of function "
                            + DebugNames.render(Objects.requireNonNull(this.frozenBy, "frozenBy"))
                            + " started encoding");
        }
    }

    /**
     * Requires a feature with the standard actionable message.
     *
     * @param subject diagnostic subject
     * @param feature required feature
     */
    private void requireFeature(@NotNull final String subject, @NotNull final WasmFeature feature) {
        if (!this.features.has(feature)) {
            throw WasmBuildException.of(
                    subject + " requires the " + feature + " feature, which is not enabled");
        }
    }

    /**
     * Rejects a declaration registration after a callback built the module.
     *
     * <p>Callers hold {@link #lock}; registration follows user callbacks, so the earlier entry check alone cannot
     * prevent a reentrant {@link #build()} from spending the module.
     *
     * @throws IllegalStateException if the module was already built
     */
    private void requireNotBuilt() {
        if (this.built) {
            throw new IllegalStateException("the module was already built");
        }
    }

    /**
     * Checks built state before owner-thread confinement.
     *
     * @param operation module operation name
     * @throws IllegalStateException if the module was already built
     */
    private void requireModuleCall(@NotNull final String operation) {
        synchronized (this.lock) {
            if (this.built) {
                throw new IllegalStateException("the module was already built");
            }
            final Thread current = Thread.currentThread();
            if (current != this.owner) {
                throw WasmBuildException.of(
                        operation + " was called on thread " + current.getName()
                                + ", but module-level calls are confined to thread " + this.owner.getName());
            }
        }
    }

    /**
     * Requires imports to have frozen before a body resolves an index.
     *
     * @throws IllegalStateException if final indices are not available
     */
    private void requireIndicesFrozen() {
        if (!this.frozen && !this.built) {
            throw new IllegalStateException("module indices are not final until a function body starts encoding");
        }
    }

    /**
     * Returns the next checked cross-kind handle serial.
     *
     * @return next handle serial
     */
    private int nextSerial() {
        if (this.nextSerial == Integer.MAX_VALUE) {
            throw WasmBuildException.of("the module cannot hold more than 2147483647 handles");
        }
        return this.nextSerial++;
    }

    /**
     * Checks a list-backed integer ordinal before insertion.
     *
     * @param count current item count
     * @param things plural item description
     */
    private static void requireCount(final int count, @NotNull final String things) {
        if (count == Integer.MAX_VALUE) {
            throw WasmBuildException.of(
                    "the module cannot hold more than 2147483647 " + things);
        }
    }

    /**
     * Maps an address width to its offset value type.
     *
     * @param address address width
     * @return corresponding numeric value type
     */
    @NotNull
    private static NumType addressType(@NotNull final AddressType address) {
        return address == AddressType.I64 ? NumType.I64 : NumType.I32;
    }

    /**
     * Reports whether a custom name belongs to a generated section.
     *
     * @param name custom-section name
     * @return whether the name is reserved
     */
    private static boolean isReservedCustomName(@NotNull final String name) {
        return name.equals("name") || name.equals("sourceMappingURL") || name.equals("producers")
                || name.equals("build_id") || name.startsWith("metadata.code.");
    }

    /**
     * Allocates one distinct builder identity.
     *
     * @return positive builder identity
     * @throws IllegalStateException if the identity space is exhausted
     */
    private static long nextBuilderId() {
        final long result = NEXT_BUILDER_ID.getAndIncrement();
        if (result <= 0) {
            throw new IllegalStateException("WasmModuleBuilder identity space is exhausted");
        }
        return result;
    }
}
