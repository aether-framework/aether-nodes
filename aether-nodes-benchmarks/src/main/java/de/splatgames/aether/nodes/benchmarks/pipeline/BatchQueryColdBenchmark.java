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

import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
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
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;

/**
 * Measures cold publication of many independent derived query chains.
 *
 * <p>Each invocation receives a fresh evaluator and computes 100,000 roots. Root ids keep chains independent, while
 * the depth parameter controls the number of provider executions per root. The benchmark records average time and
 * never gates the build.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see QueryEvaluator
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class BatchQueryColdBenchmark {

    /**
     * Number of independent roots derived by each measured invocation.
     */
    private static final int QUERY_COUNT = 100_000;

    /**
     * Recursive chain definition.
     */
    private static final QueryDef<Key, Integer> QUERY = QueryDef.of("cold", BatchQueryColdBenchmark::compute);

    /**
     * Chain depth selected by JMH.
     */
    @Param({"1", "20"})
    private int depth = 1;

    /**
     * Fresh per-invocation evaluator.
     */
    @NotNull
    private QueryEvaluator evaluator = QueryEvaluator.create();

    /**
     * Creates state for the JMH harness.
     */
    public BatchQueryColdBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Creates an empty evaluator before each measured invocation.
     */
    @Setup(Level.Invocation)
    public void setUp() {
        this.evaluator = QueryEvaluator.create();
    }

    /**
     * Publishes all independent chains and aggregates their terminal values.
     *
     * @return the deterministic aggregate {@code 4_999_950_000}
     */
    @Benchmark
    public long coldQueries() {
        long total = 0L;
        for (int index = 0; index < QUERY_COUNT; index++) {
            total += this.evaluator.get(QUERY, new Key(index, this.depth - 1));
        }
        return total;
    }

    /**
     * Releases the invocation evaluator after measurement or a smoke invocation.
     */
    @TearDown(Level.Invocation)
    public void tearDown() {
        this.evaluator = QueryEvaluator.create();
    }

    /**
     * Descends to the terminal key while retaining the root id.
     *
     * @param context the active query context
     * @param key the root id and remaining chain depth
     * @return the root id
     */
    @NotNull
    private static Integer compute(@NotNull final QueryContext context, @NotNull final Key key) {
        return key.remaining() == 0
                ? key.id()
                : context.get(QUERY, new Key(key.id(), key.remaining() - 1));
    }

    /**
     * Separates every root's chain while structurally comparing remaining depth.
     *
     * @param id the independent root id
     * @param remaining the number of dependencies below this frame
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Key(int id, int remaining) {
    }
}
