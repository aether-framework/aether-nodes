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

import java.util.Objects;

/**
 * Represents one formal or receiver parameter before name resolution.
 *
 * <p>A missing optional name is represented by {@code null} with both name offsets equal to {@code -1}. A qualified
 * receiver such as {@code Outer.this} stores {@code Outer} as its name; an unqualified {@code Foo this} has no name.
 * Trailing dimensions count brackets after the declarator name and exclude dimensions already stored on
 * {@link #type()}. Values are immutable and thread-safe.
 *
 * @param type the parsed parameter type
 * @param varargs whether {@code ...} was written after the type
 * @param name the optional declarator or receiver qualifier
 * @param nameStart the inclusive name offset, or {@code -1}
 * @param nameEnd the exclusive name offset, or {@code -1}
 * @param trailingDimensions C-style brackets following the declarator
 * @param receiver whether the parameter ends in {@code this}
 * @param start the inclusive parameter offset
 * @param end the exclusive parameter offset
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ParamSyntax(@NotNull TypeSyntax type,
        boolean varargs,
        @Nullable String name,
        @Range(from = -1, to = Integer.MAX_VALUE) int nameStart,
        @Range(from = -1, to = Integer.MAX_VALUE) int nameEnd,
        @Range(from = 0, to = 255) int trailingDimensions,
        boolean receiver,
        @Range(from = 0, to = Integer.MAX_VALUE) int start,
        @Range(from = 0, to = Integer.MAX_VALUE) int end) {

    /**
     * Validates the type, optional-name sentinel, ranges, and trailing rank.
     *
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if a range, name sentinel, or trailing rank is invalid
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ParamSyntax {
        Objects.requireNonNull(type, "type");
        if (start < 0 || end < start) {
            throw new IllegalArgumentException("invalid parameter range [" + start + ", " + end + ")");
        }
        if (name == null) {
            if (nameStart != -1 || nameEnd != -1) {
                throw new IllegalArgumentException("an absent parameter name requires offsets -1, -1");
            }
        } else if (nameStart < 0 || nameEnd < nameStart) {
            throw new IllegalArgumentException("invalid parameter name range [" + nameStart + ", " + nameEnd + ")");
        }
        if (trailingDimensions < 0 || trailingDimensions > 255) {
            throw new IllegalArgumentException("trailingDimensions must be in [0, 255]: " + trailingDimensions);
        }
    }

    /**
     * Returns a bounded parameter shape, optional name, and range rendering.
     *
     * @return text naming varargs, receiver, dimensions, and source range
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
        return "ParamSyntax[" + boundedName + (this.varargs ? ",varargs" : "")
                + (this.receiver ? ",receiver" : "") + ",dims=" + this.trailingDimensions
                + "@" + this.start + ".." + this.end + "]";
    }
}
