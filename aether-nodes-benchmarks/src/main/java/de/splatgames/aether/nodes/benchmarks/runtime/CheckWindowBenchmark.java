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

package de.splatgames.aether.nodes.benchmarks.runtime;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.GuestCallSite;
import org.jetbrains.annotations.NotNull;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OperationsPerInvocation;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

/**
 * Measures fuel-window step overhead and shadow-stack instrumentation around representative work.
 *
 * <p>Window one forces every charge through the slow path while 4,096 measures the default amortized path. State is
 * confined to one benchmark worker because execution contexts are mutable and single-threaded.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExecutionContext#step()
 */
@State(Scope.Thread)
@BenchmarkMode(Mode.Throughput)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class CheckWindowBenchmark {

    /**
     * Number of loop iterations per invocation.
     */
    private static final int WORK = 1_024;

    /**
     * Reusable call-site descriptor for recursive calls.
     */
    @NotNull
    private static final GuestCallSite SITE = new GuestCallSite("fib", null);

    /**
     * Selects a slow path on every charge or the default amortized window.
     */
    @Param({"1", "4096"})
    public int checkWindow;

    /**
     * Context recreated before each warmup or measurement iteration.
     */
    @NotNull
    private ExecutionContext context = ExecutionContext.create();

    /**
     * Creates state for the JMH harness.
     */
    public CheckWindowBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Creates an unlimited context with the selected fuel window.
     *
     * @throws IllegalArgumentException if {@link #checkWindow} lies outside the supported range
     */
    @Setup(Level.Iteration)
    public void setUp() {
        this.context = ExecutionContext.builder()
                .limits(ExecutionLimits.UNLIMITED.withCheckWindow(this.checkWindow))
                .build();
    }

    /**
     * Sums the loop index without execution accounting.
     *
     * @return 523,776
     */
    @Benchmark
    @OperationsPerInvocation(WORK)
    public long loopBare() {
        long result = 0L;
        for (int index = 0; index < WORK; index++) {
            result += index;
        }
        return result;
    }

    /**
     * Sums the loop index while charging one execution step per iteration.
     *
     * @return 523,776
     */
    @Benchmark
    @OperationsPerInvocation(WORK)
    public long loopStep() {
        long result = 0L;
        for (int index = 0; index < WORK; index++) {
            result += index;
            this.context.step();
        }
        return result;
    }

    /**
     * Computes Fibonacci 20 with plain recursive Java calls.
     *
     * @return 6,765
     */
    @Benchmark
    public long fibBare() {
        return fib(20);
    }

    /**
     * Computes Fibonacci 20 while charging steps and maintaining the guest shadow stack.
     *
     * @return 6,765
     */
    @Benchmark
    public long fibCalls() {
        return this.fibInstrumented(20);
    }

    /**
     * Computes the conventional Fibonacci value recursively without instrumentation.
     *
     * @param value non-negative sequence index
     * @return the Fibonacci value
     */
    private static long fib(final int value) {
        if (value <= 1) {
            return value;
        }
        return fib(value - 1) + fib(value - 2);
    }

    /**
     * Computes Fibonacci recursively while bracketing each child call in the guest shadow stack.
     *
     * @param value non-negative sequence index
     * @return the Fibonacci value
     */
    private long fibInstrumented(final int value) {
        this.context.step();
        if (value <= 1) {
            return value;
        }
        final long left;
        this.context.enterCall(SITE);
        try {
            left = this.fibInstrumented(value - 1);
        } finally {
            this.context.exitCall();
        }
        final long right;
        this.context.enterCall(SITE);
        try {
            right = this.fibInstrumented(value - 2);
        } finally {
            this.context.exitCall();
        }
        return left + right;
    }
}
