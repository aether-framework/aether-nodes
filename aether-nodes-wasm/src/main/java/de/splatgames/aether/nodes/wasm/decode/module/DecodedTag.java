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

/**
 * Describes one defined exception tag and its raw unsigned function-type index.
 *
 * <p>Type-index validity is deliberately deferred to validation. Equality is by object identity. Instances are
 * immutable
 * and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DecodedTag {

    /**
     * Module-absolute first byte of the tag entry.
     */
    private final int offset;

    /**
     * Raw unsigned type index.
     */
    private final long typeIndex;

    /**
     * Creates one decoder-owned immutable tag.
     *
     * @param offset the non-negative entry offset
     * @param typeIndex the unsigned 32-bit type index
     * @throws IllegalArgumentException if an argument is outside its range
     */
    @ApiStatus.Internal
    public DecodedTag(final int offset, final long typeIndex) {
        if (offset < 0 || typeIndex < 0 || typeIndex > 0xFFFF_FFFFL) {
            throw new IllegalArgumentException("tag offset and type index must be in range");
        }
        this.offset = offset;
        this.typeIndex = typeIndex;
    }

    /**
     * Returns the module-absolute first byte of the tag entry.
     *
     * @return the module-absolute first byte of the tag entry
     */
    @Contract(pure = true)
    public int offset() {
        return this.offset;
    }

    /**
     * Returns the raw unsigned function-type index.
     *
     * @return the raw unsigned function-type index
     */
    @Contract(pure = true)
    public long typeIndex() {
        return this.typeIndex;
    }

    /**
     * Returns a bounded summary containing the type index.
     *
     * @return a bounded summary containing the type index
     */
    @NotNull
    @Override
    public String toString() {
        return "DecodedTag[typeIndex=" + this.typeIndex + ']';
    }
}
