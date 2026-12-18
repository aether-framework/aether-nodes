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

package de.splatgames.aether.nodes.kit.jvmsig.syntax;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Represents a parsed Java-like constructor signature before resolution.
 *
 * <p>Features, modifiers, type parameters, parameters, and exceptions retain source order and are defensively copied.
 * The optional constructor name uses {@code null} and offsets {@code -1, -1} when omitted. The half-open signature
 * range excludes leading and trailing trivia and an optional trailing semicolon. Values are immutable and thread-safe.
 *
 * @param features optional source constructs in source order
 * @param modifiers exact modifier spellings in source order
 * @param typeParameters formal type parameters in source order
 * @param name optional constructor name
 * @param nameStart inclusive name offset, or {@code -1}
 * @param nameEnd exclusive name offset, or {@code -1}
 * @param parameters formal parameters in source order
 * @param exceptions declared exception types in source order
 * @param start inclusive signature offset
 * @param end exclusive signature offset before an optional semicolon
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SignatureParser#constructor()
 */
public record ConstructorSyntax(@NotNull @Unmodifiable List<FeatureUse> features,
        @NotNull @Unmodifiable List<String> modifiers,
        @NotNull @Unmodifiable List<TypeParamSyntax> typeParameters,
        @Nullable String name,
        @Range(from = -1, to = Integer.MAX_VALUE) int nameStart,
        @Range(from = -1, to = Integer.MAX_VALUE) int nameEnd,
        @NotNull @Unmodifiable List<ParamSyntax> parameters,
        @NotNull @Unmodifiable List<TypeSyntax> exceptions,
        @Range(from = 0, to = Integer.MAX_VALUE) int start,
        @Range(from = 0, to = Integer.MAX_VALUE) int end) {

    /**
     * Validates sentinels and ranges and defensively copies every list.
     *
     * @throws NullPointerException if a required list or list element is {@code null}
     * @throws IllegalArgumentException if a range or name sentinel is invalid
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ConstructorSyntax {
        features = List.copyOf(Objects.requireNonNull(features, "features"));
        modifiers = List.copyOf(Objects.requireNonNull(modifiers, "modifiers"));
        typeParameters = List.copyOf(Objects.requireNonNull(typeParameters, "typeParameters"));
        parameters = List.copyOf(Objects.requireNonNull(parameters, "parameters"));
        exceptions = List.copyOf(Objects.requireNonNull(exceptions, "exceptions"));
        if (name == null) {
            if (nameStart != -1 || nameEnd != -1) {
                throw new IllegalArgumentException("an absent constructor name requires offsets -1, -1");
            }
        } else if (nameStart < 0 || nameEnd < nameStart) {
            throw new IllegalArgumentException(
                    "invalid constructor name range [" + nameStart + ", " + nameEnd + ")");
        }
        if (start < 0 || end < start) {
            throw new IllegalArgumentException("invalid constructor range [" + start + ", " + end + ")");
        }
    }

    /**
     * Returns a bounded constructor name, arity, and range rendering.
     *
     * @return text such as {@code ConstructorSyntax[Box,params=1@0..10]}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        final String boundedName;
        if (this.name == null) {
            boundedName = "<unnamed>";
        } else {
            boundedName = this.name.length() <= 40 ? this.name : this.name.substring(0, 39) + "…";
        }
        return "ConstructorSyntax[" + boundedName + ",params=" + this.parameters.size()
                + "@" + this.start + ".." + this.end + "]";
    }
}
