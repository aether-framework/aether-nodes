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

package de.splatgames.aether.nodes.ir.dataflow;

import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Configures one bounded dataflow solve.
 *
 * <h2>Defaults</h2>
 * The shared default derives its visit limit as {@code max(1,000,000, 64 * blockCapacity)} using long arithmetic,
 * widens after three prior header visits, omits instruction states and uses {@link Cancellation#NONE}. A
 * {@link #maxBlockVisits()} value of zero denotes the derived limit; {@link #maxBlockVisitsFor(int)} resolves it for a
 * particular CFG.
 *
 * <h2>Value semantics</h2>
 * Every {@code with} method returns a new instance, including when the requested value is unchanged. Instances retain
 * identity equality deliberately; callers compare accessors rather than option objects.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. The configured cancellation token follows the thread-safety contract of
 * {@link Cancellation}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DataflowSolver#solve(de.splatgames.aether.nodes.ir.cfg.Cfg, DataflowAnalysis, DataflowOptions)
 */
public final class DataflowOptions {

    /**
     * Sentinel representing a CFG-derived visit limit.
     */
    private static final long DERIVED_LIMIT = 0L;

    /**
     * Minimum visit budget used by the derived-limit rule.
     */
    private static final long MINIMUM_DERIVED_LIMIT = 1_000_000L;

    /**
     * Number of visits budgeted per block by the derived-limit rule.
     */
    private static final long VISITS_PER_BLOCK = 64L;

    /**
     * Number of header visits made before widening by default.
     */
    private static final int DEFAULT_WIDEN_AFTER = 3;

    /**
     * Shared immutable default option set.
     */
    @NotNull
    private static final DataflowOptions DEFAULTS = new DataflowOptions(
            DERIVED_LIMIT,
            DEFAULT_WIDEN_AFTER,
            false,
            Cancellation.NONE);

    /**
     * Explicit limit, or zero when the effective limit is derived.
     */
    private final long maxBlockVisits;

    /**
     * Number of prior widening-point visits before the widening hook is called.
     */
    private final int widenAfter;

    /**
     * Whether per-instruction states are retained in the result.
     */
    private final boolean instructionStates;

    /**
     * Cancellation token polled by graph ordering and fixpoint iteration.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Creates one immutable option value.
     *
     * @param maxBlockVisits the explicit visit limit, or zero for a derived limit
     * @param widenAfter the positive header-visit threshold
     * @param instructionStates whether to retain instruction states
     * @param cancellation the non-null cancellation token
     */
    private DataflowOptions(final long maxBlockVisits,
            final int widenAfter,
            final boolean instructionStates,
            @NotNull final Cancellation cancellation) {
        this.maxBlockVisits = maxBlockVisits;
        this.widenAfter = widenAfter;
        this.instructionStates = instructionStates;
        this.cancellation = cancellation;
    }

    /**
     * Returns the shared default option set.
     *
     * @return the canonical default instance
     */
    @NotNull
    @Contract(pure = true)
    public static DataflowOptions defaults() {
        return DEFAULTS;
    }

    /**
     * Returns options with an explicit block-visit limit.
     *
     * @param visits the positive maximum number of block visits
     * @return a new immutable option value
     * @throws IllegalArgumentException if {@code visits} is less than one
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public DataflowOptions withMaxBlockVisits(
            @Range(from = 1, to = Long.MAX_VALUE) final long visits) {
        if (visits < 1L) {
            throw new IllegalArgumentException("maxBlockVisits must be at least 1: " + visits);
        }
        return new DataflowOptions(visits, this.widenAfter, this.instructionStates, this.cancellation);
    }

    /**
     * Returns options that derive the visit limit from the CFG block capacity.
     *
     * @return a new immutable option value whose {@link #maxBlockVisits()} is zero
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "-> new", pure = true)
    public DataflowOptions withDerivedMaxBlockVisits() {
        return new DataflowOptions(DERIVED_LIMIT, this.widenAfter, this.instructionStates, this.cancellation);
    }

    /**
     * Returns options with a new widening threshold.
     *
     * @param visits the number of prior visits before widening starts
     * @return a new immutable option value
     * @throws IllegalArgumentException if {@code visits} is less than one
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public DataflowOptions withWidenAfter(
            @Range(from = 1, to = Integer.MAX_VALUE) final int visits) {
        if (visits < 1) {
            throw new IllegalArgumentException("widenAfter must be at least 1: " + visits);
        }
        return new DataflowOptions(this.maxBlockVisits, visits, this.instructionStates, this.cancellation);
    }

    /**
     * Returns options with a new cancellation token.
     *
     * @param cancellation the token polled during solving
     * @return a new immutable option value
     * @throws NullPointerException if {@code cancellation} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public DataflowOptions withCancellation(@NotNull final Cancellation cancellation) {
        return new DataflowOptions(
                this.maxBlockVisits,
                this.widenAfter,
                this.instructionStates,
                Objects.requireNonNull(cancellation, "cancellation"));
    }

    /**
     * Returns options that retain or omit per-instruction program-point states.
     *
     * @param keep whether the result keeps states before instructions
     * @return a new immutable option value
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public DataflowOptions withInstructionStates(final boolean keep) {
        return new DataflowOptions(this.maxBlockVisits, this.widenAfter, keep, this.cancellation);
    }

    /**
     * Returns the configured visit limit sentinel.
     *
     * @return the explicit positive limit, or zero when it is derived from block capacity
     */
    @Range(from = 0, to = Long.MAX_VALUE)
    @Contract(pure = true)
    public long maxBlockVisits() {
        return this.maxBlockVisits;
    }

    /**
     * Resolves the effective visit limit for a CFG block capacity.
     *
     * @param blockCapacity the positive captured CFG block capacity
     * @return the explicit limit, or {@code max(1,000,000, 64 * blockCapacity)} in long arithmetic
     * @throws IllegalArgumentException if {@code blockCapacity} is less than one
     */
    @Range(from = 1, to = Long.MAX_VALUE)
    @Contract(pure = true)
    public long maxBlockVisitsFor(
            @Range(from = 1, to = Integer.MAX_VALUE) final int blockCapacity) {
        if (blockCapacity < 1) {
            throw new IllegalArgumentException("blockCapacity must be at least 1: " + blockCapacity);
        }
        if (this.maxBlockVisits != DERIVED_LIMIT) {
            return this.maxBlockVisits;
        }
        return Math.max(MINIMUM_DERIVED_LIMIT, VISITS_PER_BLOCK * blockCapacity);
    }

    /**
     * Returns the number of prior widening-point visits before widening starts.
     *
     * @return the positive widening threshold
     */
    @Range(from = 1, to = Integer.MAX_VALUE)
    @Contract(pure = true)
    public int widenAfter() {
        return this.widenAfter;
    }

    /**
     * Reports whether per-instruction states are retained.
     *
     * @return {@code true} when {@link DataflowResult#beforeInstruction} is available
     */
    @Contract(pure = true)
    public boolean instructionStates() {
        return this.instructionStates;
    }

    /**
     * Returns the cancellation token polled by the solve.
     *
     * @return the non-null configured token
     */
    @NotNull
    @Contract(pure = true)
    public Cancellation cancellation() {
        return this.cancellation;
    }

    /**
     * Returns a bounded summary without invoking the cancellation token's textual form.
     *
     * @return all scalar options and whether cancellation is set
     */
    @NotNull
    @Override
    @Contract(pure = true)
    @SuppressWarnings("ReferenceEquality")
    public String toString() {
        final String limit = this.maxBlockVisits == DERIVED_LIMIT
                ? "derived"
                : Long.toString(this.maxBlockVisits);
        final String cancellationState = this.cancellation == Cancellation.NONE ? "none" : "set";
        return "DataflowOptions[maxBlockVisits=" + limit
                + ", widenAfter=" + this.widenAfter
                + ", instructionStates=" + this.instructionStates
                + ", cancellation=" + cancellationState + "]";
    }
}
