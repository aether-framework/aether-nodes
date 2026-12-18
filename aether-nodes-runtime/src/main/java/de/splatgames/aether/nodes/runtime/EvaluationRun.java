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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.runtime.internal.HeapProbe;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.Objects;

/**
 * Coordinates one evaluation thread with its blocking caller and owns the native-stack error boundary.
 *
 * <p>The per-run monitor protects thread and context publication, first-wins stop state, completion and abandonment.
 * User code runs without a framework lock. A waiting caller enforces deadlines, polls linked cancellation and measures
 * the unresponsive grace; an abandoned run retains its evaluator permit until the evaluating thread really exits.
 *
 * <p>The guard is an intrinsic monitor on purpose. A nested inline run takes it, and the monitor of every enclosing
 * run, on a native stack that guest code may already have exhausted. The virtual machine releases a monitor while it
 * unwinds a {@link StackOverflowError}, whereas a lock written in Java stays held when the error strikes between a
 * completed acquisition and the {@code try} block that would release it - and a caller waiting on that lock's
 * condition then never wakes.
 *
 * @param <R> completed value type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Evaluator
 */
final class EvaluationRun<R> {

    /**
     * Linked-cancellation polling interval in nanoseconds.
     */
    static final long POLL_NANOS = 10_000_000L;

    /**
     * Nanoseconds in one millisecond, the resolution of a monitor wait.
     */
    private static final long NANOS_PER_MILLI = 1_000_000L;

    /**
     * Pending action that asks the context to perform explicit cancellation.
     */
    private static final int STOP_CANCEL = 3;

    /**
     * Zero counters used when construction failed before a context could produce statistics.
     */
    @NotNull
    private static final EvaluationStats CONSTRUCTION_FAILURE_STATS = new EvaluationStats(
            0L, 0, 0L, 0L, Duration.ZERO);

    /**
     * Evaluation callback invoked exactly once after context construction.
     */
    @NotNull
    private final Evaluation<R> evaluation;

    /**
     * Fully configured context builder handed to the evaluating thread.
     */
    @NotNull
    private final ExecutionContext.Builder builder;

    /**
     * Positive measured heap bound, or zero when disabled.
     */
    private final long heapLimit;

    /**
     * Immutable evaluator notices carried by every outcome.
     */
    @NotNull
    private final DiagnosticList notices;

    /**
     * Positive period allowed after the first stop request.
     */
    @NotNull
    private final Duration grace;

    /**
     * Saturated grace in nanoseconds for elapsed comparisons and waits.
     */
    private final long graceNanos;

    /**
     * Whether a foreign pool worker may be interrupted to wake host code.
     */
    private final boolean pooled;

    /**
     * Effective linked cancellation observed by the waiting caller.
     */
    @NotNull
    private final Cancellation watched;

    /**
     * Monitor protecting every mutable run field and signalling completion, publication and stop-state changes.
     */
    @NotNull
    private final Object lock = new Object();

    /**
     * Evaluating thread: the constructing thread of an inline run, the worker of a pool run once it starts.
     */
    @Nullable
    private Thread thread;

    /**
     * Fresh context after construction on the evaluating thread.
     */
    @Nullable
    private ExecutionContext context;

    /**
     * Stop action to apply when the context is published.
     */
    private int pendingStop = ExecutionContext.STOP_NONE;

    /**
     * First requested stop kind, or {@code null} before stopping.
     */
    @Nullable
    private AbortKind stopKind;

    /**
     * System nanosecond time when the first stop was requested.
     */
    private long stopNanos;

    /**
     * Whether the evaluation boundary has completed.
     */
    private boolean finished;

    /**
     * Whether the caller returned an unresponsive result before completion.
     */
    private boolean abandoned;

    /**
     * Stored non-fatal result for a responsive caller.
     */
    @Nullable
    private EvaluationResult<R> result;

    /**
     * Stored fatal VM error for propagation to a responsive caller.
     */
    @Nullable
    private VirtualMachineError error;

    /**
     * Creates isolated state for one run.
     *
     * <p>An inline run is created by the thread that evaluates it, so that thread is published here rather than when
     * the boundary starts: a run whose boundary could not even be entered on an exhausted native stack is then still
     * attributable to its thread. A pool run publishes its worker when the boundary starts.
     *
     * @param evaluation callback to invoke
     * @param builder fully configured context builder
     * @param heapLimit non-negative measured heap bound
     * @param notices evaluator notices retained by the result
     * @param grace positive unresponsive grace
     * @param pooled whether the evaluating thread is a pool worker
     * @param watched effective linked cancellation for caller-side polling
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code heapLimit} is negative or {@code grace} is not positive
     */
    EvaluationRun(@NotNull final Evaluation<R> evaluation,
            @NotNull final ExecutionContext.Builder builder,
            final long heapLimit,
            @NotNull final DiagnosticList notices,
            @NotNull final Duration grace,
            final boolean pooled,
            @NotNull final Cancellation watched) {
        this.evaluation = Objects.requireNonNull(evaluation, "evaluation");
        this.builder = Objects.requireNonNull(builder, "builder");
        if (heapLimit < 0L) {
            throw new IllegalArgumentException("heapLimit must not be negative: " + heapLimit);
        }
        this.heapLimit = heapLimit;
        this.notices = Objects.requireNonNull(notices, "notices");
        this.grace = Objects.requireNonNull(grace, "grace");
        if (grace.isZero() || grace.isNegative()) {
            throw new IllegalArgumentException("grace must be positive: " + grace);
        }
        this.graceNanos = saturatedNanos(grace);
        this.pooled = pooled;
        this.watched = Objects.requireNonNull(watched, "watched");
        this.thread = pooled ? null : Thread.currentThread();
    }

    /**
     * Runs the callback at the base of the selected evaluation-thread boundary.
     *
     * <p>The boundary owns the runtime module's sole native-stack error catch. Every throwable from context
     * construction, heap-guard setup or result conversion completes the published run: ordinary failures become
     * {@link EvaluationResult.Failed} and non-stack {@link VirtualMachineError}s are stored for caller propagation.
     * Completion is unconditional after the thread is published, so a pool caller is never left waiting for a boundary
     * failure. A stack overflow raised by the abort hook after native-stack poisoning converts through the already
     * sticky abort rather than escaping as a fatal error.
     */
    void execute() {
        if (this.pooled) {
            Thread.interrupted();
        }
        final Thread current = Thread.currentThread();
        synchronized (this.lock) {
            this.thread = current;
            if (this.pooled && this.stopKind != null) {
                current.interrupt();
            }
            this.lock.notifyAll();
        }

        @Nullable ExecutionContext evaluationContext = null;
        EvaluationResult<R> outcome = null;
        VirtualMachineError fatal = null;
        try {
            evaluationContext = this.builder.build();
            synchronized (this.lock) {
                this.context = evaluationContext;
                this.applyPendingStop(evaluationContext);
                this.lock.notifyAll();
            }
            if (this.heapLimit > 0L && HeapProbe.unavailableReason(current) == null) {
                evaluationContext.armHeapGuard(HeapProbe.meter(current), this.heapLimit);
            }

            try {
                final R value = this.evaluation.evaluate(evaluationContext);
                evaluationContext.settle();
                final EvaluationAbort abort = evaluationContext.abort();
                outcome = abort == null
                        ? new EvaluationResult.Completed<>(value, evaluationContext.stats(), this.notices)
                        : new EvaluationResult.Aborted<>(abort, evaluationContext.stats(), true, this.notices);
            } catch (final EvaluationAbort abort) {
                evaluationContext.settle();
                final EvaluationAbort retained = evaluationContext.abort() == null
                        ? abort : evaluationContext.abort();
                outcome = new EvaluationResult.Aborted<>(
                        retained, evaluationContext.stats(), false, this.notices);
            } catch (final StackOverflowError ignored) {
                outcome = new EvaluationResult.Aborted<>(
                        evaluationContext.poisonNativeStack(), evaluationContext.stats(), false, this.notices);
            }
        } catch (final VirtualMachineError failure) {
            if (failure instanceof StackOverflowError
                    && evaluationContext != null
                    && evaluationContext.abort() != null) {
                try {
                    outcome = this.failureOutcome(evaluationContext, failure);
                } catch (final VirtualMachineError conversionFailure) {
                    fatal = conversionFailure;
                }
            } else {
                fatal = failure;
            }
        } catch (final Throwable failure) {
            try {
                outcome = this.failureOutcome(evaluationContext, failure);
            } catch (final VirtualMachineError conversionFailure) {
                fatal = conversionFailure;
            }
        } finally {
            this.finish(outcome, fatal);
        }
    }

    /**
     * Waits for pool completion while enforcing deadline, cancellation and unresponsive grace.
     *
     * @return the responsive outcome or an unresponsive result after grace expires
     * @throws VirtualMachineError if evaluation code raised a non-stack VM error before abandonment
     * @throws IllegalStateException if completion did not publish either a result or fatal error
     */
    @NotNull
    EvaluationResult<R> await() {
        boolean callerInterrupted = false;
        try {
            synchronized (this.lock) {
                while (true) {
                    if (this.finished) {
                        if (this.error != null) {
                            throw this.error;
                        }
                        if (this.result == null) {
                            throw new IllegalStateException("evaluation finished without an outcome");
                        }
                        return this.result;
                    }

                    final long now = System.nanoTime();
                    long waitNanos = Long.MAX_VALUE;
                    if (this.stopKind != null) {
                        final long elapsed = now - this.stopNanos;
                        if (elapsed >= this.graceNanos) {
                            this.abandoned = true;
                            return new EvaluationResult.Unresponsive<>(this.grace, this.stopKind, this.notices);
                        }
                        waitNanos = this.graceNanos - elapsed;
                    } else {
                        if (this.context != null && this.context.hasDeadline()) {
                            final long remaining = this.context.deadlineNanos()
                                    - (now - this.context.startNanos());
                            if (remaining <= 0L) {
                                this.requestStop(AbortKind.DEADLINE, ExecutionContext.STOP_DEADLINE);
                                continue;
                            }
                            waitNanos = Math.min(waitNanos, remaining);
                        }
                        if (this.watched != Cancellation.NONE) {
                            if (this.watched.isCancelled()) {
                                this.requestStop(AbortKind.CANCELLED, ExecutionContext.STOP_NONE);
                                continue;
                            }
                            waitNanos = Math.min(waitNanos, POLL_NANOS);
                        }
                    }

                    try {
                        if (waitNanos == Long.MAX_VALUE) {
                            this.lock.wait();
                        } else {
                            // A zero timeout would wait without a bound, so a sub-millisecond rest rounds up.
                            this.lock.wait(Math.max(1L, waitNanos / NANOS_PER_MILLI));
                        }
                    } catch (final InterruptedException ignored) {
                        callerInterrupted = true;
                        this.requestStop(AbortKind.CANCELLED, ExecutionContext.STOP_INTERRUPTED);
                    }
                }
            }
        } finally {
            if (callerInterrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * Returns a completed inline result or propagates its stored VM error.
     *
     * @return the completed non-fatal outcome
     * @throws VirtualMachineError if evaluation code raised a non-stack VM error
     * @throws IllegalStateException if the inline boundary has not completed correctly
     */
    @NotNull
    EvaluationResult<R> resultOrThrowError() {
        synchronized (this.lock) {
            if (!this.finished) {
                throw new IllegalStateException("evaluation has not finished");
            }
            if (this.error != null) {
                throw this.error;
            }
            if (this.result == null) {
                throw new IllegalStateException("evaluation finished without an outcome");
            }
            return this.result;
        }
    }

    /**
     * Requests cancellation for evaluator closure.
     *
     * @return {@code true} when this request won the run's first-stop race
     */
    boolean requestClose() {
        return this.requestStop(AbortKind.CANCELLED, STOP_CANCEL);
    }

    /**
     * Tests whether a thread is the evaluating thread published by this run.
     *
     * @param candidate candidate current thread
     * @return {@code true} when the run is executing on {@code candidate}
     * @throws NullPointerException if {@code candidate} is {@code null}
     */
    boolean runsOn(@NotNull final Thread candidate) {
        Objects.requireNonNull(candidate, "candidate");
        synchronized (this.lock) {
            return this.thread == candidate;
        }
    }

    /**
     * Builds an aborted outcome for a run that never reached an evaluation thread.
     *
     * <p>Debug hooks are removed before context construction so no callback or statement-mode query runs on the waiting
     * caller's thread for guest code that never started.
     *
     * @param <R> completed value type
     * @param builder fully configured context builder
     * @param stop pending stop action, including zero for already-linked cancellation
     * @param notices evaluator notices retained by the outcome
     * @return a non-intercepted cancellation result with zero completed work
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalStateException if the configured stop unexpectedly does not abort
     */
    @NotNull
    static <R> EvaluationResult<R> preStart(@NotNull final ExecutionContext.Builder builder,
            final int stop,
            @NotNull final DiagnosticList notices) {
        Objects.requireNonNull(builder, "builder");
        Objects.requireNonNull(notices, "notices");
        // A pre-start result ran no guest code, so hooks must not run on its waiting caller's thread.
        builder.hooks(null);
        final ExecutionContext context = builder.build();
        if (stop == STOP_CANCEL) {
            context.cancel();
        } else if (stop != ExecutionContext.STOP_NONE) {
            context.requestStop(stop);
        }
        try {
            context.checkpoint();
        } catch (final EvaluationAbort abort) {
            return new EvaluationResult.Aborted<>(abort, context.stats(), false, notices);
        }
        throw new IllegalStateException("pre-start stop did not abort the execution context");
    }

    /**
     * Returns the private close-stop token accepted by
     * {@link #preStart(ExecutionContext.Builder, int, DiagnosticList)}.
     *
     * @return the context-cancellation stop token
     */
    static int closeStop() {
        return STOP_CANCEL;
    }

    /**
     * Converts a boundary failure after accounting for any context work that completed before it.
     *
     * <p>Construction has no context and therefore no clock or budget statistics to query. A failure while settling,
     * converting or obtaining context statistics is itself the reported failure, with zero statistics as a reliable
     * fallback that cannot re-read the failed time source.
     *
     * @param evaluationContext constructed context, or {@code null} when construction failed
     * @param failure escaped boundary failure
     * @return an abort when one won, otherwise a failed outcome
     * @throws VirtualMachineError if settlement or conversion encounters a non-stack VM error
     */
    @NotNull
    private EvaluationResult<R> failureOutcome(@Nullable final ExecutionContext evaluationContext,
            @NotNull final Throwable failure) {
        if (evaluationContext == null) {
            return new EvaluationResult.Failed<>(failure, CONSTRUCTION_FAILURE_STATS, this.notices);
        }
        try {
            evaluationContext.settle();
            return this.convert(evaluationContext, failure);
        } catch (final VirtualMachineError fatal) {
            throw fatal;
        } catch (final Throwable conversionFailure) {
            return new EvaluationResult.Failed<>(conversionFailure, CONSTRUCTION_FAILURE_STATS, this.notices);
        }
    }

    /**
     * Converts a non-abort throwable, preserving a sticky abort or a concurrent evaluator stop.
     *
     * @param evaluationContext current evaluation context
     * @param failure escaped non-abort throwable
     * @return an abort when one won, otherwise the original host failure
     */
    @NotNull
    private EvaluationResult<R> convert(@NotNull final ExecutionContext evaluationContext,
            @NotNull final Throwable failure) {
        final EvaluationAbort retained = evaluationContext.abort();
        if (retained != null) {
            return new EvaluationResult.Aborted<>(
                    retained, evaluationContext.stats(), false, this.notices);
        }
        final boolean stopped;
        synchronized (this.lock) {
            stopped = this.stopKind != null;
        }
        if (stopped || this.watched.isCancelled()) {
            try {
                evaluationContext.checkpoint();
            } catch (final EvaluationAbort abort) {
                return new EvaluationResult.Aborted<>(
                        abort, evaluationContext.stats(), false, this.notices);
            }
        }
        return new EvaluationResult.Failed<>(failure, evaluationContext.stats(), this.notices);
    }

    /**
     * Applies the pending context action after publication.
     *
     * @param evaluationContext newly published context
     */
    private void applyPendingStop(@NotNull final ExecutionContext evaluationContext) {
        if (this.pendingStop == STOP_CANCEL) {
            evaluationContext.cancel();
        } else if (this.pendingStop != ExecutionContext.STOP_NONE) {
            evaluationContext.requestStop(this.pendingStop);
        }
    }

    /**
     * Records the first stop and wakes blocked host work only while the evaluation is unfinished.
     *
     * @param kind deadline or cancellation result kind
     * @param contextStop context action, or zero when the linked token already represents the stop
     * @return {@code true} when this request won the first-stop race
     */
    private boolean requestStop(@NotNull final AbortKind kind, final int contextStop) {
        synchronized (this.lock) {
            if (this.finished || this.stopKind != null) {
                return false;
            }
            this.stopKind = kind;
            this.stopNanos = System.nanoTime();
            if (this.context == null) {
                this.pendingStop = contextStop;
            } else if (contextStop == STOP_CANCEL) {
                this.context.cancel();
            } else if (contextStop != ExecutionContext.STOP_NONE) {
                this.context.requestStop(contextStop);
            }
            if (this.pooled && this.thread != null) {
                this.thread.interrupt();
            }
            this.lock.notifyAll();
            return true;
        }
    }

    /**
     * Publishes completion unless the waiting caller already abandoned the run.
     *
     * @param outcome non-fatal outcome, or {@code null} for a VM error
     * @param fatal non-stack VM error, or {@code null} for a normal result
     */
    private void finish(@Nullable final EvaluationResult<R> outcome,
            @Nullable final VirtualMachineError fatal) {
        synchronized (this.lock) {
            this.finished = true;
            if (!this.abandoned) {
                this.result = outcome;
                this.error = fatal;
            }
            this.lock.notifyAll();
        }
        if (this.pooled) {
            Thread.interrupted();
        }
    }

    /**
     * Converts a positive duration to nanoseconds with saturation.
     *
     * @param duration positive duration
     * @return exact nanoseconds or {@link Long#MAX_VALUE} when the conversion overflows
     */
    private static long saturatedNanos(@NotNull final Duration duration) {
        try {
            return duration.toNanos();
        } catch (final ArithmeticException ignored) {
            return Long.MAX_VALUE;
        }
    }
}
