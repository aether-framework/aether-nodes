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

import de.splatgames.aether.nodes.kit.jvmsig.ConstructorShape;
import de.splatgames.aether.nodes.kit.jvmsig.internal.DescriptorWriter;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Describes one resolved JVM method or constructor.
 *
 * <p>The model separates the erased descriptor, the complete generic method signature, and the nullable value of the
 * class-file Signature attribute. Descriptors include synthetic enclosing-instance or enum parameters selected by
 * {@link ConstructorShape}; signatures always describe only source-level parameters. Varargs and declared exceptions
 * are retained as metadata but do not alter the descriptor.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=methodModel :
 * final ClassDesc comparable = ClassDesc.of("java.lang.Comparable");
 * final TypeVariable t = new TypeVariable("T", comparable);
 * final MethodModel sort = MethodModel.builder(PrimitiveType.VOID)
 *         .name("sort")
 *         .typeParameter(new TypeParameter("T", null,
 *                 List.of(ClassType.parameterized(comparable, TypeArgument.superBound(t)))))
 *         .parameter(ClassType.parameterized(ConstantDescs.CD_List, TypeArgument.exact(t)), "list")
 *         .build();
 * // sort.descriptorString()   -> (Ljava/util/List;)V
 * // sort.signatureAttribute() -> <T::Ljava/lang/Comparable<-TT;>;>(Ljava/util/List<TT;>;)V
 * }
 * <!-- @formatter:on -->
 *
 * <p>An inner constructor omits its synthetic outer parameter from the generic signature.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=innerConstructor :
 * final MethodModel constructor = MethodModel.builder(PrimitiveType.VOID)
 *         .constructor(ConstructorShape.INNER, ClassDesc.of("com.example.E"))
 *         .parameter(PrimitiveType.INT, "a")
 *         .build();
 * // constructor.descriptorString()   -> (Lcom/example/E;I)V
 * // constructor.signatureAttribute() -> null
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Limits</h2>
 * <p>Construction enforces the JVM's 255 parameter-slot limit. Constructors count {@code this} and synthetic
 * parameters; ordinary methods are static-capable and count descriptor parameters only. A descriptor or signature
 * whose modified UTF-8 representation exceeds a class-file CONSTANT_Utf8 entry is still representable here; the
 * emitting layer must reject it before writing a class file.
 *
 * <h2>Strictness</h2>
 * <p>Build rejects direct and indirect cycles among class bounds that are locally declared type variables. The
 * exception names every member of the cycle in declaration order. Interface bounds do not participate in this check.
 *
 * <h2>Thread safety</h2>
 * <p>Built models are immutable and thread-safe. The signature cache may be computed redundantly by racing readers but
 * always receives identical text. {@link Builder} is reusable and confined to one thread; each build copies its state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Builder
 * @see JvmLimits
 */
public final class MethodModel {

    /**
     * Formal method type parameters in declaration order.
     */
    @NotNull
    private final List<TypeParameter> typeParameters;

    /**
     * The resolved method return type.
     */
    @NotNull
    private final JvmType returnType;

    /**
     * Source-level parameters, excluding synthetic constructor parameters.
     */
    @NotNull
    private final List<Parameter> parameters;

    /**
     * Declared exception types in source order.
     */
    @NotNull
    private final List<JvmType> exceptionTypes;

    /**
     * Whether the last source-level parameter is variable arity.
     */
    private final boolean varargs;

    /**
     * The optional source-level method name.
     */
    @Nullable
    private final String name;

    /**
     * The constructor shape, or {@code null} for an ordinary method.
     */
    @Nullable
    private final ConstructorShape constructorShape;

    /**
     * The enclosing instance descriptor, present exactly for an inner constructor.
     */
    @Nullable
    private final ClassDesc outerInstance;

    /**
     * The eagerly computed erased method descriptor.
     */
    @NotNull
    private final String descriptorString;

    /**
     * Whether javac's rule requires a Signature attribute.
     */
    private final boolean hasSignatureAttribute;

    /**
     * The lazily computed complete generic signature.
     */
    @Nullable
    private String signatureString;

    /**
     * Validates and freezes a builder snapshot.
     *
     * @param builder the source builder
     * @throws IllegalArgumentException if the accumulated method violates a model invariant or JVM slot limit,
     *         including a cycle among locally declared type-variable class bounds
     */
    private MethodModel(@NotNull final Builder builder) {
        this.typeParameters = List.copyOf(builder.typeParameters);
        this.returnType = builder.returnType;
        this.parameters = List.copyOf(builder.parameters);
        this.exceptionTypes = List.copyOf(builder.exceptionTypes);
        this.varargs = builder.varargs;
        this.name = builder.name;
        this.constructorShape = builder.constructorShape;
        this.outerInstance = builder.outerInstance;

        if (this.constructorShape != null && this.returnType != PrimitiveType.VOID) {
            throw new IllegalArgumentException("constructor return type must be void");
        }
        if (this.constructorShape == ConstructorShape.INNER && this.outerInstance == null) {
            throw new IllegalArgumentException("INNER constructor needs an outer instance class");
        }
        if ((this.constructorShape == ConstructorShape.PLAIN || this.constructorShape == ConstructorShape.ENUM)
                && this.outerInstance != null) {
            throw new IllegalArgumentException(
                    this.constructorShape + " constructor must not have an outer instance class");
        }
        if (this.varargs && this.parameters.isEmpty()) {
            throw new IllegalArgumentException("variable arity method needs at least one parameter");
        }
        if (this.varargs && !(this.parameters.getLast().type() instanceof ArrayType)) {
            throw new IllegalArgumentException("variable arity parameter must be an array type: "
                    + SignatureWriter.bounded(this.parameters.getLast().type()));
        }
        for (final JvmType exceptionType : this.exceptionTypes) {
            if (exceptionType instanceof PrimitiveType || exceptionType instanceof ArrayType) {
                throw new IllegalArgumentException(
                        "exception type must be a class type or a type variable: " + exceptionText(exceptionType));
            }
            if (exceptionType instanceof final ClassType classType && classType.isGeneric()) {
                throw new IllegalArgumentException(
                        "exception type must not be parameterized: " + SignatureWriter.bounded(classType));
            }
        }
        ModelChecks.requireDistinctTypeParameters(this.typeParameters);
        ModelChecks.requireAcyclicTypeVariableClassBounds(this.typeParameters);
        final List<JvmType> roots = new ArrayList<>(
                1 + this.parameters.size() + this.exceptionTypes.size());
        roots.add(this.returnType);
        for (final Parameter parameter : this.parameters) {
            roots.add(parameter.type());
        }
        roots.addAll(this.exceptionTypes);
        ModelChecks.requireConsistentTypeVariables(this.typeParameters, roots);

        final int descriptorSlots = DescriptorWriter.descriptorSlots(this.constructorShape, this.parameters);
        final boolean constructor = this.constructorShape != null;
        final int allowedDescriptorSlots = JvmLimits.MAX_PARAMETER_SLOTS - (constructor ? 1 : 0);
        if (descriptorSlots > allowedDescriptorSlots) {
            throw new IllegalArgumentException("parameters need " + (descriptorSlots + (constructor ? 1 : 0))
                    + " slots, but at most 255 are allowed");
        }
        this.descriptorString = DescriptorWriter.methodDescriptor(
                this.constructorShape, this.outerInstance, this.parameters, this.returnType);
        this.hasSignatureAttribute = SignatureAttributes.method(
                this.typeParameters, this.returnType, this.parameters, this.exceptionTypes, this.constructorShape);
    }

    /**
     * Starts a reusable builder for a method with the given return type.
     *
     * @param returnType the resolved return type
     * @return a new builder with no parameters, exceptions, name, or constructor shape
     * @throws NullPointerException if {@code returnType} is {@code null}
     */
    @Contract(value = "_ -> new", pure = true)
    @CheckReturnValue
    @NotNull
    public static Builder builder(@NotNull final JvmType returnType) {
        return new Builder(returnType);
    }

    /**
     * Returns formal method type parameters in declaration order.
     *
     * @return the unmodifiable copied parameter list
     */
    @Contract(pure = true)
    @NotNull
    public @Unmodifiable List<TypeParameter> typeParameters() {
        return this.typeParameters;
    }

    /**
     * Returns the resolved method return type.
     *
     * @return the return type; constructors always use {@link PrimitiveType#VOID}
     */
    @Contract(pure = true)
    @NotNull
    public JvmType returnType() {
        return this.returnType;
    }

    /**
     * Returns source-level parameters without synthetic constructor parameters.
     *
     * @return the unmodifiable copied parameter list
     */
    @Contract(pure = true)
    @NotNull
    public @Unmodifiable List<Parameter> parameters() {
        return this.parameters;
    }

    /**
     * Returns declared exception types in source order.
     *
     * @return the unmodifiable copied exception list
     */
    @Contract(pure = true)
    @NotNull
    public @Unmodifiable List<JvmType> exceptionTypes() {
        return this.exceptionTypes;
    }

    /**
     * Reports whether the final parameter is variable arity.
     *
     * @return the varargs flag; {@code false} by default
     */
    @Contract(pure = true)
    public boolean isVarargs() {
        return this.varargs;
    }

    /**
     * Returns the optional source-level method name.
     *
     * @return the validated name, or {@code null} when unnamed
     */
    @Contract(pure = true)
    @Nullable
    public String name() {
        return this.name;
    }

    /**
     * Reports whether the model describes a constructor.
     *
     * @return {@code true} exactly when {@link #constructorShape()} is non-null
     */
    @Contract(pure = true)
    public boolean isConstructor() {
        return this.constructorShape != null;
    }

    /**
     * Returns the constructor's synthetic-parameter shape.
     *
     * @return the constructor shape, or {@code null} for an ordinary method
     */
    @Contract(pure = true)
    @Nullable
    public ConstructorShape constructorShape() {
        return this.constructorShape;
    }

    /**
     * Returns the synthetic enclosing-instance class of an inner constructor.
     *
     * @return a class descriptor exactly when the constructor shape is {@link ConstructorShape#INNER}
     */
    @Contract(pure = true)
    @Nullable
    public ClassDesc outerInstance() {
        return this.outerInstance;
    }

    /**
     * Returns the erased JVM method descriptor, including synthetic constructor parameters.
     *
     * @return the eagerly computed method descriptor
     */
    @Contract(pure = true)
    @NotNull
    public String descriptorString() {
        return this.descriptorString;
    }

    /**
     * Returns the complete generic method signature without synthetic constructor parameters.
     *
     * <p>The value exists even when no Signature attribute is necessary. If any declared exception is a top-level type
     * variable, all declared exceptions are included after {@code ^} in declaration order.
     *
     * @return the complete generic method signature
     */
    @Contract(pure = true)
    @NotNull
    public String signatureString() {
        String result = this.signatureString;
        if (result == null) {
            result = SignatureWriter.methodSignature(this);
            this.signatureString = result;
        }
        return result;
    }

    /**
     * Returns the value javac would place in a Signature attribute.
     *
     * @return the complete signature when generic information, a thrown type variable, or an enum constructor requires
     *         the attribute; otherwise {@code null}
     */
    @Contract(pure = true)
    @Nullable
    public String signatureAttribute() {
        return this.hasSignatureAttribute ? this.signatureString() : null;
    }

    /**
     * Compares all declaration and constructor-shape properties by value.
     *
     * @param other the candidate value
     * @return {@code true} when the two models describe the same resolved method
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof final MethodModel method)
                || this.varargs != method.varargs
                || this.constructorShape != method.constructorShape
                || !Objects.equals(this.name, method.name)
                || !Objects.equals(this.outerInstance, method.outerInstance)
                || !TypeEquality.types(this.returnType, method.returnType)
                || !this.typeParameters.equals(method.typeParameters)
                || !this.parameters.equals(method.parameters)
                || this.exceptionTypes.size() != method.exceptionTypes.size()) {
            return false;
        }
        for (int index = 0; index < this.exceptionTypes.size(); index++) {
            if (!TypeEquality.types(this.exceptionTypes.get(index), method.exceptionTypes.get(index))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns a deterministic hash over signature, descriptor, names, exceptions, varargs, and constructor shape.
     *
     * @return the model hash, independent of enum and constant-descriptor identity hashes
     */
    @Override
    @Contract(pure = true)
    @SuppressWarnings("EnumOrdinal")
    public int hashCode() {
        int result = this.signatureString().hashCode();
        result = 31 * result + this.descriptorString.hashCode();
        result = 31 * result + Objects.hashCode(this.name);
        for (final Parameter parameter : this.parameters) {
            result = 31 * result + Objects.hashCode(parameter.name());
        }
        for (final JvmType exceptionType : this.exceptionTypes) {
            result = 31 * result + SignatureWriter.hash(exceptionType);
        }
        result = 31 * result + (this.varargs ? 1 : 0);
        result = 31 * result + (this.constructorShape == null ? 0 : this.constructorShape.ordinal() + 1);
        return result;
    }

    /**
     * Returns a bounded descriptor-oriented rendering.
     *
     * @return text such as {@code MethodModel[plain (Ljava/lang/String;[I)V]} or an {@code <init>} form
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String toString() {
        final String prefix = this.constructorShape != null
                ? "<init> "
                : this.name == null ? "" : JvmNames.bounded(this.name) + " ";
        final String signature = this.hasSignatureAttribute
                ? " signature=" + SignatureWriter.boundedMethodSignature(this)
                : "";
        return "MethodModel[" + prefix + JvmNames.bounded(this.descriptorString) + signature + "]";
    }

    /**
     * Renders a rejected exception type for an actionable validation message.
     *
     * @param exceptionType the primitive or array exception type
     * @return a primitive keyword or bounded array signature
     */
    @Contract(pure = true)
    @NotNull
    private static String exceptionText(@NotNull final JvmType exceptionType) {
        return exceptionType instanceof final PrimitiveType primitive
                ? primitive.keyword()
                : SignatureWriter.bounded(exceptionType);
    }

    /**
     * Accumulates source-level method properties before producing immutable snapshots.
     *
     * <p>A builder starts with no type parameters, parameters, exceptions, name, constructor shape, or varargs flag.
     * Calls append in declaration order except scalar settings, which replace their prior value. Calling
     * {@link #build()} repeatedly is supported; each model owns copied lists and later builder changes do not affect
     * it.
     * Builders are mutable and confined to one thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see MethodModel#builder(JvmType)
     */
    public static final class Builder {

        /**
         * Formal type parameters accumulated in declaration order.
         */
        @NotNull
        private final List<TypeParameter> typeParameters = new ArrayList<>();

        /**
         * The return type supplied when the builder was created.
         */
        @NotNull
        private final JvmType returnType;

        /**
         * Source-level parameters accumulated in declaration order.
         */
        @NotNull
        private final List<Parameter> parameters = new ArrayList<>();

        /**
         * Exception types accumulated in declaration order.
         */
        @NotNull
        private final List<JvmType> exceptionTypes = new ArrayList<>();

        /**
         * Whether the final parameter is variable arity.
         */
        private boolean varargs;

        /**
         * The optional source-level name.
         */
        @Nullable
        private String name;

        /**
         * The selected constructor shape, or {@code null}.
         */
        @Nullable
        private ConstructorShape constructorShape;

        /**
         * The selected enclosing instance class, or {@code null}.
         */
        @Nullable
        private ClassDesc outerInstance;

        /**
         * Creates an empty builder for a fixed return type.
         *
         * @param returnType the resolved return type
         * @throws NullPointerException if {@code returnType} is {@code null}
         */
        private Builder(@NotNull final JvmType returnType) {
            this.returnType = Objects.requireNonNull(returnType, "returnType");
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
         * Appends an already validated source-level parameter.
         *
         * @param parameter the parameter to append
         * @return this builder
         * @throws NullPointerException if {@code parameter} is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder parameter(@NotNull final Parameter parameter) {
            this.parameters.add(Objects.requireNonNull(parameter, "parameter"));
            return this;
        }

        /**
         * Creates and appends a source-level parameter.
         *
         * @param type the non-void parameter type
         * @param name the optional source-level name
         * @return this builder
         * @throws NullPointerException if {@code type} is {@code null}
         * @throws IllegalArgumentException if {@code type} is void or {@code name} is invalid
         */
        @Contract("_, _ -> this")
        @NotNull
        public Builder parameter(@NotNull final JvmType type, @Nullable final String name) {
            this.parameters.add(new Parameter(type, name));
            return this;
        }

        /**
         * Appends a declared exception type.
         *
         * <p>Whether the type is throwable and non-parameterized is checked by {@link #build()} after all values have
         * been accumulated.
         *
         * @param exceptionType the resolved exception type
         * @return this builder
         * @throws NullPointerException if {@code exceptionType} is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder exception(@NotNull final JvmType exceptionType) {
            this.exceptionTypes.add(Objects.requireNonNull(exceptionType, "exceptionType"));
            return this;
        }

        /**
         * Sets whether the final parameter is variable arity.
         *
         * @param varargs {@code true} for a variable-arity declaration
         * @return this builder
         */
        @Contract("_ -> this")
        @NotNull
        public Builder varargs(final boolean varargs) {
            this.varargs = varargs;
            return this;
        }

        /**
         * Sets or clears the optional source-level method name.
         *
         * @param name the new name, or {@code null} to leave the model unnamed
         * @return this builder
         * @throws IllegalArgumentException if a non-null name is empty or contains a forbidden signature character
         */
        @Contract("_ -> this")
        @NotNull
        public Builder name(@Nullable final String name) {
            if (name != null) {
                JvmNames.requireIdentifier(name, "method name");
            }
            this.name = name;
            return this;
        }

        /**
         * Configures the model as a constructor, replacing any prior constructor configuration.
         *
         * <p>An inner shape requires a non-null outer class at build time; plain and enum shapes require {@code null}.
         * Any non-null descriptor is validated immediately.
         *
         * @param shape the constructor shape
         * @param outerInstance the enclosing instance class for {@link ConstructorShape#INNER}, otherwise {@code null}
         * @return this builder
         * @throws NullPointerException if {@code shape} is {@code null}
         * @throws IllegalArgumentException if a non-null {@code outerInstance} is not a usable class descriptor
         */
        @Contract("_, _ -> this")
        @NotNull
        public Builder constructor(@NotNull final ConstructorShape shape,
                @Nullable final ClassDesc outerInstance) {
            final ConstructorShape checkedShape = Objects.requireNonNull(shape, "shape");
            if (outerInstance != null) {
                JvmNames.requireClassOrInterface(outerInstance, "outer instance class");
            }
            this.constructorShape = checkedShape;
            this.outerInstance = outerInstance;
            return this;
        }

        /**
         * Validates the accumulated declaration and returns an immutable snapshot.
         *
         * @return a new independent method model
         * @throws IllegalArgumentException if a constructor has a non-void return, its outer-instance setting conflicts
         *         with its shape, varargs lacks an array final parameter, or an exception type is invalid or
         *         parameterized; a type-parameter name is duplicated; locally declared type-variable class bounds form
         *         a cycle (the message lists its variables in declaration order); a local type-variable erasure is
         *         inconsistent; constructors need more than 255 JVM slots including {@code this} and synthetic
         *         parameters; or an ordinary method needs more than 255 descriptor parameter slots
         */
        @Contract("-> new")
        @CheckReturnValue
        @NotNull
        public MethodModel build() {
            return new MethodModel(this);
        }
    }
}
