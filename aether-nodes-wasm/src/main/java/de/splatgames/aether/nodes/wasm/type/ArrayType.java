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
 * Represents the element field of an experimental WebAssembly GC array body.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param element the array element storage and mutability
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FieldType
 */
@ApiStatus.Experimental
public record ArrayType(@NotNull FieldType element) implements CompositeType {

    /**
     * Rejects an absent element field.
     *
     * @throws NullPointerException if {@code element} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ArrayType {
        Objects.requireNonNull(element, "element");
    }

    /**
     * Compares the structural element field.
     *
     * @param other the candidate value
     * @return {@code true} for another array with an equal element field
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof ArrayType array && element().equals(array.element());
    }

    /**
     * Separates array hashes from field hashes deterministically.
     *
     * @return {@code 31 * elementHash + 7}
     */
    @Override
    public int hashCode() {
        return 31 * element().hashCode() + 7;
    }

    /**
     * Returns the WebAssembly text-format array body.
     *
     * @return text in the form {@code (array (mut i16))}
     */
    @NotNull
    @Override
    public String toString() {
        return "(array " + element() + ')';
    }
}
