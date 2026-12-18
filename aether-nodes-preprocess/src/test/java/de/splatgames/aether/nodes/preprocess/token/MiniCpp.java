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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.BracketPair;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.lex.LexCodes;
import de.splatgames.aether.nodes.lex.LexContext;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.preprocess.MacroResult;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.directive.ConditionalKeywords;
import de.splatgames.aether.nodes.preprocess.include.IncludeOptions;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.hygiene.HygieneMode;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Supplies a compact preprocessing-token vocabulary and lexer for token-engine tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class MiniCpp {

    /**
     * Enum-to-kind binding used by every fixture token.
     */
    @NotNull
    public static final EnumKinds<Kind> KINDS = EnumKinds.of(Kind.class);

    /**
     * Vocabulary with all three bracket families.
     */
    @NotNull
    public static final Vocabulary VOCABULARY = KINDS.vocabulary();

    /**
     * Stateless lexer used by the fixture.
     */
    @NotNull
    public static final Lexer LEXER = Lexer.of(KINDS, MiniCpp::next);

    /**
     * Complete C-like integer-condition operator and literal classification.
     */
    @NotNull
    public static final IntegerConditionEvaluator.OperatorKinds OPERATORS = operatorKinds();

    /**
     * Punctuators ordered longest first.
     */
    private static final String @NotNull [] PUNCTUATORS = {
        "...", "##", "++", "--", "->", "<=", "<<", ">=", ">>", "==", "!=", "&&", "||",
        "#", "(", ")", "[", "]", "{", "}", ",", ";", ":", "?", "!", "~", "+", "-", "*",
        "/", "%", "<", ">", "=", "&", "|", "^", "."
    };

    /**
     * Punctuator declarations parallel to {@link #PUNCTUATORS}.
     */
    private static final Kind @NotNull [] PUNCTUATOR_KINDS = {
        Kind.ELLIPSIS, Kind.HASH_HASH, Kind.PLUS_PLUS, Kind.MINUS_MINUS, Kind.ARROW, Kind.LESS_EQUAL,
        Kind.SHIFT_LEFT, Kind.GREATER_EQUAL, Kind.SHIFT_RIGHT, Kind.EQUAL_EQUAL, Kind.NOT_EQUAL, Kind.AND_AND,
        Kind.OR_OR, Kind.HASH, Kind.L_PAREN, Kind.R_PAREN, Kind.L_BRACKET, Kind.R_BRACKET, Kind.L_BRACE,
        Kind.R_BRACE, Kind.COMMA, Kind.SEMICOLON, Kind.COLON, Kind.QUESTION, Kind.BANG, Kind.TILDE, Kind.PLUS,
        Kind.MINUS, Kind.STAR, Kind.SLASH, Kind.PERCENT, Kind.LESS, Kind.GREATER, Kind.EQUAL, Kind.AMP,
        Kind.PIPE, Kind.CARET, Kind.DOT
    };

    /**
     * Prevents construction of the fixture holder.
     */
    private MiniCpp() {
    }

    /**
     * Tokenizes one standalone source string.
     *
     * @param text the complete source text
     * @return the immutable lossless token buffer
     */
    @NotNull
    public static TokenBuffer tokens(@NotNull final String text) {
        return Tokenizer.tokenize(SourceText.of("<test>", text), VOCABULARY, LEXER);
    }

    /**
     * Tokenizes one source unit in its existing map.
     *
     * @param unit the live source unit
     * @return the immutable lossless token buffer
     */
    @NotNull
    public static TokenBuffer tokens(@NotNull final SourceUnit unit) {
        return Tokenizer.tokenize(unit, VOCABULARY, LEXER);
    }

    /**
     * Creates the complete C-like token-engine fixture.
     *
     * @return a new configured engine
     */
    @NotNull
    public static TokenPreprocessor engine() {
        return baseBuilder().build();
    }

    /**
     * Creates a builder with token directives, conditionals, includes, and the common directive kit configured.
     *
     * @return a new mutable directive-capable builder
     */
    @NotNull
    public static TokenPreprocessor.Builder directiveBuilder() {
        return baseBuilder()
                .directives(TokenDirectiveSyntax.lineStart(KINDS.kind(Kind.HASH))
                        .withSpliceTrivia(KindSet.of(
                                KINDS.kind(Kind.SPLICE), KINDS.kind(Kind.BLOCK_COMMENT))))
                .directive("define", TokenDirectives.define(HygieneMode.NONE))
                .directive("undef", TokenDirectives.undefine())
                .directive("include", TokenDirectives.include(
                        KINDS.kind(Kind.STRING), KINDS.kind(Kind.LESS), KINDS.kind(Kind.GREATER)))
                .directive("line", TokenDirectives.line(
                        KINDS.kind(Kind.NUMBER), KINDS.kind(Kind.STRING)))
                .directive("error", TokenDirectives.error())
                .directive("warning", TokenDirectives.warning())
                .directive("pragma", TokenDirectives.pragma("once"))
                .conditionals(
                        ConditionalKeywords.c(),
                        IntegerConditionEvaluator.of(
                                IntegerConditionEvaluator.IdentifierPolicy.ZERO, OPERATORS))
                .macro(ProceduralMacro.objectLike("__LINE__", (invocation, output) -> {
                    output.synthesized(
                            KINDS.kind(Kind.NUMBER), Integer.toString(invocation.presumedLine()));
                    return MacroResult.expanded();
                }))
                .includes(IncludeOptions.textual());
    }

    /**
     * Runs one directive-capable fixture with in-memory include resources.
     *
     * @param builder configured builder, retained for caller reuse
     * @param source root source text
     * @param files absolute in-memory resource paths and contents
     * @return root, diagnostics, and expanded output
     */
    @NotNull
    public static Run run(@NotNull final TokenPreprocessor.Builder builder,
            @NotNull final String source,
            @NotNull final Map<String, String> files) {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(
                SourceText.of("main.c", source), ResourceId.parse("mem:/main.c"));
        final Diagnostics diagnostics = Diagnostics.create();
        final PreprocessRequest request = PreprocessRequest.of(root, diagnostics)
                .withResolver(ResourceResolvers.inMemory(files));
        final ExpandedTokens output = builder.build().run(request);
        return new Run(root, diagnostics, output);
    }

    /**
     * Creates the common directive-free builder shared by fixture variants.
     *
     * @return a new mutable token-engine builder
     */
    @NotNull
    private static TokenPreprocessor.Builder baseBuilder() {
        return TokenPreprocessor.builder(VOCABULARY, LEXER)
                .identifiers(KindSet.of(KINDS.kind(Kind.IDENT)))
                .parentheses(new BracketPair(KINDS.kind(Kind.L_PAREN), KINDS.kind(Kind.R_PAREN)))
                .operators(KINDS.kind(Kind.HASH), KINDS.kind(Kind.HASH_HASH), KINDS.kind(Kind.COMMA))
                .stringize(StringizeRule.cStyle(KindSet.of(KINDS.kind(Kind.STRING), KINDS.kind(Kind.CHAR))))
                .variadicOptional("__VA_OPT__")
                .definedOperator("defined");
    }

    /**
     * Parses compact macro declarations whose body buffers are foreign to a run map.
     *
     * @param definitions declarations in {@code NAME body}, {@code NAME(p) body}, or variadic form
     * @return immutable sorted macro table
     */
    @NotNull
    public static MacroTable table(@NotNull final String... definitions) {
        final ArrayList<MacroDefinition> macros = new ArrayList<>(definitions.length);
        for (final String definition : definitions) {
            macros.add(parseDefinition(definition, null));
        }
        return MacroTable.of(macros);
    }

    /**
     * Parses compact macro declarations whose body buffers are live in one source map.
     *
     * @param sources target source map
     * @param definitions declarations in {@code NAME body}, {@code NAME(p) body}, or variadic form
     * @return immutable sorted macro table
     */
    @NotNull
    public static MacroTable tableIn(@NotNull final SourceMap sources,
            @NotNull final String... definitions) {
        final ArrayList<MacroDefinition> macros = new ArrayList<>(definitions.length);
        for (final String definition : definitions) {
            macros.add(parseDefinition(definition, sources));
        }
        return MacroTable.of(macros);
    }

    /**
     * Runs the complete fixture over one root string.
     *
     * @param source root text
     * @param table predefined macro table
     * @return root, diagnostics, and output
     */
    @NotNull
    public static Run run(@NotNull final String source, @NotNull final MacroTable table) {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", source));
        final Diagnostics diagnostics = Diagnostics.create();
        final ExpandedTokens output = engine().run(PreprocessRequest.of(root, diagnostics), table);
        return new Run(root, diagnostics, output);
    }

    /**
     * Joins non-EOF output spellings by one space.
     *
     * @param tokens expanded output
     * @return normalized token spellings
     */
    @NotNull
    public static String spellings(@NotNull final ExpandedTokens tokens) {
        final StringBuilder result = new StringBuilder();
        for (int index = 0; index < tokens.size() - 1; index++) {
            if (index > 0) {
                result.append(' ');
            }
            result.append(tokens.text(index));
        }
        return result.toString();
    }

    /**
     * Returns emitted diagnostic ids in order.
     *
     * @param diagnostics source diagnostic collector
     * @return immutable code-id list
     */
    @NotNull
    public static List<String> codes(@NotNull final Diagnostics diagnostics) {
        return diagnostics.snapshot().all().stream()
                .map(Diagnostic::code)
                .map(code -> code == null ? "" : code.id())
                .toList();
    }

    /**
     * Builds the fixed integer-condition operator map without depending on map iteration order.
     *
     * @return immutable operator and literal classification
     */
    @NotNull
    private static IntegerConditionEvaluator.OperatorKinds operatorKinds() {
        final Map<String, SyntaxKind> operators = Map.ofEntries(
                Map.entry("(", KINDS.kind(Kind.L_PAREN)),
                Map.entry(")", KINDS.kind(Kind.R_PAREN)),
                Map.entry("!", KINDS.kind(Kind.BANG)),
                Map.entry("~", KINDS.kind(Kind.TILDE)),
                Map.entry("+", KINDS.kind(Kind.PLUS)),
                Map.entry("-", KINDS.kind(Kind.MINUS)),
                Map.entry("*", KINDS.kind(Kind.STAR)),
                Map.entry("/", KINDS.kind(Kind.SLASH)),
                Map.entry("%", KINDS.kind(Kind.PERCENT)),
                Map.entry("<<", KINDS.kind(Kind.SHIFT_LEFT)),
                Map.entry(">>", KINDS.kind(Kind.SHIFT_RIGHT)),
                Map.entry("<", KINDS.kind(Kind.LESS)),
                Map.entry(">", KINDS.kind(Kind.GREATER)),
                Map.entry("<=", KINDS.kind(Kind.LESS_EQUAL)),
                Map.entry(">=", KINDS.kind(Kind.GREATER_EQUAL)),
                Map.entry("==", KINDS.kind(Kind.EQUAL_EQUAL)),
                Map.entry("!=", KINDS.kind(Kind.NOT_EQUAL)),
                Map.entry("&", KINDS.kind(Kind.AMP)),
                Map.entry("^", KINDS.kind(Kind.CARET)),
                Map.entry("|", KINDS.kind(Kind.PIPE)),
                Map.entry("&&", KINDS.kind(Kind.AND_AND)),
                Map.entry("||", KINDS.kind(Kind.OR_OR)),
                Map.entry("?", KINDS.kind(Kind.QUESTION)),
                Map.entry(":", KINDS.kind(Kind.COLON)));
        return new IntegerConditionEvaluator.OperatorKinds(
                operators,
                KindSet.of(KINDS.kind(Kind.NUMBER)),
                KindSet.of(KINDS.kind(Kind.CHAR)));
    }

    /**
     * Parses one compact declaration.
     *
     * @param declaration complete declaration
     * @param sources target source map, or {@code null} for a foreign body
     * @return immutable macro definition
     */
    @NotNull
    private static MacroDefinition parseDefinition(@NotNull final String declaration,
            @Nullable final SourceMap sources) {
        final int firstSpace = firstWhitespace(declaration, 0);
        final int open = declaration.indexOf('(');
        final boolean function = open >= 0 && (firstSpace < 0 || open < firstSpace);
        final String name;
        final List<String> parameters;
        final boolean variadic;
        final int bodyStart;
        if (function) {
            final int close = declaration.indexOf(')', open + 1);
            if (close < 0) {
                throw new IllegalArgumentException("missing ')' in fixture definition: " + declaration);
            }
            name = declaration.substring(0, open);
            final String parameterText = declaration.substring(open + 1, close).trim();
            final ArrayList<String> parsed = new ArrayList<>();
            boolean hasVariadic = false;
            if (!parameterText.isEmpty()) {
                for (final String part : parameterText.split(",", -1)) {
                    final String parameter = part.trim();
                    if (parameter.equals("...")) {
                        hasVariadic = true;
                    } else {
                        parsed.add(parameter);
                    }
                }
            }
            parameters = List.copyOf(parsed);
            variadic = hasVariadic;
            bodyStart = skipWhitespace(declaration, close + 1);
        } else {
            if (firstSpace < 0) {
                name = declaration;
                bodyStart = declaration.length();
            } else {
                name = declaration.substring(0, firstSpace);
                bodyStart = skipWhitespace(declaration, firstSpace);
            }
            parameters = List.of();
            variadic = false;
        }
        final String bodyText = declaration.substring(bodyStart);
        final TokenBuffer buffer;
        if (sources == null) {
            buffer = tokens(bodyText);
        } else {
            final SourceUnit unit = sources.addSynthetic(
                    SourceText.of("<body of " + name + '>', bodyText),
                    "fixture body of " + name, null);
            buffer = tokens(unit);
        }
        final TokenSlice body = TokenSlice.of(buffer, 0, buffer.size() - 1);
        return function
                ? FunctionMacro.of(name, parameters, variadic, body)
                : ObjectMacro.of(name, body);
    }

    /**
     * Finds the next horizontal or vertical whitespace unit.
     *
     * @param value searched text
     * @param from inclusive start
     * @return whitespace offset, or {@code -1}
     */
    private static int firstWhitespace(@NotNull final String value, final int from) {
        for (int index = from; index < value.length(); index++) {
            if (Character.isWhitespace(value.charAt(index))) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Skips whitespace from one offset.
     *
     * @param value searched text
     * @param from inclusive start
     * @return first non-whitespace offset or the text length
     */
    private static int skipWhitespace(@NotNull final String value, final int from) {
        int index = from;
        while (index < value.length() && Character.isWhitespace(value.charAt(index))) {
            index++;
        }
        return index;
    }

    /**
     * Holds one fixture run.
     *
     * @param root root source unit
     * @param diagnostics request diagnostics
     * @param output expanded output
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Run(@NotNull SourceUnit root,
            @NotNull Diagnostics diagnostics,
            @NotNull ExpandedTokens output) {
    }

    /**
     * Scans one preprocessing token.
     *
     * @param cx the callback-scoped lexical cursor
     * @return the consumed token declaration
     */
    @NotNull
    private static Kind next(@NotNull final LexContext cx) {
        final int first = cx.peek();
        if (first == ' ' || first == '\t' || first == '\f') {
            do {
                cx.advance();
            } while (cx.peek() == ' ' || cx.peek() == '\t' || cx.peek() == '\f');
            return Kind.WHITESPACE;
        }
        if (first == '\\' && (cx.peek(1) == '\r' || cx.peek(1) == '\n')) {
            cx.advance();
            final int terminator = cx.advance();
            if (terminator == '\r' && cx.peek() == '\n') {
                cx.advance();
            }
            return Kind.SPLICE;
        }
        if (first == '\r' || first == '\n') {
            cx.advance();
            if (first == '\r' && cx.peek() == '\n') {
                cx.advance();
            }
            return Kind.NEWLINE;
        }
        if (cx.lookingAt("//")) {
            cx.advance(2);
            while (!cx.atEnd() && cx.peek() != '\r' && cx.peek() != '\n') {
                cx.advance();
            }
            return Kind.LINE_COMMENT;
        }
        if (cx.lookingAt("/*")) {
            cx.advance(2);
            if (!cx.eatThrough("*/")) {
                cx.flag(TokenFlags.UNTERMINATED);
                cx.error(LexCodes.UNTERMINATED,
                        LexCodes.UNTERMINATED.template().bind(Arg.text("construct", "block comment")));
            }
            return Kind.BLOCK_COMMENT;
        }
        if (first == 'u' && cx.peek(1) == '8' && cx.peek(2) == '\'') {
            cx.advance(2);
            return scanQuoted(cx, Kind.CHAR);
        }
        if ((first == 'L' || first == 'u' || first == 'U') && cx.peek(1) == '\'') {
            cx.advance();
            return scanQuoted(cx, Kind.CHAR);
        }
        if (isIdentifierStart(first)) {
            cx.advance();
            while (isIdentifierPart(cx.peek())) {
                cx.advance();
            }
            return Kind.IDENT;
        }
        if (isNumberStart(cx)) {
            scanNumber(cx);
            return Kind.NUMBER;
        }
        if (first == '"' || first == '\'') {
            return scanQuoted(cx, first == '"' ? Kind.STRING : Kind.CHAR);
        }
        for (int index = 0; index < PUNCTUATORS.length; index++) {
            final String spelling = PUNCTUATORS[index];
            if (cx.lookingAt(spelling)) {
                cx.advance(spelling.length());
                return PUNCTUATOR_KINDS[index];
            }
        }
        cx.advanceCodePoint();
        return Kind.OTHER;
    }

    /**
     * Reports whether the cursor starts a preprocessing number.
     *
     * @param cx the active lexical cursor
     * @return {@code true} for a digit or a dot followed by a digit
     */
    private static boolean isNumberStart(@NotNull final LexContext cx) {
        return Character.isDigit(cx.peek()) || cx.peek() == '.' && Character.isDigit(cx.peek(1));
    }

    /**
     * Consumes a C preprocessing number, including exponent-sign pairs.
     *
     * @param cx the active lexical cursor
     */
    private static void scanNumber(@NotNull final LexContext cx) {
        int previous = -1;
        while (!cx.atEnd()) {
            final int current = cx.peek();
            if (isIdentifierPart(current) || Character.isDigit(current) || current == '.') {
                previous = current;
                cx.advance();
            } else if ((current == '+' || current == '-')
                    && (previous == 'e' || previous == 'E' || previous == 'p' || previous == 'P')) {
                previous = current;
                cx.advance();
            } else {
                return;
            }
        }
    }

    /**
     * Consumes a quoted token with backslash escapes and reports a missing closer.
     *
     * @param cx the active lexical cursor
     * @param kind the string or character declaration
     * @return {@code kind}
     */
    @NotNull
    private static Kind scanQuoted(@NotNull final LexContext cx, @NotNull final Kind kind) {
        final int quote = cx.advance();
        boolean escaped = false;
        while (!cx.atEnd()) {
            final int current = cx.peek();
            if (current == '\r' || current == '\n') {
                break;
            }
            cx.advance();
            if (escaped) {
                escaped = false;
            } else if (current == '\\') {
                escaped = true;
            } else if (current == quote) {
                return kind;
            }
        }
        cx.flag(TokenFlags.UNTERMINATED);
        cx.error(LexCodes.UNTERMINATED,
                LexCodes.UNTERMINATED.template().bind(Arg.text("construct", "quoted token")));
        return kind;
    }

    /**
     * Reports whether a code unit begins an ASCII identifier.
     *
     * @param value the unsigned UTF-16 unit or {@code -1}
     * @return {@code true} for letters or underscore
     */
    private static boolean isIdentifierStart(final int value) {
        return value == '_' || value >= 'a' && value <= 'z' || value >= 'A' && value <= 'Z';
    }

    /**
     * Reports whether a code unit continues an ASCII identifier.
     *
     * @param value the unsigned UTF-16 unit or {@code -1}
     * @return {@code true} for letters, digits, or underscore
     */
    private static boolean isIdentifierPart(final int value) {
        return isIdentifierStart(value) || value >= '0' && value <= '9';
    }

    /**
     * Declares fixture token and node kinds.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    public enum Kind implements KindDeclaration {

        /**
         * Identifier.
         */
        IDENT(KindSpec.token()),
        /**
         * Preprocessing number.
         */
        NUMBER(KindSpec.token()),
        /**
         * String literal.
         */
        STRING(KindSpec.token()),
        /**
         * Character literal.
         */
        CHAR(KindSpec.token()),
        /**
         * Stringize operator.
         */
        HASH(KindSpec.fixed("#")),
        /**
         * Paste operator.
         */
        HASH_HASH(KindSpec.fixed("##")),
        /**
         * Opening parenthesis.
         */
        L_PAREN(KindSpec.fixed("(")),
        /**
         * Closing parenthesis.
         */
        R_PAREN(KindSpec.fixed(")")),
        /**
         * Opening bracket.
         */
        L_BRACKET(KindSpec.fixed("[")),
        /**
         * Closing bracket.
         */
        R_BRACKET(KindSpec.fixed("]")),
        /**
         * Opening brace.
         */
        L_BRACE(KindSpec.fixed("{")),
        /**
         * Closing brace.
         */
        R_BRACE(KindSpec.fixed("}")),
        /**
         * Comma.
         */
        COMMA(KindSpec.fixed(",")),
        /**
         * Semicolon.
         */
        SEMICOLON(KindSpec.fixed(";")),
        /**
         * Colon.
         */
        COLON(KindSpec.fixed(":")),
        /**
         * Question mark.
         */
        QUESTION(KindSpec.fixed("?")),
        /**
         * Exclamation mark.
         */
        BANG(KindSpec.fixed("!")),
        /**
         * Tilde.
         */
        TILDE(KindSpec.fixed("~")),
        /**
         * Plus.
         */
        PLUS(KindSpec.fixed("+")),
        /**
         * Increment.
         */
        PLUS_PLUS(KindSpec.fixed("++")),
        /**
         * Minus.
         */
        MINUS(KindSpec.fixed("-")),
        /**
         * Decrement.
         */
        MINUS_MINUS(KindSpec.fixed("--")),
        /**
         * Arrow.
         */
        ARROW(KindSpec.fixed("->")),
        /**
         * Star.
         */
        STAR(KindSpec.fixed("*")),
        /**
         * Slash.
         */
        SLASH(KindSpec.fixed("/")),
        /**
         * Percent.
         */
        PERCENT(KindSpec.fixed("%")),
        /**
         * Less-than.
         */
        LESS(KindSpec.fixed("<")),
        /**
         * Less-or-equal.
         */
        LESS_EQUAL(KindSpec.fixed("<=")),
        /**
         * Left shift.
         */
        SHIFT_LEFT(KindSpec.fixed("<<")),
        /**
         * Greater-than.
         */
        GREATER(KindSpec.fixed(">")),
        /**
         * Greater-or-equal.
         */
        GREATER_EQUAL(KindSpec.fixed(">=")),
        /**
         * Right shift.
         */
        SHIFT_RIGHT(KindSpec.fixed(">>")),
        /**
         * Assignment.
         */
        EQUAL(KindSpec.fixed("=")),
        /**
         * Equality.
         */
        EQUAL_EQUAL(KindSpec.fixed("==")),
        /**
         * Inequality.
         */
        NOT_EQUAL(KindSpec.fixed("!=")),
        /**
         * Ampersand.
         */
        AMP(KindSpec.fixed("&")),
        /**
         * Logical and.
         */
        AND_AND(KindSpec.fixed("&&")),
        /**
         * Pipe.
         */
        PIPE(KindSpec.fixed("|")),
        /**
         * Logical or.
         */
        OR_OR(KindSpec.fixed("||")),
        /**
         * Caret.
         */
        CARET(KindSpec.fixed("^")),
        /**
         * Dot.
         */
        DOT(KindSpec.fixed(".")),
        /**
         * Ellipsis.
         */
        ELLIPSIS(KindSpec.fixed("...")),
        /**
         * Unclassified code point.
         */
        OTHER(KindSpec.token()),
        /**
         * Zero-width virtual fixture token.
         */
        VIRTUAL(KindSpec.virtual()),
        /**
         * Horizontal whitespace.
         */
        WHITESPACE(KindSpec.trivia()),
        /**
         * Physical newline.
         */
        NEWLINE(KindSpec.trivia()),
        /**
         * Line comment.
         */
        LINE_COMMENT(KindSpec.comment()),
        /**
         * Block comment.
         */
        BLOCK_COMMENT(KindSpec.comment()),
        /**
         * Error token.
         */
        UNKNOWN(KindSpec.errorToken()),
        /**
         * End of input.
         */
        EOF(KindSpec.eof()),
        /**
         * Root node.
         */
        ROOT(KindSpec.node()),
        /**
         * Error node.
         */
        ERROR(KindSpec.errorNode()),
        /**
         * Backslash-newline splice trivia, appended to preserve every existing kind id.
         */
        SPLICE(KindSpec.trivia());

        /**
         * Immutable registration properties.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one declaration.
         *
         * @param spec the immutable kind properties
         */
        Kind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns properties copied into the registry.
         *
         * @return the immutable specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }
}
