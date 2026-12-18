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

package de.splatgames.aether.nodes.examples.snippets.runtime;

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.control.BudgetLimits;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.runtime.EvaluationAbort;
import de.splatgames.aether.nodes.runtime.EvaluationFailedException;
import de.splatgames.aether.nodes.runtime.EvaluationResult;
import de.splatgames.aether.nodes.runtime.Evaluations;
import de.splatgames.aether.nodes.runtime.Evaluator;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.GuestCallSite;
import de.splatgames.aether.nodes.runtime.StepLimitExceeded;
import de.splatgames.aether.nodes.runtime.capability.Capability;
import de.splatgames.aether.nodes.runtime.capability.CapabilityDeniedException;
import de.splatgames.aether.nodes.runtime.capability.CapabilitySet;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;
import java.util.Objects;

/**
 * Supplies complete runtime examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class RuntimeSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private RuntimeSnippets() {
    }

    // @formatter:off
    // @start region="greeterCapability"
    /**
     * Defines a host greeting authority for the capability examples.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    public interface Greeter extends Capability {

        /**
         * Creates a greeting for one guest name.
         *
         * @param name the non-null guest name
         * @return the non-null greeting
         * @throws NullPointerException if {@code name} is {@code null}
         */
        @NotNull
        String greet(@NotNull final String name);
    }
    // @end
    // @formatter:on

    /**
     * Charges steps until an exact finite limit aborts evaluation.
     *
     * @return the abort kind and accepted step count
     */
    @NotNull
    public static String stepLimit() {
        // @formatter:off
        // @start region="stepLimit"
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxSteps(1_000))
                .build();
        try {
            while (true) {
                context.step();
            }
        } catch (final StepLimitExceeded exceeded) {
            return exceeded.kind() + " after " + context.stepsUsed() + " steps";
        }
        // @end
        // @formatter:on
    }

    /**
     * Reports a call-depth abort through the diagnostic collector.
     *
     * @return the code and number of guest frames
     */
    @NotNull
    @SuppressWarnings("CheckReturnValue")
    public static String guestCalls() {
        // @formatter:off
        // @start region="guestCalls"
        final GuestCallSite call = new GuestCallSite("f", null);
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxCallDepth(3))
                .build();
        final Diagnostics diagnostics = Diagnostics.create();
        try {
            while (true) {
                context.enterCall(call);
                context.step();
            }
        } catch (final EvaluationAbort abort) {
            abort.report(diagnostics);
        }
        final Diagnostic reported = diagnostics.finish().get(0);
        return Objects.requireNonNull(reported.code()).id() + " with " + reported.trace().size() + " frames";
        // @end
        // @formatter:on
    }

    /**
     * Links an execution context to a shared core step pool.
     *
     * @return whether exhaustion came from the shared step dimension
     */
    @NotNull
    public static String sharedBudget() {
        // @formatter:off
        // @start region="sharedBudget"
        final Budget budget = Budget.create(BudgetLimits.defaults().withMaxSteps(1_000));
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withCheckWindow(100))
                .budget(budget)
                .build();
        try {
            while (true) {
                context.step();
            }
        } catch (final StepLimitExceeded exceeded) {
            return exceeded.sharedBudget() + " " + Objects.requireNonNull(budget.exhaustion()).dimension();
        }
        // @end
        // @formatter:on
    }

    /**
     * Grants and invokes one explicit host authority.
     *
     * @return the greeting and grant count
     */
    @NotNull
    public static String grantCapability() {
        // @formatter:off
        // @start region="grantCapability"
        final CapabilitySet capabilities = CapabilitySet.builder()
                .grant(Greeter.class, (@NotNull final String name) -> "hello " + name)
                .build();
        return capabilities.require(Greeter.class).greet("guest") + ", granted " + capabilities.types().size();
        // @end
        // @formatter:on
    }

    /**
     * Handles a denied host authority without poisoning evaluation.
     *
     * @return the missing capability's simple name
     */
    @NotNull
    public static String capabilityDenied() {
        // @formatter:off
        // @start region="capabilityDenied"
        try {
            return CapabilitySet.none().require(Greeter.class).greet("guest");
        } catch (final CapabilityDeniedException denied) {
            return denied.capability().getSimpleName() + " denied";
        }
        // @end
        // @formatter:on
    }

    /**
     * Runs the default evaluator and handles every frozen result variant.
     *
     * @param exhaust whether the evaluation should exceed its step limit
     * @return the completed or aborted branch text
     */
    @NotNull
    public static String evaluationsRun(final boolean exhaust) {
        // @formatter:off
        // @start region="evaluationsRun"
        final ExecutionLimits limits = ExecutionLimits.DEFAULTS.withMaxSteps(2);
        final EvaluationResult<Integer> result = Evaluations.run(limits, context -> {
            context.step();
            if (exhaust) {
                context.step(2);
            }
            return 42;
        });
        return switch (result) {
            case EvaluationResult.Completed<?> completed ->
                    "value " + completed.value() + " after " + completed.stats().steps() + " step";
            case EvaluationResult.Aborted<?> aborted ->
                    "aborted " + aborted.abort().kind() + " after " + aborted.stats().steps() + " step";
            case EvaluationResult.Failed<?> failed ->
                    "failed " + failed.failure().getClass().getSimpleName();
            case EvaluationResult.Unresponsive<?> unresponsive ->
                    "unresponsive " + unresponsive.reason();
        };
        // @end
        // @formatter:on
    }

    /**
     * Configures a bounded evaluator pool and converts failure diagnostics at the value boundary.
     *
     * @param exhaust whether the per-run limits should abort evaluation
     * @return the completed value or failure code list
     */
    @NotNull
    public static String evaluatorPool(final boolean exhaust) {
        // @formatter:off
        // @start region="evaluatorPool"
        final ExecutionLimits defaults = ExecutionLimits.DEFAULTS.withMaxSteps(100);
        final ExecutionLimits perRun = defaults.withMaxSteps(3);
        try (Evaluator evaluator = Evaluator.builder()
                .limits(defaults)
                .maxThreads(2)
                .unresponsiveGrace(Duration.ofMillis(200))
                .build()) {
            final EvaluationResult<Integer> result = evaluator.run(
                    context -> {
                        context.step(exhaust ? 4 : 2);
                        return 7;
                    },
                    Evaluator.Overrides.defaults().withLimits(perRun));
            try {
                return "value " + result.valueOrThrow();
            } catch (final EvaluationFailedException failed) {
                return failed.diagnostics().codeIds().toString();
            }
        }
        // @end
        // @formatter:on
    }
}
