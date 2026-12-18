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

package de.splatgames.aether.nodes.wasm.internal.body;

import de.splatgames.aether.nodes.wasm.WasmBuildException;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.handle.ElemHandle;
import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.internal.ByteSink;
import de.splatgames.aether.nodes.wasm.internal.module.IndexResolver;
import de.splatgames.aether.nodes.wasm.type.AbsHeapType;
import de.splatgames.aether.nodes.wasm.type.CompositeType;
import de.splatgames.aether.nodes.wasm.type.HeapType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.ValType;
import org.jetbrains.annotations.NotNull;

/**
 * Supplies thread-safe module services while a deferred function body is encoded.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public interface BodyContext extends IndexResolver {

    /**
     * Returns enabled module features.
     *
     * @return the immutable feature profile
     */
    @NotNull
    WasmFeatures features();

    /**
     * Validates one declared value type and its symbolic handles.
     *
     * @param type type to validate
     * @param subject declaration subject for diagnostics
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code type} is the stack-only bottom marker
     * @throws WasmBuildException if a feature or symbolic handle is invalid
     */
    void requireValType(@NotNull final ValType type, @NotNull final String subject);

    /**
     * Encodes one already validated value type.
     *
     * @param sink destination body buffer
     * @param type type to encode
     * @throws NullPointerException if an argument is {@code null}
     * @throws WasmBuildException if a symbolic type handle cannot be resolved
     */
    void encodeValType(@NotNull final ByteSink sink, @NotNull final ValType type);

    /**
     * Tests stack-value assignability under the module's defined-type hierarchy.
     *
     * @param sub actual stack type
     * @param sup required stack type
     * @return {@code true} when {@code sub} matches {@code sup}
     * @throws NullPointerException if an argument is {@code null}
     */
    boolean matches(@NotNull final ValType sub, @NotNull final ValType sup);

    /**
     * Resolves one committed composite type.
     *
     * @param type symbolic type handle
     * @return canonical composite type
     */
    @NotNull
    CompositeType composite(@NotNull final TypeHandle type);

    /**
     * Returns the root of the reference hierarchy containing one heap type.
     *
     * @param type abstract or indexed heap type
     * @return hierarchy root
     */
    @NotNull
    AbsHeapType topHeapType(@NotNull final HeapType type);

    /**
     * Resolves one function's canonical type handle.
     *
     * @param function function handle
     * @return canonical function type handle
     */
    @NotNull
    TypeHandle functionTypeHandle(@NotNull final FuncHandle function);

    /**
     * Resolves one element segment's declared reference type.
     *
     * @param segment element-segment handle
     * @return declared element reference type
     */
    @NotNull
    RefType elementType(@NotNull final ElemHandle segment);

    /**
     * Validates a heap type and its feature gates.
     *
     * @param type heap type
     * @param subject instruction subject
     */
    void requireHeapType(@NotNull final HeapType type, @NotNull final String subject);

    /**
     * Encodes an already validated heap type.
     *
     * @param sink destination body buffer
     * @param type heap type
     */
    void encodeHeapType(@NotNull final ByteSink sink, @NotNull final HeapType type);

    /**
     * Records a body-level function reference for automatic declaration.
     *
     * @param function referenced function
     */
    void declareBodyReference(@NotNull final FuncHandle function);

    /**
     * Records body use of the data-segment index space.
     */
    void recordDataIndexUse();
}
