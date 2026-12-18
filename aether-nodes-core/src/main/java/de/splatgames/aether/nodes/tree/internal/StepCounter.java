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

package de.splatgames.aether.nodes.tree.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Counts iterative tree-walk steps and polls cooperative cancellation at a fixed interval.
 *
 * <p>The counter polls after every 1,024 completed steps. It refuses to wrap after
 * {@link Integer#MAX_VALUE}, making an unexpectedly unbounded walk fail with an actionable message. Instances are
 * mutable, confined to one operation and not thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class StepCounter {

    /**
     * Matches the cancellation interval used by the general tree traversal operations.
     */
    private static final int CANCELLATION_INTERVAL = 1_024;

    /**
     * Receives cancellation polls at interval boundaries.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Names the operation in an overflow failure.
     */
    @NotNull
    private final String operation;

    /**
     * Counts completed steps without wrapping.
     */
    private int count;

    /**
     * Creates an empty counter for one operation.
     *
     * @param cancellation the token checked at interval boundaries
     * @param operation the short operation name used in a limit failure
     * @throws NullPointerException if {@code cancellation} or {@code operation} is {@code null}
     */
    public StepCounter(@NotNull final Cancellation cancellation, @NotNull final String operation) {
        this(cancellation, operation, 0);
    }

    /**
     * Creates a counter at a supplied value so the overflow boundary can be tested without a multi-billion-step loop.
     *
     * @param cancellation the token checked at interval boundaries
     * @param operation the short operation name used in a limit failure
     * @param initialCount the already completed step count
     * @throws NullPointerException if {@code cancellation} or {@code operation} is {@code null}
     * @throws IllegalArgumentException if {@code initialCount} is negative
     */
    StepCounter(@NotNull final Cancellation cancellation,
            @NotNull final String operation,
            @Range(from = 0, to = Integer.MAX_VALUE) final int initialCount) {
        this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
        this.operation = Objects.requireNonNull(operation, "operation");
        if (initialCount < 0) {
            throw new IllegalArgumentException("initialCount " + initialCount + " must be non-negative");
        }
        this.count = initialCount;
    }

    /**
     * Records one completed step and polls at the next interval boundary.
     *
     * @throws CancelledException if cancellation is observed at an interval boundary
     * @throws IllegalStateException if a step would exceed {@link Integer#MAX_VALUE}
     */
    public void step() {
        if (this.count == Integer.MAX_VALUE) {
            throw new IllegalStateException(
                    "the " + this.operation + " operation visited more than " + Integer.MAX_VALUE + " nodes");
        }
        this.count++;
        if (this.count % CANCELLATION_INTERVAL == 0) {
            this.cancellation.checkCancelled();
        }
    }

    /**
     * Returns the number of completed steps.
     *
     * @return the current count without wrapping
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int count() {
        return this.count;
    }
}
