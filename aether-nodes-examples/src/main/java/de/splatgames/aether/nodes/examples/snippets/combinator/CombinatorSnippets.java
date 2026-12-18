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

package de.splatgames.aether.nodes.examples.snippets.combinator;

import de.splatgames.aether.nodes.combinator.Combinators;
import de.splatgames.aether.nodes.combinator.Grammar;
import de.splatgames.aether.nodes.combinator.Syntax;
import de.splatgames.aether.nodes.combinator.SyntaxRef;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.LexContext;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.Token;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.Parsing;
import de.splatgames.aether.nodes.parse.grammar.OperatorTable;
import de.splatgames.aether.nodes.parse.grammar.PrattValues;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Supplies complete typed-combinator examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CombinatorSnippets {

    /**
     * Shared vocabulary used by every snippet.
     */
    @NotNull
    private static final Vocabulary VOCABULARY = TK.KINDS.vocabulary();

    /**
     * Identifier text syntax.
     */
    @NotNull
    private static final Syntax<String> IDENT = Combinators.text(kind(TK.IDENT));

    /**
     * Dot token syntax.
     */
    @NotNull
    private static final Syntax<Token> DOT = Combinators.token(kind(TK.DOT));

    /**
     * Comma token syntax.
     */
    @NotNull
    private static final Syntax<Token> COMMA = Combinators.token(kind(TK.COMMA));

    /**
     * Left-parenthesis token syntax.
     */
    @NotNull
    private static final Syntax<Token> LP = Combinators.token(kind(TK.LP));

    /**
     * Right-parenthesis token syntax.
     */
    @NotNull
    private static final Syntax<Token> RP = Combinators.token(kind(TK.RP));

    /**
     * Left-angle token syntax.
     */
    @NotNull
    private static final Syntax<Token> LT = Combinators.token(kind(TK.LT));

    /**
     * Right-angle token syntax.
     */
    @NotNull
    private static final Syntax<Token> GT = Combinators.token(kind(TK.GT));

    /**
     * Stateless scanner for identifiers, punctuation and whitespace.
     */
    @NotNull
    private static final Lexer LEXER = CombinatorSnippets::scan;

    /**
     * Prevents construction of the snippet container.
     */
    private CombinatorSnippets() {
    }

    /**
     * Builds and runs a qualified-name and comma-list grammar.
     *
     * @return the parsed immutable name list
     */
    @NotNull
    public static List<String> combinatorGrammar() {
        // @formatter:off
        // @start region="combinatorGrammar"
        final Syntax<String> qualifiedName = IDENT.then(
                DOT.then(IDENT).many(),
                (head, tail) -> head + String.join("", tail));
        final Syntax<List<String>> names = qualifiedName.then(
                COMMA.then(qualifiedName).many(),
                (first, rest) -> {
                    final List<String> all = new ArrayList<>();
                    all.add(first);
                    all.addAll(rest);
                    return List.copyOf(all);
                });
        final Grammar<List<String>> grammar = Grammar.of(VOCABULARY, names);
        return grammar.parse(tokens("a.b,c")).valueOrThrow();
        // @end
        // @formatter:on
    }

    /**
     * Parses a list while retaining both its typed value and event stream.
     *
     * @return the literal root event dump
     */
    @NotNull
    public static String combinatorTree() {
        // @formatter:off
        // @start region="combinatorTree"
        final ParseResult<List<String>> result = grammar().parseTree(tokens("a,b"), kind(TK.ROOT));
        return result.events().dump();
        // @end
        // @formatter:on
    }

    /**
     * Wraps a delimited list in a labelled syntax node and records its event tree.
     *
     * @return the literal root and list event dump
     */
    @NotNull
    public static String combinatorNodes() {
        // @formatter:off
        // @start region="combinatorNodes"
        final Syntax<List<String>> names = IDENT.separatedBy(COMMA)
                .between(LP, RP)
                .node(kind(TK.LIST))
                .label("name list");
        final ParseResult<List<String>> result = Grammar.of(VOCABULARY, names)
                .parseTree(tokens("(a,b)"), kind(TK.ROOT));
        return result.events().dump();
        // @end
        // @formatter:on
    }

    /**
     * Consumes a number through a hand-written combinator callback.
     *
     * @return the consumed decimal token text
     */
    @NotNull
    public static String combinatorCustom() {
        // @formatter:off
        // @start region="combinatorCustom"
        final Syntax<String> number = Combinators.custom(
                KindSet.of(kind(TK.NUMBER)), parser -> {
                    final String value = parser.currentText();
                    parser.bump();
                    return value;
                });
        return Grammar.of(VOCABULARY, number).parse(tokens("42")).valueOrThrow();
        // @end
        // @formatter:on
    }

    /**
     * Builds a recursively generic type grammar through a named forward reference.
     *
     * @return the reusable recursive grammar
     */
    @NotNull
    public static Grammar<String> combinatorRecursion() {
        // @formatter:off
        // @start region="combinatorRecursion"
        final SyntaxRef<String> type = Combinators.ref("type");
        final Syntax<String> arguments = LT.then(type.separatedBy(COMMA),
                (ignored, values) -> "<" + String.join(",", values) + ">").followedBy(GT);
        type.set(IDENT.then(arguments.optional(),
                (name, suffix) -> name + (suffix == null ? "" : suffix)));
        return Grammar.of(VOCABULARY, type);
        // @end
        // @formatter:on
    }

    /**
     * Backtracks from a failed call shape into a member-access shape.
     *
     * @return the selected branch value
     */
    @NotNull
    public static String combinatorAttempt() {
        // @formatter:off
        // @start region="combinatorAttempt"
        final Syntax<String> call = IDENT.followedBy(LP).followedBy(RP).map(name -> "call:" + name);
        final Syntax<String> member = IDENT.followedBy(DOT).then(IDENT,
                (ignored, name) -> "member:" + name);
        final Grammar<String> grammar = Grammar.of(VOCABULARY, Combinators.attemptAnyOf(call, member));
        return grammar.parse(tokens("value.name")).valueOrThrow();
        // @end
        // @formatter:on
    }

    /**
     * Dispatches a contextual keyword before a plain identifier alternative.
     *
     * @return the selected contextual branch value
     */
    @NotNull
    public static String combinatorContextual() {
        // @formatter:off
        // @start region="combinatorContextual"
        final Syntax<String> property = Combinators.anyOf(
                Combinators.contextual(kind(TK.IDENT), "get", kind(TK.GET)).map(token -> "keyword"),
                Combinators.text(kind(TK.IDENT)).map(name -> "identifier:" + name));
        return Grammar.of(VOCABULARY, property).parse(tokens("get")).valueOrThrow();
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates that sequencing optional repetition behind a consuming receiver remains consuming.
     *
     * @return a consuming qualified-name syntax
     */
    @NotNull
    public static Syntax<String> combinatorTyping() {
        // @formatter:off
        // @start region="combinatorTyping"
        final Syntax<String> qualified = IDENT.then(
                DOT.then(IDENT).many(),
                (head, tail) -> head + String.join("", tail));
        return qualified;
        // @end
        // @formatter:on
    }

    /**
     * Executes a combinator grammar inside a hand-written core parsing entry.
     *
     * @return the mixed parser's typed value
     */
    @NotNull
    public static String combinatorMixing() {
        // @formatter:off
        // @start region="combinatorMixing"
        final Grammar<String> grammar = Grammar.of(VOCABULARY, IDENT);
        final ParseResult<String> result = Parsing.parse(tokens("name"), parser -> parser,
                parser -> grammar.parseWith(parser));
        return result.valueOrThrow();
        // @end
        // @formatter:on
    }

    /**
     * Describes a grammar without invoking its combining function.
     *
     * @return the literal one-line grammar description
     */
    @NotNull
    public static String combinatorDescribe() {
        // @formatter:off
        // @start region="combinatorDescribe"
        final Grammar<String> grammar = Grammar.of(VOCABULARY,
                IDENT.then(DOT.then(IDENT).many(),
                        (head, tail) -> head + String.join("", tail)));
        return grammar.describe();
        // @end
        // @formatter:on
    }

    /**
     * Builds and evaluates a precedence-aware combinator expression.
     *
     * @return the calculator result, or zero if malformed input made it absent
     */
    public static long combinatorExpression() {
        // @formatter:off
        // @start region="combinatorExpression"
        final OperatorTable table = OperatorTable.builder(TK.KINDS)
                .infixLeft(1, TK.BINARY, TK.PLUS)
                .infixLeft(2, TK.BINARY, TK.STAR)
                .build();
        final Syntax<Long> number = Combinators.text(kind(TK.NUMBER)).map(Long::parseLong);
        final PrattValues<Long> values = (operator, left, right) ->
                operator.id() == kind(TK.PLUS).id()
                        ? (left == null ? 0 : left) + (right == null ? 0 : right)
                        : (left == null ? 0 : left) * (right == null ? 0 : right);
        final Grammar<Long> grammar = Grammar.of(VOCABULARY,
                Combinators.expression(table, number, values));
        final ParseResult<Long> result = grammar.parse(tokens("1 + 2 * 3"));
        final Long value = result.value();
        return value == null ? 0 : value;
        // @end
        // @formatter:on
    }

    /**
     * Parses a comma list between parentheses while retaining only the list value.
     *
     * @return the parsed names, or an empty list if the group is malformed
     */
    @NotNull
    public static List<String> combinatorBetween() {
        // @formatter:off
        // @start region="combinatorBetween"
        final Grammar<List<String>> grammar = Grammar.of(VOCABULARY,
                IDENT.separatedBy(COMMA).between(LP, RP));
        final ParseResult<List<String>> result = grammar.parse(tokens("(a, b)"));
        final List<String> value = result.value();
        return value == null ? List.of() : value;
        // @end
        // @formatter:on
    }

    /**
     * Parses a comma list that permits one final separator.
     *
     * @return the parsed names, or an empty list if malformed input made the value absent
     */
    @NotNull
    public static List<String> combinatorAllowTrailing() {
        // @formatter:off
        // @start region="combinatorAllowTrailing"
        final Grammar<List<String>> grammar = Grammar.of(VOCABULARY,
                IDENT.separatedByAllowTrailing(COMMA));
        final ParseResult<List<String>> result = grammar.parse(tokens("a, b,"));
        final List<String> value = result.value();
        return value == null ? List.of() : value;
        // @end
        // @formatter:on
    }

    /**
     * Builds the non-empty comma-list grammar used by the event snippet.
     *
     * @return a new reusable list grammar
     */
    @NotNull
    private static Grammar<List<String>> grammar() {
        final Syntax<List<String>> names = IDENT.then(COMMA.then(IDENT).many(),
                (first, rest) -> {
                    final List<String> all = new ArrayList<>();
                    all.add(first);
                    all.addAll(rest);
                    return List.copyOf(all);
                });
        return Grammar.of(VOCABULARY, names);
    }

    /**
     * Scans one example token.
     *
     * @param context the active lexer cursor
     * @return the registered token kind
     */
    @NotNull
    private static SyntaxKind scan(@NotNull final LexContext context) {
        final int current = context.peekCodePoint();
        if (CharClass.ASCII_LETTER.contains(current)) {
            context.eatWhile(CharClass.ASCII_LETTER);
            return kind(TK.IDENT);
        }
        if (CharClass.ASCII_DIGIT.contains(current)) {
            context.eatWhile(CharClass.ASCII_DIGIT);
            return kind(TK.NUMBER);
        }
        if (CharClass.HORIZONTAL_SPACE.contains(current)) {
            context.eatWhile(CharClass.HORIZONTAL_SPACE);
            return kind(TK.WS);
        }
        context.advance();
        return switch (current) {
            case '.' -> kind(TK.DOT);
            case ',' -> kind(TK.COMMA);
            case '(' -> kind(TK.LP);
            case ')' -> kind(TK.RP);
            case '<' -> kind(TK.LT);
            case '>' -> kind(TK.GT);
            case '+' -> kind(TK.PLUS);
            case '*' -> kind(TK.STAR);
            default -> kind(TK.ERR);
        };
    }

    /**
     * Tokenizes one complete example input.
     *
     * @param text the source contents
     * @return a lossless token buffer
     */
    @NotNull
    private static TokenBuffer tokens(@NotNull final String text) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("combinator.example", text));
        return Tokenizer.tokenize(unit, VOCABULARY, LEXER);
    }

    /**
     * Resolves one declaration through the example enum mapping.
     *
     * @param declaration the declaration constant
     * @return the interned kind
     */
    @NotNull
    private static SyntaxKind kind(@NotNull final TK declaration) {
        return TK.KINDS.kind(declaration);
    }

    /**
     * Declares the complete example vocabulary.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum TK implements KindDeclaration {

        /**
         * Identifier token.
         */
        IDENT(KindSpec.token()),
        /**
         * Dot punctuation.
         */
        DOT(KindSpec.fixed(".")),
        /**
         * Comma punctuation.
         */
        COMMA(KindSpec.fixed(",")),
        /**
         * Left parenthesis.
         */
        LP(KindSpec.fixed("(")),
        /**
         * Right parenthesis.
         */
        RP(KindSpec.fixed(")")),
        /**
         * Left angle bracket.
         */
        LT(KindSpec.fixed("<")),
        /**
         * Right angle bracket.
         */
        GT(KindSpec.fixed(">")),
        /**
         * Contextual get token.
         */
        GET(KindSpec.contextual("get")),
        /**
         * Whitespace trivia.
         */
        WS(KindSpec.trivia()),
        /**
         * Required error token.
         */
        ERR(KindSpec.errorToken()),
        /**
         * Required EOF token.
         */
        EOF(KindSpec.eof()),
        /**
         * Complete parse root.
         */
        ROOT(KindSpec.node()),
        /**
         * Required error node.
         */
        ERROR_NODE(KindSpec.errorNode()),
        /**
         * Decimal number token used by the expression snippet.
         */
        NUMBER(KindSpec.token()),
        /**
         * Addition punctuation used by the expression snippet.
         */
        PLUS(KindSpec.fixed("+")),
        /**
         * Multiplication punctuation used by the expression snippet.
         */
        STAR(KindSpec.fixed("*")),
        /**
         * Binary-expression node used by the expression snippet.
         */
        BINARY(KindSpec.node()),
        /**
         * Name-list node used by the node-wrapping snippet.
         */
        LIST(KindSpec.node());

        /**
         * Shared enum mapping and vocabulary.
         */
        @NotNull
        private static final EnumKinds<TK> KINDS = EnumKinds.of(TK.class);

        /**
         * Immutable properties copied into the registry.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one declaration.
         *
         * @param spec the immutable kind properties
         */
        TK(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns the immutable properties copied during registration.
         *
         * @return the kind specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }
}
