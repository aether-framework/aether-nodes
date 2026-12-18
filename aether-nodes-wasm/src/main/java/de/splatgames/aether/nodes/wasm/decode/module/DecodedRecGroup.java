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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Describes one decoded recursion group in type-section order.
 *
 * <p>An explicitly encoded recursion group may be empty. A bare subtype forms a singleton group. Equality is by object
 * identity; the immutable element list is exposed in binary order. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DecodedType
 */
public final class DecodedRecGroup {

    /**
     * Module-absolute offset of the group marker or bare subtype.
     */
    private final int offset;

    /**
     * Flattened type index of the first member.
     */
    private final int firstTypeIndex;

    /**
     * Group members in binary order.
     */
    @NotNull
    private final List<DecodedType> types;

    /**
     * Creates one decoder-owned immutable group.
     *
     * @param offset the non-negative group offset
     * @param firstTypeIndex the non-negative first flattened type index
     * @param types the ordered members, copied before return
     * @throws NullPointerException if {@code types} or an element is {@code null}
     * @throws IllegalArgumentException if an offset or index is negative
     */
    @ApiStatus.Internal
    public DecodedRecGroup(final int offset, final int firstTypeIndex, @NotNull final List<DecodedType> types) {
        if (offset < 0 || firstTypeIndex < 0) {
            throw new IllegalArgumentException("recursion-group offset and first type index must be non-negative");
        }
        this.offset = offset;
        this.firstTypeIndex = firstTypeIndex;
        this.types = List.copyOf(types);
    }

    /**
     * Returns the module-absolute first byte of the group marker or bare subtype.
     *
     * @return the module-absolute first byte of the group marker or bare subtype
     */
    @Contract(pure = true)
    public int offset() {
        return this.offset;
    }

    /**
     * Returns the flattened index assigned to the first member, including for an empty group.
     *
     * @return the flattened index assigned to the first member, including for an empty group
     */
    @Contract(pure = true)
    public int firstTypeIndex() {
        return this.firstTypeIndex;
    }

    /**
     * Returns the unmodifiable members in binary order; the list may be empty.
     *
     * @return the unmodifiable members in binary order; the list may be empty
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<DecodedType> types() {
        return this.types;
    }

    /**
     * Returns a bounded summary containing the first index and member count.
     *
     * @return a bounded summary containing the first index and member count
     */
    @NotNull
    @Override
    public String toString() {
        return "DecodedRecGroup[firstTypeIndex=" + this.firstTypeIndex + ", types=" + this.types.size() + ']';
    }
}
