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

import de.splatgames.aether.nodes.wasm.WasmBuildException;
import de.splatgames.aether.nodes.wasm.handle.DataHandle;
import de.splatgames.aether.nodes.wasm.handle.ElemHandle;
import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import de.splatgames.aether.nodes.wasm.handle.GlobalHandle;
import de.splatgames.aether.nodes.wasm.handle.MemoryHandle;
import de.splatgames.aether.nodes.wasm.handle.TableHandle;
import de.splatgames.aether.nodes.wasm.handle.TagHandle;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.handle.WasmHandle;
import de.splatgames.aether.nodes.wasm.internal.DebugNames;
import org.jetbrains.annotations.NotNull;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Resolves builder-owned symbolic handles after kind-local import counts freeze.
 *
 * <p>The table is not thread-safe. Function, table, memory, global and tag indices are valid only after the caller has
 * frozen imports; data, element and type indices are stable when their declarations are added.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class HandleTable implements IndexResolver {

    /**
     * Builder identity accepted by this table.
     */
    private final long builderId;

    /**
     * Canonical type resolver.
     */
    @NotNull
    private final TypeRegistry types;

    /**
     * Declaration entry by cross-kind builder-local serial.
     */
    @NotNull
    private final Map<Integer, Object> entries = new HashMap<>();

    /**
     * Import counts by external kind.
     */
    @NotNull
    private final Map<ModuleEntries.ExternKind, Integer> importCounts = zeroCounts();

    /**
     * Definition counts by external kind.
     */
    @NotNull
    private final Map<ModuleEntries.ExternKind, Integer> definedCounts = zeroCounts();

    /**
     * Creates an empty resolver for one module builder.
     *
     * @param builderId accepted builder identity
     * @param types canonical type registry
     * @throws NullPointerException if {@code types} is {@code null}
     */
    HandleTable(final long builderId, @NotNull final TypeRegistry types) {
        this.builderId = builderId;
        this.types = Objects.requireNonNull(types, "types");
    }

    /**
     * Registers one function entry.
     *
     * @param entry function entry to register
     * @throws NullPointerException if {@code entry} is {@code null}
     */
    void add(@NotNull final ModuleEntries.Function entry) {
        Objects.requireNonNull(entry, "entry");
        addImportable(entry.handle(), entry);
    }

    /**
     * Registers one table entry.
     *
     * @param entry table entry to register
     * @throws NullPointerException if {@code entry} is {@code null}
     */
    void add(@NotNull final ModuleEntries.Table entry) {
        Objects.requireNonNull(entry, "entry");
        addImportable(entry.handle(), entry);
    }

    /**
     * Registers one memory entry.
     *
     * @param entry memory entry to register
     * @throws NullPointerException if {@code entry} is {@code null}
     */
    void add(@NotNull final ModuleEntries.Memory entry) {
        Objects.requireNonNull(entry, "entry");
        addImportable(entry.handle(), entry);
    }

    /**
     * Registers one global entry.
     *
     * @param entry global entry to register
     * @throws NullPointerException if {@code entry} is {@code null}
     */
    void add(@NotNull final ModuleEntries.Global entry) {
        Objects.requireNonNull(entry, "entry");
        addImportable(entry.handle(), entry);
    }

    /**
     * Registers one tag entry.
     *
     * @param entry tag entry to register
     * @throws NullPointerException if {@code entry} is {@code null}
     */
    void add(@NotNull final ModuleEntries.Tag entry) {
        Objects.requireNonNull(entry, "entry");
        addImportable(entry.handle(), entry);
    }

    /**
     * Registers one data segment.
     *
     * @param entry data entry to register
     * @throws NullPointerException if {@code entry} is {@code null}
     */
    void add(@NotNull final ModuleEntries.Data entry) {
        Objects.requireNonNull(entry, "entry");
        put(entry.handle().builderId(), entry.handle().serial(), entry);
    }

    /**
     * Registers one user element segment.
     *
     * @param entry element entry with a non-null symbolic handle
     * @throws NullPointerException if {@code entry} or its handle is {@code null}
     */
    void add(@NotNull final ModuleEntries.Elem entry) {
        Objects.requireNonNull(entry, "entry");
        final ElemHandle handle = Objects.requireNonNull(entry.handle(), "entry.handle");
        put(handle.builderId(), handle.serial(), entry);
    }

    /**
     * Resolves a function entry.
     *
     * @param handle symbolic function handle
     * @return its declaration entry
     * @throws NullPointerException if {@code handle} is {@code null}
     */
    @NotNull
    ModuleEntries.Function function(@NotNull final FuncHandle handle) {
        Objects.requireNonNull(handle, "handle");
        requireOwnership(handle.builderId(), "function", handle.debugName());
        final Object entry = this.entries.get(handle.serial());
        if (!(entry instanceof final ModuleEntries.Function function)) {
            throw undeclared("function", handle.debugName());
        }
        return function;
    }

    /**
     * Resolves a table entry.
     *
     * @param handle symbolic table handle
     * @return its declaration entry
     * @throws NullPointerException if {@code handle} is {@code null}
     */
    @NotNull
    ModuleEntries.Table table(@NotNull final TableHandle handle) {
        Objects.requireNonNull(handle, "handle");
        requireOwnership(handle.builderId(), "table", handle.debugName());
        final Object entry = this.entries.get(handle.serial());
        if (!(entry instanceof final ModuleEntries.Table table)) {
            throw undeclared("table", handle.debugName());
        }
        return table;
    }

    /**
     * Resolves a memory entry.
     *
     * @param handle symbolic memory handle
     * @return its declaration entry
     * @throws NullPointerException if {@code handle} is {@code null}
     */
    @NotNull
    ModuleEntries.Memory memory(@NotNull final MemoryHandle handle) {
        Objects.requireNonNull(handle, "handle");
        requireOwnership(handle.builderId(), "memory", handle.debugName());
        final Object entry = this.entries.get(handle.serial());
        if (!(entry instanceof final ModuleEntries.Memory memory)) {
            throw undeclared("memory", handle.debugName());
        }
        return memory;
    }

    /**
     * Resolves a global entry.
     *
     * @param handle symbolic global handle
     * @return its declaration entry
     * @throws NullPointerException if {@code handle} is {@code null}
     */
    @NotNull
    ModuleEntries.Global global(@NotNull final GlobalHandle handle) {
        Objects.requireNonNull(handle, "handle");
        requireOwnership(handle.builderId(), "global", handle.debugName());
        final Object entry = this.entries.get(handle.serial());
        if (!(entry instanceof final ModuleEntries.Global global)) {
            throw undeclared("global", handle.debugName());
        }
        return global;
    }

    /**
     * Resolves a tag entry.
     *
     * @param handle symbolic tag handle
     * @return its declaration entry
     * @throws NullPointerException if {@code handle} is {@code null}
     */
    @NotNull
    ModuleEntries.Tag tag(@NotNull final TagHandle handle) {
        Objects.requireNonNull(handle, "handle");
        requireOwnership(handle.builderId(), "tag", handle.debugName());
        final Object entry = this.entries.get(handle.serial());
        if (!(entry instanceof final ModuleEntries.Tag tag)) {
            throw undeclared("tag", handle.debugName());
        }
        return tag;
    }

    /**
     * Resolves a data-segment entry.
     *
     * @param handle symbolic data handle
     * @return its declaration entry
     * @throws NullPointerException if {@code handle} is {@code null}
     */
    @NotNull
    ModuleEntries.Data data(@NotNull final DataHandle handle) {
        Objects.requireNonNull(handle, "handle");
        requireOwnership(handle.builderId(), "data segment", handle.debugName());
        final Object entry = this.entries.get(handle.serial());
        if (!(entry instanceof final ModuleEntries.Data data)) {
            throw undeclared("data segment", handle.debugName());
        }
        return data;
    }

    /**
     * Resolves an element-segment entry.
     *
     * @param handle symbolic element handle
     * @return its declaration entry
     * @throws NullPointerException if {@code handle} is {@code null}
     */
    @NotNull
    ModuleEntries.Elem elem(@NotNull final ElemHandle handle) {
        Objects.requireNonNull(handle, "handle");
        requireOwnership(handle.builderId(), "element segment", handle.debugName());
        final Object entry = this.entries.get(handle.serial());
        if (!(entry instanceof final ModuleEntries.Elem element)) {
            throw undeclared("element segment", handle.debugName());
        }
        return element;
    }

    /**
     * Returns imports of one external kind.
     *
     * @param kind external kind
     * @return current import count
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    int importCount(@NotNull final ModuleEntries.ExternKind kind) {
        return this.importCounts.get(Objects.requireNonNull(kind, "kind"));
    }

    /**
     * Returns definitions of one external kind.
     *
     * @param kind external kind
     * @return current definition count
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    int definedCount(@NotNull final ModuleEntries.ExternKind kind) {
        return this.definedCounts.get(Objects.requireNonNull(kind, "kind"));
    }

    /**
     * Returns a function's final index.
     *
     * @param handle function handle
     * @return final function index
     */
    @Override
    public int functionIndex(@NotNull final FuncHandle handle) {
        return externalIndex(function(handle));
    }

    /**
     * Returns a table's final index.
     *
     * @param handle table handle
     * @return final table index
     */
    @Override
    public int tableIndex(@NotNull final TableHandle handle) {
        return externalIndex(table(handle));
    }

    /**
     * Returns a memory's final index.
     *
     * @param handle memory handle
     * @return final memory index
     */
    @Override
    public int memoryIndex(@NotNull final MemoryHandle handle) {
        return externalIndex(memory(handle));
    }

    /**
     * Returns a global's final index.
     *
     * @param handle global handle
     * @return final global index
     */
    @Override
    public int globalIndex(@NotNull final GlobalHandle handle) {
        return externalIndex(global(handle));
    }

    /**
     * Returns a tag's final index.
     *
     * @param handle tag handle
     * @return final tag index
     */
    @Override
    public int tagIndex(@NotNull final TagHandle handle) {
        return externalIndex(tag(handle));
    }

    /**
     * Returns a canonical type index.
     *
     * @param handle type handle
     * @return canonical type index
     */
    @Override
    public int typeIndex(@NotNull final TypeHandle handle) {
        return this.types.typeIndex(handle);
    }

    /**
     * Returns a data-segment ordinal.
     *
     * @param handle data handle
     * @return segment ordinal
     */
    @Override
    public int dataIndex(@NotNull final DataHandle handle) {
        return data(handle).ordinal();
    }

    /**
     * Returns an element-segment ordinal.
     *
     * @param handle element handle
     * @return segment ordinal
     */
    @Override
    public int elemIndex(@NotNull final ElemHandle handle) {
        return elem(handle).ordinal();
    }

    /**
     * Registers one importable and updates its kind count.
     *
     * @param handle symbolic handle
     * @param entry importable entry
     */
    private void addImportable(@NotNull final WasmHandle handle,
            @NotNull final ModuleEntries.Importable entry) {
        final long owner = builderId(handle);
        final int serial = serial(handle);
        put(owner, serial, entry);
        final Map<ModuleEntries.ExternKind, Integer> counts = entry.importName() == null
                ? this.definedCounts
                : this.importCounts;
        counts.put(entry.kind(), counts.get(entry.kind()) + 1);
    }

    /**
     * Stores one serial after checking ownership and duplicate registration.
     *
     * @param owner handle builder identity
     * @param serial handle serial
     * @param entry declaration entry
     */
    private void put(final long owner, final int serial, @NotNull final Object entry) {
        if (owner != this.builderId) {
            throw WasmBuildException.of("a declaration entry belongs to another WasmModuleBuilder");
        }
        if (this.entries.putIfAbsent(serial, entry) != null) {
            throw WasmBuildException.of("handle serial " + serial + " is already declared in this module");
        }
    }

    /**
     * Computes one imported or defined external index.
     *
     * @param entry resolved importable entry
     * @return final index in its external index space
     */
    private int externalIndex(@NotNull final ModuleEntries.Importable entry) {
        return entry.importName() == null
                ? this.importCounts.get(entry.kind()) + entry.ordinal()
                : entry.ordinal();
    }

    /**
     * Rejects a foreign handle with a kind-specific message.
     *
     * @param owner handle builder identity
     * @param kind diagnostic kind word
     * @param name arbitrary debug name
     */
    private void requireOwnership(final long owner, @NotNull final String kind, @NotNull final String name) {
        if (owner != this.builderId) {
            throw WasmBuildException.of(
                    kind + " " + DebugNames.render(name) + " belongs to another WasmModuleBuilder");
        }
    }

    /**
     * Creates an undeclared-handle failure.
     *
     * @param kind diagnostic kind word
     * @param name arbitrary debug name
     * @return the build failure
     */
    @NotNull
    private static WasmBuildException undeclared(@NotNull final String kind, @NotNull final String name) {
        return WasmBuildException.of(
                kind + " " + DebugNames.render(name) + " is not declared in this module");
    }

    /**
     * Returns a package handle's owner identity.
     *
     * @param handle handle of a known concrete kind
     * @return builder identity
     * @throws IllegalArgumentException if {@code handle} has an unsupported implementation
     */
    private static long builderId(@NotNull final WasmHandle handle) {
        return switch (handle) {
            case final FuncHandle function -> function.builderId();
            case final TableHandle table -> table.builderId();
            case final MemoryHandle memory -> memory.builderId();
            case final GlobalHandle global -> global.builderId();
            case final TagHandle tag -> tag.builderId();
            case final DataHandle data -> data.builderId();
            case final ElemHandle element -> element.builderId();
            case final TypeHandle type -> type.builderId();
            default -> throw new IllegalArgumentException("unsupported handle implementation: " + handle.getClass());
        };
    }

    /**
     * Returns a package handle's serial.
     *
     * @param handle handle of a known concrete kind
     * @return builder-local serial
     * @throws IllegalArgumentException if {@code handle} has an unsupported implementation
     */
    private static int serial(@NotNull final WasmHandle handle) {
        return switch (handle) {
            case final FuncHandle function -> function.serial();
            case final TableHandle table -> table.serial();
            case final MemoryHandle memory -> memory.serial();
            case final GlobalHandle global -> global.serial();
            case final TagHandle tag -> tag.serial();
            case final DataHandle data -> data.serial();
            case final ElemHandle element -> element.serial();
            case final TypeHandle type -> type.serial();
            default -> throw new IllegalArgumentException("unsupported handle implementation: " + handle.getClass());
        };
    }

    /**
     * Creates zero entries for every external kind.
     *
     * @return mutable enum map initialized to zero
     */
    @NotNull
    private static Map<ModuleEntries.ExternKind, Integer> zeroCounts() {
        final Map<ModuleEntries.ExternKind, Integer> result = new EnumMap<>(ModuleEntries.ExternKind.class);
        for (final ModuleEntries.ExternKind kind : ModuleEntries.ExternKind.values()) {
            result.put(kind, 0);
        }
        return result;
    }
}
