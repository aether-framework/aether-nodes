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
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import de.splatgames.aether.nodes.wasm.handle.GlobalHandle;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.internal.body.ConstContext;
import de.splatgames.aether.nodes.wasm.type.CompositeType;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.GlobalType;
import org.jetbrains.annotations.NotNull;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Supplies deterministic owned declarations to constant-expression tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FakeConstContext implements ConstContext {

    /**
     * Fixed builder identity shared by this context's declarations.
     */
    private static final long BUILDER_ID = 117L;

    /**
     * Enabled feature profile.
     */
    @NotNull
    private final WasmFeatures features;

    /**
     * Cross-kind handle serial source.
     */
    @NotNull
    private final AtomicInteger serials = new AtomicInteger();

    /**
     * Real canonical registry under test.
     */
    @NotNull
    private final TypeRegistry types;

    /**
     * Known functions and their canonical types, by identity.
     */
    @NotNull
    private final Map<FuncHandle, TypeHandle> functions = new IdentityHashMap<>();

    /**
     * Known globals and whether they are imported, by identity.
     */
    @NotNull
    private final Map<GlobalHandle, Boolean> globals = new IdentityHashMap<>();

    /**
     * Creates a context with a selected feature profile.
     *
     * @param features enabled features
     * @throws NullPointerException if {@code features} is {@code null}
     */
    public FakeConstContext(@NotNull final WasmFeatures features) {
        this.features = Objects.requireNonNull(features, "features");
        this.types = new TypeRegistry(BUILDER_ID, features, this.serials::incrementAndGet);
    }

    /**
     * Declares a known function and interns its signature.
     *
     * @param debugName diagnostic function name
     * @param type function signature
     * @return the new owned function handle
     */
    @NotNull
    public FuncHandle function(@NotNull final String debugName, @NotNull final FuncType type) {
        final TypeHandle typeHandle = this.types.internFunctionType(type);
        final FuncHandle function = new FuncHandle(
                BUILDER_ID, this.serials.incrementAndGet(), Objects.requireNonNull(debugName, "debugName"), type);
        this.functions.put(function, typeHandle);
        return function;
    }

    /**
     * Declares one final singleton composite type.
     *
     * @param debugName diagnostic type name
     * @param composite composite definition
     * @return committed owned type handle
     */
    @NotNull
    public TypeHandle composite(@NotNull final String debugName,
            @NotNull final CompositeType composite) {
        final TypeRegistry.GroupDraft draft = this.types.openGroup();
        final TypeHandle type = draft.reserve(Objects.requireNonNull(debugName, "debugName"));
        draft.define(type, true, List.of(), Objects.requireNonNull(composite, "composite"));
        this.types.commitGroup(draft);
        return type;
    }

    /**
     * Declares a known global.
     *
     * @param debugName diagnostic global name
     * @param type global type
     * @param imported whether the global is imported
     * @return the new owned global handle
     */
    @NotNull
    public GlobalHandle global(@NotNull final String debugName,
            @NotNull final GlobalType type,
            final boolean imported) {
        final GlobalHandle global = new GlobalHandle(
                BUILDER_ID, this.serials.incrementAndGet(), Objects.requireNonNull(debugName, "debugName"), type);
        this.globals.put(global, imported);
        return global;
    }

    /**
     * Returns enabled features.
     *
     * @return the immutable profile
     */
    @NotNull
    @Override
    public WasmFeatures features() {
        return this.features;
    }

    /**
     * Returns the real registry.
     *
     * @return the registry owned by this context
     */
    @NotNull
    @Override
    public TypeRegistry types() {
        return this.types;
    }

    /**
     * Resolves global visibility.
     *
     * @param global the global handle
     * @return whether it is imported
     */
    @Override
    public boolean isImportedGlobal(@NotNull final GlobalHandle global) {
        Objects.requireNonNull(global, "global");
        final Boolean imported = this.globals.get(global);
        if (imported == null) {
            throw WasmBuildException.of("unknown or foreign " + global);
        }
        return imported;
    }

    /**
     * Resolves a function signature.
     *
     * @param function the function handle
     * @return its canonical type handle
     */
    @NotNull
    @Override
    public TypeHandle functionTypeHandle(@NotNull final FuncHandle function) {
        Objects.requireNonNull(function, "function");
        final TypeHandle type = this.functions.get(function);
        if (type == null) {
            throw WasmBuildException.of("unknown or foreign " + function);
        }
        return type;
    }
}
