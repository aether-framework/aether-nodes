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
import org.jetbrains.annotations.Unmodifiable;

import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.util.List;
import java.util.Objects;

/**
 * Represents one formal type parameter in JVMS bound layout.
 *
 * <p>An unbounded parameter has an explicit {@code java/lang/Object} class bound and is written as
 * {@code T:Ljava/lang/Object;}. A {@code null} class bound means the first declared bound is an interface and produces
 * the double-colon form, such as {@code T::Ljava/lang/Comparable<TT;>;}. A type-variable class bound cannot be followed
 * by further bounds.
 *
 * <p>The model cannot inspect whether a {@link ClassType} supplied as a class bound actually denotes a class. The code
 * that resolves the declaration must make that distinction; choosing incorrectly produces a signature javac would not
 * write.
 *
 * <p>The value is immutable and thread-safe. Its interface-bound list is copied and unmodifiable.
 *
 * @param name the formal parameter name
 * @param classBound the class or type-variable bound, or {@code null} for an interface-first bound list
 * @param interfaceBounds the additional interface bounds in declaration order
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TypeVariable
 */
public record TypeParameter(@NotNull String name,
        @Nullable JvmType classBound,
        @NotNull @Unmodifiable List<ClassType> interfaceBounds) {

    /**
     * Creates a formal type parameter.
     *
     * @param name the formal parameter name
     * @param classBound the class or type-variable bound, or {@code null}
     * @param interfaceBounds the interface bounds in declaration order
     * @throws NullPointerException if {@code name}, {@code interfaceBounds}, or an interface bound is {@code null}
     * @throws IllegalArgumentException if the name is invalid, the class bound is primitive or an array, no bound is
     *         present, or a type-variable bound is followed by another bound
     */
    public TypeParameter(@NotNull final String name,
            @Nullable final JvmType classBound,
            @NotNull final List<ClassType> interfaceBounds) {
        JvmNames.requireIdentifier(name, "type parameter name");
        if (classBound instanceof PrimitiveType || classBound instanceof ArrayType) {
            throw new IllegalArgumentException(
                    "class bound must be a class type or a type variable: " + invalidBoundText(classBound));
        }
        Objects.requireNonNull(interfaceBounds, "interfaceBounds");
        if (classBound == null && interfaceBounds.isEmpty()) {
            throw new IllegalArgumentException(
                    "type parameter " + name + " needs a class bound or at least one interface bound");
        }
        if (classBound instanceof TypeVariable && !interfaceBounds.isEmpty()) {
            throw new IllegalArgumentException(
                    "type parameter " + name + " bounded by a type variable cannot have further bounds");
        }
        for (int index = 0; index < interfaceBounds.size(); index++) {
            Objects.requireNonNull(interfaceBounds.get(index), "interfaceBounds[" + index + "]");
        }
        this.name = name;
        this.classBound = classBound;
        this.interfaceBounds = List.copyOf(interfaceBounds);
    }

    /**
     * Creates an unbounded parameter with an explicit {@code java/lang/Object} class bound.
     *
     * @param name the formal parameter name
     * @return a new unbounded parameter
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is not a signature identifier
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    public static TypeParameter unbounded(@NotNull final String name) {
        return new TypeParameter(name, ClassType.of(ConstantDescs.CD_Object), List.of());
    }

    /**
     * Returns the erasure of the leftmost bound.
     *
     * @return the class-bound erasure, or the descriptor of the first interface bound
     */
    @Contract(pure = true)
    @NotNull
    public ClassDesc erasure() {
        return this.classBound != null ? this.classBound.erasure() : this.interfaceBounds.getFirst().desc();
    }

    /**
     * Returns the formal type-parameter signature without surrounding angle brackets.
     *
     * @return the name, class-bound separator, and all bound signatures
     */
    @Contract(pure = true)
    @NotNull
    public String signatureString() {
        final StringBuilder signature = new StringBuilder(this.name).append(':');
        if (this.classBound != null) {
            SignatureWriter.appendType(signature, this.classBound);
        }
        for (final ClassType interfaceBound : this.interfaceBounds) {
            signature.append(':');
            SignatureWriter.appendType(signature, interfaceBound);
        }
        return signature.toString();
    }

    /**
     * Compares the name, optional class bound, and ordered interface bounds structurally.
     *
     * @param other the candidate value
     * @return {@code true} when all declaration parts are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof final TypeParameter parameter)
                || !this.name.equals(parameter.name)
                || (this.classBound == null) != (parameter.classBound == null)
                || this.interfaceBounds.size() != parameter.interfaceBounds.size()) {
            return false;
        }
        if (this.classBound != null && !TypeEquality.types(this.classBound, parameter.classBound)) {
            return false;
        }
        for (int index = 0; index < this.interfaceBounds.size(); index++) {
            if (!TypeEquality.types(this.interfaceBounds.get(index), parameter.interfaceBounds.get(index))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns the deterministic hash of the formal parameter signature.
     *
     * @return {@code signatureString().hashCode()} without constructing the signature
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return SignatureWriter.hash(this);
    }

    /**
     * Returns a bounded rendering of the formal parameter signature.
     *
     * @return text in the form {@code TypeParameter[T:Ljava/lang/Object;]}
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String toString() {
        return "TypeParameter[" + SignatureWriter.bounded(this) + "]";
    }

    /**
     * Renders a rejected primitive or array class bound for an actionable exception message.
     *
     * @param bound the rejected bound
     * @return the Java primitive keyword or array signature
     */
    @Contract(pure = true)
    @NotNull
    private static String invalidBoundText(@NotNull final JvmType bound) {
        return bound instanceof final PrimitiveType primitive
                ? primitive.keyword()
                : SignatureWriter.bounded(bound);
    }
}
