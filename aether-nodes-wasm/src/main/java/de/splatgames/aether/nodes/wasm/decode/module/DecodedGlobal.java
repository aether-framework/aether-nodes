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

import de.splatgames.aether.nodes.wasm.type.GlobalType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Describes one defined global and its initializer expression.
 *
 * <p>The decoder checks expression structure but leaves constant-expression validity to validation. Equality is by
 * object
 * identity. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DecodedGlobal {

    /**
     * Module-absolute first byte of the global entry.
     */
    private final int offset;

    /**
     * Decoded global type.
     */
    @NotNull
    private final GlobalType type;

    /**
     * Decoded initializer expression.
     */
    @NotNull
    private final DecodedExpression init;

    /**
     * Creates one decoder-owned immutable global.
     *
     * @param offset the non-negative entry offset
     * @param type the decoded global type
     * @param init the structurally decoded initializer
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code offset} is negative
     */
    @ApiStatus.Internal
    public DecodedGlobal(final int offset, @NotNull final GlobalType type, @NotNull final DecodedExpression init) {
        if (offset < 0) {
            throw new IllegalArgumentException("global offset must be non-negative: " + offset);
        }
        this.offset = offset;
        this.type = Objects.requireNonNull(type, "type");
        this.init = Objects.requireNonNull(init, "init");
    }

    /**
     * Returns the module-absolute first byte of the global entry.
     *
     * @return the module-absolute first byte of the global entry
     */
    @Contract(pure = true)
    public int offset() {
        return this.offset;
    }

    /**
     * Returns the decoded global type.
     *
     * @return the decoded global type
     */
    @NotNull
    @Contract(pure = true)
    public GlobalType type() {
        return this.type;
    }

    /**
     * Returns the structurally decoded initializer expression.
     *
     * @return the structurally decoded initializer expression
     */
    @NotNull
    @Contract(pure = true)
    public DecodedExpression init() {
        return this.init;
    }

    /**
     * Returns a bounded summary containing the global type and initializer offset.
     *
     * @return a bounded summary containing the global type and initializer offset
     */
    @NotNull
    @Override
    public String toString() {
        return "DecodedGlobal[type=" + this.type + ", initOffset=" + this.init.offset() + ']';
    }
}
