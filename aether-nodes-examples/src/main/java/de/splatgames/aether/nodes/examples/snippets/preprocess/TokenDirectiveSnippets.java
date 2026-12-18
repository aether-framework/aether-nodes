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

package de.splatgames.aether.nodes.examples.snippets.preprocess;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.BracketPair;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.lex.LexContext;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.directive.ConditionalKeywords;
import de.splatgames.aether.nodes.preprocess.directive.Directive;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveOutcome;
import de.splatgames.aether.nodes.preprocess.include.IncludeOptions;
import de.splatgames.aether.nodes.preprocess.token.ExpandedTokens;
import de.splatgames.aether.nodes.preprocess.token.IntegerConditionEvaluator;
import de.splatgames.aether.nodes.preprocess.token.StringizeRule;
import de.splatgames.aether.nodes.preprocess.token.TokenDirectiveContext;
import de.splatgames.aether.nodes.preprocess.token.TokenDirectiveSyntax;
import de.splatgames.aether.nodes.preprocess.token.TokenDirectives;
import de.splatgames.aether.nodes.preprocess.token.TokenPreprocessor;
import de.splatgames.aether.nodes.preprocess.token.TokenSlice;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.hygiene.HygieneMode;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

import java.util.Map;

/**
 * Supplies compiled examples for token directives and integer conditions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TokenDirectiveSnippets {

    /**
     * Enum-to-kind binding shared by the examples.
     */
    @NotNull
    private static final EnumKinds<Kind> KINDS = EnumKinds.of(Kind.class);

    /**
     * Vocabulary shared by the examples.
     */
    @NotNull
    private static final Vocabulary VOCABULARY = KINDS.vocabulary();

    /**
     * Stateless fixture lexer.
     */
    @NotNull
    private static final Lexer LEXER = Lexer.of(KINDS, TokenDirectiveSnippets::next);

    /**
     * Punctuator spellings ordered longest first.
     */
    private static final String @NotNull [] PUNCTUATORS = {
        "<<", ">>", "<=", ">=", "==", "!=", "&&", "||", "##", "...",
        "#", "(", ")", ",", ";", "?", ":", "!", "~", "+", "-", "*", "/", "%",
        "<", ">", "&", "^", "|"
    };

    /**
     * Punctuator declarations parallel to {@link #PUNCTUATORS}.
     */
    private static final Kind @NotNull [] PUNCTUATOR_KINDS = {
        Kind.SHIFT_LEFT, Kind.SHIFT_RIGHT, Kind.LESS_EQUAL, Kind.GREATER_EQUAL,
        Kind.EQUAL_EQUAL, Kind.NOT_EQUAL, Kind.AND_AND, Kind.OR_OR, Kind.HASH_HASH,
        Kind.ELLIPSIS, Kind.HASH, Kind.L_PAREN, Kind.R_PAREN, Kind.COMMA, Kind.SEMICOLON,
        Kind.QUESTION, Kind.COLON, Kind.BANG, Kind.TILDE, Kind.PLUS, Kind.MINUS, Kind.STAR,
        Kind.SLASH, Kind.PERCENT, Kind.LESS, Kind.GREATER, Kind.AMP, Kind.CARET, Kind.PIPE
    };

    /**
     * Prevents construction of the snippet container.
     */
    private TokenDirectiveSnippets() {
    }

    /**
     * Builds a token preprocessor with the common directive kit.
     *
     * @return immutable configured preprocessor
     */
    @NotNull
    public static TokenPreprocessor tokenDirectivesKit() {
        // @formatter:off
        // @start region="tokenDirectivesKit"
        final TokenPreprocessor cpp = TokenPreprocessor.builder(VOCABULARY, LEXER)
                .identifiers(KindSet.of(KINDS.kind(Kind.IDENT)))
                .parentheses(new BracketPair(
                        KINDS.kind(Kind.L_PAREN), KINDS.kind(Kind.R_PAREN)))
                .operators(
                        KINDS.kind(Kind.HASH), KINDS.kind(Kind.HASH_HASH), KINDS.kind(Kind.COMMA))
                .stringize(StringizeRule.cStyle(KindSet.of(
                        KINDS.kind(Kind.STRING), KINDS.kind(Kind.CHAR))))
                .definedOperator("defined")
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
                .conditionals(ConditionalKeywords.c(), integerConditionEvaluator())
                .includes(IncludeOptions.textual())
                .build();
        return cpp;
        // @end
        // @formatter:on
    }

    /**
     * Creates a C-like signed and unsigned 64-bit condition evaluator.
     *
     * @return immutable evaluator
     */
    @NotNull
    public static IntegerConditionEvaluator integerConditionEvaluator() {
        // @formatter:off
        // @start region="integerConditionEvaluator"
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
        final IntegerConditionEvaluator.OperatorKinds kinds =
                new IntegerConditionEvaluator.OperatorKinds(
                        operators,
                        KindSet.of(KINDS.kind(Kind.NUMBER)),
                        KindSet.of(KINDS.kind(Kind.CHAR)));
        return IntegerConditionEvaluator.of(
                IntegerConditionEvaluator.IdentifierPolicy.ZERO, kinds);
        // @end
        // @formatter:on
    }

    /**
     * Creates a custom directive that emits the macro-expanded argument as protected text.
     *
     * @return stateless directive handler
     */
    @NotNull
    public static Directive<TokenDirectiveContext> tokenDirectiveHandler() {
        // @formatter:off
        // @start region="tokenDirectiveHandler"
        final Directive<TokenDirectiveContext> emitExpanded = (context, line) -> {
            final TokenSlice raw = context.argumentTokens(line);
            final TokenSlice expanded = context.expand(raw, false);
            return new DirectiveOutcome.EmitText(expanded.text(), line.argument());
        };
        return emitExpanded;
        // @end
        // @formatter:on
    }

    /**
     * Runs the complete directive-kit example from its public documentation.
     *
     * @return normalized output spellings
     */
    @NotNull
    public static String runDirectiveKit() {
        final String source = "#include \"defs.h\"\n"
                + "#if VERSION >= 2\nnew_api();\n#else\nold_api();\n#endif\n";
        final Map<String, String> files = Map.of("/defs.h", "#define VERSION /* compatibility\nnote */ 3\n");
        return run(tokenDirectivesKit(), source, files);
    }

    /**
     * Runs the custom-handler example.
     *
     * @return normalized output spellings
     */
    @NotNull
    public static String runDirectiveHandler() {
        final TokenPreprocessor processor = TokenPreprocessor.builder(VOCABULARY, LEXER)
                .identifiers(KindSet.of(KINDS.kind(Kind.IDENT)))
                .parentheses(new BracketPair(
                        KINDS.kind(Kind.L_PAREN), KINDS.kind(Kind.R_PAREN)))
                .operators(
                        KINDS.kind(Kind.HASH), KINDS.kind(Kind.HASH_HASH), KINDS.kind(Kind.COMMA))
                .stringize(StringizeRule.cStyle(KindSet.of(KINDS.kind(Kind.STRING))))
                .directives(TokenDirectiveSyntax.lineStart(KINDS.kind(Kind.HASH)))
                .directive("define", TokenDirectives.define(HygieneMode.NONE))
                .directive("emit", tokenDirectiveHandler())
                .build();
        return run(processor, "#define VALUE 9\n#emit VALUE", Map.of());
    }

    /**
     * Runs one example with in-memory resources and normalizes its non-EOF spellings.
     *
     * @param processor configured processor
     * @param source root source text
     * @param files absolute in-memory resource paths and contents
     * @return space-separated output spellings
     * @throws IllegalStateException if preprocessing reports a diagnostic
     */
    @NotNull
    private static String run(@NotNull final TokenPreprocessor processor,
            @NotNull final String source,
            @NotNull final Map<String, String> files) {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(
                SourceText.of("main.c", source), ResourceId.parse("mem:/main.c"));
        final Diagnostics diagnostics = Diagnostics.create();
        final PreprocessRequest request = PreprocessRequest.of(root, diagnostics)
                .withResolver(ResourceResolvers.inMemory(files));
        final ExpandedTokens output = processor.run(request);
        if (!diagnostics.snapshot().all().isEmpty()) {
            throw new IllegalStateException("snippet emitted diagnostics: " + diagnostics.snapshot().all());
        }
        final StringBuilder result = new StringBuilder();
        for (int index = 0; index < output.size() - 1; index++) {
            if (index > 0) {
                result.append(' ');
            }
            result.append(output.text(index));
        }
        return result.toString();
    }

    /**
     * Scans one token for the compact example vocabulary.
     *
     * @param context active lexical cursor
     * @return consumed token declaration
     */
    @NotNull
    private static Kind next(@NotNull final LexContext context) {
        final int first = context.peek();
        if (first == ' ' || first == '\t' || first == '\f') {
            do {
                context.advance();
            } while (context.peek() == ' ' || context.peek() == '\t' || context.peek() == '\f');
            return Kind.WHITESPACE;
        }
        if (first == '\\' && (context.peek(1) == '\r' || context.peek(1) == '\n')) {
            context.advance();
            final int terminator = context.advance();
            if (terminator == '\r' && context.peek() == '\n') {
                context.advance();
            }
            return Kind.SPLICE;
        }
        if (first == '\r' || first == '\n') {
            context.advance();
            if (first == '\r' && context.peek() == '\n') {
                context.advance();
            }
            return Kind.NEWLINE;
        }
        if (context.lookingAt("/*")) {
            context.advance(2);
            context.eatThrough("*/");
            return Kind.BLOCK_COMMENT;
        }
        if (isIdentifierStart(first)) {
            context.advance();
            while (isIdentifierPart(context.peek())) {
                context.advance();
            }
            return Kind.IDENT;
        }
        if (Character.isDigit(first)) {
            context.advance();
            while (isIdentifierPart(context.peek()) || context.peek() == '.') {
                context.advance();
            }
            return Kind.NUMBER;
        }
        if (first == '"' || first == '\'') {
            final int quote = context.advance();
            boolean escaped = false;
            while (!context.atEnd()) {
                final int current = context.advance();
                if (escaped) {
                    escaped = false;
                } else if (current == '\\') {
                    escaped = true;
                } else if (current == quote) {
                    break;
                }
            }
            return quote == '"' ? Kind.STRING : Kind.CHAR;
        }
        for (int index = 0; index < PUNCTUATORS.length; index++) {
            if (context.lookingAt(PUNCTUATORS[index])) {
                context.advance(PUNCTUATORS[index].length());
                return PUNCTUATOR_KINDS[index];
            }
        }
        context.advanceCodePoint();
        return Kind.OTHER;
    }

    /**
     * Reports whether a code unit begins an ASCII identifier.
     *
     * @param value code unit or end sentinel
     * @return whether it begins an identifier
     */
    private static boolean isIdentifierStart(final int value) {
        return value == '_' || value >= 'a' && value <= 'z' || value >= 'A' && value <= 'Z';
    }

    /**
     * Reports whether a code unit continues an ASCII identifier.
     *
     * @param value code unit or end sentinel
     * @return whether it continues an identifier
     */
    private static boolean isIdentifierPart(final int value) {
        return isIdentifierStart(value) || value >= '0' && value <= '9';
    }

    /**
     * Declares token kinds for the complete directive examples.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum Kind implements KindDeclaration {
        /**
         * Identifier.
         */
        IDENT(KindSpec.token()),
        /**
         * Integer literal.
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
         * Directive introducer.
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
         * Comma.
         */
        COMMA(KindSpec.fixed(",")),
        /**
         * Semicolon.
         */
        SEMICOLON(KindSpec.fixed(";")),
        /**
         * Conditional operator marker.
         */
        QUESTION(KindSpec.fixed("?")),
        /**
         * Conditional separator.
         */
        COLON(KindSpec.fixed(":")),
        /**
         * Logical negation.
         */
        BANG(KindSpec.fixed("!")),
        /**
         * Bitwise complement.
         */
        TILDE(KindSpec.fixed("~")),
        /**
         * Addition.
         */
        PLUS(KindSpec.fixed("+")),
        /**
         * Subtraction.
         */
        MINUS(KindSpec.fixed("-")),
        /**
         * Multiplication.
         */
        STAR(KindSpec.fixed("*")),
        /**
         * Division.
         */
        SLASH(KindSpec.fixed("/")),
        /**
         * Remainder.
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
         * Equality.
         */
        EQUAL_EQUAL(KindSpec.fixed("==")),
        /**
         * Inequality.
         */
        NOT_EQUAL(KindSpec.fixed("!=")),
        /**
         * Bitwise and.
         */
        AMP(KindSpec.fixed("&")),
        /**
         * Logical and.
         */
        AND_AND(KindSpec.fixed("&&")),
        /**
         * Bitwise exclusive or.
         */
        CARET(KindSpec.fixed("^")),
        /**
         * Bitwise or.
         */
        PIPE(KindSpec.fixed("|")),
        /**
         * Logical or.
         */
        OR_OR(KindSpec.fixed("||")),
        /**
         * Variadic marker.
         */
        ELLIPSIS(KindSpec.fixed("...")),
        /**
         * Unclassified character.
         */
        OTHER(KindSpec.token()),
        /**
         * Horizontal whitespace.
         */
        WHITESPACE(KindSpec.trivia()),
        /**
         * Physical line break.
         */
        NEWLINE(KindSpec.trivia()),
        /**
         * Backslash-newline splice.
         */
        SPLICE(KindSpec.trivia()),
        /**
         * Potentially multi-line block comment.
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
        ERROR(KindSpec.errorNode());

        /**
         * Immutable registration properties.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one declaration.
         *
         * @param spec registration properties
         */
        Kind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns the registration properties.
         *
         * @return immutable kind specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }
}
