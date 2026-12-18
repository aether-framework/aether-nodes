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

package de.splatgames.aether.nodes.kit.jvmsig.internal.compile;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureContext;
import de.splatgames.aether.nodes.kit.jvmsig.internal.JvmNames;
import de.splatgames.aether.nodes.kit.jvmsig.model.ArrayType;
import de.splatgames.aether.nodes.kit.jvmsig.model.ClassHeaderModel;
import de.splatgames.aether.nodes.kit.jvmsig.model.ClassType;
import de.splatgames.aether.nodes.kit.jvmsig.model.JvmType;
import de.splatgames.aether.nodes.kit.jvmsig.model.PrimitiveType;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeArgument;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeParameter;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeVariable;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassInfo;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassKind;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.LookupStatus;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.NestKind;
import de.splatgames.aether.nodes.kit.jvmsig.syntax.ClassHeaderSyntax;
import de.splatgames.aether.nodes.kit.jvmsig.syntax.TypeSyntax;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.constant.ClassDesc;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Resolves one parsed class header and validates direct-supertype constraints before model construction.
 *
 * <p>The declared class is inserted into the per-call oracle memo before binding its formal parameters. Direct
 * superinterfaces are de-duplicated by erased descriptor, with maps used only for lookup. Source iteration determines
 * diagnostic and model order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ClassHeaderCompiler {

    /**
     * Immutable compiler settings.
     */
    @NotNull
    private final CompilerSettings settings;

    /**
     * Per-call oracle memo.
     */
    @NotNull
    private final OracleMemo memo;

    /**
     * Diagnostic helper.
     */
    @NotNull
    private final Report report;

    /**
     * Header-specific context.
     */
    @NotNull
    private final SignatureContext context;

    /**
     * Cooperative cancellation token.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Parsed class-header syntax.
     */
    @NotNull
    private final ClassHeaderSyntax syntax;

    /**
     * Context type parameters with level zero reserved for this header.
     */
    @NotNull
    private final List<List<TypeParameter>> resolvedLevels;

    /**
     * Creates one single-use class-header compiler.
     *
     * @param settings immutable compiler settings
     * @param memo per-call class metadata memo
     * @param report diagnostic helper
     * @param context class-header context
     * @param cancellation cancellation token
     * @param syntax parsed header syntax
     * @param resolvedLevels resolved context levels
     * @throws NullPointerException if an argument is {@code null}
     */
    public ClassHeaderCompiler(@NotNull final CompilerSettings settings,
            @NotNull final OracleMemo memo,
            @NotNull final Report report,
            @NotNull final SignatureContext context,
            @NotNull final Cancellation cancellation,
            @NotNull final ClassHeaderSyntax syntax,
            @NotNull final List<List<TypeParameter>> resolvedLevels) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.memo = Objects.requireNonNull(memo, "memo");
        this.report = Objects.requireNonNull(report, "report");
        this.context = Objects.requireNonNull(context, "context");
        this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
        this.syntax = Objects.requireNonNull(syntax, "syntax");
        this.resolvedLevels = List.copyOf(Objects.requireNonNull(resolvedLevels, "resolvedLevels"));
    }

    /**
     * Resolves the declaration, checks every direct supertype, and builds the immutable model.
     *
     * @return resolved model, or {@code null} after an error diagnostic
     * @throws IllegalStateException if resolved values violate an internal model invariant
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    public ClassHeaderModel compile() {
        final ClassHeaderModel.Kind kind = this.syntax.kind() == null
                ? ClassHeaderModel.Kind.CLASS : this.syntax.kind();
        final String declared = this.declaredInternalName();
        final boolean staticHeader = this.syntax.modifiers().contains("static")
                || kind == ClassHeaderModel.Kind.INTERFACE || this.context.staticMember();
        if (declared != null) {
            this.declareSelf(declared, kind, staticHeader);
        }
        final EnclosingChain chain = EnclosingChain.forClassHeader(
                this.context, declared, this.resolvedLevels, this.memo, staticHeader);
        final TypeParameterBinder binder = new TypeParameterBinder(
                this.settings, this.memo, this.report, chain, this.cancellation);
        final List<TypeParameter> typeParameters = binder.bind(this.syntax.typeParameters());
        final TypeResolver resolver = binder.resolver(typeParameters);

        ClassType superclass = null;
        if (kind == ClassHeaderModel.Kind.CLASS && this.syntax.superclass() != null) {
            superclass = this.resolveSupertype(this.syntax.superclass(), true, resolver, null);
        }
        final Map<ClassDesc, TypeSyntax> firstInterfaces = new HashMap<>();
        final java.util.ArrayList<ClassType> interfaces = new java.util.ArrayList<>();
        for (final TypeSyntax interfaceSyntax : this.syntax.interfaces()) {
            this.cancellation.checkCancelled();
            final ClassType resolved = this.resolveSupertype(
                    interfaceSyntax, false, resolver, firstInterfaces);
            if (resolved != null) {
                interfaces.add(resolved);
            }
        }
        if (this.report.hasErrors()) {
            return null;
        }
        try {
            final ClassHeaderModel.Builder builder = ClassHeaderModel.builder(kind).name(this.syntax.name());
            for (final TypeParameter parameter : typeParameters) {
                builder.typeParameter(parameter);
            }
            if (superclass != null) {
                builder.superclass(superclass);
            }
            for (final ClassType superinterface : interfaces) {
                builder.superinterface(superinterface);
            }
            return builder.build();
        } catch (final IllegalArgumentException exception) {
            throw new IllegalStateException(
                    "internal error while building a resolved class-header model", exception);
        }
    }

    /**
     * Determines the class being declared from explicit context or header name and current package.
     *
     * @return internal name, or {@code null} for an anonymous header
     */
    @Nullable
    private String declaredInternalName() {
        if (this.context.declaringClass() != null) {
            return JvmNames.internalName(this.context.declaringClass());
        }
        if (this.syntax.name() == null) {
            return null;
        }
        final String packageName = this.settings.imports().currentPackage();
        return packageName == null || packageName.isEmpty()
                ? this.syntax.name() : packageName.replace('.', '/') + "/" + this.syntax.name();
    }

    /**
     * Derives authoritative metadata for the class currently being declared and replaces its oracle answer.
     *
     * @param declared declared internal name
     * @param kind declaration kind
     * @param staticHeader whether the declaration is static
     */
    private void declareSelf(@NotNull final String declared,
            @NotNull final ClassHeaderModel.Kind kind,
            final boolean staticHeader) {
        final ClassInfo answer = this.memo.lookup(declared);
        final ClassKind classKind = kind == ClassHeaderModel.Kind.INTERFACE
                ? ClassKind.INTERFACE : ClassKind.CLASS;
        final ClassInfo.Builder builder = ClassInfo.present(declared, classKind)
                .typeParameterCount(this.syntax.typeParameters().size())
                .enumType(answer.status() == LookupStatus.PRESENT && answer.isEnum()
                        && kind == ClassHeaderModel.Kind.CLASS);
        final String outer;
        final NestKind nestKind;
        if (answer.status() == LookupStatus.PRESENT && answer.nestKind() == NestKind.LOCAL_OR_ANONYMOUS) {
            outer = answer.outerInternalName();
            nestKind = NestKind.LOCAL_OR_ANONYMOUS;
        } else {
            final String explicitOuter = this.context.outerClass() == null
                    ? null : JvmNames.internalName(this.context.outerClass());
            final String knownOuter = answer.status() == LookupStatus.PRESENT
                    && (answer.nestKind() == NestKind.STATIC_MEMBER
                    || answer.nestKind() == NestKind.INNER_MEMBER)
                    ? answer.outerInternalName() : null;
            outer = explicitOuter == null ? knownOuter : explicitOuter;
            if (outer == null) {
                nestKind = NestKind.TOP_LEVEL;
            } else if (staticHeader || (answer.status() == LookupStatus.PRESENT
                    && answer.nestKind() == NestKind.STATIC_MEMBER)) {
                nestKind = NestKind.STATIC_MEMBER;
            } else {
                nestKind = NestKind.INNER_MEMBER;
            }
        }
        builder.nestKind(nestKind).outerInternalName(outer);
        this.memo.declare(builder.build());
    }

    /**
     * Resolves and validates one direct superclass or superinterface.
     *
     * @param syntax direct-supertype syntax
     * @param superclassPosition whether a class superclass is being resolved
     * @param resolver type resolver
     * @param firstInterfaces first occurrences by erasure, or {@code null} for the superclass
     * @return accepted class type, or {@code null} after failure
     * @throws NullPointerException if {@code firstInterfaces} is {@code null} for a superinterface
     */
    @Nullable
    private ClassType resolveSupertype(@NotNull final TypeSyntax syntax,
            final boolean superclassPosition,
            @NotNull final TypeResolver resolver,
            @Nullable final Map<ClassDesc, TypeSyntax> firstInterfaces) {
        this.cancellation.checkCancelled();
        final JvmType type = resolver.resolve(syntax, 0);
        if (type == null) {
            return null;
        }
        final String typeText = this.report.typeText(syntax.start(), syntax.end());
        if (type instanceof PrimitiveType || type instanceof ArrayType) {
            this.report.invalidSupertype(typeText,
                    "a supertype must be a class or interface type", syntax.start(), syntax.end());
            return null;
        }
        if (type instanceof TypeVariable) {
            this.report.invalidSupertype(typeText,
                    "a type variable cannot be used as a supertype", syntax.start(), syntax.end());
            return null;
        }
        final ClassType classType = (ClassType) type;
        for (final TypeArgument argument : classType.arguments()) {
            if (argument instanceof TypeArgument.Wildcard) {
                this.report.invalidSupertype(typeText,
                        "a supertype cannot have wildcard type arguments", syntax.start(), syntax.end());
                return null;
            }
        }
        final ClassInfo info = syntax instanceof final TypeSyntax.Named named ? resolver.classInfo(named) : null;
        if (info != null && info.status() == LookupStatus.PRESENT) {
            if (superclassPosition && info.kind() == ClassKind.INTERFACE) {
                this.report.supertypeKind(typeText, "an interface", "a class", syntax.start(), syntax.end());
                return null;
            }
            if (!superclassPosition && info.kind() == ClassKind.CLASS) {
                this.report.supertypeKind(typeText, "a class", "an interface", syntax.start(), syntax.end());
                return null;
            }
        }
        if (!superclassPosition) {
            final Map<ClassDesc, TypeSyntax> checked = Objects.requireNonNull(firstInterfaces, "firstInterfaces");
            final TypeSyntax first = checked.putIfAbsent(classType.desc(), syntax);
            if (first != null) {
                this.report.duplicateSuperinterface(typeText, syntax.start(), syntax.end(),
                        first.start(), first.end());
                return null;
            }
        }
        return classType;
    }
}
