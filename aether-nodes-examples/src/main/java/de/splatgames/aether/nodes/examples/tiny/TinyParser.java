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

package de.splatgames.aether.nodes.examples.tiny;

import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.literal.IntegerLiterals;
import de.splatgames.aether.nodes.lex.literal.IntegerResult;
import de.splatgames.aether.nodes.parse.ParseCodes;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.grammar.ParserBase;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import static de.splatgames.aether.nodes.examples.tiny.TinyKind.COMMA;
import static de.splatgames.aether.nodes.examples.tiny.TinyKind.EQ;
import static de.splatgames.aether.nodes.examples.tiny.TinyKind.FN;
import static de.splatgames.aether.nodes.examples.tiny.TinyKind.IDENT;
import static de.splatgames.aether.nodes.examples.tiny.TinyKind.LET;
import static de.splatgames.aether.nodes.examples.tiny.TinyKind.L_BRACE;
import static de.splatgames.aether.nodes.examples.tiny.TinyKind.L_PAREN;
import static de.splatgames.aether.nodes.examples.tiny.TinyKind.MINUS;
import static de.splatgames.aether.nodes.examples.tiny.TinyKind.NUMBER;
import static de.splatgames.aether.nodes.examples.tiny.TinyKind.PLUS;
import static de.splatgames.aether.nodes.examples.tiny.TinyKind.RETURN;
import static de.splatgames.aether.nodes.examples.tiny.TinyKind.R_BRACE;
import static de.splatgames.aether.nodes.examples.tiny.TinyKind.R_PAREN;
import static de.splatgames.aether.nodes.examples.tiny.TinyKind.SEMI;
import static de.splatgames.aether.nodes.examples.tiny.TinyKind.STAR;
import static de.splatgames.aether.nodes.examples.tiny.TinySyntax.Binary;
import static de.splatgames.aether.nodes.examples.tiny.TinySyntax.Call;
import static de.splatgames.aether.nodes.examples.tiny.TinySyntax.Expr;
import static de.splatgames.aether.nodes.examples.tiny.TinySyntax.FunctionDecl;
import static de.splatgames.aether.nodes.examples.tiny.TinySyntax.Let;
import static de.splatgames.aether.nodes.examples.tiny.TinySyntax.Num;
import static de.splatgames.aether.nodes.examples.tiny.TinySyntax.Param;
import static de.splatgames.aether.nodes.examples.tiny.TinySyntax.Var;

/**
 * Parses tiny source directly into immutable syntax records.
 *
 * <p>Expression frames make calls, groups, argument lists and binary precedence iterative. Calls and grouping pairs
 * share one limit, and list and file loops guarantee progress after malformed input. An instance is confined to one
 * parse.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TinyParser extends ParserBase<TinyKind> {

    /**
     * Number of open grouping and call containers surrounding the current expression.
     */
    private int containerDepth;

    /**
     * Whether one container-nesting diagnostic has been reported during this parse.
     */
    private boolean nestingOverflowReported;

    /**
     * Creates a tiny grammar facade over one single-use parser.
     *
     * @param parser the parser receiving grammar operations
     * @throws NullPointerException if {@code parser} is {@code null}
     * @throws IllegalArgumentException if the parser uses a foreign vocabulary
     */
    TinyParser(@NotNull final Parser parser) {
        super(parser, TinyKind.KINDS);
    }

    /**
     * Parses every top-level function through end of input.
     *
     * @return an immutable declaration list in source order
     */
    @NotNull
    List<FunctionDecl> file() {
        final List<FunctionDecl> functions = new ArrayList<>();
        this.repeatUntil(
                KindSet.empty(TinyKind.KINDS.registry()),
                this.set(FN),
                () -> {
                    final FunctionDecl function = this.function();
                    if (function != null) {
                        functions.add(function);
                    }
                },
                "expected `fn`");
        return List.copyOf(functions);
    }

    /**
     * Parses one complete expression with multiplication precedence above addition and subtraction.
     *
     * <p>The frame stack is bounded by the language container limit and never consumes the Java call stack for guest
     * nesting.
     *
     * @return a recovered expression
     * @throws IllegalStateException if an internal expression frame violates the parser invariant
     */
    @NotNull
    Expr expression() {
        final RootFrame root = new RootFrame();
        final Deque<Frame> frames = new ArrayDeque<>();
        frames.addLast(root);
        frames.addLast(new ExpressionFrame());
        while (frames.size() > 1) {
            final Frame frame = frames.getLast();
            if (frame instanceof ExpressionFrame expression) {
                this.advanceExpression(frames, expression);
            } else if (frame instanceof GroupFrame group) {
                this.advanceGroup(frames, group);
            } else if (frame instanceof CallFrame call) {
                this.advanceCall(frames, call);
            } else {
                throw new IllegalStateException("unexpected root expression frame");
            }
        }
        return root.result();
    }

    /**
     * Parses one function declaration and omits it only when its required name is absent.
     *
     * @return a recovered declaration, or {@code null} when no name was parsed
     */
    @Nullable
    private FunctionDecl function() {
        this.expect(FN);
        final Span nameSpan = this.currentSpan();
        final String nameText = this.takeText(IDENT);
        this.expect(L_PAREN);
        final List<Param> parameters = this.separated(COMMA, R_PAREN, this.set(IDENT), this::parameter);
        this.expect(R_PAREN);
        final List<Let> lets = new ArrayList<>();
        Expr result = null;
        if (this.expect(L_BRACE)) {
            try (final var _ = this.recoverAt(this.set(R_BRACE, FN))) {
                while (this.at(LET)) {
                    final Let binding = this.let();
                    if (binding != null) {
                        lets.add(binding);
                    }
                }
                if (this.eat(RETURN)) {
                    result = this.expression();
                    this.expect(SEMI);
                } else {
                    this.expect(RETURN);
                }
            }
            this.expect(R_BRACE);
        }
        if (nameText.isEmpty()) {
            return null;
        }
        return new FunctionDecl(Name.of(nameText), nameSpan, parameters, lets, result);
    }

    /**
     * Parses one parameter name and retains its exact span.
     *
     * @return the parameter, or {@code null} when its required name is absent
     */
    @Nullable
    private Param parameter() {
        final Span span = this.currentSpan();
        final String text = this.takeText(IDENT);
        return text.isEmpty() ? null : new Param(Name.of(text), span);
    }

    /**
     * Parses one local binding, recovering an absent name by omitting the binding.
     *
     * @return the recovered binding, or {@code null} when its required name is absent
     */
    @Nullable
    private Let let() {
        this.expect(LET);
        final Span nameSpan = this.currentSpan();
        final String nameText = this.takeText(IDENT);
        this.expect(EQ);
        final Expr value = this.expression();
        this.expect(SEMI);
        return nameText.isEmpty() ? null : new Let(Name.of(nameText), nameSpan, value);
    }

    /**
     * Advances a binary-expression frame by one atom, operator or completion.
     *
     * @param frames active parser frames with {@code expression} at the top
     * @param expression frame receiving parsed operands and operators
     */
    private void advanceExpression(@NotNull final Deque<Frame> frames, @NotNull final ExpressionFrame expression) {
        if (expression.expectsOperand()) {
            this.parseOperand(frames, expression);
            return;
        }
        final SyntaxKind operator = this.infixOperator();
        if (operator != null) {
            this.bump();
            expression.addOperator(operator);
            return;
        }
        frames.removeLast();
        this.deliver(frames, expression.finish());
    }

    /**
     * Parses an operand or opens its iterative call or grouping continuation.
     *
     * @param frames active parser frames with {@code expression} at the top
     * @param expression frame receiving a direct or recovered operand
     */
    private void parseOperand(@NotNull final Deque<Frame> frames, @NotNull final ExpressionFrame expression) {
        this.parser().expected("expression");
        if (this.at(NUMBER)) {
            expression.accept(this.number());
            return;
        }
        if (this.at(IDENT)) {
            final Span nameSpan = this.currentSpan();
            final Name name = Name.of(this.takeText(IDENT));
            if (this.eat(L_PAREN)) {
                if (this.openContainer(nameSpan)) {
                    frames.addLast(new CallFrame(name, nameSpan));
                } else {
                    expression.accept(this.missing());
                }
            } else {
                expression.accept(new Var(name, nameSpan));
            }
            return;
        }
        if (this.at(L_PAREN)) {
            final Span opener = this.currentSpan();
            this.bump();
            if (this.openContainer(opener)) {
                frames.addLast(new GroupFrame());
            } else {
                expression.accept(this.missing());
            }
            return;
        }
        this.parser().errorExpected();
        expression.accept(this.missing());
    }

    /**
     * Advances a grouping continuation until its child expression and closing token have been handled.
     *
     * @param frames active parser frames with {@code group} at the top
     * @param group continuation for one consumed opening parenthesis
     */
    private void advanceGroup(@NotNull final Deque<Frame> frames, @NotNull final GroupFrame group) {
        if (!group.hasExpression()) {
            frames.addLast(new ExpressionFrame());
            return;
        }
        this.expect(R_PAREN);
        this.containerDepth--;
        frames.removeLast();
        this.deliver(frames, group.expression());
    }

    /**
     * Advances a call continuation through its arguments and closing parenthesis.
     *
     * @param frames active parser frames with {@code call} at the top
     * @param call continuation for one consumed callee and opening parenthesis
     */
    private void advanceCall(@NotNull final Deque<Frame> frames, @NotNull final CallFrame call) {
        if (call.expectsArgument()) {
            if (this.at(R_PAREN) && (call.arguments().isEmpty() || call.afterSeparator())) {
                this.completeCall(frames, call);
            } else {
                call.beginArgument();
                frames.addLast(new ExpressionFrame());
            }
            return;
        }
        if (this.eat(COMMA)) {
            call.nextArgument();
            return;
        }
        this.completeCall(frames, call);
    }

    /**
     * Completes a call after its final argument and delivers the expression to its parent frame.
     *
     * @param frames active parser frames with {@code call} at the top
     * @param call completed call continuation
     */
    private void completeCall(@NotNull final Deque<Frame> frames, @NotNull final CallFrame call) {
        final Span closeSpan = this.currentSpan();
        this.expect(R_PAREN);
        this.containerDepth--;
        frames.removeLast();
        this.deliver(frames, new Call(call.name(), call.arguments(), call.span().cover(closeSpan)));
    }

    /**
     * Delivers one completed nested expression to the frame that requested it.
     *
     * @param frames active parser frames after the completed child was removed
     * @param expression completed expression
     * @throws IllegalStateException if the parent frame cannot accept an expression
     */
    private void deliver(@NotNull final Deque<Frame> frames, @NotNull final Expr expression) {
        final Frame parent = frames.getLast();
        if (parent instanceof RootFrame root) {
            root.accept(expression);
        } else if (parent instanceof ExpressionFrame parentExpression) {
            parentExpression.accept(expression);
        } else if (parent instanceof GroupFrame group) {
            group.accept(expression);
        } else if (parent instanceof CallFrame call) {
            call.accept(expression);
        } else {
            throw new IllegalStateException("expression frame has no accepting parent");
        }
    }

    /**
     * Opens one group or call container unless it exceeds the shared nesting limit.
     *
     * @param span opening token or callee span used for an overflow diagnostic
     * @return whether the caller must add a continuation frame
     */
    private boolean openContainer(@NotNull final Span span) {
        if (this.containerDepth >= TinyCompiler.MAX_GROUP_NESTING) {
            if (!this.nestingOverflowReported) {
                this.report(
                        ParseCodes.NESTING_TOO_DEEP,
                        ParseCodes.NESTING_TOO_DEEP.template().bind(
                                Arg.number("limit", TinyCompiler.MAX_GROUP_NESTING)),
                        span);
                this.nestingOverflowReported = true;
            }
            this.skipOverdeepContainer();
            return false;
        }
        this.containerDepth++;
        return true;
    }

    /**
     * Consumes one already-open excessive container through its matching closing parenthesis or end of input.
     */
    private void skipOverdeepContainer() {
        int depth = 1;
        while (depth > 0 && !this.atEof()) {
            if (this.at(L_PAREN)) {
                depth++;
            } else if (this.at(R_PAREN)) {
                depth--;
            }
            this.bump();
        }
    }

    /**
     * Finds the current infix arithmetic operator without consuming it.
     *
     * @return current arithmetic operator, or {@code null} for an expression boundary
     */
    @Nullable
    private SyntaxKind infixOperator() {
        if (this.at(PLUS)) {
            return this.kind(PLUS);
        }
        if (this.at(MINUS)) {
            return this.kind(MINUS);
        }
        if (this.at(STAR)) {
            return this.kind(STAR);
        }
        return null;
    }

    /**
     * Consumes and decodes the current decimal literal.
     *
     * @return decoded value, or zero after an out-of-range diagnostic on the literal span
     */
    @NotNull
    private Num number() {
        final Span span = this.currentSpan();
        final String text = this.takeText(NUMBER);
        return switch (IntegerLiterals.parseLong(text, 0, text.length(), 10, -1, false)) {
            case IntegerResult.Value(final long value) -> new Num(value, span);
            case IntegerResult.Overflow(_) -> {
                this.report(
                        ParseCodes.UNEXPECTED_TOKEN,
                        ParseCodes.UNEXPECTED_TOKEN.template().bind(
                                Arg.text("message", "integer literal is out of range")),
                        span);
                yield new Num(0L, span);
            }
            case IntegerResult.Malformed(_, _) -> new Num(0L, span);
        };
    }

    /**
     * Substitutes an empty numeric expression at the current insertion point.
     *
     * @return a zero literal with an empty span at the cursor
     */
    @NotNull
    private Num missing() {
        final Span current = this.currentSpan();
        return new Num(0L, Span.empty(current.unit(), current.start()));
    }

    /**
     * Defines one frame participating in iterative expression parsing.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private sealed interface Frame permits RootFrame, ExpressionFrame, GroupFrame, CallFrame {
    }

    /**
     * Receives the sole result of an outer expression frame.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RootFrame implements Frame {

        /**
         * Completed top-level expression.
         */
        @Nullable
        private Expr result;

        /**
         * Records the completed outer expression.
         *
         * @param expression completed expression
         * @throws IllegalStateException if an expression was already recorded
         */
        private void accept(@NotNull final Expr expression) {
            if (this.result != null) {
                throw new IllegalStateException("outer expression already completed");
            }
            this.result = expression;
        }

        /**
         * Returns the expression completed by the parser loop.
         *
         * @return completed expression
         * @throws IllegalStateException if the parser loop ended without an expression
         */
        @NotNull
        private Expr result() {
            if (this.result == null) {
                throw new IllegalStateException("outer expression did not complete");
            }
            return this.result;
        }
    }

    /**
     * Holds operands and operators for one binary expression at a single delimiter depth.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ExpressionFrame implements Frame {

        /**
         * Operands in the order in which the parser accepts them.
         */
        @NotNull
        private final List<Expr> operands = new ArrayList<>();

        /**
         * Unreduced infix operators in source order.
         */
        @NotNull
        private final List<SyntaxKind> operators = new ArrayList<>();

        /**
         * Whether the next token must start an operand.
         */
        private boolean expectsOperand = true;

        /**
         * Reports whether this frame needs a new operand.
         *
         * @return whether an atom or nested expression is required
         */
        private boolean expectsOperand() {
            return this.expectsOperand;
        }

        /**
         * Adds one direct or nested operand.
         *
         * @param operand parsed expression value
         * @throws IllegalStateException if an operator was expected instead
         */
        private void accept(@NotNull final Expr operand) {
            if (!this.expectsOperand) {
                throw new IllegalStateException("expression already has an operand");
            }
            this.operands.add(operand);
            this.expectsOperand = false;
        }

        /**
         * Adds one left-associative operator, reducing equal or stronger operators first.
         *
         * @param operator consumed arithmetic operator
         * @throws IllegalStateException if an operand is expected instead
         */
        private void addOperator(@NotNull final SyntaxKind operator) {
            if (this.expectsOperand) {
                throw new IllegalStateException("expression needs an operand before an operator");
            }
            while (!this.operators.isEmpty()
                    && precedence(this.operators.getLast()) >= precedence(operator)) {
                this.reduce();
            }
            this.operators.add(operator);
            this.expectsOperand = true;
        }

        /**
         * Reduces the frame to its completed immutable syntax expression.
         *
         * @return expression with binary precedence and associativity applied
         * @throws IllegalStateException if the frame ends while it needs an operand
         */
        @NotNull
        private Expr finish() {
            if (this.expectsOperand) {
                throw new IllegalStateException("expression ended before an operand");
            }
            while (!this.operators.isEmpty()) {
                this.reduce();
            }
            return this.operands.getFirst();
        }

        /**
         * Reduces the final pending binary operation.
         *
         * @throws IllegalStateException if the frame contains an incomplete operator sequence
         */
        private void reduce() {
            if (this.operands.size() < 2 || this.operators.isEmpty()) {
                throw new IllegalStateException("incomplete binary expression");
            }
            final Expr right = this.operands.removeLast();
            final Expr left = this.operands.removeLast();
            final SyntaxKind operator = this.operators.removeLast();
            this.operands.add(new Binary(operator, left, right, left.span().cover(right.span())));
        }

        /**
         * Returns the precedence of one arithmetic syntax kind.
         *
         * @param operator arithmetic operator kind
         * @return higher value for tighter binding operators
         * @throws IllegalStateException if {@code operator} is not supported by tiny expressions
         */
        private static int precedence(@NotNull final SyntaxKind operator) {
            return switch (TinyKind.KINDS.require(operator)) {
                case PLUS, MINUS -> 1;
                case STAR -> 2;
                default -> throw new IllegalStateException("unsupported expression operator " + operator);
            };
        }
    }

    /**
     * Retains an expression nested inside one consumed grouping pair.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class GroupFrame implements Frame {

        /**
         * Completed inner expression, absent until the child frame returns.
         */
        @Nullable
        private Expr expression;

        /**
         * Reports whether the nested expression returned.
         *
         * @return whether a child expression is available
         */
        private boolean hasExpression() {
            return this.expression != null;
        }

        /**
         * Records the child expression parsed inside the group.
         *
         * @param child completed child expression
         * @throws IllegalStateException if a child was already recorded
         */
        private void accept(@NotNull final Expr child) {
            if (this.expression != null) {
                throw new IllegalStateException("group already has an expression");
            }
            this.expression = child;
        }

        /**
         * Returns the child after it was recorded.
         *
         * @return completed grouped expression
         * @throws IllegalStateException if the group has no child expression
         */
        @NotNull
        private Expr expression() {
            if (this.expression == null) {
                throw new IllegalStateException("group has no expression");
            }
            return this.expression;
        }
    }

    /**
     * Retains the callee and already completed arguments of one nested call.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CallFrame implements Frame {

        /**
         * Resolved later by lowering after parsing completes.
         */
        @NotNull
        private final Name name;

        /**
         * Callee span used to cover the complete call expression.
         */
        @NotNull
        private final Span span;

        /**
         * Arguments in source evaluation order.
         */
        @NotNull
        private final List<Expr> arguments = new ArrayList<>();

        /**
         * Whether the frame must start or receive its next argument.
         */
        private boolean expectsArgument = true;

        /**
         * Whether the last parser action consumed a separator after a completed argument.
         */
        private boolean afterSeparator;

        /**
         * Creates a continuation after a call opener was consumed.
         *
         * @param name callee name
         * @param span callee span
         */
        private CallFrame(@NotNull final Name name, @NotNull final Span span) {
            this.name = name;
            this.span = span;
        }

        /**
         * Reports whether an argument expression must be started.
         *
         * @return whether the next parser action starts an argument
         */
        private boolean expectsArgument() {
            return this.expectsArgument;
        }

        /**
         * Reports whether a separator immediately preceded the next argument boundary.
         *
         * @return whether a trailing separator may end the argument list
         */
        private boolean afterSeparator() {
            return this.afterSeparator;
        }

        /**
         * Returns the completed argument list.
         *
         * @return mutable internal arguments in source order
         */
        @NotNull
        private List<Expr> arguments() {
            return this.arguments;
        }

        /**
         * Returns the callee name.
         *
         * @return parsed callee name
         */
        @NotNull
        private Name name() {
            return this.name;
        }

        /**
         * Returns the callee span.
         *
         * @return exact callee span
         */
        @NotNull
        private Span span() {
            return this.span;
        }

        /**
         * Marks that an expression frame is now responsible for the next argument.
         *
         * @throws IllegalStateException if an argument expression is already active
         */
        private void beginArgument() {
            if (!this.expectsArgument) {
                throw new IllegalStateException("call already has a completed argument");
            }
            this.expectsArgument = false;
            this.afterSeparator = false;
        }

        /**
         * Records one completed argument expression.
         *
         * @param expression parsed argument expression
         * @throws IllegalStateException if no argument expression was active
         */
        private void accept(@NotNull final Expr expression) {
            if (this.expectsArgument) {
                throw new IllegalStateException("call has no active argument");
            }
            this.arguments.add(expression);
        }

        /**
         * Opens the next argument after a separating comma.
         *
         * @throws IllegalStateException if the current argument has not completed
         */
        private void nextArgument() {
            if (this.expectsArgument) {
                throw new IllegalStateException("call has no completed argument before comma");
            }
            this.expectsArgument = true;
            this.afterSeparator = true;
        }
    }
}
