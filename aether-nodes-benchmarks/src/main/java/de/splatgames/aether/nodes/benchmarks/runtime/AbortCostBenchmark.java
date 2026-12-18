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

import de.splatgames.aether.nodes.runtime.CallDepthExceeded;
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
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

/**
 * Measures shadow-stack construction, bounded capture and call-depth abort creation at representative depths.
 *
 * <p>State used for direct capture is confined to one worker thread. Baseline and abort methods create fresh contexts
 * so each invocation starts from an identical stack.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExecutionContext#captureStackTrace()
 */
@State(Scope.Thread)
@BenchmarkMode(Mode.Throughput)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class AbortCostBenchmark {

    /**
     * Reusable locationless call-site descriptor.
     */
    @NotNull
    private static final GuestCallSite SITE = new GuestCallSite("f", null);

    /**
     * Selects the active guest depth.
     */
    @Param({"10", "100", "1000"})
    public int depth;

    /**
     * Prepared context used only by the direct-capture benchmark.
     */
    @NotNull
    private ExecutionContext prepared = ExecutionContext.create();

    /**
     * Creates state for the JMH harness.
     */
    public AbortCostBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Builds the direct-capture context at the selected depth.
     *
     * @throws IllegalArgumentException if {@link #depth} is outside the supported call-depth range
     */
    @Setup(Level.Iteration)
    public void setUp() {
        this.prepared = context();
        enter(this.prepared, this.depth);
    }

    /**
     * Builds and fills a shadow stack without creating a trace.
     *
     * @return the selected active depth
     */
    @Benchmark
    public int baseline() {
        final ExecutionContext context = context();
        enter(context, this.depth);
        return context.depth();
    }

    /**
     * Builds a shadow stack and creates the call-depth abort at the next call.
     *
     * @return the retained trace frame count, including the root frame
     */
    @Benchmark
    public int abortAtDepth() {
        final ExecutionContext context = context();
        enter(context, this.depth);
        try {
            context.enterCall(SITE);
            throw new AssertionError("call-depth limit was not enforced");
        } catch (final CallDepthExceeded exceeded) {
            return exceeded.guestStackTrace().frames().size();
        }
    }

    /**
     * Captures the prepared shadow stack without aborting it.
     *
     * @return the retained trace frame count, including the root frame
     */
    @Benchmark
    public int captureAtDepth() {
        return this.prepared.captureStackTrace().frames().size();
    }

    /**
     * Creates a context whose call-depth limit equals the selected benchmark depth.
     *
     * @return a new independent context
     */
    @NotNull
    private ExecutionContext context() {
        return ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxCallDepth(this.depth))
                .build();
    }

    /**
     * Enters an exact number of calls into a context.
     *
     * @param context the target shadow stack
     * @param count number of calls to enter
     */
    private static void enter(@NotNull final ExecutionContext context, final int count) {
        for (int index = 0; index < count; index++) {
            context.enterCall(SITE);
        }
    }
}
