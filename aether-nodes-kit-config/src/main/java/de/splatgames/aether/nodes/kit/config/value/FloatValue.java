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
 * Represents an immutable IEEE 754 binary64 configuration value.
 *
 * <p>NaN values are accepted and compare equal to other NaN values. Positive and negative zero are distinct. These are
 * the equality and hash semantics supplied by a Java record with a {@code double} component.
 *
 * @param value the binary64 value, including NaN or infinity
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ConfigValue
 */
public record FloatValue(double value) implements ConfigValue {

    /**
     * Creates a floating-point value.
     *
     * @param value the binary64 primitive value
     * @return a new floating-point value
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    public static FloatValue of(final double value) {
        return new FloatValue(value);
    }

    /**
     * Returns the built-in floating-point type name.
     *
     * @return {@code float}
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String typeName() {
        return "float";
    }

    /**
     * Compares values with {@link Double#compare(double, double)} and without numeric coercion.
     *
     * @param other the value to compare with
     * @return {@code true} when {@code other} is a float with the same binary64 equality value
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Override
    @Contract(pure = true)
    public boolean sameAs(@NotNull final ConfigValue other) {
        Objects.requireNonNull(other, "other");
        return other instanceof final FloatValue floatValue
                && Double.compare(this.value, floatValue.value) == 0;
    }
}
