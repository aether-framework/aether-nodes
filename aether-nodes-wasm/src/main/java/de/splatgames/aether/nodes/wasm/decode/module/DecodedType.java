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

package de.splatgames.aether.nodes.wasm.decode.module;

import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.type.CompositeType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Describes one flattened type-section entry with its symbolic decoder-owned handle.
 *
 * <p>Supertypes may refer forward or beyond the defined type list because binary decoding does not perform validation.
 * The handle remains stable across all references in the module. Equality is by object identity. Instances are
 * immutable
 * and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DecodedModule#typeIndex(TypeHandle)
 */
public final class DecodedType {

    /**
     * Flattened zero-based type index.
     */
    private final int index;

    /**
     * Module-absolute first byte of the subtype encoding.
     */
    private final int offset;

    /**
     * Decoder-owned symbolic identity for this type index.
     */
    @NotNull
    private final TypeHandle handle;

    /**
     * Whether the subtype is final.
     */
    private final boolean finalType;

    /**
     * Declared supertypes in binary order.
     */
    @NotNull
    private final List<TypeHandle> supertypes;

    /**
     * Decoded function, structure or array shape.
     */
    @NotNull
    private final CompositeType composite;

    /**
     * Creates one decoder-owned immutable type entry.
     *
     * @param index the non-negative flattened type index
     * @param offset the non-negative module-absolute offset
     * @param handle the symbolic handle for {@code index}
     * @param finalType whether the subtype is final
     * @param supertypes the declared symbolic supertypes, copied before return
     * @param composite the decoded composite shape
     * @throws NullPointerException if a reference argument or list element is {@code null}
     * @throws IllegalArgumentException if {@code index} or {@code offset} is negative
     */
    @ApiStatus.Internal
    public DecodedType(final int index, final int offset, @NotNull final TypeHandle handle, final boolean finalType,
                @NotNull final List<TypeHandle> supertypes, @NotNull final CompositeType composite) {
        if (index < 0 || offset < 0) {
            throw new IllegalArgumentException("decoded type index and offset must be non-negative");
        }
        this.index = index;
        this.offset = offset;
        this.handle = Objects.requireNonNull(handle, "handle");
        this.finalType = finalType;
        this.supertypes = List.copyOf(supertypes);
        this.composite = Objects.requireNonNull(composite, "composite");
    }

    /**
     * Returns the flattened zero-based type index.
     *
     * @return the flattened zero-based type index
     */
    @Contract(pure = true)
    public int index() {
        return this.index;
    }

    /**
     * Returns the module-absolute first byte of the subtype encoding.
     *
     * @return the module-absolute first byte of the subtype encoding
     */
    @Contract(pure = true)
    public int offset() {
        return this.offset;
    }

    /**
     * Returns the decoder-owned symbolic identity shared by references to this index.
     *
     * @return the decoder-owned symbolic identity shared by references to this index
     */
    @NotNull
    @Contract(pure = true)
    public TypeHandle handle() {
        return this.handle;
    }

    /**
     * Returns {@code true} when the subtype was encoded as final.
     *
     * @return {@code true} when the subtype was encoded as final
     */
    @Contract(pure = true)
    public boolean isFinal() {
        return this.finalType;
    }

    /**
     * Returns the unmodifiable declared supertypes in binary order.
     *
     * @return the unmodifiable declared supertypes in binary order
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<TypeHandle> supertypes() {
        return this.supertypes;
    }

    /**
     * Returns the decoded function, structure or array shape.
     *
     * @return the decoded function, structure or array shape
     */
    @NotNull
    @Contract(pure = true)
    public CompositeType composite() {
        return this.composite;
    }

    /**
     * Returns a bounded summary containing the index, finality and composite shape.
     *
     * @return a bounded summary containing the index, finality and composite shape
     */
    @NotNull
    @Override
    public String toString() {
        return "DecodedType[index=" + this.index + ", final=" + this.finalType + ", composite=" + this.composite + ']';
    }
}
