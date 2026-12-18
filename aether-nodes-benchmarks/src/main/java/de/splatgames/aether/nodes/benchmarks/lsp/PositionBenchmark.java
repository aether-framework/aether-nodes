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
package de.splatgames.aether.nodes.benchmarks.lsp;

import de.splatgames.aether.nodes.benchmarks.inputs.BenchmarkInputs;
import de.splatgames.aether.nodes.lsp.convert.PositionConverter;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.source.text.SourceText;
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
import org.openjdk.jmh.annotations.Warmup;

/**
 * Measures UTF-16 offset and LSP-position conversion over one-mebibyte ASCII and astral texts.
 *
 * <p>Trial setup constructs the line map and 1,024 deterministic random offsets and positions outside measured work.
 * Each invocation rotates through those inputs, preventing a single hot coordinate from dominating the result.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class PositionBenchmark {

    /**
     * Benchmark text kind.
     */
    @NotNull
    @Param({"ascii", "astral"})
    public String kind = "ascii";

    /**
     * Converter prepared for the trial text.
     */
    @NotNull
    private PositionConverter converter = PositionConverter.of(SourceText.of("empty", ""));

    /**
     * Deterministic offsets selected from the trial text.
     */
    @NotNull
    private int[] offsets = new int[0];

    /**
     * Positions corresponding exactly to {@link #offsets}.
     */
    @NotNull
    private LspPosition[] positions = new LspPosition[0];

    /**
     * Rotating operation index.
     */
    private int index;

    /**
     * Creates benchmark state for JMH.
     */
    public PositionBenchmark() {
        // JMH creates state through the public no-argument constructor.
    }

    /**
     * Builds trial text, converter and deterministic coordinate inputs.
     *
     * @throws IllegalArgumentException if {@link #kind} is unknown
     */
    @Setup(Level.Trial)
    public void setUp() {
        final String text = switch (this.kind) {
            case "ascii" -> BenchmarkInputs.config(1_048_576);
            case "astral" -> BenchmarkInputs.astral(1_048_576);
            default -> throw new IllegalArgumentException("unknown text kind " + this.kind);
        };
        this.converter = PositionConverter.of(SourceText.of(this.kind, text));
        this.offsets = BenchmarkInputs.randomOffsets(text, 1_024, BenchmarkInputs.DEFAULT_SEED);
        this.positions = new LspPosition[this.offsets.length];
        for (int input = 0; input < this.offsets.length; input++) {
            this.positions[input] = this.converter.toPosition(this.offsets[input]);
        }
        this.index = 0;
    }

    /**
     * Converts one rotating random UTF-16 offset.
     *
     * @return corresponding LSP position
     */
    @NotNull
    @Benchmark
    public LspPosition toPosition() {
        final int current = this.nextIndex();
        return this.converter.toPosition(this.offsets[current]);
    }

    /**
     * Converts one rotating precomputed LSP position.
     *
     * @return corresponding UTF-16 offset
     */
    @Benchmark
    public int toOffset() {
        final int current = this.nextIndex();
        return this.converter.toOffset(this.positions[current]);
    }

    /**
     * Advances the rotating input index.
     *
     * @return index selected for this operation
     */
    private int nextIndex() {
        final int current = this.index;
        this.index = current + 1 & 1_023;
        return current;
    }
}
