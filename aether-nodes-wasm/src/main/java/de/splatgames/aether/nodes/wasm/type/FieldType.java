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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Represents storage and mutability of an experimental WebAssembly GC aggregate field.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param storage the field's full-width or packed storage type
 * @param mutability whether assignments after initialization are permitted
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public record FieldType(@NotNull StorageType storage, @NotNull Mutability mutability) {

    /**
     * Rejects absent components.
     *
     * @throws NullPointerException if {@code storage} or {@code mutability} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FieldType {
        Objects.requireNonNull(storage, "storage");
        Objects.requireNonNull(mutability, "mutability");
    }

    /**
     * Compares storage and mutability structurally.
     *
     * @param other the candidate value
     * @return {@code true} for another field with equal components
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof FieldType field
                && storage().equals(field.storage())
                && mutability() == field.mutability();
    }

    /**
     * Hashes storage and the frozen mutability ordinal in declaration order.
     *
     * @return {@code 31 * storageHash + mutabilityOrdinal}
     */
    @Override
    public int hashCode() {
        return 31 * storage().hashCode() + mutability().ordinal();
    }

    /**
     * Returns the WebAssembly text-format field payload.
     *
     * @return the bare storage type for a constant or a parenthesized {@code mut} type for a variable
     */
    @NotNull
    @Override
    public String toString() {
        return mutability() == Mutability.CONST ? storage().toString() : "(mut " + storage() + ')';
    }
}
