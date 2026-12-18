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

package de.splatgames.aether.nodes.preprocess.token.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Parses and evaluates a preprocessor integer expression without using the Java call stack.
 *
 * <p>The parser is a shunting-yard implementation that builds an index-addressed node array. Evaluation uses parallel
 * explicit stacks and visits both conditional arms so the common signedness is known, while a liveness bit suppresses
 * arithmetic and identifier diagnostics in short-circuited operands. Syntax has already been classified by the public
 * evaluator; malformed token order is returned as {@link SyntaxError}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class IntegerExpression {

    /**
     * Number of parse or evaluation operations between cancellation checks.
     */
    private static final int POLL_MASK = 1023;

    /**
     * Parsed nodes in construction order, with the root last.
     */
    @NotNull private final List<Node> nodes;
    /**
     * Root node index.
     */
    private final int root;

    /**
     * Creates one parsed expression.
     *
     * @param nodes parsed nodes
     * @param root root node index
     */
    private IntegerExpression(@NotNull final List<Node> nodes, final int root) {
        this.nodes = List.copyOf(nodes);
        this.root = root;
    }

    /**
     * Stores one 64-bit preprocessor value.
     *
     * @param bits two's-complement or unsigned magnitude bits
     * @param unsigned whether operations interpret the bits as unsigned
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Value(long bits, boolean unsigned) {

        /**
         * Reports whether the represented value is nonzero.
         *
         * @return whether any bit is set
         */
        @Contract(pure = true)
        public boolean truth() {
            return this.bits != 0;
        }
    }

    /**
     * Describes one already-classified expression token.
     *
     * <p>Exactly one of {@code value}, {@code identifier}, and {@code operator} is non-null. Literal overflow remains
     * on the value token so evaluation can report it only when that operand is live.
     *
     * @param value literal or pre-evaluated defined result
     * @param identifier unresolved identifier spelling
     * @param operator canonical operator spelling
     * @param display exact token spelling used in diagnostics
     * @param span token location
     * @param overflow whether the literal exceeded 64 unsigned bits
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Input(@Nullable Value value,
            @Nullable String identifier,
            @Nullable String operator,
            @NotNull String display,
            @NotNull Span span,
            boolean overflow) {

        /**
         * Validates the exclusive token classification.
         *
         * @throws NullPointerException if {@code span} is {@code null}
         * @throws IllegalArgumentException if the token has zero or multiple classifications, or a non-literal
         *         overflows
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Input {
            Objects.requireNonNull(display, "display");
            Objects.requireNonNull(span, "span");
            final int classifications = (value == null ? 0 : 1)
                    + (identifier == null ? 0 : 1)
                    + (operator == null ? 0 : 1);
            if (classifications != 1) {
                throw new IllegalArgumentException("input must have exactly one classification");
            }
            if (overflow && value == null) {
                throw new IllegalArgumentException("only a value input may carry literal overflow");
            }
        }

        /**
         * Creates one value token.
         *
         * @param value classified value
         * @param spelling exact token spelling
         * @param span token location
         * @param overflow whether the literal exceeded 64 unsigned bits
         * @return a new value input
         * @throws NullPointerException if a reference argument is {@code null}
         */
        @NotNull
        @Contract(value = "_, _, _, _ -> new", pure = true)
        public static Input value(@NotNull final Value value,
                @NotNull final String spelling,
                @NotNull final Span span,
                final boolean overflow) {
            return new Input(
                    Objects.requireNonNull(value, "value"), null, null,
                    Objects.requireNonNull(spelling, "spelling"), span, overflow);
        }

        /**
         * Creates one unresolved identifier token.
         *
         * @param identifier exact spelling
         * @param span token location
         * @return a new identifier input
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Contract(value = "_, _ -> new", pure = true)
        public static Input identifier(@NotNull final String identifier,
                @NotNull final Span span) {
            return new Input(
                    null, Objects.requireNonNull(identifier, "identifier"), null,
                    identifier, span, false);
        }

        /**
         * Creates one operator token.
         *
         * @param operator canonical spelling
         * @param span token location
         * @return a new operator input
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Contract(value = "_, _ -> new", pure = true)
        public static Input operator(@NotNull final String operator,
                @NotNull final Span span) {
            return new Input(
                    null, null, Objects.requireNonNull(operator, "operator"),
                    operator, span, false);
        }

    }

    /**
     * Returns either one parsed expression or its first token-order error.
     *
     * @param expression parsed expression, or {@code null}
     * @param error syntax error, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ParseResult(@Nullable IntegerExpression expression,
            @Nullable SyntaxError error) {

        /**
         * Validates exclusive success and failure values.
         *
         * @throws IllegalArgumentException if both or neither component is present
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ParseResult {
            if ((expression == null) == (error == null)) {
                throw new IllegalArgumentException("parse result must contain exactly one outcome");
            }
        }
    }

    /**
     * Describes the first malformed token-order condition.
     *
     * @param detail diagnostic detail without a trailing period
     * @param anchor token that caused or opened the malformed construct
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record SyntaxError(@NotNull String detail,
            @NotNull Span anchor) {

        /**
         * Rejects null components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public SyntaxError {
            Objects.requireNonNull(detail, "detail");
            Objects.requireNonNull(anchor, "anchor");
        }
    }

    /**
     * Receives evaluation problems in live left-to-right order.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface ProblemSink {

        /**
         * Reports division or remainder by zero.
         *
         * @param operator operator location
         */
        void divisionByZero(@NotNull final Span operator);

        /**
         * Reports a literal or signed operation overflow.
         *
         * @param location literal or operator location
         */
        void overflow(@NotNull final Span location);

        /**
         * Reports an unresolved live identifier.
         *
         * @param location identifier location
         * @param name exact identifier spelling
         */
        void undefined(@NotNull final Span location, @NotNull final String name);
    }

    /**
     * Parses classified input with C conditional-expression precedence.
     *
     * @param input classified significant tokens
     * @param cancellation effective cancellation signal
     * @return parsed expression or first token-order error
     * @throws NullPointerException if an argument or input element is {@code null}
     * @throws IllegalArgumentException if an input names an unsupported operator
     */
    @NotNull
    public static ParseResult parse(@NotNull final List<Input> input,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(cancellation, "cancellation");
        final ArrayList<Node> nodes = new ArrayList<>(input.size());
        final int[] operands = new int[input.size() + 1];
        int operandSize = 0;
        final Pending[] operators = new Pending[input.size() + 1];
        int operatorSize = 0;
        boolean expectOperand = true;
        Input previous = null;
        int operations = 0;

        for (int index = 0; index < input.size(); index++) {
            poll(cancellation, operations++);
            final Input token = Objects.requireNonNull(input.get(index), "input element");
            if (token.operator == null) {
                if (!expectOperand) {
                    return invalid("missing binary operator before " + token.display(), token.span);
                }
                final Node node = token.value != null
                        ? Node.value(token.value, token.span, token.overflow)
                        : Node.identifier(Objects.requireNonNull(token.identifier, "identifier"), token.span);
                operands[operandSize++] = add(nodes, node);
                expectOperand = false;
                previous = token;
                continue;
            }

            final String symbol = token.operator;
            if ("(".equals(symbol)) {
                if (!expectOperand) {
                    return invalid("missing binary operator before (", token.span);
                }
                operators[operatorSize++] = new Pending("(", token.span);
                previous = token;
                continue;
            }
            if (")".equals(symbol)) {
                if (expectOperand) {
                    if (previous != null && isOperation(previous.operator)) {
                        return invalid("operator " + displayOperator(previous.operator)
                                + " has no right operand", previous.span);
                    }
                    return invalid("operator ) has no left operand", token.span);
                }
                boolean matched = false;
                while (operatorSize > 0) {
                    poll(cancellation, operations++);
                    final Pending pending = operators[operatorSize - 1];
                    if ("(".equals(pending.operator)) {
                        operatorSize--;
                        matched = true;
                        break;
                    }
                    if ("?".equals(pending.operator)) {
                        return invalid("? without following :", pending.span);
                    }
                    operatorSize--;
                    final ApplyResult applied = apply(nodes, operands, operandSize, pending);
                    if (applied.error != null) {
                        return new ParseResult(null, applied.error);
                    }
                    operandSize = applied.operandSize;
                }
                if (!matched) {
                    return invalid("missing ( in condition", token.span);
                }
                expectOperand = false;
                previous = token;
                continue;
            }
            if ("?".equals(symbol)) {
                if (expectOperand) {
                    return invalid("operator ? has no left operand", token.span);
                }
                while (operatorSize > 0 && shouldPop(operators[operatorSize - 1].operator, "?:")) {
                    poll(cancellation, operations++);
                    final Pending pending = operators[--operatorSize];
                    final ApplyResult applied = apply(nodes, operands, operandSize, pending);
                    if (applied.error != null) {
                        return new ParseResult(null, applied.error);
                    }
                    operandSize = applied.operandSize;
                }
                operators[operatorSize++] = new Pending("?", token.span);
                expectOperand = true;
                previous = token;
                continue;
            }
            if (":".equals(symbol)) {
                if (expectOperand) {
                    if (previous != null && isOperation(previous.operator)) {
                        return invalid("operator " + displayOperator(previous.operator)
                                + " has no right operand", previous.span);
                    }
                    return invalid(": without preceding ?", token.span);
                }
                boolean matched = false;
                while (operatorSize > 0) {
                    poll(cancellation, operations++);
                    final Pending pending = operators[--operatorSize];
                    if ("?".equals(pending.operator)) {
                        operators[operatorSize++] = new Pending("?:", pending.span);
                        matched = true;
                        break;
                    }
                    if ("(".equals(pending.operator)) {
                        operators[operatorSize++] = pending;
                        break;
                    }
                    final ApplyResult applied = apply(nodes, operands, operandSize, pending);
                    if (applied.error != null) {
                        return new ParseResult(null, applied.error);
                    }
                    operandSize = applied.operandSize;
                }
                if (!matched) {
                    return invalid(": without preceding ?", token.span);
                }
                expectOperand = true;
                previous = token;
                continue;
            }

            if (!expectOperand && ("!".equals(symbol) || "~".equals(symbol))) {
                return invalid("missing binary operator before " + symbol, token.span);
            }
            final boolean unary = expectOperand && isUnary(symbol);
            if (expectOperand && !unary) {
                return invalid("operator " + symbol + " has no left operand", token.span);
            }
            final String operation = unary && ("+".equals(symbol) || "-".equals(symbol))
                    ? "u" + symbol : symbol;
            while (operatorSize > 0 && shouldPop(operators[operatorSize - 1].operator, operation)) {
                poll(cancellation, operations++);
                final Pending pending = operators[--operatorSize];
                final ApplyResult applied = apply(nodes, operands, operandSize, pending);
                if (applied.error != null) {
                    return new ParseResult(null, applied.error);
                }
                operandSize = applied.operandSize;
            }
            operators[operatorSize++] = new Pending(operation, token.span);
            expectOperand = true;
            previous = token;
        }

        if (expectOperand) {
            if (previous == null) {
                throw new IllegalArgumentException("input must not be empty");
            }
            return invalid("operator " + displayOperator(previous.operator)
                    + " has no right operand", previous.span);
        }
        while (operatorSize > 0) {
            poll(cancellation, operations++);
            final Pending pending = operators[--operatorSize];
            if ("(".equals(pending.operator)) {
                return invalid("missing ) in condition", pending.span);
            }
            if ("?".equals(pending.operator)) {
                return invalid("? without following :", pending.span);
            }
            final ApplyResult applied = apply(nodes, operands, operandSize, pending);
            if (applied.error != null) {
                return new ParseResult(null, applied.error);
            }
            operandSize = applied.operandSize;
        }
        if (operandSize != 1) {
            final Input token = input.get(input.size() - 1);
            return invalid("missing binary operator before " + token.display(), token.span);
        }
        return new ParseResult(new IntegerExpression(nodes, operands[0]), null);
    }

    /**
     * Evaluates the parsed expression with short-circuit liveness.
     *
     * @param problems receiver for live evaluation diagnostics
     * @param cancellation effective cancellation signal
     * @return the root value
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Value evaluate(@NotNull final ProblemSink problems,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(problems, "problems");
        Objects.requireNonNull(cancellation, "cancellation");
        final Value[] values = new Value[this.nodes.size()];
        final int[] nodeStack = new int[this.nodes.size() + 1];
        final byte[] stateStack = new byte[this.nodes.size() + 1];
        final boolean[] liveStack = new boolean[this.nodes.size() + 1];
        int size = 1;
        nodeStack[0] = this.root;
        liveStack[0] = true;
        long operations = 0;

        while (size > 0) {
            if ((operations++ & POLL_MASK) == 0) {
                cancellation.checkCancelled();
            }
            final int top = size - 1;
            final Node node = this.nodes.get(nodeStack[top]);
            final boolean live = liveStack[top];
            if (node.kind == NodeKind.VALUE) {
                if (live && node.overflow) {
                    problems.overflow(node.span);
                }
                values[nodeStack[top]] = Objects.requireNonNull(node.value, "node value");
                size--;
                continue;
            }
            if (node.kind == NodeKind.IDENTIFIER) {
                if (live) {
                    problems.undefined(node.span, Objects.requireNonNull(node.identifier, "identifier"));
                }
                values[nodeStack[top]] = new Value(0, false);
                size--;
                continue;
            }
            if (node.kind == NodeKind.UNARY) {
                if (stateStack[top] == 0) {
                    stateStack[top] = 1;
                    nodeStack[size] = node.left;
                    stateStack[size] = 0;
                    liveStack[size] = live;
                    size++;
                    continue;
                }
                values[nodeStack[top]] = unary(node, values[node.left], live, problems);
                size--;
                continue;
            }
            if (node.kind == NodeKind.BINARY) {
                if (stateStack[top] == 0) {
                    stateStack[top] = 1;
                    nodeStack[size] = node.left;
                    stateStack[size] = 0;
                    liveStack[size] = live;
                    size++;
                    continue;
                }
                if (stateStack[top] == 1) {
                    stateStack[top] = 2;
                    final Value left = values[node.left];
                    final boolean rightLive = switch (node.operator) {
                        case "&&" -> live && left.truth();
                        case "||" -> live && !left.truth();
                        default -> live;
                    };
                    nodeStack[size] = node.right;
                    stateStack[size] = 0;
                    liveStack[size] = rightLive;
                    size++;
                    continue;
                }
                values[nodeStack[top]] = binary(
                        node, values[node.left], values[node.right], live, problems);
                size--;
                continue;
            }
            if (stateStack[top] == 0) {
                stateStack[top] = 1;
                nodeStack[size] = node.left;
                stateStack[size] = 0;
                liveStack[size] = live;
                size++;
                continue;
            }
            if (stateStack[top] == 1) {
                stateStack[top] = 2;
                final boolean condition = values[node.left].truth();
                nodeStack[size] = node.right;
                stateStack[size] = 0;
                liveStack[size] = live && condition;
                size++;
                continue;
            }
            if (stateStack[top] == 2) {
                stateStack[top] = 3;
                final boolean condition = values[node.left].truth();
                nodeStack[size] = node.third;
                stateStack[size] = 0;
                liveStack[size] = live && !condition;
                size++;
                continue;
            }
            final Value whenTrue = values[node.right];
            final Value whenFalse = values[node.third];
            final Value selected = values[node.left].truth() ? whenTrue : whenFalse;
            values[nodeStack[top]] = new Value(
                    selected.bits, whenTrue.unsigned || whenFalse.unsigned);
            size--;
        }
        return values[this.root];
    }

    /**
     * Applies one unary operation.
     *
     * @param node operation node
     * @param operand operand value
     * @param live whether diagnostics matter
     * @param problems problem receiver
     * @return operation result
     */
    @NotNull
    private static Value unary(@NotNull final Node node,
            @NotNull final Value operand,
            final boolean live,
            @NotNull final ProblemSink problems) {
        return switch (node.operator) {
            case "u+" -> operand;
            case "u-" -> {
                if (live && !operand.unsigned && operand.bits == Long.MIN_VALUE) {
                    problems.overflow(node.span);
                }
                yield new Value(-operand.bits, operand.unsigned);
            }
            case "!" -> new Value(operand.truth() ? 0 : 1, false);
            case "~" -> new Value(~operand.bits, operand.unsigned);
            default -> throw new AssertionError("unknown unary operator " + node.operator);
        };
    }

    /**
     * Applies one binary operation.
     *
     * @param node operation node
     * @param left left value
     * @param right right value
     * @param live whether diagnostics matter
     * @param problems problem receiver
     * @return operation result
     */
    @NotNull
    private static Value binary(@NotNull final Node node,
            @NotNull final Value left,
            @NotNull final Value right,
            final boolean live,
            @NotNull final ProblemSink problems) {
        final boolean unsigned = left.unsigned || right.unsigned;
        return switch (node.operator) {
            case "+" -> arithmetic(node, left.bits + right.bits, unsigned,
                    live && !unsigned && addOverflows(left.bits, right.bits), problems);
            case "-" -> arithmetic(node, left.bits - right.bits, unsigned,
                    live && !unsigned && subtractOverflows(left.bits, right.bits), problems);
            case "*" -> {
                final long result = left.bits * right.bits;
                final boolean overflow = live && !unsigned
                        && Math.multiplyHigh(left.bits, right.bits) != result >> 63;
                yield arithmetic(node, result, unsigned, overflow, problems);
            }
            case "/" -> divide(node, left, right, unsigned, live, false, problems);
            case "%" -> divide(node, left, right, unsigned, live, true, problems);
            case "<<" -> shift(node, left, right, true, live, problems);
            case ">>" -> shift(node, left, right, false, live, problems);
            case "<" -> comparison(compare(left.bits, right.bits, unsigned) < 0);
            case ">" -> comparison(compare(left.bits, right.bits, unsigned) > 0);
            case "<=" -> comparison(compare(left.bits, right.bits, unsigned) <= 0);
            case ">=" -> comparison(compare(left.bits, right.bits, unsigned) >= 0);
            case "==" -> comparison(left.bits == right.bits);
            case "!=" -> comparison(left.bits != right.bits);
            case "&" -> new Value(left.bits & right.bits, unsigned);
            case "^" -> new Value(left.bits ^ right.bits, unsigned);
            case "|" -> new Value(left.bits | right.bits, unsigned);
            case "&&" -> comparison(left.truth() && right.truth());
            case "||" -> comparison(left.truth() || right.truth());
            default -> throw new AssertionError("unknown binary operator " + node.operator);
        };
    }

    /**
     * Returns an arithmetic result after reporting signed overflow.
     *
     * @param node operator node
     * @param bits wrapped result bits
     * @param unsigned result signedness
     * @param overflow whether live signed overflow occurred
     * @param problems problem receiver
     * @return wrapped result
     */
    @NotNull
    private static Value arithmetic(@NotNull final Node node,
            final long bits,
            final boolean unsigned,
            final boolean overflow,
            @NotNull final ProblemSink problems) {
        if (overflow) {
            problems.overflow(node.span);
        }
        return new Value(bits, unsigned);
    }

    /**
     * Applies division or remainder without allowing Java to throw for malformed input.
     *
     * @param node operator node
     * @param left dividend
     * @param right divisor
     * @param unsigned common signedness
     * @param live whether diagnostics matter
     * @param remainder whether to compute remainder instead of quotient
     * @param problems problem receiver
     * @return operation result
     */
    @NotNull
    private static Value divide(@NotNull final Node node,
            @NotNull final Value left,
            @NotNull final Value right,
            final boolean unsigned,
            final boolean live,
            final boolean remainder,
            @NotNull final ProblemSink problems) {
        if (right.bits == 0) {
            if (live) {
                problems.divisionByZero(node.span);
            }
            return new Value(0, unsigned);
        }
        if (unsigned) {
            final long result = remainder
                    ? Long.remainderUnsigned(left.bits, right.bits)
                    : Long.divideUnsigned(left.bits, right.bits);
            return new Value(result, true);
        }
        if (!remainder && left.bits == Long.MIN_VALUE && right.bits == -1) {
            if (live) {
                problems.overflow(node.span);
            }
            return new Value(Long.MIN_VALUE, false);
        }
        return new Value(remainder ? left.bits % right.bits : left.bits / right.bits, false);
    }

    /**
     * Applies one shift with explicit out-of-range count semantics.
     *
     * @param node operator node
     * @param left shifted value
     * @param right count value
     * @param leftShift whether the source operator points left
     * @param live whether diagnostics matter
     * @param problems problem receiver
     * @return shifted value
     */
    @NotNull
    private static Value shift(@NotNull final Node node,
            @NotNull final Value left,
            @NotNull final Value right,
            final boolean leftShift,
            final boolean live,
            @NotNull final ProblemSink problems) {
        boolean effectiveLeft = leftShift;
        long countBits = right.bits;
        boolean atLeastWidth = right.unsigned && countBits < 0;
        if (!right.unsigned && countBits < 0) {
            effectiveLeft = !effectiveLeft;
            if (countBits == Long.MIN_VALUE) {
                atLeastWidth = true;
            } else {
                countBits = -countBits;
            }
        }
        if (!atLeastWidth) {
            atLeastWidth = Long.compareUnsigned(countBits, 64) >= 0;
        }
        if (effectiveLeft) {
            if (atLeastWidth) {
                if (live && !left.unsigned && left.bits != 0) {
                    problems.overflow(node.span);
                }
                return new Value(0, left.unsigned);
            }
            final int count = (int) countBits;
            final long result = left.bits << count;
            if (live && !left.unsigned && count != 0 && result >> count != left.bits) {
                problems.overflow(node.span);
            }
            return new Value(result, left.unsigned);
        }
        if (atLeastWidth) {
            return new Value(left.unsigned ? 0 : left.bits < 0 ? -1 : 0, left.unsigned);
        }
        final int count = (int) countBits;
        return new Value(left.unsigned ? left.bits >>> count : left.bits >> count, left.unsigned);
    }

    /**
     * Compares two converted values.
     *
     * @param left left bits
     * @param right right bits
     * @param unsigned whether to compare unsigned
     * @return negative, zero, or positive
     */
    private static int compare(final long left, final long right, final boolean unsigned) {
        return unsigned ? Long.compareUnsigned(left, right) : Long.compare(left, right);
    }

    /**
     * Creates a signed truth result.
     *
     * @param condition truth value
     * @return zero or one
     */
    @NotNull
    private static Value comparison(final boolean condition) {
        return new Value(condition ? 1 : 0, false);
    }

    /**
     * Reports whether signed addition overflows.
     *
     * @param left left operand
     * @param right right operand
     * @return whether the mathematical sum is outside the signed range
     */
    private static boolean addOverflows(final long left, final long right) {
        final long result = left + right;
        return ((left ^ result) & (right ^ result)) < 0;
    }

    /**
     * Reports whether signed subtraction overflows.
     *
     * @param left left operand
     * @param right right operand
     * @return whether the mathematical difference is outside the signed range
     */
    private static boolean subtractOverflows(final long left, final long right) {
        final long result = left - right;
        return ((left ^ right) & (left ^ result)) < 0;
    }

    /**
     * Adds one node and returns its stable index.
     *
     * @param nodes destination node array
     * @param node appended node
     * @return appended index
     */
    private static int add(@NotNull final List<Node> nodes, @NotNull final Node node) {
        final int index = nodes.size();
        nodes.add(node);
        return index;
    }

    /**
     * Applies one pending operator to the operand stack.
     *
     * @param nodes node array
     * @param operands operand stack
     * @param operandSize current operand count
     * @param pending operator and anchor
     * @return updated operand count or syntax error
     */
    @NotNull
    private static ApplyResult apply(@NotNull final List<Node> nodes,
            @NotNull final int[] operands,
            final int operandSize,
            @NotNull final Pending pending) {
        final int arity = arity(pending.operator);
        if (operandSize < arity) {
            final String side = operandSize == 0 ? "left" : "right";
            return new ApplyResult(operandSize,
                    new SyntaxError("operator " + displayOperator(pending.operator)
                            + " has no " + side + " operand", pending.span));
        }
        int size = operandSize;
        if (arity == 1) {
            final int child = operands[--size];
            operands[size++] = add(nodes, Node.unary(pending.operator, child, pending.span));
        } else if (arity == 2) {
            final int right = operands[--size];
            final int left = operands[--size];
            operands[size++] = add(nodes, Node.binary(pending.operator, left, right, pending.span));
        } else {
            final int whenFalse = operands[--size];
            final int whenTrue = operands[--size];
            final int condition = operands[--size];
            operands[size++] = add(nodes, Node.conditional(condition, whenTrue, whenFalse, pending.span));
        }
        return new ApplyResult(size, null);
    }

    /**
     * Reports whether the stack operator must be applied before the incoming operator.
     *
     * @param stacked stack-top spelling
     * @param incoming incoming canonical spelling
     * @return whether to pop the stack
     */
    private static boolean shouldPop(@NotNull final String stacked,
            @NotNull final String incoming) {
        if ("(".equals(stacked) || "?".equals(stacked)) {
            return false;
        }
        final int left = precedence(stacked);
        final int right = precedence(incoming);
        return left > right || (left == right && !isRightAssociative(incoming));
    }

    /**
     * Returns operator precedence, larger values binding more tightly.
     *
     * @param operator canonical operator spelling
     * @return precedence from one through twelve
     * @throws IllegalArgumentException if {@code operator} is unsupported
     */
    private static int precedence(@NotNull final String operator) {
        return switch (operator) {
            case "?:" -> 1;
            case "||" -> 2;
            case "&&" -> 3;
            case "|" -> 4;
            case "^" -> 5;
            case "&" -> 6;
            case "==", "!=" -> 7;
            case "<", ">", "<=", ">=" -> 8;
            case "<<", ">>" -> 9;
            case "+", "-" -> 10;
            case "*", "/", "%" -> 11;
            case "u+", "u-", "!", "~" -> 12;
            default -> throw new IllegalArgumentException("unknown operator: " + operator);
        };
    }

    /**
     * Reports whether an operator groups right-to-left.
     *
     * @param operator canonical operator spelling
     * @return whether equal-precedence stack operators remain pending
     */
    private static boolean isRightAssociative(@NotNull final String operator) {
        return "?:".equals(operator) || operator.startsWith("u")
                || "!".equals(operator) || "~".equals(operator);
    }

    /**
     * Returns operator arity.
     *
     * @param operator canonical operator spelling
     * @return one, two, or three
     */
    private static int arity(@NotNull final String operator) {
        if ("?:".equals(operator)) {
            return 3;
        }
        return isRightAssociative(operator) ? 1 : 2;
    }

    /**
     * Reports whether a spelling is valid as a prefix unary operator.
     *
     * @param operator source spelling
     * @return whether the operator has a unary form
     */
    private static boolean isUnary(@NotNull final String operator) {
        return "+".equals(operator) || "-".equals(operator)
                || "!".equals(operator) || "~".equals(operator);
    }

    /**
     * Reports whether a nullable spelling is an ordinary operation.
     *
     * @param operator nullable source spelling
     * @return whether the token requires a following operand
     */
    private static boolean isOperation(@Nullable final String operator) {
        return operator != null && !"(".equals(operator) && !")".equals(operator)
                && !":".equals(operator);
    }

    /**
     * Removes the internal unary marker from diagnostic spellings.
     *
     * @param operator canonical operator spelling, possibly {@code null}
     * @return user-facing spelling
     */
    @NotNull
    private static String displayOperator(@Nullable final String operator) {
        if (operator == null) {
            return "operand";
        }
        return operator.startsWith("u") ? operator.substring(1) : operator;
    }

    /**
     * Creates a failed parse result.
     *
     * @param detail diagnostic detail
     * @param anchor diagnostic anchor
     * @return failed result
     */
    @NotNull
    private static ParseResult invalid(@NotNull final String detail,
            @NotNull final Span anchor) {
        return new ParseResult(null, new SyntaxError(detail, anchor));
    }

    /**
     * Polls cancellation at a bounded interval.
     *
     * @param cancellation effective cancellation
     * @param operation current operation number
     */
    private static void poll(@NotNull final Cancellation cancellation, final int operation) {
        if ((operation & POLL_MASK) == 0) {
            cancellation.checkCancelled();
        }
    }

    /**
     * Enumerates node categories used by the explicit evaluator.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum NodeKind {
        /**
         * Literal or pre-evaluated value.
         */
        VALUE,
        /**
         * Unresolved identifier.
         */
        IDENTIFIER,
        /**
         * Unary operation.
         */
        UNARY,
        /**
         * Binary operation.
         */
        BINARY,
        /**
         * Conditional operation.
         */
        CONDITIONAL
    }

    /**
     * Stores one compact expression node.
     *
     * @param kind node category
     * @param value literal value
     * @param identifier unresolved name
     * @param operator operation spelling
     * @param left first child
     * @param right second child
     * @param third third child
     * @param span token or operator location
     * @param overflow whether a literal overflowed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Node(@NotNull NodeKind kind,
            @Nullable Value value,
            @Nullable String identifier,
            @Nullable String operator,
            int left,
            int right,
            int third,
            @NotNull Span span,
            boolean overflow) {

        /**
         * Creates one value node.
         *
         * @param value literal value
         * @param span token location
         * @param overflow whether the literal exceeded 64 unsigned bits
         * @return value node
         */
        @NotNull
        private static Node value(@NotNull final Value value,
                @NotNull final Span span,
                final boolean overflow) {
            return new Node(NodeKind.VALUE, value, null, null, -1, -1, -1, span, overflow);
        }

        /**
         * Creates one identifier node.
         *
         * @param identifier unresolved name
         * @param span token location
         * @return identifier node
         */
        @NotNull
        private static Node identifier(@NotNull final String identifier,
                @NotNull final Span span) {
            return new Node(NodeKind.IDENTIFIER, null, identifier, null, -1, -1, -1, span, false);
        }

        /**
         * Creates one unary node.
         *
         * @param operator canonical operation spelling
         * @param child child node index
         * @param span operator location
         * @return unary node
         */
        @NotNull
        private static Node unary(@NotNull final String operator,
                final int child,
                @NotNull final Span span) {
            return new Node(NodeKind.UNARY, null, null, operator, child, -1, -1, span, false);
        }

        /**
         * Creates one binary node.
         *
         * @param operator canonical operation spelling
         * @param left left child node index
         * @param right right child node index
         * @param span operator location
         * @return binary node
         */
        @NotNull
        private static Node binary(@NotNull final String operator,
                final int left,
                final int right,
                @NotNull final Span span) {
            return new Node(NodeKind.BINARY, null, null, operator, left, right, -1, span, false);
        }

        /**
         * Creates one conditional node.
         *
         * @param condition condition child node index
         * @param whenTrue selected-true child node index
         * @param whenFalse selected-false child node index
         * @param span conditional operator location
         * @return conditional node
         */
        @NotNull
        private static Node conditional(final int condition,
                final int whenTrue,
                final int whenFalse,
                @NotNull final Span span) {
            return new Node(NodeKind.CONDITIONAL, null, null, "?:", condition, whenTrue, whenFalse, span, false);
        }
    }

    /**
     * Stores one operator waiting on the shunting-yard stack.
     *
     * @param operator canonical spelling or structural marker
     * @param span source anchor
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Pending(@NotNull String operator,
            @NotNull Span span) {
    }

    /**
     * Carries the result of applying one pending operator.
     *
     * @param operandSize updated operand count
     * @param error syntax error, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ApplyResult(int operandSize,
            @Nullable SyntaxError error) {
    }
}
