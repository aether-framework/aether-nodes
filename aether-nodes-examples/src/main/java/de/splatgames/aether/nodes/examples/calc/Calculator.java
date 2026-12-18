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

package de.splatgames.aether.nodes.examples.calc;

import de.splatgames.aether.nodes.Language;
import de.splatgames.aether.nodes.LanguageResult;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.NumberShape;
import de.splatgames.aether.nodes.lex.RuleLexer;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.grammar.OperatorTable;
import de.splatgames.aether.nodes.parse.grammar.ParserBase;
import de.splatgames.aether.nodes.parse.grammar.Pratt;
import de.splatgames.aether.nodes.parse.grammar.PrattValues;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Implements a compact arithmetic calculator with the level-one language facade.
 *
 * <p>The example proceeds from an enum vocabulary through a rule lexer, an immutable operator table and a
 * {@link ParserBase} grammar to a value-only parse. It accepts decimal {@code long} literals, addition, subtraction,
 * multiplication, unary minus and parentheses. Ordinary Java {@code long} arithmetic defines the result, including
 * two's-complement wrap-around. Consequently {@code 9223372036854775807 + 1} evaluates to
 * {@code -9223372036854775808}. The spelling {@code -9223372036854775808} itself reports {@code AN0103}, because the
 * unsigned literal is decoded before unary minus is applied.
 *
 * <p>Malformed input never causes the calculator grammar to throw. It returns a recovered value where possible and
 * carries diagnostics in the result. For example, {@code 1 + * 2} renders as follows:
 * <pre>
 * error[AN0200]: expected expression, found `*`
 *  --&gt; &lt;input&gt;:1:4
 *   |
 * 1 | 1 + * 2
 *   |    ^
 *
 * error: aborting due to 1 previous error
 * </pre>
 *
 * <h2>Thread safety</h2>
 * The language, operator table and arithmetic callbacks are immutable and shared safely. Every call to
 * {@link #evaluate(String)} owns its source map, tokens, parser and diagnostics, so calls may run concurrently.
 *
 * <h2>Performance</h2>
 * Lexing and parsing are linear in the input length. Each arithmetic reduction performs constant work; framework
 * defaults bound parser lookups and nesting.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CalcTrees
 * @see CalcMain
 */
public final class Calculator {

    // @formatter:off
    // @start region="calculatorKinds"
    /**
     * Declares every token and node used by the calculator.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    enum Kind implements KindDeclaration {

        /**
         * Decimal integer literal.
         */
        NUMBER(KindSpec.token().withDisplay("number")),

        /**
         * Addition token.
         */
        PLUS(KindSpec.fixed("+")),

        /**
         * Subtraction and prefix-negation token.
         */
        MINUS(KindSpec.fixed("-")),

        /**
         * Multiplication token.
         */
        STAR(KindSpec.fixed("*")),

        /**
         * Opening parenthesis.
         */
        L_PAREN(KindSpec.fixed("(")),

        /**
         * Closing parenthesis.
         */
        R_PAREN(KindSpec.fixed(")")),

        /**
         * Ignored pattern-whitespace trivia.
         */
        WHITESPACE(KindSpec.trivia()),

        /**
         * Token retaining malformed source text.
         */
        UNKNOWN(KindSpec.errorToken()),

        /**
         * Required end-of-input token.
         */
        EOF(KindSpec.eof()),

        /**
         * Infix reduction node used when the grammar runs in tree mode.
         */
        BINARY(KindSpec.node()),

        /**
         * Prefix reduction node used when the grammar runs in tree mode.
         */
        PREFIX(KindSpec.node()),

        /**
         * Required recovery node.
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
         * @param spec the immutable kind properties
         */
        Kind(@NotNull final KindSpec spec) {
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
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="calculatorOperators"
    /**
     * Defines left-associative precedence and prefix negation.
     */
    @NotNull
    static final OperatorTable OPERATORS = OperatorTable.builder(Kind.KINDS)
            .infixLeft(1, Kind.BINARY, Kind.PLUS, Kind.MINUS)
            .infixLeft(2, Kind.BINARY, Kind.STAR)
            .prefix(3, Kind.PREFIX, Kind.MINUS)
            .operandLabel("expression")
            .build();
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="calculatorValues"
    /**
     * Applies calculator arithmetic to Pratt reductions, using zero for a missing operand.
     */
    @NotNull
    @SuppressWarnings("NotJavadoc")
    private static final PrattValues<Long> ARITHMETIC = new PrattValues<>() {

        /**
         * Applies one binary operator.
         *
         * @param operator the declared binary operator
         * @param left the left value, or {@code null} after recovery
         * @param right the right value, or {@code null} after recovery
         * @return the recovered arithmetic value
         * @throws IllegalStateException if the table supplies a non-infix operator
         */
        @NotNull
        @Override
        public Long infix(@NotNull final SyntaxKind operator, @Nullable final Long left,
                          @Nullable final Long right) {
            return switch (Kind.KINDS.require(operator)) {
                case PLUS -> value(left) + value(right);
                case MINUS -> value(left) - value(right);
                case STAR -> value(left) * value(right);
                default -> throw new IllegalStateException("not an infix operator: " + operator);
            };
        }

        /**
         * Applies unary negation.
         *
         * @param operator the declared prefix operator
         * @param operand the operand, or {@code null} after recovery
         * @return the recovered negated value
         * @throws IllegalStateException if the table supplies a non-prefix operator
         */
        @NotNull
        @Override
        public Long prefix(@NotNull final SyntaxKind operator, @Nullable final Long operand) {
            return switch (Kind.KINDS.require(operator)) {
                case MINUS -> -value(operand);
                default -> throw new IllegalStateException("not a prefix operator: " + operator);
            };
        }
    };
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="calculatorGrammar"
    /**
     * Parses arithmetic expressions for one facade invocation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class CalcParser extends ParserBase<Kind> {

        /**
         * Binds the beginner grammar helpers to one parser.
         *
         * @param parser the single-use parser cursor
         */
        CalcParser(@NotNull final Parser parser) {
            super(parser, Kind.KINDS);
        }

        /**
         * Evaluates one complete Pratt expression and reports a missing atom.
         *
         * @return the recovered value, or {@code null} when no expression could be formed
         */
        @Nullable
        Long expression() {
            final Long result = Pratt.evaluate(this.parser(), OPERATORS, this::atom, ARITHMETIC);
            if (result == null) {
                this.parser().errorExpected();
            }
            return result;
        }

        /**
         * Parses a number or parenthesized expression.
         *
         * <p>The control flow deliberately matches {@code CalcTrees.ExprParser.atom}; only the produced value differs.
         *
         * @param parser the active parser supplied by the Pratt driver
         * @return the atom value, or {@code null} when the current token cannot begin one
         */
        @Nullable
        private Long atom(@NotNull final Parser parser) {
            if (this.at(Kind.NUMBER)) {
                return this.takeLong(Kind.NUMBER);
            }
            if (!this.eat(Kind.L_PAREN)) {
                return null;
            }
            final Long inner = Pratt.evaluate(parser, OPERATORS, this::atom, ARITHMETIC);
            if (inner == null) {
                this.parser().errorExpected();
            }
            this.expect(Kind.R_PAREN);
            return inner == null ? 0L : inner;
        }
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="calculatorLanguage"
    /**
     * Reusable immutable lexer and facade configuration.
     */
    @NotNull
    static final Language CALC = Language.builder(
                    "calc",
                    Kind.KINDS,
                    RuleLexer.builder(Kind.KINDS)
                            .whitespace(CharClass.PATTERN_WHITE_SPACE, Kind.WHITESPACE)
                            .number(NumberShape.decimalInteger(), Kind.NUMBER)
                            .punctuation()
                            .build())
            .build();
    // @end
    // @formatter:on

    /**
     * Prevents construction of the program container.
     */
    private Calculator() {
    }

    /**
     * Converts a missing malformed-input operand into the calculator's recovery value.
     *
     * @param value the parsed value, or {@code null} after a syntax error
     * @return the value or zero when it is missing
     */
    private static long value(@Nullable final Long value) {
        return value == null ? 0L : value;
    }

    /**
     * Evaluates one complete arithmetic input and retains any diagnostics as values.
     *
     * <p>The returned result uses status {@code COMPLETE} for a successful expression, {@code INCOMPLETE} when every
     * error is at the end of input, and {@code INVALID} for other malformed text. A recovered value can coexist with an
     * error; callers must inspect {@link LanguageResult#hasErrors()} before treating it as successful.
     *
     * @param text the complete arithmetic input
     * @return a finished value result with its private source lineage
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    public static LanguageResult<Long> evaluate(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        return CALC.parseValue(text, CalcParser::new, CalcParser::expression);
    }

    // @formatter:off
    // @start region="calculatorMain"
    /**
     * Evaluates command-line arguments joined by spaces, or a built-in expression when none are supplied.
     *
     * <p>Diagnostics are printed to standard error and malformed input exits with status one. Successful values are
     * printed to standard output.
     *
     * @param args expression fragments; quoting the complete expression is optional
     * @throws NullPointerException if {@code args} is {@code null}
     */
    public static void main(@NotNull final String[] args) {
        Objects.requireNonNull(args, "args");
        final String input = args.length == 0 ? "1 + 2 * (3 - -4)" : String.join(" ", args);
        final LanguageResult<Long> result = evaluate(input);
        if (result.hasErrors()) {
            result.printDiagnostics();
            System.exit(1);
        }
        IO.println(result.value());
    }
    // @end
    // @formatter:on
}
