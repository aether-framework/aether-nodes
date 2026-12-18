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

import org.jetbrains.annotations.Range;

/**
 * Reports one immutable snapshot of worker-pool occupancy and lifetime counters.
 *
 * <p>{@code workers} counts slots that are launching, idle, busy, or shutting down. A slot remains counted until its
 * process has exited or been killed, so it also bounds live child JVMs. {@code idle} counts ready workers without a
 * task, including workers not yet bound to a task key and configuration. {@code queued} counts tasks waiting for
 * assignment; a task assigned to a launching worker is not queued.
 *
 * <p>{@code started} counts successfully launched worker processes. {@code recycled} counts workers retired while the
 * pool is open because of policy thresholds, non-reusable nonfailure results, task cancellation before readiness, or
 * replacement for another task binding. {@code failed} counts launch and start failures, worker-failure results, and
 * unhealthy idle workers. Idle shrinking and pool close change neither retirement counter.
 *
 * <h2>Thread safety</h2>
 * Snapshots are immutable, compare by value, and are thread-safe.
 *
 * @param workers worker slots in use
 * @param idle ready workers without an assigned task
 * @param queued tasks waiting for assignment
 * @param started successfully launched worker processes
 * @param recycled nonfailure retirements while the pool was open
 * @param failed failure retirements while the pool was open
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WorkerPool#statistics()
 */
public record PoolStatistics(@Range(from = 0, to = 1_024) int workers,
        @Range(from = 0, to = 1_024) int idle,
        @Range(from = 0, to = Integer.MAX_VALUE) int queued,
        @Range(from = 0, to = Long.MAX_VALUE) long started,
        @Range(from = 0, to = Long.MAX_VALUE) long recycled,
        @Range(from = 0, to = Long.MAX_VALUE) long failed) {

    /**
     * Rejects negative counters, worker counts above the pool limit, and an idle count greater than the worker count.
     *
     * @throws IllegalArgumentException if a component is negative, {@code workers} or {@code idle} exceeds 1,024, or
     *         {@code idle > workers}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public PoolStatistics {
        if (workers < 0 || workers > 1_024) {
            throw new IllegalArgumentException("workers must be between 0 and 1024, but was " + workers);
        }
        if (idle < 0 || idle > 1_024) {
            throw new IllegalArgumentException("idle must be between 0 and 1024, but was " + idle);
        }
        if (queued < 0) {
            throw new IllegalArgumentException("queued must not be negative, but was " + queued);
        }
        if (started < 0L) {
            throw new IllegalArgumentException("started must not be negative, but was " + started);
        }
        if (recycled < 0L) {
            throw new IllegalArgumentException("recycled must not be negative, but was " + recycled);
        }
        if (failed < 0L) {
            throw new IllegalArgumentException("failed must not be negative, but was " + failed);
        }
        if (idle > workers) {
            throw new IllegalArgumentException(
                    "idle must not be greater than workers, but was " + idle + " > " + workers);
        }
    }
}
