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

/**
 * Represents an immutable configuration boolean.
 *
 * @param value the boolean value
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ConfigValue
 */
public record BooleanValue(boolean value) implements ConfigValue {

    /**
     * Shared value for {@code true}.
     */
    @NotNull
    public static final BooleanValue TRUE = new BooleanValue(true);

    /**
     * Shared value for {@code false}.
     */
    @NotNull
    public static final BooleanValue FALSE = new BooleanValue(false);

    /**
     * Returns the shared value for a primitive boolean.
     *
     * @param value the primitive value
     * @return {@link #TRUE} or {@link #FALSE}
     */
    @Contract(pure = true)
    @NotNull
    public static BooleanValue of(final boolean value) {
        return value ? TRUE : FALSE;
    }

    /**
     * Returns the built-in boolean type name.
     *
     * @return {@code boolean}
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String typeName() {
        return "boolean";
    }

    /**
     * Compares the primitive boolean value.
     *
     * @param other the value to compare with
     * @return {@code true} when {@code other} is a boolean with the same primitive value
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Override
    @Contract(pure = true)
    public boolean sameAs(@NotNull final ConfigValue other) {
        Objects.requireNonNull(other, "other");
        return other instanceof final BooleanValue booleanValue && this.value == booleanValue.value;
    }
}
