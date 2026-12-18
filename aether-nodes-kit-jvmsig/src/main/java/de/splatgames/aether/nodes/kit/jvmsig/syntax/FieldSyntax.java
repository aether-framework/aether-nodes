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
 * Represents a parsed Java-like field signature before resolution.
 *
 * <p>Features and modifiers retain source order and are defensively copied. The optional field name uses {@code null}
 * and offsets {@code -1, -1} when omitted. Trailing dimensions count C-style brackets after the field name. The
 * half-open signature range excludes leading and trailing trivia and an optional semicolon. Values are immutable and
 * thread-safe.
 *
 * @param features optional source constructs in source order
 * @param modifiers exact modifier spellings in source order
 * @param type parsed field type
 * @param name optional field name
 * @param nameStart inclusive name offset, or {@code -1}
 * @param nameEnd exclusive name offset, or {@code -1}
 * @param trailingDimensions brackets following the field name
 * @param start inclusive signature offset
 * @param end exclusive signature offset before an optional semicolon
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SignatureParser#field()
 */
public record FieldSyntax(@NotNull @Unmodifiable List<FeatureUse> features,
        @NotNull @Unmodifiable List<String> modifiers,
        @NotNull TypeSyntax type,
        @Nullable String name,
        @Range(from = -1, to = Integer.MAX_VALUE) int nameStart,
        @Range(from = -1, to = Integer.MAX_VALUE) int nameEnd,
        @Range(from = 0, to = 255) int trailingDimensions,
        @Range(from = 0, to = Integer.MAX_VALUE) int start,
        @Range(from = 0, to = Integer.MAX_VALUE) int end) {

    /**
     * Validates sentinels and ranges and defensively copies every list.
     *
     * @throws NullPointerException if a required component or list element is {@code null}
     * @throws IllegalArgumentException if a range, name sentinel, or trailing rank is invalid
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FieldSyntax {
        features = List.copyOf(Objects.requireNonNull(features, "features"));
        modifiers = List.copyOf(Objects.requireNonNull(modifiers, "modifiers"));
        Objects.requireNonNull(type, "type");
        if (name == null) {
            if (nameStart != -1 || nameEnd != -1) {
                throw new IllegalArgumentException("an absent field name requires offsets -1, -1");
            }
        } else if (nameStart < 0 || nameEnd < nameStart) {
            throw new IllegalArgumentException("invalid field name range [" + nameStart + ", " + nameEnd + ")");
        }
        if (trailingDimensions < 0 || trailingDimensions > 255) {
            throw new IllegalArgumentException("trailingDimensions must be in [0, 255]: " + trailingDimensions);
        }
        if (start < 0 || end < start) {
            throw new IllegalArgumentException("invalid field range [" + start + ", " + end + ")");
        }
    }

    /**
     * Returns a bounded field name, dimensions, and range rendering.
     *
     * @return text such as {@code FieldSyntax[value,dims=1@0..11]}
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
        return "FieldSyntax[" + boundedName + ",dims=" + this.trailingDimensions
                + "@" + this.start + ".." + this.end + "]";
    }
}
