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

package de.splatgames.aether.nodes.runtime.lazy;

import de.splatgames.aether.nodes.runtime.CallDepthExceeded;
import de.splatgames.aether.nodes.runtime.EvaluationAbort;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.GuestFrame;
import de.splatgames.aether.nodes.runtime.OutputLimitExceeded;
import de.splatgames.aether.nodes.runtime.StepLimitExceeded;
import de.splatgames.aether.nodes.runtime.ThunkCycleDetected;
import de.splatgames.aether.nodes.runtime.internal.ContextAccess;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies thunk states, accounting, cycle chains, retries and persistent failure identity.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ThunkTest {

    @Test
    @DisplayName("a computation runs once and later forces return its memoized value")
    void computesOnce() {
        final int[] calls = new int[1];
        final Thunk<String> thunk = Thunk.of("value", null, context -> {
            calls[0]++;
            context.step();
            return "done";
        });
        final ExecutionContext context = ExecutionContext.builder().build();

        final String first = thunk.force(context);
        final String second = thunk.force(context);

        assertAll(
                () -> assertThat(first).isEqualTo("done"),
                () -> assertThat(second).isEqualTo("done"),
                () -> assertThat(calls[0]).isEqualTo(1),
                () -> assertThat(thunk.isDone()).isTrue(),
                () -> assertThat(thunk.isForcing()).isFalse(),
                () -> assertThat(thunk.hasFailed()).isFalse(),
                () -> assertThat(thunk.value()).isEqualTo("done"),
                () -> assertThat(context.depth()).isZero(),
                () -> assertThat(ContextAccess.forcing(context)).isNull());
    }

    @Test
    @DisplayName("the active computation observes forcing state and cannot read a value early")
    void computationObservesForcingState() {
        final AtomicReference<Thunk<String>> self = new AtomicReference<>();
        final boolean[] forcing = new boolean[1];
        final String[] message = new String[1];
        final Thunk<String> thunk = Thunk.of("active", null, context -> {
            forcing[0] = self.get().isForcing();
            final Throwable earlyRead = catchThrowable(self.get()::value);
            message[0] = earlyRead.getMessage();
            return "done";
        });
        self.set(thunk);

        final String result = thunk.force(ExecutionContext.builder().build());

        assertAll(
                () -> assertThat(result).isEqualTo("done"),
                () -> assertThat(forcing[0]).isTrue(),
                () -> assertThat(message[0]).isEqualTo("thunk active is not evaluated (forcing)"));
    }

    @Test
    @DisplayName("a ready null value remains a valid done result")
    void readyNullIsDone() {
        final Thunk<String> thunk = Thunk.ready(null);
        final ExecutionContext context = ExecutionContext.builder().build();

        assertAll(
                () -> assertThat(thunk.force(context)).isNull(),
                () -> assertThat(thunk.value()).isNull(),
                () -> assertThat(thunk.isDone()).isTrue(),
                () -> assertThat(thunk.description()).isEqualTo("<ready>"),
                () -> assertThat(thunk.definition()).isNull(),
                () -> assertThat(thunk.toString()).isEqualTo("Thunk[<ready>, DONE]"));
    }

    @Test
    @DisplayName("factories reject null required arguments and permit an empty description")
    void factoryContracts() {
        final Thunk<String> empty = Thunk.of("", null, context -> "ok");

        assertAll(
                () -> assertThat(empty.description()).isEmpty(),
                () -> assertThatNullPointerException().isThrownBy(() -> Thunk.of(null, null, context -> "x"))
                        .withMessage("description"),
                () -> assertThatNullPointerException().isThrownBy(() -> Thunk.of("x", null, null))
                        .withMessage("computation"),
                () -> assertThatNullPointerException().isThrownBy(() -> empty.force(null))
                        .withMessage("context"));
    }

    @Test
    @DisplayName("value reports each non-done state with the bounded description")
    void valueRejectsNonDoneStates() {
        final Thunk<String> pending = Thunk.of("pending", null, context -> "x");
        final IllegalStateException failure = new IllegalStateException("boom");
        final Thunk<String> failed = Thunk.of("failed", null, context -> {
            throw failure;
        });
        final Throwable thrown = catchThrowable(() -> failed.force(ExecutionContext.builder().build()));

        assertAll(
                () -> assertThat(thrown).isSameAs(failure),
                () -> assertThatIllegalStateException().isThrownBy(pending::value)
                        .withMessage("thunk pending is not evaluated (pending)"),
                () -> assertThatIllegalStateException().isThrownBy(failed::value)
                        .withMessage("thunk failed is not evaluated (failed)"),
                () -> assertThat(failed.toString()).isEqualTo("Thunk[failed, FAILED]"));
    }

    @Test
    @DisplayName("a self-cycle reports the repeated frame and restores forcing state")
    void selfCycleReportsChain() {
        final Span definition = span("self");
        final AtomicReference<Thunk<String>> self = new AtomicReference<>();
        final Thunk<String> thunk = Thunk.of("a", definition, context -> self.get().force(context));
        self.set(thunk);
        final ExecutionContext context = ExecutionContext.builder().build();

        final ThunkCycleDetected cycle = catchThrowableOfType(
                ThunkCycleDetected.class, () -> thunk.force(context));

        assertAll(
                () -> assertThat(cycle.chain()).containsExactly(
                        new GuestFrame("a", definition), new GuestFrame("a", definition)),
                () -> assertThat(cycle.getMessage()).isEqualTo("cyclic evaluation of a"),
                () -> assertThat(context.abort()).isSameAs(cycle),
                () -> assertThat(thunk.isDone()).isFalse(),
                () -> assertThat(thunk.isForcing()).isFalse(),
                () -> assertThat(thunk.hasFailed()).isFalse(),
                () -> assertThat(context.depth()).isZero(),
                () -> assertThat(ContextAccess.forcing(context)).isNull());
    }

    @Test
    @DisplayName("a mutual cycle excludes an outer non-cycle thunk from the dependency chain")
    void mutualCycleReportsOnlyCycle() {
        final Span spanA = span("a");
        final Span spanB = span("b");
        final AtomicReference<Thunk<String>> aRef = new AtomicReference<>();
        final AtomicReference<Thunk<String>> bRef = new AtomicReference<>();
        final Thunk<String> a = Thunk.of("a", spanA, context -> bRef.get().force(context));
        final Thunk<String> b = Thunk.of("b", spanB, context -> aRef.get().force(context));
        aRef.set(a);
        bRef.set(b);
        final Thunk<String> outer = Thunk.of("x", null, context -> a.force(context));
        final ExecutionContext context = ExecutionContext.builder().build();

        final ThunkCycleDetected cycle = catchThrowableOfType(
                ThunkCycleDetected.class, () -> outer.force(context));

        assertAll(
                () -> assertThat(cycle.chain()).containsExactly(
                        new GuestFrame("a", spanA), new GuestFrame("b", spanB), new GuestFrame("a", spanA)),
                () -> assertThat(cycle.guestStackTrace().frames()).extracting(GuestFrame::functionName)
                        .containsExactly("force b", "force a", "force x", "<main>"),
                () -> assertThat(a.isForcing()).isFalse(),
                () -> assertThat(b.isForcing()).isFalse(),
                () -> assertThat(outer.isForcing()).isFalse(),
                () -> assertThat(context.depth()).isZero(),
                () -> assertThat(ContextAccess.forcing(context)).isNull());
    }

    @Test
    @DisplayName("a completed nested force restores its enclosing forcing link")
    void completedNestedForceRestoresEnclosingForcingLink() {
        final Span spanA = span("a");
        final Span spanB = span("b");
        final AtomicReference<Thunk<String>> aRef = new AtomicReference<>();
        final Object[] forcingAfterCompleted = new Object[1];
        final Thunk<String> completed = Thunk.of("completed", null, context -> "done");
        final Thunk<String> b = Thunk.of("b", spanB, context -> aRef.get().force(context));
        final Thunk<String> a = Thunk.of("a", spanA, context -> {
            completed.force(context);
            forcingAfterCompleted[0] = ContextAccess.forcing(context);
            return b.force(context);
        });
        aRef.set(a);
        final ExecutionContext context = ExecutionContext.builder().build();

        final ThunkCycleDetected cycle = catchThrowableOfType(ThunkCycleDetected.class, () -> a.force(context));

        assertAll(
                () -> assertThat(forcingAfterCompleted[0]).isSameAs(a),
                () -> assertThat(cycle.chain()).containsExactly(
                        new GuestFrame("a", spanA), new GuestFrame("b", spanB), new GuestFrame("a", spanA)),
                () -> assertThat(ContextAccess.forcing(context)).isNull(),
                () -> assertThat(context.depth()).isZero());
    }

    @Test
    @DisplayName("a cycle with null definitions retains location-less chain frames")
    void cyclePermitsUnknownDefinitions() {
        final AtomicReference<Thunk<String>> self = new AtomicReference<>();
        final Thunk<String> thunk = Thunk.of("unknown", null, context -> self.get().force(context));
        self.set(thunk);

        final ThunkCycleDetected cycle = catchThrowableOfType(
                ThunkCycleDetected.class, () -> thunk.force(ExecutionContext.builder().build()));

        assertThat(cycle.chain()).containsExactly(
                new GuestFrame("unknown", null), new GuestFrame("unknown", null));
    }

    @Test
    @DisplayName("an evaluation abort returns the thunk to pending for a fresh context")
    void abortCanBeRetried() {
        final int[] calls = new int[1];
        final Thunk<String> thunk = Thunk.of("retry", null, context -> {
            calls[0]++;
            for (int index = 0; index < 10; index++) {
                context.step();
            }
            return "done";
        });
        final ExecutionLimits firstLimits = ExecutionLimits.DEFAULTS.withMaxSteps(5L).withCheckWindow(1);
        final ExecutionContext first = ExecutionContext.builder().limits(firstLimits).build();

        final StepLimitExceeded abort = catchThrowableOfType(StepLimitExceeded.class, () -> thunk.force(first));
        final ExecutionLimits secondLimits = ExecutionLimits.DEFAULTS.withMaxSteps(100L).withCheckWindow(1);
        final ExecutionContext second = ExecutionContext.builder().limits(secondLimits).build();
        final String result = thunk.force(second);

        assertAll(
                () -> assertThat(first.abort()).isSameAs(abort),
                () -> assertThat(result).isEqualTo("done"),
                () -> assertThat(calls[0]).isEqualTo(2),
                () -> assertThat(thunk.isDone()).isTrue(),
                () -> assertThat(first.depth()).isZero(),
                () -> assertThat(second.depth()).isZero(),
                () -> assertThat(ContextAccess.forcing(first)).isNull(),
                () -> assertThat(ContextAccess.forcing(second)).isNull());
    }

    @Test
    @DisplayName("a host failure after pending cancellation leaves the thunk retryable")
    void failureAfterPendingCancellationCanBeRetried() {
        final int[] calls = new int[1];
        final Thunk<String> thunk = Thunk.of("retry after cancellation", null, context -> {
            calls[0]++;
            if (calls[0] == 1) {
                context.cancel();
                throw new RuntimeException("interrupted", new InterruptedException());
            }
            return "done";
        });
        final ExecutionContext cancelled = ExecutionContext.builder().build();

        final EvaluationAbort abort = catchThrowableOfType(EvaluationAbort.class, () -> thunk.force(cancelled));
        final String result = thunk.force(ExecutionContext.builder().build());

        assertAll(
                () -> assertThat(abort).isSameAs(cancelled.abort()),
                () -> assertThat(result).isEqualTo("done"),
                () -> assertThat(calls[0]).isEqualTo(2),
                () -> assertThat(thunk.isDone()).isTrue(),
                () -> assertThat(thunk.hasFailed()).isFalse());
    }

    @Test
    @DisplayName("a swallowed abort is rethrown by identity and leaves the thunk pending")
    void swallowedAbortCannotCompleteThunk() {
        final Thunk<String> thunk = Thunk.of("swallow", null, context -> {
            try {
                context.step();
            } catch (final StepLimitExceeded ignored) {
                return "swallowed";
            }
            return "unreachable";
        });
        final ExecutionLimits limits = ExecutionLimits.DEFAULTS.withMaxSteps(0L).withCheckWindow(1);
        final ExecutionContext context = ExecutionContext.builder().limits(limits).build();

        final EvaluationAbort thrown = catchThrowableOfType(EvaluationAbort.class, () -> thunk.force(context));

        assertAll(
                () -> assertThat(thrown).isSameAs(context.abort()),
                () -> assertThat(thunk.isDone()).isFalse(),
                () -> assertThat(thunk.hasFailed()).isFalse(),
                () -> assertThatIllegalStateException().isThrownBy(thunk::value)
                        .withMessage("thunk swallow is not evaluated (pending)"),
                () -> assertThat(context.depth()).isZero(),
                () -> assertThat(ContextAccess.forcing(context)).isNull());
    }

    @Test
    @DisplayName("a guest wrapper around an abort propagates unchanged and leaves the thunk pending")
    void wrappedAbortDoesNotBecomePersistentFailure() {
        final RuntimeException wrapper = new IllegalStateException("wrapped");
        final Thunk<String> thunk = Thunk.of("wrap", null, context -> {
            try {
                context.step();
            } catch (final StepLimitExceeded ignored) {
                throw wrapper;
            }
            return "unreachable";
        });
        final ExecutionLimits limits = ExecutionLimits.DEFAULTS.withMaxSteps(0L).withCheckWindow(1);
        final ExecutionContext context = ExecutionContext.builder().limits(limits).build();

        final Throwable thrown = catchThrowable(() -> thunk.force(context));

        assertAll(
                () -> assertThat(thrown).isSameAs(wrapper),
                () -> assertThat(context.abort()).isInstanceOf(StepLimitExceeded.class),
                () -> assertThat(thunk.hasFailed()).isFalse(),
                () -> assertThat(thunk.isForcing()).isFalse(),
                () -> assertThat(context.depth()).isZero());
    }

    @Test
    @DisplayName("a non-abort runtime failure is memoized and each later force charges one step")
    void runtimeFailureIsMemoizedByIdentity() {
        final int[] calls = new int[1];
        final IllegalStateException failure = new IllegalStateException("boom");
        final Thunk<String> thunk = Thunk.of("failure", null, context -> {
            calls[0]++;
            throw failure;
        });
        final Throwable first = catchThrowable(() -> thunk.force(ExecutionContext.builder().build()));
        final ExecutionLimits limits = ExecutionLimits.DEFAULTS.withMaxSteps(2L).withCheckWindow(1);
        final ExecutionContext context = ExecutionContext.builder().limits(limits).build();

        final Throwable second = catchThrowable(() -> thunk.force(context));
        final Throwable third = catchThrowable(() -> thunk.force(context));
        final Throwable fourth = catchThrowable(() -> thunk.force(context));

        assertAll(
                () -> assertThat(first).isSameAs(failure),
                () -> assertThat(second).isSameAs(failure),
                () -> assertThat(third).isSameAs(failure),
                () -> assertThat(fourth).isInstanceOf(StepLimitExceeded.class).isSameAs(context.abort()),
                () -> assertThat(calls[0]).isEqualTo(1),
                () -> assertThat(thunk.hasFailed()).isTrue(),
                () -> assertThat(context.stepsUsed()).isEqualTo(2L),
                () -> assertThat(context.depth()).isZero(),
                () -> assertThat(ContextAccess.forcing(context)).isNull());
    }

    @Test
    @DisplayName("a sneaky checked failure is wrapped once and the wrapper is memoized")
    void checkedFailureIsWrappedOnce() {
        final IOException checked = new IOException("disk");
        final Thunk<String> thunk = Thunk.of("checked", null, context -> sneakyThrow(checked));

        final IllegalStateException first = catchThrowableOfType(
                IllegalStateException.class, () -> thunk.force(ExecutionContext.builder().build()));
        final IllegalStateException second = catchThrowableOfType(
                IllegalStateException.class, () -> thunk.force(ExecutionContext.builder().build()));

        assertAll(
                () -> assertThat(first).hasMessage(
                        "thunk checked threw checked java.io.IOException").hasCause(checked),
                () -> assertThat(second).isSameAs(first),
                () -> assertThat(thunk.hasFailed()).isTrue());
    }

    @Test
    @DisplayName("virtual-machine errors are rethrown without becoming persistent thunk failures")
    void virtualMachineErrorsLeaveThunkPending() {
        final StackOverflowError stack = new StackOverflowError("explicit");
        final OutOfMemoryError memory = new OutOfMemoryError("explicit");
        final Thunk<String> stackThunk = Thunk.of("stack", null, context -> {
            throw stack;
        });
        final Thunk<String> memoryThunk = Thunk.of("memory", null, context -> {
            throw memory;
        });

        final Throwable stackThrown = catchThrowable(
                () -> stackThunk.force(ExecutionContext.builder().build()));
        final Throwable memoryThrown = catchThrowable(
                () -> memoryThunk.force(ExecutionContext.builder().build()));

        assertAll(
                () -> assertThat(stackThrown).isSameAs(stack),
                () -> assertThat(memoryThrown).isSameAs(memory),
                () -> assertThat(stackThunk.hasFailed()).isFalse(),
                () -> assertThat(stackThunk.isForcing()).isFalse(),
                () -> assertThat(memoryThunk.hasFailed()).isFalse(),
                () -> assertThat(memoryThunk.isForcing()).isFalse());
    }

    @Test
    @DisplayName("the call-depth limit rejects the fourth nested thunk before marking it forcing")
    void depthLimitLeavesEveryThunkPending() {
        final Thunk<Integer> fourth = Thunk.of("fourth", null, context -> 4);
        final Thunk<Integer> third = Thunk.of("third", null, context -> fourth.force(context));
        final Thunk<Integer> second = Thunk.of("second", null, context -> third.force(context));
        final Thunk<Integer> first = Thunk.of("first", null, context -> second.force(context));
        final ExecutionLimits limits = ExecutionLimits.DEFAULTS.withMaxCallDepth(3);
        final ExecutionContext context = ExecutionContext.builder().limits(limits).build();

        final CallDepthExceeded abort = catchThrowableOfType(CallDepthExceeded.class, () -> first.force(context));

        assertAll(
                () -> assertThat(context.abort()).isSameAs(abort),
                () -> assertThat(first.isForcing()).isFalse(),
                () -> assertThat(second.isForcing()).isFalse(),
                () -> assertThat(third.isForcing()).isFalse(),
                () -> assertThat(fourth.isForcing()).isFalse(),
                () -> assertThat(fourth.hasFailed()).isFalse(),
                () -> assertThat(context.depth()).isZero(),
                () -> assertThat(ContextAccess.forcing(context)).isNull());
    }

    @Test
    @DisplayName("forcing a done thunk charges one step and observes a poisoned context")
    void doneForceChargesAndObservesPoison() {
        final Thunk<String> ready = Thunk.ready("x");
        final ExecutionLimits limits = ExecutionLimits.DEFAULTS.withMaxSteps(2L).withCheckWindow(1);
        final ExecutionContext context = ExecutionContext.builder().limits(limits).build();

        assertThat(ready.force(context)).isEqualTo("x");
        assertThat(ready.force(context)).isEqualTo("x");
        final StepLimitExceeded abort = catchThrowableOfType(StepLimitExceeded.class, () -> ready.force(context));
        final EvaluationAbort repeated = catchThrowableOfType(EvaluationAbort.class, () -> ready.force(context));

        assertAll(
                () -> assertThat(context.stepsUsed()).isEqualTo(2L),
                () -> assertThat(repeated).isSameAs(abort),
                () -> assertThat(ready.isDone()).isTrue());
    }

    @Test
    @DisplayName("a failed force on a poisoned context rethrows the sticky abort before its recorded failure")
    void failedForceObservesPoison() {
        final IllegalStateException failure = new IllegalStateException("boom");
        final Thunk<String> thunk = Thunk.of("failed", null, context -> {
            throw failure;
        });
        final Throwable first = catchThrowable(() -> thunk.force(ExecutionContext.builder().build()));
        final ExecutionLimits limits = ExecutionLimits.DEFAULTS.withMaxOutputChars(0L);
        final ExecutionContext context = ExecutionContext.builder().limits(limits).build();
        final OutputLimitExceeded sticky = catchThrowableOfType(OutputLimitExceeded.class, () -> context.output(1L));

        final EvaluationAbort repeated = catchThrowableOfType(EvaluationAbort.class, () -> thunk.force(context));

        assertAll(
                () -> assertThat(first).isSameAs(failure),
                () -> assertThat(repeated).isSameAs(sticky),
                () -> assertThat(thunk.hasFailed()).isTrue(),
                () -> assertThat(context.depth()).isZero());
    }

    @Test
    @DisplayName("a pending force on a poisoned context rethrows before changing thunk state")
    void pendingForceObservesPoison() {
        final ExecutionLimits limits = ExecutionLimits.DEFAULTS.withMaxOutputChars(0L);
        final ExecutionContext context = ExecutionContext.builder().limits(limits).build();
        final OutputLimitExceeded sticky = catchThrowableOfType(OutputLimitExceeded.class, () -> context.output(1L));
        final Thunk<String> thunk = Thunk.of("pending", null, ignored -> "x");

        final EvaluationAbort repeated = catchThrowableOfType(EvaluationAbort.class, () -> thunk.force(context));

        assertAll(
                () -> assertThat(repeated).isSameAs(sticky),
                () -> assertThat(thunk.isDone()).isFalse(),
                () -> assertThat(thunk.isForcing()).isFalse(),
                () -> assertThat(context.depth()).isZero());
    }

    @Test
    @DisplayName("a long description is bounded without ending on an unpaired high surrogate")
    void boundsDescriptionWithoutSplittingSurrogatePair() {
        final String description = "x".repeat(79) + "😀" + "y".repeat(120);
        final Thunk<String> thunk = Thunk.of(description, null, context -> "value");

        final String rendered = thunk.toString();

        assertAll(
                () -> assertThat(rendered).isEqualTo("Thunk[" + "x".repeat(79) + "..., PENDING]"),
                () -> assertThat(rendered).doesNotContain("😀", "y"),
                () -> assertThat(thunk.description()).isSameAs(description));
    }

    /**
     * Creates one definition span with a stable source name.
     *
     * @param name the source and one-character content name
     * @return a one-unit span
     */
    @NotNull
    private static Span span(@NotNull final String name) {
        final SourceMap sources = SourceMap.create();
        return sources.addRoot(SourceText.of(name, "x")).span(0, 1);
    }

    /**
     * Throws a checked throwable through a generic erasure path for failure-classification testing.
     *
     * @param <V> the unreachable return type
     * @param <E> the erased throwable type
     * @param throwable the throwable to raise
     * @return never returns normally
     * @throws E always with {@code throwable}
     */
    @Nullable
    @SuppressWarnings({"unchecked", "TypeParameterUnusedInFormals"})
    private static <V, E extends Throwable> V sneakyThrow(@NotNull final Throwable throwable) throws E {
        throw (E) throwable;
    }
}
