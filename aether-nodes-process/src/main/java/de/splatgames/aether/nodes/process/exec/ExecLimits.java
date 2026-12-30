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

package de.splatgames.aether.nodes.process.exec;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.Objects;

/**
 * Configures time, capture-memory, and combined-output bounds for one process execution.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=boundedRun :
 * final Command command = Command.of(program, "-version");
 * final ExecLimits limits = ExecLimits.defaults()
 *         .withTimeout(Duration.ofSeconds(10))
 *         .withMaxOutputBytes(1_048_576);
 * try (CancellationSource source = CancellationSource.create()) {
 *     final ExecResult result = Exec.run(command, limits, source.token());
 *     return switch (result.outcome()) {
 *         case ExecOutcome.Exited(final int code) -> "exited " + code;
 *         case ExecOutcome.TimedOut _ -> "timed out";
 *         case ExecOutcome.Cancelled _ -> "cancelled";
 *         case ExecOutcome.OutputLimitExceeded _ -> "too much output";
 *         case ExecOutcome.FailedToStart(final StartFailure reason, _) -> "not started: " + reason;
 *     };
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Defaults</h2>
 * The timeout is 60 seconds, normal-termination and forcible-wait periods are each 2 seconds, and the post-exit drain
 * grace is 250 milliseconds. Capture uses {@link CapturePolicy#defaults()}; the combined stdout and stderr cap is
 * {@value #DEFAULT_MAX_OUTPUT_BYTES} bytes. {@link #UNLIMITED} disables only the output cap. A {@code null} timeout
 * disables the execution deadline.
 *
 * <h2>Thread safety</h2>
 * Values are immutable and thread-safe. Every wither returns a new value; {@link #defaults()} returns a shared
 * instance.
 * Durations are restricted to exact nanosecond representations because all internal deadlines use monotonic
 * nanoseconds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Exec
 */
public final class ExecLimits {

    /**
     * Default process completion timeout.
     */
    @NotNull
    public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(60);

    /**
     * Default grace after normal termination is requested.
     */
    @NotNull
    public static final Duration DEFAULT_KILL_GRACE = Duration.ofSeconds(2);

    /**
     * Default wait after forcible termination is requested.
     */
    @NotNull
    public static final Duration DEFAULT_KILL_WAIT = Duration.ofSeconds(2);

    /**
     * Default wait for capture pumps after direct-child exit.
     */
    @NotNull
    public static final Duration DEFAULT_DRAIN_GRACE = Duration.ofMillis(250);

    /**
     * Default combined stdout and stderr byte cap.
     */
    public static final long DEFAULT_MAX_OUTPUT_BYTES = 268_435_456L;

    /**
     * Sentinel disabling the combined output cap.
     */
    public static final long UNLIMITED = -1L;

    /**
     * Shared default configuration.
     */
    @NotNull
    private static final ExecLimits DEFAULTS = new ExecLimits(
            DEFAULT_TIMEOUT,
            DEFAULT_KILL_GRACE,
            DEFAULT_KILL_WAIT,
            DEFAULT_DRAIN_GRACE,
            CapturePolicy.defaults(),
            DEFAULT_MAX_OUTPUT_BYTES);

    /**
     * Optional process completion timeout.
     */
    @Nullable
    private final Duration timeout;

    /**
     * Normal-termination grace.
     */
    @NotNull
    private final Duration killGrace;

    /**
     * Forcible-termination wait.
     */
    @NotNull
    private final Duration killWait;

    /**
     * Post-exit stream drain grace.
     */
    @NotNull
    private final Duration drainGrace;

    /**
     * Per-stream retained-byte policy.
     */
    @NotNull
    private final CapturePolicy capture;

    /**
     * Combined output cap or {@link #UNLIMITED}.
     */
    private final long maxOutputBytes;

    /**
     * Creates one already validated immutable configuration.
     *
     * @param timeout optional positive timeout
     * @param killGrace non-negative normal-termination grace
     * @param killWait non-negative forcible-termination wait
     * @param drainGrace non-negative stream-drain grace
     * @param capture capture policy
     * @param maxOutputBytes output cap or {@link #UNLIMITED}
     */
    private ExecLimits(@Nullable final Duration timeout,
            @NotNull final Duration killGrace,
            @NotNull final Duration killWait,
            @NotNull final Duration drainGrace,
            @NotNull final CapturePolicy capture,
            final long maxOutputBytes) {
        this.timeout = timeout;
        this.killGrace = killGrace;
        this.killWait = killWait;
        this.drainGrace = drainGrace;
        this.capture = capture;
        this.maxOutputBytes = maxOutputBytes;
    }

    /**
     * Returns the shared default configuration.
     *
     * @return the default immutable limits by identity
     */
    @NotNull
    @Contract(pure = true)
    public static ExecLimits defaults() {
        return DEFAULTS;
    }

    /**
     * Returns a copy with a different process completion timeout.
     *
     * @param timeout the positive timeout, or {@code null} for no deadline
     * @return a new immutable configuration
     * @throws IllegalArgumentException if a non-null value is zero, negative, or overflows nanoseconds
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public ExecLimits withTimeout(@Nullable final Duration timeout) {
        if (timeout != null) {
            requireDuration("timeout", timeout, false);
        }
        return new ExecLimits(
                timeout, this.killGrace, this.killWait, this.drainGrace, this.capture, this.maxOutputBytes);
    }

    /**
     * Returns a copy with a different normal-termination grace.
     *
     * @param grace the non-negative grace; zero escalates immediately
     * @return a new immutable configuration
     * @throws NullPointerException if {@code grace} is {@code null}
     * @throws IllegalArgumentException if {@code grace} is negative or overflows nanoseconds
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public ExecLimits withKillGrace(@NotNull final Duration grace) {
        requireDuration("grace", grace, true);
        return new ExecLimits(this.timeout, grace, this.killWait, this.drainGrace, this.capture, this.maxOutputBytes);
    }

    /**
     * Returns a copy with a different wait after forcible termination.
     *
     * <p>The same wait applies once more to a child whose exit code is known but which has not ended completely,
     * whether or not it was killed. Until then the child can hold its files, which is common on Windows. When the wait
     * is over, the run settles without that end.
     *
     * @param wait the non-negative wait; zero counts survivors immediately and does not wait for the complete end
     * @return a new immutable configuration
     * @throws NullPointerException if {@code wait} is {@code null}
     * @throws IllegalArgumentException if {@code wait} is negative or overflows nanoseconds
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public ExecLimits withKillWait(@NotNull final Duration wait) {
        requireDuration("wait", wait, true);
        return new ExecLimits(this.timeout, this.killGrace, wait, this.drainGrace, this.capture, this.maxOutputBytes);
    }

    /**
     * Returns a copy with a different post-exit stream drain grace.
     *
     * @param grace the non-negative grace; zero checks lingering writers immediately
     * @return a new immutable configuration
     * @throws NullPointerException if {@code grace} is {@code null}
     * @throws IllegalArgumentException if {@code grace} is negative or overflows nanoseconds
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public ExecLimits withDrainGrace(@NotNull final Duration grace) {
        requireDuration("grace", grace, true);
        return new ExecLimits(this.timeout, this.killGrace, this.killWait, grace, this.capture, this.maxOutputBytes);
    }

    /**
     * Returns a copy with different per-stream retained-byte bounds.
     *
     * @param capture the capture policy
     * @return a new immutable configuration
     * @throws NullPointerException if {@code capture} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public ExecLimits withCapture(@NotNull final CapturePolicy capture) {
        return new ExecLimits(
                this.timeout,
                this.killGrace,
                this.killWait,
                this.drainGrace,
                Objects.requireNonNull(capture, "capture"),
                this.maxOutputBytes);
    }

    /**
     * Returns a copy with a different combined stdout and stderr byte cap.
     *
     * @param bytes a non-negative cap, or {@link #UNLIMITED}
     * @return a new immutable configuration
     * @throws IllegalArgumentException if {@code bytes} is below {@link #UNLIMITED}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public ExecLimits withMaxOutputBytes(final long bytes) {
        if (bytes < UNLIMITED) {
            throw new IllegalArgumentException("bytes must be -1 or non-negative, but was " + bytes);
        }
        return new ExecLimits(this.timeout, this.killGrace, this.killWait, this.drainGrace, this.capture, bytes);
    }

    /**
     * Returns the process completion timeout.
     *
     * @return the positive timeout, or {@code null} when no deadline is scheduled
     */
    @Nullable
    @Contract(pure = true)
    public Duration timeout() {
        return this.timeout;
    }

    /**
     * Returns the normal-termination grace.
     *
     * @return the non-negative duration
     */
    @NotNull
    @Contract(pure = true)
    public Duration killGrace() {
        return this.killGrace;
    }

    /**
     * Returns the wait after forcible termination and for a child with a known exit code to end completely.
     *
     * @return the non-negative duration
     */
    @NotNull
    @Contract(pure = true)
    public Duration killWait() {
        return this.killWait;
    }

    /**
     * Returns the post-exit stream drain grace.
     *
     * @return the non-negative duration
     */
    @NotNull
    @Contract(pure = true)
    public Duration drainGrace() {
        return this.drainGrace;
    }

    /**
     * Returns the retained-byte policy applied independently to stdout and stderr.
     *
     * @return the immutable capture policy
     */
    @NotNull
    @Contract(pure = true)
    public CapturePolicy capture() {
        return this.capture;
    }

    /**
     * Returns the combined stdout and stderr byte cap.
     *
     * @return a non-negative cap, or {@link #UNLIMITED}
     */
    @Contract(pure = true)
    public long maxOutputBytes() {
        return this.maxOutputBytes;
    }

    /**
     * Compares every configured duration, capture bound, and output cap.
     *
     * @param other the candidate value
     * @return {@code true} for identical configurations
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof ExecLimits limits
                && Objects.equals(this.timeout, limits.timeout)
                && this.killGrace.equals(limits.killGrace)
                && this.killWait.equals(limits.killWait)
                && this.drainGrace.equals(limits.drainGrace)
                && this.capture.equals(limits.capture)
                && this.maxOutputBytes == limits.maxOutputBytes;
    }

    /**
     * Computes a deterministic hash from every configured value.
     *
     * @return the configuration hash
     */
    @Override
    public int hashCode() {
        return Objects.hash(
                this.timeout,
                this.killGrace,
                this.killWait,
                this.drainGrace,
                this.capture,
                this.maxOutputBytes);
    }

    /**
     * Returns a bounded locale-independent field description.
     *
     * @return the stable configuration text
     */
    @NotNull
    @Override
    public String toString() {
        final String timeoutText = this.timeout == null ? "none" : ExecDiagnostics.formatDuration(this.timeout);
        return "ExecLimits[timeout=" + timeoutText
                + ", killGrace=" + ExecDiagnostics.formatDuration(this.killGrace)
                + ", killWait=" + ExecDiagnostics.formatDuration(this.killWait)
                + ", drainGrace=" + ExecDiagnostics.formatDuration(this.drainGrace)
                + ", capture=" + this.capture.headBytes() + '+' + this.capture.tailBytes()
                + ", maxOutputBytes=" + this.maxOutputBytes + ']';
    }

    /**
     * Validates duration sign and exact monotonic-clock representation.
     *
     * @param name the public parameter name
     * @param duration the candidate duration
     * @param zeroAllowed whether zero is legal
     * @throws NullPointerException if {@code duration} is {@code null}
     * @throws IllegalArgumentException if the value violates the requested range or overflows nanoseconds
     */
    private static void requireDuration(@NotNull final String name,
            @NotNull final Duration duration,
            final boolean zeroAllowed) {
        Objects.requireNonNull(duration, name);
        if (duration.isNegative() || (!zeroAllowed && duration.isZero())) {
            final String range = zeroAllowed ? "non-negative" : "positive";
            throw new IllegalArgumentException(name + " must be " + range + ", but was " + duration);
        }
        try {
            if (duration.toNanos() < 0L) {
                throw new IllegalArgumentException(name + " must be non-negative, but was " + duration);
            }
        } catch (final ArithmeticException exception) {
            throw new IllegalArgumentException(name + " cannot be represented in nanoseconds: " + duration, exception);
        }
    }
}
