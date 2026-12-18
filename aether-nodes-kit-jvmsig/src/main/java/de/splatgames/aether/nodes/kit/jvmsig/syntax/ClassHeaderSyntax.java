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

import de.splatgames.aether.nodes.kit.jvmsig.model.ClassHeaderModel;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Represents a parsed Java-like class or interface header before resolution.
 *
 * <p>{@link #kind()} is {@code null} when the optional declaration keyword was omitted.
 * {@link #superclass()} is {@code null} when no {@code extends} clause was written. Features, modifiers, type
 * parameters, and interfaces retain source order and are defensively copied. An omitted name uses {@code null} and
 * offsets {@code -1, -1}.
 *
 * <p>The half-open range excludes leading and trailing trivia and an optional trailing semicolon. Values are immutable
 * and thread-safe.
 *
 * @param features optional source constructs in source order
 * @param modifiers exact modifier spellings in source order
 * @param kind optional declaration keyword kind
 * @param name optional declaration name
 * @param nameStart inclusive name offset, or {@code -1}
 * @param nameEnd exclusive name offset, or {@code -1}
 * @param typeParameters formal type parameters in source order
 * @param superclass optional declared superclass
 * @param interfaces declared interfaces in source order
 * @param start inclusive header offset
 * @param end exclusive header offset before an optional semicolon
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SignatureParser#classHeader()
 */
public record ClassHeaderSyntax(@NotNull @Unmodifiable List<FeatureUse> features,
        @NotNull @Unmodifiable List<String> modifiers,
        @Nullable ClassHeaderModel.Kind kind,
        @Nullable String name,
        @Range(from = -1, to = Integer.MAX_VALUE) int nameStart,
        @Range(from = -1, to = Integer.MAX_VALUE) int nameEnd,
        @NotNull @Unmodifiable List<TypeParamSyntax> typeParameters,
        @Nullable TypeSyntax superclass,
        @NotNull @Unmodifiable List<TypeSyntax> interfaces,
        @Range(from = 0, to = Integer.MAX_VALUE) int start,
        @Range(from = 0, to = Integer.MAX_VALUE) int end) {

    /**
     * Validates sentinels and ranges and defensively copies every list.
     *
     * @throws NullPointerException if a required list or list element is {@code null}
     * @throws IllegalArgumentException if a range or name sentinel is invalid
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ClassHeaderSyntax {
        features = List.copyOf(Objects.requireNonNull(features, "features"));
        modifiers = List.copyOf(Objects.requireNonNull(modifiers, "modifiers"));
        typeParameters = List.copyOf(Objects.requireNonNull(typeParameters, "typeParameters"));
        interfaces = List.copyOf(Objects.requireNonNull(interfaces, "interfaces"));
        if (name == null) {
            if (nameStart != -1 || nameEnd != -1) {
                throw new IllegalArgumentException("an absent class name requires offsets -1, -1");
            }
        } else if (nameStart < 0 || nameEnd < nameStart) {
            throw new IllegalArgumentException("invalid class name range [" + nameStart + ", " + nameEnd + ")");
        }
        if (start < 0 || end < start) {
            throw new IllegalArgumentException("invalid class-header range [" + start + ", " + end + ")");
        }
    }

    /**
     * Returns a bounded declaration kind, name, interface count, and range rendering.
     *
     * @return text such as {@code ClassHeaderSyntax[CLASS Box,interfaces=1@0..34]}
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
        return "ClassHeaderSyntax[" + (this.kind == null ? "<implicit>" : this.kind) + " " + boundedName
                + ",interfaces=" + this.interfaces.size() + "@" + this.start + ".." + this.end + "]";
    }
}
