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

package de.splatgames.aether.nodes.examples.conf.script;

import de.splatgames.aether.nodes.Language;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.json.JsonBoolean;
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.NumberShape;
import de.splatgames.aether.nodes.lex.RuleLexer;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.parse.NestingScope;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.grammar.OperatorTable;
import de.splatgames.aether.nodes.parse.grammar.ParserBase;
import de.splatgames.aether.nodes.parse.grammar.Pratt;
import de.splatgames.aether.nodes.parse.grammar.PrattValues;
import de.splatgames.aether.nodes.process.isolation.IsolationCodes;
import de.splatgames.aether.nodes.runtime.EvaluationResult;
import de.splatgames.aether.nodes.runtime.Evaluator;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.GuestCallSite;
import de.splatgames.aether.nodes.runtime.RuntimeCodes;
import de.splatgames.aether.nodes.runtime.capability.CapabilityDeniedException;
import de.splatgames.aether.nodes.runtime.capability.CapabilitySet;
import de.splatgames.aether.nodes.runtime.capability.GuestOutput;
import de.splatgames.aether.nodes.runtime.capability.GuestRandom;
import de.splatgames.aether.nodes.runtime.code.Codes;
import de.splatgames.aether.nodes.runtime.code.ObjectCode;
import de.splatgames.aether.nodes.runtime.determinism.GuestMath;
import de.splatgames.aether.nodes.runtime.determinism.GuestText;
import de.splatgames.aether.nodes.runtime.determinism.OverflowPolicy;
import de.splatgames.aether.nodes.runtime.frame.Declaration;
import de.splatgames.aether.nodes.runtime.frame.Frame;
import de.splatgames.aether.nodes.runtime.frame.FrameLayout;
import de.splatgames.aether.nodes.runtime.frame.SlotKind;
import de.splatgames.aether.nodes.runtime.frame.SlotScope;
import de.splatgames.aether.nodes.runtime.frame.VariableRef;
import de.splatgames.aether.nodes.runtime.lazy.Thunk;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Compiles and evaluates a small lazy language for values derived from checked configuration.
 *
 * <p>A file contains {@code let} definitions. Definitions without parameters are lazy values evaluated at most once per
 * run; definitions with parameters are recursive functions. Forward references and mutual recursion are supported.
 * Expressions provide {@code if}-{@code then}-{@code else}, equality, integer comparison, wrapping addition,
 * subtraction, multiplication and prefix negation. Values are signed 64-bit integers, strings and booleans. A parameter
 * shadows a global name, while a script cannot redefine a host binding. Host bindings cannot use the reserved built-in
 * names {@code print} or {@code random}.
 *
 * <p>{@code print(x)} writes the deterministic text of {@code x} and a line feed through {@link GuestOutput} and
 * returns {@code x}. {@code random(n)} obtains a value in {@code 0..n-1} through {@link GuestRandom}. Neither
 * capability is available unless the host grants it. Compilation reports malformed text and semantic mistakes to a
 * caller-owned diagnostics collector. Evaluation returns a value result, a cooperative abort, or a retained guest
 * failure.
 *
 * <h2>Compilation model</h2>
 * Globals are looked up by name in a per-run environment, which permits forward references without patching generated
 * code. Parameters are resolved to frame slots. Every compiled expression charges one step. Calls enter the runtime's
 * shadow call stack, and lazy values use blackholing thunks so direct and indirect cycles report {@code AN0658}.
 *
 * <h2>Thread safety</h2>
 * The language and operator table are immutable. Compilation owns all mutable state. A {@link Program} is immutable,
 * thread-safe and reusable; each execution creates its own environment, frames and thunks.
 *
 * <h2>Limits</h2>
 * Source text is capped at {@link #MAX_SCRIPT_CHARS}. Parser fuel and nesting protect compilation. {@link
 * ExecutionLimits} bounds evaluation steps, call depth, allocation accounting, output, cancellation and deadlines.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Program
 * @see ConfScriptTask
 */
public final class ConfScripts {

    // @formatter:off
    // @start region="confScriptKinds"
    /**
     * Declares every token and synthetic operator node of the script language.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    enum Kind implements KindDeclaration {

        /**
         * Definition keyword.
         */
        LET(KindSpec.keyword("let")),

        /**
         * Conditional opener keyword.
         */
        IF(KindSpec.keyword("if")),

        /**
         * Conditional true-branch keyword.
         */
        THEN(KindSpec.keyword("then")),

        /**
         * Conditional false-branch keyword.
         */
        ELSE(KindSpec.keyword("else")),

        /**
         * Identifier, including dotted configuration paths.
         */
        NAME(KindSpec.token().withDisplay("name")),

        /**
         * Decimal integer literal.
         */
        NUMBER(KindSpec.token().withDisplay("number")),

        /**
         * Definition assignment token.
         */
        ASSIGN(KindSpec.fixed("=")),

        /**
         * Equality operator token.
         */
        EQUALS(KindSpec.fixed("==")),

        /**
         * Less-than operator token.
         */
        LESS(KindSpec.fixed("<")),

        /**
         * Addition operator token.
         */
        PLUS(KindSpec.fixed("+")),

        /**
         * Subtraction and prefix-negation token.
         */
        MINUS(KindSpec.fixed("-")),

        /**
         * Multiplication operator token.
         */
        STAR(KindSpec.fixed("*")),

        /**
         * Opening parenthesis token.
         */
        L_PAREN(KindSpec.fixed("(")),

        /**
         * Closing parenthesis token.
         */
        R_PAREN(KindSpec.fixed(")")),

        /**
         * Argument separator token.
         */
        COMMA(KindSpec.fixed(",")),

        /**
         * Horizontal blank trivia.
         */
        WHITESPACE(KindSpec.trivia()),

        /**
         * Retained line-break trivia.
         */
        NEWLINE(KindSpec.trivia()),

        /**
         * Number-sign line comment trivia.
         */
        COMMENT(KindSpec.comment()),

        /**
         * Token retaining an unrecognized source character.
         */
        UNKNOWN(KindSpec.errorToken()),

        /**
         * Required end-of-input token.
         */
        EOF(KindSpec.eof()),

        /**
         * Synthetic node kind for infix precedence.
         */
        BINARY(KindSpec.node()),

        /**
         * Synthetic node kind for prefix precedence.
         */
        PREFIX(KindSpec.node()),

        /**
         * Required parser recovery node.
         */
        ERROR(KindSpec.errorNode());

        /**
         * Enum-to-kind binding and vocabulary.
         */
        @NotNull
        static final EnumKinds<Kind> KINDS = EnumKinds.of(Kind.class);

        /**
         * Immutable declaration properties copied into the registry.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one declaration.
         *
         * @param spec immutable kind properties
         */
        Kind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns properties copied into the shared registry.
         *
         * @return immutable kind specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="confScriptLanguage"
    /**
     * Reusable value-only language facade with runtime and isolation diagnostic codes.
     */
    @NotNull
    public static final Language LANGUAGE = Language.builder(
                    "confscript",
                    Kind.KINDS,
                    RuleLexer.builder(Kind.KINDS)
                            .punctuation()
                            .identifiers(
                                    CharClass.ASCII_IDENT_START,
                                    CharClass.ASCII_IDENT_PART.or(CharClass.of(".")),
                                    Kind.NAME)
                            .number(NumberShape.decimalInteger(), Kind.NUMBER)
                            .whitespace(CharClass.HORIZONTAL_SPACE, Kind.WHITESPACE)
                            .newlines(Kind.NEWLINE)
                            .lineComment("#", Kind.COMMENT)
                            .build())
            .codes(RuntimeCodes.class)
            .codes(IsolationCodes.class)
            .build();
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="confScriptOperators"
    /**
     * Defines comparison, arithmetic and prefix-negation precedence.
     */
    @NotNull
    static final OperatorTable OPERATORS = OperatorTable.builder(Kind.KINDS)
            .infixLeft(1, Kind.BINARY, Kind.EQUALS, Kind.LESS)
            .infixLeft(2, Kind.BINARY, Kind.PLUS, Kind.MINUS)
            .infixLeft(3, Kind.BINARY, Kind.STAR)
            .prefix(4, Kind.PREFIX, Kind.MINUS)
            .operandLabel("expression")
            .build();
    // @end
    // @formatter:on

    /**
     * Maximum accepted script length in UTF-16 code units.
     */
    public static final int MAX_SCRIPT_CHARS = 65_536;

    /**
     * Reserved root-frame slot name, which cannot be spelled by the script lexer.
     */
    @NotNull
    private static final String GLOBALS_NAME = "<globals>";

    /**
     * Arity of each built-in function.
     */
    @NotNull
    private static final Map<String, Integer> BUILT_INS = Map.of("print", 1, "random", 1);

    /**
     * Carries one compiled expression and the exact source span used by guest diagnostics.
     *
     * @param code immutable executable closure
     * @param span exact expression or operand span
     * @param firstTokenIndex raw input index of the expression's first token
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Node(@NotNull ObjectCode code, @NotNull Span span, int firstTokenIndex) {

        /**
         * Rejects missing code or source locations.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Node {
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(span, "span");
        }
    }

    /**
     * Retains a script function whose body and sealed layout are installed before publication.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Function {

        /**
         * Guest-visible function name.
         */
        @NotNull
        private final String name;

        /**
         * Number of object-slot parameters.
         */
        private final int arity;

        /**
         * Sealed activation layout, installed after body compilation.
         */
        @Nullable
        private FrameLayout layout;

        /**
         * Immutable compiled body, installed before the program is returned.
         */
        @Nullable
        private ObjectCode body;

        /**
         * Creates an unpublished function placeholder.
         *
         * @param name guest-visible function name
         * @param arity number of parameters
         */
        private Function(@NotNull final String name, final int arity) {
            this.name = name;
            this.arity = arity;
        }

        /**
         * Returns the sealed activation layout after compilation.
         *
         * @return function frame layout
         * @throws IllegalStateException if compilation did not install the layout
         */
        @NotNull
        private FrameLayout requireLayout() {
            if (this.layout == null) {
                throw new IllegalStateException("function " + this.name + " has no layout");
            }
            return this.layout;
        }

        /**
         * Returns the compiled body after compilation.
         *
         * @return immutable body closure
         * @throws IllegalStateException if compilation did not install the body
         */
        @NotNull
        private ObjectCode requireBody() {
            if (this.body == null) {
                throw new IllegalStateException("function " + this.name + " has no body");
            }
            return this.body;
        }
    }

    /**
     * Transfers a diagnosed guest-language error through the evaluator boundary without a host stack trace.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ScriptFailure extends RuntimeException {

        /**
         * Serialization id for the stackless exception shape.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Guest diagnostic retained by identity.
         */
        @NotNull
        private final Diagnostic diagnostic;

        /**
         * Creates one stackless transfer.
         *
         * @param diagnostic guest error to report
         * @throws NullPointerException if {@code diagnostic} is {@code null}
         */
        private ScriptFailure(@NotNull final Diagnostic diagnostic) {
            super(null, null, false, false);
            this.diagnostic = Objects.requireNonNull(diagnostic, "diagnostic");
        }
    }

    /**
     * Parses definitions and compiles expressions to immutable runtime closures in one source pass.
     *
     * <p>The root scope contains only the environment slot. Function scopes allocate parameter slots and capture that
     * environment. Name uses are checked after the whole file so forward references do not require a second compilation
     * pass.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Compiler extends ParserBase<Kind> {

        /**
         * Validated host bindings copied in encounter order.
         */
        @NotNull
        private final Map<String, Object> bindings;

        /**
         * Collector receiving semantic errors.
         */
        @NotNull
        private final Diagnostics diagnostics;

        /**
         * Root function scope containing the environment slot.
         */
        @NotNull
        private final SlotScope rootScope;

        /**
         * Object slot containing the per-run global environment.
         */
        private final int globalsSlot;

        /**
         * Definition names and whether each accepted definition is a function.
         */
        @NotNull
        private final LinkedHashMap<String, Boolean> definitions = new LinkedHashMap<>();

        /**
         * Accepted lazy bodies in definition order.
         */
        @NotNull
        private final LinkedHashMap<String, ObjectCode> lazyBodies = new LinkedHashMap<>();

        /**
         * Accepted lazy-definition name locations.
         */
        @NotNull
        private final LinkedHashMap<String, Span> definitionSpans = new LinkedHashMap<>();

        /**
         * Accepted functions by name.
         */
        @NotNull
        private final LinkedHashMap<String, Function> functions = new LinkedHashMap<>();

        /**
         * Used names in source order.
         */
        @NotNull
        private final List<String> useNames = new ArrayList<>();

        /**
         * Exact name-token span for each recorded use.
         */
        @NotNull
        private final List<Span> useNameSpans = new ArrayList<>();

        /**
         * Full call span, or the name span for value uses.
         */
        @NotNull
        private final List<Span> useCallSpans = new ArrayList<>();

        /**
         * Argument count, or minus one for a value use.
         */
        @NotNull
        private final List<Integer> useArgumentCounts = new ArrayList<>();

        /**
         * Whether a call use resolved to a parameter slot.
         */
        @NotNull
        private final List<Boolean> useParameters = new ArrayList<>();

        /**
         * Number of semantic errors emitted independently of parser diagnostics.
         */
        private int semanticErrors;

        /**
         * Applies expression reductions while retaining exact operand spans.
         */
        @NotNull
        @SuppressWarnings("NotJavadoc")
        private final PrattValues<Node> values = new PrattValues<>() {

            /**
             * Compiles one infix reduction.
             *
             * @param operator declared operator kind
             * @param left left operand, or {@code null} after recovery
             * @param right right operand, or {@code null} after recovery
             * @return non-null compiled recovery value
             */
            @NotNull
            @Override
            public Node infix(@NotNull final SyntaxKind operator, @Nullable final Node left,
                              @Nullable final Node right) {
                return Compiler.this.infixNode(operator, left, right);
            }

            /**
             * Compiles prefix negation.
             *
             * @param operator declared prefix kind
             * @param operand operand, or {@code null} after recovery
             * @return non-null compiled recovery value
             */
            @NotNull
            @Override
            public Node prefix(@NotNull final SyntaxKind operator, @Nullable final Node operand) {
                return Compiler.this.prefixNode(operator, operand);
            }
        };

        /**
         * Creates one single-use script compiler.
         *
         * @param parser parser cursor for the tokenized script
         * @param bindings validated immutable host bindings
         * @param diagnostics collector receiving semantic errors
         * @throws IllegalStateException if the reserved environment slot cannot be declared
         */
        private Compiler(@NotNull final Parser parser, @NotNull final Map<String, Object> bindings,
                         @NotNull final Diagnostics diagnostics) {
            super(parser, Kind.KINDS);
            this.bindings = bindings;
            this.diagnostics = diagnostics;
            this.rootScope = SlotScope.function("<script>");
            this.globalsSlot = switch (this.rootScope.declare(GLOBALS_NAME, null, SlotKind.OBJECT)) {
                case Declaration.Declared declared -> declared.slot();
                case Declaration.Duplicate _ -> throw new IllegalStateException("globals slot was already declared");
            };
        }

        /**
         * Compiles all definitions through end of input and seals every frame layout.
         *
         * @return immutable compiled program, including a recovery program when diagnostics contain errors
         */
        @NotNull
        private Program file() {
            while (!this.atEof()) {
                final int mark = this.parser().position();
                if (this.at(Kind.LET)) {
                    this.definition();
                } else {
                    this.bumpError("expected `let`");
                }
                this.parser().requireAdvanced(mark);
            }
            this.checkUses();
            this.rootScope.close();
            return new Program(
                    this.bindings,
                    this.lazyBodies,
                    this.definitionSpans,
                    this.functions,
                    this.rootScope.layout(),
                    this.globalsSlot);
        }

        /**
         * Parses and compiles one lazy value or function definition.
         */
        private void definition() {
            this.bump();
            final Span nameSpan = this.currentSpan();
            final String name = this.takeText(Kind.NAME);
            final List<String> parameters = new ArrayList<>();
            final List<Span> parameterSpans = new ArrayList<>();
            final boolean function = this.at(Kind.L_PAREN);
            if (function) {
                this.parameters(parameters, parameterSpans);
            }
            this.expect(Kind.ASSIGN);

            final boolean accepted = this.acceptDefinition(name, nameSpan, function);
            if (function) {
                this.function(name, parameters, parameterSpans, accepted);
            } else {
                final Node body = this.requiredExpression(this.rootScope);
                if (accepted) {
                    this.lazyBodies.put(name, body.code());
                    this.definitionSpans.put(name, nameSpan);
                }
            }
        }

        /**
         * Parses a parenthesized parameter list while retaining each token location.
         *
         * @param names destination for parameter spellings
         * @param spans destination for matching token spans
         */
        private void parameters(@NotNull final List<String> names, @NotNull final List<Span> spans) {
            this.bump();
            if (!this.at(Kind.R_PAREN)) {
                while (true) {
                    final Span span = this.currentSpan();
                    final String name = this.takeText(Kind.NAME);
                    if (!name.isEmpty()) {
                        names.add(name);
                        spans.add(span);
                    }
                    if (!this.eat(Kind.COMMA)) {
                        break;
                    }
                    if (this.atEof()) {
                        break;
                    }
                }
            }
            this.expect(Kind.R_PAREN);
        }

        /**
         * Compiles one function body in a nested slot scope and installs its sealed closure state.
         *
         * @param name parsed function name
         * @param parameters parameter names in declaration order
         * @param spans matching parameter-name spans
         * @param accepted whether the global declaration is publishable
         */
        private void function(@NotNull final String name, @NotNull final List<String> parameters,
                              @NotNull final List<Span> spans, final boolean accepted) {
            final String scopeName = name.isEmpty() ? "<invalid>" : name;
            final Function compiled = new Function(scopeName, parameters.size());
            if (accepted) {
                this.functions.put(name, compiled);
            }
            final SlotScope scope = this.rootScope.nestedFunction(scopeName);
            for (int index = 0; index < parameters.size(); index++) {
                final String parameter = parameters.get(index);
                final Span span = spans.get(index);
                if (scope.declare(parameter, span, SlotKind.OBJECT) instanceof Declaration.Duplicate) {
                    this.semantic(span, "duplicate parameter `" + parameter + "`");
                }
            }
            final Node body = this.requiredExpression(scope);
            scope.close();
            compiled.layout = scope.layout();
            compiled.body = body.code();
        }

        /**
         * Checks and records a definition name before its body is compiled.
         *
         * @param name parsed name, or an empty recovery spelling
         * @param span exact name-token or recovery span
         * @param function whether the definition has parameters
         * @return whether the definition is unique and not reserved
         */
        private boolean acceptDefinition(@NotNull final String name, @NotNull final Span span,
                                         final boolean function) {
            if (name.isEmpty()) {
                return false;
            }
            if (this.definitions.containsKey(name)) {
                this.semantic(span, "duplicate definition of `" + name + "`");
                return false;
            }
            if (this.bindings.containsKey(name)) {
                this.semantic(span, "`" + name + "` is bound by the configuration");
                return false;
            }
            if (BUILT_INS.containsKey(name)) {
                this.semantic(span, "`" + name + "` is a built-in function");
                return false;
            }
            this.definitions.put(name, function);
            return true;
        }

        /**
         * Compiles one required expression and substitutes a recovery closure after a syntax error.
         *
         * @param scope lexical slot scope for parameter and environment resolution
         * @return non-null compiled expression
         */
        @NotNull
        private Node requiredExpression(@NotNull final SlotScope scope) {
            final Node expression = this.expression(scope);
            if (expression != null) {
                return expression;
            }
            this.parser().errorExpected();
            return constantNode(0L, this.currentSpan(), this.parser().currentIndex());
        }

        /**
         * Compiles a conditional or precedence-driven expression.
         *
         * @param scope lexical slot scope
         * @return compiled value, or {@code null} when the current token cannot begin an expression
         */
        @Nullable
        private Node expression(@NotNull final SlotScope scope) {
            if (this.at(Kind.IF)) {
                return this.conditional(scope);
            }
            return Pratt.evaluate(this.parser(), OPERATORS, parser -> this.atom(parser, scope), this.values);
        }

        /**
         * Compiles one nesting-guarded conditional expression.
         *
         * @param scope lexical slot scope
         * @return compiled conditional or a recovery value after nesting overflow
         */
        @NotNull
        private Node conditional(@NotNull final SlotScope scope) {
            final Span start = this.currentSpan();
            final int startIndex = this.parser().currentIndex();
            try (final NestingScope nesting = this.nest()) {
                if (nesting.overflowed()) {
                    return constantNode(0L, start, startIndex);
                }
                this.bump();
                final Node condition = this.requiredExpression(scope);
                this.expect(Kind.THEN);
                final Node whenTrue = this.requiredExpression(scope);
                this.expect(Kind.ELSE);
                final Node whenFalse = this.requiredExpression(scope);
                final Span span = start.cover(whenFalse.span());
                final ObjectCode code = (frame, context) -> {
                    context.step();
                    final Object value = condition.code().execute(frame, context);
                    if (!(value instanceof final Boolean decision)) {
                        throw failure(
                                condition.span(),
                                "condition must be a boolean, found " + typeName(value));
                    }
                    return decision
                            ? whenTrue.code().execute(frame, context)
                            : whenFalse.code().execute(frame, context);
                };
                return new Node(code, span, startIndex);
            }
        }

        /**
         * Compiles a literal, name, call or parenthesized expression for the Pratt driver.
         *
         * @param parser active parser supplied by the Pratt driver
         * @param scope lexical slot scope
         * @return compiled atom, or {@code null} when no atom begins at the current token
         */
        @Nullable
        private Node atom(@NotNull final Parser parser, @NotNull final SlotScope scope) {
            if (this.at(Kind.NUMBER)) {
                final Span span = this.currentSpan();
                final int startIndex = this.parser().currentIndex();
                return constantNode(this.takeLong(Kind.NUMBER), span, startIndex);
            }
            if (this.at(Kind.NAME)) {
                final Span span = this.currentSpan();
                final int startIndex = this.parser().currentIndex();
                final String name = this.takeText(Kind.NAME);
                if (this.at(Kind.L_PAREN)) {
                    return this.call(name, span, startIndex, scope);
                }
                return this.name(name, span, startIndex, scope);
            }
            if (!this.at(Kind.L_PAREN)) {
                return null;
            }
            final Span start = this.currentSpan();
            final int startIndex = this.parser().currentIndex();
            try (final NestingScope nesting = this.nest()) {
                if (nesting.overflowed()) {
                    return constantNode(0L, start, startIndex);
                }
                this.bump();
                final Node inner = this.requiredExpression(scope);
                final Span end = this.currentSpan();
                this.expect(Kind.R_PAREN);
                return new Node(inner.code(), start.cover(end), startIndex);
            }
        }

        /**
         * Compiles a value name as a slot read or a deferred global environment lookup.
         *
         * @param name exact source spelling
         * @param span name-token span
         * @param startIndex raw input index of the name token
         * @param scope lexical slot scope
         * @return step-charging name closure
         */
        @NotNull
        private Node name(@NotNull final String name, @NotNull final Span span, final int startIndex,
                          @NotNull final SlotScope scope) {
            final VariableRef reference = scope.resolve(name);
            final ObjectCode lookup;
            switch (reference) {
                case VariableRef.Local local -> lookup = Codes.local(local.slot());
                case VariableRef.Captured captured -> lookup = Codes.captured(captured.depth(), captured.slot());
                case VariableRef.Unresolved _ -> {
                    final ObjectCode globals = this.globals(scope);
                    lookup = (frame, context) -> forceGlobal(
                            ((de.splatgames.aether.nodes.runtime.Environment) globals.execute(frame, context))
                                    .lookup(name),
                            context);
                    this.recordUse(name, span, span, -1, false);
                }
            }
            final ObjectCode code = (frame, context) -> {
                context.step();
                return lookup.execute(frame, context);
            };
            return new Node(code, span, startIndex);
        }

        /**
         * Compiles a nesting-guarded function call with left-to-right argument evaluation.
         *
         * @param name callee spelling
         * @param nameSpan callee token span
         * @param startIndex raw input index of the callee token
         * @param scope lexical slot scope
         * @return compiled call or a recovery value after nesting overflow
         */
        @NotNull
        private Node call(@NotNull final String name, @NotNull final Span nameSpan, final int startIndex,
                          @NotNull final SlotScope scope) {
            final List<Node> arguments = new ArrayList<>();
            final Span end;
            try (final NestingScope nesting = this.nest()) {
                if (nesting.overflowed()) {
                    this.recordUse(name, nameSpan, nameSpan, 0, scope.resolve(name) instanceof VariableRef.Local);
                    return constantNode(0L, nameSpan, startIndex);
                }
                this.bump();
                if (!this.at(Kind.R_PAREN)) {
                    while (true) {
                        arguments.add(this.requiredExpression(scope));
                        if (!this.eat(Kind.COMMA)) {
                            break;
                        }
                        if (this.atEof()) {
                            break;
                        }
                    }
                }
                end = this.currentSpan();
                this.expect(Kind.R_PAREN);
            }
            final Span callSpan = nameSpan.cover(end);
            final VariableRef reference = scope.resolve(name);
            final boolean parameter = reference instanceof VariableRef.Local
                    || reference instanceof VariableRef.Captured && !GLOBALS_NAME.equals(name);
            this.recordUse(name, nameSpan, callSpan, arguments.size(), parameter);
            final ObjectCode globals = this.globals(scope);
            final List<Node> immutableArguments = List.copyOf(arguments);
            final ObjectCode code = (frame, context) -> {
                context.step();
                final List<Object> values = new ArrayList<>(immutableArguments.size());
                for (final Node argument : immutableArguments) {
                    values.add(argument.code().execute(frame, context));
                }
                if ("print".equals(name)) {
                    return print(values.get(0), callSpan, context);
                }
                if ("random".equals(name)) {
                    return random(values.get(0), immutableArguments.getFirst().span(), callSpan, context);
                }
                final de.splatgames.aether.nodes.runtime.Environment environment =
                        (de.splatgames.aether.nodes.runtime.Environment) globals.execute(frame, context);
                final Object target = environment.lookup(name);
                if (!(target instanceof final Function function)) {
                    throw new IllegalStateException("validated call target is not a function: " + name);
                }
                final Frame root = frame.parent() == null ? frame : frame.parent();
                final Frame callee = new Frame(function.requireLayout(), root);
                for (int index = 0; index < values.size(); index++) {
                    callee.set(index, values.get(index));
                }
                return Codes.call(
                                new GuestCallSite(name, callSpan),
                                (ignored, nestedContext) -> function.requireBody().execute(callee, nestedContext))
                        .execute(frame, context);
            };
            return new Node(code, callSpan, startIndex);
        }

        /**
         * Returns code that reads the root environment from the current lexical frame.
         *
         * @param scope lexical slot scope
         * @return local or captured slot read
         * @throws IllegalStateException if the reserved environment slot is unresolved
         */
        @NotNull
        private ObjectCode globals(@NotNull final SlotScope scope) {
            return switch (scope.resolve(GLOBALS_NAME)) {
                case VariableRef.Local local -> Codes.local(local.slot());
                case VariableRef.Captured captured -> Codes.captured(captured.depth(), captured.slot());
                case VariableRef.Unresolved unresolved ->
                        throw new IllegalStateException("unresolved compiler slot: " + unresolved.name());
            };
        }

        /**
         * Compiles an infix reduction, substituting a recovery node for a missing operand.
         *
         * @param operator operator kind from the immutable table
         * @param left left operand, or {@code null} after parser recovery
         * @param right right operand, or {@code null} after parser recovery
         * @return non-null compiled node
         */
        @NotNull
        private Node infixNode(@NotNull final SyntaxKind operator, @Nullable final Node left,
                               @Nullable final Node right) {
            final Node recoveredLeft = left == null
                    ? constantNode(0L, this.currentSpan(), this.parser().currentIndex()) : left;
            final Node recoveredRight = right == null
                    ? constantNode(0L, this.currentSpan(), this.parser().currentIndex()) : right;
            final Kind kind = Kind.KINDS.require(operator);
            final Span span = recoveredLeft.span().cover(recoveredRight.span());
            final ObjectCode code = (frame, context) -> {
                context.step();
                final Object leftValue = recoveredLeft.code().execute(frame, context);
                if (kind == Kind.EQUALS) {
                    final Object rightValue = recoveredRight.code().execute(frame, context);
                    return Objects.equals(leftValue, rightValue);
                }
                final long leftInteger = requireInteger(leftValue, kind.spec().fixedText(), recoveredLeft.span());
                final Object rightValue = recoveredRight.code().execute(frame, context);
                final long rightInteger = requireInteger(rightValue, kind.spec().fixedText(), recoveredRight.span());
                return switch (kind) {
                    case LESS -> leftInteger < rightInteger;
                    case PLUS -> GuestMath.add(leftInteger, rightInteger, OverflowPolicy.WRAP);
                    case MINUS -> GuestMath.subtract(leftInteger, rightInteger, OverflowPolicy.WRAP);
                    case STAR -> GuestMath.multiply(leftInteger, rightInteger, OverflowPolicy.WRAP);
                    default -> throw new IllegalStateException("not an infix operator: " + operator);
                };
            };
            return new Node(code, span, recoveredLeft.firstTokenIndex());
        }

        /**
         * Compiles prefix negation, substituting a recovery operand after a syntax error.
         *
         * @param operator prefix operator kind
         * @param operand operand, or {@code null} after parser recovery
         * @return non-null compiled node
         */
        @NotNull
        private Node prefixNode(@NotNull final SyntaxKind operator, @Nullable final Node operand) {
            final Node recovered = operand == null
                    ? constantNode(0L, this.currentSpan(), this.parser().currentIndex()) : operand;
            final int operatorIndex = prefixOperatorIndex(recovered.firstTokenIndex());
            final Span span = prefixSpan(operatorIndex, recovered.span());
            final Kind kind = Kind.KINDS.require(operator);
            final ObjectCode code = (frame, context) -> {
                context.step();
                final Object value = recovered.code().execute(frame, context);
                return switch (kind) {
                    case MINUS -> GuestMath.negate(
                            requireInteger(value, "-", recovered.span()), OverflowPolicy.WRAP);
                    default -> throw new IllegalStateException("not a prefix operator: " + operator);
                };
            };
            return new Node(code, span, operatorIndex);
        }

        /**
         * Finds the prefix operator immediately preceding an operand's first significant token.
         *
         * <p>The Pratt value callback runs after its operand, so the node retains its initial raw input index. Scanning
         * only leading trivia keeps nested prefix reductions linear in the token count.
         *
         * @param firstTokenIndex raw input index of the operand's first token
         * @return raw input index of the preceding prefix-minus token
         * @throws IllegalStateException if the Pratt callback no longer has its declared prefix token
         */
        private int prefixOperatorIndex(final int firstTokenIndex) {
            final TokenInput tokens = this.parser().tokens();
            int index = firstTokenIndex - 1;
            while (index >= 0 && tokens.kind(index).isTrivia()) {
                index--;
            }
            if (index < 0 || tokens.kind(index).id() != Kind.KINDS.kind(Kind.MINUS).id()) {
                throw new IllegalStateException("prefix operator token is unavailable");
            }
            return index;
        }

        /**
         * Covers a prefix operator and its complete operand.
         *
         * @param operatorIndex raw input index of the prefix token
         * @param operandSpan complete operand span
         * @return exact span from operator through operand
         */
        @NotNull
        private Span prefixSpan(final int operatorIndex, @NotNull final Span operandSpan) {
            final TokenInput tokens = this.parser().tokens();
            return Span.of(tokens.unitId(operatorIndex), tokens.start(operatorIndex), tokens.end(operatorIndex))
                    .cover(operandSpan);
        }

        /**
         * Records one deferred semantic name check.
         *
         * @param name exact name spelling
         * @param nameSpan exact name-token span
         * @param callSpan full call span, or the name span for value use
         * @param arguments argument count, or minus one for value use
         * @param parameter whether a call resolved to a parameter
         */
        private void recordUse(@NotNull final String name, @NotNull final Span nameSpan,
                               @NotNull final Span callSpan, final int arguments, final boolean parameter) {
            this.useNames.add(name);
            this.useNameSpans.add(nameSpan);
            this.useCallSpans.add(callSpan);
            this.useArgumentCounts.add(arguments);
            this.useParameters.add(parameter);
        }

        /**
         * Checks every deferred use against the complete global definition table.
         */
        private void checkUses() {
            for (int index = 0; index < this.useNames.size(); index++) {
                final String name = this.useNames.get(index);
                final Span nameSpan = this.useNameSpans.get(index);
                final int arguments = this.useArgumentCounts.get(index);
                if (arguments < 0) {
                    final Integer builtInArity = BUILT_INS.get(name);
                    final Function function = this.functions.get(name);
                    if (function != null || builtInArity != null) {
                        final int arity = function == null ? Objects.requireNonNull(builtInArity) : function.arity;
                        this.semantic(nameSpan, "`" + name + "` is a function and needs " + arity
                                + " arguments");
                    } else if (!this.lazyBodies.containsKey(name) && !this.bindings.containsKey(name)) {
                        this.semantic(nameSpan, "unknown name `" + name + "`");
                    }
                    continue;
                }
                if (this.useParameters.get(index)) {
                    this.semantic(nameSpan, "`" + name + "` is not a function");
                    continue;
                }
                final Integer builtInArity = BUILT_INS.get(name);
                final Function function = this.functions.get(name);
                if (function == null && builtInArity == null) {
                    if (this.lazyBodies.containsKey(name) || this.bindings.containsKey(name)) {
                        this.semantic(nameSpan, "`" + name + "` is not a function");
                    } else {
                        this.semantic(nameSpan, "unknown function `" + name + "`");
                    }
                    continue;
                }
                final int expected = function == null ? Objects.requireNonNull(builtInArity) : function.arity;
                if (arguments != expected) {
                    this.semantic(
                            this.useCallSpans.get(index),
                            "function `" + name + "` takes " + expected + " arguments, found " + arguments);
                }
            }
        }

        /**
         * Emits and counts one code-less semantic error.
         *
         * @param span exact source location
         * @param message stable user-facing message
         */
        private void semantic(@NotNull final Span span, @NotNull final String message) {
            this.diagnostics.emit(Diagnostic.error(span, message));
            this.semanticErrors++;
        }
    }

    /**
     * Represents one immutable compiled script that can be run repeatedly and concurrently.
     *
     * <p>Execution creates fresh globals, frames and thunks. Host bindings are installed first, followed by functions
     * and lazy definitions. Every lazy definition is forced in source order and returned in an unmodifiable ordered
     * map.
     *
     * <h2>Thread safety</h2>
     * All retained collections and closures are immutable after compilation. No per-run value is retained.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see ConfScripts#run(Program, ExecutionLimits, CapabilitySet, Cancellation)
     */
    public static final class Program {

        /**
         * Host bindings copied in encounter order.
         */
        @NotNull
        private final Map<String, Object> bindings;

        /**
         * Lazy bodies in definition order.
         */
        @NotNull
        private final Map<String, ObjectCode> lazyBodies;

        /**
         * Name-token locations for every accepted lazy definition.
         */
        @NotNull
        private final Map<String, Span> definitionSpans;

        /**
         * Functions available through the global environment.
         */
        @NotNull
        private final Map<String, Function> functions;

        /**
         * Sealed root activation layout.
         */
        @NotNull
        private final FrameLayout rootLayout;

        /**
         * Root object slot containing the global environment.
         */
        private final int globalsSlot;

        /**
         * Ordered lazy definition names.
         */
        @NotNull
        private final List<String> names;

        /**
         * Freezes one completed compiler's state.
         *
         * @param bindings validated host bindings
         * @param lazyBodies compiled lazy bodies
         * @param definitionSpans lazy-definition name locations
         * @param functions compiled functions
         * @param rootLayout sealed root layout
         * @param globalsSlot root environment slot
         */
        private Program(@NotNull final Map<String, Object> bindings,
                        @NotNull final Map<String, ObjectCode> lazyBodies,
                        @NotNull final Map<String, Span> definitionSpans,
                        @NotNull final Map<String, Function> functions,
                        @NotNull final FrameLayout rootLayout,
                        final int globalsSlot) {
            this.bindings = immutableMap(bindings);
            this.lazyBodies = immutableMap(lazyBodies);
            this.definitionSpans = immutableMap(definitionSpans);
            this.functions = immutableMap(functions);
            this.rootLayout = rootLayout;
            this.globalsSlot = globalsSlot;
            this.names = List.copyOf(lazyBodies.keySet());
        }

        /**
         * Returns lazy definition names in source order.
         *
         * @return immutable ordered name list
         */
        @NotNull
        public @Unmodifiable List<String> names() {
            return this.names;
        }

        // @formatter:off
        // @start region="confScriptExecute"
        /**
         * Executes every lazy definition inside an active evaluation.
         *
         * <p>Limit aborts and diagnosed script failures propagate to the evaluator boundary. Calling the method
         * directly is valid only with an {@link ExecutionContext} owned by an active evaluator run.
         *
         * @param context active evaluation context
         * @return immutable values in definition order
         * @throws NullPointerException if {@code context} is {@code null}
         * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if a cooperative limit, cancellation, deadline or
         *         lazy cycle aborts evaluation
         * @throws IllegalStateException if a validated lazy definition is not backed by a thunk
         * @throws RuntimeException if guest output or another host callback fails
         */
        @NotNull
        public @Unmodifiable Map<String, Object> execute(@NotNull final ExecutionContext context) {
            Objects.requireNonNull(context, "context");
            final de.splatgames.aether.nodes.runtime.Environment globals =
                    de.splatgames.aether.nodes.runtime.Environment.root();
            final Frame root = new Frame(this.rootLayout, null);
            root.set(this.globalsSlot, globals);
            for (final Map.Entry<String, Object> binding : this.bindings.entrySet()) {
                globals.define(binding.getKey(), binding.getValue());
            }
            for (final Map.Entry<String, Function> function : this.functions.entrySet()) {
                globals.define(function.getKey(), function.getValue());
            }
            for (final Map.Entry<String, ObjectCode> definition : this.lazyBodies.entrySet()) {
                final String name = definition.getKey();
                final ObjectCode code = definition.getValue();
                final Span span = Objects.requireNonNull(this.definitionSpans.get(name));
                globals.define(name, Thunk.of(name, span, nested -> code.execute(root, nested)));
            }
            final LinkedHashMap<String, Object> values = new LinkedHashMap<>();
            for (final String name : this.names) {
                final Span span = Objects.requireNonNull(this.definitionSpans.get(name));
                context.statement(span);
                final Object value = globals.lookup(name);
                if (!(value instanceof final Thunk<?> thunk)) {
                    throw new IllegalStateException("validated lazy definition is not a thunk: " + name);
                }
                values.put(name, thunk.force(context));
            }
            return Collections.unmodifiableMap(values);
        }
        // @end
        // @formatter:on
    }

    /**
     * Prevents construction of the language container.
     */
    private ConfScripts() {
    }

    // @formatter:off
    // @start region="confScriptCompile"
    /**
     * Compiles one script with immutable host bindings.
     *
     * <p>Binding order is preserved. Names must be non-empty, must not be the reserved built-ins {@code print} or
     * {@code random}, and values must be {@link Long}, {@link String} or {@link Boolean}. A script longer than 65,536
     * UTF-16 units reports a code-less error at offset zero and is not tokenized.
     * Syntax and semantic errors return {@code null}; diagnostics that predate the call do not affect success.
     *
     * @param script caller-owned source unit
     * @param bindings ordered host values visible as globals
     * @param diagnostics open collector receiving syntax and semantic errors
     * @param cancellation cooperative cancellation signal
     * @return immutable compiled program, or {@code null} after script errors
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a binding name is empty or reserved, or a value has another type
     * @throws IllegalStateException if {@code diagnostics} is finished or joined
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    public static Program compile(@NotNull final SourceUnit script,
                                  @NotNull final Map<String, Object> bindings,
                                  @NotNull final Diagnostics diagnostics,
                                  @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(script, "script");
        Objects.requireNonNull(bindings, "bindings");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(cancellation, "cancellation");
        requireOpen(diagnostics);
        final Map<String, Object> copiedBindings = copyBindings(bindings);
        if (script.length() > MAX_SCRIPT_CHARS) {
            diagnostics.emit(Diagnostic.error(
                    script.span(0, 0), "script is longer than 65536 characters"));
            return null;
        }
        final Compiler[] compiler = new Compiler[1];
        final ParseResult<Program> parsed = LANGUAGE.parseValue(
                script,
                diagnostics,
                cancellation,
                parser -> {
                    final Compiler created = new Compiler(parser, copiedBindings, diagnostics);
                    compiler[0] = created;
                    return created;
                },
                Compiler::file);
        final Compiler completedCompiler = Objects.requireNonNull(compiler[0]);
        if (parsed.hasErrors() || completedCompiler.semanticErrors != 0) {
            return null;
        }
        return parsed.value();
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="confScriptRun"
    /**
     * Evaluates one program on a managed large-stack platform thread.
     *
     * <p>Guest problems remain result values. Cooperative limits and cancellation produce {@link
     * EvaluationResult.Aborted}; diagnosed script errors produce {@link EvaluationResult.Failed}. Hosts that evaluate
     * many programs should keep one configured {@link Evaluator} instead of creating one per call.
     *
     * @param program immutable compiled program
     * @param limits cooperative execution limits
     * @param capabilities host capabilities granted to the guest
     * @param cancellation cooperative cancellation signal linked to the run
     * @return complete evaluation outcome
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Blocking
    public static EvaluationResult<Map<String, Object>> run(@NotNull final Program program,
            @NotNull final ExecutionLimits limits,
            @NotNull final CapabilitySet capabilities,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(program, "program");
        Objects.requireNonNull(limits, "limits");
        Objects.requireNonNull(capabilities, "capabilities");
        Objects.requireNonNull(cancellation, "cancellation");
        try (Evaluator evaluator = Evaluator.builder()
                .limits(limits)
                .capabilities(capabilities)
                .rootName("<script>")
                .build()) {
            return evaluator.run(
                    program::execute,
                    Evaluator.Overrides.defaults().withCancellation(cancellation));
        }
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="confScriptReport"
    /**
     * Appends evaluator notices and the primary unsuccessful outcome to a diagnostics collector.
     *
     * <p>A diagnosed script failure contributes its original source-located diagnostic. Other host failures contribute
     * {@code AN0660}. Cooperative aborts retain their runtime code. Completion returns {@code true}, including when the
     * evaluator emitted non-fatal notices.
     *
     * @param result complete evaluator result
     * @param diagnostics open collector receiving outcome diagnostics
     * @return {@code true} exactly for a completed result
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if {@code diagnostics} is finished or joined
     */
    public static boolean report(@NotNull final EvaluationResult<?> result,
                                 @NotNull final Diagnostics diagnostics) {
        Objects.requireNonNull(result, "result");
        Objects.requireNonNull(diagnostics, "diagnostics");
        requireOpen(diagnostics);
        diagnostics.emitAll(result.notices().all());
        return switch (result) {
            case EvaluationResult.Completed<?> _ -> true;
            case EvaluationResult.Failed<?> failed when failed.failure() instanceof ScriptFailure scriptFailure -> {
                diagnostics.emit(scriptFailure.diagnostic);
                yield false;
            }
            case EvaluationResult.Aborted<?> _, EvaluationResult.Failed<?> _, EvaluationResult.Unresponsive<?> _ -> {
                final Diagnostic diagnostic = result.toDiagnostic();
                if (diagnostic != null) {
                    diagnostics.emit(diagnostic);
                }
                yield false;
            }
        };
    }
    // @end
    // @formatter:on

    /**
     * Reports whether a throwable is a source-diagnosed guest error.
     *
     * @param failure failure escaped from evaluator code
     * @return {@code true} only for the private guest-error transfer
     * @throws NullPointerException if {@code failure} is {@code null}
     */
    static boolean isGuestError(@NotNull final Throwable failure) {
        return Objects.requireNonNull(failure, "failure") instanceof ScriptFailure;
    }

    // @formatter:off
    // @start region="confScriptWire"
    /**
     * Decodes the ordered JSON wire representation used by isolated execution.
     *
     * <p>Only exact signed-long numbers, strings and booleans are accepted. Fractions, out-of-range numbers, nulls,
     * arrays and nested objects throw an exception naming the member.
     *
     * @param json ordered wire object
     * @return immutable ordered binding map
     * @throws NullPointerException if {@code json} is {@code null}
     * @throws IllegalArgumentException if a member is not a supported scalar
     */
    @NotNull
    public static @Unmodifiable Map<String, Object> bindings(@NotNull final JsonObject json) {
        Objects.requireNonNull(json, "json");
        final LinkedHashMap<String, Object> values = new LinkedHashMap<>();
        for (final Map.Entry<String, JsonValue> member : json.members().entrySet()) {
            final String name = member.getKey();
            final JsonValue value = member.getValue();
            final Object decoded;
            if (value instanceof final JsonNumber number) {
                try {
                    decoded = number.longValueExact();
                } catch (final ArithmeticException exception) {
                    throw invalidWireMember(name);
                }
            } else if (value instanceof final JsonString string) {
                decoded = string.value();
            } else if (value instanceof final JsonBoolean bool) {
                decoded = bool.value();
            } else {
                throw invalidWireMember(name);
            }
            values.put(name, decoded);
        }
        return Collections.unmodifiableMap(values);
    }

    /**
     * Encodes ordered script values for the isolated-task wire.
     *
     * @param values ordered integer, string and boolean values
     * @return immutable JSON object preserving member order
     * @throws NullPointerException if {@code values} is {@code null}
     * @throws IllegalArgumentException if a name is null or a value is not a supported scalar
     */
    @NotNull
    public static JsonObject toJson(@NotNull final Map<String, Object> values) {
        Objects.requireNonNull(values, "values");
        final JsonObject.Builder json = JsonObject.builder();
        for (final Map.Entry<String, Object> entry : values.entrySet()) {
            final String name = entry.getKey();
            if (name == null) {
                throw new IllegalArgumentException("JSON member name must not be null");
            }
            switch (entry.getValue()) {
                case Long number -> json.put(name, number.longValue());
                case String string -> json.put(name, string);
                case Boolean bool -> json.put(name, bool.booleanValue());
                case null, default -> throw invalidMapMember(name);
            }
        }
        return json.build();
    }
    // @end
    // @formatter:on

    /**
     * Formats values as one deterministic {@code name = value} line per entry.
     *
     * <p>Strings are unquoted. Integers use locale-independent decimal formatting and booleans use lower-case JSON
     * spellings. Encounter order is preserved.
     *
     * @param values ordered integer, string and boolean values
     * @return formatted text ending in a line feed for every entry
     * @throws NullPointerException if {@code values} is {@code null}
     * @throws IllegalArgumentException if a value is not a supported scalar
     */
    @NotNull
    public static String format(@NotNull final Map<String, Object> values) {
        Objects.requireNonNull(values, "values");
        final StringBuilder result = new StringBuilder();
        for (final Map.Entry<String, Object> entry : values.entrySet()) {
            result.append(entry.getKey())
                    .append(" = ")
                    .append(valueText(entry.getValue(), entry.getKey()))
                    .append('\n');
        }
        return result.toString();
    }

    /**
     * Creates a step-charging constant expression.
     *
     * @param value immutable script scalar
     * @param span exact source span
     * @param firstTokenIndex raw input index of the expression's first token
     * @return compiled constant node
     */
    @NotNull
    private static Node constantNode(@NotNull final Object value, @NotNull final Span span,
                                     final int firstTokenIndex) {
        return new Node((frame, context) -> {
            context.step();
            return value;
        }, span, firstTokenIndex);
    }

    /**
     * Forces a lazy global and passes strict bindings and functions through unchanged.
     *
     * @param value environment value, including {@code null}
     * @param context active execution context
     * @return forced or strict value, including {@code null}
     */
    @Nullable
    private static Object forceGlobal(@Nullable final Object value, @NotNull final ExecutionContext context) {
        if (value instanceof final Thunk<?> thunk) {
            return thunk.force(context);
        }
        return value;
    }

    /**
     * Implements the output built-in and converts a missing capability to a guest diagnostic.
     *
     * @param value argument value
     * @param span full call span
     * @param context active execution context
     * @return the unchanged argument
     */
    @Nullable
    private static Object print(@Nullable final Object value, @NotNull final Span span,
                                @NotNull final ExecutionContext context) {
        try {
            context.capabilities().require(GuestOutput.class).write(valueText(value, "print") + "\n", context);
            return value;
        } catch (final CapabilityDeniedException exception) {
            throw new ScriptFailure(exception.toDiagnostic(span));
        }
    }

    /**
     * Implements the bounded random built-in and converts guest mistakes to diagnostics.
     *
     * @param value bound argument
     * @param argumentSpan exact bound expression span
     * @param callSpan complete random call span
     * @param context active execution context
     * @return random signed-long value in the requested range
     */
    @NotNull
    private static Object random(@Nullable final Object value, @NotNull final Span argumentSpan,
                                 @NotNull final Span callSpan, @NotNull final ExecutionContext context) {
        if (!(value instanceof final Long number)) {
            throw failure(argumentSpan, "random expects an integer, found " + typeName(value));
        }
        final long bound = number.longValue();
        if (bound < 1 || bound > Integer.MAX_VALUE) {
            throw failure(argumentSpan, "random expects a bound from 1 to 2147483647, found " + bound);
        }
        try {
            return (long) context.capabilities().require(GuestRandom.class).nextInt((int) bound);
        } catch (final CapabilityDeniedException exception) {
            throw new ScriptFailure(exception.toDiagnostic(callSpan));
        }
    }

    /**
     * Requires an integer operand for one script operator.
     *
     * @param value evaluated operand
     * @param operator operator spelling
     * @param span offending operand span
     * @return primitive integer value
     */
    private static long requireInteger(@Nullable final Object value, @Nullable final String operator,
                                       @NotNull final Span span) {
        if (value instanceof final Long number) {
            return number.longValue();
        }
        throw failure(span, "`" + operator + "` expects integers, found " + typeName(value));
    }

    /**
     * Creates a stackless guest failure with one code-less diagnostic.
     *
     * @param span exact failure location
     * @param message stable user-facing message
     * @return stackless transfer exception
     */
    @NotNull
    private static ScriptFailure failure(@NotNull final Span span, @NotNull final String message) {
        return new ScriptFailure(Diagnostic.error(span, message));
    }

    /**
     * Names the closed set of script value types for diagnostics.
     *
     * @param value script value, including {@code null} after an internal failure
     * @return {@code integer}, {@code string}, {@code boolean} or {@code unknown}
     */
    @NotNull
    private static String typeName(@Nullable final Object value) {
        return switch (value) {
            case Long _ -> "integer";
            case String _ -> "string";
            case Boolean _ -> "boolean";
            case null, default -> "unknown";
        };
    }

    /**
     * Formats one supported script scalar without locale or quoting.
     *
     * @param value scalar value
     * @param name member or built-in name used by an invalid-value exception
     * @return deterministic scalar text
     * @throws IllegalArgumentException if {@code value} is not a supported scalar
     */
    @NotNull
    private static String valueText(@Nullable final Object value, @Nullable final String name) {
        return switch (value) {
            case Long number -> GuestText.formatLong(number.longValue());
            case String string -> string;
            case Boolean bool -> bool.toString();
            case null, default -> throw invalidMapMember(String.valueOf(name));
        };
    }

    /**
     * Copies and validates caller bindings while preserving encounter order.
     *
     * @param bindings caller map
     * @return immutable ordered copy
     * @throws IllegalArgumentException if a name is empty or reserved, or a value violates the binding contract
     */
    @NotNull
    private static Map<String, Object> copyBindings(@NotNull final Map<String, Object> bindings) {
        final LinkedHashMap<String, Object> copy = new LinkedHashMap<>();
        for (final Map.Entry<String, Object> entry : bindings.entrySet()) {
            final String name = entry.getKey();
            final Object value = entry.getValue();
            if (name == null || name.isEmpty()
                    || !(value instanceof Long || value instanceof String || value instanceof Boolean)) {
                throw new IllegalArgumentException(
                        "binding " + String.valueOf(name) + " must be an integer, a string or a boolean");
            }
            if (BUILT_INS.containsKey(name)) {
                throw new IllegalArgumentException("binding " + name + " must not shadow a built-in function");
            }
            copy.put(name, value);
        }
        return Collections.unmodifiableMap(copy);
    }

    /**
     * Copies a map into an unmodifiable insertion-ordered representation.
     *
     * @param <K> key type
     * @param <V> value type
     * @param values source map
     * @return immutable ordered copy
     */
    @NotNull
    private static <K, V> Map<K, V> immutableMap(@NotNull final Map<K, V> values) {
        return Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }

    /**
     * Creates the wire-decoding exception for one unsupported JSON member.
     *
     * @param name exact member name
     * @return new argument exception naming the member
     */
    @NotNull
    private static IllegalArgumentException invalidWireMember(@NotNull final String name) {
        return new IllegalArgumentException(
                "JSON member " + name + " must be an integer, a string or a boolean");
    }

    /**
     * Creates the map-encoding exception for one unsupported member value.
     *
     * @param name exact member name
     * @return new argument exception naming the member
     */
    @NotNull
    private static IllegalArgumentException invalidMapMember(@NotNull final String name) {
        return new IllegalArgumentException(
                "map member " + name + " must be an integer, a string or a boolean");
    }

    /**
     * Requires a diagnostics collector that can still receive reports.
     *
     * @param diagnostics collector to validate
     * @throws IllegalStateException if the collector is finished or joined
     */
    private static void requireOpen(@NotNull final Diagnostics diagnostics) {
        if (diagnostics.isFinished()) {
            throw new IllegalStateException("diagnostics is finished");
        }
        diagnostics.errorCount();
    }
}
