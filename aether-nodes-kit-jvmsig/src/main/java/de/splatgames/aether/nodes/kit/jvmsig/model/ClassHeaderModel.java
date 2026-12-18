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
import de.splatgames.aether.nodes.kit.jvmsig.internal.ModelChecks;
import de.splatgames.aether.nodes.kit.jvmsig.internal.SignatureAttributes;
import de.splatgames.aether.nodes.kit.jvmsig.internal.SignatureWriter;
import de.splatgames.aether.nodes.kit.jvmsig.internal.TypeEquality;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Describes the generic superclass and superinterfaces of a resolved class or interface.
 *
 * <p>The complete signature always starts with the superclass signature. Interfaces use an exact
 * {@code java/lang/Object} superclass. {@link #signatureAttribute()} returns the complete signature only when formal
 * type parameters or a generic supertype require a class-file Signature attribute.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=classHeader :
 * final TypeVariable t = new TypeVariable("T", ConstantDescs.CD_Object);
 * final ClassHeaderModel box = ClassHeaderModel.builder(ClassHeaderModel.Kind.CLASS)
 *         .name("Box")
 *         .typeParameter(TypeParameter.unbounded("T"))
 *         .superinterface(ClassType.parameterized(
 *                 ClassDesc.of("java.lang.Comparable"), TypeArgument.exact(t)))
 *         .build();
 * // box.signatureAttribute()
 * // -> <T:Ljava/lang/Object;>Ljava/lang/Object;Ljava/lang/Comparable<TT;>;
 * }
 * <!-- @formatter:on -->
 *
 * <p>A signature too large for a class-file CONSTANT_Utf8 entry remains representable; the emitting layer must reject
 * it before class-file output.
 *
 * <h2>Strictness</h2>
 * <p>Build rejects direct and indirect cycles among class bounds that are locally declared type variables. The
 * exception names every member of the cycle in declaration order. Interface bounds do not participate in this check.
 *
 * <p>Built models are immutable and thread-safe. The signature cache permits an idempotent benign race. {@link Builder}
 * is reusable and confined to one thread; every build copies its lists.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Builder
 * @see TypeParameter
 */
public final class ClassHeaderModel {

    /**
     * Whether the declaration is a class or interface.
     */
    @NotNull
    private final Kind kind;

    /**
     * The optional source-level declaration name.
     */
    @Nullable
    private final String name;

    /**
     * Formal declaration type parameters in order.
     */
    @NotNull
    private final List<TypeParameter> typeParameters;

    /**
     * The resolved superclass, exactly Object for interfaces.
     */
    @NotNull
    private final ClassType superclass;

    /**
     * Resolved superinterfaces in declaration order.
     */
    @NotNull
    private final List<ClassType> interfaces;

    /**
     * Whether javac's rule requires a Signature attribute.
     */
    private final boolean hasSignatureAttribute;

    /**
     * The lazily computed complete class signature.
     */
    @Nullable
    private String signatureString;

    /**
     * Validates and freezes a builder snapshot.
     *
     * @param builder the source builder
     * @throws IllegalArgumentException if the header violates an interface, uniqueness, erasure-consistency, or
     *         type-variable class-bound acyclicity rule
     */
    private ClassHeaderModel(@NotNull final Builder builder) {
        this.kind = builder.kind;
        this.name = builder.name;
        this.typeParameters = List.copyOf(builder.typeParameters);
        this.superclass = builder.superclass;
        this.interfaces = List.copyOf(builder.interfaces);

        if (this.kind == Kind.INTERFACE && !isExactObject(this.superclass)) {
            throw new IllegalArgumentException(
                    "interface superclass must be java/lang/Object: " + SignatureWriter.bounded(this.superclass));
        }
        final Set<ClassDesc> seenInterfaces = new HashSet<>();
        for (final ClassType superinterface : this.interfaces) {
            if (!seenInterfaces.add(superinterface.desc())) {
                throw new IllegalArgumentException("duplicate superinterface " + superinterface.internalName());
            }
        }
        ModelChecks.requireDistinctTypeParameters(this.typeParameters);
        ModelChecks.requireAcyclicTypeVariableClassBounds(this.typeParameters);
        final List<JvmType> roots = new ArrayList<>(1 + this.interfaces.size());
        roots.add(this.superclass);
        roots.addAll(this.interfaces);
        ModelChecks.requireConsistentTypeVariables(this.typeParameters, roots);
        this.hasSignatureAttribute = SignatureAttributes.classHeader(
                this.typeParameters, this.superclass, this.interfaces);
    }

    /**
     * Starts a reusable builder with {@code java/lang/Object} as the superclass.
     *
     * @param kind whether the declaration is a class or interface
     * @return a new empty builder
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @Contract(value = "_ -> new", pure = true)
    @CheckReturnValue
    @NotNull
    public static Builder builder(@NotNull final Kind kind) {
        return new Builder(kind);
    }

    /**
     * Returns whether the declaration is a class or interface.
     *
     * @return the fixed declaration kind
     */
    @Contract(pure = true)
    @NotNull
    public Kind kind() {
        return this.kind;
    }

    /**
     * Returns the optional source-level declaration name.
     *
     * @return the validated name, or {@code null} when unnamed
     */
    @Contract(pure = true)
    @Nullable
    public String name() {
        return this.name;
    }

    /**
     * Returns formal type parameters in declaration order.
     *
     * @return the unmodifiable copied parameter list
     */
    @Contract(pure = true)
    @NotNull
    public @Unmodifiable List<TypeParameter> typeParameters() {
        return this.typeParameters;
    }

    /**
     * Returns the resolved superclass.
     *
     * @return {@code java/lang/Object} by default and always for an interface
     */
    @Contract(pure = true)
    @NotNull
    public ClassType superclass() {
        return this.superclass;
    }

    /**
     * Returns superinterfaces in declaration order.
     *
     * @return the unmodifiable copied superinterface list
     */
    @Contract(pure = true)
    @NotNull
    public @Unmodifiable List<ClassType> interfaces() {
        return this.interfaces;
    }

    /**
     * Returns the complete generic class signature.
     *
     * @return formal parameters, superclass, and superinterfaces in JVMS order
     */
    @Contract(pure = true)
    @NotNull
    public String signatureString() {
        String result = this.signatureString;
        if (result == null) {
            result = SignatureWriter.classSignature(this);
            this.signatureString = result;
        }
        return result;
    }

    /**
     * Returns the value javac would place in a class Signature attribute.
     *
     * @return the complete signature when a formal parameter or generic supertype is present, otherwise {@code null}
     */
    @Contract(pure = true)
    @Nullable
    public String signatureAttribute() {
        return this.hasSignatureAttribute ? this.signatureString() : null;
    }

    /**
     * Compares kind, name, formal parameters, superclass, and superinterfaces by value.
     *
     * @param other the candidate value
     * @return {@code true} when both headers describe the same resolved declaration
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof final ClassHeaderModel header)
                || this.kind != header.kind
                || !Objects.equals(this.name, header.name)
                || !this.typeParameters.equals(header.typeParameters)
                || !TypeEquality.types(this.superclass, header.superclass)
                || this.interfaces.size() != header.interfaces.size()) {
            return false;
        }
        for (int index = 0; index < this.interfaces.size(); index++) {
            if (!TypeEquality.types(this.interfaces.get(index), header.interfaces.get(index))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns a deterministic hash over the signature, kind ordinal, and optional name.
     *
     * @return the model hash, independent of enum identity hashes
     */
    @Override
    @Contract(pure = true)
    @SuppressWarnings("EnumOrdinal")
    public int hashCode() {
        return 31 * (31 * this.signatureString().hashCode() + this.kind.ordinal()) + Objects.hashCode(this.name);
    }

    /**
     * Returns a bounded rendering of the declaration kind, optional name, and signature.
     *
     * @return text such as {@code ClassHeaderModel[CLASS Box <T:Ljava/lang/Object;>Ljava/lang/Object;]}
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String toString() {
        return "ClassHeaderModel[" + this.kind
                + (this.name == null ? "" : " " + JvmNames.bounded(this.name)) + " "
                + SignatureWriter.boundedClassSignature(this) + "]";
    }

    /**
     * Reports whether a superclass is exactly the raw {@code java/lang/Object} type.
     *
     * @param superclass the candidate superclass
     * @return {@code true} for Object with no outer chain or arguments
     */
    @Contract(pure = true)
    private static boolean isExactObject(@NotNull final ClassType superclass) {
        return superclass.outer() == null
                && superclass.arguments().isEmpty()
                && superclass.desc().equals(ConstantDescs.CD_Object);
    }

    /**
     * Identifies the declaration grammar whose class signature is represented.
     *
     * <p>The constant set is closed forever; switches over it may be exhaustive. The enum is immutable and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Kind {

        /**
         * Represents a class declaration, including records and enums.
         */
        CLASS,

        /**
         * Represents an interface declaration whose superclass signature is exactly Object.
         */
        INTERFACE
    }

    /**
     * Accumulates class-header properties before producing immutable snapshots.
     *
     * <p>A builder starts unnamed, with no formal parameters or superinterfaces and a raw Object superclass. Scalar
     * settings replace prior values; append operations preserve declaration order. Calling {@link #build()} repeatedly
     * is supported and each result owns copied lists. Builders are mutable and confined to one thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see ClassHeaderModel#builder(Kind)
     */
    public static final class Builder {

        /**
         * The declaration kind supplied at builder creation.
         */
        @NotNull
        private final Kind kind;

        /**
         * The optional source-level declaration name.
         */
        @Nullable
        private String name;

        /**
         * Formal type parameters accumulated in declaration order.
         */
        @NotNull
        private final List<TypeParameter> typeParameters = new ArrayList<>();

        /**
         * The selected superclass, raw Object by default.
         */
        @NotNull
        private ClassType superclass = ClassType.of(ConstantDescs.CD_Object);

        /**
         * Superinterfaces accumulated in declaration order.
         */
        @NotNull
        private final List<ClassType> interfaces = new ArrayList<>();

        /**
         * Creates an empty builder of a fixed declaration kind.
         *
         * @param kind the class or interface kind
         * @throws NullPointerException if {@code kind} is {@code null}
         */
        private Builder(@NotNull final Kind kind) {
            this.kind = Objects.requireNonNull(kind, "kind");
        }

        /**
         * Sets or clears the optional source-level declaration name.
         *
         * @param name the new name, or {@code null} for unnamed
         * @return this builder
         * @throws IllegalArgumentException if a non-null name is empty or contains a forbidden signature character
         */
        @Contract("_ -> this")
        @NotNull
        public Builder name(@Nullable final String name) {
            if (name != null) {
                JvmNames.requireIdentifier(name, "class name");
            }
            this.name = name;
            return this;
        }

        /**
         * Appends a formal type parameter.
         *
         * @param typeParameter the parameter to append
         * @return this builder
         * @throws NullPointerException if {@code typeParameter} is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder typeParameter(@NotNull final TypeParameter typeParameter) {
            this.typeParameters.add(Objects.requireNonNull(typeParameter, "typeParameter"));
            return this;
        }

        /**
         * Replaces the resolved superclass.
         *
         * @param superclass the new superclass
         * @return this builder
         * @throws NullPointerException if {@code superclass} is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder superclass(@NotNull final ClassType superclass) {
            this.superclass = Objects.requireNonNull(superclass, "superclass");
            return this;
        }

        /**
         * Appends a resolved superinterface.
         *
         * @param superinterface the interface to append
         * @return this builder
         * @throws NullPointerException if {@code superinterface} is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder superinterface(@NotNull final ClassType superinterface) {
            this.interfaces.add(Objects.requireNonNull(superinterface, "superinterface"));
            return this;
        }

        /**
         * Validates the accumulated header and returns an immutable snapshot.
         *
         * @return a new independent class-header model
         * @throws IllegalArgumentException if an interface has a non-Object superclass; a superinterface descriptor or
         *         formal parameter name is duplicated; locally declared type-variable class bounds form a cycle (the
         *         message lists its variables in declaration order); or a local type-variable occurrence has an
         *         inconsistent erasure
         */
        @Contract("-> new")
        @CheckReturnValue
        @NotNull
        public ClassHeaderModel build() {
            return new ClassHeaderModel(this);
        }
    }
}
