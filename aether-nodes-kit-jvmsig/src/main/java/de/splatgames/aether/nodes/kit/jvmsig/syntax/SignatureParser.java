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

package de.splatgames.aether.nodes.kit.jvmsig.syntax;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.lex.Token;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.NestingScope;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.RecoveryScope;
import de.splatgames.aether.nodes.parse.Parsing;
import de.splatgames.aether.nodes.parse.grammar.ParserBase;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.kit.jvmsig.KitJvmsigCodes;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureFeature;
import de.splatgames.aether.nodes.kit.jvmsig.model.ClassHeaderModel;
import de.splatgames.aether.nodes.kit.jvmsig.model.PrimitiveType;
import de.splatgames.aether.nodes.kit.jvmsig.model.WildcardKind;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Parses Java declaration syntax into resilient JVM-signature syntax values.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=signatureParse :
 * final ParseResult<MethodSyntax> result = SignatureParser.parseMethod(
 *         SourceText.of("<signature>", "void foo(String s, int[] a)"));
 * final MethodSyntax method = result.value();
 * final String first = method.parameters().getFirst().name();
 * // first -> s
 * }
 * <!-- @formatter:on -->
 *
 * <p>The convenience methods return a value for malformed input unless parsing aborts because a configured resource
 * bound is exhausted. Missing required types become {@link TypeSyntax.Missing}; optional names become {@code null}.
 * Structural violations report {@code AN1060} through {@code AN1071} at the offending source range while preserving
 * the parsed shape. Name resolution, feature policy, erasure, and descriptor generation are deliberately separate.
 *
 * <h2>Event stream</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=signatureSyntaxDump :
 * final SourceText text = SourceText.of("<signature>", "List<String> value");
 * final ParseResult<FieldSyntax> result = Parsing.parse(
 *         SignatureLexer.tokenize(text),
 *         ParseOptions.tree().withMaxNesting(128),
 *         Diagnostics.create(),
 *         SignatureParser::new,
 *         SignatureParser::field);
 * final String events = result.events().dump();
 * // events starts with FIELD_SIG@0..18
 * }
 * <!-- @formatter:on -->
 *
 * <p>Every grammar node opens and completes a marker even in value mode. Callers selecting
 * {@link ParseOptions#tree()} therefore receive replayable events without changing the grammar.
 *
 * <h2>Lifecycle and limits</h2>
 * <p>An instance is single-use and confined to the thread driving its {@link Parser}; invoke one entry rule per
 * instance. Recursive type-argument groups use the parser nesting guard. Convenience methods cap live nesting at 128,
 * and all token loops are bounded by parser fuel, event, token, and repeated-error limits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SignatureLexer
 * @see ParseResult
 */
public final class SignatureParser extends ParserBase<SignatureKind> {

    /**
     * Shared convenience configuration with the signature nesting limit.
     */
    @NotNull
    private static final ParseOptions OPTIONS = ParseOptions.defaults().withMaxNesting(128);

    /**
     * Primitive wrapper spelling used by {@code AN1063} help.
     */
    @NotNull
    private static final String[] BOXED = {
        "Boolean", "Byte", "Character", "Short", "Integer", "Long", "Float", "Double"
    };

    /**
     * Kinds that can begin a regular type in list recovery.
     */
    @NotNull
    private final KindSet typeFirst = this.set(
            SignatureKind.IDENT, SignatureKind.AT, SignatureKind.VOID, SignatureKind.BOOLEAN,
            SignatureKind.BYTE, SignatureKind.CHAR, SignatureKind.SHORT, SignatureKind.INT,
            SignatureKind.LONG, SignatureKind.FLOAT, SignatureKind.DOUBLE, SignatureKind.RESERVED);

    /**
     * Kinds that can begin a parameter, including a recoverable wildcard.
     */
    @NotNull
    private final KindSet parameterFirst = this.set(
            SignatureKind.IDENT, SignatureKind.AT, SignatureKind.VOID, SignatureKind.BOOLEAN,
            SignatureKind.BYTE, SignatureKind.CHAR, SignatureKind.SHORT, SignatureKind.INT,
            SignatureKind.LONG, SignatureKind.FLOAT, SignatureKind.DOUBLE, SignatureKind.RESERVED,
            SignatureKind.FINAL, SignatureKind.QUESTION);

    /**
     * Kinds that can begin a generic type argument.
     */
    @NotNull
    private final KindSet typeArgumentFirst = this.set(
            SignatureKind.IDENT, SignatureKind.AT, SignatureKind.VOID, SignatureKind.BOOLEAN,
            SignatureKind.BYTE, SignatureKind.CHAR, SignatureKind.SHORT, SignatureKind.INT,
            SignatureKind.LONG, SignatureKind.FLOAT, SignatureKind.DOUBLE, SignatureKind.RESERVED,
            SignatureKind.QUESTION);

    /**
     * Kinds that can begin a formal type parameter.
     */
    @NotNull
    private final KindSet typeParameterFirst = this.set(
            SignatureKind.IDENT, SignatureKind.AT, SignatureKind.RESERVED);

    /**
     * Comma and closer tokens that stop a type-argument element's local recovery.
     */
    @NotNull
    private final KindSet typeArgumentBoundaries = this.set(SignatureKind.COMMA, SignatureKind.GT);

    /**
     * Feature occurrences accumulated by the active entry rule.
     */
    @NotNull
    private final List<FeatureUse> activeFeatures = new ArrayList<>();

    /**
     * Exclusive end of the last significant token consumed by this grammar.
     */
    private int lastConsumedEnd;

    /**
     * Significant parser position following the last token consumed through {@link #consumeCurrent()}.
     */
    private int lastTrackedPosition;

    /**
     * Changes whenever the nesting guard skips a type-argument group.
     */
    private int typeOverflowEpoch;

    /**
     * Source offset where this parser last reported an absent type-argument closer.
     */
    private int missingTypeArgumentCloserOffset = -1;

    /**
     * Most recent variable-arity parameter awaiting a parsed successor.
     */
    @Nullable
    private ParsedParameter pendingVariableArityParameter;

    /**
     * Creates a signature grammar over a parser using the kit vocabulary.
     *
     * @param parser the single-use parser to drive
     * @throws NullPointerException if {@code parser} is {@code null}
     * @throws IllegalArgumentException if the parser vocabulary belongs to another registry
     */
    public SignatureParser(@NotNull final Parser parser) {
        super(Objects.requireNonNull(parser, "parser"), SignatureKind.kinds());
        this.lastTrackedPosition = parser.position();
    }

    /**
     * Parses one method declaration signature.
     *
     * <p>The accepted shape follows the JLS method-header grammar with an optional method name and trailing semicolon.
     * A missing return type or delimiter reports a parser diagnostic while a non-null value is retained.
     *
     * @return an immutable method syntax value
     * @throws IllegalStateException if the wrapped parser was already finished
     */
    @NotNull
    public MethodSyntax method() {
        final Marker marker = this.open();
        final int start = this.currentStart();
        final List<String> modifiers = new ArrayList<>();
        this.prefix(modifiers, false);
        final List<TypeParamSyntax> typeParameters = this.at(SignatureKind.LT)
                ? this.typeParameters() : List.of();
        final ParsedType result = this.parseType(true);
        final Name name;
        if (this.isNameToken(this.current())) {
            name = this.takeName();
            this.feature(SignatureFeature.METHOD_NAME, name.start(), name.end());
        } else {
            name = Name.absent();
        }
        final List<ParamSyntax> parameters = this.parameters();
        final Dimensions trailing = this.dimensions();
        if (trailing.count() > 0) {
            this.feature(SignatureFeature.C_STYLE_ARRAYS, trailing.start(), trailing.end());
        }
        this.checkTotalDimensions(result, trailing, false);
        final List<TypeSyntax> exceptions = this.throwsClause();
        final int end = this.bodyEnd(start);
        this.consume(SignatureKind.SEMI);
        this.trailingInput();
        this.complete(marker, SignatureKind.METHOD_SIG);
        return new MethodSyntax(this.featureUses(), modifiers, typeParameters, result.syntax(), name.nullableText(),
                name.optionalStart(), name.optionalEnd(), parameters, trailing.count(), exceptions, start, end);
    }

    /**
     * Parses one constructor declaration signature.
     *
     * <p>The accepted shape follows the JLS constructor-header grammar with an optional name and trailing semicolon.
     *
     * @return an immutable constructor syntax value
     * @throws IllegalStateException if the wrapped parser was already finished
     */
    @NotNull
    public ConstructorSyntax constructor() {
        final Marker marker = this.open();
        final int start = this.currentStart();
        final List<String> modifiers = new ArrayList<>();
        this.prefix(modifiers, false);
        final List<TypeParamSyntax> typeParameters = this.at(SignatureKind.LT)
                ? this.typeParameters() : List.of();
        final Name name = this.isNameToken(this.current()) ? this.takeName() : Name.absent();
        final List<ParamSyntax> parameters = this.parameters();
        final List<TypeSyntax> exceptions = this.throwsClause();
        final int end = this.bodyEnd(start);
        this.consume(SignatureKind.SEMI);
        this.trailingInput();
        this.complete(marker, SignatureKind.CONSTRUCTOR_SIG);
        return new ConstructorSyntax(this.featureUses(), modifiers, typeParameters, name.nullableText(),
                name.optionalStart(), name.optionalEnd(), parameters, exceptions, start, end);
    }

    /**
     * Parses one field declaration signature.
     *
     * <p>The accepted shape follows the JLS field declarator head with an optional name, C-style dimensions, and
     * trailing semicolon. Initializers are trailing input and report {@code AN1071}.
     *
     * @return an immutable field syntax value
     * @throws IllegalStateException if the wrapped parser was already finished
     */
    @NotNull
    public FieldSyntax field() {
        final Marker marker = this.open();
        final int start = this.currentStart();
        final List<String> modifiers = new ArrayList<>();
        this.prefix(modifiers, false);
        final ParsedType type = this.parseType(false);
        final Name name = this.isNameToken(this.current()) ? this.takeName() : Name.absent();
        final Dimensions trailing = this.dimensions();
        if (trailing.count() > 0) {
            this.feature(SignatureFeature.C_STYLE_ARRAYS, trailing.start(), trailing.end());
        }
        this.checkTotalDimensions(type, trailing, false);
        final int end = this.bodyEnd(start);
        this.consume(SignatureKind.SEMI);
        this.trailingInput();
        this.complete(marker, SignatureKind.FIELD_SIG);
        return new FieldSyntax(this.featureUses(), modifiers, type.syntax(), name.nullableText(), name.optionalStart(),
                name.optionalEnd(), trailing.count(), start, end);
    }

    /**
     * Parses one complete type and optional trailing semicolon.
     *
     * <p>{@code void}, a top-level wildcard, and excess array rank produce structural diagnostics while retaining a
     * non-null type value. Significant suffix input reports {@code AN1071}.
     *
     * @return a primitive, named, or missing type value
     * @throws IllegalStateException if the wrapped parser was already finished
     */
    @NotNull
    public TypeSyntax typeOnly() {
        final Marker marker = this.open();
        final ParsedType type = this.parseType(false);
        this.consume(SignatureKind.SEMI);
        this.trailingInput();
        this.complete(marker, SignatureKind.TYPE);
        return type.syntax();
    }

    /**
     * Parses one class or interface declaration header.
     *
     * <p>The {@code class} or {@code interface} keyword and declaration name are optional. Interface {@code extends}
     * lists are retained as interfaces; class {@code extends} supplies the optional superclass. A class or implicit
     * declaration retains an {@code implements} list in source order. An interface followed by {@code implements}
     * leaves that keyword and the remaining text as trailing input and reports {@code AN1071}.
     *
     * @return an immutable class-header syntax value
     * @throws IllegalStateException if the wrapped parser was already finished
     */
    @NotNull
    public ClassHeaderSyntax classHeader() {
        final Marker marker = this.open();
        final int start = this.currentStart();
        final List<String> modifiers = new ArrayList<>();
        this.prefix(modifiers, true);
        final ClassHeaderModel.Kind declarationKind;
        if (this.consume(SignatureKind.CLASS)) {
            declarationKind = ClassHeaderModel.Kind.CLASS;
        } else if (this.consume(SignatureKind.INTERFACE)) {
            declarationKind = ClassHeaderModel.Kind.INTERFACE;
        } else {
            declarationKind = null;
        }
        final Name name = this.isNameToken(this.current()) ? this.takeName() : Name.absent();
        final List<TypeParamSyntax> typeParameters = this.at(SignatureKind.LT)
                ? this.typeParameters() : List.of();
        TypeSyntax superclass = null;
        final List<TypeSyntax> interfaces = new ArrayList<>();
        if (this.consume(SignatureKind.EXTENDS)) {
            final TypeSyntax first = this.parseType(false).syntax();
            if (declarationKind == ClassHeaderModel.Kind.INTERFACE) {
                interfaces.add(first);
                while (this.consume(SignatureKind.COMMA)) {
                    interfaces.add(this.parseType(false).syntax());
                }
            } else {
                superclass = first;
            }
        }
        if (declarationKind != ClassHeaderModel.Kind.INTERFACE && this.consume(SignatureKind.IMPLEMENTS)) {
            interfaces.add(this.parseType(false).syntax());
            while (this.consume(SignatureKind.COMMA)) {
                interfaces.add(this.parseType(false).syntax());
            }
        }
        final int end = this.bodyEnd(start);
        this.consume(SignatureKind.SEMI);
        this.trailingInput();
        this.complete(marker, SignatureKind.CLASS_HEADER);
        return new ClassHeaderSyntax(this.featureUses(), modifiers, declarationKind, name.nullableText(),
                name.optionalStart(), name.optionalEnd(), typeParameters, superclass, interfaces, start, end);
    }

    /**
     * Parses a method from standalone immutable text with the signature defaults.
     *
     * @param text the complete signature text
     * @return a parse result whose value is non-null unless a resource-bound abort occurs
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new")
    public static ParseResult<MethodSyntax> parseMethod(@NotNull final SourceText text) {
        Objects.requireNonNull(text, "text");
        return Parsing.parse(SignatureLexer.tokenize(text), OPTIONS, Diagnostics.create(),
                SignatureParser::new, SignatureParser::method);
    }

    /**
     * Parses a constructor from standalone immutable text with the signature defaults.
     *
     * @param text the complete signature text
     * @return a parse result whose value is non-null unless a resource-bound abort occurs
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new")
    public static ParseResult<ConstructorSyntax> parseConstructor(@NotNull final SourceText text) {
        Objects.requireNonNull(text, "text");
        return Parsing.parse(SignatureLexer.tokenize(text), OPTIONS, Diagnostics.create(),
                SignatureParser::new, SignatureParser::constructor);
    }

    /**
     * Parses a field from standalone immutable text with the signature defaults.
     *
     * @param text the complete signature text
     * @return a parse result whose value is non-null unless a resource-bound abort occurs
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new")
    public static ParseResult<FieldSyntax> parseField(@NotNull final SourceText text) {
        Objects.requireNonNull(text, "text");
        return Parsing.parse(SignatureLexer.tokenize(text), OPTIONS, Diagnostics.create(),
                SignatureParser::new, SignatureParser::field);
    }

    /**
     * Parses a type from standalone immutable text with the signature defaults.
     *
     * @param text the complete signature text
     * @return a parse result whose value is non-null unless a resource-bound abort occurs
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new")
    public static ParseResult<TypeSyntax> parseType(@NotNull final SourceText text) {
        Objects.requireNonNull(text, "text");
        return Parsing.parse(SignatureLexer.tokenize(text), OPTIONS, Diagnostics.create(),
                SignatureParser::new, SignatureParser::typeOnly);
    }

    /**
     * Parses a class header from standalone immutable text with the signature defaults.
     *
     * @param text the complete signature text
     * @return a parse result whose value is non-null unless a resource-bound abort occurs
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new")
    public static ParseResult<ClassHeaderSyntax> parseClassHeader(@NotNull final SourceText text) {
        Objects.requireNonNull(text, "text");
        return Parsing.parse(SignatureLexer.tokenize(text), OPTIONS, Diagnostics.create(),
                SignatureParser::new, SignatureParser::classHeader);
    }

    /**
     * Returns the shared convenience configuration.
     *
     * @return value-mode production defaults with maximum nesting {@code 128}
     */
    @NotNull
    @Contract(pure = true)
    public static ParseOptions options() {
        return OPTIONS;
    }

    /**
     * Parses declaration annotations and modifiers preceding a top-level declaration.
     *
     * @param modifiers destination for exact modifier spellings
     * @param classContext whether an identifier spelled {@code sealed} is a modifier
     */
    private void prefix(@NotNull final List<String> modifiers, final boolean classContext) {
        final Marker marker = this.open();
        while (this.at(SignatureKind.AT)
                || this.at(SignatureKind.MODIFIER)
                || this.at(SignatureKind.FINAL)
                || (classContext && this.at(SignatureKind.IDENT)
                && this.parser().currentTextEquals("sealed"))) {
            if (this.at(SignatureKind.AT)) {
                this.annotation();
            } else {
                final int start = this.currentStart();
                final int end = this.currentEnd();
                final String spelling = this.parser().currentText();
                this.consumeCurrent();
                modifiers.add(spelling);
                this.feature(SignatureFeature.MODIFIERS, start, end);
            }
        }
        this.complete(marker, SignatureKind.MODIFIERS);
    }

    /**
     * Parses one annotation name and skips an optional balanced argument group.
     */
    private void annotation() {
        final Marker marker = this.open();
        final int start = this.currentStart();
        this.require(SignatureKind.AT);
        this.takeName();
        while (this.consume(SignatureKind.DOT)) {
            this.takeName();
        }
        if (this.at(SignatureKind.L_PAREN)) {
            try (NestingScope scope = this.nest()) {
                if (!scope.overflowed()) {
                    this.require(SignatureKind.L_PAREN);
                    int depth = 1;
                    while (depth > 0 && !this.atEof()) {
                        if (this.at(SignatureKind.L_PAREN)) {
                            depth++;
                        } else if (this.at(SignatureKind.R_PAREN)) {
                            depth--;
                        }
                        this.consumeCurrent();
                    }
                    if (depth > 0) {
                        this.require(SignatureKind.R_PAREN);
                    }
                }
            }
        }
        final int end = this.bodyEnd(start);
        this.feature(SignatureFeature.ANNOTATIONS, start, end);
        this.complete(marker, SignatureKind.ANNOTATION);
    }

    /**
     * Parses a guarded comma-separated formal type-parameter list.
     *
     * @return an unmodifiable list in source order, empty after nesting overflow
     */
    @NotNull
    private @Unmodifiable List<TypeParamSyntax> typeParameters() {
        final Marker marker = this.open();
        final List<TypeParamSyntax> parameters;
        try (NestingScope scope = this.nest()) {
            if (scope.overflowed()) {
                parameters = List.of();
            } else {
                this.require(SignatureKind.LT);
                parameters = this.separated(SignatureKind.COMMA, SignatureKind.GT,
                        this.typeParameterFirst, this::typeParameter);
                this.require(SignatureKind.GT);
            }
        }
        this.complete(marker, SignatureKind.TYPE_PARAMS);
        return parameters;
    }

    /**
     * Parses one JLS formal type parameter and its intersection bounds.
     *
     * @return the retained name, range, and ordered bounds
     */
    @NotNull
    private TypeParamSyntax typeParameter() {
        final Marker marker = this.open();
        while (this.at(SignatureKind.AT)) {
            this.annotation();
        }
        final Name name = this.takeName();
        final List<TypeSyntax> bounds = new ArrayList<>();
        if (this.consume(SignatureKind.EXTENDS)) {
            bounds.add(this.parseType(false).syntax());
            while (this.consume(SignatureKind.AMP)) {
                bounds.add(this.parseType(false).syntax());
            }
        }
        final int end = this.bodyEnd(name.end());
        this.complete(marker, SignatureKind.TYPE_PARAM);
        return new TypeParamSyntax(name.text(), name.start(), end, bounds);
    }

    /**
     * Parses a guarded comma-separated formal parameter list and checks variable arity placement.
     *
     * @return an unmodifiable parameter list in source order
     */
    @NotNull
    private @Unmodifiable List<ParamSyntax> parameters() {
        final Marker marker = this.open();
        final List<ParsedParameter> parsed;
        try (NestingScope scope = this.nest()) {
            if (scope.overflowed()) {
                parsed = List.of();
            } else {
                this.pendingVariableArityParameter = null;
                this.require(SignatureKind.L_PAREN);
                parsed = this.separated(SignatureKind.COMMA, SignatureKind.R_PAREN,
                        this.parameterFirst, this::parameterWithVariableArityValidation);
                this.require(SignatureKind.R_PAREN);
            }
        }
        final List<ParamSyntax> result = new ArrayList<>(parsed.size());
        for (final ParsedParameter parameter : parsed) {
            result.add(parameter.syntax());
        }
        this.complete(marker, SignatureKind.PARAMS);
        return List.copyOf(result);
    }

    /**
     * Parses one parameter after reporting a preceding variable-arity parameter when this is its successor.
     *
     * <p>The report is submitted while the parser is at this parameter rather than after the enclosing list closes.
     * This gives each structural diagnostic a distinct parser position and preserves source-order submission.
     *
     * @return syntax plus the ellipsis range used by a following parameter
     */
    @NotNull
    private ParsedParameter parameterWithVariableArityValidation() {
        if (this.pendingVariableArityParameter != null) {
            this.report(KitJvmsigCodes.VARARGS_NOT_LAST,
                    KitJvmsigCodes.VARARGS_NOT_LAST.template().bind(),
                    this.pendingVariableArityParameter.ellipsisStart(),
                    this.pendingVariableArityParameter.ellipsisEnd());
        }
        final ParsedParameter parsed = this.parameter();
        this.pendingVariableArityParameter = parsed.syntax().varargs() ? parsed : null;
        return parsed;
    }

    /**
     * Parses one formal, variable-arity, or receiver parameter.
     *
     * @return syntax plus the ellipsis range used by the list-level placement check
     */
    @NotNull
    private ParsedParameter parameter() {
        final Marker marker = this.open();
        final int start = this.currentStart();
        while (this.at(SignatureKind.AT) || this.at(SignatureKind.FINAL)) {
            if (this.at(SignatureKind.AT)) {
                this.annotation();
            } else {
                final int modifierStart = this.currentStart();
                final int modifierEnd = this.currentEnd();
                this.consumeCurrent();
                this.feature(SignatureFeature.MODIFIERS, modifierStart, modifierEnd);
            }
        }
        final ParsedType type = this.parseType(false, true);
        final int ellipsisStart;
        final int ellipsisEnd;
        final boolean varargs;
        if (this.at(SignatureKind.ELLIPSIS)) {
            ellipsisStart = this.currentStart();
            ellipsisEnd = this.currentEnd();
            this.consumeCurrent();
            varargs = true;
        } else {
            ellipsisStart = -1;
            ellipsisEnd = -1;
            varargs = false;
        }
        final Dimensions beforeName = varargs ? this.dimensions() : Dimensions.none(this.currentStart());
        if (varargs && beforeName.count() > 0) {
            this.report(KitJvmsigCodes.VARARGS_WITH_BRACKETS,
                    KitJvmsigCodes.VARARGS_WITH_BRACKETS.template().bind(),
                    beforeName.start(), beforeName.end());
        }
        Name name = Name.absent();
        boolean receiver = false;
        if (this.at(SignatureKind.THIS)) {
            final int receiverStart = this.currentStart();
            final int receiverEnd = this.currentEnd();
            this.consumeCurrent();
            receiver = true;
            this.feature(SignatureFeature.RECEIVER_PARAMETER, receiverStart, receiverEnd);
        } else if (this.at(SignatureKind.DOT)
                && this.parser().nthAt(1, this.kind(SignatureKind.THIS))
                && type.syntax() instanceof final TypeSyntax.Named namedType) {
            final SegmentSyntax qualifier = namedType.segments().getLast();
            name = new Name(qualifier.name(), qualifier.start(), qualifier.start() + qualifier.name().length(), true);
            this.require(SignatureKind.DOT);
            final int receiverEnd = this.currentEnd();
            this.require(SignatureKind.THIS);
            receiver = true;
            this.feature(SignatureFeature.RECEIVER_PARAMETER, name.start(), receiverEnd);
        } else if (this.isNameToken(this.current())) {
            final boolean qualifiedReceiver = this.parser().nthAt(1, this.kind(SignatureKind.DOT))
                    && this.parser().nthAt(2, this.kind(SignatureKind.THIS));
            name = this.takeName();
            if (qualifiedReceiver) {
                this.require(SignatureKind.DOT);
                final int receiverEnd = this.currentEnd();
                this.require(SignatureKind.THIS);
                receiver = true;
                this.feature(SignatureFeature.RECEIVER_PARAMETER, name.start(), receiverEnd);
            } else {
                this.feature(SignatureFeature.PARAMETER_NAMES, name.start(), name.end());
            }
        }
        final Dimensions afterName = this.dimensions();
        final int trailingTotal = (int) Math.min(Integer.MAX_VALUE,
                (long) beforeName.total() + afterName.total());
        final int trailingCount = Math.min(255, trailingTotal);
        final int trailingStart = beforeName.count() > 0 ? beforeName.start() : afterName.start();
        final int trailingEnd = afterName.count() > 0 ? afterName.end() : beforeName.end();
        if (afterName.count() > 0) {
            this.feature(SignatureFeature.C_STYLE_ARRAYS, afterName.start(), afterName.end());
        }
        if (varargs && afterName.count() > 0) {
            this.report(KitJvmsigCodes.VARARGS_WITH_BRACKETS,
                    KitJvmsigCodes.VARARGS_WITH_BRACKETS.template().bind(),
                    afterName.start(), afterName.end());
        }
        final Dimensions combinedTrailing = new Dimensions(
                trailingCount, trailingTotal, trailingStart, trailingEnd,
                beforeName.overflowed() || afterName.overflowed());
        this.checkTotalDimensions(type, combinedTrailing, varargs);
        final int end = this.bodyEnd(start);
        final ParamSyntax syntax = new ParamSyntax(type.syntax(), varargs, name.nullableText(), name.optionalStart(),
                name.optionalEnd(), trailingCount, receiver, start, end);
        this.complete(marker, SignatureKind.PARAM);
        return new ParsedParameter(syntax, ellipsisStart, ellipsisEnd);
    }

    /**
     * Parses a type, preserving whether its direct dimension run overflowed.
     *
     * @param allowVoid whether {@code void} is legal at this exact position
     * @return syntax, local dimension-overflow state, and the base-token range
     */
    @NotNull
    private ParsedType parseType(final boolean allowVoid) {
        return this.parseType(allowVoid, false);
    }

    /**
     * Parses a type with parameter-suffix disambiguation when requested.
     *
     * @param allowVoid whether {@code void} is legal at this exact position
     * @param parameterContext whether annotations before {@code ...} and {@code .this} end the type
     * @return syntax, local dimension-overflow state, and the base-token range
     */
    @NotNull
    private ParsedType parseType(final boolean allowVoid, final boolean parameterContext) {
        final Marker marker = this.open();
        final int annotatedStart = this.currentStart();
        while (this.at(SignatureKind.AT)) {
            this.annotation();
        }
        return this.parseTypeBody(marker, annotatedStart, allowVoid, parameterContext);
    }

    /**
     * Parses a type after leading annotations have already been consumed.
     *
     * @param marker the marker opened before the leading annotations
     * @param annotatedStart the start before those annotations
     * @param allowVoid whether {@code void} is legal at this exact position
     * @param parameterContext whether parameter-only suffixes end the type
     * @return syntax, local dimension-overflow state, and the base-token range
     */
    @NotNull
    private ParsedType parseTypeBody(@NotNull final Marker marker, final int annotatedStart,
                                     final boolean allowVoid, final boolean parameterContext) {
        final int overflowEpoch = this.typeOverflowEpoch;
        final int baseStart = this.currentStart();
        if (this.at(SignatureKind.QUESTION)) {
            final int questionStart = this.currentStart();
            final int questionEnd = this.currentEnd();
            this.report(KitJvmsigCodes.WILDCARD_NOT_TYPE_ARGUMENT,
                    KitJvmsigCodes.WILDCARD_NOT_TYPE_ARGUMENT.template().bind(Arg.code("wildcard", "?")),
                    questionStart, questionEnd);
            this.consumeCurrent();
            if (this.consume(SignatureKind.EXTENDS) || this.consume(SignatureKind.SUPER)) {
                this.parseType(false);
            }
            final TypeSyntax missing = new TypeSyntax.Missing(questionStart, questionStart, 0);
            this.complete(marker, SignatureKind.TYPE);
            return new ParsedType(missing, false, questionStart, questionEnd);
        }
        final PrimitiveType primitive = this.currentPrimitive();
        final TypeSyntax base;
        final int baseEnd;
        if (primitive != null) {
            baseEnd = this.currentEnd();
            this.consumeCurrent();
            base = new TypeSyntax.Primitive(primitive, annotatedStart, baseEnd, 0);
        } else if (this.isNameToken(this.current())) {
            final TypeSyntax.Named named = this.classType(annotatedStart, parameterContext);
            base = named;
            baseEnd = named.end();
        } else {
            final Token missing = this.take(SignatureKind.IDENT);
            final int insertion = missing.start();
            base = new TypeSyntax.Missing(insertion, insertion, 0);
            baseEnd = insertion;
        }
        final Dimensions dimensions = this.dimensions(parameterContext);
        if (primitive == PrimitiveType.VOID && (!allowVoid || dimensions.count() > 0)) {
            this.report(KitJvmsigCodes.VOID_NOT_RETURN_TYPE,
                    KitJvmsigCodes.VOID_NOT_RETURN_TYPE.template().bind(Arg.keyword("keyword", "void")),
                    baseStart, baseEnd);
        }
        TypeSyntax result;
        if (base instanceof final TypeSyntax.Primitive primitiveType) {
            final int end = dimensions.count() == 0 ? primitiveType.end() : dimensions.end();
            result = new TypeSyntax.Primitive(
                    primitiveType.type(), primitiveType.start(), end, dimensions.count());
        } else if (base instanceof final TypeSyntax.Named namedType) {
            final int end = dimensions.count() == 0 ? namedType.end() : dimensions.end();
            result = new TypeSyntax.Named(namedType.segments(), namedType.start(), end, dimensions.count());
        } else {
            result = base;
        }
        if (overflowEpoch != this.typeOverflowEpoch) {
            result = new TypeSyntax.Missing(annotatedStart, annotatedStart, 0);
        }
        this.complete(marker, SignatureKind.TYPE);
        return new ParsedType(result, dimensions.overflowed(), baseStart, baseEnd);
    }

    /**
     * Parses a qualified class or interface type beginning at a name token.
     *
     * @param start the type start including leading annotations
     * @param parameterContext whether a final {@code .this} belongs to a receiver declarator
     * @return a non-empty named type
     */
    @NotNull
    private TypeSyntax.Named classType(final int start, final boolean parameterContext) {
        final Marker marker = this.open();
        final List<SegmentSyntax> segments = new ArrayList<>();
        segments.add(this.segment());
        while (this.at(SignatureKind.DOT)
                && !(parameterContext && this.parser().nthAt(1, this.kind(SignatureKind.THIS)))) {
            this.consumeCurrent();
            while (this.at(SignatureKind.AT)) {
                this.annotation();
            }
            segments.add(this.segment());
        }
        final int end = this.bodyEnd(start);
        this.complete(marker, SignatureKind.CLASS_TYPE);
        return new TypeSyntax.Named(segments, start, end, 0);
    }

    /**
     * Parses one named-type segment and its optional generic arguments.
     *
     * @return the exact segment spelling, range, and argument state
     */
    @NotNull
    private SegmentSyntax segment() {
        final Marker marker = this.open();
        final Name name = this.takeName();
        final List<TypeArgSyntax> arguments;
        final boolean diamond;
        if (this.at(SignatureKind.LT)) {
            final ParsedTypeArguments parsed = this.typeArguments();
            final List<TypeArgSyntax> parsedArguments = parsed.arguments();
            diamond = parsed.diamond();
            arguments = diamond || (parsedArguments != null && !parsedArguments.isEmpty()) ? parsedArguments : null;
            if (diamond) {
                this.report(KitJvmsigCodes.DIAMOND_NOT_ALLOWED,
                        KitJvmsigCodes.DIAMOND_NOT_ALLOWED.template().bind(Arg.code("diamond", "<>")),
                        name.end(), this.lastConsumedEnd);
            }
        } else {
            arguments = null;
            diamond = false;
        }
        final int end = this.bodyEnd(name.end());
        this.complete(marker, SignatureKind.SEGMENT);
        return new SegmentSyntax(name.text(), name.start(), end, arguments, diamond);
    }

    /**
     * Parses a guarded comma-separated type-argument list.
     *
     * @return the retained argument list, overflow state, and whether the source contained a diamond pair
     */
    @NotNull
    private ParsedTypeArguments typeArguments() {
        final Marker marker = this.open();
        final List<TypeArgSyntax> arguments;
        final boolean diamond;
        try (NestingScope scope = this.nest()) {
            if (scope.overflowed()) {
                this.typeOverflowEpoch++;
                arguments = null;
                diamond = false;
            } else {
                this.require(SignatureKind.LT);
                diamond = this.current() == SignatureKind.GT;
                arguments = this.typeArgumentList();
                this.requireTypeArgumentCloser();
            }
        }
        this.complete(marker, SignatureKind.TYPE_ARGS);
        return new ParsedTypeArguments(arguments, diamond);
    }

    /**
     * Parses one comma-separated type-argument list without emitting a missing-comma diagnostic at a stopped closer.
     *
     * <p>When an unclosed nested group reaches EOF or another closing bracket, every enclosing group observes the same
     * parser position. The standard separated-list helper would report a missing comma at each level. This local loop
     * leaves the single missing-closer report to {@link #requireTypeArgumentCloser()} instead.
     *
     * @return an unmodifiable list of retained arguments in source order
     */
    @NotNull
    private @Unmodifiable List<TypeArgSyntax> typeArgumentList() {
        final List<TypeArgSyntax> arguments = new ArrayList<>();
        while (!this.atEof() && !this.at(SignatureKind.GT)) {
            final int position = this.parser().position();
            if (this.at(SignatureKind.R_PAREN) || this.at(SignatureKind.R_BRACKET)) {
                break;
            }
            if (this.atAny(this.typeArgumentFirst)) {
                try (final RecoveryScope _ = this.recoverAt(this.typeArgumentBoundaries)) {
                    arguments.add(this.typeArgument());
                }
            } else if (!this.parser().recover("unexpected token in list")) {
                break;
            } else {
                continue;
            }
            if (this.atEof() || this.at(SignatureKind.GT)) {
                break;
            }
            if (!this.eat(SignatureKind.COMMA)) {
                if (this.atAny(this.typeArgumentFirst)) {
                    this.expect(SignatureKind.COMMA);
                } else {
                    break;
                }
            }
            this.parser().requireAdvanced(position);
        }
        return List.copyOf(arguments);
    }

    /**
     * Consumes a type-argument closer or reports its absence once at each parser position.
     *
     * <p>Nested malformed groups can all return to the same non-advancing token. Reporting that same missing closer
     * repeatedly would exhaust the parser's repeated-error bound and abort an otherwise recoverable parse.
     */
    private void requireTypeArgumentCloser() {
        if (this.current() == SignatureKind.GT) {
            this.consumeCurrent();
            return;
        }
        final int offset = this.currentStart();
        if (offset != this.missingTypeArgumentCloserOffset) {
            this.missingTypeArgumentCloserOffset = offset;
            this.expect(SignatureKind.GT);
        }
    }

    /**
     * Parses one exact or wildcard type argument and reports primitive exact arguments.
     *
     * @return the retained type argument
     */
    @NotNull
    private TypeArgSyntax typeArgument() {
        final Marker marker = this.open();
        final Marker valueMarker = this.open();
        final int annotatedStart = this.currentStart();
        while (this.at(SignatureKind.AT)) {
            this.annotation();
        }
        final TypeArgSyntax result;
        if (this.at(SignatureKind.QUESTION)) {
            this.consumeCurrent();
            final WildcardKind wildcardKind;
            final TypeSyntax bound;
            if (this.consume(SignatureKind.EXTENDS)) {
                wildcardKind = WildcardKind.EXTENDS;
                final ParsedType parsedBound = this.parseType(false);
                bound = parsedBound.syntax();
                this.checkPrimitiveTypeArgument(parsedBound);
            } else if (this.consume(SignatureKind.SUPER)) {
                wildcardKind = WildcardKind.SUPER;
                final ParsedType parsedBound = this.parseType(false);
                bound = parsedBound.syntax();
                this.checkPrimitiveTypeArgument(parsedBound);
            } else {
                wildcardKind = WildcardKind.UNBOUNDED;
                bound = null;
            }
            final int end = this.bodyEnd(annotatedStart);
            result = new TypeArgSyntax.Wildcard(wildcardKind, bound, annotatedStart, end);
            this.complete(valueMarker, SignatureKind.WILDCARD);
        } else {
            final ParsedType parsed = this.parseTypeBody(valueMarker, annotatedStart, false, false);
            this.checkPrimitiveTypeArgument(parsed);
            result = new TypeArgSyntax.Type(parsed.syntax());
        }
        this.complete(marker, SignatureKind.TYPE_ARG);
        return result;
    }

    /**
     * Parses zero or more annotated array bracket pairs and enforces the JVM rank limit.
     *
     * @return the clamped count, complete source count, range, and overflow state
     */
    @NotNull
    private Dimensions dimensions() {
        return this.dimensions(false);
    }

    /**
     * Parses annotated array brackets while preserving variable-arity annotations in parameter context.
     *
     * @param parameterContext whether annotations immediately before {@code ...} end the dimension run
     * @return the clamped count, complete source count, range, and overflow state
     */
    @NotNull
    private Dimensions dimensions(final boolean parameterContext) {
        final Marker marker = this.open();
        int count = 0;
        int total = 0;
        int start = this.currentStart();
        int end = start;
        int firstOverflowStart = -1;
        int firstOverflowEnd = -1;
        while (this.at(SignatureKind.AT) || this.at(SignatureKind.L_BRACKET)) {
            while (this.at(SignatureKind.AT)) {
                this.annotation();
            }
            if (!this.at(SignatureKind.L_BRACKET)) {
                if (!parameterContext || !this.at(SignatureKind.ELLIPSIS)) {
                    this.require(SignatureKind.L_BRACKET);
                }
                break;
            }
            final int bracketStart = this.currentStart();
            if (count == 0) {
                start = bracketStart;
            }
            this.consumeCurrent();
            this.require(SignatureKind.R_BRACKET);
            end = this.lastConsumedEnd;
            total++;
            if (count < 255) {
                count++;
            } else if (firstOverflowStart == -1) {
                firstOverflowStart = bracketStart;
                firstOverflowEnd = end;
            }
        }
        if (firstOverflowStart != -1) {
            this.report(KitJvmsigCodes.TOO_MANY_DIMENSIONS,
                    KitJvmsigCodes.TOO_MANY_DIMENSIONS.template().bind(Arg.number("count", total)),
                    firstOverflowStart, firstOverflowEnd);
        }
        this.complete(marker, SignatureKind.DIMS);
        return new Dimensions(count, total, start, end, firstOverflowStart != -1);
    }

    /**
     * Parses an optional throws clause with a comma-separated exception list.
     *
     * @return an unmodifiable list, empty when no clause is present
     */
    @NotNull
    private @Unmodifiable List<TypeSyntax> throwsClause() {
        if (!this.at(SignatureKind.THROWS)) {
            return List.of();
        }
        final Marker marker = this.open();
        final int start = this.currentStart();
        this.consumeCurrent();
        final List<TypeSyntax> exceptions = new ArrayList<>();
        if (this.atEof() || this.at(SignatureKind.SEMI)) {
            this.error("expected an exception type");
        } else {
            exceptions.add(this.parseType(false).syntax());
            while (this.consume(SignatureKind.COMMA)) {
                if (this.atEof() || this.at(SignatureKind.SEMI)) {
                    this.error("expected an exception type");
                    break;
                }
                exceptions.add(this.parseType(false).syntax());
            }
        }
        final int end = this.bodyEnd(start);
        this.feature(SignatureFeature.THROWS, start, end);
        this.complete(marker, SignatureKind.THROWS_CLAUSE);
        return List.copyOf(exceptions);
    }

    /**
     * Reports and consumes significant suffix input after an entry rule.
     */
    private void trailingInput() {
        if (this.atEof()) {
            return;
        }
        final int start = this.currentStart();
        int end = this.currentEnd();
        while (!this.atEof()) {
            end = this.currentEnd();
            this.consumeCurrent();
        }
        this.report(KitJvmsigCodes.TRAILING_INPUT,
                KitJvmsigCodes.TRAILING_INPUT.template().bind(), start, end);
    }

    /**
     * Reports a primitive generic argument and adds its wrapper-type help when applicable.
     *
     * @param parsed the candidate exact argument or wildcard bound and its base-token range
     */
    @SuppressWarnings("EnumOrdinal")
    private void checkPrimitiveTypeArgument(@NotNull final ParsedType parsed) {
        if (!(parsed.syntax() instanceof final TypeSyntax.Primitive primitive)
                || primitive.type() == PrimitiveType.VOID
                || primitive.dimensions() > 0) {
            return;
        }
        final Message message = KitJvmsigCodes.PRIMITIVE_TYPE_ARGUMENT.template().bind(
                Arg.type("type", primitive.type().keyword()));
        final String boxed = BOXED[primitive.type().ordinal()];
        this.report(KitJvmsigCodes.PRIMITIVE_TYPE_ARGUMENT, message,
                parsed.baseStart(), parsed.baseEnd(), "use " + boxed);
    }

    /**
     * Reports a combined direct, trailing, and variable-arity array rank above 255 exactly once.
     *
     * @param type the parsed base type and its local overflow state
     * @param trailing trailing declarator dimensions
     * @param varargs whether variable arity adds one array rank
     */
    private void checkTotalDimensions(@NotNull final ParsedType type, @NotNull final Dimensions trailing,
                                      final boolean varargs) {
        if (type.dimensionsOverflowed() || trailing.overflowed()) {
            return;
        }
        final long total = (long) type.syntax().dimensions() + trailing.total() + (varargs ? 1 : 0);
        if (total > 255) {
            final int start = trailing.count() > 0 ? trailing.start() : type.syntax().start();
            final int end = trailing.count() > 0 ? trailing.end() : type.syntax().end();
            this.report(KitJvmsigCodes.TOO_MANY_DIMENSIONS,
                    KitJvmsigCodes.TOO_MANY_DIMENSIONS.template().bind(Arg.number("count", total)),
                    start, end);
        }
    }

    /**
     * Converts the current primitive keyword kind to its model enum.
     *
     * @return the primitive value, including {@code VOID}, or {@code null}
     * @throws de.splatgames.aether.nodes.parse.GrammarException with {@code AN0291} when the lookup exhausts fuel
     * @throws IllegalStateException if the wrapped parser was already finished
     */
    @Nullable
    private PrimitiveType currentPrimitive() {
        return switch (this.current()) {
            case VOID -> PrimitiveType.VOID;
            case BOOLEAN -> PrimitiveType.BOOLEAN;
            case BYTE -> PrimitiveType.BYTE;
            case CHAR -> PrimitiveType.CHAR;
            case SHORT -> PrimitiveType.SHORT;
            case INT -> PrimitiveType.INT;
            case LONG -> PrimitiveType.LONG;
            case FLOAT -> PrimitiveType.FLOAT;
            case DOUBLE -> PrimitiveType.DOUBLE;
            default -> null;
        };
    }

    /**
     * Consumes one required name, reporting {@code AN1066} for a word excluded from names.
     *
     * @return the exact spelling and source range, or an empty missing-name value
     */
    @NotNull
    private Name takeName() {
        final SignatureKind current = this.current();
        if (!this.isNameToken(current)) {
            final Token missing = this.take(SignatureKind.IDENT);
            return new Name("", missing.start(), missing.end(), false);
        }
        final int start = this.currentStart();
        final int end = this.currentEnd();
        final String text = this.parser().currentText();
        if (current != SignatureKind.IDENT) {
            this.report(KitJvmsigCodes.RESERVED_KEYWORD_NAME,
                    KitJvmsigCodes.RESERVED_KEYWORD_NAME.template().bind(Arg.keyword("word", text)),
                    start, end);
        }
        this.consumeCurrent();
        return new Name(text, start, end, true);
    }

    /**
     * Tests whether a token can be retained as a name, with a structural diagnostic for non-identifier words.
     *
     * @param current the current enum constant, or {@code null} for a foreign kind
     * @return {@code true} for identifiers and every non-identifier word retained during recovery
     */
    @Contract(pure = true)
    private boolean isNameToken(@Nullable final SignatureKind current) {
        return switch (current) {
            case IDENT, MODIFIER, RESERVED, VOID, BOOLEAN, BYTE, CHAR, SHORT, INT, LONG, FLOAT, DOUBLE,
                    EXTENDS, SUPER, THROWS, FINAL, CLASS, INTERFACE, IMPLEMENTS, THIS -> true;
            case null -> false;
            case AT, LT, GT, L_BRACKET, R_BRACKET, L_PAREN, R_PAREN, COMMA, DOT, ELLIPSIS,
                    QUESTION, AMP, SEMI, STRING, CHAR_LITERAL, NUMBER, PUNCT, WHITESPACE, ERROR_TOKEN, EOF,
                    METHOD_SIG, CONSTRUCTOR_SIG, FIELD_SIG, CLASS_HEADER, TYPE_PARAMS, TYPE_PARAM, PARAMS, PARAM,
                    TYPE, CLASS_TYPE, SEGMENT, TYPE_ARGS, TYPE_ARG, WILDCARD, DIMS, THROWS_CLAUSE, ANNOTATION,
                    MODIFIERS, ERROR -> false;
        };
    }

    /**
     * Consumes the current token when it has the requested declaration kind.
     *
     * @param expected the optional token kind
     * @return whether a matching token was consumed
     */
    private boolean consume(@NotNull final SignatureKind expected) {
        if (this.current() != expected || expected == SignatureKind.EOF) {
            return false;
        }
        this.consumeCurrent();
        return true;
    }

    /**
     * Consumes a required token or reports the parser's expected-token diagnostic without consuming.
     *
     * @param expected the required token kind
     * @return whether a matching token was consumed
     */
    private boolean require(@NotNull final SignatureKind expected) {
        if (this.current() == expected && expected != SignatureKind.EOF) {
            this.consumeCurrent();
            return true;
        }
        return this.expect(expected);
    }

    /**
     * Consumes the current significant token while retaining its exclusive end.
     */
    private void consumeCurrent() {
        this.lastConsumedEnd = this.currentEnd();
        this.bump();
        this.lastTrackedPosition = this.parser().position();
    }

    /**
     * Returns the current significant token start through the protected parser gap.
     *
     * @return the current UTF-16 start offset
     */
    private int currentStart() {
        return this.parser().currentStart();
    }

    /**
     * Returns the current significant token end through the protected parser gap.
     *
     * @return the current UTF-16 end offset
     */
    private int currentEnd() {
        return this.parser().currentEnd();
    }

    /**
     * Returns a body's furthest consumed boundary, including untracked core recovery.
     *
     * <p>When a core list helper consumes a recovery token without passing through {@link #consumeCurrent()}, its
     * advanced cursor is the exclusive body boundary. An unchanged cursor leaves the next unconsumed token outside
     * the range.
     *
     * @param start the entry or node start
     * @return an exclusive end no smaller than {@code start}
     */
    private int bodyEnd(final int start) {
        final int end = Math.max(start, this.lastConsumedEnd);
        return this.parser().position() == this.lastTrackedPosition ? end : Math.max(end, this.currentStart());
    }

    /**
     * Records one feature occurrence for the active top-level value.
     *
     * @param feature the feature kind
     * @param start the inclusive source offset
     * @param end the exclusive source offset
     */
    private void feature(@NotNull final SignatureFeature feature, final int start, final int end) {
        this.activeFeatures.add(new FeatureUse(feature, start, end));
    }

    /**
     * Returns the feature occurrences recorded by the entry rule that ran on this parser.
     *
     * <p>The list is empty before an entry rule runs. Occurrences are sorted by start and then end offset and the
     * returned snapshot is unmodifiable.
     *
     * @return an unmodifiable source-ordered copy
     */
    @NotNull
    public @Unmodifiable List<FeatureUse> featureUses() {
        this.activeFeatures.sort(Comparator.comparingInt(FeatureUse::start).thenComparingInt(FeatureUse::end));
        return List.copyOf(this.activeFeatures);
    }

    /**
     * Reports one structural diagnostic on an explicit source range.
     *
     * @param code the stable kit diagnostic code
     * @param message the completely bound message
     * @param start the inclusive source offset
     * @param end the exclusive source offset
     */
    private void report(@NotNull final KitJvmsigCodes code, @NotNull final Message message,
                        final int start, final int end) {
        final Span span = Span.of(this.parser().currentSpan().unit(), start, end);
        this.parser().report(Diagnostic.builder(code, message).label(Label.primary(span)).build());
    }

    /**
     * Reports one structural diagnostic with a locationless help note.
     *
     * @param code the stable kit diagnostic code
     * @param message the completely bound message
     * @param start the inclusive source offset
     * @param end the exclusive source offset
     * @param help the complete help text
     * @throws NullPointerException if {@code help} is {@code null}
     */
    private void report(@NotNull final KitJvmsigCodes code, @NotNull final Message message,
                        final int start, final int end, @NotNull final String help) {
        final Span span = Span.of(this.parser().currentSpan().unit(), start, end);
        final Diagnostic diagnostic = Diagnostic.builder(code, message)
                .label(Label.primary(span))
                .help(Objects.requireNonNull(help, "help"))
                .build();
        this.parser().report(diagnostic);
    }

    /**
     * Retains a parsed name and whether it was present in the input.
     *
     * @param text the exact spelling or empty string
     * @param start the inclusive or insertion offset
     * @param end the exclusive or insertion offset
     * @param present whether a token supplied the name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Name(@NotNull String text, int start, int end, boolean present) {

        /**
         * Creates the sentinel for an omitted optional name.
         *
         * @return an absent name with no source offsets
         */
        @NotNull
        @Contract(value = "-> new", pure = true)
        private static Name absent() {
            return new Name("", -1, -1, false);
        }

        /**
         * Returns the optional external spelling.
         *
         * @return the text when present, otherwise {@code null}
         */
        @Nullable
        @Contract(pure = true)
        private String nullableText() {
            return this.present ? this.text : null;
        }

        /**
         * Returns the public optional-name start sentinel.
         *
         * @return the source start or {@code -1}
         */
        @Contract(pure = true)
        private int optionalStart() {
            return this.present ? this.start : -1;
        }

        /**
         * Returns the public optional-name end sentinel.
         *
         * @return the source end or {@code -1}
         */
        @Contract(pure = true)
        private int optionalEnd() {
            return this.present ? this.end : -1;
        }
    }

    /**
     * Retains an array-dimension run's representable count, actual count, and source range.
     *
     * @param count the clamped count retained in public syntax
     * @param total the complete count consumed from source
     * @param start the first bracket offset or insertion offset
     * @param end the last bracket end or insertion offset
     * @param overflowed whether more than 255 pairs were consumed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Dimensions(int count, int total, int start, int end, boolean overflowed) {

        /**
         * Creates an empty dimension run at an insertion point.
         *
         * @param offset the insertion offset
         * @return a zero-count non-overflowed run
         */
        @NotNull
        @Contract(value = "_ -> new", pure = true)
        private static Dimensions none(final int offset) {
            return new Dimensions(0, 0, offset, offset, false);
        }
    }

    /**
     * Retains a generic argument list and whether its opening token was directly followed by its closer.
     *
     * @param arguments the unmodifiable argument list, or {@code null} after nesting overflow
     * @param diamond whether the source contained an empty {@code <>} pair
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ParsedTypeArguments(@Nullable @Unmodifiable List<TypeArgSyntax> arguments, boolean diamond) {
    }

    /**
     * Retains type syntax, local overflow state, and the base token's diagnostic range.
     *
     * @param syntax the public type value
     * @param dimensionsOverflowed whether its direct bracket run exceeded 255
     * @param baseStart the base token's inclusive offset
     * @param baseEnd the base token's exclusive offset
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ParsedType(@NotNull TypeSyntax syntax, boolean dimensionsOverflowed,
                              int baseStart, int baseEnd) {
    }

    /**
     * Retains parameter syntax with the ellipsis range needed after list parsing.
     *
     * @param syntax the public parameter value
     * @param ellipsisStart the ellipsis start or {@code -1}
     * @param ellipsisEnd the ellipsis end or {@code -1}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ParsedParameter(@NotNull ParamSyntax syntax, int ellipsisStart, int ellipsisEnd) {
    }
}
