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

import de.splatgames.aether.nodes.kit.jvmsig.internal.SignatureWriter;
import de.splatgames.aether.nodes.kit.jvmsig.internal.TypeEquality;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.lang.constant.ClassDesc;
import java.util.Objects;

/**
 * Represents a JVM array with a flattened component and an explicit dimension count.
 *
 * <p>The canonical constructor accepts only a non-array component and between one and 255 dimensions. The
 * {@link #of(JvmType, int)} factory flattens an existing array and checks the combined dimension count without integer
 * overflow. {@link PrimitiveType#VOID} can never be an array component.
 *
 * <p>The value is immutable and thread-safe. Operations over a deeply nested generic component are iterative.
 *
 * @param component the non-array component type
 * @param dimensions the number of array dimensions, from 1 through 255
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JvmLimits#MAX_ARRAY_DIMENSIONS
 */
public record ArrayType(@NotNull JvmType component,
        @Range(from = 1, to = JvmLimits.MAX_ARRAY_DIMENSIONS) int dimensions) implements JvmType {

    /**
     * Validates and creates a canonical array type.
     *
     * @throws NullPointerException if {@code component} is {@code null}
     * @throws IllegalArgumentException if {@code dimensions} is outside {@code [1, 255]}, {@code component} is another
     *         array, or {@code component} is {@link PrimitiveType#VOID}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ArrayType {
        if (dimensions < 1 || dimensions > JvmLimits.MAX_ARRAY_DIMENSIONS) {
            throw new IllegalArgumentException("array dimensions must be within [1, 255]: " + dimensions);
        }
        Objects.requireNonNull(component, "component");
        if (component instanceof ArrayType) {
            throw new IllegalArgumentException(
                    "array component must not be an array type: " + SignatureWriter.bounded(component));
        }
        if (component == PrimitiveType.VOID) {
            throw new IllegalArgumentException("void cannot be an array component");
        }
    }

    /**
     * Creates an array, flattening an array component into one canonical dimension count.
     *
     * @param component the component type, possibly an existing array
     * @param dimensions the number of dimensions to add
     * @return a new canonical array type
     * @throws NullPointerException if {@code component} is {@code null}
     * @throws IllegalArgumentException if {@code dimensions} is less than one, the combined count exceeds 255, or the
     *         flattened component is {@link PrimitiveType#VOID}
     */
    @Contract(value = "_, _ -> new", pure = true)
    @NotNull
    public static ArrayType of(@NotNull final JvmType component, final int dimensions) {
        Objects.requireNonNull(component, "component");
        if (dimensions < 1) {
            throw new IllegalArgumentException("array dimensions must be within [1, 255]: " + dimensions);
        }
        final JvmType flattenedComponent;
        final long totalDimensions;
        if (component instanceof final ArrayType array) {
            flattenedComponent = array.component();
            totalDimensions = (long) array.dimensions() + dimensions;
        } else {
            flattenedComponent = component;
            totalDimensions = dimensions;
        }
        if (totalDimensions > JvmLimits.MAX_ARRAY_DIMENSIONS) {
            throw new IllegalArgumentException("array dimensions must be within [1, 255]: " + totalDimensions);
        }
        return new ArrayType(flattenedComponent, (int) totalDimensions);
    }

    /**
     * Returns the erased array descriptor.
     *
     * @return one {@code [} per dimension followed by the component descriptor
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String descriptorString() {
        return "[".repeat(this.dimensions) + this.component.descriptorString();
    }

    /**
     * Returns the constant API descriptor for the erased array.
     *
     * @return a descriptor parsed from {@link #descriptorString()}
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public ClassDesc erasure() {
        return ClassDesc.ofDescriptor(this.descriptorString());
    }

    /**
     * Returns the generic array type signature.
     *
     * @return one {@code [} per dimension followed by the component signature
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String signatureString() {
        final StringBuilder signature = new StringBuilder();
        SignatureWriter.appendType(signature, this);
        return signature.toString();
    }

    /**
     * Reports whether the component carries generic information.
     *
     * @return {@code component.isGeneric()}
     */
    @Override
    @Contract(pure = true)
    public boolean isGeneric() {
        return this.component.isGeneric();
    }

    /**
     * Compares array types structurally without recursion.
     *
     * @param other the candidate value
     * @return {@code true} when dimensions and component types are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final ArrayType array && TypeEquality.types(this, array));
    }

    /**
     * Returns the deterministic hash of the complete signature string.
     *
     * @return {@code signatureString().hashCode()} without constructing the signature
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return SignatureWriter.hash(this);
    }

    /**
     * Returns a bounded rendering of the array signature.
     *
     * @return {@code ArrayType[signature]} with the signature limited to 256 UTF-16 code units
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String toString() {
        return "ArrayType[" + SignatureWriter.bounded(this) + "]";
    }
}
