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

package de.splatgames.aether.nodes.kit.config.value;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.Set;

/**
 * Carries a user-defined value under a non-built-in type name.
 *
 * <p>Equality and sameness compare the type name and delegate payload comparison to {@link Object#equals(Object)}. A
 * payload must not be a {@link ConfigValue}; use the built-in value directly so structural operations remain iterative.
 * The caller is responsible for ensuring that every other payload and its equality, hash, and
 * text representation remain immutable, thread-safe, and suitable for sharing as part of a configuration value.
 *
 * @param value the non-null user-defined payload, not a configuration value
 * @param typeName the non-empty type name, distinct from every built-in name
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ConfigValue
 */
public record OpaqueValue(@NotNull Object value, @NotNull String typeName) implements ConfigValue {

    /**
     * The names reserved by the nine built-in non-opaque value kinds.
     */
    @NotNull
    private static final Set<String> BUILT_IN_NAMES = Set.of(
            "null", "boolean", "integer", "float", "string", "list", "table", "unknown", "deferred");

    /**
     * Validates and creates an opaque value.
     *
     * @throws NullPointerException if {@code value} or {@code typeName} is {@code null}
     * @throws IllegalArgumentException if {@code value} is a configuration value, or {@code typeName} is empty or
     *                                  reserved by a built-in value kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public OpaqueValue {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(typeName, "typeName");
        if (value instanceof ConfigValue) {
            throw new IllegalArgumentException(
                    "opaque payload must not be a ConfigValue; use a built-in configuration value");
        }
        if (typeName.isEmpty()) {
            throw new IllegalArgumentException("opaque type name must not be empty");
        }
        if (BUILT_IN_NAMES.contains(typeName)) {
            throw new IllegalArgumentException("opaque type name is reserved: " + typeName);
        }
    }

    /**
     * Compares the exact type name and payload equality.
     *
     * @param other the value to compare with
     * @return {@code true} when {@code other} has the same type name and an equal payload
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Override
    @Contract(pure = true)
    public boolean sameAs(@NotNull final ConfigValue other) {
        Objects.requireNonNull(other, "other");
        return other instanceof final OpaqueValue opaque
                && this.typeName.equals(opaque.typeName)
                && this.value.equals(opaque.value);
    }
}
