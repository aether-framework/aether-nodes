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

package de.splatgames.aether.nodes.wasm;

import de.splatgames.aether.nodes.wasm.binary.CustomPlacement;
import de.splatgames.aether.nodes.wasm.binary.DebugOptions;
import de.splatgames.aether.nodes.wasm.binary.WasmBinary;
import de.splatgames.aether.nodes.wasm.code.CodeBuilder;
import de.splatgames.aether.nodes.wasm.code.ConstExprBuilder;
import de.splatgames.aether.nodes.wasm.feature.WasmFeature;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.handle.DataHandle;
import de.splatgames.aether.nodes.wasm.handle.ElemHandle;
import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import de.splatgames.aether.nodes.wasm.handle.GlobalHandle;
import de.splatgames.aether.nodes.wasm.handle.MemoryHandle;
import de.splatgames.aether.nodes.wasm.handle.TableHandle;
import de.splatgames.aether.nodes.wasm.handle.TagHandle;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.internal.module.ModuleEntries;
import de.splatgames.aether.nodes.wasm.internal.module.ModuleState;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.GlobalType;
import de.splatgames.aether.nodes.wasm.type.MemoryType;
import de.splatgames.aether.nodes.wasm.type.RecGroupBuilder;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.TableType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Builds a checked WebAssembly 3.0 binary from symbolic declarations and callback-scoped encoders.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=wasmModuleBuilder :
 * final WasmModuleBuilder module = WasmModuleBuilder.create();
 * final GlobalHandle answer = module.global("answer",
 *         new GlobalType(NumType.I32, Mutability.CONST), init -> init.i32Const(42));
 * module.exportGlobal("answer", answer);
 * return HexFormat.ofDelimiter(" ").formatHex(module.build().bytes());
 * }
 * <!-- @formatter:on -->
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=wasmDeferredFunction :
 * final WasmModuleBuilder module = WasmModuleBuilder.create();
 * final DeferredFunction run = module.deferredFunction("run", FuncType.empty());
 * module.exportFunction("run", run.handle());
 * run.encode(code -> {
 *     code.newLocal(NumType.I32, "counter");
 *     code.mark(Span.of(0, 4, 9));
 * });
 * final WasmBinary binary = module.build();
 * final FunctionLayout layout = binary.functions().getFirst();
 * return binary.size() + " " + layout.bodyStart() + ".." + layout.bodyEnd() + " " + binary.spanAt(34);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Indices and freezing</h2>
 * Handles are builder-local identities. Imports precede definitions in each index space, while definitions retain their
 * declaration order. Function types are structurally interned. Imports remain open through declaration callbacks and
 * freeze when the first function body starts encoding; deferred declarations alone do not freeze them.
 *
 * <h2>Constant expressions</h2>
 * Constant-expression callbacks run immediately and exactly once on the calling thread. A table initializer may read
 * only imported immutable globals. Global, segment-offset and element-item expressions may also read earlier defined
 * immutable globals when garbage collection is enabled. Expressions are checked immediately and encoded after final
 * indices are known.
 *
 * <h2>Debug sections</h2>
 * {@link #debug(DebugOptions)} selects generated metadata without writing anything until {@link #build()}. User custom
 * sections retain their canonical placements and registration order. The final trailer follows user sections at
 * {@link CustomPlacement#LAST} in the order {@code name}, {@code producers}, {@code sourceMappingURL},
 * {@code build_id}, omitting unrequested or empty models. A declaration name containing an unpaired surrogate stays
 * available for diagnostics but is omitted from the generated name section. Instruction branch hints remain
 * independent: requested hints are emitted before code whenever {@link WasmFeature#BRANCH_HINTING} is enabled.
 *
 * <h2>Build</h2>
 * {@link #build()} spends the builder at entry, validates every body, emits standard and custom sections in canonical
 * order, synthesizes required declarative function references and a data-count section, and checks JavaScript API
 * limits. Limit excesses are {@code AN0760} warnings by default or {@code AN0761} errors after
 * {@link #limitsAsErrors(boolean)}.
 *
 * <h2>Thread safety</h2>
 * Module-level methods are confined to the thread that called {@code create}; violations throw
 * {@link WasmBuildException}. After facade null checks, each module-level operation checks whether build has started,
 * then verifies thread confinement before validating names and other declaration details. Different
 * {@link DeferredFunction}s may encode concurrently, and each body callback owns its {@link CodeBuilder} on the calling
 * thread. The finished {@link WasmBinary} is immutable and thread-safe.
 *
 * <h2>Defaults</h2>
 * {@link #create()} enables {@link WasmFeatures#wasm3()}, always interns function types and reports
 * implementation-limit excesses as warnings. The builder performs no global caching.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class WasmModuleBuilder {

    /**
     * Complete mutable implementation state.
     */
    @NotNull
    private final ModuleState state;

    /**
     * Creates a facade over fresh module state.
     *
     * @param features enabled feature profile
     */
    private WasmModuleBuilder(@NotNull final WasmFeatures features) {
        this.state = new ModuleState(features);
    }

    /**
     * Creates a WebAssembly 3.0 builder with implementation limits reported as warnings.
     *
     * @return a fresh builder with no shared cache or declarations
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static WasmModuleBuilder create() {
        return new WasmModuleBuilder(WasmFeatures.wasm3());
    }

    /**
     * Creates a builder with an explicit immutable feature profile and warning-level limits.
     *
     * @param features enabled features
     * @return a fresh builder with no shared cache or declarations
     * @throws NullPointerException if {@code features} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static WasmModuleBuilder create(@NotNull final WasmFeatures features) {
        return new WasmModuleBuilder(Objects.requireNonNull(features, "features"));
    }

    /**
     * Selects whether JavaScript API implementation-limit excesses fail the build.
     *
     * @param errors {@code true} for {@code AN0761} errors, {@code false} for {@code AN0760} warnings
     * @return this builder
     * @throws IllegalStateException if build already started
     * @throws WasmBuildException if called from a non-owner thread
     */
    @NotNull
    @Contract("_ -> this")
    public WasmModuleBuilder limitsAsErrors(final boolean errors) {
        this.state.limitsAsErrors(errors);
        return this;
    }

    /**
     * Replaces the debug and provenance sections selected for the eventual build.
     *
     * <p>The last call wins. A content-derived build id covers the complete final module with its sixteen identifier
     * bytes zeroed. An unconditional data-count section is available only with {@link WasmFeature#BULK_MEMORY}.
     *
     * @param options complete immutable debug selection
     * @return this builder
     * @throws NullPointerException if {@code options} is {@code null}
     * @throws IllegalStateException if build already started
     * @throws WasmBuildException if unconditional data count lacks bulk memory or a non-owner thread calls
     */
    @NotNull
    @Contract("_ -> this")
    public WasmModuleBuilder debug(@NotNull final DebugOptions options) {
        this.state.debug(options);
        return this;
    }

    /**
     * Imports a function at the next function-import index and interns its checked signature.
     *
     * @param module strict UTF-8 import module name
     * @param name strict UTF-8 import field name
     * @param type function signature
     * @return the symbolic imported function
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a name is invalid UTF-8 or a declared type is bottom
     * @throws IllegalStateException if build already started
     * @throws WasmBuildException if imports are frozen, a feature is disabled or the owner-thread rule is violated
     */
    @NotNull
    public FuncHandle importFunction(@NotNull final String module,
            @NotNull final String name,
            @NotNull final FuncType type) {
        return this.state.importFunction(
                Objects.requireNonNull(module, "module"), Objects.requireNonNull(name, "name"),
                Objects.requireNonNull(type, "type"));
    }

    /**
     * Imports a function using an existing committed defined function type.
     *
     * <p>The declaration retains the supplied type identity, including its recursion-group position. The type must be
     * owned by this builder, committed and a function composite.
     *
     * @param module strict UTF-8 import module name
     * @param name strict UTF-8 import field name
     * @param type committed function-type handle
     * @return the symbolic imported function
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a name contains an unpaired surrogate
     * @throws IllegalStateException if build already started
     * @throws WasmBuildException if imports are frozen, the type is foreign, open, undefined or not a function type, or
     *         the owner-thread rule is violated
     */
    @ApiStatus.Experimental
    @NotNull
    public FuncHandle importFunction(@NotNull final String module,
            @NotNull final String name,
            @NotNull final TypeHandle type) {
        return this.state.importFunction(
                Objects.requireNonNull(module, "module"), Objects.requireNonNull(name, "name"),
                Objects.requireNonNull(type, "type"));
    }

    /**
     * Imports a table at the next table-import index.
     *
     * <p>A 64-bit address type requires {@link WasmFeature#MEMORY64}; a second table requires
     * {@link WasmFeature#REFERENCE_TYPES}. Non-{@code funcref}, non-nullable, indexed and GC element types apply their
     * corresponding reference-type feature gates. Imported tables may have non-nullable element types without an
     * initializer.
     *
     * @param module strict UTF-8 import module name
     * @param name strict UTF-8 import field name
     * @param type checked table type and limits
     * @return the symbolic imported table
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a name contains an unpaired surrogate
     * @throws IllegalStateException if build already started
     * @throws WasmBuildException if imports are frozen, limits are invalid, a required feature is disabled, an indexed
     * type is foreign or undefined, or the owner-thread rule is violated
     */
    @NotNull
    public TableHandle importTable(@NotNull final String module,
            @NotNull final String name,
            @NotNull final TableType type) {
        return this.state.importTable(
                Objects.requireNonNull(module, "module"), Objects.requireNonNull(name, "name"),
                Objects.requireNonNull(type, "type"));
    }

    /**
     * Imports a memory at the next memory-import index.
     *
     * <p>A 64-bit memory requires {@link WasmFeature#MEMORY64}; a second memory requires
     * {@link WasmFeature#MULTI_MEMORY}. The minimum, optional maximum and address-width core bounds are checked before
     * registration.
     *
     * @param module strict UTF-8 import module name
     * @param name strict UTF-8 import field name
     * @param type checked memory limits
     * @return the symbolic imported memory
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a name contains an unpaired surrogate
     * @throws IllegalStateException if build already started
     * @throws WasmBuildException if imports are frozen, limits are invalid, a required feature is disabled, or the
     * owner-thread rule is violated
     */
    @NotNull
    public MemoryHandle importMemory(@NotNull final String module,
            @NotNull final String name,
            @NotNull final MemoryType type) {
        return this.state.importMemory(
                Objects.requireNonNull(module, "module"), Objects.requireNonNull(name, "name"),
                Objects.requireNonNull(type, "type"));
    }

    /**
     * Imports a global at the next global-import index.
     *
     * <p>The global value type applies SIMD and reference-type feature gates. A mutable import additionally requires
     * {@link WasmFeature#MUTABLE_GLOBALS}. Imported immutable globals are visible to every later constant expression.
     *
     * @param module strict UTF-8 import module name
     * @param name strict UTF-8 import field name
     * @param type checked global value type and mutability
     * @return the symbolic imported global
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a name contains an unpaired surrogate or the value type is bottom
     * @throws IllegalStateException if build already started
     * @throws WasmBuildException if imports are frozen, a required feature is disabled, an indexed type is foreign or
     * undefined, or the owner-thread rule is violated
     */
    @NotNull
    public GlobalHandle importGlobal(@NotNull final String module,
            @NotNull final String name,
            @NotNull final GlobalType type) {
        return this.state.importGlobal(
                Objects.requireNonNull(module, "module"), Objects.requireNonNull(name, "name"),
                Objects.requireNonNull(type, "type"));
    }

    /**
     * Imports a result-free exception tag and interns its function signature.
     *
     * <p>Tags require {@link WasmFeature#EXCEPTIONS}. Parameter value types apply their own feature gates; a tag type
     * with results is rejected.
     *
     * @param module strict UTF-8 import module name
     * @param name strict UTF-8 import field name
     * @param type result-free tag signature
     * @return the symbolic imported tag
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a name contains an unpaired surrogate or a type position is bottom
     * @throws IllegalStateException if build already started
     * @throws WasmBuildException if imports are frozen, the type has results, a required feature is disabled, a type
     * handle is foreign or undefined, or the owner-thread rule is violated
     */
    @NotNull
    public TagHandle importTag(@NotNull final String module,
            @NotNull final String name,
            @NotNull final FuncType type) {
        return this.state.importTag(
                Objects.requireNonNull(module, "module"), Objects.requireNonNull(name, "name"),
                Objects.requireNonNull(type, "type"));
    }

    /**
     * Interns a checked function type and returns its identity-stable symbolic handle.
     *
     * @param type function signature
     * @return the canonical handle for an equal type
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if a position is bottom
     * @throws IllegalStateException if build already started
     * @throws WasmBuildException if a feature, handle or owner-thread rule is violated
     */
    @NotNull
    public TypeHandle functionType(@NotNull final FuncType type) {
        return this.state.functionType(Objects.requireNonNull(type, "type"));
    }

    /**
     * Declares and canonically interns one callback-defined recursion group of function and aggregate types.
     *
     * <p>The callback first reserves positions and then defines each position exactly once. References may name any
     * position in the open group. A declared supertype must precede its subtype and obey the function, structure or
     * array variance rules specified by {@link RecGroupBuilder}. Structurally equal groups share canonical type
     * indices; returned builder-local handles remain distinct symbolic identities that resolve to those shared indices.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=wasmRecGroup :
     * final WasmModuleBuilder module = WasmModuleBuilder.create();
     * final List<TypeHandle> types = module.recGroup(group -> {
     *     final TypeHandle object = group.reserve("object");
     *     final TypeHandle vtable = group.reserve("vtable");
     *     final TypeHandle method = group.reserve("method");
     *     group.define(object, false, List.of(), new StructType(List.of(new FieldType(
     *             new StorageType.Value(new RefType(false, new HeapType.Indexed(vtable))), Mutability.CONST))));
     *     group.define(vtable, false, List.of(), new StructType(List.of(new FieldType(
     *             new StorageType.Value(new RefType(false, new HeapType.Indexed(method))), Mutability.CONST))));
     *     group.define(method, true, List.of(), FuncType.of(
     *             List.of(new RefType(false, new HeapType.Indexed(object))), List.of(NumType.I32)));
     * });
     * final TypeHandle object = types.get(0);
     * final TypeHandle vtable = types.get(1);
     * final TypeHandle method = types.get(2);
     * final FuncHandle implementation = module.function(
     *         "impl", method, code -> code.localGet(code.param(0)).drop().i32Const(7));
     * final RefType vtableReference = new RefType(false, new HeapType.Indexed(vtable));
     * final GlobalHandle vtableGlobal = module.global(
     *         "vtable", new GlobalType(vtableReference, Mutability.CONST),
     *         init -> init.refFunc(implementation).structNew(vtable));
     * final FuncHandle dispatch = module.function(
     *         "dispatch", FuncType.of(List.of(), List.of(NumType.I32)),
     *         code -> code.globalGet(vtableGlobal).structNew(object)
     *                 .globalGet(vtableGlobal).structGet(vtable, 0).callRef(method));
     * module.exportFunction("dispatch", dispatch);
     * return Integer.toString(module.build().size());
     * }
     * <!-- @formatter:on -->
     *
     * @param group callback run immediately and exactly once on the calling owner thread
     * @return reserved handles in group order, with canonical aliases where structurally equal
     * @throws NullPointerException if {@code group} is {@code null}
     * @throws IllegalStateException if build started or the group callback is reused after return
     * @throws WasmBuildException if GC is disabled, a definition is invalid or the owner-thread rule is violated
     */
    @ApiStatus.Experimental
    @NotNull
    @Unmodifiable
    public List<TypeHandle> recGroup(@NotNull final Consumer<RecGroupBuilder> group) {
        return this.state.recGroup(Objects.requireNonNull(group, "group"));
    }

    /**
     * Declares a function and runs its body callback immediately and exactly once on the owner thread.
     *
     * @param debugName arbitrary diagnostic name
     * @param type checked function signature
     * @param body body callback
     * @return a definition handle indexed after all function imports
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a type position is bottom
     * @throws IllegalStateException if build started
     * @throws WasmBuildException if checking, encoding or the owner-thread rule fails
     */
    @NotNull
    public FuncHandle function(@NotNull final String debugName,
            @NotNull final FuncType type,
            @NotNull final Consumer<CodeBuilder> body) {
        return this.state.function(
                Objects.requireNonNull(debugName, "debugName"), Objects.requireNonNull(type, "type"),
                Objects.requireNonNull(body, "body"));
    }

    /**
     * Declares a function with an existing committed defined function type and encodes its body immediately.
     *
     * <p>The function retains the supplied type identity, including its recursion-group position. This permits typed
     * function references to match aggregate fields that name a method type in the same recursion group.
     *
     * @param debugName arbitrary diagnostic name
     * @param type committed function-type handle
     * @param body body callback
     * @return a definition handle indexed after all function imports
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if build started
     * @throws WasmBuildException if the type is foreign, open, undefined or not a function type, checking or encoding
     *         fails, or the owner-thread rule is violated
     */
    @ApiStatus.Experimental
    @NotNull
    public FuncHandle function(@NotNull final String debugName,
            @NotNull final TypeHandle type,
            @NotNull final Consumer<CodeBuilder> body) {
        return this.state.function(
                Objects.requireNonNull(debugName, "debugName"), Objects.requireNonNull(type, "type"),
                Objects.requireNonNull(body, "body"));
    }

    /**
     * Declares a function now and returns an exactly-once, cross-thread body capability.
     *
     * @param debugName arbitrary diagnostic name
     * @param type checked function signature
     * @return deferred function indexed after all function imports
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if build already started
     * @throws WasmBuildException if type checking or the owner-thread rule fails
     */
    @NotNull
    public DeferredFunction deferredFunction(@NotNull final String debugName,
            @NotNull final FuncType type) {
        return this.state.deferredFunction(
                Objects.requireNonNull(debugName, "debugName"), Objects.requireNonNull(type, "type"));
    }

    /**
     * Declares a typed function now and returns an exactly-once, cross-thread body capability.
     *
     * <p>The declaration retains the supplied recursion-group type identity. The handle must be owned by this builder,
     * committed and a function composite.
     *
     * @param debugName arbitrary diagnostic name
     * @param type committed function-type handle
     * @return deferred function indexed after all function imports
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if build already started
     * @throws WasmBuildException if the type is foreign, open, undefined or not a function type, or the owner-thread
     *         rule is violated
     */
    @ApiStatus.Experimental
    @NotNull
    public DeferredFunction deferredFunction(@NotNull final String debugName,
            @NotNull final TypeHandle type) {
        return this.state.deferredFunction(
                Objects.requireNonNull(debugName, "debugName"), Objects.requireNonNull(type, "type"));
    }

    /**
     * Declares a table whose default initializer is the null reference.
     *
     * <p>The element type must be nullable. A 64-bit address type requires {@link WasmFeature#MEMORY64}; a second table
     * and non-{@code funcref} element types require {@link WasmFeature#REFERENCE_TYPES}. Further reference-type
     * features are checked from the element type. The returned table is indexed after all table imports and earlier
     * definitions.
     *
     * @param debugName arbitrary diagnostic name
     * @param type checked table type and limits
     * @return the symbolic defined table
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if build already started
     * @throws WasmBuildException if the type is non-nullable, limits are invalid, a required feature is disabled, an
     * indexed type is foreign or undefined, or the owner-thread rule is violated
     */
    @NotNull
    public TableHandle table(@NotNull final String debugName, @NotNull final TableType type) {
        return this.state.table(
                Objects.requireNonNull(debugName, "debugName"), Objects.requireNonNull(type, "type"));
    }

    /**
     * Declares a table and runs its constant initializer immediately and exactly once on the owner thread.
     *
     * <p>An explicit initializer requires {@link WasmFeature#FUNCTION_REFERENCES} and must produce a value matching the
     * table element type. It may read only imported immutable globals. Address width, table count and element type
     * apply the same feature and limit checks as {@link #table(String, TableType)}. The declaration is registered only
     * after the callback returns successfully.
     *
     * @param debugName arbitrary diagnostic name
     * @param type checked table type and limits
     * @param init initializer callback
     * @return the symbolic defined table
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a constant-expression argument violates its value contract
     * @throws IllegalStateException if build already started or the initializer uses its builder after return
     * @throws WasmBuildException if the initializer is ill-typed, limits are invalid, a required feature is disabled, a
     * handle is foreign or undefined, or the owner-thread rule is violated
     */
    @NotNull
    public TableHandle table(@NotNull final String debugName,
            @NotNull final TableType type,
            @NotNull final Consumer<ConstExprBuilder> init) {
        return this.state.table(
                Objects.requireNonNull(debugName, "debugName"), Objects.requireNonNull(type, "type"),
                Objects.requireNonNull(init, "init"));
    }

    /**
     * Declares a memory indexed after all memory imports and earlier definitions.
     *
     * <p>A 64-bit memory requires {@link WasmFeature#MEMORY64}; a second memory requires
     * {@link WasmFeature#MULTI_MEMORY}. The minimum, optional maximum and address-width core bounds are checked before
     * registration.
     *
     * @param debugName arbitrary diagnostic name
     * @param type checked memory limits
     * @return the symbolic defined memory
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if build already started
     * @throws WasmBuildException if limits are invalid, a required feature is disabled, or the owner-thread rule is
     * violated
     */
    @NotNull
    public MemoryHandle memory(@NotNull final String debugName, @NotNull final MemoryType type) {
        return this.state.memory(
                Objects.requireNonNull(debugName, "debugName"), Objects.requireNonNull(type, "type"));
    }

    /**
     * Declares a result-free exception tag indexed after all tag imports and earlier definitions.
     *
     * <p>Tags require {@link WasmFeature#EXCEPTIONS}. The signature is structurally interned, its parameter value types
     * apply their own feature gates, and a signature with results is rejected.
     *
     * @param debugName arbitrary diagnostic name
     * @param type result-free tag signature
     * @return the symbolic defined tag
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a type position is bottom
     * @throws IllegalStateException if build already started
     * @throws WasmBuildException if the type has results, a required feature is disabled, a type handle is foreign or
     * undefined, or the owner-thread rule is violated
     */
    @NotNull
    public TagHandle tag(@NotNull final String debugName, @NotNull final FuncType type) {
        return this.state.tag(
                Objects.requireNonNull(debugName, "debugName"), Objects.requireNonNull(type, "type"));
    }

    /**
     * Declares a global and runs its constant initializer immediately and exactly once on the owner thread.
     *
     * <p>The expression must produce the declared value type. It may read imported and earlier defined immutable
     * globals; reading a defined global requires {@link WasmFeature#GC}. The global value type applies SIMD and
     * reference-type feature gates. The declaration is registered only after the callback returns successfully.
     *
     * @param debugName arbitrary diagnostic name
     * @param type checked global value type and mutability
     * @param init initializer callback
     * @return the symbolic defined global
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the value type is bottom or a constant-expression argument is invalid
     * @throws IllegalStateException if build already started or the initializer uses its builder after return
     * @throws WasmBuildException if the initializer is ill-typed, a required feature is disabled, a handle is foreign
     * or undefined, or the owner-thread rule is violated
     */
    @NotNull
    public GlobalHandle global(@NotNull final String debugName,
            @NotNull final GlobalType type,
            @NotNull final Consumer<ConstExprBuilder> init) {
        return this.state.global(
                Objects.requireNonNull(debugName, "debugName"), Objects.requireNonNull(type, "type"),
                Objects.requireNonNull(init, "init"));
    }

    /**
     * Declares an active data segment and runs its offset expression immediately and exactly once on the owner thread.
     *
     * <p>The byte array is copied before the callback runs. The expression must produce {@code i32} for a 32-bit memory
     * or {@code i64} for a 64-bit memory and may read imported or earlier defined immutable globals. The returned
     * handle carries the segment's declaration-order data index.
     *
     * @param memory target memory declared by this builder
     * @param offset constant offset callback
     * @param bytes segment contents to copy
     * @return the symbolic data-segment handle
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a constant-expression argument is invalid
     * @throws IllegalStateException if build already started or the offset builder is used after return
     * @throws WasmBuildException if the memory is foreign or unknown, the offset is ill-typed, a required feature is
     * disabled, or the owner-thread rule is violated
     */
    @NotNull
    public DataHandle activeData(@NotNull final MemoryHandle memory,
            @NotNull final Consumer<ConstExprBuilder> offset,
            @NotNull final byte @NotNull [] bytes) {
        return this.state.activeData(
                Objects.requireNonNull(memory, "memory"), Objects.requireNonNull(offset, "offset"),
                Objects.requireNonNull(bytes, "bytes"));
    }

    /**
     * Declares a copied passive data segment at the next data index.
     *
     * <p>Passive data requires {@link WasmFeature#BULK_MEMORY}. The caller may mutate the source array after this
     * method returns without changing the module.
     *
     * @param bytes segment contents to copy
     * @return the symbolic data-segment handle
     * @throws NullPointerException if {@code bytes} is {@code null}
     * @throws IllegalStateException if build already started
     * @throws WasmBuildException if bulk memory is disabled or the owner-thread rule is violated
     */
    @NotNull
    public DataHandle passiveData(@NotNull final byte @NotNull [] bytes) {
        return this.state.passiveData(Objects.requireNonNull(bytes, "bytes"));
    }

    /**
     * Declares active function elements and runs the offset immediately and exactly once on the owner thread.
     *
     * <p>The function list is copied in order. Every function reference must match the table element type. The offset
     * must produce the table address type and may read imported or earlier defined immutable globals. A table accepting
     * {@code (ref func)} uses the compact function-index form; every other typed table uses expression-form items.
     *
     * @param table target table declared by this builder
     * @param offset constant offset callback
     * @param functions ordered functions installed into the table
     * @return the symbolic element-segment handle
     * @throws NullPointerException if an argument or function-list element is {@code null}
     * @throws IllegalArgumentException if a constant-expression argument is invalid
     * @throws IllegalStateException if build already started or the offset builder is used after return
     * @throws WasmBuildException if a handle is foreign or unknown, a function type does not match the table, the
     * offset is ill-typed, a required feature is disabled, or the owner-thread rule is violated
     */
    @NotNull
    public ElemHandle activeElements(@NotNull final TableHandle table,
            @NotNull final Consumer<ConstExprBuilder> offset,
            @NotNull final List<FuncHandle> functions) {
        return this.state.activeElements(
                Objects.requireNonNull(table, "table"), Objects.requireNonNull(offset, "offset"),
                Objects.requireNonNull(functions, "functions"));
    }

    /**
     * Declares passive expression elements and runs every item callback immediately in list order on the owner thread.
     *
     * <p>Passive elements require {@link WasmFeature#BULK_MEMORY}. Each callback runs exactly once and must produce the
     * declared reference type; its operations apply their own feature gates. The callback list is copied before any
     * item is encoded, and registration occurs only after every item succeeds.
     *
     * @param type checked element reference type
     * @param items ordered constant-expression callbacks
     * @return the symbolic element-segment handle
     * @throws NullPointerException if an argument or item is {@code null}
     * @throws IllegalArgumentException if a constant-expression argument is invalid
     * @throws IllegalStateException if build already started or an item builder is used after return
     * @throws WasmBuildException if an item is ill-typed, a handle is foreign or unknown, a required feature is
     * disabled, or the owner-thread rule is violated
     */
    @NotNull
    public ElemHandle passiveElements(@NotNull final RefType type,
            @NotNull final List<Consumer<ConstExprBuilder>> items) {
        return this.state.passiveElements(
                Objects.requireNonNull(type, "type"), Objects.requireNonNull(items, "items"));
    }

    /**
     * Declares a copied declarative function-index element segment.
     *
     * <p>Declarative elements require {@link WasmFeature#REFERENCE_TYPES}. Functions retain list order and every handle
     * must belong to this builder. The returned handle carries the segment's declaration-order element index.
     *
     * @param functions ordered functions declared by this builder
     * @return the symbolic element-segment handle
     * @throws NullPointerException if {@code functions} or an element is {@code null}
     * @throws IllegalStateException if build already started
     * @throws WasmBuildException if a function is foreign or unknown, reference types are disabled, or the owner-thread
     * rule is violated
     */
    @NotNull
    public ElemHandle declarativeElements(@NotNull final List<FuncHandle> functions) {
        return this.state.declarativeElements(Objects.requireNonNull(functions, "functions"));
    }

    /**
     * Exports a declared function under a unique strict UTF-8 name.
     *
     * <p>Exports preserve registration order and make the function a declared {@code ref.func} target, so a body-only
     * reference to the same function needs no synthesized declarative element segment.
     *
     * @param name unique export name
     * @param function function declared by this builder
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code name} contains an unpaired surrogate
     * @throws IllegalStateException if build already started
     * @throws WasmBuildException if the name is already used, the handle is foreign or unknown, or the owner-thread
     * rule is violated
     */
    public void exportFunction(@NotNull final String name, @NotNull final FuncHandle function) {
        this.state.export(Objects.requireNonNull(name, "name"), ModuleEntries.ExternKind.FUNCTION,
                Objects.requireNonNull(function, "function"));
    }

    /**
     * Exports a declared table under a unique strict UTF-8 name in registration order.
     *
     * @param name unique export name
     * @param table table declared by this builder
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code name} contains an unpaired surrogate
     * @throws IllegalStateException if build already started
     * @throws WasmBuildException if the name is already used, the handle is foreign or unknown, or the owner-thread
     * rule is violated
     */
    public void exportTable(@NotNull final String name, @NotNull final TableHandle table) {
        this.state.export(Objects.requireNonNull(name, "name"), ModuleEntries.ExternKind.TABLE,
                Objects.requireNonNull(table, "table"));
    }

    /**
     * Exports a declared memory under a unique strict UTF-8 name in registration order.
     *
     * @param name unique export name
     * @param memory memory declared by this builder
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code name} contains an unpaired surrogate
     * @throws IllegalStateException if build already started
     * @throws WasmBuildException if the name is already used, the handle is foreign or unknown, or the owner-thread
     * rule is violated
     */
    public void exportMemory(@NotNull final String name, @NotNull final MemoryHandle memory) {
        this.state.export(Objects.requireNonNull(name, "name"), ModuleEntries.ExternKind.MEMORY,
                Objects.requireNonNull(memory, "memory"));
    }

    /**
     * Exports a declared global under a unique strict UTF-8 name in registration order.
     *
     * <p>Exporting a mutable global requires {@link WasmFeature#MUTABLE_GLOBALS}.
     *
     * @param name unique export name
     * @param global global declared by this builder
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code name} contains an unpaired surrogate
     * @throws IllegalStateException if build already started
     * @throws WasmBuildException if the name is already used, the handle is foreign or unknown, mutable globals are
     * disabled for a mutable value, or the owner-thread rule is violated
     */
    public void exportGlobal(@NotNull final String name, @NotNull final GlobalHandle global) {
        this.state.export(Objects.requireNonNull(name, "name"), ModuleEntries.ExternKind.GLOBAL,
                Objects.requireNonNull(global, "global"));
    }

    /**
     * Exports a declared exception tag under a unique strict UTF-8 name in registration order.
     *
     * @param name unique export name
     * @param tag tag declared by this builder
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code name} contains an unpaired surrogate
     * @throws IllegalStateException if build already started
     * @throws WasmBuildException if the name is already used, the handle is foreign or unknown, or the owner-thread
     * rule is violated
     */
    public void exportTag(@NotNull final String name, @NotNull final TagHandle tag) {
        this.state.export(Objects.requireNonNull(name, "name"), ModuleEntries.ExternKind.TAG,
                Objects.requireNonNull(tag, "tag"));
    }

    /**
     * Selects one declared no-parameter, no-result function as the module start function.
     *
     * <p>The function may be imported or defined. Exactly one start function may be selected.
     *
     * @param function empty-signature function declared by this builder
     * @throws NullPointerException if {@code function} is {@code null}
     * @throws IllegalStateException if build already started
     * @throws WasmBuildException if a start already exists, the signature is not empty, the handle is foreign or
     * unknown, or the owner-thread rule is violated
     */
    public void start(@NotNull final FuncHandle function) {
        this.state.start(Objects.requireNonNull(function, "function"));
    }

    /**
     * Registers a copied custom-section payload at a deterministic canonical slot.
     *
     * <p>Sections at one placement preserve registration order. The case-sensitive names {@code name},
     * {@code producers}, {@code sourceMappingURL}, {@code build_id}, and names beginning with {@code metadata.code.}
     * are reserved for builder-generated metadata. The caller may mutate {@code payload} after return without changing
     * the module.
     *
     * @param name strict UTF-8 custom-section name
     * @param placement canonical slot relative to standard sections
     * @param payload custom payload bytes to copy
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code name} contains an unpaired surrogate
     * @throws IllegalStateException if build already started
     * @throws WasmBuildException if the name is reserved or the owner-thread rule is violated
     */
    public void customSection(@NotNull final String name,
            @NotNull final CustomPlacement placement,
            @NotNull final byte @NotNull [] payload) {
        this.state.customSection(
                Objects.requireNonNull(name, "name"), Objects.requireNonNull(placement, "placement"),
                Objects.requireNonNull(payload, "payload"));
    }

    /**
     * Spends the builder and produces one immutable checked binary in work linear in declared entities and output
     * bytes.
     *
     * @return complete binary, function layouts and {@code AN0760} warnings
     * @throws IllegalStateException if build has already started
     * @throws WasmBuildException if a body is missing or failed, a module contract fails, {@code AN0761} is enabled,
     * or the owner-thread rule is violated
     */
    @NotNull
    public WasmBinary build() {
        return this.state.build();
    }

    /**
     * Returns a bounded count-only state description.
     *
     * @return function count and whether build started
     */
    @NotNull
    @Override
    public String toString() {
        return this.state.toString();
    }
}
