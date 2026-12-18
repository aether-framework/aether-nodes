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

import de.splatgames.aether.nodes.kit.jvmsig.model.PrimitiveType;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Represents a primitive, named, or missing type in uncompiled signature syntax.
 *
 * <p>Every range is half-open and measured in UTF-16 units. {@link Primitive#type()} may be
 * {@link PrimitiveType#VOID}; the parser reports {@code AN1060} when that value appears outside a method return.
 * {@link Missing} is always zero-width at a required but absent type and accompanies a parse diagnostic.
 *
 * <p>{@link #dimensions()} counts only brackets belonging directly to the type. Brackets following a declarator name
 * are stored by the containing parameter, method, or field syntax. Values are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SignatureParser#parseType(de.splatgames.aether.nodes.source.text.SourceText)
 */
public sealed interface TypeSyntax permits TypeSyntax.Primitive, TypeSyntax.Named, TypeSyntax.Missing {

    /**
     * Returns the inclusive beginning of the type including annotations.
     *
     * @return a UTF-16 offset in the signature text
     */
    @Contract(pure = true)
    @Range(from = 0, to = Integer.MAX_VALUE)
    int start();

    /**
     * Returns the exclusive end of the type including its direct array brackets.
     *
     * @return a UTF-16 offset no smaller than {@link #start()}
     */
    @Contract(pure = true)
    @Range(from = 0, to = Integer.MAX_VALUE)
    int end();

    /**
     * Returns the number of direct array bracket pairs.
     *
     * @return a value from {@code 0} through {@code 255}
     */
    @Contract(pure = true)
    @Range(from = 0, to = 255)
    int dimensions();

    /**
     * Represents a primitive keyword or {@code void} plus direct array dimensions.
     *
     * @param type the exact primitive or void keyword value
     * @param start the inclusive UTF-16 offset
     * @param end the exclusive UTF-16 offset
     * @param dimensions the direct array rank
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Primitive(@NotNull PrimitiveType type,
            @Range(from = 0, to = Integer.MAX_VALUE) int start,
            @Range(from = 0, to = Integer.MAX_VALUE) int end,
            @Range(from = 0, to = 255) int dimensions) implements TypeSyntax {

        /**
         * Validates the primitive value, range, and rank.
         *
         * @throws NullPointerException if {@code type} is {@code null}
         * @throws IllegalArgumentException if the range is invalid or {@code dimensions} is outside {@code [0, 255]}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Primitive {
            Objects.requireNonNull(type, "type");
            validate(start, end, dimensions);
        }

        /**
         * Returns a bounded primitive and range rendering.
         *
         * @return text such as {@code Primitive[int@0..5,dims=1]}
         */
        @NotNull
        @Override
        @Contract(pure = true)
        public String toString() {
            return "Primitive[" + this.type.keyword() + "@" + this.start + ".." + this.end
                    + ",dims=" + this.dimensions + "]";
        }
    }

    /**
     * Represents a non-empty qualified class or interface type.
     *
     * @param segments qualified segments in source order
     * @param start the inclusive UTF-16 offset
     * @param end the exclusive UTF-16 offset
     * @param dimensions the direct array rank
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Named(@NotNull @Unmodifiable List<SegmentSyntax> segments,
            @Range(from = 0, to = Integer.MAX_VALUE) int start,
            @Range(from = 0, to = Integer.MAX_VALUE) int end,
            @Range(from = 0, to = 255) int dimensions) implements TypeSyntax {

        /**
         * Validates and defensively copies the segment list.
         *
         * @throws NullPointerException if {@code segments} or an element is {@code null}
         * @throws IllegalArgumentException if {@code segments} is empty, the range is invalid, or
         *         {@code dimensions} is outside {@code [0, 255]}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Named {
            Objects.requireNonNull(segments, "segments");
            if (segments.isEmpty()) {
                throw new IllegalArgumentException("named type needs at least one segment");
            }
            segments = List.copyOf(segments);
            validate(start, end, dimensions);
        }

        /**
         * Returns a bounded shape and range rendering without traversing child arguments.
         *
         * @return text naming the segment count, range, and dimensions
         */
        @NotNull
        @Override
        @Contract(pure = true)
        public String toString() {
            return "Named[segments=" + this.segments.size() + "@" + this.start + ".." + this.end
                    + ",dims=" + this.dimensions + "]";
        }
    }

    /**
     * Represents a required type that was absent from malformed input.
     *
     * @param start the insertion offset
     * @param end the same insertion offset
     * @param dimensions always zero
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Missing(@Range(from = 0, to = Integer.MAX_VALUE) int start,
            @Range(from = 0, to = Integer.MAX_VALUE) int end,
            @Range(from = 0, to = 255) int dimensions) implements TypeSyntax {

        /**
         * Requires a zero-width, zero-dimensional placeholder.
         *
         * @throws IllegalArgumentException if the range is not zero-width, is negative, or dimensions is not zero
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Missing {
            if (start < 0 || end != start || dimensions != 0) {
                throw new IllegalArgumentException(
                        "missing type must be zero-width and dimensionless: [" + start + ", " + end
                                + "), dimensions=" + dimensions);
            }
        }

        /**
         * Returns the bounded insertion-point rendering.
         *
         * @return text such as {@code Missing[@4]}
         */
        @NotNull
        @Override
        @Contract(pure = true)
        public String toString() {
            return "Missing[@" + this.start + "]";
        }
    }

    /**
     * Validates a non-missing type range and direct array rank.
     *
     * @param start the inclusive offset
     * @param end the exclusive offset
     * @param dimensions the direct rank
     * @throws IllegalArgumentException if the range or rank is invalid
     */
    private static void validate(final int start, final int end, final int dimensions) {
        if (start < 0 || end < start) {
            throw new IllegalArgumentException("invalid type range [" + start + ", " + end + ")");
        }
        if (dimensions < 0 || dimensions > 255) {
            throw new IllegalArgumentException("dimensions must be in [0, 255]: " + dimensions);
        }
    }
}
