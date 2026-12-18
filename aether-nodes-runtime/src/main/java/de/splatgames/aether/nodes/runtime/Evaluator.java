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
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.runtime.capability.CapabilitySet;
import de.splatgames.aether.nodes.runtime.debug.ExecutionHooks;
import de.splatgames.aether.nodes.runtime.internal.EvaluationThreads;
import de.splatgames.aether.nodes.runtime.internal.HeapProbe;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Runs guest evaluations with cooperative limits on isolated platform threads by default.
 *
 * <p>Pool mode uses daemon platform workers with explicit native stack sizes. A fair permit bound blocks callers rather
 * than accumulating an unbounded task queue. Each run gets a fresh {@link ExecutionContext}; per-run
 * {@link Overrides} can replace limits, capabilities, cancellation and a linked budget. Caller-thread mode is opt-in
 * and ignores pool sizing and stack-size settings.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=evaluatorPool :
 * final ExecutionLimits defaults = ExecutionLimits.DEFAULTS.withMaxSteps(100);
 * final ExecutionLimits perRun = defaults.withMaxSteps(3);
 * try (Evaluator evaluator = Evaluator.builder()
 *         .limits(defaults)
 *         .maxThreads(2)
 *         .unresponsiveGrace(Duration.ofMillis(200))
 *         .build()) {
 *     final EvaluationResult<Integer> result = evaluator.run(
 *             context -> {
 *                 context.step(exhaust ? 4 : 2);
 *                 return 7;
 *             },
 *             Evaluator.Overrides.defaults().withLimits(perRun));
 *     try {
 *         return "value " + result.valueOrThrow();
 *     } catch (final EvaluationFailedException failed) {
 *         return failed.diagnostics().codeIds().toString();
 *     }
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Stops and unresponsive code</h2>
 * Pool-mode callers enforce deadlines and linked cancellation while they wait, interrupting the worker to wake
 * interruptible host calls. Cooperative code converts the stop to an abort. Code that ignores the interrupt past the
 * configured grace produces {@link EvaluationResult.Unresponsive}; its abandoned thread keeps its permit until it
 * really exits. In-JVM execution cannot safely terminate arbitrary host code.
 *
 * <h2>Debug hooks</h2>
 * Experimental {@link ExecutionHooks} installed on the builder are shared by every run. Pool-mode callbacks run on the
 * worker thread and caller-thread callbacks run synchronously on the caller. Concurrent runs may invoke one hook
 * instance concurrently; runs stopped before reaching an evaluation thread never invoke it.
 *
 * <h2>Lifecycle</h2>
 * {@link #close()} is idempotent, requests cancellation of active runs, waits at most the configured grace for runs
 * other than the one invoking close, and shuts down idle workers. A run begun after closure throws
 * {@link IllegalStateException}; a caller already waiting for a permit receives a pre-start cancellation result.
 *
 * <h2>Thread safety</h2>
 * An evaluator is thread-safe. Any number of callers may invoke {@link #run(Evaluation)} concurrently. Per-run locks
 * guard stop and completion state; a private evaluator monitor guards lifecycle and the active-run list. No framework
 * lock is held while guest code runs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Evaluations
 * @see EvaluationResult
 */
public final class Evaluator implements AutoCloseable {

    static {
        RuntimeCodes.values();
        rehearseFailureDiagnostics();
    }

    /**
     * Minimum supported worker native stack size.
     */
    private static final long MIN_STACK_SIZE = 1_048_576L;

    /**
     * Maximum supported worker native stack size.
     */
    private static final long MAX_STACK_SIZE = 17_179_869_184L;

    /**
     * Maximum supported concurrent evaluation count.
     */
    private static final int MAX_THREADS = 4_096;

    /**
     * Default worker native stack size of sixty-four mebibytes.
     */
    private static final long DEFAULT_STACK_SIZE = 67_108_864L;

    /**
     * Default grace after a stop request.
     */
    @NotNull
    private static final Duration DEFAULT_GRACE = Duration.ofSeconds(1L);

    /**
     * Default limits used when overrides omit limits.
     */
    @NotNull
    private final ExecutionLimits limits;

    /**
     * Default capability grants used when overrides omit capabilities.
     */
    @NotNull
    private final CapabilitySet capabilities;

    /**
     * Optional experimental callbacks shared by every run.
     */
    @Nullable
    private final ExecutionHooks hooks;

    /**
     * Root guest-frame name copied to each context.
     */
    @NotNull
    private final String rootName;

    /**
     * Requested pool-worker stack size.
     */
    private final long stackSize;

    /**
     * Hard bound on concurrently running pool evaluations.
     */
    private final int maxThreads;

    /**
     * Positive period allowed after the first stop request.
     */
    @NotNull
    private final Duration grace;

    /**
     * Whether callbacks run synchronously on their calling thread.
     */
    private final boolean callerThread;

    /**
     * Lazily populated pool, absent in caller-thread mode.
     */
    @Nullable
    private final ThreadPoolExecutor executor;

    /**
     * Fair running-task permits, absent in caller-thread mode.
     */
    @Nullable
    private final Semaphore permits;

    /**
     * Monitor guarding active runs and closure.
     */
    @NotNull
    private final Object stateLock = new Object();

    /**
     * Active runs in registration order, guarded by {@link #stateLock}.
     */
    @NotNull
    private final ArrayList<EvaluationRun<?>> active = new ArrayList<>();

    /**
     * Closure flag guarded by {@link #stateLock}.
     */
    private boolean closed;

    /**
     * Creates an evaluator from a builder snapshot.
     *
     * @param builder reusable builder whose current values are copied
     */
    private Evaluator(@NotNull final Builder builder) {
        this.limits = builder.limits;
        this.capabilities = builder.capabilities;
        this.hooks = builder.hooks;
        this.rootName = builder.rootName;
        this.stackSize = builder.stackSize;
        this.maxThreads = builder.resolvedMaxThreads();
        this.grace = builder.grace;
        this.callerThread = builder.callerThread;
        if (this.callerThread) {
            this.executor = null;
            this.permits = null;
        } else {
            this.executor = EvaluationThreads.executor(this.maxThreads, this.stackSize);
            this.permits = new Semaphore(this.maxThreads, true);
        }
    }

    /**
     * Creates a reusable builder carrying pool-mode defaults.
     *
     * @return a new builder
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Runs one evaluation with the evaluator's default limits and capabilities.
     *
     * @param <R> completed value type
     * @param evaluation callback invoked at most once
     * @return the completed, aborted, failed or unresponsive outcome
     * @throws NullPointerException if {@code evaluation} is {@code null}
     * @throws IllegalStateException if the evaluator is closed
     * @throws VirtualMachineError if evaluation raises a non-stack VM error
     */
    @Blocking
    @NotNull
    @CheckReturnValue
    public <R> EvaluationResult<R> run(@NotNull final Evaluation<R> evaluation) {
        return this.run(evaluation, Overrides.defaults());
    }

    /**
     * Runs one evaluation with per-run replacements for context configuration.
     *
     * <p>Pool-mode invocation blocks until a permit is available, cancellation prevents the run, or closure prevents a
     * waiting run from starting. A nested call from one of the same evaluator's pool workers runs inline on that worker
     * to avoid waiting for its own permit.
     *
     * @param <R> completed value type
     * @param evaluation callback invoked at most once
     * @param overrides immutable per-run replacements
     * @return the completed, aborted, failed or unresponsive outcome
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the evaluator was already closed when invocation began
     * @throws VirtualMachineError if evaluation raises a non-stack VM error
     */
    @Blocking
    @NotNull
    @CheckReturnValue
    public <R> EvaluationResult<R> run(@NotNull final Evaluation<R> evaluation,
            @NotNull final Overrides overrides) {
        Objects.requireNonNull(evaluation, "evaluation");
        Objects.requireNonNull(overrides, "overrides");

        final ExecutionLimits selectedLimits = overrides.limits() == null
                ? this.limits : overrides.limits();
        final CapabilitySet selectedCapabilities = overrides.capabilities() == null
                ? this.capabilities : overrides.capabilities();
        final Budget budget = overrides.budget();
        final Cancellation cancellation = overrides.cancellation();
        final Cancellation watched = budget == null
                ? cancellation : Cancellation.anyOf(cancellation, budget.cancellation());
        final ExecutionContext.Builder contextBuilder = ExecutionContext.builder()
                .limits(selectedLimits)
                .capabilities(selectedCapabilities)
                .cancellation(cancellation)
                .budget(budget)
                .hooks(this.hooks)
                .rootName(this.rootName);
        final long heapLimit = selectedLimits.heapGuardBytes();
        final Thread current = Thread.currentThread();
        final boolean nested = !this.callerThread && this.isEvaluationThread(current);
        final boolean inline = this.callerThread || nested;
        final String unavailable = heapLimit == 0L
                ? null
                : inline
                        ? HeapProbe.unavailableReason(current)
                        : HeapProbe.unavailableReasonForPlatformThread();
        final DiagnosticList notices = unavailable == null
                ? DiagnosticList.empty() : DiagnosticList.of(List.of(heapGuardNotice(unavailable)));

        if (inline) {
            final EvaluationRun<R> run = new EvaluationRun<>(
                    evaluation, contextBuilder, heapLimit, notices, this.grace, false, watched);
            synchronized (this.stateLock) {
                this.requireOpen();
                this.active.add(run);
            }
            try {
                run.execute();
                return run.resultOrThrowError();
            } finally {
                this.unregister(run);
            }
        }

        synchronized (this.stateLock) {
            this.requireOpen();
        }
        if (current.isInterrupted()) {
            return EvaluationRun.preStart(contextBuilder, ExecutionContext.STOP_INTERRUPTED, notices);
        }

        final Semaphore semaphore = Objects.requireNonNull(this.permits, "permits");
        final boolean acquired;
        try {
            acquired = semaphore.tryAcquire(0L, TimeUnit.NANOSECONDS);
        } catch (final InterruptedException ignored) {
            current.interrupt();
            return EvaluationRun.preStart(contextBuilder, ExecutionContext.STOP_INTERRUPTED, notices);
        }
        if (!acquired) {
            while (true) {
                try {
                    if (semaphore.tryAcquire(EvaluationRun.POLL_NANOS, TimeUnit.NANOSECONDS)) {
                        break;
                    }
                } catch (final InterruptedException ignored) {
                    current.interrupt();
                    return EvaluationRun.preStart(contextBuilder, ExecutionContext.STOP_INTERRUPTED, notices);
                }
                if (this.isClosed()) {
                    return EvaluationRun.preStart(contextBuilder, EvaluationRun.closeStop(), notices);
                }
                if (watched.isCancelled()) {
                    return EvaluationRun.preStart(contextBuilder, ExecutionContext.STOP_NONE, notices);
                }
            }
        }

        final EvaluationRun<R> run = new EvaluationRun<>(
                evaluation, contextBuilder, heapLimit, notices, this.grace, true, watched);
        synchronized (this.stateLock) {
            if (this.closed) {
                semaphore.release();
                return EvaluationRun.preStart(contextBuilder, EvaluationRun.closeStop(), notices);
            }
            this.active.add(run);
        }
        final ThreadPoolExecutor pool = Objects.requireNonNull(this.executor, "executor");
        try {
            pool.execute(() -> {
                try {
                    run.execute();
                } finally {
                    this.unregister(run);
                    semaphore.release();
                }
            });
        } catch (final RejectedExecutionException ignored) {
            this.unregister(run);
            semaphore.release();
            return EvaluationRun.preStart(contextBuilder, EvaluationRun.closeStop(), notices);
        } catch (final Throwable failure) {
            this.unregister(run);
            semaphore.release();
            throw failure;
        }
        return run.await();
    }

    /**
     * Stops active runs, waits at most the configured grace and shuts down idle workers.
     *
     * <p>The first invocation owns shutdown. Later invocations return immediately. When called from an evaluation of
     * the same evaluator, close does not wait for any active run on the current thread. Caller-thread mode cannot
     * interrupt a blocking callback; pool mode interrupts each active worker as part of cancellation.
     */
    @Blocking
    @Override
    public void close() {
        final List<EvaluationRun<?>> snapshot;
        synchronized (this.stateLock) {
            if (this.closed) {
                return;
            }
            this.closed = true;
            snapshot = List.copyOf(this.active);
        }
        for (final EvaluationRun<?> run : snapshot) {
            run.requestClose();
        }

        final Thread current = Thread.currentThread();
        final long graceNanos = saturatedNanos(this.grace);
        final long start = System.nanoTime();
        boolean interrupted = false;
        synchronized (this.stateLock) {
            while (this.containsOtherActive(snapshot, current)) {
                final long elapsed = System.nanoTime() - start;
                if (elapsed >= graceNanos) {
                    break;
                }
                final long remaining = graceNanos - elapsed;
                final long millis = remaining / 1_000_000L;
                final int nanos = (int) (remaining % 1_000_000L);
                try {
                    this.stateLock.wait(millis, nanos);
                } catch (final InterruptedException ignored) {
                    interrupted = true;
                }
            }
        }
        if (interrupted) {
            current.interrupt();
        }
        if (this.executor != null) {
            this.executor.shutdown();
        }
    }

    /**
     * Returns a bounded snapshot of evaluator mode, capacity, activity and lifecycle.
     *
     * @return a stable one-line summary
     */
    @NotNull
    @Override
    public String toString() {
        synchronized (this.stateLock) {
            if (this.callerThread) {
                return "Evaluator[mode=callerThread, active=" + this.active.size()
                        + ", closed=" + this.closed + ']';
            }
            return "Evaluator[mode=pool, maxThreads=" + this.maxThreads
                    + ", stackSize=" + this.stackSize
                    + ", active=" + this.active.size()
                    + ", closed=" + this.closed + ']';
        }
    }

    /**
     * Reports whether the current thread is owned by an active run of this evaluator.
     *
     * @param current candidate thread
     * @return {@code true} when a registered run published {@code current}
     */
    private boolean isEvaluationThread(@NotNull final Thread current) {
        synchronized (this.stateLock) {
            for (final EvaluationRun<?> run : this.active) {
                if (run.runsOn(current)) {
                    return true;
                }
            }
            return false;
        }
    }

    /**
     * Removes a finished run and wakes lifecycle waiters.
     *
     * <p>When the calling thread is the one that evaluated {@code run}, every run this thread registered after it is
     * removed as well. Runs nest strictly on one thread, so such a run has already ended; it is still listed only
     * because its own removal was attempted on a native stack that guest code had exhausted and could not start.
     * Left in place it would make {@link #close()} wait its full grace for a run that no longer exists.
     *
     * @param run exact run to remove
     */
    private void unregister(@NotNull final EvaluationRun<?> run) {
        final Thread current = Thread.currentThread();
        synchronized (this.stateLock) {
            final int index = this.active.indexOf(run);
            if (index >= 0) {
                if (run.runsOn(current)) {
                    for (int later = this.active.size() - 1; later > index; later--) {
                        if (this.active.get(later).runsOn(current)) {
                            this.active.remove(later);
                        }
                    }
                }
                this.active.remove(index);
            }
            this.stateLock.notifyAll();
        }
    }

    /**
     * Reports whether any run from the first-close snapshot remains active on another thread.
     *
     * @param snapshot active runs captured by the first close call
     * @param current thread performing close
     * @return {@code true} while close must continue waiting
     */
    private boolean containsOtherActive(@NotNull final List<EvaluationRun<?>> snapshot,
            @NotNull final Thread current) {
        for (final EvaluationRun<?> run : snapshot) {
            if (this.active.contains(run) && !run.runsOn(current)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Throws the stable use-after-close exception while holding the state monitor.
     *
     * @throws IllegalStateException if closure has begun
     */
    private void requireOpen() {
        if (this.closed) {
            throw new IllegalStateException("evaluator is closed");
        }
    }

    /**
     * Reads the closure flag for permit waiters.
     *
     * @return {@code true} after the first close invocation starts
     */
    private boolean isClosed() {
        synchronized (this.stateLock) {
            return this.closed;
        }
    }

    /**
     * Converts one native-stack abort and one host failure to their fail-fast exceptions while the stack is shallow.
     *
     * <p>A nested inline run converts its outcome while the guest frames that exhausted the native stack are still
     * below it. Whatever that conversion would initialise for the first time - the guest trace, the diagnostic
     * enumerations, the message formatter's switch call sites - would then be initialised on a stack with no room
     * left, and a static initialiser that overflows leaves its class unusable for the whole virtual machine. Running
     * both conversions once here, when the evaluator class is initialised, leaves nothing to initialise at that point.
     */
    private static void rehearseFailureDiagnostics() {
        final ExecutionContext context = ExecutionContext.builder().build();
        final DiagnosticList notices = DiagnosticList.empty();
        final EvaluationAbort abort = context.poisonNativeStack();
        rehearse(new EvaluationResult.Aborted<>(abort, context.stats(), false, notices));
        rehearse(new EvaluationResult.Failed<>(
                new IllegalStateException("failure diagnostic rehearsal"), context.stats(), notices));
    }

    /**
     * Converts one unsuccessful outcome exactly as a fail-fast caller does and discards the exception.
     *
     * @param outcome unsuccessful outcome whose conversion is exercised
     */
    private static void rehearse(@NotNull final EvaluationResult<Object> outcome) {
        try {
            outcome.valueOrThrow();
        } catch (final EvaluationFailedException ignored) {
            // The conversion itself is the purpose; its exception carries nothing anyone needs.
        }
    }

    /**
     * Creates the {@code AN0662} evaluator notice for an unavailable measured heap guard.
     *
     * @param reason stable availability reason text
     * @return a new locationless warning
     */
    @NotNull
    private static Diagnostic heapGuardNotice(@NotNull final String reason) {
        return Diagnostic.builder(
                        RuntimeCodes.HEAP_GUARD_UNAVAILABLE,
                        RuntimeCodes.HEAP_GUARD_UNAVAILABLE.template().bind(Arg.text("reason", reason)))
                .build();
    }

    /**
     * Converts a positive duration to nanoseconds with saturation.
     *
     * @param duration positive duration
     * @return exact nanoseconds or {@link Long#MAX_VALUE} when conversion overflows
     */
    private static long saturatedNanos(@NotNull final Duration duration) {
        try {
            return duration.toNanos();
        } catch (final ArithmeticException ignored) {
            return Long.MAX_VALUE;
        }
    }

    /**
     * Configures an evaluator before creating an independent thread-safe instance.
     *
     * <p>Defaults are {@link ExecutionLimits#DEFAULTS}, no capabilities, no debug hooks, a sixty-four-mebibyte worker
     * stack, the available processor count clamped to {@code [1, 4096]}, one second of unresponsive grace, root name
     * {@code <main>} and pool mode. A builder is mutable, reusable and confined to one thread at a time. Every build
     * snapshots its fields into an independent evaluator.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see Evaluator#builder()
     */
    public static final class Builder {

        /**
         * Default limits copied into the next evaluator.
         */
        @NotNull
        private ExecutionLimits limits = ExecutionLimits.DEFAULTS;

        /**
         * Default capabilities copied into the next evaluator.
         */
        @NotNull
        private CapabilitySet capabilities = CapabilitySet.none();

        /**
         * Optional debug hooks shared by every run of the next evaluator.
         */
        @Nullable
        private ExecutionHooks hooks;

        /**
         * Requested native stack size for pool workers.
         */
        private long stackSize = DEFAULT_STACK_SIZE;

        /**
         * Explicit maximum pool size, or zero to derive it at build time.
         */
        private int maxThreads;

        /**
         * Positive unresponsive grace copied into the next evaluator.
         */
        @NotNull
        private Duration grace = DEFAULT_GRACE;

        /**
         * Root guest-frame name copied into each context.
         */
        @NotNull
        private String rootName = "<main>";

        /**
         * Whether the next evaluator runs callbacks on caller threads.
         */
        private boolean callerThread;

        /**
         * Creates a builder carrying all documented defaults.
         */
        private Builder() {
        }

        /**
         * Replaces the evaluator's default execution limits.
         *
         * @param limits immutable complete limit set
         * @return this builder
         * @throws NullPointerException if {@code limits} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder limits(@NotNull final ExecutionLimits limits) {
            this.limits = Objects.requireNonNull(limits, "limits");
            return this;
        }

        /**
         * Replaces the evaluator's default host capabilities.
         *
         * @param capabilities immutable capability set
         * @return this builder
         * @throws NullPointerException if {@code capabilities} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder capabilities(@NotNull final CapabilitySet capabilities) {
            this.capabilities = Objects.requireNonNull(capabilities, "capabilities");
            return this;
        }

        /**
         * Installs experimental callbacks shared by every run of the subsequently built evaluator.
         *
         * <p>One retained instance serves every run and must therefore be thread-safe: different evaluation threads may
         * invoke it concurrently with different contexts. Pool mode invokes callbacks on worker threads; caller-thread
         * mode invokes them on the calling thread. A run stopped before reaching an evaluation thread produces its
         * abort result without invoking hooks. Callback failures follow the propagation and evaluator-conversion rules
         * of {@link ExecutionHooks}. Supplying {@code null} removes callbacks configured by an earlier invocation.
         *
         * @param hooks the debug hooks, or {@code null} to remove prior hooks
         * @return this builder
         */
        @ApiStatus.Experimental
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder hooks(@Nullable final ExecutionHooks hooks) {
            this.hooks = hooks;
            return this;
        }

        /**
         * Replaces the requested pool-worker native stack size.
         *
         * <p>Caller-thread mode accepts but ignores this setting.
         *
         * @param bytes requested bytes in {@code [1048576, 17179869184]}
         * @return this builder
         * @throws IllegalArgumentException if {@code bytes} lies outside the supported range
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder stackSize(
                @Range(from = MIN_STACK_SIZE, to = MAX_STACK_SIZE) final long bytes) {
            if (bytes < MIN_STACK_SIZE || bytes > MAX_STACK_SIZE) {
                throw new IllegalArgumentException(
                        "stackSize must be in [1048576, 17179869184]: " + bytes);
            }
            this.stackSize = bytes;
            return this;
        }

        /**
         * Replaces the hard bound on concurrently running pool evaluations.
         *
         * <p>Caller-thread mode accepts but ignores this setting.
         *
         * @param threads worker and permit count in {@code [1, 4096]}
         * @return this builder
         * @throws IllegalArgumentException if {@code threads} lies outside the supported range
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder maxThreads(@Range(from = 1, to = MAX_THREADS) final int threads) {
            if (threads < 1 || threads > MAX_THREADS) {
                throw new IllegalArgumentException("maxThreads must be in [1, 4096]: " + threads);
            }
            this.maxThreads = threads;
            return this;
        }

        /**
         * Replaces the period allowed after a stop before a run becomes unresponsive.
         *
         * @param grace any positive duration
         * @return this builder
         * @throws NullPointerException if {@code grace} is {@code null}
         * @throws IllegalArgumentException if {@code grace} is zero or negative
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder unresponsiveGrace(@NotNull final Duration grace) {
            Objects.requireNonNull(grace, "grace");
            if (grace.isZero() || grace.isNegative()) {
                throw new IllegalArgumentException("grace must be positive: " + grace);
            }
            this.grace = grace;
            return this;
        }

        /**
         * Replaces the outermost guest frame's display name.
         *
         * @param name root frame name, including an empty name
         * @return this builder
         * @throws NullPointerException if {@code name} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder rootName(@NotNull final String name) {
            this.rootName = Objects.requireNonNull(name, "name");
            return this;
        }

        /**
         * Selects synchronous evaluation on each caller's thread.
         *
         * <p>Caller-thread mode ignores configured stack size and maximum thread count and cannot interrupt blocking
         * host code from a separate watchdog. An interrupt that wakes a host operation is not an evaluator stop in this
         * mode: if that operation clears the thread flag and lets its {@link InterruptedException} escape, the
         * result is
         * {@link EvaluationResult.Failed}. An already-interrupted caller still reaches the context's next slow path and
         * receives its normal interruption abort.
         *
         * @return this builder
         */
        @NotNull
        @Contract(value = "-> this", mutates = "this")
        public Builder callerThread() {
            this.callerThread = true;
            return this;
        }

        /**
         * Builds an independent evaluator from the current configuration.
         *
         * @return a new evaluator that owns its worker pool when pool mode is selected
         */
        @NotNull
        @Contract(value = "-> new")
        public Evaluator build() {
            return new Evaluator(this);
        }

        /**
         * Resolves an absent pool-size setting from the current processor count.
         *
         * @return the explicit value or the processor count clamped to {@code [1, 4096]}
         */
        private int resolvedMaxThreads() {
            if (this.maxThreads != 0) {
                return this.maxThreads;
            }
            return Math.min(MAX_THREADS, Math.max(1, Runtime.getRuntime().availableProcessors()));
        }
    }

    /**
     * Supplies immutable per-run replacements for evaluator defaults and linked control.
     *
     * <p>A linked {@link Budget} is handed to the evaluating thread for the duration of {@link #run(Evaluation,
     * Overrides)} and must not be used concurrently by another thread. After an unresponsive result, the abandoned
     * evaluation may still charge that budget; callers must treat it as unavailable until the thread actually ends.
     * Budget cancellation and remaining time join the explicit cancellation and evaluator limits.
     *
     * <h2>Thread safety</h2>
     * Overrides are immutable and thread-safe. A retained budget still follows its own thread-confinement contract.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see Evaluator#run(Evaluation, Overrides)
     */
    public static final class Overrides {

        /**
         * Shared instance with no replacements or linked budget.
         */
        @NotNull
        private static final Overrides DEFAULTS = new Overrides(
                null, null, Cancellation.NONE, null);

        /**
         * Per-run limits, or {@code null} for the evaluator default.
         */
        @Nullable
        private final ExecutionLimits limits;

        /**
         * Per-run capabilities, or {@code null} for the evaluator default.
         */
        @Nullable
        private final CapabilitySet capabilities;

        /**
         * Explicit per-run cancellation, never {@code null}.
         */
        @NotNull
        private final Cancellation cancellation;

        /**
         * Optional linked budget handed to the evaluating thread.
         */
        @Nullable
        private final Budget budget;

        /**
         * Creates one immutable override value.
         *
         * @param limits limits replacement, or {@code null}
         * @param capabilities capabilities replacement, or {@code null}
         * @param cancellation explicit cancellation token
         * @param budget linked budget, or {@code null}
         */
        private Overrides(@Nullable final ExecutionLimits limits,
                @Nullable final CapabilitySet capabilities,
                @NotNull final Cancellation cancellation,
                @Nullable final Budget budget) {
            this.limits = limits;
            this.capabilities = capabilities;
            this.cancellation = cancellation;
            this.budget = budget;
        }

        /**
         * Returns the shared override value that selects every evaluator default.
         *
         * @return the shared immutable default instance
         */
        @NotNull
        @Contract(pure = true)
        public static Overrides defaults() {
            return DEFAULTS;
        }

        /**
         * Returns a copy replacing the execution limits.
         *
         * @param limits immutable complete limit set
         * @return a new override value
         * @throws NullPointerException if {@code limits} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> new", pure = true)
        public Overrides withLimits(@NotNull final ExecutionLimits limits) {
            return new Overrides(
                    Objects.requireNonNull(limits, "limits"),
                    this.capabilities,
                    this.cancellation,
                    this.budget);
        }

        /**
         * Returns a copy replacing the visible host capabilities.
         *
         * @param capabilities immutable capability set
         * @return a new override value
         * @throws NullPointerException if {@code capabilities} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> new", pure = true)
        public Overrides withCapabilities(@NotNull final CapabilitySet capabilities) {
            return new Overrides(
                    this.limits,
                    Objects.requireNonNull(capabilities, "capabilities"),
                    this.cancellation,
                    this.budget);
        }

        /**
         * Returns a copy replacing explicit per-run cancellation.
         *
         * @param cancellation thread-safe cancellation token
         * @return a new override value
         * @throws NullPointerException if {@code cancellation} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> new", pure = true)
        public Overrides withCancellation(@NotNull final Cancellation cancellation) {
            return new Overrides(
                    this.limits,
                    this.capabilities,
                    Objects.requireNonNull(cancellation, "cancellation"),
                    this.budget);
        }

        /**
         * Returns a copy replacing or removing the linked core budget.
         *
         * @param budget budget to hand to the evaluating thread, or {@code null} to remove it
         * @return a new override value
         */
        @NotNull
        @Contract(value = "_ -> new", pure = true)
        public Overrides withBudget(@Nullable final Budget budget) {
            return new Overrides(this.limits, this.capabilities, this.cancellation, budget);
        }

        /**
         * Returns the per-run limits replacement.
         *
         * @return immutable limits, or {@code null} for the evaluator default
         */
        @Nullable
        @Contract(pure = true)
        public ExecutionLimits limits() {
            return this.limits;
        }

        /**
         * Returns the per-run capabilities replacement.
         *
         * @return immutable capabilities, or {@code null} for the evaluator default
         */
        @Nullable
        @Contract(pure = true)
        public CapabilitySet capabilities() {
            return this.capabilities;
        }

        /**
         * Returns the explicit per-run cancellation token.
         *
         * @return {@link Cancellation#NONE} unless replaced
         */
        @NotNull
        @Contract(pure = true)
        public Cancellation cancellation() {
            return this.cancellation;
        }

        /**
         * Returns the linked core budget.
         *
         * @return the budget handed to the evaluation thread, or {@code null}
         */
        @Nullable
        @Contract(pure = true)
        public Budget budget() {
            return this.budget;
        }

        /**
         * Returns a bounded summary without traversing budget state.
         *
         * @return a one-line immutable override summary
         */
        @NotNull
        @Override
        public String toString() {
            return "Overrides[limits=" + (this.limits == null ? "default" : this.limits)
                    + ", capabilities=" + (this.capabilities == null ? "default" : this.capabilities)
                    + ", cancellation=" + (this.cancellation == Cancellation.NONE ? "Cancellation.NONE" : "set")
                    + ", budget=" + (this.budget == null ? "none" : "set") + ']';
        }
    }
}
