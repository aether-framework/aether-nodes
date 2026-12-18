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
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Represents one formal type parameter and its declared bounds.
 *
 * <p>The bounds are copied and retain source order. An empty list denotes an unbounded parameter. The half-open range
 * covers the parameter name through its final bound. Values are immutable and thread-safe.
 *
 * @param name the exact parameter spelling, or empty after a missing-name diagnostic
 * @param start the inclusive UTF-16 offset
 * @param end the exclusive UTF-16 offset
 * @param bounds declared {@code extends} bounds in source order
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record TypeParamSyntax(@NotNull String name,
        @Range(from = 0, to = Integer.MAX_VALUE) int start,
        @Range(from = 0, to = Integer.MAX_VALUE) int end,
        @NotNull @Unmodifiable List<TypeSyntax> bounds) {

    /**
     * Validates and defensively copies one formal type parameter.
     *
     * @throws NullPointerException if {@code name}, {@code bounds}, or a bound is {@code null}
     * @throws IllegalArgumentException if the range is invalid
     */
    @SuppressWarnings("RequireJavadocComplete")
    public TypeParamSyntax {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(bounds, "bounds");
        if (start < 0 || end < start) {
            throw new IllegalArgumentException("invalid type-parameter range [" + start + ", " + end + ")");
        }
        bounds = List.copyOf(bounds);
    }

    /**
     * Returns a bounded name, bound count, and range rendering.
     *
     * @return text such as {@code TypeParamSyntax[T,bounds=2@1..24]}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        final String boundedName = this.name.length() <= 40 ? this.name : this.name.substring(0, 39) + "…";
        return "TypeParamSyntax[" + boundedName + ",bounds=" + this.bounds.size()
                + "@" + this.start + ".." + this.end + "]";
    }
}
