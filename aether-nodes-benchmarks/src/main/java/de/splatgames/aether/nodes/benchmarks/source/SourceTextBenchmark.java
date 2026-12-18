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
 * Measures source-text access against equivalent operations on the wrapped string.
 *
 * <p>The scan pair uses identical loops to expose wrapper overhead. Slice intentionally allocates one result string per
 * probe, while region comparison uses strings prepared outside measurement. State is read-only after setup and is
 * nevertheless run with one thread so every benchmark in the module uses the same state policy.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SourceText
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.Throughput)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class SourceTextBenchmark {

    /**
     * Defines the approximate UTF-16 text size scanned by each invocation.
     */
    private static final int TEXT_CHARS = 1_048_576;

    /**
     * Defines the number of line ranges used by slice and comparison invocations.
     */
    private static final int PROBES = 256;

    /**
     * Selects ASCII or Unicode-rich LF text.
     */
    @NotNull
    @Param({"ASCII_LF", "ASTRAL_LF"})
    public String shape = "";

    /**
     * Holds the immutable wrapper measured by source operations.
     */
    @NotNull
    private SourceText source = SourceText.of("", "");

    /**
     * Holds the same string for raw access baselines.
     */
    @NotNull
    private String raw = "";

    /**
     * Holds the inclusive start of each prepared line range.
     */
    @NotNull
    private int[] starts = new int[0];

    /**
     * Holds the exclusive content end of each prepared line range.
     */
    @NotNull
    private int[] ends = new int[0];

    /**
     * Holds the exact text expected at each prepared range.
     */
    @NotNull
    private String[] expected = new String[0];

    /**
     * Creates state for the JMH harness.
     */
    public SourceTextBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Builds text and prepares line-aligned ranges once per trial.
     *
     * @throws IllegalArgumentException if {@link #shape} contains an unsupported value
     */
    @Setup(Level.Trial)
    public void setUp() {
        this.raw = switch (this.shape) {
            case "ASCII_LF" -> BenchmarkInputs.config(TEXT_CHARS);
            case "ASTRAL_LF" -> BenchmarkInputs.astral(TEXT_CHARS);
            default -> throw new IllegalArgumentException("unknown text shape: " + this.shape);
        };
        this.source = SourceText.of("benchmark", this.raw);
        final LineMap map = this.source.lines();
        final int[] offsets = BenchmarkInputs.ascendingOffsets(this.raw, PROBES);
        this.starts = new int[PROBES];
        this.ends = new int[PROBES];
        this.expected = new String[PROBES];
        for (int index = 0; index < PROBES; index++) {
            final int line = map.lineOf(offsets[index]);
            this.starts[index] = map.lineStart(line);
            this.ends[index] = map.lineContentEnd(line);
            this.expected[index] = this.raw.substring(this.starts[index], this.ends[index]);
        }
    }

    /**
     * Scans all UTF-16 units through {@link SourceText#charAt(int)}.
     *
     * @return the sum of unsigned UTF-16 unit values
     */
    @Benchmark
    @OperationsPerInvocation(TEXT_CHARS)
    public long charAtSum() {
        long result = 0L;
        for (int index = 0; index < this.raw.length(); index++) {
            result += this.source.charAt(index);
        }
        return result;
    }

    /**
     * Scans all UTF-16 units directly through {@link String#charAt(int)}.
     *
     * @return the sum of unsigned UTF-16 unit values
     */
    @Benchmark
    @OperationsPerInvocation(TEXT_CHARS)
    public long charAtSumRaw() {
        long result = 0L;
        for (int index = 0; index < this.raw.length(); index++) {
            result += this.raw.charAt(index);
        }
        return result;
    }

    /**
     * Slices prepared line ranges and folds their lengths.
     *
     * @return the sum of allocated slice lengths
     */
    @Benchmark
    @OperationsPerInvocation(PROBES)
    public int slice() {
        int result = 0;
        for (int index = 0; index < PROBES; index++) {
            result += this.source.slice(this.starts[index], this.ends[index]).length();
        }
        return result;
    }

    /**
     * Compares prepared line strings without creating slices during measurement.
     *
     * @return the number of matching prepared ranges
     */
    @Benchmark
    @OperationsPerInvocation(PROBES)
    public int regionEquals() {
        int result = 0;
        for (int index = 0; index < PROBES; index++) {
            if (this.source.regionEquals(this.starts[index], this.expected[index])) {
                result++;
            }
        }
        return result;
    }
}
