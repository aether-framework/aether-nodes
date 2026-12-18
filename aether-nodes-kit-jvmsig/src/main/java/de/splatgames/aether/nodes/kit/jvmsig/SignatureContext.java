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

package de.splatgames.aether.nodes.kit.jvmsig;

import de.splatgames.aether.nodes.diagnostic.DiagnosticException;
import de.splatgames.aether.nodes.kit.jvmsig.internal.JvmNames;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeParameter;
import de.splatgames.aether.nodes.kit.jvmsig.syntax.ClassHeaderSyntax;
import de.splatgames.aether.nodes.kit.jvmsig.syntax.FeatureUse;
import de.splatgames.aether.nodes.kit.jvmsig.syntax.SignatureParser;
import de.splatgames.aether.nodes.kit.jvmsig.syntax.TypeParamSyntax;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.lang.constant.ClassDesc;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Supplies declaring-class information and enclosing type-parameter scopes to signature compilation.
 *
 * <p>Level zero describes the declaring class; each following level describes its immediately enclosing class. A text
 * level is {@code ""} for a non-generic class or a Java type-parameter list such as
 * {@code <K, V extends Number>}. Resolved levels are useful when their bound classes are intentionally outside the
 * configured oracle. Text and resolved accessors always have the same number of levels.
 *
 * <p>A static-member context suppresses implicit enclosing-instance qualification and affects descriptor slot
 * accounting. It does not remove supplied class type parameters from descriptor and generic-signature resolution;
 * this compiler represents JVM signatures and does not validate Java source static-context restrictions.
 *
 * <h2>Class headers</h2>
 * <p>For {@link SignatureCompiler#classHeader(SignatureInput, SignatureContext)}, the declaring class is the class
 * being declared. Level zero stands for that class and its configured type-parameter entry is ignored because the
 * header declares those parameters; levels one and later are enclosing classes. {@link #outerClass()} supplies the
 * enclosing class when the oracle does not know the declared class. {@link #staticMember()} marks a static member
 * declaration, and {@link #constructorShape()} is ignored.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=signatureContextInner :
 * final SignatureContext context = SignatureContext.builder()
 *         .declaringClass(ClassDesc.ofDescriptor("Lcom/example/E$Inner;"))
 *         .classTypeParameters("<V>", "<K>")
 *         .constructorShape(ConstructorShape.INNER)
 *         .outerClass(ClassDesc.ofDescriptor("Lcom/example/E;"))
 *         .build();
 * final String descriptor = SignatureCompiler.defaults()
 *         .constructor(SignatureInput.of("Inner(int value)"), context)
 *         .valueOrThrow().descriptor();
 * // descriptor -> (Lcom/example/E;I)V
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * <p>Instances are immutable and thread-safe. Builders are mutable, reusable, and confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SignatureCompiler
 * @see Builder
 */
public final class SignatureContext {

    /**
     * Shared empty context.
     */
    @NotNull
    private static final SignatureContext NONE = new SignatureContext(
            null, List.of(), List.of(), false, null, null);

    /**
     * Declaring class descriptor or absence sentinel.
     */
    @Nullable
    private final ClassDesc declaringClass;

    /**
     * One textual slot per enclosing level.
     */
    @NotNull
    private final List<String> classTypeParameterTexts;

    /**
     * One resolved slot per enclosing level.
     */
    @NotNull
    private final List<List<TypeParameter>> resolvedClassTypeParameters;

    /**
     * Whether the declaration occurs in static context.
     */
    private final boolean staticMember;

    /**
     * Explicit constructor shape or absence sentinel.
     */
    @Nullable
    private final ConstructorShape constructorShape;

    /**
     * Explicit outer class or absence sentinel.
     */
    @Nullable
    private final ClassDesc outerClass;

    /**
     * Copies one validated context state.
     *
     * @param declaringClass declaring class or {@code null}
     * @param classTypeParameterTexts textual level slots
     * @param resolvedClassTypeParameters resolved level slots
     * @param staticMember static-context flag
     * @param constructorShape explicit shape or {@code null}
     * @param outerClass explicit outer class or {@code null}
     */
    private SignatureContext(@Nullable final ClassDesc declaringClass,
            @NotNull final List<String> classTypeParameterTexts,
            @NotNull final List<List<TypeParameter>> resolvedClassTypeParameters,
            final boolean staticMember,
            @Nullable final ConstructorShape constructorShape,
            @Nullable final ClassDesc outerClass) {
        this.declaringClass = declaringClass;
        this.classTypeParameterTexts = List.copyOf(classTypeParameterTexts);
        final List<List<TypeParameter>> levels = new ArrayList<>();
        for (final List<TypeParameter> level : resolvedClassTypeParameters) {
            levels.add(List.copyOf(level));
        }
        this.resolvedClassTypeParameters = List.copyOf(levels);
        this.staticMember = staticMember;
        this.constructorShape = constructorShape;
        this.outerClass = outerClass;
    }

    /**
     * Returns the shared empty instance with no declaring class or enclosing scopes.
     *
     * @return the immutable shared context
     */
    @NotNull
    @Contract(pure = true)
    public static SignatureContext none() {
        return NONE;
    }

    /**
     * Starts an empty context builder.
     *
     * @return a new mutable builder
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns the class that declares the compiled member.
     *
     * @return a class or interface descriptor, or {@code null} when compilation is not member-specific
     */
    @Nullable
    public ClassDesc declaringClass() {
        return this.declaringClass;
    }

    /**
     * Returns one textual slot per class level.
     *
     * @return an unmodifiable list using {@code ""} for resolved or non-generic levels
     */
    @NotNull
    public @Unmodifiable List<String> classTypeParameterTexts() {
        return this.classTypeParameterTexts;
    }

    /**
     * Returns one resolved slot per class level.
     *
     * @return an unmodifiable deep list using an empty list for text levels
     */
    @NotNull
    public @Unmodifiable List<List<TypeParameter>> resolvedClassTypeParameters() {
        return this.resolvedClassTypeParameters;
    }

    /**
     * Reports whether compilation suppresses implicit enclosing-instance qualification and counts as static.
     *
     * <p>The flag does not hide configured class type parameters from JVM-signature resolution.
     *
     * @return the configured static-context flag
     */
    public boolean staticMember() {
        return this.staticMember;
    }

    /**
     * Returns the explicit constructor shape.
     *
     * @return the shape, or {@code null} to ask the class oracle
     */
    @Nullable
    public ConstructorShape constructorShape() {
        return this.constructorShape;
    }

    /**
     * Returns the explicitly supplied enclosing-instance class.
     *
     * @return a class or interface descriptor, or {@code null}
     */
    @Nullable
    public ClassDesc outerClass() {
        return this.outerClass;
    }

    /**
     * Returns a bounded summary of the class and level settings.
     *
     * @return text no longer than 256 UTF-16 code units
     */
    @Override
    @NotNull
    @Contract(pure = true)
    public String toString() {
        final String classText = this.declaringClass == null ? "none" : this.declaringClass.displayName();
        final String raw = "SignatureContext[class=" + classText
                + ", levels=" + this.classTypeParameterTexts.size()
                + ", static=" + this.staticMember
                + ", shape=" + this.constructorShape
                + ", outer=" + (this.outerClass == null ? "none" : this.outerClass.displayName()) + "]";
        return raw.length() <= 256 ? raw : raw.substring(0, 255) + "…";
    }

    /**
     * Accumulates declaring-class and enclosing-scope settings.
     *
     * <p>Each type-parameter call appends levels; scalar settings replace their prior values. Validation and defensive
     * copying happen at {@link #build()}, which may be called repeatedly.
     *
     * <h2>Thread safety</h2>
     * <p>A builder is mutable and confined to one thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see SignatureContext#builder()
     */
    public static final class Builder {

        /**
         * Pending declaring class.
         */
        @Nullable
        private ClassDesc declaringClass;

        /**
         * Pending textual level slots.
         */
        @NotNull
        private final List<String> textLevels = new ArrayList<>();

        /**
         * Pending resolved level slots.
         */
        @NotNull
        private final List<List<TypeParameter>> resolvedLevels = new ArrayList<>();

        /**
         * Pending static-context flag.
         */
        private boolean staticMember;

        /**
         * Pending explicit constructor shape.
         */
        @Nullable
        private ConstructorShape constructorShape;

        /**
         * Pending explicit outer class.
         */
        @Nullable
        private ClassDesc outerClass;

        /**
         * Creates an empty context builder.
         */
        private Builder() {
        }

        /**
         * Sets the declaring class.
         *
         * @param declaringClass class or interface descriptor
         * @return this builder
         * @throws NullPointerException if {@code declaringClass} is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder declaringClass(@NotNull final ClassDesc declaringClass) {
            this.declaringClass = Objects.requireNonNull(declaringClass, "declaringClass");
            return this;
        }

        /**
         * Appends textual class levels in declaring-to-enclosing order.
         *
         * @param typeParameterLists one type-parameter list or empty string per class level
         * @return this builder
         * @throws NullPointerException if the array or an element is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder classTypeParameters(@NotNull final String... typeParameterLists) {
            Objects.requireNonNull(typeParameterLists, "typeParameterLists");
            for (int index = 0; index < typeParameterLists.length; index++) {
                final String text = Objects.requireNonNull(typeParameterLists[index],
                        "typeParameterLists[" + index + "]");
                this.textLevels.add(text);
                this.resolvedLevels.add(List.of());
            }
            return this;
        }

        /**
         * Appends one already resolved class level.
         *
         * @param resolved formal parameters for one class level
         * @return this builder
         * @throws NullPointerException if {@code resolved} or an element is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder classTypeParameters(@NotNull final List<TypeParameter> resolved) {
            Objects.requireNonNull(resolved, "resolved");
            final List<TypeParameter> copied = new ArrayList<>();
            for (int index = 0; index < resolved.size(); index++) {
                copied.add(Objects.requireNonNull(resolved.get(index), "resolved[" + index + "]"));
            }
            this.textLevels.add("");
            this.resolvedLevels.add(List.copyOf(copied));
            return this;
        }

        /**
         * Sets whether the compiled member suppresses implicit enclosing-instance qualification and counts as static.
         *
         * <p>The setting retains configured class type parameters for JVM-signature resolution.
         *
         * @param isStatic static-context flag
         * @return this builder
         */
        @Contract("_ -> this")
        @NotNull
        public Builder staticMember(final boolean isStatic) {
            this.staticMember = isStatic;
            return this;
        }

        /**
         * Sets an explicit constructor shape.
         *
         * @param shape constructor synthetic-parameter shape
         * @return this builder
         * @throws NullPointerException if {@code shape} is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder constructorShape(@NotNull final ConstructorShape shape) {
            this.constructorShape = Objects.requireNonNull(shape, "shape");
            return this;
        }

        /**
         * Sets the explicit enclosing-instance class.
         *
         * @param outer class or interface descriptor
         * @return this builder
         * @throws NullPointerException if {@code outer} is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder outerClass(@NotNull final ClassDesc outer) {
            this.outerClass = Objects.requireNonNull(outer, "outer");
            return this;
        }

        /**
         * Validates settings and creates an independent immutable snapshot.
         *
         * @return a new context independent of later builder changes
         * @throws IllegalArgumentException if a class descriptor is not a class or interface, a textual level is not
         *         exactly an optional-annotation-prefixed non-empty type-parameter list, a level repeats a name, or an
         *         outer class conflicts with a plain or enum shape
         */
        @Contract("-> new")
        @CheckReturnValue
        @NotNull
        public SignatureContext build() {
            if (this.declaringClass != null) {
                JvmNames.requireClassOrInterface(this.declaringClass, "declaring class");
            }
            if (this.outerClass != null) {
                JvmNames.requireClassOrInterface(this.outerClass, "outer class");
            }
            if (this.outerClass != null
                    && (this.constructorShape == ConstructorShape.PLAIN
                    || this.constructorShape == ConstructorShape.ENUM)) {
                throw new IllegalArgumentException("outer class is only valid for an inner constructor shape");
            }
            for (int index = 0; index < this.textLevels.size(); index++) {
                final String text = this.textLevels.get(index);
                if (!text.isEmpty() && this.resolvedLevels.get(index).isEmpty()) {
                    validateTextLevel(text, index);
                }
                validateUniqueNames(this.resolvedLevels.get(index), index);
            }
            return new SignatureContext(this.declaringClass, this.textLevels, this.resolvedLevels,
                    this.staticMember, this.constructorShape, this.outerClass);
        }

        /**
         * Validates one textual level with the signature class-header grammar.
         *
         * @param text textual type-parameter list
         * @param level zero-based level index
         * @throws IllegalArgumentException if the text has diagnostics or any other class-header component
         */
        private static void validateTextLevel(@NotNull final String text, final int level) {
            final ParseResult<ClassHeaderSyntax> parsed = SignatureParser.parseClassHeader(
                    SourceText.of("<class type parameters>", text));
            if (parsed.hasErrors()) {
                try {
                    parsed.valueOrThrow();
                } catch (final DiagnosticException exception) {
                    throw new IllegalArgumentException(
                            "class type-parameter level " + level + ": " + exception.getMessage(), exception);
                }
            }
            final ClassHeaderSyntax header = parsed.value();
            if (header == null || header.kind() != null || header.name() != null || !header.modifiers().isEmpty()
                    || header.typeParameters().isEmpty() || header.superclass() != null
                    || !header.interfaces().isEmpty()) {
                throw new IllegalArgumentException(
                        "class type-parameter level " + level + " must contain only a non-empty type-parameter list");
            }
            for (final FeatureUse use : header.features()) {
                if (use.feature() != SignatureFeature.ANNOTATIONS) {
                    throw new IllegalArgumentException(
                            "class type-parameter level " + level + " contains an unsupported source feature");
                }
            }
            final Set<String> names = new HashSet<>();
            for (final TypeParamSyntax parameter : header.typeParameters()) {
                if (!names.add(parameter.name())) {
                    throw new IllegalArgumentException(
                            "class type-parameter level " + level + " repeats " + parameter.name());
                }
            }
        }

        /**
         * Rejects duplicate names in one resolved level.
         *
         * @param parameters resolved level
         * @param level zero-based level index
         * @throws IllegalArgumentException if a name repeats
         */
        private static void validateUniqueNames(@NotNull final List<TypeParameter> parameters, final int level) {
            final Set<String> names = new HashSet<>();
            for (final TypeParameter parameter : parameters) {
                if (!names.add(parameter.name())) {
                    throw new IllegalArgumentException(
                            "class type-parameter level " + level + " repeats " + parameter.name());
                }
            }
        }
    }
}
