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

package de.splatgames.aether.nodes.wasm.decode.internal;

import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.internal.TypeHandleAccess;
import de.splatgames.aether.nodes.wasm.type.HeapType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Interns decoder-owned symbolic type handles and their indexed heap and reference wrappers.
 *
 * <p>Forward and out-of-range references are supported. A sparse map holds only indices not yet in the dense defined
 * prefix and is lookup-only for output, preserving deterministic module results.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TypeTable {

    /**
     * Negative owner identity unique to one decoded module.
     */
    private final long owner = TypeHandleAccess.newOwner();

    /**
     * Dense handles for type indices already defined.
     */
    @NotNull
    private final List<TypeHandle> defined = new ArrayList<>();

    /**
     * Handles minted before or beyond their definitions.
     */
    @NotNull
    private final Map<Long, TypeHandle> sparse = new HashMap<>();

    /**
     * Cached indexed heap wrappers by unsigned index.
     */
    @NotNull
    private final Map<Long, HeapType.Indexed> heaps = new HashMap<>();

    /**
     * Cached nullable indexed reference wrappers.
     */
    @NotNull
    private final Map<Long, RefType> nullableRefs = new HashMap<>();

    /**
     * Cached non-null indexed reference wrappers.
     */
    @NotNull
    private final Map<Long, RefType> nonNullableRefs = new HashMap<>();

    /**
     * Creates an empty table with one fresh decoder owner identity.
     */
    TypeTable() {
    }

    /**
     * Returns the stable symbolic handle for an unsigned type index.
     *
     * @param index the unsigned index from zero through 4,294,967,295
     * @return the interned decoder-owned handle
     * @throws IllegalArgumentException if {@code index} is outside the unsigned 32-bit range
     */
    @NotNull
    TypeHandle handle(final long index) {
        checkIndex(index);
        if (index < this.defined.size()) {
            return this.defined.get((int) index);
        }
        final Long key = index;
        final TypeHandle existing = this.sparse.get(key);
        if (existing != null) {
            return existing;
        }
        final TypeHandle minted = TypeHandleAccess.mint(this.owner, (int) index, Long.toUnsignedString(index));
        this.sparse.put(key, minted);
        return minted;
    }

    /**
     * Defines the next dense type index while preserving any earlier forward-reference handle.
     *
     * @return the stable handle assigned to the new index
     */
    @NotNull
    TypeHandle defineNext() {
        final long index = this.defined.size();
        final TypeHandle prior = this.sparse.isEmpty() ? null : this.sparse.remove(index);
        final TypeHandle handle = prior == null
                ? TypeHandleAccess.mint(this.owner, (int) index, Long.toString(index))
                : prior;
        this.defined.add(handle);
        return handle;
    }

    /**
     * Returns the interned indexed heap wrapper for an unsigned type index.
     *
     * @param index the unsigned type index
     * @return the stable indexed heap value
     */
    @NotNull
    HeapType.Indexed heap(final long index) {
        final Long key = index;
        final HeapType.Indexed existing = this.heaps.get(key);
        if (existing != null) {
            return existing;
        }
        final HeapType.Indexed created = new HeapType.Indexed(handle(index));
        this.heaps.put(key, created);
        return created;
    }

    /**
     * Returns the interned reference wrapper for an already-resolved indexed heap and nullability.
     *
     * <p>Accepting the resolved heap avoids a second boxed-map lookup for every decoded indexed reference type.
     *
     * @param heap the already interned indexed heap
     * @param nullable whether the reference accepts null
     * @return the stable indexed reference value
     */
    @NotNull
    RefType reference(@NotNull final HeapType.Indexed heap, final boolean nullable) {
        final Long key = typeIndex(heap.type());
        final Map<Long, RefType> cache = nullable ? this.nullableRefs : this.nonNullableRefs;
        final RefType existing = cache.get(key);
        if (existing != null) {
            return existing;
        }
        final RefType created = new RefType(nullable, heap);
        cache.put(key, created);
        return created;
    }

    /**
     * Maps a decoder-owned handle back to its raw unsigned type index.
     *
     * @param handle the candidate symbolic handle
     * @return its unsigned index, or {@code -1} for a foreign owner
     * @throws NullPointerException if {@code handle} is {@code null}
     */
    public long typeIndex(@NotNull final TypeHandle handle) {
        if (TypeHandleAccess.owner(handle) != this.owner) {
            return -1;
        }
        return Integer.toUnsignedLong(TypeHandleAccess.serial(handle));
    }

    /**
     * Returns the number of type entries defined so far.
     *
     * @return the dense defined-prefix size
     */
    int definedCount() {
        return this.defined.size();
    }

    /**
     * Returns the sizes of sparse-handle, indexed-heap, nullable-reference and non-null-reference caches in that order.
     *
     * <p>The decoder test observes this snapshot before and after lazy iteration to ensure that checked expressions do
     * not populate shared caches.
     *
     * @return a fresh four-element cache-size snapshot
     */
    public int @NotNull [] cacheSizes() {
        return new int[]{
                this.sparse.size(),
                this.heaps.size(),
                this.nullableRefs.size(),
                this.nonNullableRefs.size()};
    }

    /**
     * Rejects values outside the binary type-index range.
     *
     * @param index the candidate index
     * @throws IllegalArgumentException if {@code index} is outside the unsigned 32-bit range
     */
    private static void checkIndex(final long index) {
        if (index < 0 || index > 0xFFFF_FFFFL) {
            throw new IllegalArgumentException("type index must be between 0 and 4294967295: " + index);
        }
    }
}
