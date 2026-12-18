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

package de.splatgames.aether.nodes.examples.snippets.core;

import de.splatgames.aether.nodes.control.AbortReason;
import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.control.BudgetDimension;
import de.splatgames.aether.nodes.control.BudgetExceededException;
import de.splatgames.aether.nodes.control.BudgetLimits;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.ControlException;
import de.splatgames.aether.nodes.control.Outcome;
import de.splatgames.aether.nodes.diagnostic.DiagnosticException;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;

/**
 * Supplies complete cooperative-control and boundary-outcome examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ControlSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private ControlSnippets() {
    }

    /**
     * Charges work until the configured step limit aborts the loop.
     *
     * @return {@code "1000: step limit of 1000 exceeded"}
     */
    @NotNull
    public static String budgetLoop() {
        // @formatter:off
        // @start region="budgetLoop"
        final Budget budget = Budget.create(BudgetLimits.defaults().withMaxSteps(1_000));
        int iterations = 0;
        try {
            while (true) {
                budget.step();
                iterations++;
            }
        } catch (final BudgetExceededException exceeded) {
            return iterations + ": " + exceeded.getMessage();
        }
        // @end
        // @formatter:on
    }

    /**
     * Leaves only nesting levels whose corresponding enter succeeded.
     *
     * @return {@code "nesting depth limit of 3 exceeded"}
     */
    @NotNull
    public static String nestingDepth() {
        // @formatter:off
        // @start region="depthScope"
        final Budget budget = Budget.create(BudgetLimits.defaults().withMaxDepth(3));
        int entered = 0;
        try {
            for (int level = 0; level < 5; level++) {
                budget.enter();
                entered++;
            }
            return "entered " + entered;
        } catch (final BudgetExceededException exceeded) {
            return exceeded.getMessage();
        } finally {
            for (int index = 0; index < entered; index++) {
                budget.exit();
            }
        }
        // @end
        // @formatter:on
    }

    /**
     * Reserves evaluator windows and establishes a shared sticky exhaustion.
     *
     * @return {@code {true, false, true}}
     * @throws AssertionError if an explicitly exhausted budget returns normally from {@link Budget#check()}
     */
    @NotNull
    // Sticky exhaustion is intentionally verified by identity.
    @SuppressWarnings("ReferenceEquality")
    public static boolean[] sharedSteps() {
        // @formatter:off
        // @start region="sharedSteps"
        final Budget pool = Budget.create(BudgetLimits.defaults().withMaxSteps(10_000));
        final boolean first = pool.tryChargeSteps(4_096);
        final boolean second = pool.tryChargeSteps(8_192);
        final BudgetExceededException exhausted = pool.exhaust(BudgetDimension.STEPS);
        final BudgetExceededException observed;
        try {
            pool.check();
            throw new AssertionError("exhausted budget returned normally");
        } catch (final BudgetExceededException thrown) {
            observed = thrown;
        }
        return new boolean[]{first, second, observed == exhausted};
        // @end
        // @formatter:on
    }

    /**
     * Links a request cancellation source to a server-wide source for one scope.
     *
     * @return {@code ["request cancelled", "true"]}
     */
    @NotNull
    public static @Unmodifiable List<String> linkedRequest() {
        // @formatter:off
        // @start region="linkedSource"
        final CancellationSource server = CancellationSource.create();
        final List<String> events = new ArrayList<>();
        final List<String> result;
        try (CancellationSource request = CancellationSource.linkedTo(server.token())) {
            request.onCancel(() -> events.add("request cancelled"));
            server.cancel();
            events.add(String.valueOf(request.isCancelled()));
            result = List.copyOf(events);
        }
        return result;
        // @end
        // @formatter:on
    }

    /**
     * Polls two cancellation reasons while processing a bounded item sequence.
     *
     * @return the four items completed before the next poll observes cancellation
     */
    public static int polling() {
        // @formatter:off
        // @start region="polling"
        final CancellationSource user = CancellationSource.create();
        final CancellationSource shutdown = CancellationSource.create();
        final Cancellation cancellation = Cancellation.anyOf(user.token(), shutdown.token());
        int processed = 0;
        try {
            for (int item = 0; item < 10; item++) {
                cancellation.checkCancelled();
                processed++;
                if (processed == 4) {
                    user.cancel();
                }
            }
        } catch (final CancelledException ignored) {
            // The API boundary represents cancellation in its result.
        }
        return processed;
        // @end
        // @formatter:on
    }

    /**
     * Captures successful budgeted work and switches over every outcome case.
     *
     * @return {@code "compiled"}
     */
    @NotNull
    public static String captureOutcome() {
        // @formatter:off
        // @start region="captureOutcome"
        final Diagnostics diagnostics = Diagnostics.create();
        final Budget budget = Budget.create(BudgetLimits.defaults());
        final Outcome<String> outcome = Outcome.capture(diagnostics, () -> {
            budget.step();
            return "compiled";
        });
        return switch (outcome) {
            case Outcome.Success<String> success -> success.value();
            case Outcome.Failure<String> failure -> "failed: " + failure.diagnostics().size();
            case Outcome.Aborted<String> aborted -> "aborted: " + aborted.reason();
        };
        // @end
        // @formatter:on
    }

    /**
     * Converts a reported failure to the fail-fast diagnostic exception.
     *
     * @return {@code "error: missing result"}
     */
    @NotNull
    public static String outcomeValueOrThrow() {
        // @formatter:off
        // @start region="outcomeValueOrThrow"
        final Diagnostics diagnostics = Diagnostics.create();
        try {
            return Outcome.<String>capture(diagnostics, () -> {
                diagnostics.error("missing result");
                return null;
            }).valueOrThrow();
        } catch (final DiagnosticException exception) {
            return exception.getMessage();
        }
        // @end
        // @formatter:on
    }

    /**
     * Converts one budget exception and handles the closed reason set exhaustively.
     *
     * @return {@code "steps: 1024"}
     */
    @NotNull
    public static String abortReason() {
        // @formatter:off
        // @start region="abortReason"
        final ControlException exception =
                new BudgetExceededException(BudgetDimension.STEPS, 1_024L, "expansion");
        final AbortReason reason = AbortReason.of(exception);
        return switch (reason) {
            case AbortReason.Cancelled ignored -> "cancelled";
            case AbortReason.LimitExceeded limit -> limit.limit() + ": " + limit.maximum();
        };
        // @end
        // @formatter:on
    }

}
