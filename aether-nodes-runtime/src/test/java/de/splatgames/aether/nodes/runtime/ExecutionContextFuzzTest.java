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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.runtime.debug.ExecutionHooks;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * Checks ordinary and statement-hooked execution contexts against an exact model across different fuel windows.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExecutionContextFuzzTest {

    /**
     * Fuel windows that must preserve all deterministic semantics.
     */
    private static final int[] WINDOWS = {1, 7, 4_096};

    @FuzzTest
    @DisplayName("operation sequences match the reference model for every fuel window")
    void executionMatchesReference(@NotNull final FuzzedDataProvider data) {
        final long maxSteps = data.consumeInt(0, 200);
        final int maxDepth = data.consumeInt(1, 20);
        final long maxAllocation = data.consumeInt(0, 200);
        final long maxOutput = data.consumeInt(0, 200);
        final byte[] operations = data.consumeBytes(Math.min(200, data.remainingBytes()));
        runOracle(maxSteps, maxDepth, maxAllocation, maxOutput, operations);
    }

    @Test
    @DisplayName("five hundred seeded operation sequences match the reference model")
    void seededSequencesMatchReference() {
        final SplittableRandom random = new SplittableRandom(42L);
        for (int sequence = 0; sequence < 500; sequence++) {
            final long maxSteps = random.nextInt(201);
            final int maxDepth = random.nextInt(1, 21);
            final long maxAllocation = random.nextInt(201);
            final long maxOutput = random.nextInt(201);
            final byte[] operations = new byte[random.nextInt(201)];
            random.nextBytes(operations);
            runOracle(maxSteps, maxDepth, maxAllocation, maxOutput, operations);
        }
    }

    /**
     * Runs one encoded operation sequence against the model and all configured fuel windows.
     *
     * @param maxSteps finite model and context step maximum
     * @param maxDepth finite model and context active-call maximum
     * @param maxAllocation finite model and context allocation maximum
     * @param maxOutput finite model and context output maximum
     * @param operations encoded operations and operands
     */
    private static void runOracle(final long maxSteps,
            final int maxDepth,
            final long maxAllocation,
            final long maxOutput,
            @NotNull final byte[] operations) {
        final ExecutionLimits base = ExecutionLimits.DEFAULTS
                .withMaxSteps(maxSteps)
                .withMaxCallDepth(maxDepth)
                .withMaxAllocationUnits(maxAllocation)
                .withMaxOutputChars(maxOutput);
        final ExecutionContext[] contexts = new ExecutionContext[WINDOWS.length * 2];
        final RecordingHooks[] hooks = new RecordingHooks[contexts.length];
        final EvaluationAbort[] sticky = new EvaluationAbort[contexts.length];
        for (int index = 0; index < WINDOWS.length; index++) {
            final ExecutionLimits limits = base.withCheckWindow(WINDOWS[index]);
            contexts[index] = ExecutionContext.builder().limits(limits).build();
            final RecordingHooks recording = new RecordingHooks();
            final int hookedIndex = index + WINDOWS.length;
            contexts[hookedIndex] = ExecutionContext.builder().limits(limits).hooks(recording).build();
            hooks[hookedIndex] = recording;
        }
        final SourceMap sources = SourceMap.create();
        final Span span = sources.addRoot(SourceText.of("fuzz", "x")).span(0, 1);
        final GuestCallSite site = new GuestCallSite("f", span);
        final Model model = new Model(maxSteps, maxDepth, maxAllocation, maxOutput);
        int acceptedStatements = 0;

        for (int index = 0; index < operations.length; index++) {
            final int encoded = Byte.toUnsignedInt(operations[index]);
            final int operation = encoded % 10;
            final long amount = (encoded * 31L) % 51L;
            final Expected expected = model.apply(operation, amount);
            if (operation == 2 && expected.abort() == null) {
                acceptedStatements++;
            }
            for (int contextIndex = 0; contextIndex < contexts.length; contextIndex++) {
                final ExecutionContext context = contexts[contextIndex];
                EvaluationAbort actualAbort = null;
                boolean illegalState = false;
                try {
                    apply(context, site, span, operation, amount);
                } catch (final EvaluationAbort abort) {
                    actualAbort = abort;
                } catch (final IllegalStateException ignored) {
                    illegalState = true;
                }
                assertEquals(expected.illegalState(), illegalState, "illegal-state outcome at operation " + index);
                if (expected.abort() == null) {
                    assertNull(actualAbort, "unexpected abort at operation " + index);
                } else {
                    assertNotNull(actualAbort, "missing abort at operation " + index);
                    assertEquals(expected.abort(), actualAbort.kind(), "abort kind at operation " + index);
                    if (sticky[contextIndex] == null) {
                        sticky[contextIndex] = actualAbort;
                    } else {
                        assertSame(sticky[contextIndex], actualAbort, "sticky abort at operation " + index);
                    }
                }
                assertEquals(model.steps, context.stepsUsed(), "steps after operation " + index);
                assertEquals(model.depth, context.depth(), "depth after operation " + index);
                assertEquals(model.allocation, context.allocationUnitsUsed(), "allocation after operation " + index);
                assertEquals(model.output, context.outputCharsUsed(), "output after operation " + index);
                final RecordingHooks recording = hooks[contextIndex];
                if (recording != null) {
                    assertEquals(
                            context.depth(),
                            recording.enterEvents - recording.exitEvents,
                            "hook depth balance after operation " + index);
                    assertEquals(
                            context.abort() == null ? 0 : 1,
                            recording.abortEvents,
                            "hook abort count after operation " + index);
                    assertEquals(
                            acceptedStatements,
                            recording.statementEvents,
                            "hook statement count after operation " + index);
                }
            }
        }
    }

    /**
     * Applies one decoded operation to a real execution context.
     *
     * @param context target context
     * @param site reusable call site
     * @param span reusable statement span
     * @param operation operation id in {@code [0, 9]}
     * @param amount non-negative decoded operand
     */
    private static void apply(@NotNull final ExecutionContext context,
            @NotNull final GuestCallSite site,
            @NotNull final Span span,
            final int operation,
            final long amount) {
        switch (operation) {
            case 0 -> context.step();
            case 1 -> context.step(amount);
            case 2 -> context.statement(span);
            case 3 -> context.enterCall(site);
            case 4 -> context.allocate(amount);
            case 5 -> context.exitCall();
            case 6 -> context.output(amount);
            case 7 -> context.settle();
            case 8 -> context.checkpoint();
            case 9 -> context.unwindTo((int) (amount % (context.depth() + 1L)));
            default -> throw new AssertionError("unreachable operation: " + operation);
        }
    }

    /**
     * Counts events for one context that keeps statement mode enabled.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RecordingHooks implements ExecutionHooks {

        /**
         * Number of accepted statement events.
         */
        private int statementEvents;

        /**
         * Number of accepted call-enter events.
         */
        private int enterEvents;

        /**
         * Number of call-exit events.
         */
        private int exitEvents;

        /**
         * Number of first-abort events.
         */
        private int abortEvents;

        /**
         * Keeps every charge on the slow path.
         *
         * @return always {@code true}
         */
        @Override
        public boolean wantsStatements() {
            return true;
        }

        /**
         * Counts one accepted statement.
         *
         * @param context context that accepted the statement
         * @param location statement location
         */
        @Override
        public void onStatement(@NotNull final ExecutionContext context, @NotNull final Span location) {
            this.statementEvents++;
        }

        /**
         * Counts one successfully pushed call.
         *
         * @param context context containing the call
         * @param site entered call site
         */
        @Override
        public void onCallEnter(@NotNull final ExecutionContext context, @NotNull final GuestCallSite site) {
            this.enterEvents++;
        }

        /**
         * Counts one removed call.
         *
         * @param context context containing the call
         * @param site exiting call site
         */
        @Override
        public void onCallExit(@NotNull final ExecutionContext context, @NotNull final GuestCallSite site) {
            this.exitEvents++;
        }

        /**
         * Counts the first poison of the context.
         *
         * @param context poisoned context
         * @param abort retained abort
         */
        @Override
        public void onAbort(@NotNull final ExecutionContext context, @NotNull final EvaluationAbort abort) {
            this.abortEvents++;
        }
    }

    /**
     * Describes one operation's expected exceptional outcome.
     *
     * @param abort the expected sticky abort kind, or {@code null} for normal completion
     * @param illegalState whether an unmatched exit is expected
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Expected(@Nullable AbortKind abort, boolean illegalState) {
    }

    /**
     * Implements exact finite accounting without fuel windows.
     *
     * <p>The model is mutable and confined to one oracle invocation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Model {

        /**
         * Finite inclusive step maximum.
         */
        private final long maxSteps;

        /**
         * Finite active-call maximum.
         */
        private final int maxDepth;

        /**
         * Finite inclusive allocation maximum.
         */
        private final long maxAllocation;

        /**
         * Finite inclusive output maximum.
         */
        private final long maxOutput;

        /**
         * Accepted steps.
         */
        private long steps;

        /**
         * Active calls.
         */
        private int depth;

        /**
         * Accepted allocation units.
         */
        private long allocation;

        /**
         * Accepted output characters.
         */
        private long output;

        /**
         * Sticky first abort kind.
         */
        @Nullable
        private AbortKind abort;

        /**
         * Creates a healthy finite model.
         *
         * @param maxSteps inclusive step maximum
         * @param maxDepth active-call maximum
         * @param maxAllocation inclusive allocation maximum
         * @param maxOutput inclusive output maximum
         */
        private Model(final long maxSteps,
                final int maxDepth,
                final long maxAllocation,
                final long maxOutput) {
            this.maxSteps = maxSteps;
            this.maxDepth = maxDepth;
            this.maxAllocation = maxAllocation;
            this.maxOutput = maxOutput;
        }

        /**
         * Applies one operation and returns the exceptional outcome expected from a real context.
         *
         * @param operation operation id in {@code [0, 9]}
         * @param amount non-negative operand
         * @return the expected abort, illegal state or normal outcome
         */
        @NotNull
        private Expected apply(final int operation, final long amount) {
            if (this.abort != null && isWorkOperation(operation)) {
                return new Expected(this.abort, false);
            }
            return switch (operation) {
                case 0, 2 -> this.chargeSteps(1L);
                case 1 -> this.chargeSteps(amount);
                case 3 -> this.enter();
                case 4 -> this.allocate(amount);
                case 5 -> this.exit();
                case 6 -> this.output(amount);
                case 7, 8 -> new Expected(null, false);
                case 9 -> this.unwind(amount);
                default -> throw new AssertionError("unreachable operation: " + operation);
            };
        }

        /**
         * Charges finite steps or records a sticky step abort.
         *
         * @param amount accepted-or-rejected charge
         * @return the operation outcome
         */
        @NotNull
        private Expected chargeSteps(final long amount) {
            if (amount > this.maxSteps - this.steps) {
                this.abort = AbortKind.STEPS;
                return new Expected(this.abort, false);
            }
            this.steps += amount;
            return new Expected(null, false);
        }

        /**
         * Enters one call or records a sticky depth abort.
         *
         * @return the operation outcome
         */
        @NotNull
        private Expected enter() {
            if (this.depth >= this.maxDepth) {
                this.abort = AbortKind.CALL_DEPTH;
                return new Expected(this.abort, false);
            }
            this.depth++;
            return new Expected(null, false);
        }

        /**
         * Leaves one call or reports unmatched cleanup.
         *
         * @return the operation outcome
         */
        @NotNull
        private Expected exit() {
            if (this.depth == 0) {
                return new Expected(null, true);
            }
            this.depth--;
            return new Expected(null, false);
        }

        /**
         * Charges finite allocation units or records a sticky allocation abort.
         *
         * @param amount accepted-or-rejected charge
         * @return the operation outcome
         */
        @NotNull
        private Expected allocate(final long amount) {
            if (amount > this.maxAllocation - this.allocation) {
                this.abort = AbortKind.ALLOCATION;
                return new Expected(this.abort, false);
            }
            this.allocation += amount;
            return new Expected(null, false);
        }

        /**
         * Charges finite output characters or records a sticky output abort.
         *
         * @param amount accepted-or-rejected charge
         * @return the operation outcome
         */
        @NotNull
        private Expected output(final long amount) {
            if (amount > this.maxOutput - this.output) {
                this.abort = AbortKind.OUTPUT;
                return new Expected(this.abort, false);
            }
            this.output += amount;
            return new Expected(null, false);
        }

        /**
         * Unwinds to a valid depth derived from the operand.
         *
         * @param amount decoded operand
         * @return the normal operation outcome
         */
        @NotNull
        private Expected unwind(final long amount) {
            this.depth = (int) (amount % (this.depth + 1L));
            return new Expected(null, false);
        }

        /**
         * Reports whether an operation must rethrow a sticky abort.
         *
         * @param operation operation id
         * @return {@code true} for operations that can perform guest work
         */
        private static boolean isWorkOperation(final int operation) {
            return operation == 0 || operation == 1 || operation == 2 || operation == 3
                    || operation == 4 || operation == 6 || operation == 8;
        }
    }
}
