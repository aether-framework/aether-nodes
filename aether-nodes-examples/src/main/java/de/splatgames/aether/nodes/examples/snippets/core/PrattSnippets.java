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

package de.splatgames.aether.nodes.examples.snippets.core;

import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.LexContext;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.parse.CompletedMarker;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.Parsing;
import de.splatgames.aether.nodes.parse.grammar.OperatorTable;
import de.splatgames.aether.nodes.parse.grammar.Pratt;
import de.splatgames.aether.nodes.parse.grammar.PrattValues;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Supplies complete operator-table and Pratt-driver examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class PrattSnippets {

    /**
     * Stateless scanner for decimal numbers, arithmetic operators and whitespace.
     */
    @NotNull
    private static final Lexer LEXER = PrattSnippets::scan;

    /**
     * Prevents construction of the snippet container.
     */
    private PrattSnippets() {
    }

    /**
     * Builds one reusable table and derives a context-restricted view.
     *
     * @return whether the prefix set and restricted parse exhibit the documented behavior
     */
    public static boolean operatorTable() {
        // @formatter:off
        // @start region="operatorTable"
        final OperatorTable arithmetic = OperatorTable.builder(PrattKind.KINDS)
                .infixLeft(1, PrattKind.BINARY, PrattKind.PLUS)
                .infixLeft(2, PrattKind.BINARY, PrattKind.STAR)
                .prefix(3, PrattKind.PREFIX, PrattKind.MINUS)
                .build();
        final OperatorTable multiplicative = arithmetic.without(kind(PrattKind.PLUS));
        return arithmetic.prefixOperators().contains(kind(PrattKind.MINUS))
                && parseEnd(multiplicative, "1+2") == 1;
        // @end
        // @formatter:on
    }

    /**
     * Gives every missing operand one grammar-level expectation label.
     *
     * @return the literal diagnostic message
     */
    @NotNull
    public static String operandLabel() {
        // @formatter:off
        // @start region="operandLabel"
        final OperatorTable labelled = OperatorTable.builder(PrattKind.KINDS)
                .infixLeft(1, PrattKind.BINARY, PrattKind.PLUS)
                .operandLabel("expression")
                .build();
        return evaluateMessage(labelled, "1 + * 2");
        // @end
        // @formatter:on
    }

    /**
     * Parses precedence into a marker-based event tree.
     *
     * @return the literal event dump
     */
    @NotNull
    public static String prattExpression() {
        final TokenBuffer tokens = tokens("1 + 2 * 3");
        final OperatorTable table = arithmeticTable();
        // @formatter:off
        // @start region="prattExpression"
        final Pratt.Atom atom = parser -> {
            if (!parser.at(kind(PrattKind.NUMBER))) {
                return null;
            }
            final Marker literal = parser.open();
            parser.bump();
            return literal.complete(kind(PrattKind.LITERAL));
        };
        final ParseResult<Void> result = Parsing.parseTree(
                tokens, kind(PrattKind.ROOT), parser -> parser,
                parser -> Pratt.expression(parser, table, atom));
        return Objects.requireNonNull(result.events()).dump();
        // @end
        // @formatter:on
    }

    /**
     * Evaluates the same precedence grammar without constructing a tree.
     *
     * @return the literal arithmetic result
     */
    public static long prattEvaluate() {
        final TokenBuffer tokens = tokens("1 + 2 * 7");
        final OperatorTable table = arithmeticTable();
        // @formatter:off
        // @start region="prattEvaluate"
        final Pratt.ValueAtom<Long> atom = parser -> {
            if (!parser.at(kind(PrattKind.NUMBER))) {
                return null;
            }
            final long value = Long.parseLong(parser.currentText());
            parser.bump();
            return value;
        };
        final PrattValues<Long> values = (operator, left, right) ->
                operator.id() == kind(PrattKind.PLUS).id()
                        ? value(left) + value(right) : value(left) * value(right);
        final ParseResult<Long> result = Parsing.parse(
                tokens, parser -> parser,
                parser -> Pratt.evaluate(parser, table, atom, values));
        return Objects.requireNonNull(result.value());
        // @end
        // @formatter:on
    }

    /**
     * Evaluates precedence and records the same operator tree in one parse.
     *
     * @return the literal value followed by the event dump
     */
    @NotNull
    public static String prattEvaluateWithNodes() {
        final TokenBuffer tokens = tokens("1 + 2 * 3");
        final OperatorTable table = arithmeticTable();
        // @formatter:off
        // @start region="prattEvaluateWithNodes"
        final Pratt.ValueAtom<Long> atom = parser -> {
            if (!parser.at(kind(PrattKind.NUMBER))) {
                return null;
            }
            final long value = Long.parseLong(parser.currentText());
            parser.bump();
            return value;
        };
        final PrattValues<Long> values = (operator, left, right) ->
                operator.id() == kind(PrattKind.PLUS).id()
                        ? value(left) + value(right) : value(left) * value(right);
        final AtomicReference<Long> value = new AtomicReference<>();
        final ParseResult<Void> result = Parsing.parseTree(
                tokens, kind(PrattKind.ROOT), parser -> parser,
                parser -> value.set(Pratt.evaluateWithNodes(parser, table, atom, values)));
        return value.get() + "\n" + Objects.requireNonNull(result.events()).dump();
        // @end
        // @formatter:on
    }

    /**
     * Creates the ordinary arithmetic table used by parsing and evaluation snippets.
     *
     * @return a new immutable table
     */
    @NotNull
    private static OperatorTable arithmeticTable() {
        return OperatorTable.builder(PrattKind.KINDS)
                .infixLeft(1, PrattKind.BINARY, PrattKind.PLUS)
                .infixLeft(2, PrattKind.BINARY, PrattKind.STAR)
                .prefix(3, PrattKind.PREFIX, PrattKind.MINUS)
                .build();
    }

    /**
     * Parses one expression and returns the significant-token position reached before finalization.
     *
     * @param table the context-specific table
     * @param text the complete arithmetic input
     * @return the stopped significant-token position
     */
    private static int parseEnd(@NotNull final OperatorTable table, @NotNull final String text) {
        final ParseResult<CompletedMarker> result = Parsing.parse(
                tokens(text), parser -> parser,
                parser -> Pratt.expression(parser, table, PrattSnippets::treeAtom));
        return result.endPosition();
    }

    /**
     * Parses malformed input and returns its first diagnostic message.
     *
     * @param table the operator table under test
     * @param text the complete arithmetic input
     * @return the first parser diagnostic message
     */
    @NotNull
    private static String evaluateMessage(@NotNull final OperatorTable table, @NotNull final String text) {
        final ParseResult<CompletedMarker> result = Parsing.parse(
                tokens(text), parser -> parser,
                parser -> Pratt.expression(parser, table, PrattSnippets::treeAtom));
        return result.diagnostics().getFirst().message().toPlainString();
    }

    /**
     * Parses one numeric literal for context-restriction checks.
     *
     * @param parser the active parser
     * @return the completed literal marker, or {@code null} when absent
     */
    @Nullable
    private static CompletedMarker treeAtom(@NotNull final de.splatgames.aether.nodes.parse.Parser parser) {
        if (!parser.at(kind(PrattKind.NUMBER))) {
            return null;
        }
        final Marker literal = parser.open();
        parser.bump();
        return literal.complete(kind(PrattKind.LITERAL));
    }

    /**
     * Converts a missing malformed-input operand into the evaluator's recovery value.
     *
     * @param operand the parsed operand, or {@code null} after a diagnostic
     * @return the operand or zero for recovery
     */
    private static long value(@Nullable final Long operand) {
        return operand == null ? 0L : operand;
    }

    /**
     * Scans one arithmetic token.
     *
     * @param cx the active lexer cursor
     * @return the registered token kind
     */
    @NotNull
    private static SyntaxKind scan(@NotNull final LexContext cx) {
        final int current = cx.peekCodePoint();
        if (CharClass.ASCII_DIGIT.contains(current)) {
            cx.eatWhile(CharClass.ASCII_DIGIT);
            return kind(PrattKind.NUMBER);
        }
        if (CharClass.HORIZONTAL_SPACE.contains(current)) {
            cx.eatWhile(CharClass.HORIZONTAL_SPACE);
            return kind(PrattKind.WHITESPACE);
        }
        cx.advance();
        return switch (current) {
            case '+' -> kind(PrattKind.PLUS);
            case '*' -> kind(PrattKind.STAR);
            case '-' -> kind(PrattKind.MINUS);
            default -> kind(PrattKind.ERROR_TOKEN);
        };
    }

    /**
     * Tokenizes one complete arithmetic input.
     *
     * @param text the complete source contents
     * @return a lossless immutable token buffer
     */
    @NotNull
    private static TokenBuffer tokens(@NotNull final String text) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("pratt.example", text));
        return Tokenizer.tokenize(unit, PrattKind.KINDS.vocabulary(), LEXER);
    }

    /**
     * Resolves one arithmetic declaration through the shared enum mapping.
     *
     * @param declaration the declaration constant
     * @return the interned syntax kind
     */
    @NotNull
    private static SyntaxKind kind(@NotNull final PrattKind declaration) {
        return PrattKind.KINDS.kind(declaration);
    }

    /**
     * Declares the complete arithmetic vocabulary used by the snippets.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum PrattKind implements KindDeclaration {

        /**
         * Decimal number token.
         */
        NUMBER(KindSpec.token().withDisplay("number")),

        /**
         * Addition token.
         */
        PLUS(KindSpec.fixed("+")),

        /**
         * Multiplication token.
         */
        STAR(KindSpec.fixed("*")),

        /**
         * Prefix negation token.
         */
        MINUS(KindSpec.fixed("-")),

        /**
         * Whitespace trivia.
         */
        WHITESPACE(KindSpec.trivia()),

        /**
         * Required error token.
         */
        ERROR_TOKEN(KindSpec.errorToken()),

        /**
         * Required end-of-input token.
         */
        EOF(KindSpec.eof()),

        /**
         * Complete parse root.
         */
        ROOT(KindSpec.node()),

        /**
         * Numeric literal node.
         */
        LITERAL(KindSpec.node()),

        /**
         * Infix reduction node.
         */
        BINARY(KindSpec.node()),

        /**
         * Prefix reduction node.
         */
        PREFIX(KindSpec.node()),

        /**
         * Required error node.
         */
        ERROR_NODE(KindSpec.errorNode());

        /**
         * Enum mapping exposed to the enum-builder snippet.
         */
        @NotNull
        private static final EnumKinds<PrattKind> KINDS = EnumKinds.of(PrattKind.class);

        /**
         * Immutable kind properties copied during registration.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one declaration.
         *
         * @param spec the immutable kind properties
         */
        PrattKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns properties copied into the shared registry.
         *
         * @return the immutable kind specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }
}
