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

package de.splatgames.aether.nodes.benchmarks.query;

import de.splatgames.aether.nodes.pipeline.query.InputDef;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.query.Durability;
import de.splatgames.aether.nodes.query.IncrementalQueryEngine;
import de.splatgames.aether.nodes.query.Snapshot;
import org.jetbrains.annotations.NotNull;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OperationsPerInvocation;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;

/**
 * Measures same-revision hits and durability-only verification of independent keys.
 *
 * <p>Setup publishes 1,024 memos over high-durability inputs and holds one current snapshot. The shallow benchmark
 * changes an unrelated low-durability input and amortizes its update and snapshot-open cost across 1,024 reads. Results
 * are recorded and never gate the build.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class IncrementalVerifiedHitBenchmark {

    /**
     * Number of independently memoized keys.
     */
    private static final int KEY_COUNT = 1_024;

    /**
     * Stable high-durability values.
     */
    private static final InputDef<Integer, Integer> VALUE = InputDef.of("benchmarkValue");

    /**
     * Unrelated low-durability update source.
     */
    private static final InputDef<String, Integer> NOISE = InputDef.of("benchmarkNoise");

    /**
     * Query whose result equals its key id.
     */
    private static final QueryDef<Integer, Integer> QUERY = QueryDef.of(
            "benchmarkVerifiedHit", IncrementalVerifiedHitBenchmark::value);

    /**
     * Engine retaining benchmark memos.
     */
    @NotNull
    private IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();

    /**
     * Snapshot retained for same-revision hit invocations.
     */
    @NotNull
    private Snapshot snapshot = this.engine.snapshot();

    /**
     * Next key read by {@link #verifiedHit()}.
     */
    private int cursor;

    /**
     * Value alternated on the unrelated low-durability input.
     */
    private int noise;

    /**
     * Creates state for the JMH harness.
     */
    public IncrementalVerifiedHitBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Seeds every value, publishes every memo and opens the trial snapshot.
     */
    @Setup
    public void setUp() {
        this.snapshot.close();
        this.engine.close();
        this.engine = IncrementalQueryEngine.builder().build();
        this.engine.update(writer -> {
            for (int key = 0; key < KEY_COUNT; key++) {
                writer.set(VALUE, key, key, Durability.HIGH);
            }
            writer.set(NOISE, "noise", 0, Durability.LOW);
        });
        try (Snapshot setup = this.engine.snapshot()) {
            for (int key = 0; key < KEY_COUNT; key++) {
                setup.get(QUERY, key);
            }
        }
        this.snapshot = this.engine.snapshot();
        this.cursor = 0;
        this.noise = 0;
    }

    /**
     * Reads one memo already verified in the held snapshot's revision.
     *
     * @return the selected key id
     */
    @Benchmark
    public int verifiedHit() {
        final int key = this.cursor;
        this.cursor = (this.cursor + 1) & (KEY_COUNT - 1);
        return this.snapshot.get(QUERY, key);
    }

    /**
     * Changes unrelated low-durability state and shallow-verifies all high-durability memos.
     *
     * <p>The update and snapshot-open cost is amortized across the declared 1,024 operations.
     *
     * @return the sum {@code 523776}
     */
    @Benchmark
    @OperationsPerInvocation(KEY_COUNT)
    public int shallowHits() {
        this.snapshot.close();
        this.noise++;
        this.engine.update(writer -> writer.set(NOISE, "noise", this.noise, Durability.LOW));
        int sum = 0;
        try (Snapshot current = this.engine.snapshot()) {
            for (int key = 0; key < KEY_COUNT; key++) {
                sum += current.get(QUERY, key);
            }
        }
        this.snapshot = this.engine.snapshot();
        return sum;
    }

    /**
     * Closes retained benchmark state after a trial or smoke invocation.
     */
    @TearDown
    public void tearDown() {
        this.snapshot.close();
        this.engine.close();
    }

    /**
     * Reads one high-durability input value.
     *
     * @param context the active query context
     * @param key the key id
     * @return the stored key id
     */
    @NotNull
    private static Integer value(@NotNull final QueryContext context, @NotNull final Integer key) {
        return context.input(VALUE, key);
    }
}
