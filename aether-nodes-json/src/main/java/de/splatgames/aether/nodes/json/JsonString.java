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

import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Holds exact UTF-16 string content as a JSON value.
 *
 * <p>Every UTF-16 sequence is accepted, including control characters and unpaired surrogates. Serialization escapes all
 * required control characters and unpaired surrogates, while retaining valid pairs. The record is immutable and
 * thread-safe.
 *
 * @param value the exact decoded string content
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JsonValue
 */
public record JsonString(@NotNull String value) implements JsonValue {

    /**
     * Rejects a null string value.
     *
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public JsonString {
        Objects.requireNonNull(value, "value");
    }

    /**
     * Compares exact UTF-16 string content.
     *
     * @param other the candidate value
     * @return {@code true} for another JSON string with equal content
     */
    @Override
    public boolean equals(@org.jetbrains.annotations.Nullable final Object other) {
        return this == other || other instanceof JsonString string && this.value.equals(string.value);
    }

    /**
     * Computes the specified {@link String} content hash.
     *
     * @return the deterministic UTF-16 string hash
     */
    @Override
    public int hashCode() {
        return this.value.hashCode();
    }

    /**
     * Returns compact quoted JSON bounded to a surrogate-safe prefix.
     *
     * @return the complete text when short enough, otherwise at most 259 UTF-16 units ending in three dots
     */
    @NotNull
    @Override
    public String toString() {
        return JsonPrinter.bounded(this);
    }
}
