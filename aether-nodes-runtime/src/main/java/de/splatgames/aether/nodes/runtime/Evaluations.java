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

package de.splatgames.aether.nodes.runtime;

import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Runs simple guest evaluations on a lazily created JVM-wide default evaluator.
 *
 * <p>The default evaluator uses {@link ExecutionLimits#DEFAULTS}, no capabilities, daemon platform workers with
 * sixty-four-mebibyte stacks, one worker per available processor up to 4,096, and one second of unresponsive grace. It
 * is never closed. All callers in the JVM share its permits; an unresponsive evaluation reduces available concurrency
 * until its abandoned thread actually exits.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=evaluationsRun :
 * final ExecutionLimits limits = ExecutionLimits.DEFAULTS.withMaxSteps(2);
 * final EvaluationResult<Integer> result = Evaluations.run(limits, context -> {
 *     context.step();
 *     if (exhaust) {
 *         context.step(2);
 *     }
 *     return 42;
 * });
 * return switch (result) {
 *     case EvaluationResult.Completed<?> completed ->
 *             "value " + completed.value() + " after " + completed.stats().steps() + " step";
 *     case EvaluationResult.Aborted<?> aborted ->
 *             "aborted " + aborted.abort().kind() + " after " + aborted.stats().steps() + " step";
 *     case EvaluationResult.Failed<?> failed ->
 *             "failed " + failed.failure().getClass().getSimpleName();
 *     case EvaluationResult.Unresponsive<?> unresponsive ->
 *             "unresponsive " + unresponsive.reason();
 * };
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Static operations are thread-safe and may be called concurrently. Each callback receives an independent context.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Evaluator
 * @see EvaluationResult
 */
public final class Evaluations {

    /**
     * Prevents construction of the static facade.
     */
    private Evaluations() {
    }

    /**
     * Runs one evaluation with default execution limits.
     *
     * @param <R> completed value type
     * @param evaluation callback invoked at most once
     * @return the completed, aborted, failed or unresponsive outcome
     * @throws NullPointerException if {@code evaluation} is {@code null}
     * @throws VirtualMachineError if evaluation raises a non-stack VM error
     */
    @Blocking
    @NotNull
    @CheckReturnValue
    public static <R> EvaluationResult<R> run(@NotNull final Evaluation<R> evaluation) {
        return Holder.DEFAULT.run(Objects.requireNonNull(evaluation, "evaluation"));
    }

    /**
     * Runs one evaluation with explicit execution limits and default capabilities.
     *
     * @param <R> completed value type
     * @param limits complete limits for this run
     * @param evaluation callback invoked at most once
     * @return the completed, aborted, failed or unresponsive outcome
     * @throws NullPointerException if an argument is {@code null}
     * @throws VirtualMachineError if evaluation raises a non-stack VM error
     */
    @Blocking
    @NotNull
    @CheckReturnValue
    public static <R> EvaluationResult<R> run(@NotNull final ExecutionLimits limits,
            @NotNull final Evaluation<R> evaluation) {
        Objects.requireNonNull(limits, "limits");
        Objects.requireNonNull(evaluation, "evaluation");
        return Holder.DEFAULT.run(evaluation, Evaluator.Overrides.defaults().withLimits(limits));
    }

    /**
     * Defers default evaluator creation until the facade's first run.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Holder {

        /**
         * JVM-wide evaluator intentionally retained for process lifetime.
         */
        @NotNull
        private static final Evaluator DEFAULT = Evaluator.builder().build();

        /**
         * Prevents construction of the lazy holder.
         */
        private Holder() {
        }
    }
}
