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

package de.splatgames.aether.nodes.benchmarks.parse;

import de.splatgames.aether.nodes.combinator.Combinators;
import de.splatgames.aether.nodes.combinator.Grammar;
import de.splatgames.aether.nodes.combinator.Syntax;
import de.splatgames.aether.nodes.combinator.SyntaxRef;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.LexContext;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.Token;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.Parsing;
import de.splatgames.aether.nodes.parse.grammar.OperatorTable;
import de.splatgames.aether.nodes.parse.grammar.Pratt;
import de.splatgames.aether.nodes.parse.grammar.PrattValues;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

/**
 * Compares combinator expression execution with equivalent direct Pratt value and event parsing.
 *
 * <p>Each trial tokenizes one deterministic calculator input of approximately one mebibyte once. The four benchmark
 * methods reuse that immutable input and differ only in combinator versus hand-written entry and value versus event
 * mode.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.Throughput)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class CombinatorBenchmark {

    /**
     * Target source size in UTF-16 units.
     */
    static final int SOURCE_SIZE = 1 << 20;

    /**
     * Repeated calculator fragment.
     */
    @NotNull
    private static final String FRAGMENT = "(12 + 34) * 5 - 6 / 7 ^ 2 + ";

    /**
     * Shared calculator operator table.
     */
    @NotNull
    private static final OperatorTable TABLE = OperatorTable.builder(BenchmarkKind.KINDS)
            .infixLeft(1, BenchmarkKind.BINARY, BenchmarkKind.PLUS, BenchmarkKind.MINUS)
            .infixLeft(2, BenchmarkKind.BINARY, BenchmarkKind.STAR, BenchmarkKind.SLASH)
            .infixRight(3, BenchmarkKind.BINARY, BenchmarkKind.CARET)
            .build();

    /**
     * Shared arithmetic reduction callbacks.
     */
    @NotNull
    private static final ArithmeticValues VALUES = new ArithmeticValues();

    /**
     * Shared immutable combinator grammar.
     */
    @NotNull
    private static final Grammar<Long> GRAMMAR = createGrammar();

    /**
     * Stateless calculator scanner.
     */
    @NotNull
    private static final Lexer LEXER = CombinatorBenchmark::scan;

    /**
     * Prepared immutable one-mebibyte token input.
     */
    @NotNull
    private TokenBuffer tokens = tokenize("1");

    /**
     * Creates state for the JMH harness.
     */
    public CombinatorBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Builds and tokenizes the deterministic source fixture once per trial.
     */
    @Setup(Level.Trial)
    public void setUp() {
        this.setUpForSize(SOURCE_SIZE);
    }

    /**
     * Builds the same deterministic source fixture at a bounded size for benchmark smoke tests.
     *
     * @param sourceSize target source size in UTF-16 units
     * @throws IllegalArgumentException if {@code sourceSize} is less than one
     */
    void setUpForSize(final int sourceSize) {
        if (sourceSize < 1) {
            throw new IllegalArgumentException("sourceSize must be at least 1: " + sourceSize);
        }
        final StringBuilder source = new StringBuilder(sourceSize);
        while (source.length() + FRAGMENT.length() + 1 <= sourceSize) {
            source.append(FRAGMENT);
        }
        source.append('1');
        this.tokens = tokenize(source.toString());
    }

    /**
     * Parses calculator values through the compiled combinator grammar.
     *
     * @return the complete value-mode result
     */
    @NotNull
    @Benchmark
    public ParseResult<Long> combinatorValues() {
        return GRAMMAR.parse(this.tokens);
    }

    /**
     * Parses calculator values through direct core Pratt calls.
     *
     * @return the complete value-mode result
     */
    @NotNull
    @Benchmark
    public ParseResult<Long> handWrittenValues() {
        return Parsing.parse(this.tokens, parser -> parser,
                parser -> Pratt.evaluate(parser, TABLE, CombinatorBenchmark::valueAtom, VALUES));
    }

    /**
     * Parses calculator values and expression nodes through the combinator grammar.
     *
     * @return the complete event-mode result
     */
    @NotNull
    @Benchmark
    public ParseResult<Long> combinatorTree() {
        return GRAMMAR.parseTree(this.tokens, kind(BenchmarkKind.ROOT));
    }

    /**
     * Parses calculator values and expression nodes through direct core Pratt calls.
     *
     * @return the complete event-mode result
     */
    @NotNull
    @Benchmark
    public ParseResult<Long> handWrittenTree() {
        return Parsing.parse(this.tokens, ParseOptions.tree(), Diagnostics.create(), parser -> parser, parser -> {
            final Marker root = parser.open();
            final Long value = Pratt.evaluateWithNodes(
                    parser, TABLE, CombinatorBenchmark::nodeAtom, VALUES);
            root.complete(kind(BenchmarkKind.ROOT));
            return value;
        });
    }

    /**
     * Builds the recursive combinator calculator grammar.
     *
     * @return the reusable immutable grammar
     */
    @NotNull
    private static Grammar<Long> createGrammar() {
        final SyntaxRef<Long> expression = Combinators.ref("expr");
        final Syntax<Long> number = Combinators.text(kind(BenchmarkKind.NUMBER)).map(Long::parseLong);
        final Syntax<Long> group = Combinators.token(kind(BenchmarkKind.LP)).then(expression)
                .followedBy(Combinators.token(kind(BenchmarkKind.RP)));
        expression.set(Combinators.expression(TABLE, Combinators.anyOf(number, group), VALUES));
        return Grammar.of(BenchmarkKind.KINDS.vocabulary(), expression);
    }

    /**
     * Parses one number or recursively parenthesized value atom.
     *
     * @param parser the active parser
     * @return the atom value, or {@code null} when absent
     */
    @Nullable
    private static Long valueAtom(@NotNull final Parser parser) {
        if (parser.at(kind(BenchmarkKind.NUMBER))) {
            final Token token = parser.take(kind(BenchmarkKind.NUMBER));
            return Long.parseLong(parser.tokens().text(token.index()));
        }
        if (!parser.at(kind(BenchmarkKind.LP))) {
            return null;
        }
        parser.bump();
        final Long value = Pratt.evaluate(parser, TABLE, CombinatorBenchmark::valueAtom, VALUES);
        parser.take(kind(BenchmarkKind.RP));
        return value;
    }

    /**
     * Parses one number or recursively parenthesized event-producing atom.
     *
     * @param parser the active parser
     * @return the atom value, or {@code null} when absent
     */
    @Nullable
    private static Long nodeAtom(@NotNull final Parser parser) {
        if (parser.at(kind(BenchmarkKind.NUMBER))) {
            final Token token = parser.take(kind(BenchmarkKind.NUMBER));
            return Long.parseLong(parser.tokens().text(token.index()));
        }
        if (!parser.at(kind(BenchmarkKind.LP))) {
            return null;
        }
        parser.bump();
        final Long value = Pratt.evaluateWithNodes(parser, TABLE, CombinatorBenchmark::nodeAtom, VALUES);
        parser.take(kind(BenchmarkKind.RP));
        return value;
    }

    /**
     * Scans one calculator token.
     *
     * @param context the active lexer cursor
     * @return the registered token kind
     */
    @NotNull
    private static SyntaxKind scan(@NotNull final LexContext context) {
        final int current = context.peekCodePoint();
        if (CharClass.ASCII_DIGIT.contains(current)) {
            context.eatWhile(CharClass.ASCII_DIGIT);
            return kind(BenchmarkKind.NUMBER);
        }
        if (CharClass.HORIZONTAL_SPACE.contains(current)) {
            context.eatWhile(CharClass.HORIZONTAL_SPACE);
            return kind(BenchmarkKind.WS);
        }
        context.advance();
        return switch (current) {
            case '+' -> kind(BenchmarkKind.PLUS);
            case '-' -> kind(BenchmarkKind.MINUS);
            case '*' -> kind(BenchmarkKind.STAR);
            case '/' -> kind(BenchmarkKind.SLASH);
            case '^' -> kind(BenchmarkKind.CARET);
            case '(' -> kind(BenchmarkKind.LP);
            case ')' -> kind(BenchmarkKind.RP);
            default -> kind(BenchmarkKind.ERROR_TOKEN);
        };
    }

    /**
     * Tokenizes one complete benchmark source.
     *
     * @param text the calculator source
     * @return the immutable token buffer
     */
    @NotNull
    private static TokenBuffer tokenize(@NotNull final String text) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("combinator-benchmark.expr", text));
        return Tokenizer.tokenize(unit, BenchmarkKind.KINDS.vocabulary(), LEXER);
    }

    /**
     * Resolves one benchmark declaration through the shared enum mapping.
     *
     * @param declaration the declaration constant
     * @return the interned syntax kind
     */
    @NotNull
    private static SyntaxKind kind(@NotNull final BenchmarkKind declaration) {
        return BenchmarkKind.KINDS.kind(declaration);
    }

    /**
     * Supplies arithmetic values for the calculator table.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ArithmeticValues implements PrattValues<Long> {

        /**
         * Applies one wrapping arithmetic operation.
         *
         * @param operator the infix operator
         * @param left the left operand
         * @param right the right operand
         * @return the arithmetic result
         */
        @NotNull
        @Override
        public Long infix(@NotNull final SyntaxKind operator, @Nullable final Long left,
                          @Nullable final Long right) {
            final long lhs = left == null ? 0 : left;
            final long rhs = right == null ? 0 : right;
            return switch (operator.fixedText()) {
                case "+" -> lhs + rhs;
                case "-" -> lhs - rhs;
                case "*" -> lhs * rhs;
                case "/" -> rhs == 0 ? 0 : lhs / rhs;
                case "^" -> power(lhs, rhs);
                default -> 0L;
            };
        }

        /**
         * Computes a small integral power with wrapping multiplication.
         *
         * @param base the base
         * @param exponent the non-negative exponent
         * @return the wrapping power
         */
        private static long power(final long base, final long exponent) {
            long result = 1;
            for (long count = 0; count < exponent; count++) {
                result *= base;
            }
            return result;
        }
    }

    /**
     * Declares the calculator benchmark vocabulary.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum BenchmarkKind implements KindDeclaration {

        /**
         * Decimal number token.
         */
        NUMBER(KindSpec.token()),
        /**
         * Addition token.
         */
        PLUS(KindSpec.fixed("+")),
        /**
         * Subtraction token.
         */
        MINUS(KindSpec.fixed("-")),
        /**
         * Multiplication token.
         */
        STAR(KindSpec.fixed("*")),
        /**
         * Division token.
         */
        SLASH(KindSpec.fixed("/")),
        /**
         * Exponentiation token.
         */
        CARET(KindSpec.fixed("^")),
        /**
         * Opening parenthesis.
         */
        LP(KindSpec.fixed("(")),
        /**
         * Closing parenthesis.
         */
        RP(KindSpec.fixed(")")),
        /**
         * Whitespace trivia.
         */
        WS(KindSpec.trivia()),
        /**
         * Required error token.
         */
        ERROR_TOKEN(KindSpec.errorToken()),
        /**
         * Required EOF token.
         */
        EOF(KindSpec.eof()),
        /**
         * Driver-owned root node.
         */
        ROOT(KindSpec.node()),
        /**
         * Binary expression node.
         */
        BINARY(KindSpec.node()),
        /**
         * Required error node.
         */
        ERROR_NODE(KindSpec.errorNode());

        /**
         * Shared enum mapping and vocabulary.
         */
        @NotNull
        private static final EnumKinds<BenchmarkKind> KINDS = EnumKinds.of(BenchmarkKind.class);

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
        BenchmarkKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns properties copied during registration.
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
