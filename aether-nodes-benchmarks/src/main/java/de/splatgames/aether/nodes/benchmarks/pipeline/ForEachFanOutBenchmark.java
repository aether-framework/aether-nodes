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

import de.splatgames.aether.nodes.pipeline.Phase;
import de.splatgames.aether.nodes.pipeline.Pipeline;
import de.splatgames.aether.nodes.pipeline.PipelineStatus;
import de.splatgames.aether.nodes.pipeline.RunOptions;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;

/**
 * Measures one 1,000-element per-unit phase inline and with virtual-thread fan-out.
 *
 * <p>The immutable pipeline, materialized input list and caller-owned executor are built once per trial. Both variants
 * return terminal status so the complete run stays observable. The benchmark records average time and never gates the
 * build.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Phase#forEach(String, de.splatgames.aether.nodes.pipeline.PhaseFunction)
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class ForEachFanOutBenchmark {

    /**
     * Number of elements transformed by each benchmark invocation.
     */
    private static final int UNIT_COUNT = 1_000;

    /**
     * Single per-unit phase shared by both variants after trial setup.
     */
    @NotNull
    private Pipeline<List<Integer>, List<Integer>> pipeline = pipeline();

    /**
     * Materialized deterministic input shared by both variants after trial setup.
     */
    @NotNull
    private List<Integer> input = input();

    /**
     * Caller-owned virtual-thread executor created and closed by trial lifecycle methods.
     */
    @Nullable
    private ExecutorService executor;

    /**
     * Options pointing at the trial's caller-owned executor.
     */
    @NotNull
    private RunOptions virtualOptions = RunOptions.defaults();

    /**
     * Creates state for the JMH harness.
     */
    public ForEachFanOutBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Builds the pipeline, input list and virtual-thread executor once per trial.
     */
    @Setup(Level.Trial)
    public void setUp() {
        this.pipeline = pipeline();
        this.input = input();
        this.executor = Executors.newVirtualThreadPerTaskExecutor();
        this.virtualOptions = RunOptions.defaults().withExecutor(this.executor);
    }

    /**
     * Closes the caller-owned virtual-thread executor after the trial.
     */
    @TearDown(Level.Trial)
    public void tearDown() {
        if (this.executor != null) {
            this.executor.close();
            this.executor = null;
        }
    }

    /**
     * Runs 1,000 units sequentially on the benchmark thread.
     *
     * @return {@link PipelineStatus#COMPLETED}
     */
    @NotNull
    @Benchmark
    public PipelineStatus inline() {
        return this.pipeline.run(this.input).status();
    }

    /**
     * Runs 1,000 units through the caller-owned virtual-thread executor.
     *
     * @return {@link PipelineStatus#COMPLETED}
     */
    @NotNull
    @Benchmark
    public PipelineStatus virtualThreads() {
        return this.pipeline.run(this.input, this.virtualOptions).status();
    }

    /**
     * Builds one integer fan-out whose callback adds one.
     *
     * @return a new one-phase pipeline
     */
    @NotNull
    private static Pipeline<List<Integer>, List<Integer>> pipeline() {
        return Pipeline.start(Phase.forEach("increment", (context, value) -> value + 1));
    }

    /**
     * Builds the literal range from zero through 999.
     *
     * @return an immutable 1,000-element list
     */
    @NotNull
    private static List<Integer> input() {
        return IntStream.range(0, UNIT_COUNT).boxed().toList();
    }
}
