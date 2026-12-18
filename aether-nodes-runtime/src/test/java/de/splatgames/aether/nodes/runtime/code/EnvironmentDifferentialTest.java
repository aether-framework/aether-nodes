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

import de.splatgames.aether.nodes.runtime.Environment;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.frame.Frame;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.SplittableRandom;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Compares an Environment-based mini-language interpreter with compiled frame-slot code.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EnvironmentDifferentialTest {

    @Test
    @DisplayName("three hundred seeded programs agree between environments and compiled slots")
    void seededProgramsAgree() {
        final SplittableRandom random = new SplittableRandom(42L);
        for (int index = 0; index < 300; index++) {
            final MiniLanguage.Stmt program = randomProgram(random);
            final long expected = evaluate(program);
            final ExecutionContext context = ExecutionContext.builder()
                    .limits(ExecutionLimits.UNLIMITED)
                    .build();
            final long actual = MiniLanguage.compile(program).run(context);
            assertThat(actual).as("program %s", index).isEqualTo(expected);
        }
    }

    /**
     * Builds a structurally varied bounded program from one deterministic random source.
     *
     * <p>Every program includes a capturing closure and one through three randomly selected control-flow forms. The
     * generated forms include pre-test and post-test loops, nested labels, matching breaks and matching continues.
     *
     * @param random deterministic source
     * @return generated program
     */
    @NotNull
    private static MiniLanguage.Stmt randomProgram(@NotNull final SplittableRandom random) {
        final List<MiniLanguage.Stmt> statements = new ArrayList<>();
        statements.add(new MiniLanguage.Assign("a", new MiniLanguage.Const(random.nextLong(-100L, 101L))));
        statements.add(new MiniLanguage.Assign("b", new MiniLanguage.Const(random.nextLong(-100L, 101L))));
        statements.add(new MiniLanguage.Assign("i", new MiniLanguage.Const(0L)));
        statements.add(new MiniLanguage.Assign("sum", new MiniLanguage.Const(0L)));
        statements.add(new MiniLanguage.Assign("fn", new MiniLanguage.Fn("p", new MiniLanguage.Return(
                new MiniLanguage.Add(new MiniLanguage.Var("a"), new MiniLanguage.Var("p"))))));
        final int count = 1 + random.nextInt(3);
        for (int index = 0; index < count; index++) {
            statements.add(randomStatement(random));
        }
        statements.add(new MiniLanguage.Return(new MiniLanguage.Call(
                new MiniLanguage.Var("fn"), new MiniLanguage.Add(
                        new MiniLanguage.Var("b"), new MiniLanguage.Var("sum")))));
        return new MiniLanguage.Block(statements);
    }

    /**
     * Selects one bounded control-flow form.
     *
     * @param random deterministic source
     * @return generated statement
     */
    @NotNull
    private static MiniLanguage.Stmt randomStatement(@NotNull final SplittableRandom random) {
        return switch (random.nextInt(5)) {
            case 0 -> randomAssignment(random);
            case 1 -> randomConditional(random);
            case 2 -> randomWhile(random);
            case 3 -> randomNestedLabels(random);
            default -> randomDoWhile(random);
        };
    }

    /**
     * Changes one already-declared primitive binding.
     *
     * @param random deterministic source
     * @return assignment statement
     */
    @NotNull
    private static MiniLanguage.Stmt randomAssignment(@NotNull final SplittableRandom random) {
        final String name = random.nextBoolean() ? "a" : "b";
        return new MiniLanguage.Assign(name, new MiniLanguage.Add(
                new MiniLanguage.Var(name), new MiniLanguage.Const(random.nextLong(-10L, 11L))));
    }

    /**
     * Builds a conditional that changes one predeclared binding.
     *
     * @param random deterministic source
     * @return conditional statement
     */
    @NotNull
    private static MiniLanguage.Stmt randomConditional(@NotNull final SplittableRandom random) {
        final long delta = random.nextLong(-10L, 11L);
        return new MiniLanguage.If(
                new MiniLanguage.Less(new MiniLanguage.Var("a"), new MiniLanguage.Var("b")),
                new MiniLanguage.Assign("a", new MiniLanguage.Add(
                        new MiniLanguage.Var("a"), new MiniLanguage.Const(delta))),
                new MiniLanguage.Assign("b", new MiniLanguage.Add(
                        new MiniLanguage.Var("b"), new MiniLanguage.Const(delta))));
    }

    /**
     * Builds a finite pre-test loop.
     *
     * @param random deterministic source
     * @return bounded loop sequence
     */
    @NotNull
    private static MiniLanguage.Stmt randomWhile(@NotNull final SplittableRandom random) {
        final long limit = random.nextLong(0L, 9L);
        return new MiniLanguage.Block(List.of(
                new MiniLanguage.Assign("i", new MiniLanguage.Const(0L)),
                new MiniLanguage.While(3,
                        new MiniLanguage.Less(new MiniLanguage.Var("i"), new MiniLanguage.Const(limit)),
                        incrementingBody())));
    }

    /**
     * Builds nested labelled loops that propagate an outer break through a post-test loop.
     *
     * @param random deterministic source
     * @return nested labelled-loop sequence
     */
    @NotNull
    private static MiniLanguage.Stmt randomNestedLabels(@NotNull final SplittableRandom random) {
        final long limit = 1L + random.nextLong(8L);
        return new MiniLanguage.Block(List.of(
                new MiniLanguage.Assign("i", new MiniLanguage.Const(0L)),
                new MiniLanguage.While(8,
                        new MiniLanguage.Const(1L),
                        new MiniLanguage.DoWhile(9,
                                new MiniLanguage.Block(List.of(
                                        incrementingSum(),
                                        incrementingIndex(),
                                        new MiniLanguage.If(
                                                new MiniLanguage.Less(
                                                        new MiniLanguage.Var("i"), new MiniLanguage.Const(limit)),
                                                new MiniLanguage.Continue(9),
                                                new MiniLanguage.Break(8)))),
                                new MiniLanguage.Less(
                                        new MiniLanguage.Var("i"), new MiniLanguage.Const(limit))))));
    }

    /**
     * Builds a labelled post-test loop that consumes matching continue and break completions.
     *
     * @param random deterministic source
     * @return post-test loop sequence
     */
    @NotNull
    private static MiniLanguage.Stmt randomDoWhile(@NotNull final SplittableRandom random) {
        final long limit = 1L + random.nextLong(8L);
        return new MiniLanguage.Block(List.of(
                new MiniLanguage.Assign("i", new MiniLanguage.Const(0L)),
                new MiniLanguage.DoWhile(12,
                        new MiniLanguage.Block(List.of(
                                incrementingSum(),
                                incrementingIndex(),
                                new MiniLanguage.If(
                                        new MiniLanguage.Less(
                                                new MiniLanguage.Var("i"), new MiniLanguage.Const(limit)),
                                        new MiniLanguage.Continue(12),
                                        new MiniLanguage.Break(12)))),
                        new MiniLanguage.Less(new MiniLanguage.Var("i"), new MiniLanguage.Const(limit)))));
    }

    /**
     * Builds one loop body that adds to the sum and increments the index.
     *
     * @return loop body
     */
    @NotNull
    private static MiniLanguage.Stmt incrementingBody() {
        return new MiniLanguage.Block(List.of(incrementingSum(), incrementingIndex()));
    }

    /**
     * Builds an assignment that increments the accumulated sum.
     *
     * @return sum increment assignment
     */
    @NotNull
    private static MiniLanguage.Assign incrementingSum() {
        return new MiniLanguage.Assign("sum", new MiniLanguage.Add(
                new MiniLanguage.Var("sum"), new MiniLanguage.Var("i")));
    }

    /**
     * Builds an assignment that advances the loop index.
     *
     * @return index increment assignment
     */
    @NotNull
    private static MiniLanguage.Assign incrementingIndex() {
        return new MiniLanguage.Assign("i", new MiniLanguage.Add(
                new MiniLanguage.Var("i"), new MiniLanguage.Const(1L)));
    }

    /**
     * Evaluates one program from a fresh production environment root.
     *
     * @param program root statement
     * @return returned integer, or zero after normal completion
     */
    private static long evaluate(@NotNull final MiniLanguage.Stmt program) {
        final Signal signal = execute(program, Environment.root());
        return signal.completion() == Completion.RETURN ? signal.value() : 0L;
    }

    /**
     * Evaluates one expression through production environment lookup.
     *
     * @param expression expression to evaluate
     * @param environment current lexical environment
     * @return boxed integer or closure
     */
    @NotNull
    private static Object evaluateExpr(@NotNull final MiniLanguage.Expr expression,
                                       @NotNull final Environment environment) {
        if (expression instanceof MiniLanguage.Const constant) {
            return Long.valueOf(constant.value());
        }
        if (expression instanceof MiniLanguage.Var variable) {
            if (!environment.isBound(variable.name())) {
                throw new IllegalArgumentException("unresolved variable: " + variable.name());
            }
            return Objects.requireNonNull(environment.lookup(variable.name()));
        }
        if (expression instanceof MiniLanguage.Add add) {
            return Long.valueOf(asLong(evaluateExpr(add.left(), environment))
                    + asLong(evaluateExpr(add.right(), environment)));
        }
        if (expression instanceof MiniLanguage.Less less) {
            return Long.valueOf(asLong(evaluateExpr(less.left(), environment))
                    < asLong(evaluateExpr(less.right(), environment)) ? 1L : 0L);
        }
        if (expression instanceof MiniLanguage.Fn function) {
            return new EnvClosure(environment, function);
        }
        final MiniLanguage.Call call = (MiniLanguage.Call) expression;
        final Object target = evaluateExpr(call.function(), environment);
        if (!(target instanceof EnvClosure closure)) {
            throw new IllegalStateException("call target is not a function");
        }
        final Environment callee = closure.parent().child();
        callee.define(closure.function().parameter(), evaluateExpr(call.argument(), environment));
        final Signal result = execute(closure.function().body(), callee);
        if (result.completion() != Completion.RETURN) {
            throw new IllegalStateException("function completed without return: " + result.completion());
        }
        return Long.valueOf(result.value());
    }

    /**
     * Executes one statement through production environment operations.
     *
     * @param statement statement to execute
     * @param environment current lexical environment
     * @return structured completion signal
     */
    @NotNull
    private static Signal execute(@NotNull final MiniLanguage.Stmt statement,
                                  @NotNull final Environment environment) {
        if (statement instanceof MiniLanguage.Assign assignment) {
            final Object value = evaluateExpr(assignment.value(), environment);
            if (!environment.assign(assignment.name(), value)) {
                environment.define(assignment.name(), value);
            }
            return Signal.normal();
        }
        if (statement instanceof MiniLanguage.While loop) {
            while (asLong(evaluateExpr(loop.condition(), environment)) != 0L) {
                final Signal body = execute(loop.body(), environment.child());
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
        if (statement instanceof MiniLanguage.DoWhile loop) {
            while (true) {
                final Signal body = execute(loop.body(), environment.child());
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
                if (asLong(evaluateExpr(loop.condition(), environment)) == 0L) {
                    return Signal.normal();
                }
            }
        }
        if (statement instanceof MiniLanguage.If conditional) {
            return execute(asLong(evaluateExpr(conditional.condition(), environment)) != 0L
                    ? conditional.thenBranch() : conditional.elseBranch(), environment.child());
        }
        if (statement instanceof MiniLanguage.Block block) {
            final Environment child = environment.child();
            for (final MiniLanguage.Stmt childStatement : block.statements()) {
                final Signal result = execute(childStatement, child);
                if (result.completion() != Completion.NORMAL) {
                    return result;
                }
            }
            return Signal.normal();
        }
        if (statement instanceof MiniLanguage.Break breakStatement) {
            return new Signal(Completion.BREAK, breakStatement.label(), 0L);
        }
        if (statement instanceof MiniLanguage.Continue continueStatement) {
            return new Signal(Completion.CONTINUE, continueStatement.label(), 0L);
        }
        final MiniLanguage.Return returnStatement = (MiniLanguage.Return) statement;
        return new Signal(Completion.RETURN, Frame.NO_LABEL,
                asLong(evaluateExpr(returnStatement.value(), environment)));
    }

    /**
     * Requires a reference-evaluator value to be an integer.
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
     * Environment-backed closure value.
     *
     * @param parent captured environment
     * @param function function syntax
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record EnvClosure(@NotNull Environment parent, @NotNull MiniLanguage.Fn function) {
    }

    /**
     * Environment-interpreter completion signal.
     *
     * @param completion completion kind
     * @param label loop label
     * @param value returned integer
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Signal(@NotNull Completion completion, int label, long value) {

        /**
         * Creates a normal completion signal.
         *
         * @return normal signal
         */
        @NotNull
        private static Signal normal() {
            return new Signal(Completion.NORMAL, Frame.NO_LABEL, 0L);
        }
    }
}
