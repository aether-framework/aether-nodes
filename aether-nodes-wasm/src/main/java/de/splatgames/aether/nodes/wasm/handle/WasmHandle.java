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

package de.splatgames.aether.nodes.wasm.handle;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Represents a symbolic reference to an entity of a WebAssembly module under construction.
 *
 * <p>Only a {@code WasmModuleBuilder} creates handles. A handle is compared by identity, belongs to its creating
 * builder and resolves to an index when that builder lays out the module. A builder rejects a handle created by another
 * builder. Handles from separate builders may coexist in hash-based collections; their hashes include a builder
 * identifier as well as the builder-local serial. Debug names are descriptive and need not be unique.
 *
 * <p>Handle instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.NonExtendable
public interface WasmHandle {

    /**
     * Returns the arbitrary human-readable name used in diagnostics and bounded string forms.
     *
     * @return the unescaped debug name; it may be empty or duplicate another handle's name
     */
    @NotNull
    String debugName();
}
