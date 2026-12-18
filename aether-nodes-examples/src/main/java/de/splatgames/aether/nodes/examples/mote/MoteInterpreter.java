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

package de.splatgames.aether.nodes.examples.mote;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.lex.literal.EscapeSyntax;
import de.splatgames.aether.nodes.lex.literal.Escapes;
import de.splatgames.aether.nodes.runtime.Environment;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.GuestCallSite;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Evaluates a clean Mote syntax tree under one runtime execution context.
 *
 * <p>The interpreter is confined to the evaluator thread. It charges each expression and statement, records guest
 * call sites, accounts for produced strings and output, and transfers guest errors as stackless exceptions. Name
 * environments are lexical; function calls see the global environment and their immutable parameters, never caller
 * locals.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MoteInterpreter {

    /**
     * Represents Mote's sole unit value.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Unit {
        /**
         * The singleton unit value.
         */
        UNIT
    }

    // @formatter:off
    // @start region="moteInterpreterFailure"
    /**
     * Transfers a diagnosed guest error through the evaluator boundary without a host stack trace.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Failure extends RuntimeException {
        /**
         * Serialization id for the stackless exception shape.
         */
        private static final long serialVersionUID = 1L;
        /**
         * Guest diagnostic retained by identity.
         */
        @NotNull
        final Diagnostic diagnostic;

        /**
         * Creates one stackless guest-error transfer.
         *
         * @param diagnostic the source-located guest diagnostic
         * @throws NullPointerException if {@code diagnostic} is {@code null}
         */
        Failure(@NotNull final Diagnostic diagnostic) {
            super(null, null, false, false);
            this.diagnostic = Objects.requireNonNull(diagnostic, "diagnostic");
        }
    }
    // @end
    // @formatter:on

    /**
     * Retains the mutability rule and current value of one lexical binding.
     *
     * @param mutable whether assignment may replace the binding
     * @param value current Mote value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Binding(boolean mutable, @NotNull Object value) {
    }

    /**
     * Runtime budget, guest stack and output accounting for this run.
     */
    @NotNull
    private final ExecutionContext context;

    /**
     * Destination receiving built-in {@code print} output.
     */
    @NotNull
    private final Appendable out;

    /**
     * Root lexical environment shared by top-level statements and function calls.
     */
    @NotNull
    private final Environment global = Environment.root();

    /**
     * Top-level functions indexed for forward calls; iteration never reaches output.
     */
    @NotNull
    private final Map<String, MoteSyntax.Function> functions = new HashMap<>();

    /**
     * Creates one single-run interpreter.
     *
     * @param context the active evaluator context
     * @param out the output destination
     * @throws NullPointerException if an argument is {@code null}
     */
    MoteInterpreter(@NotNull final ExecutionContext context, @NotNull final Appendable out) {
        this.context = Objects.requireNonNull(context, "context");
        this.out = Objects.requireNonNull(out, "out");
    }

    /**
     * Adds an immutable host binding to the global scope before evaluation.
     *
     * @param name the binding name
     * @param value a Mote integer, Boolean or string
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the name is already bound
     */
    void bind(@NotNull final String name, @NotNull final Object value) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(value, "value");
        if (!this.global.define(name, new Binding(false, value))) {
            throw new IllegalStateException("binding already exists: " + name);
        }
    }

    // @formatter:off
    // @start region="moteInterpreterRun"
    /**
     * Evaluates one checked file in its global environment.
     *
     * @param file the clean complete-file view
     * @return a Mote integer, Boolean, string or {@link Unit#UNIT}
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws Failure if guest evaluation reports an error
     * @throws UncheckedIOException if writing built-in output fails
     */
    @NotNull
    Object run(@NotNull final MoteSyntax.File file) {
        Objects.requireNonNull(file, "file");
        for (final MoteSyntax.Function function : file.functions()) {
            final SyntaxToken token = Objects.requireNonNull(function.name(), "checked function name");
            this.functions.putIfAbsent(token.text(), function);
        }
        return this.items(file.items(), this.global);
    }

    /**
     * Converts a Mote value to its source-level display form.
     *
     * @param value a non-null Mote value
     * @return {@code ()} for unit, otherwise the ordinary scalar spelling
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    static String show(@NotNull final Object value) {
        Objects.requireNonNull(value, "value");
        return value == Unit.UNIT ? "()" : String.valueOf(value);
    }
    // @end
    // @formatter:on

    /**
     * Evaluates a source-ordered item list and returns only its last bare expression value.
     *
     * @param items statements, declarations and bare expressions in source order
     * @param environment lexical environment used for the items
     * @return the last bare expression value, or unit when the last item has no value
     */
    @NotNull
    private Object items(@NotNull final List<MoteSyntax.Item> items, @NotNull final Environment environment) {
        Object result = Unit.UNIT;
        for (final MoteSyntax.Item item : items) {
            this.context.statement(item.syntax().span());
            result = switch (item) {
                case MoteSyntax.Function _ -> Unit.UNIT;
                case MoteSyntax.Let binding -> this.binding(binding, environment);
                case MoteSyntax.ExprStmt statement -> {
                    final MoteSyntax.Expr expression = statement.expression();
                    if (expression != null) {
                        this.eval(expression, environment);
                    }
                    yield Unit.UNIT;
                }
                case MoteSyntax.Expr expression -> this.eval(expression, environment);
            };
        }
        return result;
    }

    // @formatter:off
    // @start region="moteInterpreterEval"
    /**
     * Evaluates one expression while charging a runtime step.
     *
     * @param expression the clean expression view
     * @param environment lexical environment visible at the expression
     * @return the resulting Mote value
     */
    @NotNull
    private Object eval(@NotNull final MoteSyntax.Expr expression,
                        @NotNull final Environment environment) {
        this.context.step();
        return switch (expression) {
            case MoteSyntax.Literal literal -> this.literal(literal);
            case MoteSyntax.Name name -> this.name(name, environment);
            case MoteSyntax.Paren parenthesized -> this.eval(
                    Objects.requireNonNull(
                            parenthesized.inner(), "checked parenthesized expression"),
                    environment);
            case MoteSyntax.Prefix prefix -> this.prefix(prefix, environment);
            case MoteSyntax.Binary binary -> this.binary(binary, environment);
            case MoteSyntax.Assign assignment -> this.assign(assignment, environment);
            case MoteSyntax.Call call -> this.call(call, environment);
            case MoteSyntax.Block block -> this.items(block.items(), environment.child());
            case MoteSyntax.If conditional -> this.conditional(conditional, environment);
            case MoteSyntax.While loop -> this.loop(loop, environment);
        };
    }
    // @end
    // @formatter:on

    /**
     * Evaluates one literal token.
     *
     * @param literal the clean literal view
     * @return the decoded integer, Boolean or string value
     */
    @NotNull
    private Object literal(@NotNull final MoteSyntax.Literal literal) {
        final SyntaxToken token = Objects.requireNonNull(literal.token(), "checked literal token");
        if (token.kind().equals(MoteKind.KINDS.kind(MoteKind.INT))) {
            return Long.parseLong(token.text());
        }
        if (token.kind().equals(MoteKind.KINDS.kind(MoteKind.TRUE))) {
            return Boolean.TRUE;
        }
        if (token.kind().equals(MoteKind.KINDS.kind(MoteKind.FALSE))) {
            return Boolean.FALSE;
        }
        final String text = token.text();
        return Escapes.decode(text, 1, text.length() - 1, EscapeSyntax.javaLike(), (_, _, _) -> {
            // Unknown escapes are preserved by the decoder and are intentionally accepted by Mote.
        });
    }

    /**
     * Resolves one visible binding or reports {@code MT0101}.
     *
     * @param name the name expression to resolve
     * @param environment lexical environment visible at the name
     * @return the bound Mote value
     */
    @NotNull
    private Object name(@NotNull final MoteSyntax.Name name, @NotNull final Environment environment) {
        final Object value = environment.lookup(name.name());
        if (value instanceof final Binding binding) {
            return binding.value();
        }
        throw this.fail(
                MoteCodes.UNKNOWN_NAME,
                MoteCodes.UNKNOWN_NAME.message(Arg.symbol("name", name.name())),
                name.syntax().span());
    }

    /**
     * Defines one binding and replaces a same-scope declaration as Mote shadowing requires.
     *
     * @param declaration the checked binding declaration
     * @param environment lexical environment receiving the binding
     * @return the unit value
     */
    @NotNull
    private Object binding(@NotNull final MoteSyntax.Let declaration, @NotNull final Environment environment) {
        final SyntaxToken name = Objects.requireNonNull(declaration.name(), "checked binding name");
        final MoteSyntax.Expr initializer = Objects.requireNonNull(declaration.value(), "checked initializer");
        final Binding binding = new Binding(declaration.mutable(), this.eval(initializer, environment));
        if (!environment.define(name.text(), binding)) {
            environment.assign(name.text(), binding);
        }
        return Unit.UNIT;
    }

    /**
     * Evaluates one assignment after the source checker has validated its target shape.
     *
     * @param assignment the checked assignment expression
     * @param environment lexical environment containing the target
     * @return the assigned value
     */
    @NotNull
    private Object assign(@NotNull final MoteSyntax.Assign assignment, @NotNull final Environment environment) {
        final MoteSyntax.Name target = (MoteSyntax.Name) Objects.requireNonNull(
                assignment.target(), "checked assignment target");
        final Binding current = (Binding) environment.lookup(target.name());
        if (current == null) {
            throw this.fail(
                    MoteCodes.UNKNOWN_NAME,
                    MoteCodes.UNKNOWN_NAME.message(Arg.symbol("name", target.name())),
                    target.syntax().span());
        }
        if (!current.mutable()) {
            throw this.fail(
                    MoteCodes.IMMUTABLE_BINDING,
                    MoteCodes.IMMUTABLE_BINDING.message(Arg.symbol("name", target.name())),
                    target.syntax().span());
        }
        final Object value = this.eval(
                Objects.requireNonNull(assignment.value(), "checked assignment value"), environment);
        environment.assign(target.name(), new Binding(true, value));
        return value;
    }

    /**
     * Evaluates a prefix operation.
     *
     * @param prefix the checked prefix expression
     * @param environment lexical environment visible at the operand
     * @return the negated integer or Boolean value
     */
    @NotNull
    private Object prefix(@NotNull final MoteSyntax.Prefix prefix, @NotNull final Environment environment) {
        final SyntaxToken operator = Objects.requireNonNull(prefix.operator(), "checked prefix operator");
        final MoteSyntax.Expr operandExpression = Objects.requireNonNull(prefix.operand(), "checked prefix operand");
        final Object operand = this.eval(operandExpression, environment);
        if (operator.kind().equals(MoteKind.KINDS.kind(MoteKind.MINUS))) {
            return -this.integer(operand, operandExpression);
        }
        return !this.bool(operand, operandExpression);
    }

    // @formatter:off
    // @start region="moteInterpreterBinary"
    /**
     * Evaluates one binary operation, preserving short-circuit order.
     *
     * @param binary the checked binary expression
     * @param environment lexical environment visible at both operands
     * @return the operation result
     */
    @NotNull
    private Object binary(@NotNull final MoteSyntax.Binary binary,
                          @NotNull final Environment environment) {
        final MoteSyntax.Expr leftExpression = Objects.requireNonNull(
                binary.left(), "checked left operand");
        final MoteSyntax.Expr rightExpression = Objects.requireNonNull(
                binary.right(), "checked right operand");
        final SyntaxToken operator = Objects.requireNonNull(
                binary.operator(), "checked binary operator");
        final Object left = this.eval(leftExpression, environment);
        if (operator.kind().equals(MoteKind.KINDS.kind(MoteKind.AMP_AMP))) {
            return this.bool(left, leftExpression)
                    && this.bool(this.eval(rightExpression, environment), rightExpression);
        }
        if (operator.kind().equals(MoteKind.KINDS.kind(MoteKind.PIPE_PIPE))) {
            return this.bool(left, leftExpression)
                    || this.bool(this.eval(rightExpression, environment), rightExpression);
        }
        final Object right = this.eval(rightExpression, environment);
        return this.binaryValues(operator, left, right, leftExpression, rightExpression);
    }

    /**
     * Applies an eager binary operator to two already evaluated values.
     *
     * @param operator binary operator token
     * @param left evaluated left value
     * @param right evaluated right value
     * @param leftExpression left operand carrying its diagnostic span
     * @param rightExpression right operand carrying its diagnostic span
     * @return the operation result
     * @throws IllegalStateException if {@code operator} is not an eager binary operator
     */
    @NotNull
    private Object binaryValues(@NotNull final SyntaxToken operator,
                                @NotNull final Object left,
                                @NotNull final Object right,
                                @NotNull final MoteSyntax.Expr leftExpression,
                                @NotNull final MoteSyntax.Expr rightExpression) {
        final MoteKind kind = MoteKind.KINDS.require(operator.kind());
        return switch (kind) {
            case PLUS -> this.plus(left, right, leftExpression, rightExpression);
            case MINUS -> this.integer(left, leftExpression) - this.integer(right, rightExpression);
            case STAR -> this.integer(left, leftExpression) * this.integer(right, rightExpression);
            case SLASH -> this.divide(left, right, leftExpression, rightExpression);
            case LT -> this.integer(left, leftExpression) < this.integer(right, rightExpression);
            case LT_EQ -> this.integer(left, leftExpression) <= this.integer(right, rightExpression);
            case GT -> this.integer(left, leftExpression) > this.integer(right, rightExpression);
            case GT_EQ -> this.integer(left, leftExpression) >= this.integer(right, rightExpression);
            case EQ_EQ -> left.equals(right);
            case BANG_EQ -> !left.equals(right);
            default -> throw new IllegalStateException(
                    "not an eager binary operator: " + operator.text());
        };
    }
    // @end
    // @formatter:on

    /**
     * Applies Mote's integer addition or left-string concatenation.
     *
     * <p>Concatenation charges the full result before creating it, so an allocation limit fails as a diagnostic rather
     * than after a potentially unbounded host allocation.
     *
     * @param left evaluated left value
     * @param right evaluated right value
     * @param leftExpression left operand, consulted only when a type error needs a span
     * @param rightExpression right operand, consulted only when a type error needs a span
     * @return the sum or concatenated string
     */
    @NotNull
    private Object plus(@NotNull final Object left, @NotNull final Object right,
                        @NotNull final MoteSyntax.Expr leftExpression,
                        @NotNull final MoteSyntax.Expr rightExpression) {
        if (left instanceof final String string) {
            final String rightText = show(right);
            this.context.allocate((long) string.length() + rightText.length());
            return string + rightText;
        }
        return this.integer(left, leftExpression) + this.integer(right, rightExpression);
    }

    /**
     * Applies integer division and labels a zero divisor at its own expression.
     *
     * @param left evaluated dividend
     * @param right evaluated divisor
     * @param leftExpression left operand, consulted only when a diagnostic needs a span
     * @param rightExpression right operand, consulted only when a diagnostic needs a span
     * @return the integer quotient
     */
    private long divide(@NotNull final Object left, @NotNull final Object right,
                        @NotNull final MoteSyntax.Expr leftExpression,
                        @NotNull final MoteSyntax.Expr rightExpression) {
        final long dividend = this.integer(left, leftExpression);
        final long divisor = this.integer(right, rightExpression);
        if (divisor == 0L) {
            throw this.fail(
                    MoteCodes.DIVISION_BY_ZERO,
                    MoteCodes.DIVISION_BY_ZERO.message(),
                    rightExpression.syntax().span());
        }
        return dividend / divisor;
    }

    /**
     * Evaluates a conditional expression.
     *
     * @param conditional the checked conditional expression
     * @param environment lexical environment visible at the conditional
     * @return the selected branch value, or unit when a false condition has no alternative
     */
    @NotNull
    private Object conditional(@NotNull final MoteSyntax.If conditional, @NotNull final Environment environment) {
        final MoteSyntax.Expr condition = Objects.requireNonNull(conditional.condition(), "checked condition");
        if (this.bool(this.eval(condition, environment), condition)) {
            return this.eval(Objects.requireNonNull(conditional.thenBranch(), "checked true branch"), environment);
        }
        final MoteSyntax.Expr alternative = conditional.elseBranch();
        return alternative == null ? Unit.UNIT : this.eval(alternative, environment);
    }

    /**
     * Evaluates a loop until its condition becomes false.
     *
     * @param loop the checked loop expression
     * @param environment lexical environment visible at the loop
     * @return the unit value
     */
    @NotNull
    private Object loop(@NotNull final MoteSyntax.While loop, @NotNull final Environment environment) {
        final MoteSyntax.Expr condition = Objects.requireNonNull(loop.condition(), "checked loop condition");
        final MoteSyntax.Block body = Objects.requireNonNull(loop.body(), "checked loop body");
        while (this.bool(this.eval(condition, environment), condition)) {
            this.eval(body, environment);
        }
        return Unit.UNIT;
    }

    // @formatter:off
    // @start region="moteInterpreterCall"
    /**
     * Evaluates call arguments, then dispatches a user function or the built-in {@code print}.
     *
     * @param call the checked call expression
     * @param environment lexical environment used to evaluate the callee and arguments
     * @return the user function result or unit from {@code print}
     */
    @NotNull
    private Object call(@NotNull final MoteSyntax.Call call, @NotNull final Environment environment) {
        final List<Object> arguments = new ArrayList<>();
        for (final MoteSyntax.Expr argument : call.arguments()) {
            arguments.add(this.eval(argument, environment));
        }
        final MoteSyntax.Expr callee = Objects.requireNonNull(call.callee(), "checked callee");
        if (!(callee instanceof final MoteSyntax.Name name)) {
            final Object value = this.eval(callee, environment);
            throw this.mismatch("function name", value, callee.syntax().span());
        }
        final MoteSyntax.Function function = this.functions.get(name.name());
        if (function == null) {
            if ("print".equals(name.name())) {
                return this.print(arguments);
            }
            throw this.fail(
                    MoteCodes.UNKNOWN_NAME,
                    MoteCodes.UNKNOWN_NAME.message(Arg.symbol("name", name.name())),
                    name.syntax().span());
        }
        final List<MoteSyntax.Param> parameters = function.params();
        if (parameters.size() != arguments.size()) {
            throw this.fail(
                    MoteCodes.ARGUMENT_COUNT,
                    MoteCodes.ARGUMENT_COUNT.message(
                            Arg.symbol("name", name.name()),
                            Arg.count("expected", parameters.size(), "argument", "arguments"),
                            Arg.number("actual", arguments.size())),
                    call.syntax().span());
        }
        return this.invoke(name.name(), function, parameters, arguments, call.syntax().span());
    }

    /**
     * Invokes one user function with immutable parameters in a child of the global environment.
     *
     * <p>Repeated parameter names shadow earlier parameters from left to right, matching same-scope Mote bindings.
     *
     * @param name function name used by the guest call frame
     * @param function checked function declaration
     * @param parameters declared parameters in source order
     * @param arguments evaluated arguments in source order
     * @param callSpan source span of the complete call
     * @return the function-body value
     */
    @NotNull
    private Object invoke(@NotNull final String name,
                          @NotNull final MoteSyntax.Function function,
                          @NotNull final List<MoteSyntax.Param> parameters,
                          @NotNull final List<Object> arguments,
                          @NotNull final Span callSpan) {
        this.context.enterCall(new GuestCallSite(name, callSpan));
        try {
            final Environment local = this.global.child();
            for (int index = 0; index < parameters.size(); index++) {
                final SyntaxToken parameter = Objects.requireNonNull(
                        parameters.get(index).name(), "checked parameter");
                final Binding binding = new Binding(false, arguments.get(index));
                if (!local.define(parameter.text(), binding)) {
                    local.assign(parameter.text(), binding);
                }
            }
            final MoteSyntax.Block body = Objects.requireNonNull(
                    function.body(), "checked function body");
            return this.eval(body, local);
        } finally {
            this.context.exitCall();
        }
    }
    // @end
    // @formatter:on

    /**
     * Writes one built-in output line after charging its complete length and storage.
     *
     * <p>Both charges precede every output append. This makes a rejected line invisible to the destination and prevents
     * guest-controlled output from allocating an unbounded host intermediate.
     *
     * @param arguments evaluated values in source order
     * @return the unit value
     * @throws UncheckedIOException if the output destination rejects the line
     */
    @NotNull
    private Object print(@NotNull final List<Object> arguments) {
        final long length = this.outputLength(arguments);
        this.context.output(length);
        this.context.allocate(length);
        try {
            for (int index = 0; index < arguments.size(); index++) {
                if (index > 0) {
                    this.out.append(' ');
                }
                this.out.append(show(arguments.get(index)));
            }
            this.out.append('\n');
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return Unit.UNIT;
    }

    /**
     * Counts the UTF-16 output characters of one built-in {@code print} line without rendering it.
     *
     * @param arguments evaluated values in source order
     * @return the complete line length including separators and line feed
     */
    private long outputLength(@NotNull final List<Object> arguments) {
        long length = 1L;
        for (int index = 0; index < arguments.size(); index++) {
            if (index > 0) {
                length++;
            }
            length += displayLength(arguments.get(index));
        }
        return length;
    }

    /**
     * Counts the UTF-16 output characters of one scalar Mote value without rendering its text.
     *
     * @param value evaluated Mote scalar value
     * @return the length of {@link #show(Object)} for the value
     */
    private static int displayLength(@NotNull final Object value) {
        return switch (value) {
            case Unit _ -> 2;
            case Boolean bool -> bool ? 4 : 5;
            case Long integer -> integerLength(integer);
            case String string -> string.length();
            default -> show(value).length();
        };
    }

    /**
     * Counts the base-ten characters of one long without allocating its decimal spelling.
     *
     * @param value integer whose spelling is counted
     * @return the character count, including a minus sign when present
     */
    private static int integerLength(final long value) {
        if (value == Long.MIN_VALUE) {
            return 20;
        }
        long remaining = value;
        int length = value < 0L ? 1 : 0;
        if (remaining < 0L) {
            remaining = -remaining;
        }
        do {
            length++;
            remaining /= 10L;
        } while (remaining > 0L);
        return length;
    }

    /**
     * Requires an integer and resolves its expression span only for a mismatch.
     *
     * @param value value to check
     * @param expression source expression labelled by a mismatch
     * @return the unboxed integer
     */
    private long integer(@NotNull final Object value, @NotNull final MoteSyntax.Expr expression) {
        if (value instanceof final Long integer) {
            return integer;
        }
        throw this.mismatch("Int", value, expression.syntax().span());
    }

    /**
     * Requires a Boolean and resolves its expression span only for a mismatch.
     *
     * @param value value to check
     * @param expression source expression labelled by a mismatch
     * @return the unboxed Boolean
     */
    private boolean bool(@NotNull final Object value, @NotNull final MoteSyntax.Expr expression) {
        if (value instanceof final Boolean bool) {
            return bool;
        }
        throw this.mismatch("Bool", value, expression.syntax().span());
    }

    /**
     * Creates a typed guest failure at one expression span.
     *
     * @param expected required Mote type name
     * @param value actual guest value
     * @param span source span labelled by the mismatch
     * @return a stackless {@code MT0102} failure
     */
    @NotNull
    private Failure mismatch(@NotNull final String expected, @NotNull final Object value,
                             @NotNull final Span span) {
        return this.fail(
                MoteCodes.TYPE_MISMATCH,
                MoteCodes.TYPE_MISMATCH.message(
                        Arg.type("expected", expected), Arg.type("found", typeName(value))),
                span);
    }

    /**
     * Creates one stackless guest failure with a primary source label.
     *
     * @param code diagnostic code identifying the guest error
     * @param message bound diagnostic message
     * @param span primary source span
     * @return the stackless failure transfer
     */
    @NotNull
    private Failure fail(@NotNull final DiagnosticCode code, @NotNull final Message message,
                         @NotNull final Span span) {
        return new Failure(Diagnostic.builder(code, message).label(Label.primary(span)).build());
    }

    /**
     * Returns the Mote type name of one value.
     *
     * @param value guest or host value to classify
     * @return stable source-level type name
     */
    @NotNull
    private static String typeName(@NotNull final Object value) {
        return switch (value) {
            case Long _ -> "Int";
            case Boolean _ -> "Bool";
            case String _ -> "String";
            case Unit _ -> "Unit";
            default -> "host value";
        };
    }
}
