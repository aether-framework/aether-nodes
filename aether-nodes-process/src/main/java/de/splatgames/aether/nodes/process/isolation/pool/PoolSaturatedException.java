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

package de.splatgames.aether.nodes.process.isolation.pool;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.io.Serial;
import java.util.concurrent.RejectedExecutionException;

/**
 * Reports asynchronous submission rejection because the bounded worker-pool queue is full.
 *
 * <p>The exception completes only the rejected task's future. Existing queued and running tasks are unaffected.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WorkerPool.Builder#maxQueued(int)
 */
public final class PoolSaturatedException extends RejectedExecutionException {

    /**
     * Stable serialization identifier.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Queue bound captured by the rejection.
     */
    private final int maxQueued;

    /**
     * Creates one rejection naming the configured waiting-task bound.
     *
     * @param maxQueued configured queue bound
     * @throws IllegalArgumentException if {@code maxQueued} is outside zero through 1,000,000
     */
    public PoolSaturatedException(@Range(from = 0, to = 1_000_000) final int maxQueued) {
        super(message(maxQueued));
        this.maxQueued = maxQueued;
    }

    /**
     * Returns the configured waiting-task bound.
     *
     * @return value from zero through 1,000,000
     */
    @Range(from = 0, to = 1_000_000)
    public int maxQueued() {
        return this.maxQueued;
    }

    /**
     * Validates and formats the stable rejection message before superclass construction.
     *
     * @param maxQueued configured queue bound
     * @return stable message
     * @throws IllegalArgumentException if {@code maxQueued} is outside zero through 1,000,000
     */
    @NotNull
    private static String message(final int maxQueued) {
        if (maxQueued < 0 || maxQueued > 1_000_000) {
            throw new IllegalArgumentException(
                    "maxQueued must be between 0 and 1000000, but was " + maxQueued);
        }
        return "the worker pool queue is full: " + maxQueued + " tasks are already waiting";
    }
}
