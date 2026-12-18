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

import java.lang.constant.ClassDesc;
import java.util.Objects;

/**
 * Represents a resolved type variable together with its fixed erasure.
 *
 * <p>The erasure is the erasure of the leftmost bound. For example, {@code <X extends Number & Runnable>} uses
 * {@code java/lang/Number}, an unbounded variable uses {@code java/lang/Object}, and {@code <T extends U, U>} gives
 * {@code T} the erasure of {@code U}. Whoever resolves the declaration supplies this value.
 *
 * <p>Equality includes both the name and erasure. The hash is intentionally the hash of {@code Tname;} and therefore
 * excludes the erasure; equal values still always have equal hashes. The value is immutable and thread-safe.
 *
 * @param name the type-variable name
 * @param erasure the erasure of the leftmost bound
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TypeParameter
 */
public record TypeVariable(@NotNull String name, @NotNull ClassDesc erasure) implements JvmType {

    /**
     * Validates and creates a resolved type variable.
     *
     * @throws NullPointerException if {@code name} or {@code erasure} is {@code null}
     * @throws IllegalArgumentException if {@code name} is not a signature identifier or {@code erasure} is not a usable
     *         class or interface descriptor
     */
    @SuppressWarnings("RequireJavadocComplete")
    public TypeVariable {
        JvmNames.requireIdentifier(name, "type variable name");
        Objects.requireNonNull(erasure, "erasure");
        JvmNames.requireClassOrInterface(erasure, "type variable erasure");
    }

    /**
     * Returns the descriptor of the supplied erasure.
     *
     * @return {@code erasure.descriptorString()}
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String descriptorString() {
        return this.erasure.descriptorString();
    }

    /**
     * Returns the type-variable signature {@code Tname;}.
     *
     * @return the JVMS type-variable signature
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String signatureString() {
        return "T" + this.name + ";";
    }

    /**
     * Reports that a type variable always carries generic information.
     *
     * @return always {@code true}
     */
    @Override
    @Contract(pure = true)
    public boolean isGeneric() {
        return true;
    }

    /**
     * Compares the name and erasure structurally.
     *
     * @param other the candidate value
     * @return {@code true} when both components are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final TypeVariable variable && TypeEquality.types(this, variable));
    }

    /**
     * Returns the deterministic hash of the type-variable signature.
     *
     * @return {@code signatureString().hashCode()}
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return SignatureWriter.hash(this);
    }

    /**
     * Returns a bounded rendering of the signature and erasure.
     *
     * @return text in the form {@code TypeVariable[TT; erasure=Ljava/lang/Object;]}
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String toString() {
        return "TypeVariable[" + SignatureWriter.bounded(this) + " erasure="
                + JvmNames.bounded(this.erasure.descriptorString()) + "]";
    }
}
