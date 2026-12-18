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
 * Represents full-width or packed storage in an experimental WebAssembly GC field.
 *
 * <p>The permitted set is frozen for exhaustive matching. Implementations are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public sealed interface StorageType permits StorageType.Value, StorageType.Packed {

    /**
     * Stores one real WebAssembly runtime value type.
     *
     * @param type the stored value type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Value(@NotNull ValType type) implements StorageType {

        /**
         * Rejects an absent type and the stack-only bottom marker.
         *
         * @throws NullPointerException if {@code type} is {@code null}
         * @throws IllegalArgumentException if {@code type} is {@link ValType.Bottom}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Value {
            Objects.requireNonNull(type, "type");
            if (type == ValType.Bottom.INSTANCE) {
                throw new IllegalArgumentException("storage value is the stack-only bottom type");
            }
        }

        /**
         * Compares the structural stored value type.
         *
         * @param other the candidate value
         * @return {@code true} for another value storage with the same type
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return this == other || other instanceof Value value && type().equals(value.type());
        }

        /**
         * Returns the deterministic value-type hash.
         *
         * @return the shared type-vocabulary hash
         */
        @Override
        public int hashCode() {
            return TypeHashes.valType(type());
        }

        /**
         * Returns the stored value's WebAssembly text spelling.
         *
         * @return the stored type's text spelling
         */
        @NotNull
        @Override
        public String toString() {
            return type().toString();
        }
    }

    /**
     * Stores a packed eight-bit or sixteen-bit integer.
     *
     * @param type the packed storage width
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Packed(@NotNull PackedType type) implements StorageType {

        /**
         * Rejects an absent packed width.
         *
         * @throws NullPointerException if {@code type} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Packed {
            Objects.requireNonNull(type, "type");
        }

        /**
         * Compares the packed storage width.
         *
         * @param other the candidate value
         * @return {@code true} for another packed storage with the same width
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return this == other || other instanceof Packed packed && type() == packed.type();
        }

        /**
         * Hashes the frozen packed-type ordinal in a separate family.
         *
         * @return {@code 0x50 + type.ordinal()}
         */
        @Override
        public int hashCode() {
            return 0x50 + type().ordinal();
        }

        /**
         * Returns the packed width's WebAssembly text spelling.
         *
         * @return {@code i8} or {@code i16}
         */
        @NotNull
        @Override
        public String toString() {
            return type().toString();
        }
    }
}
