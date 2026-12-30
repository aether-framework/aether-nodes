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

package de.splatgames.aether.nodes.testkit.growth;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.Objects;

/**
 * Holds the CPU time of the same work for a smaller and a larger input.
 *
 * <p>{@link #measure(Runnable, Runnable)} takes the times on the calling thread, so waiting for a processor does not
 * count. {@link #ratio()} then says how many times as much work the larger input costs.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=cpuGrowth :
 * final String smaller = "x + ".repeat(1_000) + "x";
 * final String larger = "x + ".repeat(16_000) + "x";
 * final CpuGrowth growth = CpuGrowth.measure(
 *         () -> DumpSnippets.parseTiny(smaller),
 *         () -> DumpSnippets.parseTiny(larger));
 * if (growth.ratio() >= 64.0) {
 *     throw new AssertionError("parsing sixteen times as much text: " + growth);
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Choosing sizes and a bound</h2>
 * For an input {@code k} times as large, linear work gives a ratio near {@code k} and quadratic work one near
 * {@code k * k}. The bound {@code k * sqrt(k)} is equally far from both. A larger input also leaves the processor
 * caches, which alone can double or triple the time per element, so {@code k} should be large: a factor of 4 leaves
 * room for a factor of 2 only, a factor of 16 with the bound 64 leaves room for a factor of 4 on both sides.
 *
 * <p>Build both inputs the same way and leave out data the measured work never reads; it still pushes the rest apart
 * and out of the caches. Check a lower bound as well: an input beyond a limit of the code under test is often refused,
 * and refusing is fast.
 *
 * <p>Prefer counting the work, such as comparisons or callbacks, where the code under test makes it visible. A count is
 * the same on every machine.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @param smallerNanos CPU nanoseconds of one run with the smaller input, at least one
 * @param largerNanos CPU nanoseconds of one run with the larger input, at least one
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Experimental
public record CpuGrowth(@Range(from = 1, to = Long.MAX_VALUE) long smallerNanos,
        @Range(from = 1, to = Long.MAX_VALUE) long largerNanos) {

    /**
     * CPU time both sides run before the first sample, so that the samples compare compiled code.
     */
    private static final long WARMUP_NANOS = 100_000_000L;

    /**
     * Least CPU time of one sample. A shorter one says more about caches and interruptions than about the work.
     */
    private static final long SAMPLE_NANOS = 5_000_000L;

    /**
     * Least number of CPU-clock steps in one sample. The clock of Windows advances in steps of about 16 ms.
     */
    private static final long SAMPLE_CLOCK_STEPS = 5L;

    /**
     * Least CPU time of all samples of both sides together, so that short samples are taken more often than long ones.
     */
    private static final long MEASURED_NANOS = 250_000_000L;

    /**
     * Number of samples in a row that have to confirm the least times. On a busy machine the code may still be waiting
     * for its compilation when the warm-up ends, and the times then keep falling.
     */
    private static final int STEADY_SAMPLES = 3;

    /**
     * CPU time after which the measurement ends although the least times still fall.
     */
    private static final long MEASURED_LIMIT_NANOS = 5_000_000_000L;

    /**
     * Validates both times.
     *
     * @throws IllegalArgumentException if a time is not positive
     */
    @SuppressWarnings("RequireJavadocComplete")
    public CpuGrowth {
        if (smallerNanos <= 0L) {
            throw new IllegalArgumentException("smallerNanos must be positive: " + smallerNanos);
        }
        if (largerNanos <= 0L) {
            throw new IllegalArgumentException("largerNanos must be positive: " + largerNanos);
        }
    }

    /**
     * Measures both sides on the calling thread.
     *
     * <p>Both sides first run until their code is likely compiled. Then samples of the two sides alternate; each
     * repeats its work until it has used at least 5 ms of CPU time. The least sample of each side counts, because
     * collector pauses, compilation and other programs only ever add CPU time. Sampling goes on until that least time
     * stops falling, for at most 5 seconds of CPU time. Work done on other threads is not measured. Each side runs many
     * times and has to do the same work every time.
     *
     * @param smaller the work with the smaller input
     * @param larger the same work with the larger input
     * @return the least CPU time per run of each side
     * @throws NullPointerException if {@code smaller} or {@code larger} is {@code null}
     * @throws UnsupportedOperationException if the JVM cannot measure the CPU time of the calling thread, which is the
     *         case for every virtual thread
     */
    @NotNull
    public static CpuGrowth measure(@NotNull final Runnable smaller, @NotNull final Runnable larger) {
        Objects.requireNonNull(smaller, "smaller");
        Objects.requireNonNull(larger, "larger");
        final ThreadMXBean clock = ManagementFactory.getThreadMXBean();
        if (Thread.currentThread().isVirtual() || !clock.isCurrentThreadCpuTimeSupported()) {
            throw new UnsupportedOperationException("the CPU time of the calling thread cannot be measured");
        }
        if (!clock.isThreadCpuTimeEnabled()) {
            clock.setThreadCpuTimeEnabled(true);
        }
        sample(clock, smaller, WARMUP_NANOS);
        sample(clock, larger, WARMUP_NANOS);
        final long enough = Math.max(SAMPLE_NANOS, SAMPLE_CLOCK_STEPS * clockStepNanos(clock));
        long smallerNanos = Long.MAX_VALUE;
        long largerNanos = Long.MAX_VALUE;
        final long started = clock.getCurrentThreadCpuTime();
        int steady = 0;
        long measured = 0L;
        while (measured < MEASURED_NANOS || steady < STEADY_SAMPLES && measured < MEASURED_LIMIT_NANOS) {
            final long smallerSample = sample(clock, smaller, enough);
            final long largerSample = sample(clock, larger, enough);
            steady = isFaster(smallerSample, smallerNanos) || isFaster(largerSample, largerNanos) ? 0 : steady + 1;
            smallerNanos = Math.min(smallerNanos, smallerSample);
            largerNanos = Math.min(largerNanos, largerSample);
            measured = clock.getCurrentThreadCpuTime() - started;
        }
        return new CpuGrowth(Math.max(1L, smallerNanos), Math.max(1L, largerNanos));
    }

    /**
     * Returns how many times as much CPU time the larger input takes.
     *
     * @return the larger time divided by the smaller one
     */
    @Contract(pure = true)
    public double ratio() {
        return (double) this.largerNanos / this.smallerNanos;
    }

    /**
     * Repeats one side until it has used enough CPU time.
     *
     * @param clock enabled CPU clock of the calling thread
     * @param work the work of one run
     * @param enough least CPU nanoseconds of all runs together
     * @return average CPU nanoseconds of one run
     */
    private static long sample(@NotNull final ThreadMXBean clock, @NotNull final Runnable work, final long enough) {
        final long started = clock.getCurrentThreadCpuTime();
        long runs = 0L;
        long spent;
        do {
            work.run();
            runs++;
            spent = clock.getCurrentThreadCpuTime() - started;
        } while (spent < enough);
        return spent / runs;
    }

    /**
     * Tells whether a sample is clearly below the least time so far.
     *
     * @param sampleNanos time of the new sample
     * @param leastNanos least time of the samples before it
     * @return whether the new time is at least a twentieth shorter
     */
    private static boolean isFaster(final long sampleNanos, final long leastNanos) {
        return sampleNanos < leastNanos - leastNanos / 20L;
    }

    /**
     * Measures the smallest step of the CPU clock.
     *
     * @param clock enabled CPU clock of the calling thread
     * @return nanoseconds between two different readings
     */
    private static long clockStepNanos(@NotNull final ThreadMXBean clock) {
        final long first = clock.getCurrentThreadCpuTime();
        long next = first;
        while (next == first) {
            next = clock.getCurrentThreadCpuTime();
        }
        return next - first;
    }
}
