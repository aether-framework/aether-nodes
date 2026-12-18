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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.time.Duration;

/**
 * Defines the frozen four-dimensional limit set from which a {@link Budget} is created.
 *
 * <p>Every numeric limit is positive. A {@code null} timeout disables the deadline; a positive timeout of any
 * precision, including one nanosecond, is valid. Timeouts too large for a signed nanosecond or millisecond count are
 * saturated when a budget is built, while the original duration remains available from {@link Budget#limits()}.
 *
 * <p>{@link #defaults()} supplies generous safety nets rather than a language policy. Applications evaluating untrusted
 * scripts set limits appropriate to their language and workload.
 *
 * <h2>Compatibility</h2>
 * The record components and their declaration order are permanently frozen. Additional optional controls belong on
 * {@link Budget.Builder} rather than in this canonical constructor.
 *
 * <h2>Thread safety</h2>
 * The record is immutable and thread-safe.
 *
 * @param maxSteps the maximum number of work steps, at least one
 * @param maxDepth the maximum active nesting depth, at least one
 * @param maxSize the maximum number of language-defined size units, at least one
 * @param timeout the positive timeout measured from budget construction, or {@code null} for no deadline
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Budget#builder()
 */
public record BudgetLimits(@Range(from = 1, to = Long.MAX_VALUE) long maxSteps,
                           @Range(from = 1, to = Integer.MAX_VALUE) int maxDepth,
                           @Range(from = 1, to = Long.MAX_VALUE) long maxSize,
                           @Nullable Duration timeout) {

    /**
     * Default maximum work-step count.
     */
    public static final long DEFAULT_MAX_STEPS = 100_000_000L;

    /**
     * Default maximum active nesting depth.
     */
    public static final int DEFAULT_MAX_DEPTH = 10_000;

    /**
     * Default maximum language-defined size count.
     */
    public static final long DEFAULT_MAX_SIZE = 1_073_741_824L;

    /**
     * Cached immutable default limits.
     */
    @NotNull
    private static final BudgetLimits DEFAULTS =
            new BudgetLimits(DEFAULT_MAX_STEPS, DEFAULT_MAX_DEPTH, DEFAULT_MAX_SIZE, null);

    /**
     * Validates and creates a complete limit set.
     *
     * @throws IllegalArgumentException if a numeric limit is less than one or a timeout is not positive
     */
    @SuppressWarnings("RequireJavadocComplete")
    public BudgetLimits {
        if (maxSteps < 1L) {
            throw new IllegalArgumentException("maxSteps must be at least 1: " + maxSteps);
        }
        if (maxDepth < 1) {
            throw new IllegalArgumentException("maxDepth must be at least 1: " + maxDepth);
        }
        if (maxSize < 1L) {
            throw new IllegalArgumentException("maxSize must be at least 1: " + maxSize);
        }
        if (timeout != null && !timeout.isPositive()) {
            throw new IllegalArgumentException("timeout must be positive: " + timeout);
        }
    }

    /**
     * Returns the cached default limits.
     *
     * @return limits of 100,000,000 steps, 10,000 levels, 1,073,741,824 size units and no timeout
     */
    @NotNull
    @Contract(pure = true)
    public static BudgetLimits defaults() {
        return DEFAULTS;
    }

    /**
     * Returns limits differing only in the maximum step count.
     *
     * @param maxSteps the positive replacement maximum
     * @return a newly validated limit set
     * @throws IllegalArgumentException if {@code maxSteps} is less than one
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public BudgetLimits withMaxSteps(@Range(from = 1, to = Long.MAX_VALUE) final long maxSteps) {
        return new BudgetLimits(maxSteps, this.maxDepth, this.maxSize, this.timeout);
    }

    /**
     * Returns limits differing only in the maximum nesting depth.
     *
     * @param maxDepth the positive replacement maximum
     * @return a newly validated limit set
     * @throws IllegalArgumentException if {@code maxDepth} is less than one
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public BudgetLimits withMaxDepth(@Range(from = 1, to = Integer.MAX_VALUE) final int maxDepth) {
        return new BudgetLimits(this.maxSteps, maxDepth, this.maxSize, this.timeout);
    }

    /**
     * Returns limits differing only in the maximum size count.
     *
     * @param maxSize the positive replacement maximum
     * @return a newly validated limit set
     * @throws IllegalArgumentException if {@code maxSize} is less than one
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public BudgetLimits withMaxSize(@Range(from = 1, to = Long.MAX_VALUE) final long maxSize) {
        return new BudgetLimits(this.maxSteps, this.maxDepth, maxSize, this.timeout);
    }

    /**
     * Returns limits differing only in their deadline.
     *
     * @param timeout the positive replacement timeout, or {@code null} to disable the deadline
     * @return a newly validated limit set
     * @throws IllegalArgumentException if {@code timeout} is zero or negative
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public BudgetLimits withTimeout(@Nullable final Duration timeout) {
        return new BudgetLimits(this.maxSteps, this.maxDepth, this.maxSize, timeout);
    }
}
