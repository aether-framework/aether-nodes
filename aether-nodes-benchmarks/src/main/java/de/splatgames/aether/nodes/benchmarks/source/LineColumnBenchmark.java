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
import de.splatgames.aether.nodes.source.text.ColumnUnit;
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
 * Measures offset-to-column and column-to-offset conversion for every column unit.
 *
 * <p>The lazy ASCII index is initialized before measurement. Grapheme conversion restarts its matcher at the line
 * start, so generated lines remain at most 64 UTF-16 code units and the benchmark measures bounded line-local work.
 * The map cursor is mutable; benchmark state is confined to one thread and must not be used with multiple workers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ColumnUnit
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.Throughput)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class LineColumnBenchmark {

    /**
     * Defines the approximate UTF-16 text size shared by the parameter matrix.
     */
    private static final int TEXT_CHARS = 1_048_576;

    /**
     * Defines the number of conversions performed by each invocation.
     */
    private static final int PROBES = 256;

    /**
     * Selects ASCII or Unicode-rich LF text.
     */
    @NotNull
    @Param({"ASCII_LF", "ASTRAL_LF"})
    public String shape = "";

    /**
     * Selects the unit used by both conversion directions.
     */
    @NotNull
    @Param({"UTF16", "CODE_POINT", "UTF8", "GRAPHEME"})
    public ColumnUnit unit = ColumnUnit.UTF16;

    /**
     * Holds the map whose ASCII index is warm before measurement.
     */
    @NotNull
    private LineMap map = SourceText.of("", "").lines();

    /**
     * Holds deterministic offsets accepted by column conversion.
     */
    @NotNull
    private int[] offsets = new int[0];

    /**
     * Holds the line corresponding to each offset.
     */
    @NotNull
    private int[] lines = new int[0];

    /**
     * Holds the selected-unit column corresponding to each offset.
     */
    @NotNull
    private int[] columns = new int[0];

    /**
     * Creates state for the JMH harness.
     */
    public LineColumnBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Builds text and precomputes round-trip positions once per trial.
     *
     * @throws IllegalArgumentException if {@link #shape} contains an unsupported value
     */
    @Setup(Level.Trial)
    public void setUp() {
        final String text = switch (this.shape) {
            case "ASCII_LF" -> BenchmarkInputs.config(TEXT_CHARS);
            case "ASTRAL_LF" -> BenchmarkInputs.astral(TEXT_CHARS);
            default -> throw new IllegalArgumentException("unknown text shape: " + this.shape);
        };
        this.map = SourceText.of("benchmark", text).lines();
        this.offsets = BenchmarkInputs.ascendingOffsets(text, PROBES);
        this.lines = new int[PROBES];
        this.columns = new int[PROBES];
        this.map.isAscii();
        for (int index = 0; index < PROBES; index++) {
            this.lines[index] = this.map.lineOf(this.offsets[index]);
            this.columns[index] = this.map.column(this.offsets[index], this.unit);
        }
    }

    /**
     * Converts prepared offsets to columns and folds the results.
     *
     * @return the sum of selected-unit columns
     */
    @Benchmark
    @OperationsPerInvocation(PROBES)
    public int column() {
        int result = 0;
        for (int index = 0; index < PROBES; index++) {
            result += this.map.column(this.offsets[index], this.unit);
        }
        return result;
    }

    /**
     * Converts prepared line-column pairs back to offsets and folds the results.
     *
     * @return the sum of resolved UTF-16 offsets
     */
    @Benchmark
    @OperationsPerInvocation(PROBES)
    public int offsetOf() {
        int result = 0;
        for (int index = 0; index < PROBES; index++) {
            result += this.map.offsetOf(this.lines[index], this.columns[index], this.unit);
        }
        return result;
    }
}
