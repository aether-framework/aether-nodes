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
 * Represents the element reference and unsigned limits of a WebAssembly table.
 *
 * <p>A non-nullable element is representable; its required initializer is a builder rule. Entry caps and limit ordering
 * are checked by builders and validators rather than by this value. Instances are immutable and thread-safe.
 *
 * @param element the table element reference type
 * @param limits the unsigned table-entry limits
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Limits
 */
public record TableType(@NotNull RefType element, @NotNull Limits limits) {

    /**
     * Rejects absent components without applying semantic table validation.
     *
     * @throws NullPointerException if {@code element} or {@code limits} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public TableType {
        Objects.requireNonNull(element, "element");
        Objects.requireNonNull(limits, "limits");
    }

    /**
     * Compares the structural element and limit values.
     *
     * @param other the candidate value
     * @return {@code true} for another table type with equal components
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof TableType table
                && element().equals(table.element())
                && limits().equals(table.limits());
    }

    /**
     * Hashes element and limits in declaration order.
     *
     * @return {@code 31 * elementHash + limitsHash}
     */
    @Override
    public int hashCode() {
        return 31 * element().hashCode() + limits().hashCode();
    }

    /**
     * Returns the WebAssembly text-format table type.
     *
     * @return text in the form {@code (table i32 1 funcref)}
     */
    @NotNull
    @Override
    public String toString() {
        return "(table " + limits() + ' ' + element() + ')';
    }
}
