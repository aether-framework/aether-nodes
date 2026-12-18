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

package de.splatgames.aether.nodes.kit.jvmsig.model;

import de.splatgames.aether.nodes.kit.jvmsig.internal.JvmNames;
import de.splatgames.aether.nodes.kit.jvmsig.internal.SignatureWriter;
import de.splatgames.aether.nodes.kit.jvmsig.internal.TypeEquality;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Represents a method parameter type and an optional source-level name.
 *
 * <p>The name participates in value equality but never in a descriptor or generic signature. {@link PrimitiveType#VOID}
 * is not a parameter type. The value is immutable and thread-safe.
 *
 * @param type the non-void parameter type
 * @param name the optional source-level name
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MethodModel.Builder#parameter(Parameter)
 */
public record Parameter(@NotNull JvmType type, @Nullable String name) {

    /**
     * Validates and creates a parameter.
     *
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if {@code type} is {@link PrimitiveType#VOID} or a non-null {@code name} is
     *         not a
     *         signature identifier
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Parameter {
        Objects.requireNonNull(type, "type");
        if (type == PrimitiveType.VOID) {
            throw new IllegalArgumentException("void cannot be a parameter type");
        }
        if (name != null) {
            JvmNames.requireIdentifier(name, "parameter name");
        }
    }

    /**
     * Compares parameter types structurally and names by value.
     *
     * @param other the candidate value
     * @return {@code true} when type and optional name are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final Parameter parameter
                && TypeEquality.types(this.type, parameter.type)
                && Objects.equals(this.name, parameter.name));
    }

    /**
     * Returns a deterministic hash independent of enum and constant-descriptor identity.
     *
     * @return {@code 31 * type.signatureString().hashCode() + Objects.hashCode(name)}
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return 31 * SignatureWriter.hash(this.type) + Objects.hashCode(this.name);
    }

    /**
     * Returns a bounded rendering of the type and optional name.
     *
     * @return text such as {@code Parameter[Ljava/lang/String; s]} or {@code Parameter[I]}
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String toString() {
        return "Parameter[" + SignatureWriter.bounded(this.type)
                + (this.name == null ? "" : " " + JvmNames.bounded(this.name)) + "]";
    }
}
