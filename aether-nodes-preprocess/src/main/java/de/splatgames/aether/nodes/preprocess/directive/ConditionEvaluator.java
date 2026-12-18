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

package de.splatgames.aether.nodes.preprocess.directive;

import org.jetbrains.annotations.NotNull;

/**
 * Evaluates expression-style conditions for active conditional branches.
 *
 * <p>An engine invokes the evaluator only for its configured expression {@code if} and {@code elif} forms, only when
 * the enclosing region is active and no earlier branch was selected. It never invokes the evaluator in skipped text or
 * for
 * a literally empty {@link DirectiveLine#argument()}; the framework reports {@code AN0425} first in that case.
 *
 * <p>An evaluator reports syntax and value failures through {@link DirectiveContext#diagnostics()} and returns
 * {@link Condition.Invalid} carrying the resulting proof. {@code AN0426} identifies an invalid condition;
 * {@code AN0425} identifies an argument that expands to nothing. Returning {@code null} is a contract violation and the
 * engine throws {@link NullPointerException} with message {@code condition}. An exception thrown by an evaluator
 * propagates from the engine's run operation. Work proportional to the condition must observe
 * {@link DirectiveContext#cancellation()}.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=conditionEvaluator :
 * final ConditionEvaluator<DirectiveContext> evaluator = (context, line) -> {
 *     return switch (line.argumentText()) {
 *         case "on" -> Condition.of(true);
 *         case "off" -> Condition.of(false);
 *         default -> {
 *             final ErrorReported proof = context.diagnostics().error(
 *                     PreprocessCodes.INVALID_CONDITION,
 *                     line.argument(),
 *                     Arg.text("detail", "expected on or off, found " + line.argumentText()));
 *             yield new Condition.Invalid(proof);
 *         }
 *     };
 * };
 * return evaluator;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * The interface imposes no thread-safety requirement. Engines invoke one run's evaluator on that run's session thread;
 * an implementation shared across runs must synchronize its own mutable state.
 *
 * @param <C> the engine-specific directive context type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Condition
 */
@FunctionalInterface
public interface ConditionEvaluator<C extends DirectiveContext> {

    /**
     * Evaluates one non-empty expression whose result decides whether a branch is active.
     *
     * @param context the callback-scoped engine context
     * @param line the conditional directive and its non-empty argument
     * @return a non-null true, false, or already-diagnosed invalid result
     */
    @NotNull
    Condition evaluate(@NotNull final C context, @NotNull final DirectiveLine line);
}
