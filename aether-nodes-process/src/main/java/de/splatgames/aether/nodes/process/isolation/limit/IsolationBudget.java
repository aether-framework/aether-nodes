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

package de.splatgames.aether.nodes.process.isolation.limit;

import de.splatgames.aether.nodes.process.isolation.task.TaskContext;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

/**
 * Carries deterministic cooperative limits for one isolated task run.
 *
 * <p>Steps, call depth and allocation units map directly to the core budget dimensions. Output characters are available
 * to task-specific runtimes and are not charged by the core budget. All limits except output are positive; zero output
 * characters is a valid limit. Values are immutable and thread-safe.
 *
 * @param steps maximum charged work steps
 * @param callDepth maximum evaluator call depth
 * @param allocationUnits maximum charged allocation units
 * @param outputChars maximum task-defined output units, including zero
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TaskContext#budget()
 */
public record IsolationBudget(@Range(from = 1, to = Long.MAX_VALUE) long steps,
        @Range(from = 1, to = Integer.MAX_VALUE) int callDepth,
        @Range(from = 1, to = Long.MAX_VALUE) long allocationUnits,
        @Range(from = 0, to = Long.MAX_VALUE) long outputChars) {

    /**
     * Default work-step limit: 100,000,000.
     */
    public static final long DEFAULT_STEPS = 100_000_000L;

    /**
     * Default evaluator call-depth limit: 10,000.
     */
    public static final int DEFAULT_CALL_DEPTH = 10_000;

    /**
     * Default allocation-unit limit: 268,435,456.
     */
    public static final long DEFAULT_ALLOCATION_UNITS = 268_435_456L;

    /**
     * Default task-defined output-unit limit: 1,048,576.
     */
    public static final long DEFAULT_OUTPUT_CHARS = 1_048_576L;

    /**
     * Shared immutable default budget.
     */
    @NotNull
    private static final IsolationBudget DEFAULT = new IsolationBudget(
            DEFAULT_STEPS,
            DEFAULT_CALL_DEPTH,
            DEFAULT_ALLOCATION_UNITS,
            DEFAULT_OUTPUT_CHARS);

    /**
     * Validates every limit before retaining it.
     *
     * @throws IllegalArgumentException if {@code steps}, {@code callDepth}, or {@code allocationUnits} is less than
     *         one, or {@code outputChars} is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public IsolationBudget {
        if (steps < 1) {
            throw new IllegalArgumentException("steps must be at least 1, but was " + steps);
        }
        if (callDepth < 1) {
            throw new IllegalArgumentException("callDepth must be at least 1, but was " + callDepth);
        }
        if (allocationUnits < 1) {
            throw new IllegalArgumentException("allocationUnits must be at least 1, but was " + allocationUnits);
        }
        if (outputChars < 0) {
            throw new IllegalArgumentException("outputChars must not be negative, but was " + outputChars);
        }
    }

    /**
     * Returns the shared default limits.
     *
     * @return the immutable default budget
     */
    @NotNull
    @Contract(pure = true)
    public static IsolationBudget defaults() {
        return DEFAULT;
    }

    /**
     * Returns a copy with a different work-step limit.
     *
     * @param steps the positive replacement limit
     * @return a new budget
     * @throws IllegalArgumentException if {@code steps} is less than one
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public IsolationBudget withSteps(@Range(from = 1, to = Long.MAX_VALUE) final long steps) {
        return new IsolationBudget(steps, this.callDepth, this.allocationUnits, this.outputChars);
    }

    /**
     * Returns a copy with a different evaluator call-depth limit.
     *
     * @param callDepth the positive replacement limit
     * @return a new budget
     * @throws IllegalArgumentException if {@code callDepth} is less than one
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public IsolationBudget withCallDepth(@Range(from = 1, to = Integer.MAX_VALUE) final int callDepth) {
        return new IsolationBudget(this.steps, callDepth, this.allocationUnits, this.outputChars);
    }

    /**
     * Returns a copy with a different allocation-unit limit.
     *
     * @param allocationUnits the positive replacement limit
     * @return a new budget
     * @throws IllegalArgumentException if {@code allocationUnits} is less than one
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public IsolationBudget withAllocationUnits(
            @Range(from = 1, to = Long.MAX_VALUE) final long allocationUnits) {
        return new IsolationBudget(this.steps, this.callDepth, allocationUnits, this.outputChars);
    }

    /**
     * Returns a copy with a different task-defined output limit.
     *
     * @param outputChars the non-negative replacement limit
     * @return a new budget
     * @throws IllegalArgumentException if {@code outputChars} is negative
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public IsolationBudget withOutputChars(
            @Range(from = 0, to = Long.MAX_VALUE) final long outputChars) {
        return new IsolationBudget(this.steps, this.callDepth, this.allocationUnits, outputChars);
    }
}
