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

package de.splatgames.aether.nodes.control;

import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.time.Duration;
import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * Meters work steps, nesting depth, size and elapsed time for one cooperative operation.
 *
 * <h2>Usage</h2>
 * A loop charges one step before each unit of work and handles the stackless exhaustion signal at its API boundary.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=budgetLoop :
 * final Budget budget = Budget.create(BudgetLimits.defaults().withMaxSteps(1_000));
 * int iterations = 0;
 * try {
 *     while (true) {
 *         budget.step();
 *         iterations++;
 *     }
 * } catch (final BudgetExceededException exceeded) {
 *     return iterations + ": " + exceeded.getMessage();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * The nesting example exits only successful enters, so a failed enter never causes an unmatched exit.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=depthScope :
 * final Budget budget = Budget.create(BudgetLimits.defaults().withMaxDepth(3));
 * int entered = 0;
 * try {
 *     for (int level = 0; level < 5; level++) {
 *         budget.enter();
 *         entered++;
 *     }
 *     return "entered " + entered;
 * } catch (final BudgetExceededException exceeded) {
 *     return exceeded.getMessage();
 * } finally {
 *     for (int index = 0; index < entered; index++) {
 *         budget.exit();
 *     }
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Sharing a step pool</h2>
 * An evaluator that meters work in its own windows can reserve steps atomically with {@link #tryChargeSteps(long)}. A
 * rejected reservation changes no accounting and does not itself exhaust the budget; the evaluator can call
 * {@link #exhaust(BudgetDimension)} to establish the shared sticky reason. {@link #remainingNanos()} exposes deadline
 * capacity without changing exhaustion state.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=sharedSteps :
 * final Budget pool = Budget.create(BudgetLimits.defaults().withMaxSteps(10_000));
 * final boolean first = pool.tryChargeSteps(4_096);
 * final boolean second = pool.tryChargeSteps(8_192);
 * final BudgetExceededException exhausted = pool.exhaust(BudgetDimension.STEPS);
 * final BudgetExceededException observed;
 * try {
 *     pool.check();
 *     throw new AssertionError("exhausted budget returned normally");
 * } catch (final BudgetExceededException thrown) {
 *     observed = thrown;
 * }
 * return new boolean[]{first, second, observed == exhausted};
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Check cadence</h2>
 * The first charging call that reaches the slow path checks cancellation and the deadline. With only {@link #step()}
 * calls and interval {@code I}, checks occur on steps {@code 1}, {@code 1 + I}, {@code 1 + 2I}, and so on. Therefore at
 * most {@code I - 1} additional single steps succeed after cancellation or expiry becomes visible. This bound applies
 * only to a sequence of {@link #step()} calls. A {@link #step(long)} whose count exactly matches the unchecked window,
 * including {@code step(0)} when it is empty, performs a check and opens a full next window. After such a bulk call,
 * up to {@code I} single steps can succeed before the next check. Nesting, size charging, reservations, explicit
 * exhaustion and accessors do not perform periodic checks.
 *
 * <h2>Exhaustion</h2>
 * The first budget exhaustion is sticky. Every later step, enter, size charge or explicit check rethrows the same
 * {@link BudgetExceededException} instance; a reservation returns {@code false}. A rejected charge is not applied, so
 * counters never exceed their limits. {@link #exit()} remains usable from {@code finally} blocks after exhaustion.
 * Argument validation takes precedence over sticky exhaustion. On the slow step path, precedence is existing
 * exhaustion, the step limit, cancellation, then the deadline.
 *
 * <p>Cancellation is not sticky: a polling token may stop requesting cancellation, after which a later check can
 * continue. Cancellation never sets {@link #exhaustion()}.
 *
 * <h2>Deadlines</h2>
 * A deadline starts when {@link Builder#build()} reads the configured nanosecond clock. No-timeout budgets never read
 * that clock. Elapsed time is computed by subtraction so monotonic-clock wraparound remains valid; a clock value that
 * moves backwards counts as zero elapsed. Durations beyond the signed nanosecond or millisecond range saturate, and the
 * time limit recorded in an exception is milliseconds truncated toward zero.
 *
 * <h2>Thread safety</h2>
 * A budget and its builder are confined to one thread at a time. A budget may be handed to another thread across a
 * happens-before edge only after its former owner stops using it. The configured cancellation token must itself be
 * thread-safe. Immutable configuration accessors may be read wherever the enclosing ownership protocol permits.
 *
 * <h2>Performance</h2>
 * The single-step hot path consists of a field load, comparison and store. Cancellation and deadline checks are
 * amortized across the configured unchecked window.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see BudgetLimits
 * @see Cancellation
 */
public final class Budget {

    /**
     * Default maximum number of single steps between periodic checks.
     */
    public static final int DEFAULT_CHECK_INTERVAL = 1_024;

    /**
     * Largest supported periodic-check interval.
     */
    public static final int MAX_CHECK_INTERVAL = 1_048_576;

    /**
     * Largest duration representable as a signed nanosecond count.
     */
    @NotNull
    private static final Duration MAX_NANOS = Duration.ofNanos(Long.MAX_VALUE);

    /**
     * Largest duration representable as a signed millisecond count.
     */
    @NotNull
    private static final Duration MAX_MILLIS = Duration.ofMillis(Long.MAX_VALUE);

    /**
     * Original validated limit set retained for inspection.
     */
    @NotNull
    private final BudgetLimits limits;

    /**
     * Copied step limit used by hot accounting paths.
     */
    private final long maxSteps;

    /**
     * Copied nesting-depth limit.
     */
    private final int maxDepth;

    /**
     * Copied size-unit limit.
     */
    private final long maxSize;

    /**
     * Thread-safe cancellation token polled by periodic checks.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Nanosecond clock read only for budgets with a timeout.
     */
    @NotNull
    private final LongSupplier clock;

    /**
     * Number of steps in one periodic-check cadence.
     */
    private final int checkInterval;

    /**
     * Optional operation label copied into the first exhaustion.
     */
    @Nullable
    private final String label;

    /**
     * Whether the limit set configures a deadline.
     */
    private final boolean hasTimeout;

    /**
     * Saturated positive timeout in nanoseconds.
     */
    private final long timeoutNanos;

    /**
     * Saturated timeout in truncated milliseconds for exception messages.
     */
    private final long timeoutMillis;

    /**
     * Nanosecond clock reading taken at construction when a timeout exists.
     */
    private final long startNanos;

    /**
     * Granted steps that can be consumed without another periodic check.
     */
    private int window;

    /**
     * Unreserved steps not currently present in {@link #window}.
     */
    private long pending;

    /**
     * Current active nesting depth.
     */
    private int depth;

    /**
     * Current charged language-defined size count.
     */
    private long size;

    /**
     * First sticky exhaustion, or {@code null} while live.
     */
    @Nullable
    private BudgetExceededException exhausted;

    /**
     * Builds an independent budget from validated builder values and starts its deadline when present.
     *
     * @param limits the complete resource limits
     * @param cancellation the token checked periodically
     * @param clock the clock used only when a timeout exists
     * @param checkInterval the validated periodic-check interval
     * @param label the optional operation label
     * @throws RuntimeException if the configured clock fails while a timeout start is read
     */
    private Budget(@NotNull final BudgetLimits limits, @NotNull final Cancellation cancellation,
                   @NotNull final LongSupplier clock, final int checkInterval, @Nullable final String label) {
        this.limits = limits;
        this.maxSteps = limits.maxSteps();
        this.maxDepth = limits.maxDepth();
        this.maxSize = limits.maxSize();
        this.cancellation = cancellation;
        this.clock = clock;
        this.checkInterval = checkInterval;
        this.label = label;
        final Duration timeout = limits.timeout();
        this.hasTimeout = timeout != null;
        if (timeout == null) {
            this.timeoutNanos = Long.MAX_VALUE;
            this.timeoutMillis = Long.MAX_VALUE;
            this.startNanos = 0L;
        } else {
            this.timeoutNanos = timeout.compareTo(MAX_NANOS) >= 0 ? Long.MAX_VALUE : timeout.toNanos();
            this.timeoutMillis = timeout.compareTo(MAX_MILLIS) >= 0 ? Long.MAX_VALUE : timeout.toMillis();
            this.startNanos = clock.getAsLong();
        }
        this.window = 0;
        this.pending = this.maxSteps;
    }

    /**
     * Creates a budget with {@link BudgetLimits#defaults()}, no cancellation and the default check interval.
     *
     * @return a new independent budget
     */
    @NotNull
    @Contract("-> new")
    public static Budget defaults() {
        return builder().build();
    }

    /**
     * Creates a budget with the supplied limits, no cancellation and the default check interval.
     *
     * @param limits the complete resource limits
     * @return a new independent budget
     * @throws NullPointerException if {@code limits} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static Budget create(@NotNull final BudgetLimits limits) {
        Objects.requireNonNull(limits, "limits");
        return builder().limits(limits).build();
    }

    /**
     * Creates a budget with supplied limits and cancellation using the default check interval.
     *
     * @param limits the complete resource limits
     * @param cancellation the token checked periodically
     * @return a new independent budget
     * @throws NullPointerException if {@code limits} or {@code cancellation} is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static Budget create(@NotNull final BudgetLimits limits, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(limits, "limits");
        Objects.requireNonNull(cancellation, "cancellation");
        return builder().limits(limits).cancellation(cancellation).build();
    }

    /**
     * Creates a mutable builder with default limits, no cancellation, the system nanosecond clock and interval 1,024.
     *
     * @return a new builder
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "-> new", pure = true)
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Charges one work step, using the unchecked hot path when a window is available.
     *
     * @throws BudgetExceededException if the step limit or deadline is exceeded, or the budget is already exhausted
     * @throws CancelledException if a periodic check observes cancellation
     * @throws RuntimeException if the configured clock fails during a deadline check
     */
    public void step() {
        final int remaining = this.window;
        if (remaining > 0) {
            this.window = remaining - 1;
            return;
        }
        this.slowCharge(1L);
    }

    /**
     * Charges a non-negative number of work steps as one operation.
     *
     * <p>Zero charges nothing. It still checks sticky exhaustion and, when the unchecked window is empty, performs the
     * periodic checks. A count exactly equal to the current unchecked window opens a new full unchecked window after
     * that check, including zero at an empty window. A cancellation made visible after that call can permit up to
     * {@link #checkInterval()} later {@link #step()} calls before the next periodic check.
     *
     * @param count the number of steps to charge
     * @throws IllegalArgumentException if {@code count} is negative
     * @throws BudgetExceededException if the charge would cross the step limit, the deadline is exceeded, or the budget
     *         is already exhausted
     * @throws CancelledException if a periodic check observes cancellation
     * @throws RuntimeException if the configured clock fails during a deadline check
     */
    public void step(@Range(from = 0, to = Long.MAX_VALUE) final long count) {
        if (count < 0L) {
            throw new IllegalArgumentException("count must not be negative: " + count);
        }
        if (count < this.window) {
            this.window -= (int) count;
            return;
        }
        this.slowCharge(count);
    }

    /**
     * Attempts to reserve steps without checking cancellation or the deadline.
     *
     * <p>A successful reservation applies the complete charge and returns {@code true}. A reservation that exceeds the
     * remaining step pool changes nothing, records no exhaustion and returns {@code false}. No new unchecked window is
     * granted, so the next ordinary step reaching the slow path performs periodic checks. An exhausted budget always
     * returns {@code false}, including for a zero reservation.
     *
     * @param steps the number of steps to reserve
     * @return {@code true} if the whole charge was applied
     * @throws IllegalArgumentException if {@code steps} is negative
     */
    @CheckReturnValue
    public boolean tryChargeSteps(@Range(from = 0, to = Long.MAX_VALUE) final long steps) {
        if (steps < 0L) {
            throw new IllegalArgumentException("steps must not be negative: " + steps);
        }
        if (this.exhausted != null) {
            return false;
        }
        if (steps <= this.window) {
            this.window -= (int) steps;
            return true;
        }
        final long needed = steps - this.window;
        if (needed > this.pending) {
            return false;
        }
        this.pending -= needed;
        this.window = 0;
        return true;
    }

    /**
     * Enters one nesting level.
     *
     * <p>Exactly {@link BudgetLimits#maxDepth()} nested enters may succeed. Callers enter before a {@code try}
     * statement and call {@link #exit()} from its {@code finally} block only after a successful enter.
     *
     * @throws BudgetExceededException if the depth limit would be crossed or the budget is already exhausted
     */
    public void enter() {
        if (this.exhausted != null) {
            throw this.exhausted;
        }
        if (this.depth >= this.maxDepth) {
            throw this.exhaustInternal(BudgetDimension.DEPTH);
        }
        this.depth++;
    }

    /**
     * Leaves one entered nesting level.
     *
     * <p>Sticky exhaustion does not prevent cleanup from leaving a successful enter.
     *
     * @throws IllegalStateException if no nesting level is active
     */
    public void exit() {
        if (this.depth == 0) {
            throw new IllegalStateException("exit without matching enter: depth is 0");
        }
        this.depth--;
    }

    /**
     * Charges non-negative language-defined size units.
     *
     * @param units the number of units to add
     * @throws IllegalArgumentException if {@code units} is negative
     * @throws BudgetExceededException if the charge would cross the size limit or the budget is already exhausted
     */
    public void charge(@Range(from = 0, to = Long.MAX_VALUE) final long units) {
        if (units < 0L) {
            throw new IllegalArgumentException("units must not be negative: " + units);
        }
        if (this.exhausted != null) {
            throw this.exhausted;
        }
        if (units > this.maxSize - this.size) {
            throw this.exhaustInternal(BudgetDimension.SIZE);
        }
        this.size += units;
    }

    /**
     * Checks sticky exhaustion, cancellation and the deadline without charging a resource.
     *
     * @throws BudgetExceededException if the deadline is exceeded or the budget is already exhausted
     * @throws CancelledException if cancellation is currently requested
     * @throws RuntimeException if the configured clock fails during a deadline check
     */
    public void check() {
        if (this.exhausted != null) {
            throw this.exhausted;
        }
        this.periodicChecks();
    }

    /**
     * Records and returns sticky exhaustion for a caller-enforced dimension without throwing it.
     *
     * <p>The first dimension wins. Later calls with any dimension return the same exception. Without a configured
     * timeout, exhausting {@link BudgetDimension#TIME} records {@link Long#MAX_VALUE} milliseconds as the absent limit
     * sentinel.
     *
     * @param dimension the resource dimension to record
     * @return the newly created or already recorded exhaustion instance
     * @throws NullPointerException if {@code dimension} is {@code null}
     */
    @NotNull
    public BudgetExceededException exhaust(@NotNull final BudgetDimension dimension) {
        Objects.requireNonNull(dimension, "dimension");
        return this.exhaustInternal(dimension);
    }

    /**
     * Returns the non-negative time remaining before the deadline without recording exhaustion.
     *
     * <p>A budget without a timeout returns {@link Long#MAX_VALUE} and never reads its configured clock. Zero means an
     * immediate {@link #check()} would report time exhaustion unless a higher-precedence condition aborts first.
     *
     * @return remaining saturated nanoseconds, or {@link Long#MAX_VALUE} when no timeout exists
     * @throws RuntimeException if the configured clock fails while a timeout exists
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Long.MAX_VALUE) long remainingNanos() {
        if (!this.hasTimeout) {
            return Long.MAX_VALUE;
        }
        final long elapsed = this.elapsed();
        return Math.max(0L, this.timeoutNanos - elapsed);
    }

    /**
     * Returns the number of successfully charged or reserved steps.
     *
     * @return a value from zero through {@link BudgetLimits#maxSteps()}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Long.MAX_VALUE) long steps() {
        return this.maxSteps - this.pending - this.window;
    }

    /**
     * Returns all uncharged steps, including any currently granted unchecked window.
     *
     * <p>A non-step exhaustion may leave a positive value because rejected charges are never applied.
     *
     * @return a value from zero through {@link BudgetLimits#maxSteps()}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Long.MAX_VALUE) long remainingSteps() {
        return this.pending + this.window;
    }

    /**
     * Returns the current number of active nesting levels.
     *
     * @return a value from zero through {@link BudgetLimits#maxDepth()}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int depth() {
        return this.depth;
    }

    /**
     * Returns the successfully charged language-defined size count.
     *
     * @return a value from zero through {@link BudgetLimits#maxSize()}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Long.MAX_VALUE) long size() {
        return this.size;
    }

    /**
     * Returns the exact immutable limit object supplied at construction.
     *
     * @return the configured limits by identity
     */
    @NotNull
    @Contract(pure = true)
    public BudgetLimits limits() {
        return this.limits;
    }

    /**
     * Returns the exact cancellation token polled by periodic checks.
     *
     * @return the configured cancellation token by identity
     */
    @NotNull
    @Contract(pure = true)
    public Cancellation cancellation() {
        return this.cancellation;
    }

    /**
     * Returns the maximum single-step distance between periodic checks.
     *
     * @return a value in {@code [1, 1048576]}
     */
    @Contract(pure = true)
    public @Range(from = 1, to = MAX_CHECK_INTERVAL) int checkInterval() {
        return this.checkInterval;
    }

    /**
     * Returns the label copied into a future exhaustion.
     *
     * @return the configured label, including an empty label, or {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public String label() {
        return this.label;
    }

    /**
     * Returns the sticky budget exhaustion without changing state.
     *
     * @return the first exhaustion instance, or {@code null} while no budget dimension is exhausted
     */
    @Nullable
    @Contract(pure = true)
    public BudgetExceededException exhaustion() {
        return this.exhausted;
    }

    /**
     * Renders bounded counters, configured timeout and sticky dimension without reading the clock.
     *
     * @return a deterministic budget summary
     */
    @NotNull
    @Override
    public String toString() {
        final Duration timeout = this.limits.timeout();
        return "Budget[steps=" + this.steps() + "/" + this.maxSteps + ", depth=" + this.depth + "/" + this.maxDepth
                + ", size=" + this.size + "/" + this.maxSize + ", timeout="
                + (timeout == null ? "none" : timeout) + ", label=" + (this.label == null ? "none" : this.label)
                + ", exhausted=" + (this.exhausted == null ? "none" : this.exhausted.dimension()) + "]";
    }

    /**
     * Charges a call that reaches or crosses the current unchecked window.
     *
     * <p>The step limit is tested before periodic checks. Accounting changes only after every test succeeds.
     *
     * @param count the validated non-negative charge, at least the current window
     * @throws BudgetExceededException if sticky, over the step limit, or over the deadline
     * @throws CancelledException if cancellation is currently requested
     * @throws RuntimeException if the configured clock fails during a deadline check
     */
    private void slowCharge(final long count) {
        if (this.exhausted != null) {
            throw this.exhausted;
        }
        final long needed = count - this.window;
        if (needed > this.pending) {
            throw this.exhaustInternal(BudgetDimension.STEPS);
        }
        this.periodicChecks();
        this.pending -= needed;
        this.window = 0;
        final int grant = (int) Math.min(Math.max(this.checkInterval - needed, 0L), this.pending);
        this.pending -= grant;
        this.window = grant;
    }

    /**
     * Polls cancellation before testing elapsed time to preserve abort precedence.
     *
     * @throws CancelledException if cancellation is currently requested
     * @throws BudgetExceededException if the configured deadline has expired
     * @throws RuntimeException if the configured clock fails during a deadline check
     */
    private void periodicChecks() {
        this.cancellation.checkCancelled();
        if (this.timeExpired()) {
            throw this.exhaustInternal(BudgetDimension.TIME);
        }
    }

    /**
     * Tests the timeout against elapsed monotonic time without an absolute-deadline addition.
     *
     * @return {@code true} when a configured timeout has elapsed
     * @throws RuntimeException if the configured clock fails
     */
    @Contract(pure = true)
    private boolean timeExpired() {
        return this.hasTimeout && this.elapsed() >= this.timeoutNanos;
    }

    /**
     * Returns elapsed nanoseconds, treating a backward clock movement as no elapsed time.
     *
     * @return the non-negative subtraction of the current clock value and the start reading
     * @throws RuntimeException if the configured clock fails
     */
    @Contract(pure = true)
    private long elapsed() {
        final long elapsed = this.clock.getAsLong() - this.startNanos;
        return Math.max(0L, elapsed);
    }

    /**
     * Establishes sticky exhaustion, restores unused window steps and empties the hot-path window.
     *
     * @param dimension the proposed first exhausted dimension
     * @return the first exhaustion instance
     */
    @NotNull
    private BudgetExceededException exhaustInternal(@NotNull final BudgetDimension dimension) {
        if (this.exhausted == null) {
            this.exhausted = new BudgetExceededException(dimension, this.limitOf(dimension), this.label);
        }
        this.pending += this.window;
        this.window = 0;
        return this.exhausted;
    }

    /**
     * Maps a dimension to the exception limit and unit used by the budget.
     *
     * @param dimension the dimension whose limit is needed
     * @return the copied numeric limit, or saturated milliseconds for time
     */
    private long limitOf(@NotNull final BudgetDimension dimension) {
        return switch (dimension) {
            case STEPS -> this.maxSteps;
            case DEPTH -> this.maxDepth;
            case SIZE -> this.maxSize;
            case TIME -> this.hasTimeout ? this.timeoutMillis : Long.MAX_VALUE;
        };
    }

    /**
     * Configures independent budgets without widening the frozen {@link BudgetLimits} record.
     *
     * <p>The defaults are {@link BudgetLimits#defaults()}, {@link Cancellation#NONE},
     * {@link System#nanoTime()}, a check interval of 1,024 steps and no label. Setters validate immediately and return
     * the same builder. Repeated {@link #build()} calls create independent budgets, each with a deadline beginning at
     * that build call.
     *
     * <h2>Thread safety</h2>
     * A builder is mutable and confined to one thread at a time.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see Budget#builder()
     */
    public static final class Builder {

        /**
         * Limit set copied into the next budget.
         */
        @NotNull
        private BudgetLimits limits = BudgetLimits.defaults();

        /**
         * Cancellation token copied into the next budget.
         */
        @NotNull
        private Cancellation cancellation = Cancellation.NONE;

        /**
         * Nanosecond clock copied into the next budget.
         */
        @NotNull
        private LongSupplier nanoTime = System::nanoTime;

        /**
         * Periodic-check interval copied into the next budget.
         */
        private int checkInterval = DEFAULT_CHECK_INTERVAL;

        /**
         * Optional operation label copied into the next budget.
         */
        @Nullable
        private String label;

        /**
         * Creates a builder with the documented defaults.
         */
        private Builder() {
        }

        /**
         * Replaces the complete resource limits.
         *
         * @param limits the validated limits
         * @return this builder
         * @throws NullPointerException if {@code limits} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder limits(@NotNull final BudgetLimits limits) {
            this.limits = Objects.requireNonNull(limits, "limits");
            return this;
        }

        /**
         * Replaces the cancellation token polled by periodic checks.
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
         * Replaces the nanosecond clock used by budgets that have a timeout.
         *
         * <p>The supplier is not called for a budget without a timeout.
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
         * Replaces the maximum number of single steps between periodic checks.
         *
         * @param steps a value in {@code [1, 1048576]}
         * @return this builder
         * @throws IllegalArgumentException if {@code steps} lies outside {@code [1, 1048576]}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder checkInterval(@Range(from = 1, to = MAX_CHECK_INTERVAL) final int steps) {
            if (steps < 1 || steps > MAX_CHECK_INTERVAL) {
                throw new IllegalArgumentException("checkInterval must be in [1, 1048576]: " + steps);
            }
            this.checkInterval = steps;
            return this;
        }

        /**
         * Replaces the operation label attached to the first exhaustion.
         *
         * @param label the label, including an empty label, or {@code null} for none
         * @return this builder
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder label(@Nullable final String label) {
            this.label = label;
            return this;
        }

        /**
         * Creates an independent budget and starts its deadline when configured.
         *
         * @return a new budget containing the builder's current values
         * @throws RuntimeException if the configured clock fails while a timeout start is read
         */
        @NotNull
        @CheckReturnValue
        @Contract("-> new")
        public Budget build() {
            return new Budget(this.limits, this.cancellation, this.nanoTime, this.checkInterval, this.label);
        }
    }
}
