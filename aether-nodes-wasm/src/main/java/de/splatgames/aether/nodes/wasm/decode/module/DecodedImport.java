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
import de.splatgames.aether.nodes.wasm.type.GlobalType;
import de.splatgames.aether.nodes.wasm.type.MemoryType;
import de.splatgames.aether.nodes.wasm.type.TableType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Describes one decoded import and the descriptor selected by its external kind.
 *
 * <p>Function and tag imports expose a raw unsigned type index; table, memory and global imports expose exactly one
 * non-null structural descriptor. Index validity is intentionally not checked during binary decoding. Equality is by
 * object identity. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DecodedImport {

    /**
     * Module-absolute first byte of the import entry.
     */
    private final int offset;

    /**
     * Exact strict-UTF-8 module name.
     */
    @NotNull
    private final String module;

    /**
     * Exact strict-UTF-8 field name.
     */
    @NotNull
    private final String name;

    /**
     * External index-space kind.
     */
    @NotNull
    private final ExternKind kind;

    /**
     * Raw unsigned type index for function and tag imports, otherwise {@code -1}.
     */
    private final long typeIndex;

    /**
     * Table descriptor for a table import.
     */
    @Nullable
    private final TableType table;

    /**
     * Memory descriptor for a memory import.
     */
    @Nullable
    private final MemoryType memory;

    /**
     * Global descriptor for a global import.
     */
    @Nullable
    private final GlobalType global;

    /**
     * Creates one decoder-owned immutable import.
     *
     * @param offset the non-negative module-absolute entry offset
     * @param module the exact module name
     * @param name the exact field name
     * @param kind the external kind
     * @param typeIndex the raw unsigned type index for functions and tags, otherwise {@code -1}
     * @param table the table descriptor only for table imports
     * @param memory the memory descriptor only for memory imports
     * @param global the global descriptor only for global imports
     * @throws NullPointerException if a required reference is {@code null}
     * @throws IllegalArgumentException if the offset, index sentinel or descriptor combination is inconsistent
     */
    @ApiStatus.Internal
    public DecodedImport(final int offset, @NotNull final String module, @NotNull final String name,
                  @NotNull final ExternKind kind, final long typeIndex, @Nullable final TableType table,
                  @Nullable final MemoryType memory, @Nullable final GlobalType global) {
        if (offset < 0) {
            throw new IllegalArgumentException("import offset must be non-negative: " + offset);
        }
        this.offset = offset;
        this.module = Objects.requireNonNull(module, "module");
        this.name = Objects.requireNonNull(name, "name");
        this.kind = Objects.requireNonNull(kind, "kind");
        final boolean indexed = kind == ExternKind.FUNC || kind == ExternKind.TAG;
        if (indexed != (typeIndex >= 0 && typeIndex <= 0xFFFF_FFFFL)) {
            throw new IllegalArgumentException("type index is present exactly for function and tag imports");
        }
        final int descriptors = (table == null ? 0 : 1) + (memory == null ? 0 : 1) + (global == null ? 0 : 1);
        final boolean needsDescriptor = kind == ExternKind.TABLE || kind == ExternKind.MEMORY
                || kind == ExternKind.GLOBAL;
        if (descriptors != (needsDescriptor ? 1 : 0)
                || kind == ExternKind.TABLE != (table != null)
                || kind == ExternKind.MEMORY != (memory != null)
                || kind == ExternKind.GLOBAL != (global != null)) {
            throw new IllegalArgumentException("exactly the descriptor selected by the import kind must be present");
        }
        this.typeIndex = typeIndex;
        this.table = table;
        this.memory = memory;
        this.global = global;
    }

    /**
     * Returns the module-absolute first byte of the import entry.
     *
     * @return the module-absolute first byte of the import entry
     */
    @Contract(pure = true)
    public int offset() {
        return this.offset;
    }

    /**
     * Returns the exact decoded import module name.
     *
     * @return the exact decoded import module name
     */
    @NotNull
    @Contract(pure = true)
    public String module() {
        return this.module;
    }

    /**
     * Returns the exact decoded import field name.
     *
     * @return the exact decoded import field name
     */
    @NotNull
    @Contract(pure = true)
    public String name() {
        return this.name;
    }

    /**
     * Returns the external index-space kind.
     *
     * @return the external index-space kind
     */
    @NotNull
    @Contract(pure = true)
    public ExternKind kind() {
        return this.kind;
    }

    /**
     * Returns the unsigned type index for function and tag imports, otherwise {@code -1}.
     *
     * @return the unsigned type index for function and tag imports, otherwise {@code -1}
     */
    @Contract(pure = true)
    public long typeIndex() {
        return this.typeIndex;
    }

    /**
     * Returns the table descriptor for a table import, otherwise {@code null}.
     *
     * @return the table descriptor for a table import, otherwise {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public TableType table() {
        return this.table;
    }

    /**
     * Returns the memory descriptor for a memory import, otherwise {@code null}.
     *
     * @return the memory descriptor for a memory import, otherwise {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public MemoryType memory() {
        return this.memory;
    }

    /**
     * Returns the global descriptor for a global import, otherwise {@code null}.
     *
     * @return the global descriptor for a global import, otherwise {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public GlobalType global() {
        return this.global;
    }

    /**
     * Returns a bounded module, field and kind summary.
     *
     * @return a bounded module, field and kind summary
     */
    @NotNull
    @Override
    public String toString() {
        return "DecodedImport[module=" + BoundedText.of(this.module) + ", name=" + BoundedText.of(this.name)
                + ", kind=" + this.kind + ']';
    }
}
