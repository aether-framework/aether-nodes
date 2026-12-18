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

import de.splatgames.aether.nodes.wasm.binary.CustomPlacement;
import de.splatgames.aether.nodes.wasm.handle.DataHandle;
import de.splatgames.aether.nodes.wasm.handle.ElemHandle;
import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import de.splatgames.aether.nodes.wasm.handle.GlobalHandle;
import de.splatgames.aether.nodes.wasm.handle.MemoryHandle;
import de.splatgames.aether.nodes.wasm.handle.TableHandle;
import de.splatgames.aether.nodes.wasm.handle.TagHandle;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.handle.WasmHandle;
import de.splatgames.aether.nodes.wasm.internal.body.ConstExpr;
import de.splatgames.aether.nodes.wasm.internal.body.EncodedBody;
import de.splatgames.aether.nodes.wasm.type.RefType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Names the identity-based declaration entries retained by a module under construction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ModuleEntries {

    /**
     * Prevents construction of the entry namespace.
     */
    private ModuleEntries() {
    }

    /**
     * Identifies an external-index-space kind and its binary descriptor code.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum ExternKind {
        /**
         * Function index space and descriptor.
         */
        FUNCTION(0x00),
        /**
         * Table index space and descriptor.
         */
        TABLE(0x01),
        /**
         * Memory index space and descriptor.
         */
        MEMORY(0x02),
        /**
         * Global index space and descriptor.
         */
        GLOBAL(0x03),
        /**
         * Exception-tag index space and descriptor.
         */
        TAG(0x04);

        /**
         * Binary descriptor code.
         */
        private final int code;

        /**
         * Creates one kind.
         *
         * @param code binary descriptor code
         */
        ExternKind(final int code) {
            this.code = code;
        }

        /**
         * Returns the binary descriptor code.
         *
         * @return the unsigned byte value
         */
        public int code() {
            return this.code;
        }
    }

    /**
     * Stores an already validated import module and field name.
     *
     * @param module import module name
     * @param name import field name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ImportName(@NotNull String module, @NotNull String name) {

        /**
         * Requires both import-name components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ImportName {
            Objects.requireNonNull(module, "module");
            Objects.requireNonNull(name, "name");
        }
    }

    /**
     * Common contract for declarations that may be imported or module-defined.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public sealed interface Importable permits Function, Table, Memory, Global, Tag {

        /**
         * Returns the optional import name.
         *
         * @return import name, or {@code null} for a definition
         */
        @Nullable
        ImportName importName();

        /**
         * Returns the external kind.
         *
         * @return declaration kind
         */
        @NotNull
        ExternKind kind();

        /**
         * Returns the import or definition ordinal within this kind.
         *
         * @return non-negative kind-local ordinal
         */
        int ordinal();
    }

    /**
     * Tracks a function declaration and its deferred body state.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Function implements Importable {

        /**
         * Symbolic function identity.
         */
        @NotNull
        private final FuncHandle handle;
        /**
         * Canonical function type.
         */
        @NotNull
        private final TypeHandle type;
        /**
         * Optional import name.
         */
        @Nullable
        private final ImportName importName;
        /**
         * Kind-local import or definition ordinal.
         */
        private final int ordinal;
        /**
         * Mutable body lifecycle guarded by module state.
         */
        @NotNull
        private BodyState state;
        /**
         * Finished body when state is done for a definition.
         */
        @Nullable
        private EncodedBody body;

        /**
         * Creates an imported or defined function entry.
         *
         * @param handle symbolic function handle
         * @param type canonical function type handle
         * @param importName import name, or {@code null} for a definition
         * @param ordinal kind-local import or definition ordinal
         * @throws NullPointerException if a required argument is {@code null}
         */
        public Function(@NotNull final FuncHandle handle,
                @NotNull final TypeHandle type,
                @Nullable final ImportName importName,
                final int ordinal) {
            this.handle = Objects.requireNonNull(handle, "handle");
            this.type = Objects.requireNonNull(type, "type");
            this.importName = importName;
            this.ordinal = ordinal;
            this.state = importName == null ? BodyState.PENDING : BodyState.DONE;
        }

        /**
         * Returns symbolic function handle.
         *
         * @return symbolic function handle
         */
        @NotNull
        public FuncHandle handle() {
            return this.handle;
        }

        /**
         * Returns canonical function type handle.
         *
         * @return canonical function type handle
         */
        @NotNull
        public TypeHandle type() {
            return this.type;
        }

        /**
         * Returns import name, or {@code null}.
         *
         * @return import name, or {@code null}
         */
        @Nullable
        @Override
        public ImportName importName() {
            return this.importName;
        }

        /**
         * Returns {@link ExternKind#FUNCTION}.
         *
         * @return {@link ExternKind#FUNCTION}
         */
        @NotNull
        @Override
        public ExternKind kind() {
            return ExternKind.FUNCTION;
        }

        /**
         * Returns kind-local ordinal.
         *
         * @return kind-local ordinal
         */
        @Override
        public int ordinal() {
            return this.ordinal;
        }

        /**
         * Returns current mutable body state.
         *
         * @return current mutable body state
         */
        @NotNull
        BodyState state() {
            return this.state;
        }

        /**
         * Updates the body lifecycle while the module lock is held.
         *
         * @param state new lifecycle state
         * @throws NullPointerException if {@code state} is {@code null}
         */
        void state(@NotNull final BodyState state) {
            this.state = Objects.requireNonNull(state, "state");
        }

        /**
         * Returns finished body, or {@code null}.
         *
         * @return finished body, or {@code null}
         */
        @Nullable
        EncodedBody body() {
            return this.body;
        }

        /**
         * Stores a finished body while the module lock is held.
         *
         * @param body finished body
         * @throws NullPointerException if {@code body} is {@code null}
         */
        void body(@NotNull final EncodedBody body) {
            this.body = Objects.requireNonNull(body, "body");
        }
    }

    /**
     * Tracks a table declaration and optional initializer expression.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Table implements Importable {

        /**
         * Symbolic table identity.
         */
        @NotNull
        private final TableHandle handle;
        /**
         * Optional import name.
         */
        @Nullable
        private final ImportName importName;
        /**
         * Kind-local ordinal.
         */
        private final int ordinal;
        /**
         * Optional table initializer.
         */
        @Nullable
        private final ConstExpr init;

        /**
         * Creates a table entry.
         *
         * @param handle symbolic table handle
         * @param importName import name, or {@code null}
         * @param ordinal kind-local ordinal
         * @param init table initializer, or {@code null}
         * @throws NullPointerException if {@code handle} is {@code null}
         */
        public Table(@NotNull final TableHandle handle,
                @Nullable final ImportName importName,
                final int ordinal,
                @Nullable final ConstExpr init) {
            this.handle = Objects.requireNonNull(handle, "handle");
            this.importName = importName;
            this.ordinal = ordinal;
            this.init = init;
        }

        /**
         * Returns symbolic table handle.
         *
         * @return symbolic table handle
         */
        @NotNull
        public TableHandle handle() {
            return this.handle;
        }

        /**
         * Returns import name, or {@code null}.
         *
         * @return import name, or {@code null}
         */
        @Nullable
        @Override
        public ImportName importName() {
            return this.importName;
        }

        /**
         * Returns {@link ExternKind#TABLE}.
         *
         * @return {@link ExternKind#TABLE}
         */
        @NotNull
        @Override
        public ExternKind kind() {
            return ExternKind.TABLE;
        }

        /**
         * Returns kind-local ordinal.
         *
         * @return kind-local ordinal
         */
        @Override
        public int ordinal() {
            return this.ordinal;
        }

        /**
         * Returns initializer, or {@code null}.
         *
         * @return initializer, or {@code null}
         */
        @Nullable
        public ConstExpr init() {
            return this.init;
        }
    }

    /**
     * Tracks a memory declaration.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Memory implements Importable {

        /**
         * Symbolic memory identity.
         */
        @NotNull
        private final MemoryHandle handle;
        /**
         * Optional import name.
         */
        @Nullable
        private final ImportName importName;
        /**
         * Kind-local ordinal.
         */
        private final int ordinal;

        /**
         * Creates a memory entry.
         *
         * @param handle symbolic memory handle
         * @param importName import name, or {@code null}
         * @param ordinal kind-local ordinal
         * @throws NullPointerException if {@code handle} is {@code null}
         */
        public Memory(@NotNull final MemoryHandle handle,
                @Nullable final ImportName importName,
                final int ordinal) {
            this.handle = Objects.requireNonNull(handle, "handle");
            this.importName = importName;
            this.ordinal = ordinal;
        }

        /**
         * Returns symbolic memory handle.
         *
         * @return symbolic memory handle
         */
        @NotNull
        public MemoryHandle handle() {
            return this.handle;
        }

        /**
         * Returns import name, or {@code null}.
         *
         * @return import name, or {@code null}
         */
        @Nullable
        @Override
        public ImportName importName() {
            return this.importName;
        }

        /**
         * Returns {@link ExternKind#MEMORY}.
         *
         * @return {@link ExternKind#MEMORY}
         */
        @NotNull
        @Override
        public ExternKind kind() {
            return ExternKind.MEMORY;
        }

        /**
         * Returns kind-local ordinal.
         *
         * @return kind-local ordinal
         */
        @Override
        public int ordinal() {
            return this.ordinal;
        }
    }

    /**
     * Tracks a global declaration and its initializer.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Global implements Importable {

        /**
         * Symbolic global identity.
         */
        @NotNull
        private final GlobalHandle handle;
        /**
         * Optional import name.
         */
        @Nullable
        private final ImportName importName;
        /**
         * Kind-local ordinal.
         */
        private final int ordinal;
        /**
         * Definition initializer, absent only for imports.
         */
        @Nullable
        private final ConstExpr init;

        /**
         * Creates a global entry.
         *
         * @param handle symbolic global handle
         * @param importName import name, or {@code null}
         * @param ordinal kind-local ordinal
         * @param init definition initializer, or {@code null} for an import
         * @throws NullPointerException if {@code handle} is {@code null}
         */
        public Global(@NotNull final GlobalHandle handle,
                @Nullable final ImportName importName,
                final int ordinal,
                @Nullable final ConstExpr init) {
            this.handle = Objects.requireNonNull(handle, "handle");
            this.importName = importName;
            this.ordinal = ordinal;
            this.init = init;
        }

        /**
         * Returns symbolic global handle.
         *
         * @return symbolic global handle
         */
        @NotNull
        public GlobalHandle handle() {
            return this.handle;
        }

        /**
         * Returns import name, or {@code null}.
         *
         * @return import name, or {@code null}
         */
        @Nullable
        @Override
        public ImportName importName() {
            return this.importName;
        }

        /**
         * Returns {@link ExternKind#GLOBAL}.
         *
         * @return {@link ExternKind#GLOBAL}
         */
        @NotNull
        @Override
        public ExternKind kind() {
            return ExternKind.GLOBAL;
        }

        /**
         * Returns kind-local ordinal.
         *
         * @return kind-local ordinal
         */
        @Override
        public int ordinal() {
            return this.ordinal;
        }

        /**
         * Returns definition initializer, or {@code null}.
         *
         * @return definition initializer, or {@code null}
         */
        @Nullable
        public ConstExpr init() {
            return this.init;
        }
    }

    /**
     * Tracks an exception-tag declaration and canonical function type.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Tag implements Importable {

        /**
         * Symbolic tag identity.
         */
        @NotNull
        private final TagHandle handle;
        /**
         * Canonical function type.
         */
        @NotNull
        private final TypeHandle type;
        /**
         * Optional import name.
         */
        @Nullable
        private final ImportName importName;
        /**
         * Kind-local ordinal.
         */
        private final int ordinal;

        /**
         * Creates a tag entry.
         *
         * @param handle symbolic tag handle
         * @param type canonical function type handle
         * @param importName import name, or {@code null}
         * @param ordinal kind-local ordinal
         * @throws NullPointerException if {@code handle} or {@code type} is {@code null}
         */
        public Tag(@NotNull final TagHandle handle,
                @NotNull final TypeHandle type,
                @Nullable final ImportName importName,
                final int ordinal) {
            this.handle = Objects.requireNonNull(handle, "handle");
            this.type = Objects.requireNonNull(type, "type");
            this.importName = importName;
            this.ordinal = ordinal;
        }

        /**
         * Returns symbolic tag handle.
         *
         * @return symbolic tag handle
         */
        @NotNull
        public TagHandle handle() {
            return this.handle;
        }

        /**
         * Returns canonical function type handle.
         *
         * @return canonical function type handle
         */
        @NotNull
        public TypeHandle type() {
            return this.type;
        }

        /**
         * Returns import name, or {@code null}.
         *
         * @return import name, or {@code null}
         */
        @Nullable
        @Override
        public ImportName importName() {
            return this.importName;
        }

        /**
         * Returns {@link ExternKind#TAG}.
         *
         * @return {@link ExternKind#TAG}
         */
        @NotNull
        @Override
        public ExternKind kind() {
            return ExternKind.TAG;
        }

        /**
         * Returns kind-local ordinal.
         *
         * @return kind-local ordinal
         */
        @Override
        public int ordinal() {
            return this.ordinal;
        }
    }

    /**
     * Tracks one active or passive data segment.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Data {

        /**
         * Symbolic segment identity.
         */
        @NotNull
        private final DataHandle handle;
        /**
         * Segment ordinal.
         */
        private final int ordinal;
        /**
         * Active target memory, or {@code null} for passive.
         */
        @Nullable
        private final MemoryHandle memory;
        /**
         * Active offset, or {@code null} for passive.
         */
        @Nullable
        private final ConstExpr offset;
        /**
         * Owned data bytes.
         */
        private final byte @NotNull [] bytes;

        /**
         * Creates a data segment and copies its bytes.
         *
         * @param handle symbolic segment handle
         * @param ordinal segment ordinal
         * @param memory active target memory, or {@code null}
         * @param offset active offset, or {@code null}
         * @param bytes segment bytes
         * @throws NullPointerException if {@code handle} or {@code bytes} is {@code null}
         * @throws IllegalArgumentException if exactly one of {@code memory} and {@code offset} is {@code null}
         */
        public Data(@NotNull final DataHandle handle,
                final int ordinal,
                @Nullable final MemoryHandle memory,
                @Nullable final ConstExpr offset,
                @NotNull final byte @NotNull [] bytes) {
            this.handle = Objects.requireNonNull(handle, "handle");
            if ((memory == null) != (offset == null)) {
                throw new IllegalArgumentException("data segment memory and offset must both be present or absent");
            }
            this.ordinal = ordinal;
            this.memory = memory;
            this.offset = offset;
            this.bytes = bytes.clone();
        }

        /**
         * Returns symbolic data handle.
         *
         * @return symbolic data handle
         */
        @NotNull
        public DataHandle handle() {
            return this.handle;
        }

        /**
         * Returns segment ordinal.
         *
         * @return segment ordinal
         */
        int ordinal() {
            return this.ordinal;
        }

        /**
         * Returns active target memory, or {@code null}.
         *
         * @return active target memory, or {@code null}
         */
        @Nullable
        public MemoryHandle memory() {
            return this.memory;
        }

        /**
         * Returns active offset, or {@code null}.
         *
         * @return active offset, or {@code null}
         */
        @Nullable
        public ConstExpr offset() {
            return this.offset;
        }

        /**
         * Returns implementation-owned segment bytes.
         *
         * @return bytes that package callers must not modify
         */
        public byte @NotNull [] bytes() {
            return this.bytes;
        }
    }

    /**
     * Selects active, passive or declarative element-segment encoding.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum ElemMode {
        /**
         * Segment initializes a selected table.
         */
        ACTIVE,
        /**
         * Segment is available to table instructions.
         */
        PASSIVE,
        /**
         * Segment declares function references only.
         */
        DECLARATIVE
    }

    /**
     * Tracks one function-form or expression-form element segment.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Elem {

        /**
         * Symbolic identity, absent only for an automatic segment.
         */
        @Nullable
        private final ElemHandle handle;
        /**
         * Segment ordinal.
         */
        private final int ordinal;
        /**
         * Segment mode.
         */
        @NotNull
        private final ElemMode mode;
        /**
         * Active target table, or {@code null}.
         */
        @Nullable
        private final TableHandle table;
        /**
         * Active offset, or {@code null}.
         */
        @Nullable
        private final ConstExpr offset;
        /**
         * Segment element reference type.
         */
        @NotNull
        private final RefType type;
        /**
         * Function indices for function form, otherwise empty.
         */
        @NotNull
        private final List<FuncHandle> functions;
        /**
         * Expressions for expression form, otherwise empty.
         */
        @NotNull
        private final List<ConstExpr> items;
        /**
         * Whether this entry uses compact function-index form.
         */
        private final boolean functionForm;

        /**
         * Creates a function-index-form segment.
         *
         * @param handle symbolic handle, or {@code null} for an automatic segment
         * @param ordinal segment ordinal
         * @param mode segment mode
         * @param table active target table, or {@code null}
         * @param offset active offset, or {@code null}
         * @param type element reference type
         * @param functions function targets
         * @return the copied segment entry
         */
        @NotNull
        public static Elem functions(@Nullable final ElemHandle handle,
                final int ordinal,
                @NotNull final ElemMode mode,
                @Nullable final TableHandle table,
                @Nullable final ConstExpr offset,
                @NotNull final RefType type,
                @NotNull final List<FuncHandle> functions) {
            return new Elem(handle, ordinal, mode, table, offset, type, functions, List.of(), true);
        }

        /**
         * Creates an expression-form segment.
         *
         * @param handle symbolic handle
         * @param ordinal segment ordinal
         * @param mode segment mode
         * @param table active target table, or {@code null}
         * @param offset active offset, or {@code null}
         * @param type element reference type
         * @param items constant-expression items
         * @return the copied segment entry
         */
        @NotNull
        public static Elem items(@NotNull final ElemHandle handle,
                final int ordinal,
                @NotNull final ElemMode mode,
                @Nullable final TableHandle table,
                @Nullable final ConstExpr offset,
                @NotNull final RefType type,
                @NotNull final List<ConstExpr> items) {
            return new Elem(handle, ordinal, mode, table, offset, type, List.of(), items, false);
        }

        /**
         * Copies one element entry after validating its mode-dependent fields.
         *
         * @param handle symbolic handle, optionally absent for automatic function form
         * @param ordinal segment ordinal
         * @param mode segment mode
         * @param table active table
         * @param offset active offset
         * @param type element reference type
         * @param functions function targets
         * @param items expression items
         * @param functionForm selected representation
         * @throws NullPointerException if {@code mode}, {@code type}, a list or a list element is {@code null}
         * @throws IllegalArgumentException if mode-dependent fields or the selected representation are inconsistent
         */
        private Elem(@Nullable final ElemHandle handle,
                final int ordinal,
                @NotNull final ElemMode mode,
                @Nullable final TableHandle table,
                @Nullable final ConstExpr offset,
                @NotNull final RefType type,
                @NotNull final List<FuncHandle> functions,
                @NotNull final List<ConstExpr> items,
                final boolean functionForm) {
            this.handle = handle;
            this.ordinal = ordinal;
            this.mode = Objects.requireNonNull(mode, "mode");
            if (mode == ElemMode.ACTIVE ? table == null || offset == null : table != null || offset != null) {
                throw new IllegalArgumentException("element segment table and offset do not match its mode");
            }
            if (!functionForm && handle == null) {
                throw new NullPointerException("handle");
            }
            this.table = table;
            this.offset = offset;
            this.type = Objects.requireNonNull(type, "type");
            this.functions = List.copyOf(functions);
            this.items = List.copyOf(items);
            this.functionForm = functionForm;
        }

        /**
         * Returns symbolic handle, or {@code null}.
         *
         * @return symbolic handle, or {@code null}
         */
        @Nullable
        public ElemHandle handle() {
            return this.handle;
        }

        /**
         * Returns segment ordinal.
         *
         * @return segment ordinal
         */
        int ordinal() {
            return this.ordinal;
        }

        /**
         * Returns segment mode.
         *
         * @return segment mode
         */
        @NotNull
        public ElemMode mode() {
            return this.mode;
        }

        /**
         * Returns active target table, or {@code null}.
         *
         * @return active target table, or {@code null}
         */
        @Nullable
        public TableHandle table() {
            return this.table;
        }

        /**
         * Returns active offset, or {@code null}.
         *
         * @return active offset, or {@code null}
         */
        @Nullable
        public ConstExpr offset() {
            return this.offset;
        }

        /**
         * Returns element reference type.
         *
         * @return element reference type
         */
        @NotNull
        public RefType type() {
            return this.type;
        }

        /**
         * Returns immutable function targets, empty for expression form.
         *
         * @return immutable function targets, empty for expression form
         */
        @NotNull
        @Unmodifiable
        public List<FuncHandle> functions() {
            return this.functions;
        }

        /**
         * Returns immutable expression items, empty for function form.
         *
         * @return immutable expression items, empty for function form
         */
        @NotNull
        @Unmodifiable
        public List<ConstExpr> items() {
            return this.items;
        }

        /**
         * Returns whether compact function-index form is selected.
         *
         * @return whether compact function-index form is selected
         */
        public boolean functionForm() {
            return this.functionForm;
        }
    }

    /**
     * Stores one validated export name and symbolic target.
     *
     * @param name export name
     * @param kind external target kind
     * @param handle symbolic target
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Export(@NotNull String name, @NotNull ExternKind kind, @NotNull WasmHandle handle) {

        /**
         * Requires all export components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Export {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(handle, "handle");
        }
    }

    /**
     * Stores one custom section and its deterministic placement.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Custom {

        /**
         * Strict UTF-8 custom section name.
         */
        @NotNull
        private final String name;
        /**
         * Placement slot.
         */
        @NotNull
        private final CustomPlacement placement;
        /**
         * Owned custom payload.
         */
        private final byte @NotNull [] payload;

        /**
         * Creates a custom section and copies its payload.
         *
         * @param name custom section name
         * @param placement deterministic placement slot
         * @param payload section payload after the name
         * @throws NullPointerException if an argument is {@code null}
         */
        public Custom(@NotNull final String name,
                @NotNull final CustomPlacement placement,
                @NotNull final byte @NotNull [] payload) {
            this.name = Objects.requireNonNull(name, "name");
            this.placement = Objects.requireNonNull(placement, "placement");
            this.payload = payload.clone();
        }

        /**
         * Returns custom section name.
         *
         * @return custom section name
         */
        @NotNull
        public String name() {
            return this.name;
        }

        /**
         * Returns deterministic placement slot.
         *
         * @return deterministic placement slot
         */
        @NotNull
        public CustomPlacement placement() {
            return this.placement;
        }

        /**
         * Returns implementation-owned payload bytes.
         *
         * @return bytes that package callers must not modify
         */
        public byte @NotNull [] payload() {
            return this.payload;
        }
    }

    /**
     * Tracks deferred function-body lifecycle.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum BodyState {
        /**
         * No body callback has begun.
         */
        PENDING,
        /**
         * One callback currently owns encoding.
         */
        ENCODING,
        /**
         * An import or successfully encoded definition.
         */
        DONE,
        /**
         * A body callback failed.
         */
        FAILED
    }
}
