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

package de.splatgames.aether.nodes.runtime.code;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.GuestCallSite;
import de.splatgames.aether.nodes.runtime.frame.Declaration;
import de.splatgames.aether.nodes.runtime.frame.Frame;
import de.splatgames.aether.nodes.runtime.frame.FrameLayout;
import de.splatgames.aether.nodes.runtime.frame.SlotKind;
import de.splatgames.aether.nodes.runtime.frame.SlotScope;
import de.splatgames.aether.nodes.runtime.frame.VariableRef;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;

/**
 * Supplies a small integer-and-closure language used as a differential oracle for typed code.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MiniLanguage {

    /**
     * Reusable source-less call site for compiled function calls.
     */
    @NotNull
    private static final GuestCallSite CALL_SITE = new GuestCallSite("<fn>", null);

    /**
     * Prevents construction of the test-language container.
     */
    private MiniLanguage() {
    }

    /**
     * Compiles one program into a sealed root layout and statement closure.
     *
     * @param program root statement
     * @return compiled executable program
     */
    @NotNull
    static Compiled compile(@NotNull final Stmt program) {
        final SlotScope root = SlotScope.function("<main>");
        final StatementCode body = compileStmt(root, program);
        root.close();
        return new Compiled(root.layout(), body);
    }

    /**
     * Evaluates one program through the independent name-keyed reference interpreter.
     *
     * @param program root statement
     * @return returned integer, or zero after normal completion
     */
    static long evaluate(@NotNull final Stmt program) {
        final Signal signal = execute(program, new Scope(null));
        return signal.completion() == Completion.RETURN ? signal.value() : 0L;
    }

    /**
     * Infers an expression's slot kind without compiling nested function bodies.
     *
     * @param scope current lexical scope
     * @param expression expression to classify
     * @return object for functions and function variables, primitive otherwise
     */
    @NotNull
    private static SlotKind inferKind(@NotNull final SlotScope scope, @NotNull final Expr expression) {
        if (expression instanceof Fn) {
            return SlotKind.OBJECT;
        }
        if (expression instanceof Var variable) {
            final VariableRef reference = scope.resolve(variable.name());
            if (reference instanceof VariableRef.Local local) {
                return local.kind();
            }
            if (reference instanceof VariableRef.Captured captured) {
                return captured.kind();
            }
            throw new IllegalArgumentException("unresolved variable: " + variable.name());
        }
        return SlotKind.PRIMITIVE;
    }

    /**
     * Compiles one expression with its inferred storage kind.
     *
     * @param scope current lexical scope
     * @param expression expression to compile
     * @return typed expression code
     */
    @NotNull
    private static ExprCode compileExpr(@NotNull final SlotScope scope, @NotNull final Expr expression) {
        if (expression instanceof Const constant) {
            return ExprCode.primitive(Codes.constantLong(constant.value()));
        }
        if (expression instanceof Var variable) {
            return compileVariable(scope.resolve(variable.name()), variable.name());
        }
        if (expression instanceof Add add) {
            final LongCode left = compileExpr(scope, add.left()).requireLong();
            final LongCode right = compileExpr(scope, add.right()).requireLong();
            return ExprCode.primitive((frame, context) ->
                    left.executeLong(frame, context) + right.executeLong(frame, context));
        }
        if (expression instanceof Less less) {
            final LongCode left = compileExpr(scope, less.left()).requireLong();
            final LongCode right = compileExpr(scope, less.right()).requireLong();
            return ExprCode.primitive((frame, context) ->
                    left.executeLong(frame, context) < right.executeLong(frame, context) ? 1L : 0L);
        }
        if (expression instanceof Fn function) {
            final SlotScope nested = scope.nestedFunction("<fn>");
            final Declaration declaration = nested.declare(function.parameter(), null, SlotKind.PRIMITIVE);
            final int parameterSlot = ((Declaration.Declared) declaration).slot();
            final StatementCode body = compileStmt(nested, function.body());
            nested.close();
            final FrameLayout layout = nested.layout();
            return ExprCode.object((frame, context) ->
                    new CompiledClosure(frame, layout, parameterSlot, body));
        }
        final Call call = (Call) expression;
        final ObjectCode function = compileExpr(scope, call.function()).requireObject();
        final LongCode argument = compileExpr(scope, call.argument()).requireLong();
        final ObjectCode invoked = Codes.call(CALL_SITE, (frame, context) -> {
            final Object value = function.execute(frame, context);
            if (!(value instanceof CompiledClosure closure)) {
                throw new IllegalStateException("call target is not a function");
            }
            final Frame callee = new Frame(closure.layout(), closure.parent());
            callee.setLong(closure.parameterSlot(), argument.executeLong(frame, context));
            final Completion completion = Objects.requireNonNull(
                    closure.body().execute(callee, context), "function body returned null");
            if (completion != Completion.RETURN) {
                throw new IllegalStateException("function completed without return: " + completion);
            }
            return Long.valueOf(callee.returnLong());
        });
        return ExprCode.primitive((frame, context) -> ((Long) Objects.requireNonNull(
                invoked.execute(frame, context), "function returned null")).longValue());
    }

    /**
     * Compiles one resolved variable into a typed local or captured load.
     *
     * @param reference resolved reference
     * @param name source name used for failures
     * @return typed variable code
     */
    @NotNull
    private static ExprCode compileVariable(@NotNull final VariableRef reference, @NotNull final String name) {
        if (reference instanceof VariableRef.Unresolved) {
            throw new IllegalArgumentException("unresolved variable: " + name);
        }
        if (reference instanceof VariableRef.Local local) {
            return local.kind() == SlotKind.OBJECT
                    ? ExprCode.object(Codes.local(local.slot()))
                    : ExprCode.primitive(Codes.localLong(local.slot()));
        }
        final VariableRef.Captured captured = (VariableRef.Captured) reference;
        return captured.kind() == SlotKind.OBJECT
                ? ExprCode.object(Codes.captured(captured.depth(), captured.slot()))
                : ExprCode.primitive((frame, context) ->
                        frame.parent(captured.depth()).getLong(captured.slot()));
    }

    /**
     * Compiles one statement recursively over the bounded test-language syntax.
     *
     * @param scope current lexical scope
     * @param statement statement to compile
     * @return compiled statement code
     */
    @NotNull
    private static StatementCode compileStmt(@NotNull final SlotScope scope, @NotNull final Stmt statement) {
        if (statement instanceof Assign assignment) {
            VariableRef target = scope.resolve(assignment.name());
            if (target instanceof VariableRef.Unresolved) {
                final SlotKind kind = inferKind(scope, assignment.value());
                final Declaration declared = scope.declare(assignment.name(), null, kind);
                final Declaration.Declared slot = (Declaration.Declared) declared;
                target = new VariableRef.Local(slot.kind(), slot.slot());
            }
            final ExprCode value = compileExpr(scope, assignment.value());
            return compileAssignment(target, value);
        }
        if (statement instanceof While loop) {
            final LongCode condition = compileExpr(scope, loop.condition()).requireLong();
            final SlotScope child = scope.block();
            final StatementCode body = compileStmt(child, loop.body());
            child.close();
            return Codes.whileLoop(loop.label(),
                    (frame, context) -> condition.executeLong(frame, context) != 0L,
                    body);
        }
        if (statement instanceof DoWhile loop) {
            final LongCode condition = compileExpr(scope, loop.condition()).requireLong();
            final SlotScope child = scope.block();
            final StatementCode body = compileStmt(child, loop.body());
            child.close();
            return Codes.doWhileLoop(loop.label(),
                    body,
                    (frame, context) -> condition.executeLong(frame, context) != 0L);
        }
        if (statement instanceof If conditional) {
            final LongCode condition = compileExpr(scope, conditional.condition()).requireLong();
            final SlotScope thenScope = scope.block();
            final StatementCode thenCode = compileStmt(thenScope, conditional.thenBranch());
            thenScope.close();
            final SlotScope elseScope = scope.block();
            final StatementCode elseCode = compileStmt(elseScope, conditional.elseBranch());
            elseScope.close();
            return Codes.ifThenElse(
                    (frame, context) -> condition.executeLong(frame, context) != 0L,
                    thenCode,
                    elseCode);
        }
        if (statement instanceof Block block) {
            final SlotScope child = scope.block();
            final StatementCode[] statements = new StatementCode[block.statements().size()];
            for (int index = 0; index < statements.length; index++) {
                statements[index] = compileStmt(child, block.statements().get(index));
            }
            child.close();
            return Codes.block(statements);
        }
        if (statement instanceof Break breakStatement) {
            return Codes.breakLoop(breakStatement.label());
        }
        if (statement instanceof Continue continueStatement) {
            return Codes.continueLoop(continueStatement.label());
        }
        final Return returnStatement = (Return) statement;
        return Codes.returnLong(compileExpr(scope, returnStatement.value()).requireLong());
    }

    /**
     * Compiles assignment to a local or captured slot of the same kind.
     *
     * @param target resolved assignment target
     * @param value typed value code
     * @return compiled assignment
     */
    @NotNull
    private static StatementCode compileAssignment(@NotNull final VariableRef target, @NotNull final ExprCode value) {
        final SlotKind targetKind = target instanceof VariableRef.Local local ? local.kind()
                : ((VariableRef.Captured) target).kind();
        if (targetKind != value.kind()) {
            throw new IllegalArgumentException("assignment changes slot kind");
        }
        if (target instanceof VariableRef.Local local) {
            return targetKind == SlotKind.OBJECT
                    ? Codes.assignLocal(local.slot(), value.requireObject())
                    : Codes.assignLocalLong(local.slot(), value.requireLong());
        }
        final VariableRef.Captured captured = (VariableRef.Captured) target;
        if (targetKind == SlotKind.OBJECT) {
            return (frame, context) -> {
                frame.parent(captured.depth()).set(captured.slot(), value.requireObject().execute(frame, context));
                return Completion.NORMAL;
            };
        }
        return (frame, context) -> {
            frame.parent(captured.depth()).setLong(captured.slot(), value.requireLong().executeLong(frame, context));
            return Completion.NORMAL;
        };
    }

    /**
     * Evaluates one expression in the name-keyed reference model.
     *
     * @param expression expression to evaluate
     * @param scope current run-time scope
     * @return a boxed integer or closure
     */
    @NotNull
    private static Object evaluateExpr(@NotNull final Expr expression, @NotNull final Scope scope) {
        if (expression instanceof Const constant) {
            return Long.valueOf(constant.value());
        }
        if (expression instanceof Var variable) {
            return scope.require(variable.name());
        }
        if (expression instanceof Add add) {
            return Long.valueOf(asLong(evaluateExpr(add.left(), scope)) + asLong(evaluateExpr(add.right(), scope)));
        }
        if (expression instanceof Less less) {
            return Long.valueOf(asLong(evaluateExpr(less.left(), scope)) < asLong(evaluateExpr(less.right(), scope))
                    ? 1L : 0L);
        }
        if (expression instanceof Fn function) {
            return new ReferenceClosure(scope, function);
        }
        final Call call = (Call) expression;
        final Object target = evaluateExpr(call.function(), scope);
        if (!(target instanceof ReferenceClosure closure)) {
            throw new IllegalStateException("call target is not a function");
        }
        final long argument = asLong(evaluateExpr(call.argument(), scope));
        final Scope callee = new Scope(closure.parent());
        callee.define(closure.function().parameter(), Long.valueOf(argument));
        final Signal result = execute(closure.function().body(), callee);
        if (result.completion() != Completion.RETURN) {
            throw new IllegalStateException("function completed without return: " + result.completion());
        }
        return Long.valueOf(result.value());
    }

    /**
     * Executes one statement in the independent name-keyed model.
     *
     * @param statement statement to execute
     * @param scope current run-time scope
     * @return completion signal
     */
    @NotNull
    private static Signal execute(@NotNull final Stmt statement, @NotNull final Scope scope) {
        if (statement instanceof Assign assignment) {
            final Object value = evaluateExpr(assignment.value(), scope);
            if (!scope.assign(assignment.name(), value)) {
                scope.define(assignment.name(), value);
            }
            return Signal.normal();
        }
        if (statement instanceof While loop) {
            while (asLong(evaluateExpr(loop.condition(), scope)) != 0L) {
                final Signal body = execute(loop.body(), new Scope(scope));
                if (body.completion() == Completion.RETURN) {
                    return body;
                }
                if (body.completion() == Completion.BREAK) {
                    if (body.label() == Frame.NO_LABEL || body.label() == loop.label()) {
                        return Signal.normal();
                    }
                    return body;
                }
                if (body.completion() == Completion.CONTINUE
                        && body.label() != Frame.NO_LABEL
                        && body.label() != loop.label()) {
                    return body;
                }
            }
            return Signal.normal();
        }
        if (statement instanceof DoWhile loop) {
            while (true) {
                final Signal body = execute(loop.body(), new Scope(scope));
                if (body.completion() == Completion.RETURN) {
                    return body;
                }
                if (body.completion() == Completion.BREAK) {
                    if (body.label() == Frame.NO_LABEL || body.label() == loop.label()) {
                        return Signal.normal();
                    }
                    return body;
                }
                if (body.completion() == Completion.CONTINUE
                        && body.label() != Frame.NO_LABEL
                        && body.label() != loop.label()) {
                    return body;
                }
                if (asLong(evaluateExpr(loop.condition(), scope)) == 0L) {
                    return Signal.normal();
                }
            }
        }
        if (statement instanceof If conditional) {
            return execute(asLong(evaluateExpr(conditional.condition(), scope)) != 0L
                    ? conditional.thenBranch() : conditional.elseBranch(), new Scope(scope));
        }
        if (statement instanceof Block block) {
            final Scope child = new Scope(scope);
            for (final Stmt childStatement : block.statements()) {
                final Signal result = execute(childStatement, child);
                if (result.completion() != Completion.NORMAL) {
                    return result;
                }
            }
            return Signal.normal();
        }
        if (statement instanceof Break breakStatement) {
            return new Signal(Completion.BREAK, breakStatement.label(), 0L);
        }
        if (statement instanceof Continue continueStatement) {
            return new Signal(Completion.CONTINUE, continueStatement.label(), 0L);
        }
        final Return returnStatement = (Return) statement;
        return new Signal(Completion.RETURN, Frame.NO_LABEL, asLong(evaluateExpr(returnStatement.value(), scope)));
    }

    /**
     * Requires a boxed reference-model value to be an integer.
     *
     * @param value boxed value
     * @return unboxed integer
     */
    private static long asLong(@NotNull final Object value) {
        if (!(value instanceof Long number)) {
            throw new IllegalStateException("value is not an integer");
        }
        return number.longValue();
    }

    /**
     * Closed expression syntax of the test language.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    sealed interface Expr permits Const, Var, Add, Less, Fn, Call {
    }

    /**
     * Closed statement syntax of the test language.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    sealed interface Stmt permits Assign, While, DoWhile, If, Block, Break, Continue, Return {
    }

    /**
     * Integer constant expression.
     *
     * @param value literal value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Const(long value) implements Expr {
    }

    /**
     * Variable reference expression.
     *
     * @param name lexical name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Var(@NotNull String name) implements Expr {
    }

    /**
     * Wrapping integer addition expression.
     *
     * @param left left operand
     * @param right right operand
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Add(@NotNull Expr left, @NotNull Expr right) implements Expr {
    }

    /**
     * Integer less-than expression producing zero or one.
     *
     * @param left left operand
     * @param right right operand
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Less(@NotNull Expr left, @NotNull Expr right) implements Expr {
    }

    /**
     * One-argument function expression capturing its lexical environment.
     *
     * @param parameter parameter name
     * @param body function body
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Fn(@NotNull String parameter, @NotNull Stmt body) implements Expr {
    }

    /**
     * One-argument function call expression returning an integer.
     *
     * @param function function-valued expression
     * @param argument integer argument
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Call(@NotNull Expr function, @NotNull Expr argument) implements Expr {
    }

    /**
     * Assignment that defines in the current scope when no visible binding exists.
     *
     * @param name target name
     * @param value assigned expression
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Assign(@NotNull String name, @NotNull Expr value) implements Stmt {
    }

    /**
     * Labelled or unlabelled pre-test loop.
     *
     * @param label target label or {@link Frame#NO_LABEL}
     * @param condition integer truth condition
     * @param body loop body
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record While(int label, @NotNull Expr condition, @NotNull Stmt body) implements Stmt {
    }

    /**
     * Labelled or unlabelled post-test loop.
     *
     * @param label target label or {@link Frame#NO_LABEL}
     * @param body loop body executed before every condition test
     * @param condition integer truth condition evaluated after a normal or consumed-continue body
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record DoWhile(int label, @NotNull Stmt body, @NotNull Expr condition) implements Stmt {
    }

    /**
     * Conditional statement with explicit branches.
     *
     * @param condition integer truth condition
     * @param thenBranch branch for a nonzero condition
     * @param elseBranch branch for a zero condition
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record If(@NotNull Expr condition, @NotNull Stmt thenBranch, @NotNull Stmt elseBranch) implements Stmt {
    }

    /**
     * Lexically scoped statement sequence.
     *
     * @param statements ordered statements
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Block(@NotNull List<Stmt> statements) implements Stmt {

        /**
         * Snapshots and validates the statement sequence.
         *
         * @throws NullPointerException if {@code statements} or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Block {
            statements = List.copyOf(statements);
        }
    }

    /**
     * Loop-break statement.
     *
     * @param label target label or {@link Frame#NO_LABEL}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Break(int label) implements Stmt {
    }

    /**
     * Loop-continue statement.
     *
     * @param label target label or {@link Frame#NO_LABEL}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Continue(int label) implements Stmt {
    }

    /**
     * Integer return statement.
     *
     * @param value returned expression
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Return(@NotNull Expr value) implements Stmt {
    }

    /**
     * Executable compiled program.
     *
     * @param layout sealed root layout
     * @param body compiled root statement
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Compiled(@NotNull FrameLayout layout, @NotNull StatementCode body) {

        /**
         * Executes the program in a fresh root frame.
         *
         * @param context context charged by loops and calls
         * @return returned integer, or zero after normal completion
         */
        long run(@NotNull final ExecutionContext context) {
            final Frame frame = new Frame(this.layout, null);
            final Completion completion = this.body.execute(frame, context);
            return completion == Completion.RETURN ? frame.returnLong() : 0L;
        }
    }

    /**
     * Typed expression compilation result.
     *
     * @param kind expression storage kind
     * @param longCode primitive code when applicable
     * @param objectCode object code when applicable
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ExprCode(@NotNull SlotKind kind,
                            @Nullable LongCode longCode,
                            @Nullable ObjectCode objectCode) {

        /**
         * Creates a primitive expression result.
         *
         * @param code primitive code
         * @return typed result
         */
        @NotNull
        private static ExprCode primitive(@NotNull final LongCode code) {
            return new ExprCode(SlotKind.PRIMITIVE, code, null);
        }

        /**
         * Creates an object expression result.
         *
         * @param code object code
         * @return typed result
         */
        @NotNull
        private static ExprCode object(@NotNull final ObjectCode code) {
            return new ExprCode(SlotKind.OBJECT, null, code);
        }

        /**
         * Requires primitive code from this result.
         *
         * @return primitive code
         * @throws IllegalArgumentException if this is object code
         */
        @NotNull
        private LongCode requireLong() {
            if (this.longCode == null) {
                throw new IllegalArgumentException("object expression used as integer");
            }
            return this.longCode;
        }

        /**
         * Requires object code from this result.
         *
         * @return object code
         * @throws IllegalArgumentException if this is primitive code
         */
        @NotNull
        private ObjectCode requireObject() {
            if (this.objectCode == null) {
                throw new IllegalArgumentException("integer expression used as object");
            }
            return this.objectCode;
        }
    }

    /**
     * Compiled closure value carrying its display parent and body.
     *
     * @param parent captured enclosing frame
     * @param layout callee layout
     * @param parameterSlot primitive parameter slot
     * @param body compiled body
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record CompiledClosure(@NotNull Frame parent,
                                   @NotNull FrameLayout layout,
                                   int parameterSlot,
                                   @NotNull StatementCode body) {
    }

    /**
     * Reference closure value carrying its lexical parent and syntax.
     *
     * @param parent captured lexical environment
     * @param function function syntax
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ReferenceClosure(@NotNull Scope parent, @NotNull Fn function) {
    }

    /**
     * Reference-interpreter completion signal.
     *
     * @param completion completion kind
     * @param label loop target
     * @param value returned integer
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Signal(@NotNull Completion completion, int label, long value) {

        /**
         * Creates a normal completion.
         *
         * @return normal signal
         */
        @NotNull
        private static Signal normal() {
            return new Signal(Completion.NORMAL, Frame.NO_LABEL, 0L);
        }
    }

    /**
     * Ordered lexical environment used only by the independent reference evaluator.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Scope {

        /**
         * Lexical parent, or {@code null} for the root.
         */
        @Nullable
        private final Scope parent;

        /**
         * Bindings defined in this exact scope.
         */
        @NotNull
        private final LinkedHashMap<String, Object> values = new LinkedHashMap<>();

        /**
         * Creates one lexical environment.
         *
         * @param parent lexical parent, or {@code null}
         */
        private Scope(@Nullable final Scope parent) {
            this.parent = parent;
        }

        /**
         * Defines or replaces one local value for valid generated programs.
         *
         * @param name binding name
         * @param value non-null value
         */
        private void define(@NotNull final String name, @NotNull final Object value) {
            this.values.put(name, value);
        }

        /**
         * Assigns the nearest visible binding.
         *
         * @param name binding name
         * @param value non-null value
         * @return whether a binding was found
         */
        private boolean assign(@NotNull final String name, @NotNull final Object value) {
            Scope scope = this;
            while (scope != null) {
                if (scope.values.containsKey(name)) {
                    scope.values.put(name, value);
                    return true;
                }
                scope = scope.parent;
            }
            return false;
        }

        /**
         * Requires the nearest visible binding.
         *
         * @param name binding name
         * @return bound non-null value
         * @throws IllegalArgumentException if the name is unbound
         */
        @NotNull
        private Object require(@NotNull final String name) {
            Scope scope = this;
            while (scope != null) {
                final Object value = scope.values.get(name);
                if (value != null || scope.values.containsKey(name)) {
                    return Objects.requireNonNull(value);
                }
                scope = scope.parent;
            }
            throw new IllegalArgumentException("unresolved variable: " + name);
        }
    }
}
