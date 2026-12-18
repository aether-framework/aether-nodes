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

package de.splatgames.aether.nodes.examples.conf.script;

import de.splatgames.aether.nodes.control.BudgetDimension;
import de.splatgames.aether.nodes.control.BudgetExceededException;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.process.isolation.limit.BudgetKind;
import de.splatgames.aether.nodes.process.isolation.task.IsolatedTask;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationBudget;
import de.splatgames.aether.nodes.process.isolation.task.TaskContext;
import de.splatgames.aether.nodes.runtime.AbortKind;
import de.splatgames.aether.nodes.runtime.EvaluationResult;
import de.splatgames.aether.nodes.runtime.Evaluator;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.capability.CapabilitySet;
import de.splatgames.aether.nodes.runtime.capability.GuestOutput;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.Map;
import java.util.Objects;

/**
 * Evaluates one computed-configuration script inside a reusable worker JVM.
 *
 * <p>The source named {@value #SOURCE_KEY} contains the script. The task input is an ordered JSON object of host
 * bindings; the output is an ordered JSON object of lazy definition values. Script syntax and guest failures return
 * worker diagnostics located in the host's source unit. Cooperative runtime aborts map to worker budget outcomes.
 *
 * <p>The worker grants bounded log output and deliberately does not grant randomness, keeping isolated evaluation
 * deterministic. One stateless task instance may serve unrelated runs sequentially. Evaluation uses caller-thread mode
 * because the isolation worker already invokes the task on its large-stack evaluation thread.
 *
 * <h2>Thread safety</h2>
 * Instances retain no state and are safe to reuse according to the worker lifecycle.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ConfIsolation
 * @see ConfScripts
 */
public final class ConfScriptTask implements IsolatedTask<JsonValue, JsonValue> {

    // @formatter:off
    // @start region="confScriptTaskCodecs"
    /**
     * Source key under which the host sends the script unit.
     */
    @NotNull
    public static final String SOURCE_KEY = "script";

    /**
     * Creates the public stateless task required by the reflective worker launcher.
     */
    public ConfScriptTask() {
    }

    /**
     * Returns the raw JSON input codec.
     *
     * @return shared raw JSON codec
     */
    @NotNull
    @Override
    public JsonCodec<JsonValue> inputCodec() {
        return JsonCodecs.RAW;
    }

    /**
     * Returns the raw JSON output codec.
     *
     * @return shared raw JSON codec
     */
    @NotNull
    @Override
    public JsonCodec<JsonValue> outputCodec() {
        return JsonCodecs.RAW;
    }
    // @end
    // @formatter:on

    /**
     * Compiles and evaluates the supplied script with the host's deterministic isolation budget.
     *
     * <p>Compilation consumes the task's cooperative wall-time allowance. Evaluation receives only the remaining
     * duration, so its deadline cannot outlive the host's task deadline.
     *
     * @param input ordered JSON bindings object
     * @param context active per-run worker context
     * @return JSON values, or the never-returning result of a context outcome method
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if input is not an object, a binding is invalid, or the script source is absent
     * @throws BudgetExceededException if the evaluator reaches the isolation deadline
     * @throws CancelledException if the task cancellation signal aborts evaluation
     * @throws IllegalStateException if an unexpected evaluator failure or unresponsive caller-thread run occurs
     */
    @NotNull
    @Override
    public JsonValue run(@NotNull final JsonValue input, @NotNull final TaskContext context) {
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(context, "context");
        if (!(input instanceof final JsonObject object)) {
            throw new IllegalArgumentException("script bindings must be a JSON object");
        }
        final Map<String, Object> bindings = ConfScripts.bindings(object);
        final ConfScripts.Program program = ConfScripts.compile(
                context.source(SOURCE_KEY),
                bindings,
                context.diagnostics(),
                context.cancellation());
        if (program == null) {
            return context.fail();
        }

        // @formatter:off
        // @start region="confScriptTaskLimits"
        final Duration deadline = evaluationDeadline(context.budget().remainingNanos(), context.deadline());
        final IsolationBudget budget = context.isolationBudget();
        final ExecutionLimits limits = ExecutionLimits.RESTRICTIVE
                .withMaxSteps(budget.steps())
                .withMaxCallDepth(Math.min(budget.callDepth(), ExecutionLimits.MAX_CALL_DEPTH))
                .withMaxAllocationUnits(budget.allocationUnits())
                .withMaxOutputChars(budget.outputChars())
                .withDeadline(deadline);
        final CapabilitySet capabilities = CapabilitySet.builder()
                .grant(GuestOutput.class, GuestOutput.to(context.log()))
                .build();
        final EvaluationResult<Map<String, Object>> result;
        try (Evaluator evaluator = Evaluator.builder()
                .callerThread()
                .limits(limits)
                .capabilities(capabilities)
                .rootName("<script>")
                .build()) {
            result = evaluator.run(
                    program::execute,
                    Evaluator.Overrides.defaults().withCancellation(context.cancellation()));
        }
        // @end
        // @formatter:on

        // @formatter:off
        // @start region="confScriptTaskOutcome"
        return switch (result) {
            case EvaluationResult.Completed<Map<String, Object>> completed ->
                    ConfScripts.toJson(completed.value());
            case EvaluationResult.Aborted<Map<String, Object>> aborted -> {
                final AbortKind kind = aborted.abort().kind();
                if (kind != AbortKind.DEADLINE) {
                    context.diagnostics().emit(aborted.abort().toDiagnostic());
                }
                final BudgetKind budgetKind = cooperativeBudgetKind(kind);
                if (budgetKind != null) {
                    yield context.exceeded(budgetKind);
                }
                if (kind == AbortKind.DEADLINE) {
                    throw deadlineExceeded(context.deadline());
                }
                if (kind == AbortKind.CANCELLED) {
                    throw CancelledException.shared();
                }
                throw new IllegalStateException("missing cooperative budget mapping: " + kind);
            }
            case EvaluationResult.Failed<Map<String, Object>> failed -> {
                ConfScripts.report(failed, context.diagnostics());
                if (ConfScripts.isGuestError(failed.failure())) {
                    yield context.fail();
                }
                throw new IllegalStateException("script evaluation failed", failed.failure());
            }
            case EvaluationResult.Unresponsive<Map<String, Object>> _ ->
                    throw new IllegalStateException("caller-thread script evaluation became unresponsive");
        };
        // @end
        // @formatter:on
    }

    /**
     * Maps a runtime abort that can finish cooperatively to its isolation-budget dimension.
     *
     * <p>Deadline and cancellation are protocol control outcomes rather than cooperative budget results.
     *
     * @param kind runtime abort classification
     * @return matching isolation budget, or {@code null} for deadline and cancellation
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @Nullable
    static BudgetKind cooperativeBudgetKind(@NotNull final AbortKind kind) {
        Objects.requireNonNull(kind, "kind");
        return switch (kind) {
            case STEPS -> BudgetKind.STEPS;
            case CALL_DEPTH -> BudgetKind.CALL_DEPTH;
            case ALLOCATION -> BudgetKind.ALLOCATION;
            case OUTPUT -> BudgetKind.OUTPUT;
            case CYCLE -> BudgetKind.CYCLE;
            case DEADLINE, CANCELLED -> null;
        };
    }

    /**
     * Converts one captured cooperative remainder to the evaluator's positive deadline.
     *
     * <p>Zero denotes an already expired task deadline and therefore takes the same time-budget path as an evaluator
     * deadline abort. Reading the remainder once keeps a scheduler pause from changing the outcome into an invalid
     * zero-duration evaluator configuration.
     *
     * @param remainingNanos non-negative nanoseconds remaining when evaluation is about to begin
     * @param taskDeadline original positive task deadline
     * @return positive evaluator deadline
     * @throws NullPointerException if {@code taskDeadline} is {@code null}
     * @throws BudgetExceededException if no task time remains
     */
    @NotNull
    static Duration evaluationDeadline(final long remainingNanos, @NotNull final Duration taskDeadline) {
        Objects.requireNonNull(taskDeadline, "taskDeadline");
        if (remainingNanos <= 0L) {
            throw deadlineExceeded(taskDeadline);
        }
        return Duration.ofNanos(remainingNanos);
    }

    /**
     * Creates the time-budget outcome shared by pre-evaluation expiry and evaluator deadline aborts.
     *
     * @param deadline original positive task deadline
     * @return stackless time-budget signal for the isolation protocol
     * @throws NullPointerException if {@code deadline} is {@code null}
     */
    @NotNull
    private static BudgetExceededException deadlineExceeded(@NotNull final Duration deadline) {
        Objects.requireNonNull(deadline, "deadline");
        return new BudgetExceededException(BudgetDimension.TIME, deadline.toMillis(), "isolated task");
    }
}
