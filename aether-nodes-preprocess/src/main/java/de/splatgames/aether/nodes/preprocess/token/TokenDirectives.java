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

package de.splatgames.aether.nodes.preprocess.token;

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.preprocess.PreprocessCodes;
import de.splatgames.aether.nodes.preprocess.directive.Directive;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveLine;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveOutcome;
import de.splatgames.aether.nodes.preprocess.directive.TextualInclude;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.hygiene.HygieneMode;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Provides stateless handlers for common token-preprocessor directives.
 *
 * <p>The kit defines and removes object-like, function-like, and variadic macros; resolves quoted and angle-bracket
 * includes; records line remaps; emits explicit errors and warnings; and implements a pass-through pragma with a
 * configurable once word. Malformed source is always represented by a diagnostic outcome. Handler names remain
 * language-defined and come from each {@link DirectiveLine}.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=tokenDirectivesKit :
 * final TokenPreprocessor cpp = TokenPreprocessor.builder(VOCABULARY, LEXER)
 *         .identifiers(KindSet.of(KINDS.kind(Kind.IDENT)))
 *         .parentheses(new BracketPair(
 *                 KINDS.kind(Kind.L_PAREN), KINDS.kind(Kind.R_PAREN)))
 *         .operators(
 *                 KINDS.kind(Kind.HASH), KINDS.kind(Kind.HASH_HASH), KINDS.kind(Kind.COMMA))
 *         .stringize(StringizeRule.cStyle(KindSet.of(
 *                 KINDS.kind(Kind.STRING), KINDS.kind(Kind.CHAR))))
 *         .definedOperator("defined")
 *         .directives(TokenDirectiveSyntax.lineStart(KINDS.kind(Kind.HASH))
 *                 .withSpliceTrivia(KindSet.of(
 *                         KINDS.kind(Kind.SPLICE), KINDS.kind(Kind.BLOCK_COMMENT))))
 *         .directive("define", TokenDirectives.define(HygieneMode.NONE))
 *         .directive("undef", TokenDirectives.undefine())
 *         .directive("include", TokenDirectives.include(
 *                 KINDS.kind(Kind.STRING), KINDS.kind(Kind.LESS), KINDS.kind(Kind.GREATER)))
 *         .directive("line", TokenDirectives.line(
 *                 KINDS.kind(Kind.NUMBER), KINDS.kind(Kind.STRING)))
 *         .directive("error", TokenDirectives.error())
 *         .directive("warning", TokenDirectives.warning())
 *         .directive("pragma", TokenDirectives.pragma("once"))
 *         .conditionals(ConditionalKeywords.c(), integerConditionEvaluator())
 *         .includes(IncludeOptions.textual())
 *         .build();
 * return cpp;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Every returned handler is immutable, stateless, thread-safe, and reusable across engines and concurrent runs.
 * Factories that capture token kinds validate the kinds before constructing a handler and validate the registry again
 * at use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TokenPreprocessor.Builder#directive(String, Directive)
 */
public final class TokenDirectives {

    /**
     * Maximum explicit diagnostic message length before the omission marker.
     */
    private static final int MAX_MESSAGE_LENGTH = 4_096;
    /**
     * Maximum invalid line-number excerpt length.
     */
    private static final int MAX_TOKEN_LENGTH = 64;

    /**
     * One shared define handler for every frozen hygiene mode.
     */
    @NotNull private static final Map<HygieneMode, Directive<TokenDirectiveContext>> DEFINES = defineHandlers();
    /**
     * Shared macro-removal handler.
     */
    @NotNull private static final Directive<TokenDirectiveContext> UNDEFINE = TokenDirectives::handleUndefine;
    /**
     * Shared explicit-error handler.
     */
    @NotNull private static final Directive<TokenDirectiveContext> ERROR = TokenDirectives::handleError;
    /**
     * Shared explicit-warning handler.
     */
    @NotNull private static final Directive<TokenDirectiveContext> WARNING = TokenDirectives::handleWarning;

    /**
     * Prevents construction of the kit namespace.
     */
    private TokenDirectives() {
    }

    /**
     * Returns a macro-definition handler using one expansion hygiene mode.
     *
     * <p>An opening parenthesis starts a parameter list only when no trivia, including splice trivia, separates it from
     * the macro name. Named parameters are distinct identifier tokens; {@code ...} enables the engine's configured
     * variadic argument name. The remaining raw token range is installed as the body. Invalid macro operators retain
     * diagnostics emitted by the macro compiler.
     *
     * @param hygiene hygiene mode recorded on installed definitions
     * @return the shared handler for {@code hygiene}
     * @throws NullPointerException if {@code hygiene} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static Directive<TokenDirectiveContext> define(@NotNull final HygieneMode hygiene) {
        return Objects.requireNonNull(DEFINES.get(Objects.requireNonNull(hygiene, "hygiene")), "define handler");
    }

    /**
     * Returns the shared macro-removal handler.
     *
     * <p>The first identifier names the macro. Missing or malformed names report {@code AN0430}; extra significant
     * tokens report {@code AN0431} after the definition has been removed.
     *
     * @return the stateless undefine handler
     */
    @NotNull
    @Contract(pure = true)
    public static Directive<TokenDirectiveContext> undefine() {
        return UNDEFINE;
    }

    /**
     * Creates an include handler for quoted and angle-bracket resource forms.
     *
     * <p>A token of {@code stringKind} is accepted when its spelling is double quoted. A sequence beginning with
     * {@code less} ends at the first {@code greater}; its direct-source spelling is taken verbatim between the
     * delimiter spans, while a macro-expanded sequence reconstructs token spacing. Quoted requests resolve relative to
     * the current unit and angle requests resolve without an including-resource base.
     *
     * @param stringKind quoted resource token kind
     * @param less opening angle token kind
     * @param greater closing angle token kind
     * @return a new stateless include handler
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a kind is not significant, kinds repeat, or registries differ
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static Directive<TokenDirectiveContext> include(@NotNull final SyntaxKind stringKind,
            @NotNull final SyntaxKind less,
            @NotNull final SyntaxKind greater) {
        requireDistinctKinds("include", stringKind, less, greater);
        return (context, line) -> handleInclude(context, line, stringKind, less, greater);
    }

    /**
     * Creates a line-remapping handler.
     *
     * <p>The first raw token must be an ASCII decimal {@code numberKind} token in the range 1 through 2,147,483,647.
     * When it is not, the complete argument is macro-expanded once before the same check. An optional second token of
     * {@code stringKind} supplies a non-empty double-quoted presented name. Extra tokens report {@code AN0431} after
     * the remap is retained.
     *
     * @param numberKind decimal line-number token kind
     * @param stringKind quoted presented-name token kind
     * @return a new stateless line handler
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a kind is not significant, kinds repeat, or registries differ
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static Directive<TokenDirectiveContext> line(@NotNull final SyntaxKind numberKind,
            @NotNull final SyntaxKind stringKind) {
        requireDistinctKinds("line", numberKind, stringKind);
        return (context, line) -> handleLine(context, line, numberKind, stringKind);
    }

    /**
     * Returns the shared explicit-error handler.
     *
     * <p>The argument text becomes the {@code AN0434} message. An empty argument uses the directive name. Messages
     * longer than 4,096 UTF-16 units are cut at a code-point boundary and suffixed with {@code ...}.
     *
     * @return the stateless explicit-error handler
     */
    @NotNull
    @Contract(pure = true)
    public static Directive<TokenDirectiveContext> error() {
        return ERROR;
    }

    /**
     * Returns the shared explicit-warning handler.
     *
     * <p>The message rule matches {@link #error()}. A policy that promotes {@code AN0435} returns a failed outcome.
     *
     * @return the stateless explicit-warning handler
     */
    @NotNull
    @Contract(pure = true)
    public static Directive<TokenDirectiveContext> warning() {
        return WARNING;
    }

    /**
     * Creates a pragma handler with one resource-once word.
     *
     * <p>An exact first argument matching {@code onceWord} marks the current include resource once; extra tokens report
     * {@code AN0431}. Every other pragma, including an empty one, copies the complete directive line to token output.
     *
     * @param onceWord exact first-argument spelling that marks the current resource once
     * @return a new stateless pragma handler
     * @throws NullPointerException if {@code onceWord} is {@code null}
     * @throws IllegalArgumentException if {@code onceWord} is empty
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static Directive<TokenDirectiveContext> pragma(@NotNull final String onceWord) {
        Objects.requireNonNull(onceWord, "onceWord");
        if (onceWord.isEmpty()) {
            throw new IllegalArgumentException("onceWord must not be empty");
        }
        return (context, line) -> handlePragma(context, line, onceWord);
    }

    /**
     * Installs one token macro definition.
     *
     * @param context active token context
     * @param line recognized directive line
     * @param hygiene configured expansion hygiene
     * @return done or failed outcome
     */
    @NotNull
    @SuppressWarnings("ReferenceEquality")
    private static DirectiveOutcome handleDefine(@NotNull final TokenDirectiveContext context,
            @NotNull final DirectiveLine line,
            @NotNull final HygieneMode hygiene) {
        final TokenSlice arguments = context.argumentTokens(line);
        final int[] significant = arguments.significant();
        if (significant.length == 0) {
            return expects(context, line, "a macro name");
        }
        final TokenInput tokens = arguments.tokens();
        final int nameIndex = significant[0];
        if (!context.identifiers().contains(tokens.kind(nameIndex))) {
            return expects(context, line, "a macro name");
        }
        final String name = tokens.text(nameIndex);
        if (context.definedOperator() != null && context.definedOperator().equals(name)) {
            return expects(context, line, "a macro name other than " + context.definedOperator());
        }

        int bodyOrdinal = 1;
        List<String> parameters = List.of();
        boolean variadic = false;
        final boolean function = significant.length > 1
                && tokens.kind(significant[1]) == context.parentheses().open()
                && (tokens.flags(nameIndex) & TokenFlags.JOINT_WITH_NEXT) != 0;
        if (function) {
            final ParameterResult parsed = parameters(context, tokens, significant, line);
            if (parsed.failure != null) {
                return parsed.failure;
            }
            parameters = parsed.parameters;
            variadic = parsed.variadic;
            bodyOrdinal = parsed.bodyOrdinal;
        }

        final int bodyRaw = bodyOrdinal < significant.length
                ? significant[bodyOrdinal]
                : function ? significant[bodyOrdinal - 1] + 1 : nameIndex + 1;
        final int bodyEnd = bodyOrdinal < significant.length
                ? significant[significant.length - 1] + 1 : bodyRaw;
        final TokenSlice body = TokenSlice.of(tokens, bodyRaw, bodyEnd);
        final int definitionEnd = significant.length == 1
                ? tokens.end(nameIndex) : tokens.end(significant[significant.length - 1]);
        final Span definition = Span.of(
                tokens.unitId(nameIndex), tokens.start(nameIndex), definitionEnd);
        final MacroDefinition candidate = function
                ? new FunctionMacro(name, parameters, variadic, body, definition, hygiene)
                : new ObjectMacro(name, body, definition, hygiene);
        context.macros().define(candidate);
        if (context.macros().find(name) != candidate) {
            final ErrorReported proof = Objects.requireNonNull(
                    context.diagnostics().findErrorProof(), "macro definition proof");
            return new DirectiveOutcome.Failed(proof);
        }
        return DirectiveOutcome.done();
    }

    /**
     * Parses and removes one macro name.
     *
     * @param context active token context
     * @param line recognized directive line
     * @return done or failed outcome
     */
    @NotNull
    private static DirectiveOutcome handleUndefine(@NotNull final TokenDirectiveContext context,
            @NotNull final DirectiveLine line) {
        final TokenSlice arguments = context.argumentTokens(line);
        final int[] significant = arguments.significant();
        if (significant.length == 0
                || !context.identifiers().contains(arguments.tokens().kind(significant[0]))) {
            return expects(context, line, "a macro name");
        }
        final String name = arguments.tokens().text(significant[0]);
        if (context.definedOperator() != null && context.definedOperator().equals(name)) {
            return expects(context, line, "a macro name other than " + context.definedOperator());
        }
        context.macros().undefine(name);
        return significant.length > 1
                ? extra(context, line, arguments, significant, 1) : DirectiveOutcome.done();
    }

    /**
     * Resolves one quoted or angle-bracket include.
     *
     * @param context active token context
     * @param line recognized directive line
     * @param stringKind quoted token kind
     * @param less opening angle kind
     * @param greater closing angle kind
     * @return entry, completion, or failure
     */
    @NotNull
    private static DirectiveOutcome handleInclude(@NotNull final TokenDirectiveContext context,
            @NotNull final DirectiveLine line,
            @NotNull final SyntaxKind stringKind,
            @NotNull final SyntaxKind less,
            @NotNull final SyntaxKind greater) {
        requireContextRegistry(context, stringKind, less, greater);
        final TokenSlice raw = context.argumentTokens(line);
        IncludeParse parsed = parseInclude(raw, line, stringKind, less, greater, true);
        if (parsed == null) {
            final TokenSlice expanded = context.expand(raw, false);
            parsed = parseInclude(expanded, line, stringKind, less, greater, false);
        }
        if (parsed == null || parsed.request.isEmpty()) {
            return expects(context, line, "a resource name");
        }
        final ErrorReported extraProof = parsed.extraOrdinal < 0 ? null
                : reportExtra(context, line, parsed.extraSpan);
        final TextualInclude included = parsed.angle
                ? context.includes().includeWithoutBase(line, parsed.request)
                : context.includes().include(line, parsed.request, null);
        if (included instanceof final TextualInclude.Enter enter) {
            return new DirectiveOutcome.Enter(enter.unit());
        }
        if (included instanceof final TextualInclude.Failed failed) {
            return new DirectiveOutcome.Failed(failed.proof());
        }
        return extraProof != null ? new DirectiveOutcome.Failed(extraProof) : DirectiveOutcome.done();
    }

    /**
     * Parses and records one line remap.
     *
     * @param context active token context
     * @param line recognized directive line
     * @param numberKind line-number kind
     * @param stringKind presented-name kind
     * @return done or failed outcome
     */
    @NotNull
    private static DirectiveOutcome handleLine(@NotNull final TokenDirectiveContext context,
            @NotNull final DirectiveLine line,
            @NotNull final SyntaxKind numberKind,
            @NotNull final SyntaxKind stringKind) {
        requireContextRegistry(context, numberKind, stringKind);
        TokenSlice arguments = context.argumentTokens(line);
        int[] significant = arguments.significant();
        if (significant.length == 0) {
            return expects(context, line, "a line number");
        }
        if (arguments.tokens().kind(significant[0]) != numberKind) {
            arguments = context.expand(arguments, false);
            significant = arguments.significant();
        }
        if (significant.length == 0 || arguments.tokens().kind(significant[0]) != numberKind) {
            return expects(context, line, "a line number");
        }
        final TokenInput tokens = arguments.tokens();
        final int numberIndex = significant[0];
        final String text = tokens.text(numberIndex);
        final int number = positiveDecimal(text);
        if (number < 1) {
            final ErrorReported proof = context.diagnostics().error(
                    PreprocessCodes.INVALID_LINE_NUMBER, tokenSpan(tokens, numberIndex),
                    Arg.code("text", truncate(text, MAX_TOKEN_LENGTH)));
            return new DirectiveOutcome.Failed(proof);
        }
        String presentedName = null;
        if (significant.length > 1) {
            final int nameIndex = significant[1];
            final String nameText = tokens.text(nameIndex);
            if (tokens.kind(nameIndex) != stringKind || nameText.length() < 3
                    || nameText.charAt(0) != '"' || nameText.charAt(nameText.length() - 1) != '"') {
                return expects(context, line, "a line number and an optional quoted name");
            }
            presentedName = nameText.substring(1, nameText.length() - 1);
        }
        context.remapLines(line, number, presentedName);
        return significant.length > 2
                ? extra(context, line, arguments, significant, 2) : DirectiveOutcome.done();
    }

    /**
     * Reports one explicit error directive.
     *
     * @param context active token context
     * @param line recognized directive line
     * @return failed outcome
     */
    @NotNull
    private static DirectiveOutcome handleError(@NotNull final TokenDirectiveContext context,
            @NotNull final DirectiveLine line) {
        final String raw = line.argumentText().isEmpty() ? line.name() : line.argumentText();
        final ErrorReported proof = context.diagnostics().error(
                PreprocessCodes.ERROR_DIRECTIVE, line.line(),
                Arg.text("message", truncate(raw, MAX_MESSAGE_LENGTH)));
        return new DirectiveOutcome.Failed(proof);
    }

    /**
     * Reports one explicit warning directive.
     *
     * @param context active token context
     * @param line recognized directive line
     * @return done or promoted-warning failure
     */
    @NotNull
    private static DirectiveOutcome handleWarning(@NotNull final TokenDirectiveContext context,
            @NotNull final DirectiveLine line) {
        final String raw = line.argumentText().isEmpty() ? line.name() : line.argumentText();
        final ErrorReported proof = context.diagnostics().report(
                PreprocessCodes.WARNING_DIRECTIVE, line.line(),
                Arg.text("message", truncate(raw, MAX_MESSAGE_LENGTH)));
        return proof == null ? DirectiveOutcome.done() : new DirectiveOutcome.Failed(proof);
    }

    /**
     * Marks one resource once or passes an unrecognized pragma through.
     *
     * @param context active token context
     * @param line recognized directive line
     * @param onceWord configured once spelling
     * @return done, failure, or complete-line copy
     */
    @NotNull
    private static DirectiveOutcome handlePragma(@NotNull final TokenDirectiveContext context,
            @NotNull final DirectiveLine line,
            @NotNull final String onceWord) {
        final TokenSlice arguments = context.argumentTokens(line);
        final int[] significant = arguments.significant();
        if (significant.length == 0
                || !onceWord.equals(arguments.tokens().text(significant[0]))) {
            return new DirectiveOutcome.EmitCopy(line.line());
        }
        context.includes().markOnce();
        return significant.length > 1
                ? extra(context, line, arguments, significant, 1) : DirectiveOutcome.done();
    }

    /**
     * Parses a complete function-like parameter list.
     *
     * @param context active token context
     * @param tokens directive argument input
     * @param significant significant argument indices
     * @param line directive line
     * @return parameters, variadic flag, and first body ordinal, or a failed outcome
     */
    @NotNull
    private static ParameterResult parameters(@NotNull final TokenDirectiveContext context,
            @NotNull final TokenInput tokens,
            @NotNull final int[] significant,
            @NotNull final DirectiveLine line) {
        final ArrayList<String> parameters = new ArrayList<>();
        final HashMap<String, Span> seen = new HashMap<>();
        int ordinal = 2;
        if (ordinal < significant.length
                && tokens.kind(significant[ordinal]) == context.parentheses().close()) {
            return new ParameterResult(List.of(), false, ordinal + 1, null);
        }
        boolean expectParameter = true;
        boolean variadic = false;
        while (ordinal < significant.length) {
            final int index = significant[ordinal];
            final SyntaxKind kind = tokens.kind(index);
            final String text = tokens.text(index);
            if (expectParameter) {
                if ("...".equals(text)) {
                    variadic = true;
                    ordinal++;
                    if (ordinal >= significant.length
                            || tokens.kind(significant[ordinal]) != context.parentheses().close()) {
                        return ParameterResult.failed(expects(context, line, "a parameter list"));
                    }
                    return new ParameterResult(
                            List.copyOf(parameters), true, ordinal + 1, null);
                }
                if (!context.identifiers().contains(kind)) {
                    return ParameterResult.failed(expects(context, line, "a parameter list"));
                }
                final Span previous = seen.putIfAbsent(text, tokenSpan(tokens, index));
                if (previous != null) {
                    final ErrorReported proof = context.diagnostics().error(
                            PreprocessCodes.DUPLICATE_MACRO_PARAMETER,
                            tokenSpan(tokens, index), Arg.code("name", text));
                    return ParameterResult.failed(new DirectiveOutcome.Failed(proof));
                }
                parameters.add(text);
                expectParameter = false;
                ordinal++;
                continue;
            }
            if (kind == context.parentheses().close()) {
                return new ParameterResult(List.copyOf(parameters), variadic, ordinal + 1, null);
            }
            if (kind != context.comma()) {
                return ParameterResult.failed(expects(context, line, "a parameter list"));
            }
            expectParameter = true;
            ordinal++;
        }
        return ParameterResult.failed(expects(context, line, "a parameter list"));
    }

    /**
     * Parses one include form from significant tokens.
     *
     * @param slice direct or expanded argument slice
     * @param line source directive line
     * @param stringKind quoted token kind
     * @param less opening angle kind
     * @param greater closing angle kind
     * @param direct whether source offsets may be sliced verbatim
     * @return parsed include or {@code null}
     */
    @Nullable
    private static IncludeParse parseInclude(@NotNull final TokenSlice slice,
            @NotNull final DirectiveLine line,
            @NotNull final SyntaxKind stringKind,
            @NotNull final SyntaxKind less,
            @NotNull final SyntaxKind greater,
            final boolean direct) {
        final int[] significant = slice.significant();
        if (significant.length == 0) {
            return null;
        }
        final TokenInput tokens = slice.tokens();
        final int first = significant[0];
        final String firstText = tokens.text(first);
        if (tokens.kind(first) == stringKind && firstText.length() >= 2
                && firstText.charAt(0) == '"' && firstText.charAt(firstText.length() - 1) == '"') {
            final Span extraSpan = significant.length > 1
                    ? direct ? span(tokens, significant, 1, significant.length - 1) : line.argument()
                    : null;
            return new IncludeParse(firstText.substring(1, firstText.length() - 1), false,
                    significant.length > 1 ? 1 : -1, extraSpan);
        }
        if (tokens.kind(first) != less) {
            return null;
        }
        int close = 1;
        while (close < significant.length && tokens.kind(significant[close]) != greater) {
            close++;
        }
        if (close >= significant.length) {
            return null;
        }
        final String request;
        if (direct && tokens.unitId(first) == line.unit().index()) {
            request = line.unit().text().slice(
                    /* start= */ tokens.end(first),
                    /* end= */ tokens.start(significant[close]));
        } else {
            request = join(tokens, significant, 1, close);
        }
        final Span extraSpan = close + 1 < significant.length
                ? direct ? span(tokens, significant, close + 1, significant.length - 1) : line.argument()
                : null;
        return new IncludeParse(request, true, close + 1 < significant.length ? close + 1 : -1, extraSpan);
    }

    /**
     * Reconstructs a significant token range using token adjacency flags.
     *
     * @param tokens token input
     * @param significant significant indices
     * @param from inclusive ordinal
     * @param to exclusive ordinal
     * @return reconstructed spelling
     */
    @NotNull
    private static String join(@NotNull final TokenInput tokens,
            @NotNull final int[] significant,
            final int from,
            final int to) {
        final StringBuilder result = new StringBuilder();
        for (int ordinal = from; ordinal < to; ordinal++) {
            if (ordinal > from
                    && (tokens.flags(significant[ordinal - 1]) & TokenFlags.JOINT_WITH_NEXT) == 0) {
                result.append(' ');
            }
            result.append(tokens.text(significant[ordinal]));
        }
        return result.toString();
    }

    /**
     * Reports the standard malformed-argument diagnostic.
     *
     * @param context active token context
     * @param line malformed line
     * @param expected expected grammar phrase
     * @return failed outcome
     */
    @NotNull
    private static DirectiveOutcome expects(@NotNull final TokenDirectiveContext context,
            @NotNull final DirectiveLine line,
            @NotNull final String expected) {
        final Span anchor = line.argument().length() == 0 ? line.nameSpan() : line.argument();
        final ErrorReported proof = context.diagnostics().error(
                PreprocessCodes.DIRECTIVE_EXPECTS, anchor,
                Arg.keyword("directive", line.name()), Arg.text("expected", expected));
        return new DirectiveOutcome.Failed(proof);
    }

    /**
     * Reports extra significant argument tokens.
     *
     * @param context active token context
     * @param line directive line
     * @param slice containing token slice
     * @param significant significant indices
     * @param from first extra ordinal
     * @return done or promoted-warning failure
     */
    @NotNull
    private static DirectiveOutcome extra(@NotNull final TokenDirectiveContext context,
            @NotNull final DirectiveLine line,
            @NotNull final TokenSlice slice,
            @NotNull final int[] significant,
            final int from) {
        final Span anchor = span(slice.tokens(), significant, from, significant.length - 1);
        final ErrorReported proof = reportExtra(context, line, anchor);
        return proof == null ? DirectiveOutcome.done() : new DirectiveOutcome.Failed(proof);
    }

    /**
     * Emits the extra-text warning at one span.
     *
     * @param context active token context
     * @param line directive line
     * @param anchor extra-token range
     * @return proof when promoted, or {@code null}
     */
    @Nullable
    private static ErrorReported reportExtra(@NotNull final TokenDirectiveContext context,
            @NotNull final DirectiveLine line,
            @Nullable final Span anchor) {
        return context.diagnostics().report(
                PreprocessCodes.EXTRA_DIRECTIVE_TEXT,
                anchor == null ? line.argument() : anchor,
                Arg.keyword("directive", line.name()));
    }

    /**
     * Parses a positive ASCII decimal without overflow.
     *
     * @param text exact token spelling
     * @return value, or {@code -1}
     */
    private static int positiveDecimal(@NotNull final String text) {
        if (text.isEmpty()) {
            return -1;
        }
        int value = 0;
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            if (character < '0' || character > '9') {
                return -1;
            }
            final int digit = character - '0';
            if (value > (Integer.MAX_VALUE - digit) / 10) {
                return -1;
            }
            value = value * 10 + digit;
        }
        return value;
    }

    /**
     * Truncates text at a code-point boundary and appends an omission marker.
     *
     * @param text complete text
     * @param maximum maximum UTF-16 units before the marker
     * @return original or bounded text
     */
    @NotNull
    private static String truncate(@NotNull final String text, final int maximum) {
        if (text.length() <= maximum) {
            return text;
        }
        final int end = Character.isHighSurrogate(text.charAt(maximum - 1)) ? maximum - 1 : maximum;
        return text.substring(0, end) + "...";
    }

    /**
     * Returns one token span.
     *
     * @param tokens token input
     * @param index token index
     * @return live source span
     */
    @NotNull
    private static Span tokenSpan(@NotNull final TokenInput tokens, final int index) {
        return Span.of(tokens.unitId(index), tokens.start(index), tokens.end(index));
    }

    /**
     * Returns a range from two significant ordinals, falling back to the first token for mixed units.
     *
     * @param tokens token input
     * @param significant significant indices
     * @param from first ordinal
     * @param to last ordinal
     * @return representative span
     */
    @NotNull
    private static Span span(@NotNull final TokenInput tokens,
            @NotNull final int[] significant,
            final int from,
            final int to) {
        final int first = significant[from];
        final int last = significant[to];
        if (tokens.unitId(first) == tokens.unitId(last) && tokens.start(first) <= tokens.end(last)) {
            return Span.of(tokens.unitId(first), tokens.start(first), tokens.end(last));
        }
        return tokenSpan(tokens, first);
    }

    /**
     * Validates significant distinct kinds from one registry.
     *
     * @param use factory name
     * @param kinds configured kinds
     * @throws NullPointerException if a kind is {@code null}
     * @throws IllegalArgumentException if a kind is invalid, repeats, or belongs to another registry
     */
    private static void requireDistinctKinds(@NotNull final String use,
            @NotNull final SyntaxKind... kinds) {
        final SyntaxKind first = Objects.requireNonNull(kinds[0], "kind");
        final java.util.HashSet<SyntaxKind> seen = new java.util.HashSet<>();
        for (final SyntaxKind kind : kinds) {
            Objects.requireNonNull(kind, "kind");
            if (!kind.isToken() || kind.isTrivia() || kind.isEof()) {
                throw new IllegalArgumentException(use + " kind must be a significant non-EOF token: " + kind);
            }
            if (kind.registry() != first.registry()) {
                throw new IllegalArgumentException(use + " kinds belong to different registries");
            }
            if (!seen.add(kind)) {
                throw new IllegalArgumentException(use + " kinds must be distinct");
            }
        }
    }

    /**
     * Verifies a handler's captured kinds against its engine vocabulary.
     *
     * @param context active context
     * @param kinds captured kinds
     * @throws IllegalArgumentException if a kind belongs to another registry
     */
    private static void requireContextRegistry(@NotNull final TokenDirectiveContext context,
            @NotNull final SyntaxKind... kinds) {
        for (final SyntaxKind kind : kinds) {
            if (kind.registry() != context.vocabulary().registry()) {
                throw new IllegalArgumentException("directive kind belongs to another vocabulary: " + kind);
            }
        }
    }

    /**
     * Creates cached define handlers for the frozen hygiene enumeration.
     *
     * @return immutable handler map
     */
    @NotNull
    private static Map<HygieneMode, Directive<TokenDirectiveContext>> defineHandlers() {
        final EnumMap<HygieneMode, Directive<TokenDirectiveContext>> result = new EnumMap<>(HygieneMode.class);
        for (final HygieneMode mode : HygieneMode.values()) {
            result.put(mode, (context, line) -> handleDefine(context, line, mode));
        }
        return Map.copyOf(result);
    }

    /**
     * Stores a parsed parameter list.
     *
     * @param parameters distinct names
     * @param variadic whether trailing arguments are accepted
     * @param bodyOrdinal first body significant ordinal
     * @param failure failed outcome, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ParameterResult(@NotNull List<String> parameters,
            boolean variadic,
            int bodyOrdinal,
            @Nullable DirectiveOutcome failure) {

        /**
         * Creates a failed parameter parse.
         *
         * @param failure failed directive outcome
         * @return failed parameter result
         */
        @NotNull
        private static ParameterResult failed(@NotNull final DirectiveOutcome failure) {
            return new ParameterResult(List.of(), false, -1, failure);
        }
    }

    /**
     * Stores one parsed include request.
     *
     * @param request resolver request
     * @param angle whether the angle form omits a relative base
     * @param extraOrdinal first extra ordinal, or {@code -1}
     * @param extraSpan extra-token span, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record IncludeParse(@NotNull String request,
            boolean angle,
            int extraOrdinal,
            @Nullable Span extraSpan) {
    }
}
