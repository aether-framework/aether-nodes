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
 * Represents one identifier segment of a qualified named type.
 *
 * <p>{@code arguments == null} denotes a raw segment. A non-null empty argument list denotes a written diamond and
 * requires {@code diamond == true}; the parser reports {@code AN1064}. The half-open range covers the identifier and
 * optional arguments but excludes preceding dots and annotations. Values are immutable and thread-safe.
 *
 * @param name the exact segment spelling, or empty after a missing-name diagnostic
 * @param start the inclusive UTF-16 offset
 * @param end the exclusive UTF-16 offset
 * @param arguments the copied arguments, empty for diamond, or {@code null} when raw
 * @param diamond whether an empty {@code <>} was written
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TypeSyntax.Named
 */
public record SegmentSyntax(@NotNull String name,
        @Range(from = 0, to = Integer.MAX_VALUE) int start,
        @Range(from = 0, to = Integer.MAX_VALUE) int end,
        @Nullable @Unmodifiable List<TypeArgSyntax> arguments,
        boolean diamond) {

    /**
     * Validates and defensively copies one segment.
     *
     * @throws NullPointerException if {@code name} or an argument is {@code null}
     * @throws IllegalArgumentException if the range is invalid or diamond does not have an empty non-null list
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SegmentSyntax {
        Objects.requireNonNull(name, "name");
        if (start < 0 || end < start) {
            throw new IllegalArgumentException("invalid segment range [" + start + ", " + end + ")");
        }
        if (arguments != null) {
            arguments = List.copyOf(arguments);
        }
        if (diamond != (arguments != null && arguments.isEmpty())) {
            throw new IllegalArgumentException("diamond requires an empty non-null argument list");
        }
    }

    /**
     * Returns a bounded name, argument count, and range rendering.
     *
     * @return text such as {@code SegmentSyntax[List,args=1@0..12]}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        final String boundedName = this.name.length() <= 40 ? this.name : this.name.substring(0, 39) + "…";
        final String shape = this.arguments == null
                ? "raw" : this.diamond ? "diamond" : "args=" + this.arguments.size();
        return "SegmentSyntax[" + boundedName + "," + shape + "@" + this.start + ".." + this.end + "]";
    }
}
