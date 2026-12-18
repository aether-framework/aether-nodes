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

import de.splatgames.aether.nodes.LanguageResult;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.grammar.ParserBase;
import de.splatgames.aether.nodes.parse.grammar.Pratt;
import de.splatgames.aether.nodes.parse.grammar.PrattValues;
import de.splatgames.aether.nodes.tree.RecordTrees;
import de.splatgames.aether.nodes.tree.Strategy;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandles;
import java.util.Objects;

/**
 * Parses the calculator grammar into records and processes them with iterative tree utilities.
 *
 * <p>The lexer, token kinds and operator table are exactly those of {@link Calculator}; only the Pratt reduction values
 * change. The example then demonstrates deterministic dumps, stack-safe folds, bottom-up rewriting with identity
 * preservation and structural equality that does not invoke recursive record methods.
 *
 * <p>{@link Missing} is a recovery value for an operand whose syntax error has already been reported. A malformed input
 * therefore still yields a useful partial tree whenever an outer expression exists.
 *
 * <h2>Thread safety</h2>
 * All shared state is immutable. Parsing and every tree operation allocate independent traversal state and may run
 * concurrently.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Calculator
 */
public final class CalcTrees {

    /**
     * Marks every record that can occur in a calculator expression.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    sealed interface Expr permits Num, Neg, Add, Sub, Mul, Missing {
    }

    /**
     * Stores a decimal literal value.
     *
     * @param value the decoded value, or zero after a literal-overflow diagnostic
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Num(long value) implements Expr {
    }

    /**
     * Stores unary negation.
     *
     * @param operand the recovered operand
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Neg(@NotNull Expr operand) implements Expr {

        /**
         * Rejects a null operand.
         *
         * @throws NullPointerException if {@code operand} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Neg {
            Objects.requireNonNull(operand, "operand");
        }
    }

    /**
     * Stores addition operands.
     *
     * @param left the recovered left operand
     * @param right the recovered right operand
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Add(@NotNull Expr left, @NotNull Expr right) implements Expr {

        /**
         * Rejects null operands.
         *
         * @throws NullPointerException if an operand is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Add {
            Objects.requireNonNull(left, "left");
            Objects.requireNonNull(right, "right");
        }
    }

    /**
     * Stores subtraction operands.
     *
     * @param left the recovered left operand
     * @param right the recovered right operand
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Sub(@NotNull Expr left, @NotNull Expr right) implements Expr {

        /**
         * Rejects null operands.
         *
         * @throws NullPointerException if an operand is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Sub {
            Objects.requireNonNull(left, "left");
            Objects.requireNonNull(right, "right");
        }
    }

    /**
     * Stores multiplication operands.
     *
     * @param left the recovered left operand
     * @param right the recovered right operand
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Mul(@NotNull Expr left, @NotNull Expr right) implements Expr {

        /**
         * Rejects null operands.
         *
         * @throws NullPointerException if an operand is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Mul {
            Objects.requireNonNull(left, "left");
            Objects.requireNonNull(right, "right");
        }
    }

    /**
     * Represents an operand already diagnosed as missing.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Missing() implements Expr {
    }

    // @formatter:off
    // @start region="calcTreesSetup"
    /**
     * Reflective record adapter authorized by the declaring class's lookup.
     */
    @NotNull
    static final RecordTrees<Expr> TREES = RecordTrees.of(Expr.class, MethodHandles.lookup());
    // @end
    // @formatter:on

    /**
     * Builds expression records for each Pratt operator reduction.
     */
    @NotNull
    @SuppressWarnings("NotJavadoc")
    private static final PrattValues<Expr> SYNTAX = new PrattValues<>() {

        /**
         * Builds one binary expression.
         *
         * @param operator the declared binary operator
         * @param left the left operand, or {@code null} after recovery
         * @param right the right operand, or {@code null} after recovery
         * @return a non-null recovered expression
         * @throws IllegalStateException if the table supplies a non-infix operator
         */
        @NotNull
        @Override
        public Expr infix(@NotNull final SyntaxKind operator, @Nullable final Expr left,
                          @Nullable final Expr right) {
            return switch (Calculator.Kind.KINDS.require(operator)) {
                case PLUS -> new Add(orMissing(left), orMissing(right));
                case MINUS -> new Sub(orMissing(left), orMissing(right));
                case STAR -> new Mul(orMissing(left), orMissing(right));
                default -> throw new IllegalStateException("not an infix operator: " + operator);
            };
        }

        /**
         * Builds one unary expression.
         *
         * @param operator the declared prefix operator
         * @param operand the operand, or {@code null} after recovery
         * @return a non-null recovered expression
         * @throws IllegalStateException if the table supplies a non-prefix operator
         */
        @NotNull
        @Override
        public Expr prefix(@NotNull final SyntaxKind operator, @Nullable final Expr operand) {
            return switch (Calculator.Kind.KINDS.require(operator)) {
                case MINUS -> new Neg(orMissing(operand));
                default -> throw new IllegalStateException("not a prefix operator: " + operator);
            };
        }
    };

    /**
     * Parses calculator input into expression records.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class ExprParser extends ParserBase<Calculator.Kind> {

        /**
         * Binds record construction to one parser.
         *
         * @param parser the single-use parser cursor
         */
        ExprParser(@NotNull final Parser parser) {
            super(parser, Calculator.Kind.KINDS);
        }

        /**
         * Parses one complete expression and reports a missing atom.
         *
         * @return the recovered expression, or {@code null} when no expression could be formed
         */
        @Nullable
        Expr expression() {
            final Expr result = Pratt.evaluate(this.parser(), Calculator.OPERATORS, this::atom, SYNTAX);
            if (result == null) {
                this.parser().errorExpected();
            }
            return result;
        }

        /**
         * Parses a literal or parenthesized expression into records.
         *
         * <p>The control flow deliberately matches {@code Calculator.CalcParser.atom}; only the produced value differs.
         *
         * @param parser the active parser supplied by the Pratt driver
         * @return the atom record, or {@code null} when the current token cannot begin one
         */
        @Nullable
        private Expr atom(@NotNull final Parser parser) {
            if (this.at(Calculator.Kind.NUMBER)) {
                return new Num(this.takeLong(Calculator.Kind.NUMBER));
            }
            if (!this.eat(Calculator.Kind.L_PAREN)) {
                return null;
            }
            final Expr inner = Pratt.evaluate(parser, Calculator.OPERATORS, this::atom, SYNTAX);
            if (inner == null) {
                this.parser().errorExpected();
            }
            this.expect(Calculator.Kind.R_PAREN);
            return orMissing(inner);
        }
    }

    // @formatter:off
    // @start region="calcTreesFold"
    /**
     * Folds binary operations whose two children are numeric literals.
     */
    @NotNull
    static final Strategy<Expr> CONSTANT_FOLD = Strategy.<Expr, Add>rule(Add.class, add -> {
        if (add.left() instanceof Num left && add.right() instanceof Num right) {
            return new Num(left.value() + right.value());
        }
        return null;
    }).orElse(Strategy.rule(Sub.class, subtract -> {
        if (subtract.left() instanceof Num left && subtract.right() instanceof Num right) {
            return new Num(left.value() - right.value());
        }
        return null;
    })).orElse(Strategy.rule(Mul.class, multiply -> {
        if (multiply.left() instanceof Num left && multiply.right() instanceof Num right) {
            return new Num(left.value() * right.value());
        }
        return null;
    }));
    // @end
    // @formatter:on

    /**
     * Prevents construction of the program container.
     */
    private CalcTrees() {
    }

    /**
     * Parses one calculator input into the record expression family.
     *
     * @param text the complete calculator input
     * @return a finished result containing a recovered record tree when one can be formed
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    public static LanguageResult<Expr> parse(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        return Calculator.CALC.parseValue(text, ExprParser::new, ExprParser::expression);
    }

    // @formatter:off
    // @start region="calcTreesEvaluate"
    /**
     * Evaluates a record expression with an iterative post-order fold.
     *
     * <p>A missing recovery node contributes zero. Arithmetic follows Java {@code long} wrap-around semantics.
     *
     * @param root the expression root
     * @return the evaluated value
     * @throws NullPointerException if {@code root} is {@code null}
     */
    public static long evaluate(@NotNull final Expr root) {
        Objects.requireNonNull(root, "root");
        return TREES.traversal().fold(root, (node, values) -> switch (node) {
            case Num num -> num.value();
            case Neg _ -> -values.get(0);
            case Add _ -> values.get(0) + values.get(1);
            case Sub _ -> values.get(0) - values.get(1);
            case Mul _ -> values.get(0) * values.get(1);
            case Missing _ -> 0L;
        });
    }
    // @end
    // @formatter:on

    /**
     * Rewrites every foldable binary subtree from the leaves upward.
     *
     * <p>When no rule changes any node, the original root instance is returned.
     *
     * @param root the expression root
     * @return the folded root or the unchanged input instance
     * @throws NullPointerException if {@code root} is {@code null}
     */
    @NotNull
    public static Expr fold(@NotNull final Expr root) {
        Objects.requireNonNull(root, "root");
        return TREES.rewriter().bottomUp(root, CONSTANT_FOLD);
    }

    /**
     * Builds a left-deep chain without invoking recursive record methods.
     *
     * @param length the number of additions after the initial zero
     * @return a chain evaluating to {@code length}
     * @throws IllegalArgumentException if {@code length} is negative
     */
    @NotNull
    static Expr chain(final int length) {
        if (length < 0) {
            throw new IllegalArgumentException("length must be non-negative: " + length);
        }
        Expr result = new Num(0);
        for (int index = 0; index < length; index++) {
            result = new Add(result, new Num(1));
        }
        return result;
    }

    /**
     * Prints record dumps, evaluation and rewriting results for representative expressions.
     *
     * @param args ignored command-line arguments
     * @throws NullPointerException if {@code args} is {@code null}
     */
    @SuppressWarnings("ReferenceEquality")
    public static void main(@NotNull final String[] args) {
        Objects.requireNonNull(args, "args");
        final Expr first = parse("1 + 2 * -3").valueOrThrow();
        IO.println(TREES.dump(first));
        IO.println(evaluate(first));
        IO.println(fold(first) == first);

        final Expr folded = fold(parse("1 + 2 * 3").valueOrThrow());
        IO.println(TREES.dump(folded));

        final Expr deep = chain(100_000);
        IO.println(evaluate(deep));
        IO.println(TREES.equal(deep, chain(100_000)));
    }

    /**
     * Converts a missing operand into a dedicated recovery record.
     *
     * @param expression the parsed expression, or {@code null} after a diagnostic
     * @return the expression or a new missing marker
     */
    @NotNull
    private static Expr orMissing(@Nullable final Expr expression) {
        return expression == null ? new Missing() : expression;
    }
}
