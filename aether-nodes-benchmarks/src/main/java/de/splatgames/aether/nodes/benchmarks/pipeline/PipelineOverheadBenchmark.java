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

package de.splatgames.aether.nodes.benchmarks.pipeline;

import de.splatgames.aether.nodes.pipeline.Pipeline;
import de.splatgames.aether.nodes.pipeline.PipelineListener;
import de.splatgames.aether.nodes.pipeline.PipelineStatus;
import de.splatgames.aether.nodes.pipeline.RunOptions;
import org.jetbrains.annotations.NotNull;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Measures ten trivial linear phases with and without one counting listener.
 *
 * <p>Both immutable chains and their run options are built once per trial. Returning terminal status keeps the complete
 * run observable without retaining phase outputs. The benchmark records average time and never gates the build.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Pipeline
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class PipelineOverheadBenchmark {

    /**
     * Ten-phase chain measured without listeners.
     */
    @NotNull
    private Pipeline<Integer, Integer> withoutListener = pipeline();

    /**
     * Independent ten-phase chain measured with one listener.
     */
    @NotNull
    private Pipeline<Integer, Integer> withListener = pipeline();

    /**
     * Options carrying the counting listener for the instrumented variant.
     */
    @NotNull
    private RunOptions listenerOptions = RunOptions.defaults();

    /**
     * Creates state for the JMH harness.
     */
    public PipelineOverheadBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Builds both independent chains and one counting listener once per trial.
     */
    @Setup(Level.Trial)
    public void setUp() {
        this.withoutListener = pipeline();
        this.withListener = pipeline();
        final AtomicLong callbacks = new AtomicLong();
        this.listenerOptions = RunOptions.defaults().withListener(new CountingListener(callbacks));
    }

    /**
     * Runs ten trivial phases without listener dispatch.
     *
     * @return {@link PipelineStatus#COMPLETED}
     */
    @NotNull
    @Benchmark
    public PipelineStatus runWithoutListener() {
        return this.withoutListener.run(0).status();
    }

    /**
     * Runs ten trivial phases with one counting listener.
     *
     * @return {@link PipelineStatus#COMPLETED}
     */
    @NotNull
    @Benchmark
    public PipelineStatus runWithListener() {
        return this.withListener.run(0, this.listenerOptions).status();
    }

    /**
     * Builds a ten-phase integer chain whose callbacks each add one.
     *
     * @return a new ten-phase pipeline
     */
    @NotNull
    private static Pipeline<Integer, Integer> pipeline() {
        return Pipeline.<Integer, Integer>start("p0", (context, input) -> input + 1)
                .then("p1", (context, input) -> input + 1)
                .then("p2", (context, input) -> input + 1)
                .then("p3", (context, input) -> input + 1)
                .then("p4", (context, input) -> input + 1)
                .then("p5", (context, input) -> input + 1)
                .then("p6", (context, input) -> input + 1)
                .then("p7", (context, input) -> input + 1)
                .then("p8", (context, input) -> input + 1)
                .then("p9", (context, input) -> input + 1);
    }

    /**
     * Counts pipeline and phase callbacks without retaining artifacts.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CountingListener implements PipelineListener {

        /**
         * Shared callback counter.
         */
        @NotNull
        private final AtomicLong callbacks;

        /**
         * Stores the benchmark counter.
         *
         * @param callbacks the shared callback counter
         */
        private CountingListener(@NotNull final AtomicLong callbacks) {
            this.callbacks = callbacks;
        }

        /**
         * Counts pipeline entry.
         *
         * @param phases the immutable phase-name list
         */
        @Override
        public void beforePipeline(@NotNull final List<String> phases) {
            this.callbacks.incrementAndGet();
        }

        /**
         * Counts one successful phase exit.
         *
         * @param phase the phase name
         * @param artifact the phase output
         * @param nanos the measured duration
         */
        @Override
        public void afterPhase(@NotNull final String phase, @NotNull final Object artifact, final long nanos) {
            this.callbacks.incrementAndGet();
        }
    }
}
