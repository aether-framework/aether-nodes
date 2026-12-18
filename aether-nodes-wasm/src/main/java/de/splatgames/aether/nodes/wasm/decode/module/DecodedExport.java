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

import de.splatgames.aether.nodes.wasm.decode.internal.BoundedText;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Describes one decoded export name, external kind and raw unsigned index.
 *
 * <p>Duplicate names and out-of-range indices remain representable because they are validation concerns. Equality is by
 * object identity. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DecodedExport {

    /**
     * Module-absolute first byte of the export entry.
     */
    private final int offset;

    /**
     * Exact strict-UTF-8 export name.
     */
    @NotNull
    private final String name;

    /**
     * External index-space kind.
     */
    @NotNull
    private final ExternKind kind;

    /**
     * Raw unsigned index in the selected space.
     */
    private final long index;

    /**
     * Creates one decoder-owned immutable export.
     *
     * @param offset the non-negative entry offset
     * @param name the exact export name
     * @param kind the selected external kind
     * @param index the raw unsigned 32-bit index
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if an integer argument is outside its range
     */
    @ApiStatus.Internal
    public DecodedExport(final int offset, @NotNull final String name,
            @NotNull final ExternKind kind, final long index) {
        if (offset < 0 || index < 0 || index > 0xFFFF_FFFFL) {
            throw new IllegalArgumentException("export offset and index must be in range");
        }
        this.offset = offset;
        this.name = Objects.requireNonNull(name, "name");
        this.kind = Objects.requireNonNull(kind, "kind");
        this.index = index;
    }

    /**
     * Returns the module-absolute first byte of the export entry.
     *
     * @return the module-absolute first byte of the export entry
     */
    @Contract(pure = true)
    public int offset() {
        return this.offset;
    }

    /**
     * Returns the exact decoded export name.
     *
     * @return the exact decoded export name
     */
    @NotNull
    @Contract(pure = true)
    public String name() {
        return this.name;
    }

    /**
     * Returns the selected external index-space kind.
     *
     * @return the selected external index-space kind
     */
    @NotNull
    @Contract(pure = true)
    public ExternKind kind() {
        return this.kind;
    }

    /**
     * Returns the raw unsigned index in the selected space.
     *
     * @return the raw unsigned index in the selected space
     */
    @Contract(pure = true)
    public long index() {
        return this.index;
    }

    /**
     * Returns a bounded name, kind and index summary.
     *
     * @return a bounded name, kind and index summary
     */
    @NotNull
    @Override
    public String toString() {
        return "DecodedExport[name=" + BoundedText.of(this.name) + ", kind=" + this.kind
                + ", index=" + this.index + ']';
    }
}
