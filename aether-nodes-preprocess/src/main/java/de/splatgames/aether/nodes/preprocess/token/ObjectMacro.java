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

package de.splatgames.aether.nodes.preprocess.token;

import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.hygiene.HygieneMode;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Defines an immutable object-like macro whose name is replaced by a token body.
 *
 * <p>The body token kinds and spellings are authoritative. Source spans contribute provenance only when live in the
 * current run. Expansion rescans the replacement tokens while the macro name is hidden from itself.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe when the body input is immutable, as every framework token input is.
 *
 * @param name the non-empty exact macro name
 * @param body the authoritative replacement-token slice
 * @param definition optional provenance for the complete definition
 * @param hygiene the requested expansion hygiene mode
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FunctionMacro
 */
public record ObjectMacro(@NotNull String name,
        @NotNull TokenSlice body,
        @Nullable Span definition,
        @NotNull HygieneMode hygiene) implements MacroDefinition {

    /**
     * Validates the name and required components.
     *
     * @throws NullPointerException if {@code name}, {@code body}, or {@code hygiene} is {@code null}
     * @throws IllegalArgumentException if {@code name} is empty
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ObjectMacro {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(hygiene, "hygiene");
        if (name.isEmpty()) {
            throw new IllegalArgumentException("name must not be empty");
        }
    }

    /**
     * Creates an object-like macro without source provenance or hygiene.
     *
     * @param name the non-empty exact macro name
     * @param body the authoritative replacement-token slice
     * @return a new immutable definition
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code name} is empty
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static ObjectMacro of(@NotNull final String name, @NotNull final TokenSlice body) {
        return new ObjectMacro(name, body, null, HygieneMode.NONE);
    }

    /**
     * Compares all components while treating hygiene as a stable enum value.
     *
     * @param other the candidate value
     * @return {@code true} when every component agrees
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof ObjectMacro macro
                && this.name.equals(macro.name)
                && this.body.equals(macro.body)
                && Objects.equals(this.definition, macro.definition)
                && this.hygiene == macro.hygiene;
    }

    /**
     * Hashes all components deterministically, using the hygiene ordinal rather than enum identity.
     *
     * @return the stable component hash
     */
    @Override
    public int hashCode() {
        int result = this.name.hashCode();
        result = 31 * result + this.body.hashCode();
        result = 31 * result + Objects.hashCode(this.definition);
        result = 31 * result + this.hygiene.ordinal();
        return result;
    }

    /**
     * Returns a bounded summary without dumping replacement text.
     *
     * @return the name and body token count
     */
    @NotNull
    @Override
    public String toString() {
        return "ObjectMacro[" + bounded(this.name) + ", " + this.body.size() + " body tokens]";
    }

    /**
     * Bounds a displayed name without splitting a surrogate pair.
     *
     * @param value the complete name
     * @return the name or a 64-unit prefix with an ellipsis
     */
    @NotNull
    private static String bounded(@NotNull final String value) {
        if (value.length() <= 64) {
            return value;
        }
        final int end = Character.isHighSurrogate(value.charAt(63)) ? 63 : 64;
        return value.substring(0, end) + "...";
    }
}
