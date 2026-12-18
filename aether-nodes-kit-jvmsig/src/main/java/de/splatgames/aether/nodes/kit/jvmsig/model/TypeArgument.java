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

import java.util.Objects;

/**
 * Represents an exact or wildcard argument of a parameterized class type.
 *
 * <p>Primitive and void types are not legal type arguments or wildcard bounds; arrays are reference types and are
 * accepted. The hierarchy consists permanently of {@link Exact} and {@link Wildcard}, so switches may be exhaustive.
 * Both forms are immutable and thread-safe, and operations over nested types are iterative.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ClassType
 */
public sealed interface TypeArgument permits TypeArgument.Exact, TypeArgument.Wildcard {

    /**
     * Creates a fresh unbounded wildcard.
     *
     * @return a new wildcard whose signature is {@code *}
     */
    @Contract(value = "-> new", pure = true)
    @NotNull
    static TypeArgument unbounded() {
        return new Wildcard(WildcardKind.UNBOUNDED, null);
    }

    /**
     * Creates an exact reference-type argument.
     *
     * @param type the exact reference type
     * @return a new exact argument
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if {@code type} is primitive or void
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    static TypeArgument exact(@NotNull final JvmType type) {
        return new Exact(type);
    }

    /**
     * Creates an upper-bounded wildcard.
     *
     * @param bound the reference upper bound
     * @return a new {@code ? extends bound} argument
     * @throws NullPointerException if {@code bound} is {@code null}
     * @throws IllegalArgumentException if {@code bound} is primitive or void
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    static TypeArgument extendsBound(@NotNull final JvmType bound) {
        Objects.requireNonNull(bound, "bound");
        return new Wildcard(WildcardKind.EXTENDS, bound);
    }

    /**
     * Creates a lower-bounded wildcard.
     *
     * @param bound the reference lower bound
     * @return a new {@code ? super bound} argument
     * @throws NullPointerException if {@code bound} is {@code null}
     * @throws IllegalArgumentException if {@code bound} is primitive or void
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    static TypeArgument superBound(@NotNull final JvmType bound) {
        Objects.requireNonNull(bound, "bound");
        return new Wildcard(WildcardKind.SUPER, bound);
    }

    /**
     * Returns the JVMS type-argument signature.
     *
     * @return an exact type signature, {@code *}, or a {@code +}/{@code -} prefix followed by a bound signature
     */
    @Contract(pure = true)
    @NotNull
    String signatureString();

    /**
     * Represents an invariant type argument such as {@code String} in {@code List<String>}.
     *
     * @param type the exact reference type
     * @author Erik Pförtner
     * @since 0.1.0
     * @see TypeArgument#exact(JvmType)
     */
    record Exact(@NotNull JvmType type) implements TypeArgument {

        /**
         * Validates and creates an exact type argument.
         *
         * @throws NullPointerException if {@code type} is {@code null}
         * @throws IllegalArgumentException if {@code type} is primitive or void
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Exact {
            Objects.requireNonNull(type, "type");
            if (type instanceof final PrimitiveType primitive) {
                throw new IllegalArgumentException("type argument must be a reference type: " + primitive.keyword());
            }
        }

        /**
         * Returns the exact type's signature.
         *
         * @return {@code type.signatureString()}
         */
        @Override
        @Contract(pure = true)
        @NotNull
        public String signatureString() {
            final StringBuilder signature = new StringBuilder();
            SignatureWriter.appendArgument(signature, this);
            return signature.toString();
        }

        /**
         * Compares exact arguments structurally without recursion.
         *
         * @param other the candidate value
         * @return {@code true} when the exact types are equal
         */
        @Override
        @Contract(value = "null -> false", pure = true)
        public boolean equals(@Nullable final Object other) {
            return this == other || (other instanceof final Exact exact && TypeEquality.arguments(this, exact));
        }

        /**
         * Returns the deterministic hash of the argument signature.
         *
         * @return {@code signatureString().hashCode()} without constructing the signature
         */
        @Override
        @Contract(pure = true)
        public int hashCode() {
            return SignatureWriter.hash(this);
        }

        /**
         * Returns a bounded rendering of the exact argument.
         *
         * @return text in the form {@code Exact[Ljava/lang/String;]}
         */
        @Override
        @Contract(pure = true)
        @NotNull
        public String toString() {
            return "Exact[" + SignatureWriter.bounded(this) + "]";
        }
    }

    /**
     * Represents an unbounded, upper-bounded, or lower-bounded wildcard argument.
     *
     * @param kind the wildcard variance
     * @param bound the reference bound, present exactly for bounded kinds
     * @author Erik Pförtner
     * @since 0.1.0
     * @see TypeArgument#unbounded()
     * @see TypeArgument#extendsBound(JvmType)
     * @see TypeArgument#superBound(JvmType)
     */
    record Wildcard(@NotNull WildcardKind kind, @Nullable JvmType bound) implements TypeArgument {

        /**
         * Validates and creates a wildcard.
         *
         * @throws NullPointerException if {@code kind} is {@code null}
         * @throws IllegalArgumentException if an unbounded wildcard has a bound, a bounded wildcard lacks one, or the
         *         bound is primitive or void
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Wildcard {
            Objects.requireNonNull(kind, "kind");
            if (kind == WildcardKind.UNBOUNDED && bound != null) {
                throw new IllegalArgumentException("unbounded wildcard must not have a bound");
            }
            if (kind != WildcardKind.UNBOUNDED && bound == null) {
                throw new IllegalArgumentException("bounded wildcard needs a bound");
            }
            if (bound instanceof final PrimitiveType primitive) {
                throw new IllegalArgumentException("wildcard bound must be a reference type: " + primitive.keyword());
            }
        }

        /**
         * Returns the wildcard signature.
         *
         * @return {@code *}, or {@code +}/{@code -} followed by the bound signature
         */
        @Override
        @Contract(pure = true)
        @NotNull
        public String signatureString() {
            final StringBuilder signature = new StringBuilder();
            SignatureWriter.appendArgument(signature, this);
            return signature.toString();
        }

        /**
         * Compares wildcard kind and bound structurally without recursion.
         *
         * @param other the candidate value
         * @return {@code true} when kind and optional bound are equal
         */
        @Override
        @Contract(value = "null -> false", pure = true)
        public boolean equals(@Nullable final Object other) {
            return this == other || (other instanceof final Wildcard wildcard
                    && TypeEquality.arguments(this, wildcard));
        }

        /**
         * Returns the deterministic hash of the wildcard signature.
         *
         * @return {@code signatureString().hashCode()} without constructing the signature
         */
        @Override
        @Contract(pure = true)
        public int hashCode() {
            return SignatureWriter.hash(this);
        }

        /**
         * Returns a bounded rendering of the wildcard.
         *
         * @return text such as {@code Wildcard[*]} or {@code Wildcard[+Ljava/lang/Number;]}
         */
        @Override
        @Contract(pure = true)
        @NotNull
        public String toString() {
            return "Wildcard[" + SignatureWriter.bounded(this) + "]";
        }
    }
}
