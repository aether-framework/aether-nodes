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
import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import de.splatgames.aether.nodes.wasm.handle.GlobalHandle;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.internal.module.TypeRegistry;
import org.jetbrains.annotations.NotNull;

/**
 * Supplies module state needed while checking a symbolic constant expression.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public interface ConstContext {

    /**
     * Returns the module's enabled feature profile.
     *
     * @return the immutable feature set
     */
    @NotNull
    WasmFeatures features();

    /**
     * Returns the module's type registry.
     *
     * @return the owner-confined registry
     */
    @NotNull
    TypeRegistry types();

    /**
     * Reports whether a known owned global is imported.
     *
     * @param global the global handle to resolve
     * @return {@code true} for an imported global
     * @throws NullPointerException if {@code global} is {@code null}
     * @throws WasmBuildException if the handle is foreign or unknown
     */
    boolean isImportedGlobal(@NotNull final GlobalHandle global);

    /**
     * Returns a known owned function's interned type handle.
     *
     * @param function the function handle to resolve
     * @return the canonical function-type handle
     * @throws NullPointerException if {@code function} is {@code null}
     * @throws WasmBuildException if the function is foreign or unknown
     */
    @NotNull
    TypeHandle functionTypeHandle(@NotNull final FuncHandle function);
}
