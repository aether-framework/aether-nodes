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

import de.splatgames.aether.nodes.runtime.Evaluator;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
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
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;

/**
 * Measures evaluator dispatch against direct execution-context construction and charging.
 *
 * <p>Pool mode includes caller-to-worker handoff; caller-thread mode measures the shared outcome boundary without that
 * handoff. The benchmark evaluator is created once per trial and closed after the final measurement.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.Throughput)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class EvaluatorDispatchBenchmark {

    /**
     * Selects pool or caller-thread dispatch.
     */
    @NotNull
    @Param({"pool", "callerThread"})
    public String mode = "pool";

    /**
     * Evaluator owned by the active trial.
     */
    @Nullable
    private Evaluator evaluator;

    /**
     * Creates benchmark state for the JMH harness.
     */
    public EvaluatorDispatchBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Creates the evaluator selected by {@link #mode}.
     *
     * @throws IllegalArgumentException if {@link #mode} is not {@code pool} or {@code callerThread}
     */
    @Setup(Level.Trial)
    public void setUp() {
        final Evaluator.Builder builder = Evaluator.builder().maxThreads(1);
        if ("callerThread".equals(this.mode)) {
            builder.callerThread();
        } else if (!"pool".equals(this.mode)) {
            throw new IllegalArgumentException("mode must be pool or callerThread: " + this.mode);
        }
        this.evaluator = builder.build();
    }

    /**
     * Closes the trial evaluator and releases idle worker threads.
     */
    @TearDown(Level.Trial)
    public void tearDown() {
        final Evaluator current = this.evaluator;
        if (current != null) {
            current.close();
            this.evaluator = null;
        }
    }

    /**
     * Builds a context and charges one hundred steps without evaluator dispatch.
     *
     * @return the literal accepted step count {@code 100}
     */
    @Benchmark
    public long direct() {
        final ExecutionContext context = ExecutionContext.create();
        context.step(100L);
        return context.stepsUsed();
    }

    /**
     * Dispatches an evaluation that charges one hundred steps and crosses the value boundary.
     *
     * @return the literal accepted step count {@code 100}
     * @throws IllegalStateException if trial setup has not created an evaluator
     */
    @Benchmark
    public long run() {
        final Evaluator current = this.evaluator;
        if (current == null) {
            throw new IllegalStateException("benchmark is not set up");
        }
        return current.run(context -> {
            context.step(100L);
            return context.stepsUsed();
        }).valueOrThrow();
    }
}
