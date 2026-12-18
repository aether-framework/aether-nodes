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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.lang.constant.ClassDesc;

/**
 * Represents a resolved Java type as a JVM descriptor and generic type signature.
 *
 * <p>The permitted forms are {@link PrimitiveType}, {@link ClassType}, {@link ArrayType}, and {@link TypeVariable}.
 * The hierarchy is closed forever; switches over it may be exhaustive.
 *
 * <h2>Descriptor and signature forms</h2>
 * <p>{@link #descriptorString()} is the field descriptor of the erased type and always equals
 * {@code erasure().descriptorString()}. {@link #signatureString()} is a JVMS JavaTypeSignature;
 * {@link PrimitiveType#VOID}
 * uses {@code V} so the same operation can write method return types. {@link #isGeneric()} reports whether a field of
 * the type needs a Signature attribute under javac's rule.
 *
 * <table class="striped">
 *     <caption>Representative resolved types</caption>
 *     <thead><tr><th>Java form</th><th>Descriptor</th><th>Signature</th></tr></thead>
 *     <tbody>
 *         <tr><td>{@code T} in {@code <T>}</td><td>{@code Ljava/lang/Object;}</td><td>{@code TT;}</td></tr>
 *         <tr><td>{@code Map.Entry<K,T>}</td><td>{@code Ljava/util/Map$Entry;}</td>
 *             <td>{@code Ljava/util/Map$Entry<TK;TT;>;}</td></tr>
 *         <tr><td>{@code E<String>.Inner}</td><td>{@code LE$Inner;}</td>
 *             <td>{@code LE<Ljava/lang/String;>.Inner;}</td></tr>
 *     </tbody>
 * </table>
 *
 * <h2>Thread safety and depth</h2>
 * <p>Every implementation is immutable and thread-safe. Signature writing, structural equality, hashing, and rendering
 * are iterative, so model depth is limited by available heap rather than the Java call stack.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ClassType
 * @see TypeArgument
 */
public sealed interface JvmType permits PrimitiveType, ClassType, ArrayType, TypeVariable {

    /**
     * Returns the JVMS field descriptor of the erased type.
     *
     * @return the descriptor, equal to {@code erasure().descriptorString()}
     */
    @Contract(pure = true)
    @NotNull
    String descriptorString();

    /**
     * Returns the resolved erased class descriptor.
     *
     * @return the primitive, array, class, or interface erasure
     */
    @Contract(pure = true)
    @NotNull
    ClassDesc erasure();

    /**
     * Returns the JVMS JavaTypeSignature of the type.
     *
     * @return the generic signature text; primitive and non-generic class types equal their descriptors
     */
    @Contract(pure = true)
    @NotNull
    String signatureString();

    /**
     * Reports whether the type contains a type variable or type arguments at any depth.
     *
     * @return {@code true} exactly when a field of this type needs a Signature attribute under javac's rule
     */
    @Contract(pure = true)
    boolean isGeneric();
}
