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

package de.splatgames.aether.nodes.wasm.type;

import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.WasmBuildException;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Reserves and defines the types of one WebAssembly recursion group.
 *
 * <p>Reservation order fixes consecutive type-index positions and allows a function, structure or array composite to
 * refer to any reserved handle in the same group before that handle is defined. Every reservation must be defined
 * exactly once before the group callback returns.
 *
 * <h2>Canonical identity</h2>
 * Recursion groups are compared iso-recursively. Equal finality, supertypes, composite kinds, storage, mutability and
 * group-local reference positions produce one canonical sequence of type indices even when declared through different
 * symbolic handles. Group size and member order are part of the identity. A reference to a committed type is distinct
 * from a recursive reference to the corresponding position of the group being defined.
 *
 * <h2>Subtyping</h2>
 * A definition has at most one supertype. The supertype must belong to an earlier group or an earlier position of the
 * same group and must be non-final. Function parameters are contravariant and results covariant. A structure subtype
 * contains at least the complete field prefix of its supertype; immutable fields are covariant, mutable fields are
 * invariant and corresponding fields have the same mutability. Arrays apply the same field rule to their single
 * element. Packed storage matches only the same packed width, and different composite kinds never match. A declared
 * subtype chain may have at most 63 edges.
 *
 * <h2>Lifecycle and thread safety</h2>
 * The builder is confined to the module builder's owner thread and remains open only during the recursion-group
 * callback. Calls from another thread throw {@link WasmBuildException}; calls after the callback returns or throws
 * {@link IllegalStateException}. A failed group registers none of its types.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
@ApiStatus.NonExtendable
public interface RecGroupBuilder {

    /**
     * Reserves the next type position in the recursion group.
     *
     * @param debugName the arbitrary non-null name used in diagnostics
     * @return a handle usable by definitions in the open group
     * @throws NullPointerException if {@code debugName} is {@code null}
     * @throws WasmBuildException if the type-handle limit is exhausted or the builder is called from another thread
     * @throws IllegalStateException if the group callback has ended
     */
    @NotNull
    TypeHandle reserve(@NotNull final String debugName);

    /**
     * Defines one reserved type position.
     *
     * <p>The definition is provisional until the group callback returns successfully. Recursive references may name any
     * handle reserved by this group, while a supertype may name only an earlier type.
     *
     * @param handle the reserved handle to define
     * @param isFinal whether later types may not derive from this definition
     * @param supertypes zero or one earlier non-final supertype
     * @param type the function, structure or array composite assigned to the handle
     * @throws NullPointerException if a reference argument or a list element is {@code null}
     * @throws WasmBuildException if the handle was not reserved by this group, was already defined, the supertype list
     *         contains more than one entry, a supertype is not earlier and compatible, the subtype depth exceeds 63, a
     *         referenced type is invalid, a required feature is disabled or the builder is called from another thread
     * @throws IllegalStateException if the group callback has ended
     */
    void define(@NotNull final TypeHandle handle,
            final boolean isFinal,
            @NotNull final List<TypeHandle> supertypes,
            @NotNull final CompositeType type);
}
