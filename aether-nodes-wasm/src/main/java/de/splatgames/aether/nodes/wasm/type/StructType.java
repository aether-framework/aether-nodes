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
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Represents an ordered experimental WebAssembly GC structure body.
 *
 * <p>The input list is copied and returned as an unmodifiable value. Field-count limits are host-profile concerns and
 * are checked by builders and validators rather than by the value itself.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=wasmGcTypes :
 * final StructType type = new StructType(List.of(
 *         new FieldType(new StorageType.Packed(PackedType.I8), Mutability.VAR),
 *         new FieldType(new StorageType.Value(RefType.ANYREF), Mutability.CONST)));
 * return type.toString();
 * }
 * <!-- @formatter:on -->
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param fields the ordered aggregate fields
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FieldType
 */
@ApiStatus.Experimental
public record StructType(@NotNull @Unmodifiable List<FieldType> fields) implements CompositeType {

    /**
     * Copies the field list before storing it.
     *
     * @throws NullPointerException if {@code fields} or one of its elements is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public StructType {
        fields = List.copyOf(fields);
    }

    /**
     * Compares the ordered field sequence structurally.
     *
     * @param other the candidate value
     * @return {@code true} for another structure with equal fields in the same order
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof StructType structure && fields().equals(structure.fields());
    }

    /**
     * Folds field hashes in encounter order from an initial value of one.
     *
     * @return the deterministic ordered field hash
     */
    @Override
    public int hashCode() {
        int result = 1;
        for (final FieldType field : fields()) {
            result = 31 * result + field.hashCode();
        }
        return result;
    }

    /**
     * Returns the bounded WebAssembly text-format structure body.
     *
     * @return text in the form {@code (struct (field i32) (field (mut i8)))}
     */
    @NotNull
    @Override
    public String toString() {
        final StringBuilder result = new StringBuilder("(struct");
        for (final FieldType field : fields()) {
            result.append(" (field ").append(field).append(')');
        }
        return result.append(')').toString();
    }
}
