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
 * Represents an immutable configuration string without normalization.
 *
 * @param value the verbatim string value
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ConfigValue
 */
public record StringValue(@NotNull String value) implements ConfigValue {

    /**
     * Validates and creates a string value.
     *
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public StringValue {
        Objects.requireNonNull(value, "value");
    }

    /**
     * Creates a value from a verbatim string.
     *
     * @param value the string to retain
     * @return a new string value
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    public static StringValue of(@NotNull final String value) {
        return new StringValue(value);
    }

    /**
     * Returns the built-in string type name.
     *
     * @return {@code string}
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String typeName() {
        return "string";
    }

    /**
     * Compares the verbatim string without normalization.
     *
     * @param other the value to compare with
     * @return {@code true} when {@code other} is a string with equal content
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Override
    @Contract(pure = true)
    public boolean sameAs(@NotNull final ConfigValue other) {
        Objects.requireNonNull(other, "other");
        return other instanceof final StringValue stringValue && this.value.equals(stringValue.value);
    }
}
