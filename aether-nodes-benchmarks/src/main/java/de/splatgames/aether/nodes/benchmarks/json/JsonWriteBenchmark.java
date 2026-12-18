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

package de.splatgames.aether.nodes.benchmarks.json;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonWriter;
import org.jetbrains.annotations.NotNull;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import java.util.concurrent.TimeUnit;

/**
 * Measures primitive and boxed serialization of deterministic LSP semantic-token data.
 *
 * <p>Each logical token contributes the five integers defined by the Language Server Protocol. Trial setup builds one
 * seeded primitive array and its equivalent preboxed JSON numbers. Measured invocations compare the streaming integer
 * fast path with ordinary immutable-model writing while producing byte-for-byte equal compact JSON.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class JsonWriteBenchmark {

    /**
     * Fixed pseudo-random seed used to construct every trial's token data.
     */
    private static final long SEED = 0x414554484552L;

    /**
     * Number of logical semantic tokens selected by the JMH harness.
     */
    @Param({"1000", "100000"})
    public int tokens = 1000;

    /**
     * Primitive five-integer token records prepared for the current trial.
     */
    @NotNull
    private int[] data = new int[0];

    /**
     * Equivalent immutable sequence of preboxed exact JSON numbers.
     */
    @NotNull
    private List<JsonNumber> boxedData = List.of();

    /**
     * Creates state for the JMH harness.
     */
    public JsonWriteBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Builds deterministic primitive and boxed token sequences once per trial.
     *
     * @throws IllegalArgumentException if {@link #tokens} cannot define a non-empty five-integer sequence
     */
    @Setup(Level.Trial)
    public void setUp() {
        if (this.tokens < 1 || this.tokens > Integer.MAX_VALUE / 5) {
            throw new IllegalArgumentException("tokens must be between 1 and "
                    + Integer.MAX_VALUE / 5 + ": " + this.tokens);
        }
        final int[] values = new int[5 * this.tokens];
        final SplittableRandom random = new SplittableRandom(SEED);
        for (int token = 0; token < this.tokens; token++) {
            final int base = 5 * token;
            values[base] = random.nextInt(8) == 0 ? random.nextInt(1, 4) : 0;
            values[base + 1] = random.nextInt(120);
            values[base + 2] = random.nextInt(1, 25);
            values[base + 3] = random.nextInt(12);
            values[base + 4] = 1 << random.nextInt(8);
        }
        values[0] = 1;
        values[1] = 0;
        values[2] = 1;
        values[3] = 0;
        values[4] = 1;
        final ArrayList<JsonNumber> numbers = new ArrayList<>(values.length);
        for (final int value : values) {
            numbers.add(JsonNumber.of(value));
        }
        this.data = values;
        this.boxedData = List.copyOf(numbers);
    }

    /**
     * Streams the primitive token array through the specialized integer-array writer path.
     *
     * @return compact JSON containing every token integer
     */
    @NotNull
    @Benchmark
    public String ints() {
        return JsonWriter.compact().ints(this.data, 0, this.data.length).toJson();
    }

    /**
     * Wraps preboxed numbers in an immutable array and writes the ordinary value model.
     *
     * @return compact JSON containing every token integer
     */
    @NotNull
    @Benchmark
    public String boxed() {
        return Json.write(JsonArray.of(this.boxedData));
    }
}
