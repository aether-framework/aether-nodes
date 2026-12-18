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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.time.Duration;
import java.util.Objects;
import java.util.OptionalDouble;

/**
 * Combines independent task-count, worker-age, and post-task heap thresholds for worker recycling.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=recyclePolicy :
 * return RecyclePolicy.afterTasks(500)
 *         .orAge(Duration.ofMinutes(10))
 *         .orHeapAbove(0.7);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * {@link #afterTasks(int)} is the task-count factory. {@link #orAge(Duration)} and
 * {@link #orHeapAbove(double)} return copies that add or replace another trigger. A worker is recycled when any
 * configured trigger is reached. Task count and elapsed age recycle at the threshold; heap use recycles only when it
 * is strictly above the configured fraction of the worker's maximum heap. Missing worker heap statistics are
 * represented by a negative value and never trigger heap-based recycling.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable, compare by value, and are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WorkerPool.Builder#recycle(RecyclePolicy)
 */
public final class RecyclePolicy {

    /**
     * Sentinel indicating that no heap trigger is configured.
     */
    private static final double NO_HEAP_LIMIT = Double.NaN;

    /**
     * Shared documented default policy.
     */
    @NotNull
    private static final RecyclePolicy DEFAULTS = new RecyclePolicy(
            1_000, Duration.ofMinutes(30), 0.75);

    /**
     * Maximum completed tasks before recycling.
     */
    private final int maxTasks;

    /**
     * Maximum elapsed worker age, or {@code null} when disabled.
     */
    @Nullable
    private final Duration maxAge;

    /**
     * Maximum used-heap fraction, or {@link #NO_HEAP_LIMIT} when disabled.
     */
    private final double heapFraction;

    /**
     * Creates one validated immutable policy.
     *
     * @param maxTasks positive task threshold
     * @param maxAge optional positive age threshold
     * @param heapFraction heap threshold or the no-limit sentinel
     */
    private RecyclePolicy(final int maxTasks,
            @Nullable final Duration maxAge,
            final double heapFraction) {
        this.maxTasks = maxTasks;
        this.maxAge = maxAge;
        this.heapFraction = heapFraction;
    }

    /**
     * Returns the shared policy that recycles after 1,000 tasks, 30 minutes, or heap use above 75 percent.
     *
     * @return shared default policy
     */
    @NotNull
    public static RecyclePolicy defaults() {
        return DEFAULTS;
    }

    /**
     * Returns a policy that recycles after every completed task.
     *
     * @return one-task policy without age or heap triggers
     */
    @NotNull
    public static RecyclePolicy afterEveryTask() {
        return afterTasks(1);
    }

    /**
     * Creates a policy with only a positive completed-task threshold.
     *
     * @param tasks number of tasks admitted before recycling
     * @return new task-count policy
     * @throws IllegalArgumentException if {@code tasks} is less than one
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static RecyclePolicy afterTasks(
            @Range(from = 1, to = Integer.MAX_VALUE) final int tasks) {
        if (tasks < 1) {
            throw new IllegalArgumentException("tasks must be positive, but was " + tasks);
        }
        return new RecyclePolicy(tasks, null, NO_HEAP_LIMIT);
    }

    /**
     * Returns a copy with a positive elapsed-age trigger, replacing any prior age trigger.
     *
     * @param age positive age representable in nanoseconds
     * @return new combined policy
     * @throws NullPointerException if {@code age} is {@code null}
     * @throws IllegalArgumentException if {@code age} is not positive or cannot be represented in nanoseconds
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public RecyclePolicy orAge(@NotNull final Duration age) {
        Objects.requireNonNull(age, "age");
        final long nanos;
        try {
            nanos = age.toNanos();
        } catch (final ArithmeticException exception) {
            throw new IllegalArgumentException("age must be representable in nanoseconds, but was " + age, exception);
        }
        if (nanos < 1L) {
            throw new IllegalArgumentException("age must be positive, but was " + age);
        }
        return new RecyclePolicy(this.maxTasks, age, this.heapFraction);
    }

    /**
     * Returns a copy with a used-heap trigger, replacing any prior heap trigger.
     *
     * @param fractionOfMax finite fraction greater than zero and at most one
     * @return new combined policy
     * @throws IllegalArgumentException if the fraction is non-finite, not positive, or greater than one
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public RecyclePolicy orHeapAbove(final double fractionOfMax) {
        if (!Double.isFinite(fractionOfMax) || fractionOfMax <= 0.0 || fractionOfMax > 1.0) {
            throw new IllegalArgumentException(
                    "fractionOfMax must be finite and between 0 (exclusive) and 1 (inclusive), but was "
                            + fractionOfMax);
        }
        return new RecyclePolicy(this.maxTasks, this.maxAge, fractionOfMax);
    }

    /**
     * Returns the completed-task threshold.
     *
     * @return positive maximum task count
     */
    @Range(from = 1, to = Integer.MAX_VALUE)
    public int maxTasks() {
        return this.maxTasks;
    }

    /**
     * Returns the elapsed-age threshold.
     *
     * @return positive age, or {@code null} when age does not trigger recycling
     */
    @Nullable
    public Duration maxAge() {
        return this.maxAge;
    }

    /**
     * Returns the configured used-heap fraction.
     *
     * @return present finite fraction when heap use triggers recycling, otherwise empty
     */
    @NotNull
    public OptionalDouble heapFraction() {
        return Double.isNaN(this.heapFraction)
                ? OptionalDouble.empty()
                : OptionalDouble.of(this.heapFraction);
    }

    /**
     * Tests all configured triggers against one completed run.
     *
     * @param tasksRun number of tasks completed by the worker
     * @param ageNanos elapsed worker age in nanoseconds
     * @param heapUsedAfter post-task heap use, or a negative value when absent
     * @param maxHeapBytes configured worker maximum heap
     * @return {@code true} when at least one recycling trigger is met
     */
    boolean shouldRecycle(final int tasksRun,
            final long ageNanos,
            final long heapUsedAfter,
            final long maxHeapBytes) {
        if (tasksRun >= this.maxTasks) {
            return true;
        }
        if (this.maxAge != null && ageNanos >= this.maxAge.toNanos()) {
            return true;
        }
        return !Double.isNaN(this.heapFraction)
                && heapUsedAfter >= 0L
                && (double) heapUsedAfter > this.heapFraction * (double) maxHeapBytes;
    }

    /**
     * Compares every configured recycling trigger.
     *
     * @param other comparison object
     * @return {@code true} for an equivalent policy
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof RecyclePolicy policy
                && this.maxTasks == policy.maxTasks
                && Objects.equals(this.maxAge, policy.maxAge)
                && Double.compare(this.heapFraction, policy.heapFraction) == 0;
    }

    /**
     * Hashes every field that participates in value equality.
     *
     * @return value hash
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.maxTasks, this.maxAge, this.heapFraction);
    }

    /**
     * Returns all configured triggers in a stable bounded form.
     *
     * @return deterministic policy summary
     */
    @NotNull
    @Override
    public String toString() {
        final String age = this.maxAge == null ? "none" : this.maxAge.toString();
        final String heap = Double.isNaN(this.heapFraction) ? "none" : Double.toString(this.heapFraction);
        return "RecyclePolicy[tasks=" + this.maxTasks + ", age=" + age + ", heap=" + heap + ']';
    }
}
