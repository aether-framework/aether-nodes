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
import org.jetbrains.annotations.NotNull;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Resolves explicitly registered handle identities for binary-encoding tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FakeIndexResolver implements IndexResolver {

    /**
     * Explicit final indices by handle identity.
     */
    @NotNull
    private final Map<WasmHandle, Integer> indices = new IdentityHashMap<>();

    /**
     * Registers a final index for a handle.
     *
     * @param handle handle identity
     * @param index non-negative final index
     * @return this resolver
     * @throws NullPointerException if {@code handle} is {@code null}
     * @throws IllegalArgumentException if {@code index} is negative
     */
    @NotNull
    public FakeIndexResolver put(@NotNull final WasmHandle handle, final int index) {
        Objects.requireNonNull(handle, "handle");
        if (index < 0) {
            throw new IllegalArgumentException("index must be non-negative, but was " + index);
        }
        this.indices.put(handle, index);
        return this;
    }

    /**
     * Resolves a function index.
     *
     * @param function the function handle
     * @return its registered index
     */
    @Override
    public int functionIndex(@NotNull final FuncHandle function) {
        return resolve(function);
    }

    /**
     * Resolves a table index.
     *
     * @param table the table handle
     * @return its registered index
     */
    @Override
    public int tableIndex(@NotNull final TableHandle table) {
        return resolve(table);
    }

    /**
     * Resolves a memory index.
     *
     * @param memory the memory handle
     * @return its registered index
     */
    @Override
    public int memoryIndex(@NotNull final MemoryHandle memory) {
        return resolve(memory);
    }

    /**
     * Resolves a global index.
     *
     * @param global the global handle
     * @return its registered index
     */
    @Override
    public int globalIndex(@NotNull final GlobalHandle global) {
        return resolve(global);
    }

    /**
     * Resolves a tag index.
     *
     * @param tag the tag handle
     * @return its registered index
     */
    @Override
    public int tagIndex(@NotNull final TagHandle tag) {
        return resolve(tag);
    }

    /**
     * Resolves a type index.
     *
     * @param type the type handle
     * @return its registered index
     */
    @Override
    public int typeIndex(@NotNull final TypeHandle type) {
        return resolve(type);
    }

    /**
     * Resolves a data-segment index.
     *
     * @param data the data handle
     * @return its registered index
     */
    @Override
    public int dataIndex(@NotNull final DataHandle data) {
        return resolve(data);
    }

    /**
     * Resolves an element-segment index.
     *
     * @param element the element handle
     * @return its registered index
     */
    @Override
    public int elemIndex(@NotNull final ElemHandle element) {
        return resolve(element);
    }

    /**
     * Resolves one registered handle identity.
     *
     * @param handle handle to resolve
     * @return its registered index
     */
    private int resolve(@NotNull final WasmHandle handle) {
        Objects.requireNonNull(handle, "handle");
        final Integer index = this.indices.get(handle);
        if (index == null) {
            throw WasmBuildException.of("unknown or foreign " + handle);
        }
        return index;
    }
}
