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

import de.splatgames.aether.nodes.process.isolation.IsolationProtocol;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerFailure;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.time.Duration;
import java.util.Objects;

/**
 * Configures hard worker-JVM limits, host supervision bounds, and a cooperative task budget.
 *
 * <p>The heap, metaspace, direct-memory, code-cache, processor, and evaluation-stack values become worker-JVM or
 * evaluation-thread limits. Worker support threads use a one-mebibyte stack. Wall time, startup time, cancellation
 * grace, frame size, and stderr capture are enforced by the host. {@link #budget()} is cooperative task accounting.
 * Direct-memory exhaustion is reported as {@link WorkerFailure#TASK_BUG}; exhausting the code cache merely disables
 * further JIT compilation and is not a hard-limit outcome.
 *
 * <p>Values are immutable, compare by all twelve fields, and are thread-safe. Every {@code with} method returns a new
 * instance and validates its replacement immediately.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HardLimit
 */
public final class IsolationLimits {

    /**
     * Minimum accepted Java heap size in bytes.
     */
    private static final long MIN_HEAP_BYTES = 16_777_216L;

    /**
     * Minimum accepted metaspace size in bytes.
     */
    private static final long MIN_METASPACE_BYTES = 16_777_216L;

    /**
     * Minimum accepted reserved code-cache size in bytes.
     */
    private static final long MIN_CODE_CACHE_BYTES = 8_388_608L;

    /**
     * Maximum accepted reserved code-cache size in bytes.
     */
    private static final long MAX_CODE_CACHE_BYTES = 2_147_483_648L;

    /**
     * Minimum accepted evaluation-thread stack in bytes.
     */
    private static final long MIN_EVALUATION_STACK_BYTES = 65_536L;

    /**
     * Maximum accepted evaluation-thread stack in bytes.
     */
    private static final long MAX_EVALUATION_STACK_BYTES = 17_179_869_184L;

    /**
     * Minimum accepted frame size in bytes.
     */
    private static final int MIN_FRAME_BYTES = 1_024;

    /**
     * Maximum accepted frame size in bytes.
     */
    private static final int MAX_FRAME_BYTES = 1_073_741_824;

    /**
     * Maximum accepted stderr capture in bytes.
     */
    private static final int MAX_STDERR_TAIL_BYTES = 1_048_576;

    /**
     * Shared immutable defaults.
     */
    @NotNull
    private static final IsolationLimits DEFAULT = new IsolationLimits(
            Duration.ofSeconds(5),
            268_435_456L,
            67_108_864L,
            16_777_216L,
            67_108_864L,
            IsolationProtocol.DEFAULT_EVALUATION_STACK_BYTES,
            1,
            16_777_216,
            65_536,
            Duration.ofSeconds(10),
            Duration.ofMillis(500),
            IsolationBudget.defaults());

    /**
     * Host wall-clock limit for one task run.
     */
    @NotNull
    private final Duration wallTime;

    /**
     * Worker maximum Java heap in bytes.
     */
    private final long heapBytes;

    /**
     * Worker maximum metaspace in bytes.
     */
    private final long metaspaceBytes;

    /**
     * Worker maximum direct-memory allocation in bytes.
     */
    private final long directMemoryBytes;

    /**
     * Worker reserved code cache in bytes.
     */
    private final long codeCacheBytes;

    /**
     * Evaluation-thread stack in bytes.
     */
    private final long evaluationStackBytes;

    /**
     * Processor count exposed to the worker JVM.
     */
    private final int processors;

    /**
     * Maximum Content-Length body in bytes.
     */
    private final int maxFrameBytes;

    /**
     * Maximum captured standard-error tail in bytes.
     */
    private final int stderrTailBytes;

    /**
     * Launch-through-initialization timeout.
     */
    @NotNull
    private final Duration startTimeout;

    /**
     * Grace period for cooperative cancellation and exit.
     */
    @NotNull
    private final Duration cancelGrace;

    /**
     * Default deterministic cooperative task budget.
     */
    @NotNull
    private final IsolationBudget budget;

    /**
     * Creates one validated immutable configuration.
     *
     * @param wallTime positive per-run wall time
     * @param heapBytes worker heap bytes
     * @param metaspaceBytes worker metaspace bytes
     * @param directMemoryBytes worker direct-memory bytes
     * @param codeCacheBytes worker reserved code-cache bytes
     * @param evaluationStackBytes evaluation-thread stack bytes
     * @param processors exposed processor count
     * @param maxFrameBytes maximum frame body bytes
     * @param stderrTailBytes stderr tail capture bytes
     * @param startTimeout positive launch and initialization timeout
     * @param cancelGrace non-negative cancellation grace
     * @param budget default cooperative task budget
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if a value lies outside its accepted range
     */
    private IsolationLimits(@NotNull final Duration wallTime,
            final long heapBytes,
            final long metaspaceBytes,
            final long directMemoryBytes,
            final long codeCacheBytes,
            final long evaluationStackBytes,
            final int processors,
            final int maxFrameBytes,
            final int stderrTailBytes,
            @NotNull final Duration startTimeout,
            @NotNull final Duration cancelGrace,
            @NotNull final IsolationBudget budget) {
        this.wallTime = requirePositive(wallTime, "wallTime");
        this.heapBytes = requireRange(heapBytes, MIN_HEAP_BYTES, Long.MAX_VALUE, "heapBytes");
        this.metaspaceBytes = requireRange(
                metaspaceBytes, MIN_METASPACE_BYTES, Long.MAX_VALUE, "metaspaceBytes");
        this.directMemoryBytes = requireRange(directMemoryBytes, 0L, Long.MAX_VALUE, "directMemoryBytes");
        this.codeCacheBytes = requireRange(
                codeCacheBytes, MIN_CODE_CACHE_BYTES, MAX_CODE_CACHE_BYTES, "codeCacheBytes");
        this.evaluationStackBytes = requireRange(
                evaluationStackBytes,
                MIN_EVALUATION_STACK_BYTES,
                MAX_EVALUATION_STACK_BYTES,
                "evaluationStackBytes");
        this.processors = requireRange(processors, 1, 1_024, "processors");
        this.maxFrameBytes = requireRange(maxFrameBytes, MIN_FRAME_BYTES, MAX_FRAME_BYTES, "maxFrameBytes");
        this.stderrTailBytes = requireRange(stderrTailBytes, 0, MAX_STDERR_TAIL_BYTES, "stderrTailBytes");
        this.startTimeout = requirePositive(startTimeout, "startTimeout");
        this.cancelGrace = requireNonNegative(cancelGrace, "cancelGrace");
        this.budget = Objects.requireNonNull(budget, "budget");
    }

    /**
     * Returns the shared default limits.
     *
     * @return the immutable default instance
     */
    @NotNull
    @Contract(pure = true)
    public static IsolationLimits defaults() {
        return DEFAULT;
    }

    /**
     * Returns the host wall-clock limit for one task run.
     *
     * @return the positive duration, defaulting to five seconds
     */
    @NotNull
    public Duration wallTime() {
        return this.wallTime;
    }

    /**
     * Returns a copy with a different wall-clock limit.
     *
     * @param wallTime positive duration representable in nanoseconds
     * @return a new limits instance
     * @throws NullPointerException if {@code wallTime} is {@code null}
     * @throws IllegalArgumentException if {@code wallTime} is zero, negative, or overflows nanoseconds
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public IsolationLimits withWallTime(@NotNull final Duration wallTime) {
        return copy(wallTime, this.heapBytes, this.metaspaceBytes, this.directMemoryBytes, this.codeCacheBytes,
                this.evaluationStackBytes, this.processors, this.maxFrameBytes, this.stderrTailBytes, this.startTimeout,
                this.cancelGrace, this.budget);
    }

    /**
     * Returns the worker maximum Java heap in bytes.
     *
     * @return value from 16,777,216 through {@link Long#MAX_VALUE}
     */
    @Range(from = MIN_HEAP_BYTES, to = Long.MAX_VALUE)
    public long heapBytes() {
        return this.heapBytes;
    }

    /**
     * Returns a copy with a different Java heap limit.
     *
     * @param heapBytes replacement from 16,777,216 through {@link Long#MAX_VALUE}
     * @return a new limits instance
     * @throws IllegalArgumentException if {@code heapBytes} is outside the accepted range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public IsolationLimits withHeapBytes(@Range(from = MIN_HEAP_BYTES, to = Long.MAX_VALUE) final long heapBytes) {
        return copy(this.wallTime, heapBytes, this.metaspaceBytes, this.directMemoryBytes, this.codeCacheBytes,
                this.evaluationStackBytes, this.processors, this.maxFrameBytes, this.stderrTailBytes, this.startTimeout,
                this.cancelGrace, this.budget);
    }

    /**
     * Returns the worker maximum metaspace in bytes.
     *
     * @return value from 16,777,216 through {@link Long#MAX_VALUE}
     */
    @Range(from = MIN_METASPACE_BYTES, to = Long.MAX_VALUE)
    public long metaspaceBytes() {
        return this.metaspaceBytes;
    }

    /**
     * Returns a copy with a different metaspace limit.
     *
     * @param metaspaceBytes replacement from 16,777,216 through {@link Long#MAX_VALUE}
     * @return a new limits instance
     * @throws IllegalArgumentException if {@code metaspaceBytes} is outside the accepted range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public IsolationLimits withMetaspaceBytes(
            @Range(from = MIN_METASPACE_BYTES, to = Long.MAX_VALUE) final long metaspaceBytes) {
        return copy(this.wallTime, this.heapBytes, metaspaceBytes, this.directMemoryBytes, this.codeCacheBytes,
                this.evaluationStackBytes, this.processors, this.maxFrameBytes, this.stderrTailBytes, this.startTimeout,
                this.cancelGrace, this.budget);
    }

    /**
     * Returns the worker maximum direct-memory allocation in bytes.
     *
     * @return non-negative byte count
     */
    @Range(from = 0, to = Long.MAX_VALUE)
    public long directMemoryBytes() {
        return this.directMemoryBytes;
    }

    /**
     * Returns a copy with a different direct-memory limit.
     *
     * @param directMemoryBytes non-negative replacement byte count
     * @return a new limits instance
     * @throws IllegalArgumentException if {@code directMemoryBytes} is negative
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public IsolationLimits withDirectMemoryBytes(
            @Range(from = 0, to = Long.MAX_VALUE) final long directMemoryBytes) {
        return copy(this.wallTime, this.heapBytes, this.metaspaceBytes, directMemoryBytes, this.codeCacheBytes,
                this.evaluationStackBytes, this.processors, this.maxFrameBytes, this.stderrTailBytes, this.startTimeout,
                this.cancelGrace, this.budget);
    }

    /**
     * Returns the worker reserved code-cache size in bytes.
     *
     * @return value from 8,388,608 through 2,147,483,648
     */
    @Range(from = MIN_CODE_CACHE_BYTES, to = MAX_CODE_CACHE_BYTES)
    public long codeCacheBytes() {
        return this.codeCacheBytes;
    }

    /**
     * Returns a copy with a different reserved code-cache size.
     *
     * @param codeCacheBytes replacement from 8,388,608 through 2,147,483,648
     * @return a new limits instance
     * @throws IllegalArgumentException if {@code codeCacheBytes} is outside the accepted range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public IsolationLimits withCodeCacheBytes(
            @Range(from = MIN_CODE_CACHE_BYTES, to = MAX_CODE_CACHE_BYTES) final long codeCacheBytes) {
        return copy(this.wallTime, this.heapBytes, this.metaspaceBytes, this.directMemoryBytes, codeCacheBytes,
                this.evaluationStackBytes, this.processors, this.maxFrameBytes, this.stderrTailBytes, this.startTimeout,
                this.cancelGrace, this.budget);
    }

    /**
     * Returns the evaluation-thread stack size in bytes.
     *
     * @return value from 65,536 through 17,179,869,184
     */
    @Range(from = MIN_EVALUATION_STACK_BYTES, to = MAX_EVALUATION_STACK_BYTES)
    public long evaluationStackBytes() {
        return this.evaluationStackBytes;
    }

    /**
     * Returns a copy with a different evaluation-thread stack size.
     *
     * @param evaluationStackBytes replacement from 65,536 through 17,179,869,184
     * @return a new limits instance
     * @throws IllegalArgumentException if {@code evaluationStackBytes} is outside the accepted range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public IsolationLimits withEvaluationStackBytes(
            @Range(from = MIN_EVALUATION_STACK_BYTES, to = MAX_EVALUATION_STACK_BYTES)
            final long evaluationStackBytes) {
        return copy(this.wallTime, this.heapBytes, this.metaspaceBytes, this.directMemoryBytes, this.codeCacheBytes,
                evaluationStackBytes, this.processors, this.maxFrameBytes, this.stderrTailBytes, this.startTimeout,
                this.cancelGrace, this.budget);
    }

    /**
     * Returns the processor count exposed to the worker JVM.
     *
     * @return value from one through 1,024
     */
    @Range(from = 1, to = 1_024)
    public int processors() {
        return this.processors;
    }

    /**
     * Returns a copy with a different exposed processor count.
     *
     * @param processors replacement from one through 1,024
     * @return a new limits instance
     * @throws IllegalArgumentException if {@code processors} is outside the accepted range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public IsolationLimits withProcessors(@Range(from = 1, to = 1_024) final int processors) {
        return copy(this.wallTime, this.heapBytes, this.metaspaceBytes, this.directMemoryBytes, this.codeCacheBytes,
                this.evaluationStackBytes, processors, this.maxFrameBytes, this.stderrTailBytes, this.startTimeout,
                this.cancelGrace, this.budget);
    }

    /**
     * Returns the largest accepted JSON-RPC frame body in bytes.
     *
     * @return value from 1,024 through 1,073,741,824
     */
    @Range(from = MIN_FRAME_BYTES, to = MAX_FRAME_BYTES)
    public int maxFrameBytes() {
        return this.maxFrameBytes;
    }

    /**
     * Returns a copy with a different frame-body limit.
     *
     * @param maxFrameBytes replacement from 1,024 through 1,073,741,824
     * @return a new limits instance
     * @throws IllegalArgumentException if {@code maxFrameBytes} is outside the accepted range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public IsolationLimits withMaxFrameBytes(
            @Range(from = MIN_FRAME_BYTES, to = MAX_FRAME_BYTES) final int maxFrameBytes) {
        return copy(this.wallTime, this.heapBytes, this.metaspaceBytes, this.directMemoryBytes, this.codeCacheBytes,
                this.evaluationStackBytes, this.processors, maxFrameBytes, this.stderrTailBytes, this.startTimeout,
                this.cancelGrace, this.budget);
    }

    /**
     * Returns the maximum captured worker standard-error tail in bytes.
     *
     * @return value from zero through 1,048,576; zero disables capture
     */
    @Range(from = 0, to = MAX_STDERR_TAIL_BYTES)
    public int stderrTailBytes() {
        return this.stderrTailBytes;
    }

    /**
     * Returns a copy with a different standard-error capture limit.
     *
     * @param stderrTailBytes replacement from zero through 1,048,576
     * @return a new limits instance
     * @throws IllegalArgumentException if {@code stderrTailBytes} is outside the accepted range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public IsolationLimits withStderrTailBytes(
            @Range(from = 0, to = MAX_STDERR_TAIL_BYTES) final int stderrTailBytes) {
        return copy(this.wallTime, this.heapBytes, this.metaspaceBytes, this.directMemoryBytes, this.codeCacheBytes,
                this.evaluationStackBytes, this.processors, this.maxFrameBytes, stderrTailBytes, this.startTimeout,
                this.cancelGrace, this.budget);
    }

    /**
     * Returns the launch-through-initialization timeout.
     *
     * @return the positive duration, defaulting to ten seconds
     */
    @NotNull
    public Duration startTimeout() {
        return this.startTimeout;
    }

    /**
     * Returns a copy with a different startup timeout.
     *
     * @param startTimeout positive duration representable in nanoseconds
     * @return a new limits instance
     * @throws NullPointerException if {@code startTimeout} is {@code null}
     * @throws IllegalArgumentException if {@code startTimeout} is zero, negative, or overflows nanoseconds
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public IsolationLimits withStartTimeout(@NotNull final Duration startTimeout) {
        return copy(this.wallTime, this.heapBytes, this.metaspaceBytes, this.directMemoryBytes, this.codeCacheBytes,
                this.evaluationStackBytes, this.processors, this.maxFrameBytes, this.stderrTailBytes, startTimeout,
                this.cancelGrace, this.budget);
    }

    /**
     * Returns the grace period used for cooperative cancellation and worker exit.
     *
     * @return non-negative duration, defaulting to 500 milliseconds
     */
    @NotNull
    public Duration cancelGrace() {
        return this.cancelGrace;
    }

    /**
     * Returns a copy with a different cancellation grace period.
     *
     * @param cancelGrace non-negative duration representable in nanoseconds
     * @return a new limits instance
     * @throws NullPointerException if {@code cancelGrace} is {@code null}
     * @throws IllegalArgumentException if {@code cancelGrace} is negative or overflows nanoseconds
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public IsolationLimits withCancelGrace(@NotNull final Duration cancelGrace) {
        return copy(this.wallTime, this.heapBytes, this.metaspaceBytes, this.directMemoryBytes, this.codeCacheBytes,
                this.evaluationStackBytes, this.processors, this.maxFrameBytes, this.stderrTailBytes, this.startTimeout,
                cancelGrace, this.budget);
    }

    /**
     * Returns the default deterministic cooperative task budget.
     *
     * @return the non-null immutable budget
     */
    @NotNull
    public IsolationBudget budget() {
        return this.budget;
    }

    /**
     * Returns a copy with a different cooperative budget.
     *
     * @param budget replacement budget
     * @return a new limits instance
     * @throws NullPointerException if {@code budget} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public IsolationLimits withBudget(@NotNull final IsolationBudget budget) {
        return copy(this.wallTime, this.heapBytes, this.metaspaceBytes, this.directMemoryBytes, this.codeCacheBytes,
                this.evaluationStackBytes, this.processors, this.maxFrameBytes, this.stderrTailBytes, this.startTimeout,
                this.cancelGrace, budget);
    }

    /**
     * Compares every configured limit and the cooperative budget.
     *
     * @param other object to compare
     * @return {@code true} when every field is equal
     */
    @Override
    public boolean equals(@org.jetbrains.annotations.Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof IsolationLimits limits)) {
            return false;
        }
        return this.heapBytes == limits.heapBytes
                && this.metaspaceBytes == limits.metaspaceBytes
                && this.directMemoryBytes == limits.directMemoryBytes
                && this.codeCacheBytes == limits.codeCacheBytes
                && this.evaluationStackBytes == limits.evaluationStackBytes
                && this.processors == limits.processors
                && this.maxFrameBytes == limits.maxFrameBytes
                && this.stderrTailBytes == limits.stderrTailBytes
                && this.wallTime.equals(limits.wallTime)
                && this.startTimeout.equals(limits.startTimeout)
                && this.cancelGrace.equals(limits.cancelGrace)
                && this.budget.equals(limits.budget);
    }

    /**
     * Hashes all configured fields so distinct supervision settings do not collapse into one bucket.
     *
     * @return deterministic field hash
     */
    @Override
    public int hashCode() {
        return Objects.hash(
                this.wallTime,
                this.heapBytes,
                this.metaspaceBytes,
                this.directMemoryBytes,
                this.codeCacheBytes,
                this.evaluationStackBytes,
                this.processors,
                this.maxFrameBytes,
                this.stderrTailBytes,
                this.startTimeout,
                this.cancelGrace,
                this.budget);
    }

    /**
     * Returns a bounded representation containing every configured field.
     *
     * @return deterministic configuration text
     */
    @NotNull
    @Override
    public String toString() {
        return "IsolationLimits[wallTime=" + this.wallTime
                + ", heapBytes=" + this.heapBytes
                + ", metaspaceBytes=" + this.metaspaceBytes
                + ", directMemoryBytes=" + this.directMemoryBytes
                + ", codeCacheBytes=" + this.codeCacheBytes
                + ", evaluationStackBytes=" + this.evaluationStackBytes
                + ", processors=" + this.processors
                + ", maxFrameBytes=" + this.maxFrameBytes
                + ", stderrTailBytes=" + this.stderrTailBytes
                + ", startTimeout=" + this.startTimeout
                + ", cancelGrace=" + this.cancelGrace
                + ", budget=" + this.budget + ']';
    }

    /**
     * Centralizes copy construction so every wither passes all twelve fields in one stable order.
     *
     * @param wallTime wall-clock limit
     * @param heapBytes heap limit
     * @param metaspaceBytes metaspace limit
     * @param directMemoryBytes direct-memory limit
     * @param codeCacheBytes code-cache limit
     * @param evaluationStackBytes evaluation stack
     * @param processors processor count
     * @param maxFrameBytes frame limit
     * @param stderrTailBytes stderr capture
     * @param startTimeout startup timeout
     * @param cancelGrace cancellation grace
     * @param budget cooperative budget
     * @return a new validated limits instance
     */
    @NotNull
    private static IsolationLimits copy(@NotNull final Duration wallTime,
            final long heapBytes,
            final long metaspaceBytes,
            final long directMemoryBytes,
            final long codeCacheBytes,
            final long evaluationStackBytes,
            final int processors,
            final int maxFrameBytes,
            final int stderrTailBytes,
            @NotNull final Duration startTimeout,
            @NotNull final Duration cancelGrace,
            @NotNull final IsolationBudget budget) {
        return new IsolationLimits(wallTime, heapBytes, metaspaceBytes, directMemoryBytes, codeCacheBytes,
                evaluationStackBytes, processors, maxFrameBytes, stderrTailBytes, startTimeout, cancelGrace, budget);
    }

    /**
     * Validates a duration that must be positive and representable in nanoseconds.
     *
     * @param value duration to validate
     * @param name configuration field name
     * @return the validated duration
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if the duration is not positive or overflows nanoseconds
     */
    @NotNull
    private static Duration requirePositive(@NotNull final Duration value, @NotNull final String name) {
        Objects.requireNonNull(value, name);
        if (value.isNegative() || value.isZero()) {
            throw new IllegalArgumentException(name + " must be positive, but was " + value);
        }
        requireNanos(value, name);
        return value;
    }

    /**
     * Validates a duration that may be zero and must be representable in nanoseconds.
     *
     * @param value duration to validate
     * @param name configuration field name
     * @return the validated duration
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if the duration is negative or overflows nanoseconds
     */
    @NotNull
    private static Duration requireNonNegative(@NotNull final Duration value, @NotNull final String name) {
        Objects.requireNonNull(value, name);
        if (value.isNegative()) {
            throw new IllegalArgumentException(name + " must not be negative, but was " + value);
        }
        requireNanos(value, name);
        return value;
    }

    /**
     * Converts once to reject durations whose nanosecond representation overflows.
     *
     * @param value duration to check
     * @param name configuration field name
     * @throws IllegalArgumentException if the duration is negative or overflows nanoseconds
     */
    private static void requireNanos(@NotNull final Duration value, @NotNull final String name) {
        try {
            final long nanoseconds = value.toNanos();
            if (nanoseconds < 0L) {
                throw new IllegalArgumentException(name + " must not be negative, but was " + value);
            }
        } catch (final ArithmeticException exception) {
            throw new IllegalArgumentException(name + " must be representable in nanoseconds, but was " + value,
                    exception);
        }
    }

    /**
     * Validates an inclusive long range while naming the rejected value.
     *
     * @param value value to validate
     * @param minimum inclusive minimum
     * @param maximum inclusive maximum
     * @param name configuration field name
     * @return the validated value
     * @throws IllegalArgumentException if {@code value} lies outside the inclusive range
     */
    private static long requireRange(final long value,
            final long minimum,
            final long maximum,
            @NotNull final String name) {
        if (value < minimum || value > maximum) {
            throw new IllegalArgumentException(name + " must be between " + minimum + " and " + maximum
                    + ", but was " + value);
        }
        return value;
    }

    /**
     * Validates an inclusive integer range while naming the rejected value.
     *
     * @param value value to validate
     * @param minimum inclusive minimum
     * @param maximum inclusive maximum
     * @param name configuration field name
     * @return the validated value
     * @throws IllegalArgumentException if {@code value} lies outside the inclusive range
     */
    private static int requireRange(final int value,
            final int minimum,
            final int maximum,
            @NotNull final String name) {
        if (value < minimum || value > maximum) {
            throw new IllegalArgumentException(name + " must be between " + minimum + " and " + maximum
                    + ", but was " + value);
        }
        return value;
    }
}
