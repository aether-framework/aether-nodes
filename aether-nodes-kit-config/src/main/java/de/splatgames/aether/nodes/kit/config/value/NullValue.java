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
 * Represents the single configuration null value.
 *
 * <p>The singleton is immutable and thread-safe. Its enum hash is identity-based by Java's enum contract; list and
 * table
 * hashes substitute a deterministic constant whenever they contain it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ConfigValue
 */
public enum NullValue implements ConfigValue {

    /**
     * The sole configuration null value.
     */
    INSTANCE;

    /**
     * Returns the built-in null type name.
     *
     * @return {@code null}
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String typeName() {
        return "null";
    }

    /**
     * Tests whether another value is configuration null.
     *
     * @param other the value to compare with
     * @return {@code true} only for {@link #INSTANCE}
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Override
    @Contract(pure = true)
    public boolean sameAs(@NotNull final ConfigValue other) {
        Objects.requireNonNull(other, "other");
        return other instanceof NullValue;
    }

    /**
     * Returns a concise rendering suitable for definition dumps.
     *
     * @return {@code NullValue}
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String toString() {
        return "NullValue";
    }
}
