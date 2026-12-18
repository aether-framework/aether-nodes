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

package de.splatgames.aether.nodes.analysis;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Represents the result of declaring a symbol in one declaration environment.
 *
 * <p>The permitted set is closed forever, so callers may use an exhaustive pattern switch. An accepted declaration
 * carries its zero-based order within that environment. A duplicate records both the rejected symbol and the
 * declaration already present for the same name, namespace and normalised syntax context in a namespace without
 * overloads.
 *
 * <h2>Thread safety</h2>
 * Every result is immutable and is thread-safe when its symbols are thread-safe.
 *
 * @param <S> the declared symbol type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Resolution
 */
public sealed interface Declared<S extends Symbol> permits Declared.Ok, Declared.Duplicate {

    /**
     * Records an accepted declaration and its zero-based declaration order.
     *
     * @param <S> the declared symbol type
     * @param symbol the accepted symbol
     * @param ordinal the declaration order within the declaring environment
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Ok<S extends Symbol>(@NotNull S symbol, @Range(from = 0, to = Integer.MAX_VALUE) int ordinal)
            implements Declared<S> {

        /**
         * Rejects a null symbol or a negative declaration order.
         *
         * @throws NullPointerException if {@code symbol} is {@code null}
         * @throws IllegalArgumentException if {@code ordinal} is negative
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Ok {
            Objects.requireNonNull(symbol, "symbol");
            if (ordinal < 0) {
                throw new IllegalArgumentException("ordinal must not be negative: " + ordinal);
            }
        }
    }

    /**
     * Records a declaration rejected because an equivalent declaration already exists.
     *
     * <p>The two components may refer to the same object when the same symbol is declared twice.
     *
     * @param <S> the declared symbol type
     * @param rejected the symbol presented by the rejected declaration
     * @param existing the declaration already occupying the name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Duplicate<S extends Symbol>(@NotNull S rejected, @NotNull S existing) implements Declared<S> {

        /**
         * Rejects null symbol references while permitting identical references.
         *
         * @throws NullPointerException if {@code rejected} or {@code existing} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Duplicate {
            Objects.requireNonNull(rejected, "rejected");
            Objects.requireNonNull(existing, "existing");
        }
    }
}
