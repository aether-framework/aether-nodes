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

import de.splatgames.aether.nodes.wasm.type.TableType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Describes one defined table and its optional initializer expression.
 *
 * <p>The initializer is present only for the extended table-definition form. Equality is by object identity. Instances
 * are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DecodedTable {

    /**
     * Module-absolute first byte of the table entry.
     */
    private final int offset;

    /**
     * Decoded table type.
     */
    @NotNull
    private final TableType type;

    /**
     * Optional extended-form initializer.
     */
    @Nullable
    private final DecodedExpression init;

    /**
     * Creates one decoder-owned immutable table.
     *
     * @param offset the non-negative entry offset
     * @param type the decoded table type
     * @param init the optional extended-form initializer
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if {@code offset} is negative
     */
    @ApiStatus.Internal
    public DecodedTable(final int offset, @NotNull final TableType type, @Nullable final DecodedExpression init) {
        if (offset < 0) {
            throw new IllegalArgumentException("table offset must be non-negative: " + offset);
        }
        this.offset = offset;
        this.type = Objects.requireNonNull(type, "type");
        this.init = init;
    }

    /**
     * Returns the module-absolute first byte of the table entry.
     *
     * @return the module-absolute first byte of the table entry
     */
    @Contract(pure = true)
    public int offset() {
        return this.offset;
    }

    /**
     * Returns the decoded table type.
     *
     * @return the decoded table type
     */
    @NotNull
    @Contract(pure = true)
    public TableType type() {
        return this.type;
    }

    /**
     * Returns the extended-form initializer, or {@code null} for the short form.
     *
     * @return the extended-form initializer, or {@code null} for the short form
     */
    @Nullable
    @Contract(pure = true)
    public DecodedExpression init() {
        return this.init;
    }

    /**
     * Returns a bounded type and initializer-presence summary.
     *
     * @return a bounded type and initializer-presence summary
     */
    @NotNull
    @Override
    public String toString() {
        return "DecodedTable[type=" + this.type + ", initializer=" + (this.init != null) + ']';
    }
}
