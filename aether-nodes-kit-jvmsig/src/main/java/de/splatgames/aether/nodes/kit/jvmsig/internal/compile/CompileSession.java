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
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.jvmsig.ConstructorShape;
import de.splatgames.aether.nodes.kit.jvmsig.FeaturePolicy;
import de.splatgames.aether.nodes.kit.jvmsig.InvalidSignatureException;
import de.splatgames.aether.nodes.kit.jvmsig.KitJvmsigCodes;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureContext;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureInput;
import de.splatgames.aether.nodes.kit.jvmsig.internal.JvmNames;
import de.splatgames.aether.nodes.kit.jvmsig.model.ArrayType;
import de.splatgames.aether.nodes.kit.jvmsig.model.ClassHeaderModel;
import de.splatgames.aether.nodes.kit.jvmsig.model.ClassType;
import de.splatgames.aether.nodes.kit.jvmsig.model.JvmType;
import de.splatgames.aether.nodes.kit.jvmsig.model.MethodModel;
import de.splatgames.aether.nodes.kit.jvmsig.model.PrimitiveType;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeParameter;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassInfo;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.LookupStatus;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.NestKind;
import de.splatgames.aether.nodes.kit.jvmsig.syntax.ClassHeaderSyntax;
import de.splatgames.aether.nodes.kit.jvmsig.syntax.ConstructorSyntax;
import de.splatgames.aether.nodes.kit.jvmsig.syntax.FeatureUse;
import de.splatgames.aether.nodes.kit.jvmsig.syntax.FieldSyntax;
import de.splatgames.aether.nodes.kit.jvmsig.syntax.MethodSyntax;
import de.splatgames.aether.nodes.kit.jvmsig.syntax.ParamSyntax;
import de.splatgames.aether.nodes.kit.jvmsig.syntax.SignatureLexer;
import de.splatgames.aether.nodes.kit.jvmsig.syntax.SignatureParser;
import de.splatgames.aether.nodes.kit.jvmsig.syntax.TypeSyntax;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.Parsing;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.constant.ClassDesc;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

/**
 * Owns all mutable parsing, diagnostic, memoization, and resolution state for one compile call.
 *
 * <p>A session is single-use and thread-confined. Shared compiler settings remain immutable, allowing a compiler to
 * create independent sessions concurrently.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class CompileSession {

    /**
     * Stack reservation for parsing source that approaches the configured nesting limit.
     */
    private static final long DEEP_PARSE_STACK_SIZE = 16L * 1024L * 1024L;

    /**
     * Raw angle-bracket depth at which parsing moves to the reserved-stack worker.
     */
    private static final int DEEP_PARSE_NESTING = 64;

    /**
     * Immutable compiler settings.
     */
    @NotNull
    private final CompilerSettings settings;

    /**
     * Public input description.
     */
    @NotNull
    private final SignatureInput input;

    /**
     * Declaring and enclosing context.
     */
    @NotNull
    private final SignatureContext context;

    /**
     * Cancellation token.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Source map used by token and diagnostic spans.
     */
    @NotNull
    private final SourceMap sourceMap;

    /**
     * Unit containing the selected signature range.
     */
    @NotNull
    private final SourceUnit unit;

    /**
     * Whether the map belongs to an existing unit input.
     */
    private final boolean unitInput;

    /**
     * Open per-call diagnostic collector.
     */
    @NotNull
    private final Diagnostics diagnostics;

    /**
     * Diagnostic helper bound to the signature unit.
     */
    @NotNull
    private final Report report;

    /**
     * Class-oracle answers memoized for this call.
     */
    @NotNull
    private final OracleMemo memo;

    /**
     * Creates one session and, for text input, its private source map.
     *
     * @param settings immutable compiler settings
     * @param input signature input
     * @param context signature context
     * @param cancellation cancellation token
     * @throws NullPointerException if an argument is {@code null}
     */
    public CompileSession(@NotNull final CompilerSettings settings,
            @NotNull final SignatureInput input,
            @NotNull final SignatureContext context,
            @NotNull final Cancellation cancellation) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.input = Objects.requireNonNull(input, "input");
        this.context = Objects.requireNonNull(context, "context");
        this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
        final SourceUnit existingUnit = input.unit();
        if (existingUnit == null) {
            this.sourceMap = SourceMap.create();
            this.unit = this.sourceMap.addRoot(SourceText.of("<signature>",
                    Objects.requireNonNull(input.text(), "text input")));
            this.unitInput = false;
        } else {
            this.sourceMap = Objects.requireNonNull(input.sourceMap(), "unit input source map");
            this.unit = existingUnit;
            this.unitInput = true;
        }
        final DiagnosticPolicy policy = DiagnosticPolicy.builder()
                .warningsAsErrors(settings.warningsAsErrors())
                .build();
        this.diagnostics = Diagnostics.create(policy);
        this.report = new Report(this.diagnostics, this.unit);
        this.memo = new OracleMemo(settings.oracle(), settings.javaLangTable(), cancellation);
    }

    /**
     * Parses and compiles a method signature.
     *
     * @return internal method outcome
     */
    @NotNull
    public CompileOutcome<MethodModel> method() {
        if (this.rejectLength()) {
            return this.finish(null, null);
        }
        final Parsed<MethodSyntax> parsed = this.parse(SignatureParser::method);
        final MethodSyntax syntax = parsed.result().value();
        this.checkFeatures(parsed.features());
        if (syntax == null || parsed.parseErrors() > 0) {
            return this.finish(null, syntax == null ? null : syntax.name());
        }
        return this.compileMethod(syntax);
    }

    /**
     * Parses and compiles a constructor signature.
     *
     * @return internal constructor outcome
     * @throws IllegalArgumentException if no declaring class is configured or an inner outer class cannot be determined
     */
    @NotNull
    public CompileOutcome<MethodModel> constructor() {
        if (this.context.declaringClass() == null) {
            throw new IllegalArgumentException("constructor compilation requires a declaring class");
        }
        if (this.rejectLength()) {
            return this.finish(null, null);
        }
        final Parsed<ConstructorSyntax> parsed = this.parse(SignatureParser::constructor);
        final ConstructorSyntax syntax = parsed.result().value();
        this.checkFeatures(parsed.features());
        if (syntax == null || parsed.parseErrors() > 0) {
            return this.finish(null, syntax == null ? null : syntax.name());
        }
        return this.compileConstructor(syntax);
    }

    /**
     * Parses and compiles a standalone type.
     *
     * @return internal type outcome
     */
    @NotNull
    public CompileOutcome<JvmType> type() {
        if (this.rejectLength()) {
            return this.finish(null, null);
        }
        final Parsed<TypeSyntax> parsed = this.parse(SignatureParser::typeOnly);
        final TypeSyntax syntax = parsed.result().value();
        this.checkFeatures(parsed.features());
        if (syntax == null || parsed.parseErrors() > 0) {
            return this.finish(null, null);
        }
        final List<List<TypeParameter>> levels = this.resolveContextLevels(0);
        final EnclosingChain chain = new EnclosingChain(this.context, levels, this.memo, false);
        final TypeResolver resolver = new TypeParameterBinder(
                this.settings, this.memo, this.report, chain, this.cancellation).resolver(List.of());
        final JvmType type = resolver.resolve(syntax, 0);
        return this.finish(type, null);
    }

    /**
     * Parses and compiles a field signature.
     *
     * @return internal field-type outcome
     */
    @NotNull
    public CompileOutcome<JvmType> field() {
        if (this.rejectLength()) {
            return this.finish(null, null);
        }
        final Parsed<FieldSyntax> parsed = this.parse(SignatureParser::field);
        final FieldSyntax syntax = parsed.result().value();
        this.checkFeatures(parsed.features());
        if (syntax == null || parsed.parseErrors() > 0) {
            return this.finish(null, syntax == null ? null : syntax.name());
        }
        final List<List<TypeParameter>> levels = this.resolveContextLevels(0);
        final boolean syntaxStatic = syntax.modifiers().contains("static");
        final EnclosingChain chain = new EnclosingChain(this.context, levels, this.memo, syntaxStatic);
        final TypeResolver resolver = new TypeParameterBinder(
                this.settings, this.memo, this.report, chain, this.cancellation).resolver(List.of());
        final JvmType type = resolver.resolve(syntax.type(), syntax.trailingDimensions());
        return this.finish(type, syntax.name());
    }

    /**
     * Parses and compiles a class or interface header.
     *
     * @return internal class-header outcome
     * @throws IllegalArgumentException if a textual context level at index one or later cannot be resolved
     */
    @NotNull
    public CompileOutcome<ClassHeaderModel> classHeader() {
        if (this.rejectLength()) {
            return this.finish(null, null);
        }
        final Parsed<ClassHeaderSyntax> parsed = this.parse(SignatureParser::classHeader);
        final ClassHeaderSyntax syntax = parsed.result().value();
        this.checkFeatures(parsed.features());
        if (syntax == null || parsed.parseErrors() > 0) {
            return this.finish(null, syntax == null ? null : syntax.name());
        }
        final List<List<TypeParameter>> levels = this.resolveContextLevels(1);
        final ClassHeaderModel model = new ClassHeaderCompiler(
                        this.settings,
                        this.memo,
                        this.report,
                        this.context,
                        this.cancellation,
                        syntax,
                        levels).compile();
        return this.finish(model, syntax.name());
    }

    /**
     * Resolves caller-parsed method syntax without repeating parse diagnostics.
     *
     * @param syntax caller-owned syntax
     * @return internal method outcome
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if the syntax range lies outside the input selection
     */
    @NotNull
    public CompileOutcome<MethodModel> resolve(@NotNull final MethodSyntax syntax) {
        Objects.requireNonNull(syntax, "syntax");
        final int minimum = this.unitInput ? this.input.start() : 0;
        final int maximum = this.unitInput ? this.input.end() : this.input.length();
        if (syntax.start() < minimum || syntax.end() > maximum) {
            throw new IllegalArgumentException("syntax range [" + syntax.start() + ", " + syntax.end()
                    + ") lies outside input range [" + minimum + ", " + maximum + ")");
        }
        if (this.rejectLength()) {
            return this.finish(null, syntax.name());
        }
        this.checkFeatures(syntax.features());
        return this.compileMethod(syntax);
    }

    /**
     * Resolves and emits one method model.
     *
     * @param syntax parsed method syntax
     * @return finalized outcome
     */
    @NotNull
    private CompileOutcome<MethodModel> compileMethod(@NotNull final MethodSyntax syntax) {
        final List<List<TypeParameter>> levels = this.resolveContextLevels(0);
        final boolean syntaxStatic = syntax.modifiers().contains("static");
        final EnclosingChain chain = new EnclosingChain(this.context, levels, this.memo, syntaxStatic);
        final TypeParameterBinder binder = new TypeParameterBinder(
                this.settings, this.memo, this.report, chain, this.cancellation);
        final List<TypeParameter> typeParameters = binder.bind(syntax.typeParameters());
        final TypeResolver resolver = binder.resolver(typeParameters);
        final JvmType returnType = resolver.resolve(syntax.returnType(), syntax.trailingDimensions());
        final MethodModel model = this.buildMethod(
                syntax.name(), typeParameters, returnType, syntax.parameters(), syntax.exceptions(),
                false, null, null, syntaxStatic, resolver);
        return this.finish(model, syntax.name());
    }

    /**
     * Resolves constructor shape, types, and model emission.
     *
     * @param syntax parsed constructor syntax
     * @return finalized outcome
     */
    @NotNull
    private CompileOutcome<MethodModel> compileConstructor(@NotNull final ConstructorSyntax syntax) {
        final List<List<TypeParameter>> levels = this.resolveContextLevels(0);
        final EnclosingChain chain = new EnclosingChain(this.context, levels, this.memo, false);
        final TypeParameterBinder binder = new TypeParameterBinder(
                this.settings, this.memo, this.report, chain, this.cancellation);
        final List<TypeParameter> typeParameters = binder.bind(syntax.typeParameters());
        final TypeResolver resolver = binder.resolver(typeParameters);
        final ClassDesc declaring = Objects.requireNonNull(this.context.declaringClass(), "declaring class");
        final String internalName = JvmNames.internalName(declaring);
        final ClassInfo info = this.memo.lookup(internalName);
        final ConstructorShape shape = this.constructorShape(info, internalName, syntax.start(), syntax.end());
        final ClassDesc outer = shape == ConstructorShape.INNER ? this.outerClass(info, internalName) : null;
        this.checkConstructorName(syntax, internalName);
        final MethodModel model = this.buildMethod(
                syntax.name(), typeParameters, PrimitiveType.VOID, syntax.parameters(), syntax.exceptions(),
                true, shape, outer, false, resolver);
        return this.finish(model, syntax.name());
    }

    /**
     * Resolves source parameters and exceptions and invokes the validated model builder.
     *
     * @param name optional declaration name
     * @param typeParameters resolved formal type parameters
     * @param returnType resolved return type or {@code null}
     * @param parameters source parameters
     * @param exceptions source exception types
     * @param constructor whether a constructor is being emitted
     * @param shape constructor shape or {@code null}
     * @param outer constructor outer class or {@code null}
     * @param syntaxStatic whether a method writes {@code static}
     * @param resolver type resolver
     * @return model, or {@code null} after diagnostics
     * @throws NullPointerException if {@code constructor} is {@code true} and {@code shape} is {@code null}
     * @throws IllegalStateException if the resolved values violate the JVM model contract
     */
    @Nullable
    private MethodModel buildMethod(@Nullable final String name,
            @NotNull final List<TypeParameter> typeParameters,
            @Nullable final JvmType returnType,
            @NotNull final List<ParamSyntax> parameters,
            @NotNull final List<TypeSyntax> exceptions,
            final boolean constructor,
            @Nullable final ConstructorShape shape,
            @Nullable final ClassDesc outer,
            final boolean syntaxStatic,
            @NotNull final TypeResolver resolver) {
        this.checkReceiverParameters(parameters, syntaxStatic);
        final List<JvmType> parameterTypes = new ArrayList<>();
        final List<String> parameterNames = new ArrayList<>();
        final List<ParamSyntax> sourceParameters = new ArrayList<>();
        for (final ParamSyntax parameter : parameters) {
            this.cancellation.checkCancelled();
            if (parameter.receiver()) {
                continue;
            }
            final int extraDimensions = parameter.trailingDimensions() + (parameter.varargs() ? 1 : 0);
            final JvmType type = resolver.resolve(parameter.type(), extraDimensions);
            if (type instanceof final PrimitiveType primitive && primitive == PrimitiveType.VOID) {
                this.report.emit(KitJvmsigCodes.VOID_NOT_RETURN_TYPE,
                        parameter.type().start(), parameter.type().end(), Arg.keyword("keyword", "void"));
            } else if (type != null) {
                parameterTypes.add(type);
                parameterNames.add(parameter.name());
                sourceParameters.add(parameter);
            }
        }
        final boolean varargs = !sourceParameters.isEmpty() && sourceParameters.getLast().varargs();
        final List<JvmType> exceptionTypes = new ArrayList<>();
        for (final TypeSyntax exceptionSyntax : exceptions) {
            final JvmType exceptionType = resolver.resolve(exceptionSyntax, 0);
            if (exceptionType == null) {
                continue;
            }
            if (exceptionType instanceof PrimitiveType || exceptionType instanceof ArrayType
                    || (exceptionType instanceof ClassType && exceptionType.isGeneric())) {
                this.report.emit(KitJvmsigCodes.NOT_THROWABLE, exceptionSyntax.start(), exceptionSyntax.end(),
                        Arg.type("type", this.report.typeText(exceptionSyntax.start(), exceptionSyntax.end())));
            } else {
                exceptionTypes.add(exceptionType);
            }
        }
        this.checkSlots(parameterTypes, sourceParameters, constructor, shape, syntaxStatic);
        if (returnType == null || this.report.hasErrors()) {
            return null;
        }
        try {
            final MethodModel.Builder builder = MethodModel.builder(returnType).name(name).varargs(varargs);
            for (final TypeParameter typeParameter : typeParameters) {
                builder.typeParameter(typeParameter);
            }
            for (int index = 0; index < parameterTypes.size(); index++) {
                builder.parameter(parameterTypes.get(index), parameterNames.get(index));
            }
            for (final JvmType exceptionType : exceptionTypes) {
                builder.exception(exceptionType);
            }
            if (constructor) {
                builder.constructor(Objects.requireNonNull(shape, "constructor shape"), outer);
            }
            return builder.build();
        } catch (final IllegalArgumentException exception) {
            throw new IllegalStateException("internal error while building a resolved JVM method model", exception);
        }
    }

    /**
     * Validates receiver placement before receiver parameters are omitted from JVM descriptor construction.
     *
     * @param parameters parsed declaration parameters
     * @param syntaxStatic whether the declaration writes {@code static}
     */
    private void checkReceiverParameters(@NotNull final List<ParamSyntax> parameters,
            final boolean syntaxStatic) {
        for (int index = 0; index < parameters.size(); index++) {
            final ParamSyntax parameter = parameters.get(index);
            if (!parameter.receiver()) {
                continue;
            }
            if (index != 0 || syntaxStatic || this.context.staticMember() || parameter.varargs()
                    || parameter.trailingDimensions() > 0 || parameter.type().dimensions() > 0) {
                this.report.emit(KitJvmsigCodes.INVALID_RECEIVER_PARAMETER, parameter.start(), parameter.end());
            }
        }
    }

    /**
     * Enforces the 255-slot invocation limit before model construction.
     *
     * @param parameterTypes resolved source parameter types
     * @param sourceParameters matching source parameter syntax
     * @param constructor whether the declaration is a constructor
     * @param shape constructor shape or {@code null}
     * @param syntaxStatic whether a method writes {@code static}
     */
    private void checkSlots(@NotNull final List<JvmType> parameterTypes,
            @NotNull final List<ParamSyntax> sourceParameters,
            final boolean constructor,
            @Nullable final ConstructorShape shape,
            final boolean syntaxStatic) {
        long slots = constructor || !(syntaxStatic || this.context.staticMember()) ? 1L : 0L;
        if (shape == ConstructorShape.INNER) {
            slots++;
        } else if (shape == ConstructorShape.ENUM) {
            slots += 2L;
        }
        ParamSyntax firstOverflow = null;
        for (int index = 0; index < parameterTypes.size(); index++) {
            slots += parameterSlots(parameterTypes.get(index));
            if (slots > 255L && firstOverflow == null) {
                firstOverflow = sourceParameters.get(index);
            }
        }
        if (firstOverflow != null) {
            this.report.tooManyParameterSlots(slots, firstOverflow.start(), firstOverflow.end());
        }
    }

    /**
     * Returns the JVM slot width of a resolved source parameter.
     *
     * @param type resolved parameter type
     * @return one, or two for long and double
     */
    private static int parameterSlots(@NotNull final JvmType type) {
        return type instanceof final PrimitiveType primitive ? primitive.slots() : 1;
    }

    /**
     * Selects constructor shape from explicit context and class metadata.
     *
     * @param info declaring-class metadata
     * @param internalName declaring internal name
     * @param start signature start
     * @param end signature end
     * @return selected shape
     */
    @NotNull
    private ConstructorShape constructorShape(@NotNull final ClassInfo info,
            @NotNull final String internalName,
            final int start,
            final int end) {
        if (this.context.constructorShape() != null) {
            return this.context.constructorShape();
        }
        if (info.status() == LookupStatus.PRESENT) {
            if (info.isEnum()) {
                return ConstructorShape.ENUM;
            }
            if (info.nestKind() == NestKind.INNER_MEMBER) {
                return ConstructorShape.INNER;
            }
            if (info.nestKind() == NestKind.LOCAL_OR_ANONYMOUS) {
                this.report.emit(KitJvmsigCodes.LOCAL_CLASS_CONSTRUCTOR, start, end,
                        Arg.type("class", dottedBinaryName(internalName)));
                return ConstructorShape.PLAIN;
            }
            if (info.nestKind() == NestKind.TOP_LEVEL || info.nestKind() == NestKind.STATIC_MEMBER) {
                return ConstructorShape.PLAIN;
            }
        }
        this.report.unknownConstructorShape(dottedBinaryName(internalName), start, end);
        return ConstructorShape.PLAIN;
    }

    /**
     * Determines the enclosing-instance descriptor of an inner constructor.
     *
     * @param info declaring-class metadata
     * @param internalName declaring internal name
     * @return outer class descriptor
     * @throws IllegalArgumentException if no outer name can be determined
     */
    @NotNull
    private ClassDesc outerClass(@NotNull final ClassInfo info, @NotNull final String internalName) {
        if (this.context.outerClass() != null) {
            return this.context.outerClass();
        }
        if (info.outerInternalName() != null) {
            return ClassDesc.ofDescriptor("L" + info.outerInternalName() + ";");
        }
        final int packageSeparator = internalName.lastIndexOf('/');
        final int memberSeparator = internalName.lastIndexOf('$');
        if (memberSeparator > packageSeparator) {
            return ClassDesc.ofDescriptor("L" + internalName.substring(0, memberSeparator) + ";");
        }
        throw new IllegalArgumentException("inner constructor requires an outer class for " + internalName);
    }

    /**
     * Warns when a written constructor name differs from its declaring binary simple name.
     *
     * @param syntax constructor syntax
     * @param internalName declaring internal name
     */
    private void checkConstructorName(@NotNull final ConstructorSyntax syntax,
            @NotNull final String internalName) {
        if (syntax.name() == null) {
            return;
        }
        final int slash = internalName.lastIndexOf('/');
        final int dollar = internalName.lastIndexOf('$');
        final String expected = internalName.substring(Math.max(slash, dollar) + 1);
        if (!syntax.name().equals(expected)) {
            this.report.emit(KitJvmsigCodes.CONSTRUCTOR_NAME_MISMATCH,
                    syntax.nameStart(), syntax.nameEnd(),
                    Arg.type("name", syntax.name()), Arg.type("class", expected));
        }
    }

    /**
     * Resolves textual context levels from outermost to innermost while optionally reserving leading levels.
     *
     * @param firstLevel first context level whose configured parameters are read
     * @return immutable resolved levels aligned with context accessors
     * @throws IllegalArgumentException if any read context-level diagnostic is emitted
     */
    @NotNull
    private List<List<TypeParameter>> resolveContextLevels(final int firstLevel) {
        final List<List<TypeParameter>> resolved = new ArrayList<>();
        for (int level = 0; level < this.context.resolvedClassTypeParameters().size(); level++) {
            resolved.add(level < firstLevel
                    ? List.of() : List.copyOf(this.context.resolvedClassTypeParameters().get(level)));
        }
        for (int level = this.context.classTypeParameterTexts().size() - 1; level >= firstLevel; level--) {
            final String text = this.context.classTypeParameterTexts().get(level);
            if (text.isEmpty()) {
                continue;
            }
            final SourceMap map = SourceMap.create();
            final SourceUnit contextUnit = map.addRoot(SourceText.of("<class type parameters>", text));
            final Diagnostics contextDiagnostics = Diagnostics.create();
            final TokenBuffer tokens = SignatureLexer.tokenize(contextUnit,
                    LexOptions.defaults().withCancellation(this.cancellation));
            final ParseResult<ClassHeaderSyntax> parsed = Parsing.parse(
                    tokens,
                    ParseOptions.defaults().withMaxNesting(this.settings.maxTypeNesting())
                            .withCancellation(this.cancellation),
                    contextDiagnostics,
                    SignatureParser::new,
                    SignatureParser::classHeader);
            if (!parsed.hasErrors() && parsed.value() != null) {
                final Report contextReport = new Report(contextDiagnostics, contextUnit);
                final EnclosingChain partialChain = new EnclosingChain(this.context, resolved, this.memo, false)
                        .fromLevel(level);
                final TypeParameterBinder binder = new TypeParameterBinder(
                        this.settings, this.memo, contextReport, partialChain, this.cancellation);
                resolved.set(level, binder.bind(parsed.value().typeParameters()));
            }
            final DiagnosticList list = contextDiagnostics.finish().sortedByLocation();
            if (!list.isEmpty()) {
                final InvalidSignatureException rendered = new InvalidSignatureException(list, map);
                throw new IllegalArgumentException(rendered.getMessage(), rendered);
            }
        }
        final List<List<TypeParameter>> copied = new ArrayList<>();
        for (final List<TypeParameter> level : resolved) {
            copied.add(List.copyOf(level));
        }
        return List.copyOf(copied);
    }

    /**
     * Parses one entry rule while retaining the grammar's type-only feature list.
     *
     * @param <T> syntax value type
     * @param entry grammar entry function
     * @return parse result, feature uses, and pre-feature error count
     */
    @NotNull
    private <T> Parsed<T> parse(@NotNull final Function<SignatureParser, T> entry) {
        final LexOptions lexOptions = LexOptions.defaults()
                .withRange(this.input.start(), this.input.end())
                .withCancellation(this.cancellation);
        final TokenBuffer tokens = SignatureLexer.tokenize(this.unit, lexOptions);
        final ParseOptions options = ParseOptions.defaults().withMaxNesting(this.settings.maxTypeNesting())
                .withCancellation(this.cancellation);
        return this.requiresReservedParserStack()
                ? this.parseOnReservedStack(tokens, options, entry)
                : this.parseTokens(tokens, options, entry);
    }

    /**
     * Parses retained tokens on a platform thread with enough stack for the parser's guarded recursive grammar.
     *
     * @param <T> syntax value type
     * @param tokens tokenized signature input
     * @param options configured parser options
     * @param entry grammar entry function
     * @return parsed value, feature uses, and pre-feature error count
     * @throws IllegalStateException if the waiting compilation thread is interrupted or parsing terminates unexpectedly
     */
    @NotNull
    private <T> Parsed<T> parseOnReservedStack(@NotNull final TokenBuffer tokens,
            @NotNull final ParseOptions options,
            @NotNull final Function<SignatureParser, T> entry) {
        final AtomicReference<Parsed<T>> parsed = new AtomicReference<>();
        final AtomicReference<RuntimeException> failure = new AtomicReference<>();
        final Thread thread = Thread.ofPlatform().stackSize(DEEP_PARSE_STACK_SIZE).unstarted(() -> {
            try {
                parsed.set(this.parseTokens(tokens, options, entry));
            } catch (final RuntimeException exception) {
                failure.set(exception);
            }
        });
        thread.start();
        try {
            thread.join();
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while parsing a deeply nested signature", exception);
        }
        final RuntimeException exception = failure.get();
        if (exception != null) {
            throw exception;
        }
        return Objects.requireNonNull(parsed.get(), "deep parser result");
    }

    /**
     * Parses tokenized input on the current thread and captures the grammar's feature uses.
     *
     * @param <T> syntax value type
     * @param tokens tokenized signature input
     * @param options configured parser options
     * @param entry grammar entry function
     * @return parsed value, feature uses, and pre-feature error count
     */
    @NotNull
    private <T> Parsed<T> parseTokens(@NotNull final TokenBuffer tokens,
            @NotNull final ParseOptions options,
            @NotNull final Function<SignatureParser, T> entry) {
        final SignatureParser[] holder = new SignatureParser[1];
        final ParseResult<T> result = Parsing.parse(
                tokens,
                options,
                this.diagnostics,
                parser -> {
                    final SignatureParser grammar = new SignatureParser(parser);
                    holder[0] = grammar;
                    return grammar;
                },
                entry);
        final int parseErrors = this.diagnostics.errorCount();
        final SignatureParser grammar = Objects.requireNonNull(holder[0], "signature parser");
        return new Parsed<>(result, grammar.featureUses(), parseErrors);
    }

    /**
     * Detects an angle-bracket nesting shape that needs a larger parser stack reservation.
     *
     * <p>The scan intentionally over-approximates grammar nesting. Quoted annotation arguments can select the worker,
     * but cannot change the parsed result; underestimating a generic chain would risk exhausting the caller's stack.
     *
     * @return {@code true} when the selected source range reaches the reserved-stack threshold
     */
    private boolean requiresReservedParserStack() {
        final String text = this.unit.text().slice(this.input.start(), this.input.end());
        int depth = 0;
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            if (character == '<') {
                depth++;
                if (depth >= DEEP_PARSE_NESTING) {
                    return true;
                }
            } else if (character == '>' && depth > 0) {
                depth--;
            }
        }
        return false;
    }

    /**
     * Reports every feature occurrence rejected by compiler settings.
     *
     * @param features source-ordered feature uses
     */
    private void checkFeatures(@NotNull final List<FeatureUse> features) {
        for (final FeatureUse use : features) {
            if (this.settings.feature(use.feature()) == FeaturePolicy.REJECT) {
                this.report.emit(KitJvmsigCodes.FEATURE_NOT_ALLOWED, use.start(), use.end(),
                        Arg.text("feature", use.feature().displayName()));
            }
        }
    }

    /**
     * Rejects oversized input before lexing or oracle lookup.
     *
     * @return {@code true} when {@code AN1072} was emitted
     */
    private boolean rejectLength() {
        this.cancellation.checkCancelled();
        if (this.input.length() <= this.settings.maxInputLength()) {
            return false;
        }
        this.report.emit(KitJvmsigCodes.SIGNATURE_TOO_LONG, this.input.start(), this.input.end(),
                Arg.number("limit", this.settings.maxInputLength()));
        return true;
    }

    /**
     * Finalizes diagnostics and suppresses the model when any error or bug is present.
     *
     * @param <T> internal model type
     * @param model candidate resolved model
     * @param name optional source name
     * @return immutable internal outcome
     * @throws IllegalStateException if no model and no error diagnostic were produced
     */
    @NotNull
    private <T> CompileOutcome<T> finish(@Nullable final T model, @Nullable final String name) {
        final DiagnosticList list = this.diagnostics.finish().sortedByLocation();
        final T value = list.hasErrors() ? null : model;
        if (value == null && !list.hasErrors()) {
            throw new IllegalStateException("internal error: signature compilation produced no model and no error");
        }
        final SourceMap resultMap = this.unitInput || !list.isEmpty() ? this.sourceMap : null;
        return new CompileOutcome<>(value, name, list, resultMap);
    }

    /**
     * Converts an internal binary name to source-like dotted text.
     *
     * @param internalName internal name
     * @return dotted text
     */
    @NotNull
    private static String dottedBinaryName(@NotNull final String internalName) {
        return internalName.replace('/', '.').replace('$', '.');
    }

    /**
     * Carries one parse result and the grammar state needed by feature policy.
     *
     * @param <T> syntax value type
     * @param result parse result
     * @param features source-ordered feature occurrences
     * @param parseErrors collector error count before feature checks
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Parsed<T>(@NotNull ParseResult<T> result,
            @NotNull List<FeatureUse> features,
            int parseErrors) {

        /**
         * Copies the feature list and validates references.
         *
         * @throws NullPointerException if a reference component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Parsed {
            Objects.requireNonNull(result, "result");
            features = List.copyOf(Objects.requireNonNull(features, "features"));
        }
    }
}
