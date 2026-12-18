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
 * Represents a parsed Java-like method signature before resolution.
 *
 * <p>Features and modifiers retain source order. Feature uses are ordered by start and then end offset, with one entry
 * per occurrence. The optional method name uses {@code null} and {@code -1, -1} when omitted. Trailing dimensions are
 * brackets after the method declarator; direct return-type brackets stay on {@link #returnType()}.
 *
 * <p>The half-open signature range excludes leading and trailing trivia and an optional trailing semicolon. Every list
 * is copied and unmodifiable. Values are immutable and thread-safe.
 *
 * @param features optional source constructs in source order
 * @param modifiers exact modifier spellings in source order
 * @param typeParameters formal type parameters in source order
 * @param returnType parsed result type, including {@code void}
 * @param name optional method name
 * @param nameStart inclusive name offset, or {@code -1}
 * @param nameEnd exclusive name offset, or {@code -1}
 * @param parameters formal parameters in source order
 * @param trailingDimensions brackets following the method declarator
 * @param exceptions declared exception types in source order
 * @param start inclusive signature offset
 * @param end exclusive signature offset before an optional semicolon
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SignatureParser#method()
 */
public record MethodSyntax(@NotNull @Unmodifiable List<FeatureUse> features,
        @NotNull @Unmodifiable List<String> modifiers,
        @NotNull @Unmodifiable List<TypeParamSyntax> typeParameters,
        @NotNull TypeSyntax returnType,
        @Nullable String name,
        @Range(from = -1, to = Integer.MAX_VALUE) int nameStart,
        @Range(from = -1, to = Integer.MAX_VALUE) int nameEnd,
        @NotNull @Unmodifiable List<ParamSyntax> parameters,
        @Range(from = 0, to = 255) int trailingDimensions,
        @NotNull @Unmodifiable List<TypeSyntax> exceptions,
        @Range(from = 0, to = Integer.MAX_VALUE) int start,
        @Range(from = 0, to = Integer.MAX_VALUE) int end) {

    /**
     * Validates sentinels and ranges and defensively copies every list.
     *
     * @throws NullPointerException if a required component or list element is {@code null}
     * @throws IllegalArgumentException if a range, name sentinel, or trailing rank is invalid
     */
    @SuppressWarnings("RequireJavadocComplete")
    public MethodSyntax {
        features = List.copyOf(Objects.requireNonNull(features, "features"));
        modifiers = List.copyOf(Objects.requireNonNull(modifiers, "modifiers"));
        typeParameters = List.copyOf(Objects.requireNonNull(typeParameters, "typeParameters"));
        Objects.requireNonNull(returnType, "returnType");
        parameters = List.copyOf(Objects.requireNonNull(parameters, "parameters"));
        exceptions = List.copyOf(Objects.requireNonNull(exceptions, "exceptions"));
        validateName(name, nameStart, nameEnd);
        validateRange(start, end);
        if (trailingDimensions < 0 || trailingDimensions > 255) {
            throw new IllegalArgumentException("trailingDimensions must be in [0, 255]: " + trailingDimensions);
        }
    }

    /**
     * Returns a bounded method name, arity, and range rendering.
     *
     * @return text such as {@code MethodSyntax[foo,params=2@0..26]}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "MethodSyntax[" + bounded(this.name) + ",params=" + this.parameters.size()
                + "@" + this.start + ".." + this.end + "]";
    }

    /**
     * Validates an optional-name sentinel pair.
     *
     * @param name the optional name
     * @param nameStart the inclusive offset or {@code -1}
     * @param nameEnd the exclusive offset or {@code -1}
     * @throws IllegalArgumentException if presence and offsets disagree
     */
    private static void validateName(@Nullable final String name, final int nameStart, final int nameEnd) {
        if (name == null) {
            if (nameStart != -1 || nameEnd != -1) {
                throw new IllegalArgumentException("an absent method name requires offsets -1, -1");
            }
        } else if (nameStart < 0 || nameEnd < nameStart) {
            throw new IllegalArgumentException("invalid method name range [" + nameStart + ", " + nameEnd + ")");
        }
    }

    /**
     * Validates a complete signature range.
     *
     * @param start the inclusive offset
     * @param end the exclusive offset
     * @throws IllegalArgumentException if the range is invalid
     */
    private static void validateRange(final int start, final int end) {
        if (start < 0 || end < start) {
            throw new IllegalArgumentException("invalid method range [" + start + ", " + end + ")");
        }
    }

    /**
     * Bounds an optional display name without changing the stored spelling.
     *
     * @param name the optional source name
     * @return at most forty display characters or {@code <unnamed>}
     */
    @NotNull
    @Contract(pure = true)
    private static String bounded(@Nullable final String name) {
        if (name == null) {
            return "<unnamed>";
        }
        return name.length() <= 40 ? name : name.substring(0, 39) + "…";
    }
}
