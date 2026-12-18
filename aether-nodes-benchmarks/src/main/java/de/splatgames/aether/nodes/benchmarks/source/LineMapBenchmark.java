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

package de.splatgames.aether.nodes.benchmarks.source;

import de.splatgames.aether.nodes.benchmarks.inputs.BenchmarkInputs;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.source.text.SourceText;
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
 * Measures line-map construction and sequential or random offset lookup.
 *
 * <p>Construction creates a fresh {@link SourceText} because each source caches its line map. Sequential and random
 * lookup intentionally share one map so the comparison includes the map's mutable last-line cursor. Benchmark state is
 * confined to one thread and runs must not request more than one worker thread per state instance.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LineMap
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.Throughput)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class LineMapBenchmark {

    /**
     * Defines the number of lookup operations performed by each invocation.
     */
    private static final int PROBES = 1024;

    /**
     * Selects the requested approximate UTF-16 input size.
     */
    @Param({"1024", "1048576"})
    public int size;

    /**
     * Selects ASCII LF, ASCII CRLF or Unicode-rich LF text.
     */
    @NotNull
    @Param({"ASCII_LF", "ASCII_CRLF", "ASTRAL_LF"})
    public String shape = "";

    /**
     * Holds the generated text consumed by construction measurements.
     */
    @NotNull
    private String text = "";

    /**
     * Holds the map shared by lookup measurements within one trial.
     */
    @NotNull
    private LineMap map = SourceText.of("", "").lines();

    /**
     * Holds monotonically increasing offsets that favor the map cursor.
     */
    @NotNull
    private int[] sequential = new int[0];

    /**
     * Holds deterministic shuffled offsets that exercise binary search.
     */
    @NotNull
    private int[] random = new int[0];

    /**
     * Creates state for the JMH harness.
     */
    public LineMapBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Builds deterministic text, its cached map and both probe sequences once per trial.
     *
     * @throws IllegalArgumentException if {@link #shape} contains an unsupported value
     */
    @Setup(Level.Trial)
    public void setUp() {
        this.text = switch (this.shape) {
            case "ASCII_LF" -> BenchmarkInputs.config(this.size);
            case "ASCII_CRLF" -> BenchmarkInputs.crlf(BenchmarkInputs.config(this.size));
            case "ASTRAL_LF" -> BenchmarkInputs.astral(this.size);
            default -> throw new IllegalArgumentException("unknown text shape: " + this.shape);
        };
        this.map = SourceText.of("benchmark", this.text).lines();
        this.sequential = BenchmarkInputs.ascendingOffsets(this.text, PROBES);
        this.random = BenchmarkInputs.randomOffsets(this.text, PROBES, BenchmarkInputs.DEFAULT_SEED);
    }

    /**
     * Builds a line map from a fresh source without touching its lazy ASCII index.
     *
     * @return the resulting line count
     */
    @Benchmark
    public int build() {
        return SourceText.of("benchmark", this.text).lines().lineCount();
    }

    /**
     * Looks up monotonically increasing offsets and folds their line indices.
     *
     * @return the sum of resolved zero-based line indices
     */
    @Benchmark
    @OperationsPerInvocation(PROBES)
    public int lineOfSequential() {
        int result = 0;
        for (final int offset : this.sequential) {
            result += this.map.lineOf(offset);
        }
        return result;
    }

    /**
     * Looks up deterministic random offsets and folds their line indices.
     *
     * @return the sum of resolved zero-based line indices
     */
    @Benchmark
    @OperationsPerInvocation(PROBES)
    public int lineOfRandom() {
        int result = 0;
        for (final int offset : this.random) {
            result += this.map.lineOf(offset);
        }
        return result;
    }
}
