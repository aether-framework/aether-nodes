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

import org.jetbrains.annotations.NotNull;

import java.math.BigInteger;
import java.util.Objects;

/**
 * Supplies an independent, bounded-depth oracle for generated integer-condition expressions.
 *
 * <p>The implementation uses {@link BigInteger} values reduced modulo 2^64 rather than the production evaluator's
 * wrapping {@code long} arithmetic. Generated fuzz trees are shallow, so recursive evaluation here is intentional.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ReferenceConditionEvaluator {

    /**
     * Unsigned modulus for the preprocessor's 64-bit value domain.
     */
    @NotNull
    private static final BigInteger MODULUS = BigInteger.ONE.shiftLeft(64);

    /**
     * Highest representable signed value.
     */
    @NotNull
    private static final BigInteger SIGNED_MAX = BigInteger.ONE.shiftLeft(63).subtract(BigInteger.ONE);

    /**
     * Mask selecting the low 64 bits.
     */
    @NotNull
    private static final BigInteger MASK = MODULUS.subtract(BigInteger.ONE);

    /**
     * Prevents construction of the oracle holder.
     */
    private ReferenceConditionEvaluator() {
    }

    /**
     * Evaluates one generated expression as a preprocessor truth value.
     *
     * @param expression generated expression tree
     * @return whether its 64-bit value is nonzero
     */
    static boolean evaluate(@NotNull final Expression expression) {
        return value(Objects.requireNonNull(expression, "expression")).truth();
    }

    /**
     * Renders one generated expression with explicit parentheses around every operation.
     *
     * @param expression generated expression tree
     * @return valid token-level condition text
     */
    @NotNull
    static String render(@NotNull final Expression expression) {
        Objects.requireNonNull(expression, "expression");
        if (expression instanceof final Literal literal) {
            return literal.spelling();
        }
        if (expression instanceof final Unary unary) {
            return '(' + unary.operator().spelling() + render(unary.operand()) + ')';
        }
        if (expression instanceof final Binary binary) {
            return '(' + render(binary.left()) + ' ' + binary.operator().spelling() + ' '
                    + render(binary.right()) + ')';
        }
        final Conditional conditional = (Conditional) expression;
        return '(' + render(conditional.condition()) + " ? " + render(conditional.whenTrue())
                + " : " + render(conditional.whenFalse()) + ')';
    }

    /**
     * Evaluates one expression into normalized bits and signedness.
     *
     * @param expression expression tree
     * @return normalized reference value
     */
    @NotNull
    private static Value value(@NotNull final Expression expression) {
        if (expression instanceof final Literal literal) {
            return new Value(literal.bits(), literal.unsigned());
        }
        if (expression instanceof final Unary unary) {
            return unary(unary.operator(), value(unary.operand()));
        }
        if (expression instanceof final Binary binary) {
            return binary(binary);
        }
        final Conditional conditional = (Conditional) expression;
        final Value condition = value(conditional.condition());
        final Value whenTrue = value(conditional.whenTrue());
        final Value whenFalse = value(conditional.whenFalse());
        final boolean unsigned = whenTrue.unsigned() || whenFalse.unsigned();
        final Value selected = condition.truth() ? whenTrue : whenFalse;
        return new Value(selected.bits(), unsigned);
    }

    /**
     * Applies one unary operation.
     *
     * @param operator unary operator
     * @param operand evaluated operand
     * @return normalized result
     */
    @NotNull
    private static Value unary(@NotNull final UnaryOperator operator, @NotNull final Value operand) {
        return switch (operator) {
            case PLUS -> operand;
            case MINUS -> new Value(operand.bits().negate(), operand.unsigned());
            case NOT -> truth(!operand.truth());
            case COMPLEMENT -> new Value(operand.bits().xor(MASK), operand.unsigned());
        };
    }

    /**
     * Applies one binary operation, preserving short-circuit truth semantics.
     *
     * @param expression binary expression
     * @return normalized result
     */
    @NotNull
    private static Value binary(@NotNull final Binary expression) {
        final Value left = value(expression.left());
        if (expression.operator() == BinaryOperator.LOGICAL_AND && !left.truth()) {
            return truth(false);
        }
        if (expression.operator() == BinaryOperator.LOGICAL_OR && left.truth()) {
            return truth(true);
        }
        final Value right = value(expression.right());
        return switch (expression.operator()) {
            case MULTIPLY -> arithmetic(left, right, Arithmetic.MULTIPLY);
            case DIVIDE -> arithmetic(left, right, Arithmetic.DIVIDE);
            case REMAINDER -> arithmetic(left, right, Arithmetic.REMAINDER);
            case ADD -> arithmetic(left, right, Arithmetic.ADD);
            case SUBTRACT -> arithmetic(left, right, Arithmetic.SUBTRACT);
            case SHIFT_LEFT -> shift(left, right, true);
            case SHIFT_RIGHT -> shift(left, right, false);
            case LESS -> truth(compare(left, right) < 0);
            case LESS_EQUAL -> truth(compare(left, right) <= 0);
            case GREATER -> truth(compare(left, right) > 0);
            case GREATER_EQUAL -> truth(compare(left, right) >= 0);
            case EQUAL -> truth(left.bits().equals(right.bits()));
            case NOT_EQUAL -> truth(!left.bits().equals(right.bits()));
            case BIT_AND -> commonBits(left, right, left.bits().and(right.bits()));
            case BIT_XOR -> commonBits(left, right, left.bits().xor(right.bits()));
            case BIT_OR -> commonBits(left, right, left.bits().or(right.bits()));
            case LOGICAL_AND -> truth(right.truth());
            case LOGICAL_OR -> truth(right.truth());
        };
    }

    /**
     * Applies arithmetic after the usual signed/unsigned conversion.
     *
     * @param left left value
     * @param right right value
     * @param operation arithmetic operation
     * @return normalized result
     */
    @NotNull
    private static Value arithmetic(@NotNull final Value left,
            @NotNull final Value right,
            @NotNull final Arithmetic operation) {
        final boolean unsigned = left.unsigned() || right.unsigned();
        final BigInteger first = numeric(left, unsigned);
        final BigInteger second = numeric(right, unsigned);
        final BigInteger result = switch (operation) {
            case ADD -> first.add(second);
            case SUBTRACT -> first.subtract(second);
            case MULTIPLY -> first.multiply(second);
            case DIVIDE -> second.signum() == 0 ? BigInteger.ZERO : first.divide(second);
            case REMAINDER -> second.signum() == 0 ? BigInteger.ZERO : first.remainder(second);
        };
        return new Value(result, unsigned);
    }

    /**
     * Applies the framework's deterministic shift-count rules.
     *
     * @param left shifted value
     * @param right count value
     * @param leftward whether the original operator shifts left
     * @return normalized shifted value
     */
    @NotNull
    private static Value shift(@NotNull final Value left,
            @NotNull final Value right,
            final boolean leftward) {
        boolean effectiveLeft = leftward;
        BigInteger count = right.unsigned() ? right.bits() : right.signed();
        if (count.signum() < 0) {
            effectiveLeft = !effectiveLeft;
            count = count.negate();
        }
        if (count.compareTo(BigInteger.valueOf(64)) >= 0) {
            if (effectiveLeft || left.unsigned() || left.signed().signum() >= 0) {
                return new Value(BigInteger.ZERO, left.unsigned());
            }
            return new Value(MASK, false);
        }
        final int distance = count.intValue();
        if (effectiveLeft) {
            return new Value(left.bits().shiftLeft(distance), left.unsigned());
        }
        final BigInteger result = left.unsigned()
                ? left.bits().shiftRight(distance) : left.signed().shiftRight(distance);
        return new Value(result, left.unsigned());
    }

    /**
     * Compares values in their common signed or unsigned type.
     *
     * @param left left value
     * @param right right value
     * @return negative, zero, or positive comparison result
     */
    private static int compare(@NotNull final Value left, @NotNull final Value right) {
        final boolean unsigned = left.unsigned() || right.unsigned();
        return numeric(left, unsigned).compareTo(numeric(right, unsigned));
    }

    /**
     * Selects one value's signed or unsigned mathematical interpretation.
     *
     * @param value normalized value
     * @param unsigned common-type signedness
     * @return mathematical operand
     */
    @NotNull
    private static BigInteger numeric(@NotNull final Value value, final boolean unsigned) {
        return unsigned ? value.bits() : value.signed();
    }

    /**
     * Creates a bitwise result in the operands' common type.
     *
     * @param left left value
     * @param right right value
     * @param bits result bits
     * @return normalized common-type value
     */
    @NotNull
    private static Value commonBits(@NotNull final Value left,
            @NotNull final Value right,
            @NotNull final BigInteger bits) {
        return new Value(bits, left.unsigned() || right.unsigned());
    }

    /**
     * Creates a signed zero-or-one truth result.
     *
     * @param truth selected truth value
     * @return signed zero or one
     */
    @NotNull
    private static Value truth(final boolean truth) {
        return new Value(truth ? BigInteger.ONE : BigInteger.ZERO, false);
    }

    /**
     * Marks nodes accepted by the independent oracle.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    interface Expression {
    }

    /**
     * Stores one already-decoded integer or character constant.
     *
     * @param spelling valid source spelling
     * @param bits mathematical value reduced modulo 2^64
     * @param unsigned whether the constant has unsigned type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Literal(@NotNull String spelling, @NotNull BigInteger bits, boolean unsigned) implements Expression {

        /**
         * Validates and normalizes one literal.
         *
         * @throws NullPointerException if a component is {@code null}
         * @throws IllegalArgumentException if {@code spelling} is empty
         */
        @SuppressWarnings("RequireJavadocComplete")
        Literal {
            Objects.requireNonNull(spelling, "spelling");
            Objects.requireNonNull(bits, "bits");
            if (spelling.isEmpty()) {
                throw new IllegalArgumentException("literal spelling is empty");
            }
            bits = bits.mod(MODULUS);
        }
    }

    /**
     * Stores one unary operation.
     *
     * @param operator unary operator
     * @param operand operand expression
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Unary(@NotNull UnaryOperator operator, @NotNull Expression operand) implements Expression {

        /**
         * Validates record components.
         */
        @SuppressWarnings("RequireJavadocComplete")
        Unary {
            Objects.requireNonNull(operator, "operator");
            Objects.requireNonNull(operand, "operand");
        }
    }

    /**
     * Stores one binary operation.
     *
     * @param operator binary operator
     * @param left left operand
     * @param right right operand
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Binary(@NotNull BinaryOperator operator,
            @NotNull Expression left,
            @NotNull Expression right) implements Expression {

        /**
         * Validates record components.
         */
        @SuppressWarnings("RequireJavadocComplete")
        Binary {
            Objects.requireNonNull(operator, "operator");
            Objects.requireNonNull(left, "left");
            Objects.requireNonNull(right, "right");
        }
    }

    /**
     * Stores one conditional operation.
     *
     * @param condition condition operand
     * @param whenTrue selected for a nonzero condition
     * @param whenFalse selected for a zero condition
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Conditional(@NotNull Expression condition,
            @NotNull Expression whenTrue,
            @NotNull Expression whenFalse) implements Expression {

        /**
         * Validates record components.
         */
        @SuppressWarnings("RequireJavadocComplete")
        Conditional {
            Objects.requireNonNull(condition, "condition");
            Objects.requireNonNull(whenTrue, "whenTrue");
            Objects.requireNonNull(whenFalse, "whenFalse");
        }
    }

    /**
     * Names generated unary operators.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum UnaryOperator {
        /**
         * Unary plus.
         */
        PLUS("+"),
        /**
         * Unary negation.
         */
        MINUS("-"),
        /**
         * Logical negation.
         */
        NOT("!"),
        /**
         * Bitwise complement.
         */
        COMPLEMENT("~");

        /**
         * Source spelling.
         */
        @NotNull
        private final String spelling;

        /**
         * Creates one operator.
         *
         * @param spelling source spelling
         */
        UnaryOperator(@NotNull final String spelling) {
            this.spelling = spelling;
        }

        /**
         * Returns the source spelling.
         *
         * @return operator spelling
         */
        @NotNull
        String spelling() {
            return this.spelling;
        }
    }

    /**
     * Names generated binary operators.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum BinaryOperator {
        /**
         * Multiplication.
         */
        MULTIPLY("*"),
        /**
         * Division.
         */
        DIVIDE("/"),
        /**
         * Remainder.
         */
        REMAINDER("%"),
        /**
         * Addition.
         */
        ADD("+"),
        /**
         * Subtraction.
         */
        SUBTRACT("-"),
        /**
         * Left shift.
         */
        SHIFT_LEFT("<<"),
        /**
         * Right shift.
         */
        SHIFT_RIGHT(">>"),
        /**
         * Less-than comparison.
         */
        LESS("<"),
        /**
         * Less-or-equal comparison.
         */
        LESS_EQUAL("<="),
        /**
         * Greater-than comparison.
         */
        GREATER(">"),
        /**
         * Greater-or-equal comparison.
         */
        GREATER_EQUAL(">="),
        /**
         * Equality comparison.
         */
        EQUAL("=="),
        /**
         * Inequality comparison.
         */
        NOT_EQUAL("!="),
        /**
         * Bitwise conjunction.
         */
        BIT_AND("&"),
        /**
         * Bitwise exclusive disjunction.
         */
        BIT_XOR("^"),
        /**
         * Bitwise disjunction.
         */
        BIT_OR("|"),
        /**
         * Logical conjunction.
         */
        LOGICAL_AND("&&"),
        /**
         * Logical disjunction.
         */
        LOGICAL_OR("||");

        /**
         * Source spelling.
         */
        @NotNull
        private final String spelling;

        /**
         * Creates one operator.
         *
         * @param spelling source spelling
         */
        BinaryOperator(@NotNull final String spelling) {
            this.spelling = spelling;
        }

        /**
         * Returns the source spelling.
         *
         * @return operator spelling
         */
        @NotNull
        String spelling() {
            return this.spelling;
        }
    }

    /**
     * Names arithmetic operations with common conversion rules.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Arithmetic {
        /**
         * Addition.
         */
        ADD,
        /**
         * Subtraction.
         */
        SUBTRACT,
        /**
         * Multiplication.
         */
        MULTIPLY,
        /**
         * Division.
         */
        DIVIDE,
        /**
         * Remainder.
         */
        REMAINDER
    }

    /**
     * Stores normalized low bits and preprocessor signedness.
     *
     * @param bits low 64 bits as a non-negative integer
     * @param unsigned whether the value has unsigned type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Value(@NotNull BigInteger bits, boolean unsigned) {

        /**
         * Normalizes arbitrary mathematical bits into the unsigned 64-bit range.
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Value {
            Objects.requireNonNull(bits, "bits");
            bits = bits.mod(MODULUS);
        }

        /**
         * Returns the signed two's-complement interpretation.
         *
         * @return value in the signed 64-bit range
         */
        @NotNull
        private BigInteger signed() {
            return this.bits.compareTo(SIGNED_MAX) > 0
                    ? this.bits.subtract(MODULUS) : this.bits;
        }

        /**
         * Reports whether these bits represent a true condition.
         *
         * @return whether the value is nonzero
         */
        private boolean truth() {
            return this.bits.signum() != 0;
        }
    }
}
