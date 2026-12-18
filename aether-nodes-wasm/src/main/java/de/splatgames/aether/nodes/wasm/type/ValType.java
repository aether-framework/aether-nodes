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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Represents a WebAssembly runtime value type or the stack-only unreachable marker.
 *
 * <p>The permitted set is frozen for exhaustive pattern matching. Numeric and vector values are defaultable. A
 * reference is defaultable exactly when it is nullable. {@link Bottom} is valid only in stack-analysis reports and is
 * rejected by
 * function, global and storage declarations.
 *
 * <p>Implementations are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public sealed interface ValType permits NumType, VecType, RefType, ValType.Bottom {

    /**
     * Reports whether a declaration may synthesize this type's default value.
     *
     * @return {@code true} for numeric, vector and nullable reference values
     */
    @Contract(pure = true)
    boolean isDefaultable();

    /**
     * Represents the polymorphic stack entry available after unreachable code.
     *
     * <p>The marker appears only in stack reports and is immutable and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Bottom implements ValType {
        /**
         * The sole stack-only bottom marker.
         */
        INSTANCE;

        /**
         * Reports that the stack-only marker cannot initialize a declared value.
         *
         * @return {@code false}
         */
        @Override
        public boolean isDefaultable() {
            return false;
        }

        /**
         * Returns the compact stack-report spelling.
         *
         * @return {@code bot}
         */
        @NotNull
        @Override
        public String toString() {
            return "bot";
        }
    }
}
