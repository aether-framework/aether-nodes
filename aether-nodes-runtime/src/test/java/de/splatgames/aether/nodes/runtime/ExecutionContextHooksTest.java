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

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.control.BudgetDimension;
import de.splatgames.aether.nodes.control.BudgetLimits;
import de.splatgames.aether.nodes.runtime.debug.ExecutionHooks;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies statement, call, abort and re-entrancy semantics of execution-context hooks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExecutionContextHooksTest {

    @Test
    @DisplayName("null hooks remove a previously configured hook")
    void builderHooksNullRemovesHooks() {
        final RecordingHooks hooks = new RecordingHooks();
        hooks.statements = true;

        final ExecutionContext context = ExecutionContext.builder().hooks(hooks).hooks(null).build();
        context.statement(span(0));

        assertAll(
                () -> assertThat(hooks.wantsQueries).isZero(),
                () -> assertThat(hooks.events).isEmpty());
    }

    @Test
    @DisplayName("each build snapshots and queries the shared hook reference")
    void builderSnapshotsHooksPerBuild() {
        final RecordingHooks hooks = new RecordingHooks();
        hooks.statements = true;
        final ExecutionContext.Builder builder = ExecutionContext.builder().hooks(hooks);

        final ExecutionContext first = builder.build();
        final ExecutionContext second = builder.build();

        assertThat(hooks.wantsQueries).isEqualTo(2);
        first.statement(span(1));
        second.statement(span(2));
        assertThat(hooks.events).containsExactly("statement 1", "statement 2");
    }

    @Test
    @DisplayName("statement mode enabled at construction observes the first statement")
    void statementModeEnabledAtBuildObservesFirstStatement() {
        final RecordingHooks hooks = new RecordingHooks();
        hooks.statements = true;
        final ExecutionContext context = ExecutionContext.builder().hooks(hooks).build();

        context.statement(span(5));

        assertThat(hooks.events).containsExactly("statement 5");
    }

    @Test
    @DisplayName("only statement operations raise statement events")
    void plainStepsDoNotRaiseStatementEvents() {
        final RecordingHooks hooks = new RecordingHooks();
        hooks.statements = true;
        final ExecutionContext context = ExecutionContext.builder().hooks(hooks).build();

        context.statement(span(1));
        context.step();
        context.step(5L);
        context.checkpoint();
        context.statement(span(9));

        assertAll(
                () -> assertThat(hooks.events).containsExactly("statement 1", "statement 9"),
                () -> assertThat(context.stepsUsed()).isEqualTo(8L));
    }

    @Test
    @DisplayName("a zero-cost step remains a no-op in statement mode")
    void zeroCostStepDoesNotQueryStatementMode() {
        final RecordingHooks hooks = new RecordingHooks();
        hooks.statements = true;
        final ExecutionContext context = ExecutionContext.builder().hooks(hooks).build();

        context.step(0L);

        assertAll(
                () -> assertThat(hooks.wantsQueries).isEqualTo(1),
                () -> assertThat(hooks.events).isEmpty(),
                () -> assertThat(context.stepsUsed()).isZero());
    }

    @Test
    @DisplayName("a statement callback sees its already accepted charge")
    void statementSeesAcceptedCharge() {
        final RecordingHooks hooks = new RecordingHooks();
        hooks.statements = true;
        final ExecutionContext context = ExecutionContext.builder().hooks(hooks).build();

        context.statement(span(1));
        context.statement(span(2));
        context.statement(span(3));

        assertThat(hooks.statementSteps).isEqualTo(3L);
    }

    @Test
    @DisplayName("a failed statement hook leaves its accepted charge in the healthy context")
    void statementHookFailureKeepsAcceptedCharge() {
        final RecordingHooks hooks = new RecordingHooks();
        hooks.statements = true;
        final IllegalStateException failure = new IllegalStateException("statement failed");
        hooks.statementFailure = failure;
        final ExecutionContext context = ExecutionContext.builder().hooks(hooks).build();

        final IllegalStateException thrown = assertThrows(
                IllegalStateException.class, () -> context.statement(span(1)));

        assertAll(
                () -> assertSame(failure, thrown),
                () -> assertThat(context.stepsUsed()).isEqualTo(1L),
                () -> assertThat(context.abort()).isNull(),
                () -> assertThat(hooks.events).containsExactly("statement 1"));
    }

    @Test
    @DisplayName("a rejected statement raises one abort event but no statement event")
    void rejectedStatementRaisesOnlyAbort() {
        final RecordingHooks hooks = new RecordingHooks();
        hooks.statements = true;
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxSteps(2L))
                .hooks(hooks)
                .build();
        final Span rejected = span(3);

        context.statement(span(1));
        context.statement(span(2));
        final StepLimitExceeded abort = assertThrows(
                StepLimitExceeded.class, () -> context.statement(rejected));

        assertAll(
                () -> assertThat(hooks.events)
                        .containsExactly("statement 1", "statement 2", "abort STEPS"),
                () -> assertSame(abort, hooks.observedAbort),
                () -> assertThat(context.stepsUsed()).isEqualTo(2L),
                () -> assertThat(context.currentLocation()).isEqualTo(rejected));
    }

    @Test
    @DisplayName("enabling statement mode takes effect at the next fuel slow path")
    void enablingStatementModeWaitsForSlowPath() {
        final RecordingHooks hooks = new RecordingHooks();
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withCheckWindow(7))
                .hooks(hooks)
                .build();

        context.statement(span(0));
        context.statement(span(1));
        context.statement(span(2));
        hooks.statements = true;
        context.statement(span(3));
        context.statement(span(4));
        context.statement(span(5));
        context.statement(span(6));
        context.statement(span(7));

        assertThat(hooks.events).containsExactly("statement 7");
    }

    @Test
    @DisplayName("a checkpoint applies newly enabled statement mode immediately")
    void checkpointAppliesEnabledStatementMode() {
        final RecordingHooks hooks = new RecordingHooks();
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withCheckWindow(7))
                .hooks(hooks)
                .build();

        context.statement(span(0));
        context.statement(span(1));
        context.statement(span(2));
        hooks.statements = true;
        context.checkpoint();
        context.statement(span(3));

        assertThat(hooks.events).containsExactly("statement 3");
    }

    @Test
    @DisplayName("disabling statement mode suppresses the next statement event")
    void disablingStatementModeTakesEffectAtNextCharge() {
        final RecordingHooks hooks = new RecordingHooks();
        hooks.statements = true;
        final ExecutionContext context = ExecutionContext.builder().hooks(hooks).build();

        context.statement(span(1));
        hooks.statements = false;
        context.statement(span(2));

        assertThat(hooks.events).containsExactly("statement 1");
    }

    @Test
    @DisplayName("statement mode preserves finite step accounting and abort location")
    void statementModePreservesStepLimitOutcome() {
        final RecordingHooks hooks = new RecordingHooks();
        hooks.statements = true;
        final ExecutionLimits limits = ExecutionLimits.DEFAULTS.withMaxSteps(10L);
        final ExecutionContext ordinary = ExecutionContext.builder().limits(limits).build();
        final ExecutionContext observed = ExecutionContext.builder().limits(limits).hooks(hooks).build();
        final Span rejected = span(10);

        StepLimitExceeded ordinaryAbort = null;
        StepLimitExceeded observedAbort = null;
        for (int index = 0; index <= 10; index++) {
            final Span location = span(index);
            try {
                ordinary.statement(location);
            } catch (final StepLimitExceeded failure) {
                ordinaryAbort = failure;
            }
            try {
                observed.statement(location);
            } catch (final StepLimitExceeded failure) {
                observedAbort = failure;
            }
        }
        final StepLimitExceeded ordinaryFailure = ordinaryAbort;
        final StepLimitExceeded observedFailure = observedAbort;

        assertAll(
                () -> assertThat(ordinaryFailure).isNotNull(),
                () -> assertThat(observedFailure).isNotNull(),
                () -> assertThat(Objects.requireNonNull(observedFailure).kind())
                        .isEqualTo(Objects.requireNonNull(ordinaryFailure).kind()),
                () -> assertThat(ordinary.stepsUsed()).isEqualTo(10L),
                () -> assertThat(observed.stepsUsed()).isEqualTo(10L),
                () -> assertThat(ordinary.currentLocation()).isEqualTo(rejected),
                () -> assertThat(observed.currentLocation()).isEqualTo(rejected),
                () -> assertThat(hooks.events).hasSize(11).endsWith("abort STEPS"));
    }

    @Test
    @DisplayName("statement mode bills a linked step budget exactly")
    void statementModeMakesLinkedBudgetExact() {
        final Budget budget = Budget.create(BudgetLimits.defaults().withMaxSteps(5L));
        final RecordingHooks hooks = new RecordingHooks();
        hooks.statements = true;
        final ExecutionContext context = ExecutionContext.builder().budget(budget).hooks(hooks).build();

        for (int index = 0; index < 5; index++) {
            context.step();
        }
        final StepLimitExceeded abort = assertThrows(StepLimitExceeded.class, context::step);

        assertAll(
                () -> assertThat(abort.sharedBudget()).isTrue(),
                () -> assertThat(context.stepsUsed()).isEqualTo(5L),
                () -> assertThat(Objects.requireNonNull(budget.exhaustion()).dimension())
                        .isEqualTo(BudgetDimension.STEPS),
                () -> assertThat(hooks.events).containsExactly("abort STEPS"));
    }

    @Test
    @DisplayName("statement mode observes cancellation at the next charge")
    void statementModeObservesCancellationImmediately() {
        final RecordingHooks hooks = new RecordingHooks();
        hooks.statements = true;
        final ExecutionContext context = ExecutionContext.builder().hooks(hooks).build();

        context.cancel();
        final EvaluationCancelled abort = assertThrows(EvaluationCancelled.class, context::step);

        assertAll(
                () -> assertSame(abort, hooks.observedAbort),
                () -> assertThat(hooks.events).containsExactly("abort CANCELLED"));
    }

    @Test
    @DisplayName("a failed enter hook restores depth, location and high-water state")
    void enterHookFailureRollsBackCall() {
        final RecordingHooks hooks = new RecordingHooks();
        final IllegalStateException failure = new IllegalStateException("enter failed");
        hooks.enterFailure = failure;
        final ExecutionContext context = ExecutionContext.builder().hooks(hooks).build();
        final Span statement = span(1);
        context.statement(statement);

        final IllegalStateException thrown = assertThrows(
                IllegalStateException.class,
                () -> context.enterCall(new GuestCallSite("f", span(2))));

        assertAll(
                () -> assertSame(failure, thrown),
                () -> assertThat(context.depth()).isZero(),
                () -> assertThat(context.currentLocation()).isEqualTo(statement),
                () -> assertThat(context.stats().maxDepth()).isZero(),
                () -> assertThat(hooks.events).containsExactly("enter f"));
    }

    @Test
    @DisplayName("a failed enter hook restores state after reentrantly exiting its frame")
    void enterHookFailureAfterReentrantExitRestoresCallState() {
        final IllegalStateException failure = new IllegalStateException("enter failed");
        final ExecutionHooks hooks = new ExecutionHooks() {
            @Override
            public void onCallEnter(@NotNull final ExecutionContext context, @NotNull final GuestCallSite site) {
                context.exitCall();
                throw failure;
            }
        };
        final Span statement = span(1);
        final ExecutionContext context = ExecutionContext.builder().hooks(hooks).build();
        context.statement(statement);

        final IllegalStateException thrown = assertThrows(
                IllegalStateException.class,
                () -> context.enterCall(new GuestCallSite("f", span(2))));

        assertAll(
                () -> assertSame(failure, thrown),
                () -> assertThat(context.depth()).isZero(),
                () -> assertThat(context.currentLocation()).isEqualTo(statement),
                () -> assertThat(context.stats().maxDepth()).isZero());
    }

    @Test
    @DisplayName("a failed enter hook restores a retained high-water stack slot")
    void enterHookFailureRestoresRetainedSlot() {
        final RecordingHooks hooks = new RecordingHooks();
        final ExecutionContext context = ExecutionContext.builder().hooks(hooks).build();
        for (int index = 0; index < 5; index++) {
            context.enterCall(new GuestCallSite("f" + index, span(index)));
        }
        context.exitCall();
        context.exitCall();
        final IllegalStateException failure = new IllegalStateException("enter failed");
        hooks.enterFailure = failure;

        final IllegalStateException thrown = assertThrows(
                IllegalStateException.class,
                () -> context.enterCall(new GuestCallSite("replacement", span(9))));

        assertAll(
                () -> assertSame(failure, thrown),
                () -> assertThat(context.depth()).isEqualTo(3),
                () -> assertThat(context.stats().maxDepth()).isEqualTo(5));
    }

    @Test
    @DisplayName("a depth-rejected call raises abort without an enter event")
    void depthLimitSkipsEnterHook() {
        final RecordingHooks hooks = new RecordingHooks();
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxCallDepth(1))
                .hooks(hooks)
                .build();
        context.enterCall(new GuestCallSite("first", span(1)));

        final CallDepthExceeded abort = assertThrows(
                CallDepthExceeded.class,
                () -> context.enterCall(new GuestCallSite("second", span(2))));

        assertAll(
                () -> assertThat(context.depth()).isEqualTo(1),
                () -> assertSame(abort, hooks.observedAbort),
                () -> assertThat(hooks.events).containsExactly("enter first", "abort CALL_DEPTH"));
    }

    @Test
    @DisplayName("the enter hook sees the callee as the innermost frame")
    void callEnterSeesCalleeFrame() {
        final AtomicInteger depth = new AtomicInteger(-1);
        final AtomicReference<Span> location = new AtomicReference<>();
        final AtomicReference<GuestStackTrace> trace = new AtomicReference<>();
        final ExecutionHooks hooks = new ExecutionHooks() {
            @Override
            public void onCallEnter(@NotNull final ExecutionContext context, @NotNull final GuestCallSite site) {
                depth.set(context.depth());
                location.set(context.currentLocation());
                trace.set(context.captureStackTrace());
            }
        };
        final Span siteSpan = span(4);
        final ExecutionContext context = ExecutionContext.builder().hooks(hooks).build();

        context.enterCall(new GuestCallSite("f", siteSpan));

        assertAll(
                () -> assertThat(depth).hasValue(1),
                () -> assertThat(location.get()).isNull(),
                () -> assertThat(Objects.requireNonNull(trace.get()).frames()).containsExactly(
                        new GuestFrame("f", null),
                        new GuestFrame("<main>", siteSpan)));
    }

    @Test
    @DisplayName("an exit hook sees the frame before the pop")
    void exitHookRunsBeforePop() {
        final List<String> observations = new ArrayList<>();
        final ExecutionHooks hooks = new ExecutionHooks() {
            @Override
            public void onCallExit(@NotNull final ExecutionContext context, @NotNull final GuestCallSite site) {
                observations.add(site.calleeName() + " at " + context.depth());
            }
        };
        final Span siteSpan = span(4);
        final ExecutionContext context = ExecutionContext.builder().hooks(hooks).build();
        context.enterCall(new GuestCallSite("f", siteSpan));

        context.exitCall();

        assertAll(
                () -> assertThat(observations).containsExactly("f at 1"),
                () -> assertThat(context.depth()).isZero(),
                () -> assertThat(context.currentLocation()).isEqualTo(siteSpan));
    }

    @Test
    @DisplayName("a failed exit hook still pops the frame")
    void exitHookFailureStillPopsCall() {
        final RecordingHooks hooks = new RecordingHooks();
        final IllegalStateException failure = new IllegalStateException("exit failed");
        hooks.exitFailure = failure;
        final Span siteSpan = span(4);
        final ExecutionContext context = ExecutionContext.builder().hooks(hooks).build();
        context.enterCall(new GuestCallSite("f", siteSpan));

        final IllegalStateException thrown = assertThrows(IllegalStateException.class, context::exitCall);

        assertAll(
                () -> assertSame(failure, thrown),
                () -> assertThat(context.depth()).isZero(),
                () -> assertThat(context.currentLocation()).isEqualTo(siteSpan),
                () -> assertThat(hooks.events).containsExactly("enter f", "exit f"));
    }

    @Test
    @DisplayName("a failed exit hook does not double-pop after reentrantly exiting its frame")
    void exitHookFailureAfterReentrantExitPopsOnlyOriginalFrame() {
        final IllegalStateException failure = new IllegalStateException("exit failed");
        final ExecutionHooks hooks = new ExecutionHooks() {
            @Override
            public void onCallExit(@NotNull final ExecutionContext context, @NotNull final GuestCallSite site) {
                context.exitCall();
                throw failure;
            }
        };
        final Span siteSpan = span(4);
        final ExecutionContext context = ExecutionContext.builder().hooks(hooks).build();
        context.enterCall(new GuestCallSite("f", siteSpan));

        final IllegalStateException thrown = assertThrows(IllegalStateException.class, context::exitCall);

        assertAll(
                () -> assertSame(failure, thrown),
                () -> assertThat(context.depth()).isZero(),
                () -> assertThat(context.currentLocation()).isEqualTo(siteSpan));
    }

    @Test
    @DisplayName("exit at depth zero rejects before invoking a hook")
    void exitAtDepthZeroSkipsHook() {
        final RecordingHooks hooks = new RecordingHooks();
        final ExecutionContext context = ExecutionContext.builder().hooks(hooks).build();

        final IllegalStateException failure = assertThrows(IllegalStateException.class, context::exitCall);

        assertAll(
                () -> assertThat(failure).hasMessage("no guest call is active"),
                () -> assertThat(hooks.events).isEmpty());
    }

    @Test
    @DisplayName("unwind reports removed frames innermost first before each pop")
    void unwindReportsEveryRemovedFrame() {
        final List<String> observations = new ArrayList<>();
        final ExecutionHooks hooks = new ExecutionHooks() {
            @Override
            public void onCallExit(@NotNull final ExecutionContext context, @NotNull final GuestCallSite site) {
                observations.add(site.calleeName() + " at " + context.depth());
            }
        };
        final Span a = span(1);
        final Span b = span(2);
        final Span c = span(3);
        final ExecutionContext context = ExecutionContext.builder().hooks(hooks).build();
        context.enterCall(new GuestCallSite("a", a));
        context.enterCall(new GuestCallSite("b", b));
        context.enterCall(new GuestCallSite("c", c));

        context.unwindTo(1);
        context.unwindTo(context.depth());

        assertAll(
                () -> assertThat(observations).containsExactly("c at 3", "b at 2"),
                () -> assertThat(context.depth()).isEqualTo(1),
                () -> assertThat(context.currentLocation()).isEqualTo(b));
    }

    @Test
    @DisplayName("a failed unwind hook removes all frames down to the mark")
    void unwindHookFailureCompletesUnwindWithoutMoreHooks() {
        final RecordingHooks hooks = new RecordingHooks();
        final IllegalStateException failure = new IllegalStateException("exit failed");
        hooks.exitFailure = failure;
        final Span b = span(2);
        final ExecutionContext context = ExecutionContext.builder().hooks(hooks).build();
        context.enterCall(new GuestCallSite("a", span(1)));
        context.enterCall(new GuestCallSite("b", b));
        context.enterCall(new GuestCallSite("c", span(3)));
        hooks.events.clear();

        final IllegalStateException thrown = assertThrows(
                IllegalStateException.class, () -> context.unwindTo(1));

        assertAll(
                () -> assertSame(failure, thrown),
                () -> assertThat(hooks.events).containsExactly("exit c"),
                () -> assertThat(context.depth()).isEqualTo(1),
                () -> assertThat(context.currentLocation()).isEqualTo(b));
    }

    @Test
    @DisplayName("invalid unwind marks reject before invoking hooks")
    void invalidUnwindMarksSkipHooks() {
        final RecordingHooks hooks = new RecordingHooks();
        final ExecutionContext context = ExecutionContext.builder().hooks(hooks).build();
        context.enterCall(new GuestCallSite("a", span(1)));
        hooks.events.clear();

        assertAll(
                () -> assertThrows(IllegalArgumentException.class, () -> context.unwindTo(-1)),
                () -> assertThrows(IllegalArgumentException.class, () -> context.unwindTo(2)),
                () -> assertThat(hooks.events).isEmpty());
    }

    @Test
    @DisplayName("poisoned-context cleanup still raises exit events")
    void poisonedContextCleanupRaisesExitHooks() {
        final RecordingHooks hooks = new RecordingHooks();
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxSteps(0L))
                .hooks(hooks)
                .build();
        context.enterCall(new GuestCallSite("a", span(1)));
        context.enterCall(new GuestCallSite("b", span(2)));
        final StepLimitExceeded abort = assertThrows(StepLimitExceeded.class, context::step);

        context.exitCall();
        context.unwindTo(0);
        final StepLimitExceeded rethrown = assertThrows(
                StepLimitExceeded.class,
                () -> context.enterCall(new GuestCallSite("c", span(3))));

        assertAll(
                () -> assertSame(abort, rethrown),
                () -> assertThat(hooks.events).containsExactly(
                        "enter a", "enter b", "abort STEPS", "exit b", "exit a"));
    }

    @Test
    @DisplayName("the first sticky abort raises exactly one abort event")
    void abortHookFiresAtMostOnce() {
        final RecordingHooks hooks = new RecordingHooks();
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxSteps(0L))
                .hooks(hooks)
                .build();

        final StepLimitExceeded abort = assertThrows(StepLimitExceeded.class, context::step);
        final StepLimitExceeded fromStep = assertThrows(StepLimitExceeded.class, context::step);
        final StepLimitExceeded fromAllocation = assertThrows(
                StepLimitExceeded.class, () -> context.allocate(1L));
        final StepLimitExceeded fromCheckpoint = assertThrows(
                StepLimitExceeded.class, context::checkpoint);

        assertAll(
                () -> assertSame(abort, fromStep),
                () -> assertSame(abort, fromAllocation),
                () -> assertSame(abort, fromCheckpoint),
                () -> assertThat(hooks.events).containsExactly("abort STEPS"));
    }

    @Test
    @DisplayName("a failed abort hook leaves the original abort sticky")
    void abortHookFailureKeepsPoison() {
        final RecordingHooks hooks = new RecordingHooks();
        final IllegalStateException failure = new IllegalStateException("abort failed");
        hooks.abortFailure = failure;
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxAllocationUnits(0L))
                .hooks(hooks)
                .build();

        final IllegalStateException thrown = assertThrows(
                IllegalStateException.class, () -> context.allocate(1L));
        final EvaluationAbort abort = context.abort();
        final AllocationLimitExceeded rethrown = assertThrows(AllocationLimitExceeded.class, context::step);

        assertAll(
                () -> assertSame(failure, thrown),
                () -> assertThat(abort).isInstanceOf(AllocationLimitExceeded.class),
                () -> assertSame(abort, rethrown),
                () -> assertThat(hooks.events).containsExactly("abort ALLOCATION"));
    }

    @Test
    @DisplayName("work performed by a callback, including calls, raises no nested events")
    void callbacksSuppressReentrantEvents() {
        final List<String> events = new ArrayList<>();
        final AtomicInteger wantsQueries = new AtomicInteger();
        final ExecutionHooks hooks = new ExecutionHooks() {
            @Override
            public boolean wantsStatements() {
                wantsQueries.incrementAndGet();
                return true;
            }

            @Override
            public void onStatement(@NotNull final ExecutionContext context, @NotNull final Span location) {
                events.add("statement " + location.start());
                context.statement(span(20));
                context.step();
                context.enterCall(new GuestCallSite("nested", span(21)));
                context.exitCall();
            }

            @Override
            public void onCallEnter(@NotNull final ExecutionContext context, @NotNull final GuestCallSite site) {
                events.add("enter " + site.calleeName());
            }

            @Override
            public void onCallExit(@NotNull final ExecutionContext context, @NotNull final GuestCallSite site) {
                events.add("exit " + site.calleeName());
            }
        };
        final ExecutionContext context = ExecutionContext.builder().hooks(hooks).build();

        context.statement(span(1));

        assertAll(
                () -> assertThat(events).containsExactly("statement 1"),
                () -> assertThat(wantsQueries).hasValue(4),
                () -> assertThat(context.stepsUsed()).isEqualTo(3L),
                () -> assertThat(context.depth()).isZero());
    }

    @Test
    @DisplayName("an abort caused inside a callback raises no nested abort event")
    void reentrantAbortSuppressesAbortHook() {
        final List<String> events = new ArrayList<>();
        final ExecutionHooks hooks = new ExecutionHooks() {
            @Override
            public boolean wantsStatements() {
                return true;
            }

            @Override
            public void onStatement(@NotNull final ExecutionContext context, @NotNull final Span location) {
                events.add("statement");
                context.step(1_000L);
            }

            @Override
            public void onAbort(@NotNull final ExecutionContext context, @NotNull final EvaluationAbort abort) {
                events.add("abort");
            }
        };
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxSteps(1L))
                .hooks(hooks)
                .build();

        final StepLimitExceeded abort = assertThrows(
                StepLimitExceeded.class, () -> context.statement(span(1)));

        assertAll(
                () -> assertSame(abort, context.abort()),
                () -> assertThat(events).containsExactly("statement"));
    }

    @Test
    @DisplayName("a statement-mode failure during construction propagates unchanged")
    void wantsStatementsFailureAtBuildPropagates() {
        final IllegalStateException failure = new IllegalStateException("query failed");
        final ExecutionHooks hooks = new ExecutionHooks() {
            @Override
            public boolean wantsStatements() {
                throw failure;
            }
        };

        final IllegalStateException thrown = assertThrows(
                IllegalStateException.class,
                () -> ExecutionContext.builder().hooks(hooks).build());

        assertSame(failure, thrown);
    }

    @Test
    @DisplayName("a slow-path statement-mode failure leaves the accepted charge consistent")
    void wantsStatementsFailureAtSlowPathKeepsAcceptedCharge() {
        final RecordingHooks hooks = new RecordingHooks();
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withCheckWindow(1))
                .hooks(hooks)
                .build();
        context.step();
        final IllegalStateException failure = new IllegalStateException("query failed");
        hooks.wantsFailure = failure;

        final IllegalStateException thrown = assertThrows(IllegalStateException.class, context::step);
        final long afterFailure = context.stepsUsed();
        assertDoesNotThrow(() -> context.step());

        assertAll(
                () -> assertSame(failure, thrown),
                () -> assertThat(afterFailure).isEqualTo(2L),
                () -> assertThat(context.stepsUsed()).isEqualTo(3L),
                () -> assertThat(context.abort()).isNull());
    }

    /**
     * Creates a one-unit span with a stable synthetic unit id.
     *
     * @param start start offset
     * @return span {@code [start, start + 1)}
     */
    @NotNull
    private static Span span(final int start) {
        return Span.of(0, start, start + 1);
    }

    /**
     * Records hook events and optionally injects one failure per callback kind.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RecordingHooks implements ExecutionHooks {

        /**
         * Mutable statement-mode answer, safely publishable for toggle tests.
         */
        private volatile boolean statements;

        /**
         * Number of statement-mode queries.
         */
        private int wantsQueries;

        /**
         * Ordered event log.
         */
        @NotNull
        private final List<String> events = new ArrayList<>();

        /**
         * Most recently observed abort.
         */
        @Nullable
        private EvaluationAbort observedAbort;

        /**
         * Accepted-step count seen by the most recent statement event.
         */
        private long statementSteps = -1L;

        /**
         * One-shot failure for a statement-mode query.
         */
        @Nullable
        private RuntimeException wantsFailure;

        /**
         * Persistent failure for statement callbacks.
         */
        @Nullable
        private RuntimeException statementFailure;

        /**
         * Persistent failure for call-enter callbacks.
         */
        @Nullable
        private RuntimeException enterFailure;

        /**
         * Persistent failure for call-exit callbacks.
         */
        @Nullable
        private RuntimeException exitFailure;

        /**
         * Persistent failure for abort callbacks.
         */
        @Nullable
        private RuntimeException abortFailure;

        /**
         * Returns the current toggle and optionally fails one query.
         *
         * @return current statement-mode answer
         */
        @Override
        public boolean wantsStatements() {
            this.wantsQueries++;
            if (this.wantsFailure != null) {
                final RuntimeException failure = this.wantsFailure;
                this.wantsFailure = null;
                throw failure;
            }
            return this.statements;
        }

        /**
         * Records an accepted statement and its observed accounting.
         *
         * @param context context that accepted the statement
         * @param location statement location
         */
        @Override
        public void onStatement(@NotNull final ExecutionContext context, @NotNull final Span location) {
            this.events.add("statement " + location.start());
            this.statementSteps = context.stepsUsed();
            if (this.statementFailure != null) {
                throw this.statementFailure;
            }
        }

        /**
         * Records or rejects a newly entered call.
         *
         * @param context context containing the call
         * @param site entered site
         */
        @Override
        public void onCallEnter(@NotNull final ExecutionContext context, @NotNull final GuestCallSite site) {
            this.events.add("enter " + site.calleeName());
            if (this.enterFailure != null) {
                throw this.enterFailure;
            }
        }

        /**
         * Records or rejects an exiting call.
         *
         * @param context context containing the call
         * @param site exiting site
         */
        @Override
        public void onCallExit(@NotNull final ExecutionContext context, @NotNull final GuestCallSite site) {
            this.events.add("exit " + site.calleeName());
            if (this.exitFailure != null) {
                throw this.exitFailure;
            }
        }

        /**
         * Records or rejects a newly retained abort.
         *
         * @param context poisoned context
         * @param abort retained abort
         */
        @Override
        public void onAbort(@NotNull final ExecutionContext context, @NotNull final EvaluationAbort abort) {
            this.events.add("abort " + abort.kind());
            this.observedAbort = abort;
            if (this.abortFailure != null) {
                throw this.abortFailure;
            }
        }
    }
}
