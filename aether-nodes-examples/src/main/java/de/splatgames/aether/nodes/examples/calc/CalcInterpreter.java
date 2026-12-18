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
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.runtime.EvaluationResult;
import de.splatgames.aether.nodes.runtime.Evaluations;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.source.SourceUnit;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Interprets calculator record trees under cooperative runtime limits.
 *
 * <p>The interpreter applies the calculator's wrapping {@code long} arithmetic and uses zero for a recovered missing
 * operand. It charges one step per record node. The example's recursive walk runs on the evaluator's large-stack
 * platform thread; native stack exhaustion becomes runtime diagnostic {@code AN0652} rather than crashing the caller.
 *
 * <h2>Thread safety</h2>
 * The interpreter retains no mutable state. The shared limits are immutable, and calls may run concurrently.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CalcTrees
 * @see Evaluations
 */
public final class CalcInterpreter {

    /**
     * Restrictive non-time limits used by the text-to-value convenience route.
     */
    @NotNull
    public static final ExecutionLimits LIMITS = ExecutionLimits.RESTRICTIVE.withDeadline(null);

    /**
     * Prevents construction of the interpreter container.
     */
    private CalcInterpreter() {
    }

    // @formatter:off
    // @start region="calcInterpreterRun"
    /**
     * Evaluates one calculator tree under explicit limits.
     *
     * @param root calculator record-tree root
     * @param limits cooperative execution limits
     * @return complete evaluator outcome
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Blocking
    static EvaluationResult<Long> evaluate(@NotNull final CalcTrees.Expr root,
                                           @NotNull final ExecutionLimits limits) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(limits, "limits");
        return Evaluations.run(limits, context -> eval(root, context));
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="calcInterpreterEval"
    /**
     * Recursively interprets one node while charging exactly one step for it.
     *
     * @param expression current expression node
     * @param context active evaluation context
     * @return wrapping calculator value
     */
    private static long eval(@NotNull final CalcTrees.Expr expression,
                             @NotNull final ExecutionContext context) {
        context.step();
        return switch (expression) {
            case CalcTrees.Num number -> number.value();
            case CalcTrees.Neg negate -> -eval(negate.operand(), context);
            case CalcTrees.Add add -> eval(add.left(), context) + eval(add.right(), context);
            case CalcTrees.Sub subtract ->
                    eval(subtract.left(), context) - eval(subtract.right(), context);
            case CalcTrees.Mul multiply ->
                    eval(multiply.left(), context) * eval(multiply.right(), context);
            case CalcTrees.Missing _ -> 0L;
        };
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="calcInterpreterText"
    /**
     * Parses and evaluates one caller-owned calculator source unit.
     *
     * <p>Malformed text appends parser diagnostics and returns {@code null}. This route accepts 511 nested parse
     * groups and reports {@code AN0202} at the 512th group. Runtime aborts and failures append their primary runtime
     * diagnostic and return {@code null}. Evaluation applies
     * {@link #LIMITS}, which has no wall-time deadline, so machine scheduling cannot turn a valid source into a
     * timeout.
     * Cancellation during parsing propagates to the caller.
     *
     * @param unit calculator source unit
     * @param diagnostics open collector receiving parse and runtime diagnostics
     * @param cancellation cooperative parse cancellation signal
     * @return decimal result text, or {@code null} after any error
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if {@code diagnostics} is finished or joined
     * @throws de.splatgames.aether.nodes.control.CancelledException if parsing observes cancellation
     */
    @Nullable
    public static String evaluateToText(@NotNull final SourceUnit unit,
                                        @NotNull final Diagnostics diagnostics,
                                        @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(cancellation, "cancellation");
        final ParseResult<CalcTrees.Expr> parsed = Calculator.CALC.parseValue(
                unit,
                diagnostics,
                cancellation,
                CalcTrees.ExprParser::new,
                CalcTrees.ExprParser::expression);
        final CalcTrees.Expr value = parsed.value();
        if (parsed.hasErrors() || value == null) {
            return null;
        }
        final EvaluationResult<Long> result = evaluate(value, LIMITS);
        if (result instanceof final EvaluationResult.Completed<Long> completed) {
            return Long.toString(completed.value());
        }
        final Diagnostic diagnostic = Objects.requireNonNull(result.toDiagnostic());
        diagnostics.emit(diagnostic);
        return null;
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="calcInterpreterDescribe"
    /**
     * Produces one bounded walkthrough description for every evaluator outcome.
     *
     * @param result complete calculator evaluation result
     * @return value text, abort message, failure type or {@code stuck}
     * @throws NullPointerException if {@code result} is {@code null}
     */
    @NotNull
    public static String describe(@NotNull final EvaluationResult<Long> result) {
        Objects.requireNonNull(result, "result");
        return switch (result) {
            case EvaluationResult.Completed<Long> completed -> Long.toString(completed.value());
            case EvaluationResult.Aborted<Long> aborted -> aborted.abort().getMessage();
            case EvaluationResult.Failed<Long> failed ->
                    "failed: " + failed.failure().getClass().getSimpleName();
            case EvaluationResult.Unresponsive<Long> _ -> "stuck";
        };
    }
    // @end
    // @formatter:on

    /**
     * Parses and evaluates command-line fragments, or a built-in expression when none are supplied.
     *
     * @param args expression fragments joined with spaces
     * @throws NullPointerException if {@code args} is {@code null}
     */
    public static void main(@NotNull final String[] args) {
        Objects.requireNonNull(args, "args");
        final String text = args.length == 0 ? "(4 - 1) * 3" : String.join(" ", args);
        final LanguageResult<CalcTrees.Expr> parsed = CalcTrees.parse(text);
        if (parsed.hasErrors() || parsed.value() == null) {
            System.err.print(parsed.render());
            System.exit(1);
            return;
        }
        IO.println(describe(evaluate(parsed.value(), LIMITS)));
    }
}
