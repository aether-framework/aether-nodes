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

import de.splatgames.aether.nodes.wasm.handle.DataHandle;
import de.splatgames.aether.nodes.wasm.handle.ElemHandle;
import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import de.splatgames.aether.nodes.wasm.handle.GlobalHandle;
import de.splatgames.aether.nodes.wasm.handle.MemoryHandle;
import de.splatgames.aether.nodes.wasm.handle.TableHandle;
import de.splatgames.aether.nodes.wasm.handle.TagHandle;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import org.jetbrains.annotations.NotNull;

/**
 * Resolves symbolic module handles to their final binary indices after imports freeze.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public interface IndexResolver {

    /**
     * Resolves a function handle.
     *
     * @param function the function handle
     * @return the final function index
     */
    int functionIndex(@NotNull final FuncHandle function);

    /**
     * Resolves a table handle.
     *
     * @param table the table handle
     * @return the final table index
     */
    int tableIndex(@NotNull final TableHandle table);

    /**
     * Resolves a memory handle.
     *
     * @param memory the memory handle
     * @return the final memory index
     */
    int memoryIndex(@NotNull final MemoryHandle memory);

    /**
     * Resolves a global handle.
     *
     * @param global the global handle
     * @return the final global index
     */
    int globalIndex(@NotNull final GlobalHandle global);

    /**
     * Resolves a tag handle.
     *
     * @param tag the tag handle
     * @return the final tag index
     */
    int tagIndex(@NotNull final TagHandle tag);

    /**
     * Resolves a type handle.
     *
     * @param type the type handle
     * @return the canonical type index
     */
    int typeIndex(@NotNull final TypeHandle type);

    /**
     * Resolves a data-segment handle.
     *
     * @param data the data-segment handle
     * @return the data-segment index
     */
    int dataIndex(@NotNull final DataHandle data);

    /**
     * Resolves an element-segment handle.
     *
     * @param element the element-segment handle
     * @return the element-segment index
     */
    int elemIndex(@NotNull final ElemHandle element);
}
