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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.BracketPair;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.lex.LexContext;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.Parsing;
import de.splatgames.aether.nodes.parse.grammar.ParserBase;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.pattern.Fragment;
import de.splatgames.aether.nodes.preprocess.pattern.MacroRule;
import de.splatgames.aether.nodes.preprocess.pattern.MatcherNode;
import de.splatgames.aether.nodes.preprocess.pattern.PatternMacro;
import de.splatgames.aether.nodes.preprocess.pattern.RepeatKind;
import de.splatgames.aether.nodes.preprocess.pattern.TranscriberNode;
import de.splatgames.aether.nodes.preprocess.token.ExpandedTokens;
import de.splatgames.aether.nodes.preprocess.token.InvocationShape;
import de.splatgames.aether.nodes.preprocess.token.MacroTable;
import de.splatgames.aether.nodes.preprocess.token.StringizeRule;
import de.splatgames.aether.nodes.preprocess.token.TokenPreprocessor;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;
import java.util.stream.IntStream;

/**
 * Supplies complete examples for pattern-macro rules and parser-backed fragments.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PatternMacro
 * @see Fragment
 */
public final class PatternSnippets {

    /**
     * Enum-to-kind binding shared by both examples.
     */
    @NotNull
    private static final EnumKinds<Kind> KINDS = EnumKinds.of(Kind.class);

    /**
     * Vocabulary with parentheses and square brackets.
     */
    @NotNull
    private static final Vocabulary VOCABULARY = KINDS.vocabulary();

    /**
     * Stateless lexer shared by both examples.
     */
    @NotNull
    private static final Lexer LEXER = Lexer.of(KINDS, PatternSnippets::next);

    /**
     * Parenthesis family used by token preprocessing.
     */
    @NotNull
    private static final BracketPair PARENTHESES = pair(Kind.L_PAREN, Kind.R_PAREN);

    /**
     * Prevents construction of the snippet container.
     */
    private PatternSnippets() {
    }

    /**
     * Builds and expands a comma-separated, vector-like pattern rule.
     *
     * @return significant output spellings in order
     */
    @NotNull
    public static List<String> patternMacroRule() {
        // @formatter:off
        // @start region="patternMacroRule"
        final TokenBuffer definition = tokens("[ , ]");
        final MatcherNode.Repeat elements = MatcherNode.Repeat.of(
                List.of(MatcherNode.Bind.of("element", Fragment.tokenTree())),
                MatcherNode.Exact.of(KINDS.kind(Kind.COMMA), ","),
                RepeatKind.ZERO_OR_MORE);
        final TranscriberNode.RepeatOut outputElements = new TranscriberNode.RepeatOut(
                List.of(new TranscriberNode.Var("element", null)),
                new TranscriberNode.Copy(2, 3), null);
        final MacroRule rule = new MacroRule(
                List.of(elements),
                List.of(new TranscriberNode.DelimitedOut(0, 4, List.of(outputElements))),
                definition, null);
        final Diagnostics diagnostics = Diagnostics.create();
        final PatternMacro vector = Objects.requireNonNull(PatternMacro.builder("vec")
                .shape(InvocationShape.DELIMITED)
                .introducer(KINDS.kind(Kind.BANG))
                .rule(rule)
                .build(diagnostics));
        final TokenPreprocessor preprocessor = TokenPreprocessor.builder(VOCABULARY, LEXER)
                .identifiers(KindSet.of(KINDS.kind(Kind.IDENT)))
                .parentheses(PARENTHESES)
                .operators(KINDS.kind(Kind.HASH), KINDS.kind(Kind.HASH_HASH), KINDS.kind(Kind.COMMA))
                .stringize(StringizeRule.cStyle(KindSet.of(KINDS.kind(Kind.STRING))))
                .build();
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.pattern", "vec!(a, b, c)"));
        final ExpandedTokens expanded = preprocessor.run(
                PreprocessRequest.of(root, diagnostics),
                MacroTable.of(List.of(vector.asProceduralMacro())));
        return IntStream.range(0, expanded.size() - 1)
                .mapToObj(expanded::text)
                .toList();
        // @end
        // @formatter:on
    }

    /**
     * Adapts a partial-input parser and returns the raw end index of a parsed expression.
     *
     * @return raw index immediately after {@code b} in {@code a + b ; c}
     */
    public static int fragmentFromParser() {
        // @formatter:off
        // @start region="fragmentFromParser"
        final Fragment expr = Fragment.of("expr", (window, cancellation) -> {
            final ParseResult<Integer> parsed = Parsing.parse(window,
                    ParseOptions.defaults().withPartialInput(true).withCancellation(cancellation),
                    Diagnostics.create(), MiniExpr::new, MiniExpr::expression);
            return parsed.hasErrors() ? Fragment.NO_MATCH : parsed.endPosition();
        });
        // @end
        // @formatter:on
        final TokenBuffer input = tokens("a + b ; c");
        return expr.match(input, 0, input.size() - 1, Cancellation.NONE);
    }

    /**
     * Tokenizes one standalone snippet input.
     *
     * @param text complete input text
     * @return lossless token buffer
     */
    @NotNull
    private static TokenBuffer tokens(@NotNull final String text) {
        return Tokenizer.tokenize(SourceText.of("<pattern>", text), VOCABULARY, LEXER);
    }

    /**
     * Finds a configured bracket pair by declaration.
     *
     * @param open opening declaration
     * @param close closing declaration
     * @return configured pair
     */
    @NotNull
    private static BracketPair pair(@NotNull final Kind open, @NotNull final Kind close) {
        return VOCABULARY.brackets().stream()
                .filter(candidate -> candidate.open() == KINDS.kind(open)
                        && candidate.close() == KINDS.kind(close))
                .findFirst()
                .orElseThrow();
    }

    /**
     * Scans one token for the examples.
     *
     * @param context callback-scoped cursor
     * @return consumed declaration
     */
    @NotNull
    private static Kind next(@NotNull final LexContext context) {
        final int current = context.peek();
        if (Character.isWhitespace(current)) {
            do {
                context.advance();
            } while (Character.isWhitespace(context.peek()));
            return Kind.WHITESPACE;
        }
        if (isIdentifierStart(current)) {
            do {
                context.advance();
            } while (isIdentifierStart(context.peek()) || Character.isDigit(context.peek()));
            return Kind.IDENT;
        }
        if (Character.isDigit(current)) {
            do {
                context.advance();
            } while (Character.isDigit(context.peek()));
            return Kind.NUMBER;
        }
        if (context.lookingAt("##")) {
            context.advance(2);
            return Kind.HASH_HASH;
        }
        context.advance();
        return switch (current) {
            case '!' -> Kind.BANG;
            case ',' -> Kind.COMMA;
            case '+' -> Kind.PLUS;
            case '-' -> Kind.MINUS;
            case ';' -> Kind.SEMICOLON;
            case '#' -> Kind.HASH;
            case '(' -> Kind.L_PAREN;
            case ')' -> Kind.R_PAREN;
            case '[' -> Kind.L_BRACKET;
            case ']' -> Kind.R_BRACKET;
            default -> Kind.UNKNOWN;
        };
    }

    /**
     * Reports whether one code unit can start or continue an example identifier.
     *
     * @param value unsigned UTF-16 unit or {@code -1}
     * @return {@code true} for an ASCII letter or underscore
     */
    private static boolean isIdentifierStart(final int value) {
        return value == '_' || value >= 'a' && value <= 'z' || value >= 'A' && value <= 'Z';
    }

    /**
     * Parses identifiers joined by plus or minus operators.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MiniExpr extends ParserBase<Kind> {

        /**
         * Creates one expression grammar.
         *
         * @param parser parser cursor
         */
        private MiniExpr(@NotNull final Parser parser) {
            super(parser, KINDS);
        }

        /**
         * Parses one partial expression and returns its operand count.
         *
         * @return positive operand count
         */
        private int expression() {
            this.expect(Kind.IDENT);
            int operands = 1;
            while (this.at(Kind.PLUS) || this.at(Kind.MINUS)) {
                this.bump();
                this.expect(Kind.IDENT);
                operands++;
            }
            return operands;
        }
    }

    /**
     * Declares the small vocabulary used by pattern snippets.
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
         * Number.
         */
        NUMBER(KindSpec.token()),
        /**
         * String literal.
         */
        STRING(KindSpec.token()),
        /**
         * Invocation introducer.
         */
        BANG(KindSpec.fixed("!")),
        /**
         * Comma separator.
         */
        COMMA(KindSpec.fixed(",")),
        /**
         * Addition operator.
         */
        PLUS(KindSpec.fixed("+")),
        /**
         * Subtraction operator.
         */
        MINUS(KindSpec.fixed("-")),
        /**
         * Statement terminator.
         */
        SEMICOLON(KindSpec.fixed(";")),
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
         * Opening square bracket.
         */
        L_BRACKET(KindSpec.fixed("[")),
        /**
         * Closing square bracket.
         */
        R_BRACKET(KindSpec.fixed("]")),
        /**
         * Whitespace trivia.
         */
        WHITESPACE(KindSpec.trivia()),
        /**
         * Unrecognized code unit.
         */
        UNKNOWN(KindSpec.errorToken()),
        /**
         * End of input.
         */
        EOF(KindSpec.eof()),
        /**
         * Error node.
         */
        ERROR(KindSpec.errorNode());

        /**
         * Immutable kind properties.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one declaration.
         *
         * @param spec immutable registration properties
         */
        Kind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns registration properties.
         *
         * @return immutable specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }
}
