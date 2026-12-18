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
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Threads;
import org.openjdk.jmh.annotations.Warmup;

/**
 * Measures the steady-state published-memo hit path over structural record keys.
 *
 * <p>Setup publishes 1,000 independent memos. Each operation cycles to the next key and returns the retained integer,
 * keeping lookup and result observable. Separate benchmark methods measure one-thread and eight-thread access to the
 * same evaluator. The benchmark records average time and never gates the build.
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
@Threads(1)
public class BatchQueryHitBenchmark {

    /**
     * Number of independently precomputed memos.
     */
    private static final int KEY_COUNT = 1_000;

    /**
     * Definition whose provider returns the key id.
     */
    private static final QueryDef<Key, Integer> QUERY = QueryDef.of("hit", BatchQueryHitBenchmark::compute);

    /**
     * Evaluator containing all hit-path memos.
     */
    @NotNull
    private QueryEvaluator evaluator = QueryEvaluator.create();

    /**
     * Structural keys retained outside the measured method.
     */
    @NotNull
    private Key[] keys = new Key[0];

    /**
     * Next key position.
     */
    private int cursor;

    /**
     * Creates state for the JMH harness.
     */
    public BatchQueryHitBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Precomputes every memo once before measurement.
     */
    @Setup
    public void setUp() {
        this.evaluator = QueryEvaluator.create();
        this.keys = new Key[KEY_COUNT];
        for (int index = 0; index < KEY_COUNT; index++) {
            final Key key = new Key(index, "key-" + index);
            this.keys[index] = key;
            this.evaluator.get(QUERY, key);
        }
        this.cursor = 0;
    }

    /**
     * Reads one already published memo.
     *
     * @return the selected key id
     */
    @Benchmark
    public int memoHit() {
        final Key key = this.keys[this.cursor];
        this.cursor++;
        if (this.cursor == KEY_COUNT) {
            this.cursor = 0;
        }
        return this.evaluator.get(QUERY, key);
    }

    /**
     * Reads one published memo through each thread's independent cursor.
     *
     * @param cursor the calling benchmark thread's cursor
     * @return the selected key id
     */
    @Benchmark
    @Threads(8)
    public int memoHitEightThreads(@NotNull final Cursor cursor) {
        final Key key = this.keys[cursor.position];
        cursor.position++;
        if (cursor.position == KEY_COUNT) {
            cursor.position = 0;
        }
        return this.evaluator.get(QUERY, key);
    }

    /**
     * Releases benchmark references after a trial or smoke invocation.
     */
    @TearDown
    public void tearDown() {
        this.keys = new Key[0];
        this.evaluator = QueryEvaluator.create();
    }

    /**
     * Returns a key's id without reading dependencies.
     *
     * @param context the active query context
     * @param key the structural key
     * @return the key id
     */
    @NotNull
    private static Integer compute(@NotNull final QueryContext context, @NotNull final Key key) {
        context.reportUntrackedRead();
        return key.id();
    }

    /**
     * Holds one benchmark thread's position in the shared key array.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @State(Scope.Thread)
    public static class Cursor {

        /**
         * Next key position for this benchmark thread.
         */
        private int position;

        /**
         * Creates a cursor at the first key.
         */
        public Cursor() {
        }
    }

    /**
     * Supplies a non-trivial structural record key for hit-path hashing and equality.
     *
     * @param id the integer result value
     * @param name the stable key name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Key(int id, @NotNull String name) {
    }
}
