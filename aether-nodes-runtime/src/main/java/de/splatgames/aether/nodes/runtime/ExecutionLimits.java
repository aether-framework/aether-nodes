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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.time.Duration;
import java.util.Objects;

/**
 * Defines immutable cooperative resource limits for one guest evaluation.
 *
 * <p>{@link #DEFAULTS} is suitable for ordinary trusted evaluation, {@link #RESTRICTIVE} bounds short embedded work,
 * and {@link #UNLIMITED} removes the step, allocation and output bounds while retaining a finite call-depth guard.
 * {@link Long#MAX_VALUE} means unlimited for steps, allocation units and output characters. Zero permits no use of a
 * finite dimension. A {@code null} deadline means no deadline.
 *
 * <p>Instances are immutable and thread-safe. Copy methods always return a new value and reject invalid bounds before
 * constructing it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExecutionContext
 */
public final class ExecutionLimits {

    /**
     * Largest supported guest call-depth limit.
     */
    public static final int MAX_CALL_DEPTH = 100_000_000;

    /**
     * Largest supported interval between periodic execution checks.
     */
    public static final int MAX_CHECK_WINDOW = 1_048_576;

    /**
     * General-purpose limits for ordinary evaluation.
     */
    @NotNull
    public static final ExecutionLimits DEFAULTS = new ExecutionLimits(
            1_000_000_000L, 10_000, 1_073_741_824L, 104_857_600L, null, 4_096, 0L);

    /**
     * Tighter limits for short embedded evaluations.
     */
    @NotNull
    public static final ExecutionLimits RESTRICTIVE = new ExecutionLimits(
            10_000_000L, 1_000, 16_777_216L, 1_048_576L, Duration.ofSeconds(5L), 1_024, 0L);

    /**
     * Unlimited counters with the maximum ordinary depth and no deadline or heap guard.
     */
    @NotNull
    public static final ExecutionLimits UNLIMITED = new ExecutionLimits(
            Long.MAX_VALUE, 10_000, Long.MAX_VALUE, Long.MAX_VALUE, null, 4_096, 0L);

    /**
     * Maximum accepted step count.
     */
    private final long maxSteps;

    /**
     * Maximum number of active guest calls.
     */
    private final int maxCallDepth;

    /**
     * Maximum accepted language-defined allocation-unit count.
     */
    private final long maxAllocationUnits;

    /**
     * Maximum accepted output-character count.
     */
    private final long maxOutputChars;

    /**
     * Optional elapsed-time deadline.
     */
    @Nullable
    private final Duration deadline;

    /**
     * Number of charges between periodic checks.
     */
    private final int checkWindow;

    /**
     * Optional evaluator-enforced heap allocation guard.
     */
    private final long heapGuardBytes;

    /**
     * Creates a validated value from fields already checked by a preset or copy method.
     *
     * @param maxSteps the maximum step count
     * @param maxCallDepth the maximum active call count
     * @param maxAllocationUnits the maximum language-defined allocation count
     * @param maxOutputChars the maximum output count
     * @param deadline the optional elapsed deadline
     * @param checkWindow the periodic-check interval
     * @param heapGuardBytes the optional measured heap guard
     */
    private ExecutionLimits(final long maxSteps,
            final int maxCallDepth,
            final long maxAllocationUnits,
            final long maxOutputChars,
            @Nullable final Duration deadline,
            final int checkWindow,
            final long heapGuardBytes) {
        this.maxSteps = maxSteps;
        this.maxCallDepth = maxCallDepth;
        this.maxAllocationUnits = maxAllocationUnits;
        this.maxOutputChars = maxOutputChars;
        this.deadline = deadline;
        this.checkWindow = checkWindow;
        this.heapGuardBytes = heapGuardBytes;
    }

    /**
     * Returns the inclusive step bound.
     *
     * @return the finite maximum, or {@link Long#MAX_VALUE} for unlimited steps
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Long.MAX_VALUE) long maxSteps() {
        return this.maxSteps;
    }

    /**
     * Returns the maximum number of simultaneously active guest calls.
     *
     * @return a value in {@code [1, 100000000]}
     */
    @Contract(pure = true)
    public @Range(from = 1, to = MAX_CALL_DEPTH) int maxCallDepth() {
        return this.maxCallDepth;
    }

    /**
     * Returns the inclusive language-defined allocation bound.
     *
     * @return the finite maximum, or {@link Long#MAX_VALUE} for unlimited units
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Long.MAX_VALUE) long maxAllocationUnits() {
        return this.maxAllocationUnits;
    }

    /**
     * Returns the inclusive output-character bound.
     *
     * @return the finite maximum, or {@link Long#MAX_VALUE} for unlimited output
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Long.MAX_VALUE) long maxOutputChars() {
        return this.maxOutputChars;
    }

    /**
     * Returns the elapsed-time deadline.
     *
     * @return a positive duration, or {@code null} when no deadline is configured
     */
    @Nullable
    @Contract(pure = true)
    public Duration deadline() {
        return this.deadline;
    }

    /**
     * Returns the largest number of charges between periodic checks.
     *
     * @return a value in {@code [1, 1048576]}
     */
    @Contract(pure = true)
    public @Range(from = 1, to = MAX_CHECK_WINDOW) int checkWindow() {
        return this.checkWindow;
    }

    /**
     * Returns the evaluator-enforced heap allocation guard.
     *
     * <p>Zero disables the guard. An execution context does not measure heap allocation itself; the limit is enforced
     * only by an {@link Evaluator} that can measure the evaluating thread's allocation.
     *
     * @return the byte limit, or zero when disabled
     */
    @ApiStatus.Experimental
    @Contract(pure = true)
    public @Range(from = 0, to = Long.MAX_VALUE) long heapGuardBytes() {
        return this.heapGuardBytes;
    }

    /**
     * Returns a copy with a different step bound.
     *
     * @param steps the finite bound or {@link Long#MAX_VALUE} for unlimited steps
     * @return a new complete limit set
     * @throws IllegalArgumentException if {@code steps} is negative
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public ExecutionLimits withMaxSteps(@Range(from = 0, to = Long.MAX_VALUE) final long steps) {
        requireNonNegative("steps", steps);
        return new ExecutionLimits(steps, this.maxCallDepth, this.maxAllocationUnits, this.maxOutputChars,
                this.deadline, this.checkWindow, this.heapGuardBytes);
    }

    /**
     * Returns a copy with a different active-call bound.
     *
     * @param depth a value in {@code [1, 100000000]}
     * @return a new complete limit set
     * @throws IllegalArgumentException if {@code depth} lies outside the supported range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public ExecutionLimits withMaxCallDepth(@Range(from = 1, to = MAX_CALL_DEPTH) final int depth) {
        if (depth < 1 || depth > MAX_CALL_DEPTH) {
            throw new IllegalArgumentException("depth must be in [1, 100000000]: " + depth);
        }
        return new ExecutionLimits(this.maxSteps, depth, this.maxAllocationUnits, this.maxOutputChars,
                this.deadline, this.checkWindow, this.heapGuardBytes);
    }

    /**
     * Returns a copy with a different language-defined allocation bound.
     *
     * @param units the finite bound or {@link Long#MAX_VALUE} for unlimited units
     * @return a new complete limit set
     * @throws IllegalArgumentException if {@code units} is negative
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public ExecutionLimits withMaxAllocationUnits(@Range(from = 0, to = Long.MAX_VALUE) final long units) {
        requireNonNegative("units", units);
        return new ExecutionLimits(this.maxSteps, this.maxCallDepth, units, this.maxOutputChars,
                this.deadline, this.checkWindow, this.heapGuardBytes);
    }

    /**
     * Returns a copy with a different output-character bound.
     *
     * @param chars the finite bound or {@link Long#MAX_VALUE} for unlimited output
     * @return a new complete limit set
     * @throws IllegalArgumentException if {@code chars} is negative
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public ExecutionLimits withMaxOutputChars(@Range(from = 0, to = Long.MAX_VALUE) final long chars) {
        requireNonNegative("chars", chars);
        return new ExecutionLimits(this.maxSteps, this.maxCallDepth, this.maxAllocationUnits, chars,
                this.deadline, this.checkWindow, this.heapGuardBytes);
    }

    /**
     * Returns a copy with a different elapsed-time deadline.
     *
     * <p>A {@code null} value removes the deadline. Any positive duration is accepted; values beyond the signed
     * nanosecond range behave as no deadline when an execution context uses them.
     *
     * @param deadline the positive duration, or {@code null} for none
     * @return a new complete limit set
     * @throws IllegalArgumentException if {@code deadline} is zero or negative
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public ExecutionLimits withDeadline(@Nullable final Duration deadline) {
        if (deadline != null && (deadline.isZero() || deadline.isNegative())) {
            throw new IllegalArgumentException("deadline must be positive: " + deadline);
        }
        return new ExecutionLimits(this.maxSteps, this.maxCallDepth, this.maxAllocationUnits, this.maxOutputChars,
                deadline, this.checkWindow, this.heapGuardBytes);
    }

    /**
     * Returns a copy with a different periodic-check interval.
     *
     * @param window a value in {@code [1, 1048576]}
     * @return a new complete limit set
     * @throws IllegalArgumentException if {@code window} lies outside the supported range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public ExecutionLimits withCheckWindow(@Range(from = 1, to = MAX_CHECK_WINDOW) final int window) {
        if (window < 1 || window > MAX_CHECK_WINDOW) {
            throw new IllegalArgumentException("window must be in [1, 1048576]: " + window);
        }
        return new ExecutionLimits(this.maxSteps, this.maxCallDepth, this.maxAllocationUnits, this.maxOutputChars,
                this.deadline, window, this.heapGuardBytes);
    }

    /**
     * Returns a copy with a different {@link Evaluator}-enforced heap allocation guard.
     *
     * @param bytes the non-negative byte bound; zero disables the guard
     * @return a new complete limit set
     * @throws IllegalArgumentException if {@code bytes} is negative
     */
    @ApiStatus.Experimental
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public ExecutionLimits withHeapGuardBytes(@Range(from = 0, to = Long.MAX_VALUE) final long bytes) {
        requireNonNegative("bytes", bytes);
        return new ExecutionLimits(this.maxSteps, this.maxCallDepth, this.maxAllocationUnits, this.maxOutputChars,
                this.deadline, this.checkWindow, bytes);
    }

    /**
     * Compares every configured dimension structurally.
     *
     * @param other the candidate value
     * @return {@code true} when all seven fields are equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final ExecutionLimits limits
                && this.maxSteps == limits.maxSteps
                && this.maxCallDepth == limits.maxCallDepth
                && this.maxAllocationUnits == limits.maxAllocationUnits
                && this.maxOutputChars == limits.maxOutputChars
                && Objects.equals(this.deadline, limits.deadline)
                && this.checkWindow == limits.checkWindow
                && this.heapGuardBytes == limits.heapGuardBytes);
    }

    /**
     * Returns the structural hash of every configured dimension.
     *
     * @return the deterministic field hash
     */
    @Override
    public int hashCode() {
        int result = Long.hashCode(this.maxSteps);
        result = 31 * result + this.maxCallDepth;
        result = 31 * result + Long.hashCode(this.maxAllocationUnits);
        result = 31 * result + Long.hashCode(this.maxOutputChars);
        result = 31 * result + Objects.hashCode(this.deadline);
        result = 31 * result + this.checkWindow;
        result = 31 * result + Long.hashCode(this.heapGuardBytes);
        return result;
    }

    /**
     * Returns all configured dimensions in declaration order.
     *
     * @return the stable complete value representation
     */
    @NotNull
    @Override
    public String toString() {
        return "ExecutionLimits[maxSteps=" + this.maxSteps
                + ", maxCallDepth=" + this.maxCallDepth
                + ", maxAllocationUnits=" + this.maxAllocationUnits
                + ", maxOutputChars=" + this.maxOutputChars
                + ", deadline=" + (this.deadline == null ? "none" : this.deadline)
                + ", checkWindow=" + this.checkWindow
                + ", heapGuardBytes=" + this.heapGuardBytes + ']';
    }

    /**
     * Rejects a negative long-valued limit.
     *
     * @param name the public parameter name
     * @param value the candidate value
     * @throws IllegalArgumentException if {@code value} is negative
     */
    private static void requireNonNegative(@NotNull final String name, final long value) {
        if (value < 0L) {
            throw new IllegalArgumentException(name + " must not be negative: " + value);
        }
    }
}
