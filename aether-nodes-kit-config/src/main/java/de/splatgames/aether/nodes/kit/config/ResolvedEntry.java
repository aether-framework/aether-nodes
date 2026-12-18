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

package de.splatgames.aether.nodes.kit.config;

import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import de.splatgames.aether.nodes.kit.config.value.NullValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Associates one normalized resolved leaf path with its value and provenance.
 *
 * <p>Entries are immutable and thread-safe. Equality is structural. Hashing substitutes a fixed value for configuration
 * null because its enum identity hash is process-specific.
 *
 * @param path the normalized leaf path
 * @param value the resolved value, including a poisoned unknown after a conflict
 * @param provenance the definitions that produced the value
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ResolvedConfig
 */
public record ResolvedEntry(@NotNull ConfigPath path,
        @NotNull ConfigValue value,
        @NotNull ConfigProvenance provenance
) {

    /**
     * Deterministic replacement for the enum identity hash of configuration null.
     */
    private static final int NULL_VALUE_HASH = 0x6E756C6C;

    /**
     * Validates and creates one resolved entry.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ResolvedEntry {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(provenance, "provenance");
    }

    /**
     * Compares the path, value, and provenance structurally.
     *
     * @param other the candidate value
     * @return {@code true} when all three components are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final ResolvedEntry entry
                && this.path.equals(entry.path)
                && this.value.equals(entry.value)
                && this.provenance.equals(entry.provenance));
    }

    /**
     * Returns a deterministic hash over the path, value, and provenance.
     *
     * @return the structural component hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        final int valueHash = this.value == NullValue.INSTANCE ? NULL_VALUE_HASH : this.value.hashCode();
        return 31 * (31 * this.path.hashCode() + valueHash) + this.provenance.hashCode();
    }

    /**
     * Returns a concise assignment and provenance kind.
     *
     * @return text in the form {@code ResolvedEntry[server.port = IntegerValue[value=8080], OVERRIDDEN]}
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String toString() {
        return "ResolvedEntry[" + this.path + " = " + this.value + ", " + this.provenance.kind() + "]";
    }
}
