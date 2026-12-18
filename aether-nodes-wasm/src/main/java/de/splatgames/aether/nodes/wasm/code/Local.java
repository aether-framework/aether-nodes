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

package de.splatgames.aether.nodes.wasm.code;

import de.splatgames.aether.nodes.wasm.internal.DebugNames;
import de.splatgames.aether.nodes.wasm.type.ValType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Identifies one parameter or local in a WebAssembly function body.
 *
 * <p>Code builders create locals and accept only the exact instances they created. A caller-created local is therefore
 * rejected even when its index, type and debug name equal those of a body-owned local. Equality and hashing use object
 * identity. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CodeBuilder#param(int)
 * @see CodeBuilder#newLocal(ValType, String)
 */
public final class Local {

    /**
     * Zero-based index in the function's combined parameter and local space.
     */
    private final int index;

    /**
     * Declared value type.
     */
    @NotNull
    private final ValType type;

    /**
     * Optional arbitrary name used only for diagnostics and debugging.
     */
    @Nullable
    private final String debugName;

    /**
     * Creates a local identity for a code builder.
     *
     * <p>Framework code invokes the constructor for parameters and declarations. Direct invocation creates a local that
     * no code builder owns and therefore every code builder rejects.
     *
     * @param index the non-negative combined parameter and local index
     * @param type the declared value type
     * @param debugName the optional arbitrary debug name
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if {@code index} is negative or {@code type} is the stack-only bottom type
     */
    @ApiStatus.Internal
    public Local(
            @Range(from = 0, to = Integer.MAX_VALUE) final int index,
            @NotNull final ValType type,
            @Nullable final String debugName) {
        if (index < 0) {
            throw new IllegalArgumentException("local index must not be negative: " + index);
        }
        this.type = Objects.requireNonNull(type, "type");
        if (type == ValType.Bottom.INSTANCE) {
            throw new IllegalArgumentException("bot is not a declarable value type");
        }
        this.index = index;
        this.debugName = debugName;
    }

    /**
     * Returns the zero-based combined parameter and local index.
     *
     * @return the non-negative local index
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    @Contract(pure = true)
    public int index() {
        return this.index;
    }

    /**
     * Returns the declared WebAssembly value type.
     *
     * @return the non-bottom value type
     */
    @NotNull
    @Contract(pure = true)
    public ValType type() {
        return this.type;
    }

    /**
     * Returns the optional arbitrary debug name.
     *
     * @return the supplied name, or {@code null} for an unnamed local or parameter
     */
    @Nullable
    @Contract(pure = true)
    public String debugName() {
        return this.debugName;
    }

    /**
     * Returns a bounded WebAssembly-text-style local description.
     *
     * @return the index and type, followed by the rendered debug name when present
     */
    @NotNull
    @Override
    public String toString() {
        final String base = "local " + this.index + " " + this.type;
        if (this.debugName == null) {
            return base;
        }
        return base + " " + DebugNames.render(this.debugName);
    }
}
