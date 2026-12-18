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
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.StepLimitExceeded;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Differentially verifies closure compilation on hand-written language programs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ClosureLanguageTest {

    @Test
    @DisplayName("nested labelled loops agree with the reference interpreter")
    void executesNestedLabelledLoops() {
        final MiniLanguage.Stmt program = block(
                new MiniLanguage.Assign("i", new MiniLanguage.Const(0L)),
                new MiniLanguage.While(1,
                        new MiniLanguage.Less(new MiniLanguage.Var("i"), new MiniLanguage.Const(3L)),
                        block(
                                new MiniLanguage.Assign("i", new MiniLanguage.Add(
                                        new MiniLanguage.Var("i"), new MiniLanguage.Const(1L))),
                                new MiniLanguage.While(2, new MiniLanguage.Const(1L),
                                        new MiniLanguage.If(
                                                new MiniLanguage.Less(
                                                        new MiniLanguage.Var("i"),
                                                        new MiniLanguage.Const(2L)),
                                                new MiniLanguage.Continue(1),
                                                new MiniLanguage.Break(2))))),
                new MiniLanguage.Return(new MiniLanguage.Var("i")));

        assertThat(runAndCompare(program)).isEqualTo(3L);
    }

    @Test
    @DisplayName("a closure captures primitive variables across two function levels")
    void capturesAcrossTwoFunctions() {
        final MiniLanguage.Stmt innerBody = new MiniLanguage.Return(new MiniLanguage.Add(
                new MiniLanguage.Add(new MiniLanguage.Var("x"), new MiniLanguage.Var("a")),
                new MiniLanguage.Var("b")));
        final MiniLanguage.Stmt middleBody = block(
                new MiniLanguage.Assign("inner", new MiniLanguage.Fn("b", innerBody)),
                new MiniLanguage.Return(new MiniLanguage.Call(
                        new MiniLanguage.Var("inner"), new MiniLanguage.Const(5L))));
        final MiniLanguage.Stmt program = block(
                new MiniLanguage.Assign("x", new MiniLanguage.Const(10L)),
                new MiniLanguage.Assign("middle", new MiniLanguage.Fn("a", middleBody)),
                new MiniLanguage.Return(new MiniLanguage.Call(
                        new MiniLanguage.Var("middle"), new MiniLanguage.Const(2L))));

        assertThat(runAndCompare(program)).isEqualTo(17L);
    }

    @Test
    @DisplayName("recursive fib fifteen agrees with the reference interpreter")
    void executesRecursiveFunction() {
        final MiniLanguage.Expr n = new MiniLanguage.Var("n");
        final MiniLanguage.Expr recursive = new MiniLanguage.Add(
                new MiniLanguage.Call(new MiniLanguage.Var("fib"),
                        new MiniLanguage.Add(n, new MiniLanguage.Const(-1L))),
                new MiniLanguage.Call(new MiniLanguage.Var("fib"),
                        new MiniLanguage.Add(n, new MiniLanguage.Const(-2L))));
        final MiniLanguage.Stmt body = new MiniLanguage.If(
                new MiniLanguage.Less(n, new MiniLanguage.Const(2L)),
                new MiniLanguage.Return(n),
                new MiniLanguage.Return(recursive));
        final MiniLanguage.Stmt program = block(
                new MiniLanguage.Assign("fib", new MiniLanguage.Fn("n", body)),
                new MiniLanguage.Return(new MiniLanguage.Call(
                        new MiniLanguage.Var("fib"), new MiniLanguage.Const(15L))));

        assertThat(runAndCompare(program)).isEqualTo(610L);
    }

    @Test
    @DisplayName("early return skips every later statement")
    void propagatesEarlyReturn() {
        final MiniLanguage.Stmt program = block(
                new MiniLanguage.If(
                        new MiniLanguage.Const(1L),
                        new MiniLanguage.Return(new MiniLanguage.Const(9L)),
                        new MiniLanguage.Return(new MiniLanguage.Const(0L))),
                new MiniLanguage.Return(new MiniLanguage.Const(100L)));

        assertThat(runAndCompare(program)).isEqualTo(9L);
    }

    @Test
    @DisplayName("step-limit outcome is independent of fuel window")
    void abortsAtSameStepAcrossWindows() {
        final MiniLanguage.Stmt program = new MiniLanguage.While(
                -1, new MiniLanguage.Const(1L), block());
        final MiniLanguage.Compiled compiled = MiniLanguage.compile(program);

        for (final int window : new int[]{1, 7, 4_096}) {
            final ExecutionContext context = ExecutionContext.builder()
                    .limits(ExecutionLimits.DEFAULTS.withMaxSteps(10L).withCheckWindow(window))
                    .build();
            assertThatThrownBy(() -> compiled.run(context)).isInstanceOf(StepLimitExceeded.class);
            assertThat(context.stepsUsed()).isEqualTo(10L);
        }
    }

    /**
     * Runs a program through compiled slots and the independent name-keyed evaluator.
     *
     * @param program program to compare
     * @return the shared literal value
     */
    private static long runAndCompare(@NotNull final MiniLanguage.Stmt program) {
        final long expected = MiniLanguage.evaluate(program);
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.UNLIMITED)
                .build();
        final long actual = MiniLanguage.compile(program).run(context);
        assertThat(actual).isEqualTo(expected);
        return actual;
    }

    /**
     * Creates a block from a concise test statement list.
     *
     * @param statements statements in execution order
     * @return immutable block syntax
     */
    @NotNull
    private static MiniLanguage.Block block(@NotNull final MiniLanguage.Stmt @NotNull ... statements) {
        return new MiniLanguage.Block(List.of(statements));
    }
}
