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

package de.splatgames.aether.nodes.json;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Represents either JSON boolean literal.
 *
 * <p>The two constants are the frozen complete set. Enum instances are immutable and thread-safe. Their inherited enum
 * hash codes are identity-based; JSON containers substitute deterministic Boolean hashes when combining children.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JsonValue
 */
public enum JsonBoolean implements JsonValue {

    /**
     * Represents the JSON literal {@code true}.
     */
    TRUE(true),

    /**
     * Represents the JSON literal {@code false}.
     */
    FALSE(false);

    /**
     * Primitive value represented by the constant.
     */
    private final boolean value;

    /**
     * Creates one frozen boolean constant.
     *
     * @param value the represented primitive value
     */
    JsonBoolean(final boolean value) {
        this.value = value;
    }

    /**
     * Returns the primitive boolean value.
     *
     * @return {@code true} only for {@link #TRUE}
     */
    @Contract(pure = true)
    public boolean value() {
        return this.value;
    }

    /**
     * Selects the canonical constant for a primitive value.
     *
     * @param value the primitive value
     * @return {@link #TRUE} or {@link #FALSE}
     */
    @NotNull
    @Contract(pure = true)
    public static JsonBoolean of(final boolean value) {
        return value ? TRUE : FALSE;
    }

    /**
     * Returns the lower-case JSON literal.
     *
     * @return {@code "true"} or {@code "false"}
     */
    @NotNull
    @Override
    public String toString() {
        return this.value ? "true" : "false";
    }
}
