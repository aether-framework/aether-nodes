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
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.runtime.capability.CapabilitySet;
import de.splatgames.aether.nodes.runtime.debug.ExecutionHooks;
import de.splatgames.aether.nodes.runtime.internal.ContextAccess;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NonBlocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * Meters one cooperative guest evaluation and maintains its shadow call stack.
 *
 * <h2>Usage</h2>
 * A language charges a step before guest work, brackets each successfully entered guest call with
 * {@link #enterCall(GuestCallSite)} and {@link #exitCall()}, and charges language-level allocation and output through
 * {@link #allocate(long)} and {@link #output(long)}. Rejected charges are not counted.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=stepLimit :
 * final ExecutionContext context = ExecutionContext.builder()
 *         .limits(ExecutionLimits.DEFAULTS.withMaxSteps(1_000))
 *         .build();
 * try {
 *     while (true) {
 *         context.step();
 *     }
 * } catch (final StepLimitExceeded exceeded) {
 *     return exceeded.kind() + " after " + context.stepsUsed() + " steps";
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Checks and poisoning</h2>
 * Step, cancellation, interruption and deadline checks share a fuel window. With window {@code W}, an external
 * cancellation request is observed after at most {@code W} further single-step charges; {@link #checkpoint()} performs
 * a check immediately and should precede blocking host work. A linked budget is billed at slow paths, during
 * {@link #settle()}, and when poisoning folds the accepted partial window. A rejected bill can follow up to one window
 * of otherwise unbilled work. Allocation and output charges do not poll.
 *
 * <p>The first evaluation abort poisons the context permanently. Poisoning bills the accepted partial window without
 * replacing that abort when the linked budget rejects the bill. Every later work operation rethrows the same instance;
 * argument validation still takes precedence. Cleanup operations, settlement and inspection remain usable. A context is
 * not reusable for another evaluation.
 *
 * <h2>Debug hooks</h2>
 * Experimental {@link ExecutionHooks} installed through {@link Builder#hooks(ExecutionHooks)} observe statements, calls
 * and aborts synchronously on the evaluating thread. Statement mode makes every charge take the slow path while active.
 * A callback runs inside the context operation that raised its event, and any throwable from it propagates after the
 * operation restores a consistent state. Execution without hooks retains the ordinary hot paths.
 *
 * <h2>Native stack</h2>
 * The shadow stack bounds guest calls but cannot bound Java recursion when the context runs directly on a caller's
 * thread. A recursive interpreter needs a thread with sufficient native stack for its configured guest depth.
 *
 * <h2>Thread safety</h2>
 * A context is confined to the evaluating thread except that {@link #cancel()} is thread-safe and non-blocking. An
 * {@link Evaluator} may additionally request a deadline or interruption stop and arm the experimental heap guard before
 * guest code starts. A context may move to another thread across a happens-before edge after its former owner stops
 * using it. No thread-local state is used. Immutable accessors do not make concurrent evaluation safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExecutionLimits
 * @see EvaluationAbort
 */
public final class ExecutionContext {

    /**
     * Indicates that no evaluator-originated stop has been requested.
     */
    static final int STOP_NONE = 0;

    /**
     * Requests a deadline abort at the next slow path.
     */
    static final int STOP_DEADLINE = 1;

    /**
     * Requests interruption cancellation at the next slow path.
     */
    static final int STOP_INTERRUPTED = 2;

    static {
        ContextAccess.install(new LazyAccessor());
    }

    /**
     * Largest signed nanosecond duration used to saturate deadline conversion.
     */
    @NotNull
    private static final Duration MAX_NANOS = Duration.ofNanos(Long.MAX_VALUE);

    /**
     * Complete limits selected at construction.
     */
    @NotNull
    private final ExecutionLimits limits;

    /**
     * Explicit host authorities visible to the evaluation.
     */
    @NotNull
    private final CapabilitySet capabilities;

    /**
     * Display name used for the outermost guest frame.
     */
    @NotNull
    private final String rootName;

    /**
     * Effective cancellation token including a linked budget token.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Optional shared core budget billed at slow paths, settlement and poisoning.
     */
    @Nullable
    private final Budget budget;

    /**
     * Optional experimental callbacks retained from the builder snapshot.
     */
    @Nullable
    private final ExecutionHooks hooks;

    /**
     * Whether the most recent statement-mode query requested zero-size fuel windows.
     */
    private boolean statementMode;

    /**
     * Prevents event callbacks from recursively raising events on the same context.
     */
    private boolean hookActive;

    /**
     * Monotonic nanosecond supplier used for elapsed time and deadlines.
     */
    @NotNull
    private final LongSupplier clock;

    /**
     * Maximum number of charges between slow-path checks.
     */
    private final int window;

    /**
     * Whether the context has no finite own step limit.
     */
    private final boolean unlimitedSteps;

    /**
     * Clock value read when the context was built.
     */
    private final long startNanos;

    /**
     * Effective elapsed deadline length in nanoseconds.
     */
    private final long deadlineNanos;

    /**
     * Whether {@link #deadlineNanos} represents a real deadline.
     */
    private final boolean hasDeadline;

    /**
     * Charges remaining in the current fuel window, or {@code -1} after poisoning.
     */
    private long fuel;

    /**
     * Original size of the current fuel window, or {@code -1} after poisoning.
     */
    private long granted;

    /**
     * Finite own steps not yet folded or charged from the current window.
     */
    private long stepsLeft;

    /**
     * Accepted steps folded out of finished or settled windows.
     */
    private long accounted;

    /**
     * Folded accepted steps not yet billed to the linked budget.
     */
    private long unbilled;

    /**
     * Accepted language-defined allocation units.
     */
    private long allocationUsed;

    /**
     * Accepted output characters.
     */
    private long outputUsed;

    /**
     * Shadow-stack call sites, retaining used slots after unwind.
     */
    @NotNull
    private GuestCallSite[] sites;

    /**
     * Number of currently active guest calls.
     */
    private int depth;

    /**
     * Current shadow-stack capacity, set to zero after poisoning.
     */
    private int callCapacity;

    /**
     * Current innermost statement or resumed call-site location.
     */
    @Nullable
    private Span currentSpan;

    /**
     * Innermost thunk being forced, typed opaquely to keep the base runtime independent of the lazy package.
     */
    @Nullable
    private Object forcingThunk;

    /**
     * Private monitor that serializes first-wins evaluator stop requests.
     */
    @NotNull
    private final Object stopLock = new Object();

    /**
     * Cross-thread cancellation request polled on the evaluating thread.
     */
    private volatile boolean cancelRequested;

    /**
     * First evaluator-originated stop request, or {@link #STOP_NONE}.
     */
    private volatile int stopRequest;

    /**
     * Evaluating-thread allocation meter armed before guest code starts.
     */
    @Nullable
    private LongSupplier heapMeter;

    /**
     * Cumulative allocated bytes measured when the heap guard was armed.
     */
    private long heapBaseline;

    /**
     * Positive number of measured heap bytes allowed after arming.
     */
    private long heapLimit;

    /**
     * First abort, whose presence permanently poisons the context.
     */
    @Nullable
    private EvaluationAbort abort;

    /**
     * Creates independent mutable state from fully resolved builder values.
     *
     * @param limits complete execution limits
     * @param capabilities explicit host authorities
     * @param rootName outermost frame name
     * @param cancellation effective cancellation token
     * @param budget optional linked budget
     * @param hooks optional debug hooks, or {@code null}
     * @param clock monotonic nanosecond supplier
     * @param startNanos clock value at construction
     * @param deadlineNanos effective elapsed deadline length
     * @param hasDeadline whether the effective deadline is finite
     */
    private ExecutionContext(@NotNull final ExecutionLimits limits,
            @NotNull final CapabilitySet capabilities,
            @NotNull final String rootName,
            @NotNull final Cancellation cancellation,
            @Nullable final Budget budget,
            @Nullable final ExecutionHooks hooks,
            @NotNull final LongSupplier clock,
            final long startNanos,
            final long deadlineNanos,
            final boolean hasDeadline) {
        this.limits = limits;
        this.capabilities = capabilities;
        this.rootName = rootName;
        this.cancellation = cancellation;
        this.budget = budget;
        this.hooks = hooks;
        this.clock = clock;
        this.window = limits.checkWindow();
        this.unlimitedSteps = limits.maxSteps() == Long.MAX_VALUE;
        this.startNanos = startNanos;
        this.deadlineNanos = deadlineNanos;
        this.hasDeadline = hasDeadline;
        this.stepsLeft = limits.maxSteps();
        this.granted = this.unlimitedSteps ? this.window : Math.min(this.window, this.stepsLeft);
        this.fuel = this.granted;
        this.statementMode = hooks != null && hooks.wantsStatements();
        if (this.statementMode) {
            this.granted = 0L;
            this.fuel = 0L;
        }
        this.callCapacity = Math.min(16, limits.maxCallDepth());
        this.sites = new GuestCallSite[this.callCapacity];
    }

    /**
     * Creates a context using {@link ExecutionLimits#DEFAULTS}, no capabilities, no cancellation or linked budget, root
     * name {@code <main>} and the system nanosecond clock.
     *
     * @return a new independent context
     * @throws RuntimeException if the system clock fails while the start time is read
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static ExecutionContext create() {
        return builder().build();
    }

    /**
     * Creates a builder carrying the documented defaults.
     *
     * @return a new reusable builder
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Charges one guest work step and performs periodic checks when its fuel window is empty.
     *
     * @throws StepLimitExceeded if the charge crosses its own step limit or a slow path rejects a linked-budget bill
     * @throws EvaluationCancelled if a slow path observes cancellation or interruption
     * @throws DeadlineExceeded if a slow path observes the effective deadline
     * @throws EvaluationAbort if the context was already poisoned by any abort
     * @throws RuntimeException if the configured clock or an installed hook callback fails
     */
    public void step() {
        if (--this.fuel < 0L) {
            this.refill(1L);
        }
    }

    /**
     * Charges a non-negative number of guest work steps as one operation.
     *
     * <p>On a healthy context, a zero charge neither crosses a step limit nor reaches the slow path, including when the
     * fuel window is empty; use {@link #checkpoint()} to poll immediately. A rejected charge is not counted. Argument
     * validation takes precedence over an existing abort.
     *
     * @param cost the number of steps to charge
     * @throws IllegalArgumentException if {@code cost} is negative
     * @throws StepLimitExceeded if the charge crosses its own step limit or a slow path rejects a linked-budget bill
     * @throws EvaluationCancelled if a slow path observes cancellation or interruption
     * @throws DeadlineExceeded if a slow path observes the effective deadline
     * @throws EvaluationAbort if the context was already poisoned by any abort
     * @throws RuntimeException if the configured clock or an installed hook callback fails
     */
    public void step(@Range(from = 0, to = Long.MAX_VALUE) final long cost) {
        if (cost < 0L) {
            throw negativeCost(cost);
        }
        if ((this.fuel -= cost) < 0L) {
            this.refill(cost);
        }
    }

    /**
     * Records the current guest statement location and charges one step.
     *
     * <p>The location update happens before a possible abort, so the resulting diagnostic points at the attempted
     * statement. Argument validation takes precedence over an existing abort. With installed hooks in statement mode,
     * {@link ExecutionHooks#onStatement(ExecutionContext, Span)} runs after the charge is accepted.
     *
     * @param span the current statement location
     * @throws NullPointerException if {@code span} is {@code null}
     * @throws StepLimitExceeded if the charge crosses its own step limit or a slow path rejects a linked-budget bill
     * @throws EvaluationCancelled if a slow path observes cancellation or interruption
     * @throws DeadlineExceeded if a slow path observes the effective deadline
     * @throws EvaluationAbort if the context was already poisoned by any abort
     * @throws RuntimeException if the configured clock or an installed hook callback fails
     */
    public void statement(@NotNull final Span span) {
        Objects.requireNonNull(span, "span");
        this.currentSpan = span;
        if (--this.fuel < 0L) {
            this.statementSlow();
        }
    }

    /**
     * Completes a statement slow path and emits its event after the charge succeeds.
     *
     * @throws EvaluationAbort if a slow-path check aborts
     * @throws RuntimeException if the configured clock or hook fails
     */
    private void statementSlow() {
        this.refill(1L);
        if (this.statementMode && !this.hookActive) {
            this.fireStatement();
        }
    }

    /**
     * Invokes the statement callback under the per-context re-entrancy guard.
     *
     * @throws RuntimeException if the callback fails
     */
    private void fireStatement() {
        this.hookActive = true;
        try {
            Objects.requireNonNull(this.hooks).onStatement(this, Objects.requireNonNull(this.currentSpan));
        } finally {
            this.hookActive = false;
        }
    }

    /**
     * Pushes one successfully entered guest call onto the shadow stack.
     *
     * <p>Exactly {@link ExecutionLimits#maxCallDepth()} calls may be active. The next call is rejected without changing
     * depth, and its own call-site span becomes the diagnostic's innermost location when known. A successful enter
     * clears the current location until the callee records a statement. An installed enter hook runs after the push; if
     * it fails, the depth, overwritten stack slot and prior location are restored before the failure propagates.
     *
     * @param site the reusable compiled call-site descriptor
     * @throws NullPointerException if {@code site} is {@code null}
     * @throws CallDepthExceeded if the call would exceed the configured active depth
     * @throws EvaluationAbort if the context was already poisoned
     * @throws RuntimeException if an installed hook callback fails
     */
    public void enterCall(@NotNull final GuestCallSite site) {
        Objects.requireNonNull(site, "site");
        if (this.depth >= this.callCapacity) {
            this.growOrAbort(site);
        }
        if (this.hooks != null) {
            this.enterCallHooked(site);
            return;
        }
        this.sites[this.depth++] = site;
        this.currentSpan = null;
    }

    /**
     * Pushes a call and reports it, restoring all stack state if the callback fails.
     *
     * @param site non-null site already accepted by the depth check
     * @throws RuntimeException if the callback fails
     */
    private void enterCallHooked(@NotNull final GuestCallSite site) {
        final int previousDepth = this.depth;
        final Span previousSpan = this.currentSpan;
        final GuestCallSite previousSlot = this.sites[previousDepth];
        this.sites[this.depth++] = site;
        this.currentSpan = null;
        if (this.hookActive) {
            return;
        }
        this.hookActive = true;
        boolean entered = false;
        try {
            Objects.requireNonNull(this.hooks).onCallEnter(this, site);
            entered = true;
        } finally {
            this.hookActive = false;
            if (!entered) {
                this.depth = previousDepth;
                this.sites[previousDepth] = previousSlot;
                this.currentSpan = previousSpan;
            }
        }
    }

    /**
     * Leaves the innermost successfully entered guest call.
     *
     * <p>The current location becomes the call expression at which the caller resumes. Cleanup remains available after
     * an abort. The context attempts an installed exit hook before the pop while the exiting frame is still innermost.
     * The frame is popped even if that callback fails; a failed callback is not retried or replaced by a later event.
     *
     * @throws IllegalStateException if no guest call is active
     * @throws RuntimeException if an installed hook callback fails
     */
    public void exitCall() {
        if (this.hooks != null) {
            this.exitCallHooked();
            return;
        }
        if (this.depth == 0) {
            throw new IllegalStateException("no guest call is active");
        }
        this.depth--;
        this.currentSpan = this.sites[this.depth].span();
    }

    /**
     * Reports and pops the innermost call while guaranteeing cleanup after callback failure.
     *
     * @throws IllegalStateException if no guest call is active
     * @throws RuntimeException if the callback fails
     */
    private void exitCallHooked() {
        if (this.depth == 0) {
            throw new IllegalStateException("no guest call is active");
        }
        if (this.hookActive) {
            this.depth--;
            this.currentSpan = this.sites[this.depth].span();
            return;
        }
        final int exitingDepth = this.depth;
        final GuestCallSite exitingSite = this.sites[exitingDepth - 1];
        this.hookActive = true;
        try {
            Objects.requireNonNull(this.hooks).onCallExit(this, exitingSite);
        } finally {
            this.hookActive = false;
            this.depth = exitingDepth - 1;
            this.currentSpan = exitingSite.span();
        }
    }

    /**
     * Charges language-defined allocation units before the guest allocation is performed.
     *
     * <p>The operation neither consumes a step nor polls cancellation or the deadline. An unlimited dimension saturates
     * its counter at {@link Long#MAX_VALUE}. Argument validation takes precedence over an existing abort.
     *
     * @param units the number of language-defined units to charge
     * @throws IllegalArgumentException if {@code units} is negative
     * @throws AllocationLimitExceeded if the charge would cross the finite allocation limit
     * @throws EvaluationAbort if the context was already poisoned
     * @throws RuntimeException if an installed abort hook fails
     */
    public void allocate(@Range(from = 0, to = Long.MAX_VALUE) final long units) {
        if (units < 0L) {
            throw new IllegalArgumentException("units must not be negative: " + units);
        }
        if (this.abort != null) {
            throw this.rethrowAbort();
        }
        final long limit = this.limits.maxAllocationUnits();
        if (limit != Long.MAX_VALUE && units > limit - this.allocationUsed) {
            throw this.poison(new AllocationLimitExceeded(
                    limit, units, AllocationUnit.UNITS, this.trace(this.currentSpan)));
        }
        this.allocationUsed = satAdd(this.allocationUsed, units);
    }

    /**
     * Charges guest output characters before publishing them.
     *
     * <p>The operation neither consumes a step nor polls cancellation or the deadline. An unlimited dimension saturates
     * its counter at {@link Long#MAX_VALUE}. Argument validation takes precedence over an existing abort.
     *
     * @param chars the number of UTF-16 output characters to charge
     * @throws IllegalArgumentException if {@code chars} is negative
     * @throws OutputLimitExceeded if the charge would cross the finite output limit
     * @throws EvaluationAbort if the context was already poisoned
     * @throws RuntimeException if an installed abort hook fails
     */
    public void output(@Range(from = 0, to = Long.MAX_VALUE) final long chars) {
        if (chars < 0L) {
            throw new IllegalArgumentException("chars must not be negative: " + chars);
        }
        if (this.abort != null) {
            throw this.rethrowAbort();
        }
        final long limit = this.limits.maxOutputChars();
        if (limit != Long.MAX_VALUE && chars > limit - this.outputUsed) {
            throw this.poison(new OutputLimitExceeded(limit, chars, this.trace(this.currentSpan)));
        }
        this.outputUsed = satAdd(this.outputUsed, chars);
    }

    /**
     * Folds the current step window, bills a linked budget and immediately polls external controls.
     *
     * <p>Callers use a checkpoint before blocking host work. A healthy call opens a fresh window without adding a step.
     *
     * @throws StepLimitExceeded if a linked budget rejects the accumulated charge
     * @throws EvaluationCancelled if cancellation or interruption is observed
     * @throws DeadlineExceeded if the effective deadline is observed
     * @throws EvaluationAbort if the context was already poisoned
     * @throws RuntimeException if the configured clock or an installed hook callback fails
     */
    public void checkpoint() {
        this.refill(0L);
    }

    /**
     * Requests cancellation for observation by the evaluating thread at its next slow path.
     *
     * <p>The request is idempotent and remains set permanently. With a window of {@code W}, at most {@code W} later
     * single-step charges can succeed; {@link #checkpoint()} observes it immediately. An {@link Evaluator} can also
     * stop a context for its effective deadline or because the caller waiting for the evaluation was interrupted.
     */
    @NonBlocking
    public void cancel() {
        this.cancelRequested = true;
    }

    /**
     * Records the first evaluator-originated stop for observation at a slow path.
     *
     * @param reason {@link #STOP_DEADLINE} or {@link #STOP_INTERRUPTED}
     * @throws IllegalArgumentException if {@code reason} is not a supported stop request
     */
    void requestStop(final int reason) {
        if (reason != STOP_DEADLINE && reason != STOP_INTERRUPTED) {
            throw new IllegalArgumentException("unknown execution stop reason: " + reason);
        }
        synchronized (this.stopLock) {
            if (this.stopRequest == STOP_NONE) {
                this.stopRequest = reason;
            }
        }
    }

    /**
     * Arms heap-allocation measurement relative to the meter's current value.
     *
     * <p>The owner thread calls the meter while no guest code is running. A meter returning a negative value during a
     * later check causes that check to be skipped because the target thread has ended or cannot be measured.
     *
     * @param meter cumulative allocated-byte supplier for the evaluating thread
     * @param limitBytes positive number of bytes allowed after arming
     * @throws NullPointerException if {@code meter} is {@code null}
     * @throws IllegalArgumentException if {@code limitBytes} is less than one
     * @throws IllegalStateException if a heap guard is already armed
     */
    void armHeapGuard(@NotNull final LongSupplier meter,
            @Range(from = 1, to = Long.MAX_VALUE) final long limitBytes) {
        Objects.requireNonNull(meter, "meter");
        if (limitBytes < 1L) {
            throw new IllegalArgumentException("limitBytes must be positive: " + limitBytes);
        }
        if (this.heapMeter != null) {
            throw new IllegalStateException("heap guard is already armed");
        }
        this.heapBaseline = meter.getAsLong();
        this.heapLimit = limitBytes;
        this.heapMeter = meter;
    }

    /**
     * Records native-stack exhaustion unless an earlier abort already poisoned the context.
     *
     * <p>The recorded depth is the larger of the active depth and the retained shadow-stack high-water mark because
     * guest-call cleanup may unwind the active counter before a native overflow reaches its boundary.
     *
     * @return the sticky earlier abort or a new native-stack depth abort
     * @throws RuntimeException if an installed abort hook fails
     */
    @NotNull
    EvaluationAbort poisonNativeStack() {
        if (this.abort != null) {
            return this.abort;
        }
        final int reached = Math.max(this.depth, this.maxDepthReached());
        return this.poison(new CallDepthExceeded(
                this.limits.maxCallDepth(), reached, true, this.trace(this.currentSpan)));
    }

    /**
     * Returns the clock value captured when the effective deadline started.
     *
     * @return the context construction time in the configured clock's units
     */
    long startNanos() {
        return this.startNanos;
    }

    /**
     * Reports whether an effective finite deadline exists.
     *
     * @return {@code true} when deadline checks are active
     */
    boolean hasDeadline() {
        return this.hasDeadline;
    }

    /**
     * Returns the effective elapsed deadline length.
     *
     * @return the positive finite deadline in nanoseconds, or {@link Long#MAX_VALUE} when absent
     */
    long deadlineNanos() {
        return this.deadlineNanos;
    }

    /**
     * Returns a mark representing the current shadow-stack depth.
     *
     * @return the non-negative active call count
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int depthMark() {
        return this.depth;
    }

    /**
     * Unwinds successful guest calls down to a mark returned by {@link #depthMark()}.
     *
     * <p>A smaller mark resumes at the call site stored in the first removed frame. An equal mark changes nothing. The
     * operation remains available after an abort. Installed exit hooks run before each removed frame is popped,
     * innermost first. If one fails, all remaining frames down to the mark are removed without further callbacks before
     * the failure propagates.
     *
     * @param mark the target depth in {@code [0, depth()]}
     * @throws IllegalArgumentException if {@code mark} is negative or greater than the current depth
     * @throws RuntimeException if an installed hook callback fails
     */
    public void unwindTo(@Range(from = 0, to = Integer.MAX_VALUE) final int mark) {
        if (mark < 0 || mark > this.depth) {
            throw new IllegalArgumentException(
                    "mark must be in [0, depth]: " + mark + (mark < 0 ? "" : " > " + this.depth));
        }
        if (mark < this.depth && this.hooks != null && !this.hookActive) {
            final Span resumedSpan = this.sites[mark].span();
            while (this.depth > mark) {
                final int exitingDepth = this.depth;
                final GuestCallSite exitingSite = this.sites[exitingDepth - 1];
                this.hookActive = true;
                boolean completed = false;
                try {
                    this.hooks.onCallExit(this, exitingSite);
                    completed = true;
                } finally {
                    this.hookActive = false;
                    if (completed) {
                        this.depth = exitingDepth - 1;
                        this.currentSpan = exitingSite.span();
                    } else {
                        this.depth = mark;
                        this.currentSpan = resumedSpan;
                    }
                }
            }
            return;
        }
        if (mark < this.depth) {
            this.currentSpan = this.sites[mark].span();
            this.depth = mark;
        }
    }

    /**
     * Folds accepted steps and bills them to a linked budget when an evaluation ends.
     *
     * <p>The call is idempotent until another step is accepted. A rejected final budget bill marks that budget
     * exhausted but never aborts or poisons the context. Settlement after an abort is a no-op.
     */
    public void settle() {
        if (this.abort != null) {
            return;
        }
        final long used = this.granted - this.fuel;
        this.accounted = satAdd(this.accounted, used);
        if (this.budget != null) {
            this.unbilled = satAdd(this.unbilled, used);
        }
        if (!this.unlimitedSteps) {
            this.stepsLeft -= used;
        }
        this.granted = this.fuel;
        if (this.budget != null && this.unbilled > 0L) {
            final long bill = this.unbilled;
            this.unbilled = 0L;
            if (!this.budget.tryChargeSteps(bill)) {
                this.budget.exhaust(BudgetDimension.STEPS);
            }
        }
    }

    /**
     * Returns the immutable capability set visible to the evaluation.
     *
     * @return the builder-selected set
     */
    @NotNull
    @Contract(pure = true)
    public CapabilitySet capabilities() {
        return this.capabilities;
    }

    /**
     * Returns the complete immutable execution limits.
     *
     * @return the builder-selected limits
     */
    @NotNull
    @Contract(pure = true)
    public ExecutionLimits limits() {
        return this.limits;
    }

    /**
     * Returns the display name of the outermost guest frame.
     *
     * @return the configured root name, including an empty name
     */
    @NotNull
    @Contract(pure = true)
    public String rootName() {
        return this.rootName;
    }

    /**
     * Returns the number of active guest calls.
     *
     * @return the current shadow-stack depth
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int depth() {
        return this.depth;
    }

    /**
     * Returns the exact number of accepted guest work steps.
     *
     * <p>The value is exact inside a fuel window without requiring {@link #settle()} and saturates at
     * {@link Long#MAX_VALUE} for unlimited execution.
     *
     * @return the accepted step count
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Long.MAX_VALUE) long stepsUsed() {
        return satAdd(this.accounted, this.granted - this.fuel);
    }

    /**
     * Returns unused own step capacity.
     *
     * @return {@link Long#MAX_VALUE} for unlimited execution, otherwise the exact finite remainder
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Long.MAX_VALUE) long remainingSteps() {
        if (this.unlimitedSteps) {
            return Long.MAX_VALUE;
        }
        return this.stepsLeft - (this.granted - this.fuel);
    }

    /**
     * Returns accepted language-defined allocation units.
     *
     * @return the saturating non-negative allocation count
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Long.MAX_VALUE) long allocationUnitsUsed() {
        return this.allocationUsed;
    }

    /**
     * Returns accepted output characters.
     *
     * @return the saturating non-negative output count
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Long.MAX_VALUE) long outputCharsUsed() {
        return this.outputUsed;
    }

    /**
     * Returns the current innermost guest location.
     *
     * @return the last statement or resumed call site, or {@code null} before either is known
     */
    @Nullable
    @Contract(pure = true)
    public Span currentLocation() {
        return this.currentSpan;
    }

    /**
     * Returns the first abort that permanently poisoned the context.
     *
     * @return the sticky abort instance, or {@code null} while healthy
     */
    @Nullable
    @Contract(pure = true)
    public EvaluationAbort abort() {
        return this.abort;
    }

    /**
     * Returns the opaque innermost thunk currently being forced.
     *
     * @return the forcing thunk, or {@code null} when no thunk is active
     */
    @Nullable
    @Contract(pure = true)
    Object forcingThunk() {
        return this.forcingThunk;
    }

    /**
     * Replaces the opaque innermost forcing-thunk link during a nested force.
     *
     * @param thunk the forcing thunk, or {@code null} to clear the link
     */
    void forcingThunk(@Nullable final Object thunk) {
        this.forcingThunk = thunk;
    }

    /**
     * Creates and records a cycle abort with a trace at the current guest location.
     *
     * @param chain the non-empty outermost-first dependency cycle
     * @return the newly recorded sticky abort
     * @throws NullPointerException if {@code chain} or one of its elements is {@code null}
     * @throws IllegalArgumentException if {@code chain} is empty
     * @throws EvaluationAbort if the context is already poisoned
     * @throws RuntimeException if an installed abort hook fails
     */
    @NotNull
    ThunkCycleDetected cycle(@NotNull final List<GuestFrame> chain) {
        if (this.abort != null) {
            throw this.rethrowAbort();
        }
        return this.poison(new ThunkCycleDetected(chain, this.trace(this.currentSpan)));
    }

    /**
     * Captures a bounded innermost-first guest stack trace at the current location.
     *
     * @return a new immutable trace retaining at most 1,024 frames
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public GuestStackTrace captureStackTrace() {
        return this.trace(this.currentSpan);
    }

    /**
     * Captures current counters, maximum reached depth and elapsed time.
     *
     * <p>The configured clock is read once. A clock value earlier than the build value produces zero elapsed time.
     *
     * @return a new immutable statistics snapshot
     * @throws RuntimeException if the configured clock fails
     */
    @NotNull
    @Contract(value = "-> new")
    public EvaluationStats stats() {
        final long elapsed = Math.max(0L, this.clock.getAsLong() - this.startNanos);
        return new EvaluationStats(this.stepsUsed(), this.maxDepthReached(), this.allocationUsed, this.outputUsed,
                Duration.ofNanos(elapsed));
    }

    /**
     * Returns a bounded summary of step use, active depth and poison state.
     *
     * @return the stable context summary
     */
    @NotNull
    @Override
    public String toString() {
        return "ExecutionContext[steps=" + this.stepsUsed() + '/' + this.limits.maxSteps()
                + ", depth=" + this.depth
                + ", aborted=" + (this.abort == null ? "none" : this.abort.kind()) + ']';
    }

    /**
     * Handles a charge that reached the periodic-check slow path.
     *
     * @param charge the non-negative charge already subtracted from fuel
     * @throws EvaluationAbort for the first observed failure or a prior poison
     * @throws RuntimeException if the configured clock or a hook query fails
     */
    private void refill(final long charge) {
        if (this.abort != null) {
            throw this.rethrowAbort();
        }

        final long before = this.fuel + charge;
        final long used = this.granted - before;
        this.accounted = satAdd(this.accounted, used);
        if (this.budget != null) {
            this.unbilled = satAdd(this.unbilled, used);
        }
        if (!this.unlimitedSteps) {
            this.stepsLeft -= used;
        }
        this.fuel = 0L;
        this.granted = 0L;

        if (!this.unlimitedSteps && charge > this.stepsLeft) {
            throw this.poison(new StepLimitExceeded(
                    this.limits.maxSteps(), false, this.trace(this.currentSpan)));
        }
        if (this.budget != null) {
            final long bill = satAdd(this.unbilled, charge);
            this.unbilled = 0L;
            if (!this.budget.tryChargeSteps(bill)) {
                this.budget.exhaust(BudgetDimension.STEPS);
                throw this.poison(new StepLimitExceeded(
                        this.budget.limits().maxSteps(), true, this.trace(this.currentSpan)));
            }
        }

        this.accounted = satAdd(this.accounted, charge);
        if (!this.unlimitedSteps) {
            this.stepsLeft -= charge;
        }

        if (this.cancelRequested) {
            throw this.poison(new EvaluationCancelled(false, false, this.trace(this.currentSpan)));
        }
        if (this.cancellation.isCancelled()) {
            throw this.poison(new EvaluationCancelled(false, true, this.trace(this.currentSpan)));
        }
        final int stop = this.stopRequest;
        if (stop == STOP_DEADLINE) {
            throw this.poison(new DeadlineExceeded(
                    Duration.ofNanos(this.deadlineNanos), this.trace(this.currentSpan)));
        }
        if (stop == STOP_INTERRUPTED) {
            throw this.poison(new EvaluationCancelled(true, false, this.trace(this.currentSpan)));
        }
        if (Thread.currentThread().isInterrupted()) {
            throw this.poison(new EvaluationCancelled(true, false, this.trace(this.currentSpan)));
        }
        if (this.hasDeadline && this.clock.getAsLong() - this.startNanos >= this.deadlineNanos) {
            throw this.poison(new DeadlineExceeded(
                    Duration.ofNanos(this.deadlineNanos), this.trace(this.currentSpan)));
        }
        if (this.heapMeter != null) {
            final long now = this.heapMeter.getAsLong();
            if (now >= 0L) {
                final long usedHeap = now - this.heapBaseline;
                if (usedHeap > this.heapLimit) {
                    throw this.poison(new AllocationLimitExceeded(
                            this.heapLimit,
                            usedHeap,
                            AllocationUnit.HEAP_BYTES,
                            this.trace(this.currentSpan)));
                }
            }
        }

        final boolean statements = this.hooks != null && this.hooks.wantsStatements();
        this.statementMode = statements;
        this.granted = statements
                ? 0L : (this.unlimitedSteps ? this.window : Math.min(this.window, this.stepsLeft));
        this.fuel = this.granted;
    }

    /**
     * Grows the shadow stack or creates the sticky depth abort for a rejected call.
     *
     * @param site the rejected or next accepted call site
     * @throws EvaluationAbort if the context is poisoned or the configured depth is reached
     */
    private void growOrAbort(@NotNull final GuestCallSite site) {
        if (this.abort != null) {
            throw this.rethrowAbort();
        }
        final int maximum = this.limits.maxCallDepth();
        if (this.depth >= maximum) {
            final Span rejectedLocation = site.span() == null ? this.currentSpan : site.span();
            throw this.poison(new CallDepthExceeded(
                    maximum, this.depth, false, this.trace(rejectedLocation)));
        }
        final int newCapacity = Math.min(this.callCapacity * 2, maximum);
        this.sites = Arrays.copyOf(this.sites, newCapacity);
        this.callCapacity = newCapacity;
    }

    /**
     * Captures bounded frames using the supplied innermost location.
     *
     * @param frame0Location location for the innermost frame, or {@code null} when unknown
     * @return the immutable trace snapshot
     */
    @NotNull
    private GuestStackTrace trace(@Nullable final Span frame0Location) {
        final int logicalFrames = this.depth + 1;
        final int keptFrames = Math.min(logicalFrames, GuestStackTrace.MAX_FRAMES);
        final List<GuestFrame> frames = new ArrayList<>(keptFrames);
        if (logicalFrames <= GuestStackTrace.MAX_FRAMES) {
            for (int index = 0; index < logicalFrames; index++) {
                frames.add(this.frame(index, frame0Location));
            }
            return GuestStackTrace.of(frames, 0);
        }
        final int half = GuestStackTrace.MAX_FRAMES / 2;
        for (int index = 0; index < half; index++) {
            frames.add(this.frame(index, frame0Location));
        }
        for (int index = logicalFrames - half; index < logicalFrames; index++) {
            frames.add(this.frame(index, frame0Location));
        }
        return GuestStackTrace.of(frames, logicalFrames - GuestStackTrace.MAX_FRAMES);
    }

    /**
     * Materializes one logical innermost-first frame from the shadow stack.
     *
     * @param index logical frame index in {@code [0, depth]}
     * @param frame0Location innermost location supplied by the caller
     * @return the immutable guest frame
     */
    @NotNull
    private GuestFrame frame(final int index, @Nullable final Span frame0Location) {
        if (index < this.depth) {
            final String name = this.sites[this.depth - 1 - index].calleeName();
            final Span location = index == 0 ? frame0Location : this.sites[this.depth - index].span();
            return new GuestFrame(name, location);
        }
        final Span location = this.depth == 0 ? frame0Location : this.sites[0].span();
        return new GuestFrame(this.rootName, location);
    }

    /**
     * Folds accepted window steps, records the first abort and disables every future work fast path.
     *
     * <p>A linked budget is offered the final accepted partial window without replacing the abort that already won. A
     * rejected bill records shared step exhaustion without applying that final window to the budget.
     *
     * @param <A> concrete abort type retained for the throw expression
     * @param failure the newly created abort
     * @return the same abort instance
     * @throws RuntimeException if an installed abort hook fails
     */
    @NotNull
    private <A extends EvaluationAbort> A poison(@NotNull final A failure) {
        if (this.granted >= 0L && this.fuel >= 0L) {
            final long used = this.granted - this.fuel;
            this.accounted = satAdd(this.accounted, used);
            if (!this.unlimitedSteps) {
                this.stepsLeft -= used;
            }
            if (this.budget != null) {
                final long bill = satAdd(this.unbilled, used);
                this.unbilled = 0L;
                if (bill > 0L && !this.budget.tryChargeSteps(bill)) {
                    this.budget.exhaust(BudgetDimension.STEPS);
                }
            }
        }
        this.abort = failure;
        this.fuel = -1L;
        this.granted = -1L;
        this.callCapacity = 0;
        if (this.hooks != null && !this.hookActive) {
            this.fireAbort(failure);
        }
        return failure;
    }

    /**
     * Invokes the first-abort callback after all poison state is visible.
     *
     * @param failure newly retained sticky abort
     * @throws RuntimeException if the callback fails
     */
    private void fireAbort(@NotNull final EvaluationAbort failure) {
        this.hookActive = true;
        try {
            Objects.requireNonNull(this.hooks).onAbort(this, failure);
        } finally {
            this.hookActive = false;
        }
    }

    /**
     * Resets poisoned fuel before returning the sticky abort to a throw expression.
     *
     * @return the original sticky abort instance
     * @throws IllegalStateException if called on a healthy context
     */
    @NotNull
    private EvaluationAbort rethrowAbort() {
        this.fuel = -1L;
        this.granted = -1L;
        if (this.abort == null) {
            throw new IllegalStateException("execution context is not aborted");
        }
        return this.abort;
    }

    /**
     * Finds the deepest stack slot ever written using the retained non-null prefix.
     *
     * @return the greatest active depth reached by the context
     */
    private int maxDepthReached() {
        int low = 0;
        int high = this.sites.length;
        while (low < high) {
            final int middle = low + (high - low) / 2;
            if (this.sites[middle] == null) {
                high = middle;
            } else {
                low = middle + 1;
            }
        }
        return low;
    }

    /**
     * Creates the stable exception for a negative bulk step charge outside the bytecode-sized hot body.
     *
     * @param cost the rejected negative cost
     * @return the new actionable exception
     */
    @NotNull
    private static IllegalArgumentException negativeCost(final long cost) {
        return new IllegalArgumentException("cost must not be negative: " + cost);
    }

    /**
     * Adds two non-negative counters with saturation.
     *
     * @param first the first non-negative value
     * @param second the second non-negative value
     * @return the exact sum or {@link Long#MAX_VALUE} after overflow
     */
    private static long satAdd(final long first, final long second) {
        final long result = first + second;
        return result < 0L ? Long.MAX_VALUE : result;
    }

    /**
     * Converts any positive duration to nanoseconds with saturation.
     *
     * @param duration the positive deadline duration
     * @return the exact nanoseconds or {@link Long#MAX_VALUE} when the duration is too large
     */
    private static long saturatedNanos(@NotNull final Duration duration) {
        return duration.compareTo(MAX_NANOS) >= 0 ? Long.MAX_VALUE : duration.toNanos();
    }

    /**
     * Exposes lazy-forcing state and cycle construction to the internal package bridge.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class LazyAccessor implements ContextAccess.Accessor {

        /**
         * Reads the context's opaque innermost forcing link.
         *
         * @param context the execution context
         * @return the forcing object, or {@code null}
         */
        @Nullable
        @Override
        public Object forcing(@NotNull final ExecutionContext context) {
            return context.forcingThunk();
        }

        /**
         * Replaces the context's opaque innermost forcing link.
         *
         * @param context the execution context
         * @param thunk the forcing object, or {@code null}
         */
        @Override
        public void setForcing(@NotNull final ExecutionContext context, @Nullable final Object thunk) {
            context.forcingThunk(thunk);
        }

        /**
         * Delegates cycle construction to the context's package-private poison path.
         *
         * @param context the execution context to poison
         * @param chain the non-empty cycle chain
         * @return the newly recorded cycle abort
         */
        @NotNull
        @Override
        public ThunkCycleDetected cycle(@NotNull final ExecutionContext context,
                                        @NotNull final List<GuestFrame> chain) {
            return context.cycle(chain);
        }
    }

    /**
     * Configures one or more independent execution contexts.
     *
     * <p>Defaults are {@link ExecutionLimits#DEFAULTS}, {@link CapabilitySet#none()}, {@link Cancellation#NONE}, no
     * linked budget, no debug hooks, root name {@code <main>} and {@link System#nanoTime()}. A builder is mutable,
     * reusable and confined to one thread at a time; every build snapshots its fields into an independent context.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see ExecutionContext#builder()
     */
    public static final class Builder {

        /**
         * Limits copied into the next context.
         */
        @NotNull
        private ExecutionLimits limits = ExecutionLimits.DEFAULTS;

        /**
         * Capabilities copied into the next context.
         */
        @NotNull
        private CapabilitySet capabilities = CapabilitySet.none();

        /**
         * Builder cancellation token copied or combined at build time.
         */
        @NotNull
        private Cancellation cancellation = Cancellation.NONE;

        /**
         * Optional debug hooks retained by each context built from the current snapshot.
         */
        @Nullable
        private ExecutionHooks hooks;

        /**
         * Optional linked budget read and retained at build time.
         */
        @Nullable
        private Budget budget;

        /**
         * Root frame name copied into the next context.
         */
        @NotNull
        private String rootName = "<main>";

        /**
         * Nanosecond supplier read at build time and retained by the context.
         */
        @NotNull
        private LongSupplier nanoTime = System::nanoTime;

        /**
         * Creates a builder carrying all documented defaults.
         */
        private Builder() {
        }

        /**
         * Replaces the complete execution limits.
         *
         * @param limits the immutable limits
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
         * Replaces the capabilities visible to guest evaluation.
         *
         * @param capabilities the immutable grant set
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
         * Replaces the cancellation token polled at periodic checks.
         *
         * @param cancellation the thread-safe token
         * @return this builder
         * @throws NullPointerException if {@code cancellation} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder cancellation(@NotNull final Cancellation cancellation) {
            this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
            return this;
        }

        /**
         * Links a core budget whose step pool, cancellation and remaining deadline constrain the evaluation.
         *
         * <p>The budget is billed at fuel-window slow paths, by {@link ExecutionContext#settle()} and when poisoning
         * folds an accepted partial window. A rejected bill marks its sticky step exhaustion and produces a
         * shared-budget {@link StepLimitExceeded}; a poison-time rejection retains the abort that caused poisoning.
         * The budget is confined to the evaluating thread under its own contract.
         *
         * <!-- @formatter:off -->
         * {@snippet lang=java id=sharedBudget :
         * final Budget budget = Budget.create(BudgetLimits.defaults().withMaxSteps(1_000));
         * final ExecutionContext context = ExecutionContext.builder()
         *         .limits(ExecutionLimits.DEFAULTS.withCheckWindow(100))
         *         .budget(budget)
         *         .build();
         * try {
         *     while (true) {
         *         context.step();
         *     }
         * } catch (final StepLimitExceeded exceeded) {
         *     return exceeded.sharedBudget() + " " + Objects.requireNonNull(budget.exhaustion()).dimension();
         * }
         * }
         * <!-- @formatter:on -->
         *
         * @param budget the budget to link, or {@code null} to remove a prior link
         * @return this builder
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder budget(@Nullable final Budget budget) {
            this.budget = budget;
            return this;
        }

        /**
         * Installs experimental callbacks that observe execution in each subsequently built context.
         *
         * <p>The builder retains the supplied reference. Each {@link #build()} snapshots that reference and queries
         * {@link ExecutionHooks#wantsStatements()} once while constructing its new context. Supplying {@code null}
         * removes callbacks configured by an earlier invocation.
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
         * Replaces the outermost guest frame's display name.
         *
         * @param name the root function name, including an empty name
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
         * Replaces the monotonic nanosecond clock used by deadlines and statistics.
         *
         * <p>The supplier is read at every build and every statistics snapshot. A context with a finite effective
         * deadline also reads it at slow-path checks.
         *
         * @param nanoTime the monotonic nanosecond supplier
         * @return this builder
         * @throws NullPointerException if {@code nanoTime} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder clock(@NotNull final LongSupplier nanoTime) {
            this.nanoTime = Objects.requireNonNull(nanoTime, "nanoTime");
            return this;
        }

        /**
         * Builds an independent context and starts its effective deadline.
         *
         * <p>The effective deadline is the earlier of the configured execution duration and the linked budget's
         * remaining duration at this call. The effective cancellation token combines the builder token and budget token
         * by identity.
         *
         * @return a new independent execution context
         * @throws RuntimeException if the clock or linked budget fails while construction reads time, or the installed
         * hooks fail while querying statement mode
         */
        @NotNull
        @Contract(value = "-> new")
        public ExecutionContext build() {
            final long startNanos = this.nanoTime.getAsLong();
            final Duration configuredDeadline = this.limits.deadline();
            final long limitNanos = configuredDeadline == null
                    ? Long.MAX_VALUE : saturatedNanos(configuredDeadline);
            final long budgetNanos = this.budget == null ? Long.MAX_VALUE : this.budget.remainingNanos();
            final long deadlineNanos = Math.min(limitNanos, budgetNanos);
            final boolean hasDeadline = deadlineNanos != Long.MAX_VALUE;
            final Cancellation effectiveCancellation = this.budget == null
                    ? this.cancellation
                    : Cancellation.anyOf(this.cancellation, this.budget.cancellation());
            return new ExecutionContext(
                    this.limits,
                    this.capabilities,
                    this.rootName,
                    effectiveCancellation,
                    this.budget,
                    this.hooks,
                    this.nanoTime,
                    startNanos,
                    deadlineNanos,
                    hasDeadline);
        }
    }
}
