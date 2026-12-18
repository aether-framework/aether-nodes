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
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;

import java.util.ArrayList;
import java.util.List;

/**
 * Measures deep revalidation after one leaf re-executes and backdates.
 *
 * <p>The root records {@link #size} leaf dependencies. The edited leaf has low durability. Other leaves are either low,
 * forcing dependency checks, or high, permitting one-comparison verification. Setup and teardown are outside measured
 * invocations, and benchmark results are recorded rather than used as a gate.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class IncrementalRevalidationBenchmark {

    /**
     * Text values keyed by leaf index.
     */
    private static final InputDef<Integer, String> TEXT = InputDef.of("benchmarkText");

    /**
     * Stable ordered leaf keys supplied to the total.
     */
    private static final InputDef<Unit, List<Integer>> KEYS = InputDef.of("benchmarkKeys");

    /**
     * Trimmed text length per key.
     */
    private static final QueryDef<Integer, Integer> LEAF = QueryDef.of(
            "benchmarkLeaf", IncrementalRevalidationBenchmark::leaf);

    /**
     * Sum over all leaves.
     */
    private static final QueryDef<Unit, Integer> TOTAL = QueryDef.of(
            "benchmarkTotal", IncrementalRevalidationBenchmark::total);

    /**
     * Dependency count parameter.
     */
    @Param({"1000", "1000000"})
    public int size;

    /**
     * Durability of every unedited leaf.
     */
    @NotNull
    @Param({"LOW", "HIGH"})
    public String otherDurability = "LOW";

    /**
     * Engine retaining benchmark memos.
     */
    @NotNull
    private IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();

    /**
     * Alternates the edited text without changing its trimmed value.
     */
    private boolean spaced;

    /**
     * Creates state for the JMH harness.
     */
    public IncrementalRevalidationBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Seeds inputs and publishes the complete dependency graph once.
     */
    @Setup
    public void setUp() {
        this.engine.close();
        this.engine = IncrementalQueryEngine.builder().build();
        final Durability other = Durability.valueOf(this.otherDurability);
        final ArrayList<Integer> keys = new ArrayList<>(this.size);
        this.engine.update(writer -> {
            for (int index = 0; index < this.size; index++) {
                keys.add(index);
                writer.set(TEXT, index, "x", index == 0 ? Durability.LOW : other);
            }
            writer.set(KEYS, Unit.INSTANCE, List.copyOf(keys), Durability.HIGH);
        });
        try (Snapshot snapshot = this.engine.snapshot()) {
            snapshot.get(TOTAL, Unit.INSTANCE);
        }
        this.spaced = false;
    }

    /**
     * Applies an equivalent leaf edit and returns the revalidated total.
     *
     * @return {@link #size}
     */
    @Benchmark
    public int revalidateAfterBackdatingEdit() {
        this.spaced = !this.spaced;
        final String text = this.spaced ? "x " : "x";
        this.engine.update(writer -> writer.set(TEXT, 0, text, Durability.LOW));
        try (Snapshot snapshot = this.engine.snapshot()) {
            return snapshot.get(TOTAL, Unit.INSTANCE);
        }
    }

    /**
     * Closes the engine after a trial or smoke invocation.
     */
    @TearDown
    public void tearDown() {
        this.engine.close();
    }

    /**
     * Computes one whitespace-insensitive leaf value.
     *
     * @param context the active query context
     * @param key the leaf index
     * @return the trimmed text length
     */
    @NotNull
    private static Integer leaf(@NotNull final QueryContext context, @NotNull final Integer key) {
        return context.input(TEXT, key).trim().length();
    }

    /**
     * Fans out all leaf keys and sums their values.
     *
     * @param context the active query context
     * @param unit the sole total key
     * @return the leaf-value sum
     */
    @NotNull
    private static Integer total(@NotNull final QueryContext context, @NotNull final Unit unit) {
        int sum = 0;
        for (final int value : context.forkAll(LEAF, context.input(KEYS, unit))) {
            sum += value;
        }
        return sum;
    }

    /**
     * Supplies the sole structural total key.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Unit {
        /**
         * Sole key.
         */
        INSTANCE
    }
}
