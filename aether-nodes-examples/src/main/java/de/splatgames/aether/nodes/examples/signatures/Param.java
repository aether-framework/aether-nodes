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

package de.splatgames.aether.nodes.examples.signatures;

import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Represents one named parameter in the two example signature grammars.
 *
 * <p>Recovery may produce an empty {@link #name()}, but neither component is ever {@code null}. Values are immutable
 * and thread-safe.
 *
 * @param type source-spelled parameter type
 * @param name parameter name; an empty string represents a recovered missing identifier
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MethodSig
 */
public record Param(@NotNull TypeRef type, @NotNull String name) {

    /**
     * Rejects null components while retaining recovered empty names.
     *
     * @throws NullPointerException if {@code type} or {@code name} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Param {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(name, "name");
    }

    /**
     * Returns the source-like spelling with one space between the type and name.
     *
     * @return the parameter's Java-like spelling
     */
    @Override
    @NotNull
    public String toString() {
        return this.type.javaLike() + " " + this.name;
    }
}
