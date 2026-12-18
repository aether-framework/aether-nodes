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

import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.internal.DebugNames;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Represents an abstract or module-defined WebAssembly heap type.
 *
 * <p>The permitted set is frozen for exhaustive matching. Defined types remain symbolic through a {@link TypeHandle};
 * their signed 33-bit type index is assigned only when the module is laid out. Implementations are immutable and
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public sealed interface HeapType permits AbsHeapType, HeapType.Indexed {

    /**
     * Names a module-defined type through its symbolic handle.
     *
     * <p>Equality follows handle identity and never traverses the defined type, keeping comparison, hashing and
     * rendering bounded. Instances are immutable and thread-safe.
     *
     * @param type the symbolic defined-type handle
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Indexed(@NotNull TypeHandle type) implements HeapType {

        /**
         * Rejects an absent symbolic handle.
         *
         * @throws NullPointerException if {@code type} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Indexed {
            Objects.requireNonNull(type, "type");
        }

        /**
         * Compares symbolic handles by their identity equality.
         *
         * @param other the candidate value
         * @return {@code true} for another indexed heap type carrying the same handle instance
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return this == other || other instanceof Indexed indexed && type().equals(indexed.type());
        }

        /**
         * Returns the handle's deterministic identity hash.
         *
         * @return {@link TypeHandle#hashCode()}
         */
        @Override
        public int hashCode() {
            return type().hashCode();
        }

        /**
         * Returns the bounded escaped symbolic type name.
         *
         * @return a dollar-prefixed debug name
         */
        @NotNull
        @Override
        public String toString() {
            return DebugNames.render(type().debugName());
        }
    }
}
