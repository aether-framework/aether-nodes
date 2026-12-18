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
 * Represents an immutable signed 64-bit configuration integer.
 *
 * @param value the signed integer value
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ConfigValue
 */
public record IntegerValue(long value) implements ConfigValue {

    /**
     * Creates an integer value.
     *
     * @param value the signed primitive value
     * @return a new integer value
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    public static IntegerValue of(final long value) {
        return new IntegerValue(value);
    }

    /**
     * Returns the built-in integer type name.
     *
     * @return {@code integer}
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String typeName() {
        return "integer";
    }

    /**
     * Compares the signed primitive value without numeric coercion.
     *
     * @param other the value to compare with
     * @return {@code true} when {@code other} is an integer with the same primitive value
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Override
    @Contract(pure = true)
    public boolean sameAs(@NotNull final ConfigValue other) {
        Objects.requireNonNull(other, "other");
        return other instanceof final IntegerValue integerValue && this.value == integerValue.value;
    }
}
