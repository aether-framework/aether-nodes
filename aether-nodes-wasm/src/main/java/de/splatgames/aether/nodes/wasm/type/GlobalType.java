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

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Represents the value type and mutability of a WebAssembly global.
 *
 * <p>The stack-only bottom marker is not a declared runtime type and is rejected. Instances are immutable and
 * thread-safe.
 *
 * @param type the declared runtime value type
 * @param mutability whether assignments after initialization are permitted
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record GlobalType(@NotNull ValType type, @NotNull Mutability mutability) {

    /**
     * Rejects absent components and the stack-only bottom marker.
     *
     * @throws NullPointerException if {@code type} or {@code mutability} is {@code null}
     * @throws IllegalArgumentException if {@code type} is {@link ValType.Bottom}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public GlobalType {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(mutability, "mutability");
        if (type == ValType.Bottom.INSTANCE) {
            throw new IllegalArgumentException("global type is the stack-only bottom type");
        }
    }

    /**
     * Compares the structural value type and mutability.
     *
     * @param other the candidate value
     * @return {@code true} for another global type with equal components
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof GlobalType global
                && type().equals(global.type())
                && mutability() == global.mutability();
    }

    /**
     * Hashes the value type and frozen mutability ordinal deterministically.
     *
     * @return {@code 31 * typeHash + mutabilityOrdinal}
     */
    @Override
    public int hashCode() {
        return 31 * TypeHashes.valType(type()) + mutability().ordinal();
    }

    /**
     * Returns the WebAssembly text-format global type.
     *
     * @return the bare value type for a constant or a parenthesized {@code mut} type for a variable
     */
    @NotNull
    @Override
    public String toString() {
        return mutability() == Mutability.CONST ? type().toString() : "(mut " + type() + ')';
    }
}
