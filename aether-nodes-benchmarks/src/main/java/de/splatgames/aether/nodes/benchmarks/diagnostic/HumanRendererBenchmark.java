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

package de.splatgames.aether.nodes.benchmarks.diagnostic;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.render.ColorMode;
import de.splatgames.aether.nodes.diagnostic.render.GlyphSet;
import de.splatgames.aether.nodes.diagnostic.render.HumanLayout;
import de.splatgames.aether.nodes.diagnostic.render.HumanRenderer;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import java.util.ArrayList;
import java.util.List;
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
 * Measures human rendering over one thousand diagnostics and both ordinary and minified source shapes.
 *
 * <p>The ordinary shapes share a 10,000-line file and isolate ASCII, Unicode-glyph and colour costs. The minified
 * shape places labels near column 90,000 of a 100,000-column line, exercising complete line preparation plus bounded
 * source windows. Results are measurements only and never gate correctness.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HumanRenderer
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class HumanRendererBenchmark {

    /**
     * Input and rendering profile selected by the JMH harness.
     */
    @NotNull
    @Param({"ASCII", "UNICODE", "COLOR", "MINIFIED", "PROSE"})
    public String shape = "ASCII";

    /**
     * Source-map snapshot prepared for the selected trial.
     */
    @NotNull
    private SourceMap sources = SourceMap.create();

    /**
     * Ordered thousand-diagnostic workload.
     */
    @NotNull
    private DiagnosticList diagnostics = DiagnosticList.empty();

    /**
     * Immutable renderer matching the selected shape.
     */
    @NotNull
    private HumanRenderer renderer = HumanRenderer.forTesting();

    /**
     * Creates state for the JMH harness.
     */
    public HumanRendererBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Builds the deterministic source, diagnostics and renderer for one trial.
     *
     * @throws IllegalArgumentException if {@link #shape} is not a declared parameter
     */
    @Setup(Level.Trial)
    public void setUp() {
        this.sources = SourceMap.create();
        final boolean minified = this.shape.equals("MINIFIED");
        final String source = minified ? "a".repeat(100_000) : "value = 1\n".repeat(10_000);
        final SourceUnit unit = this.sources.addRoot(SourceText.of("benchmark.an", source));
        final List<Diagnostic> values = new ArrayList<>(1_000);
        for (int index = 0; index < 1_000; index++) {
            final int offset = minified ? 90_000 + index % 1_000 : index * 10;
            values.add(Diagnostic.error(unit.span(offset, offset + 1), "invalid value"));
        }
        this.diagnostics = DiagnosticList.of(values);
        this.renderer = switch (this.shape) {
            case "ASCII" -> HumanRenderer.builder().footer(false).build();
            case "UNICODE" -> HumanRenderer.builder().glyphs(GlyphSet.UNICODE).footer(false).build();
            case "COLOR" -> HumanRenderer.builder().color(ColorMode.ALWAYS).footer(false).build();
            case "MINIFIED" -> HumanRenderer.builder().maxWidth(80).footer(false).build();
            case "PROSE" -> HumanRenderer.builder().layout(HumanLayout.PROSE).footer(false).build();
            default -> throw new IllegalArgumentException("unknown render shape: " + this.shape);
        };
    }

    /**
     * Renders the complete selected workload into one string.
     *
     * @return deterministic non-empty human-readable output
     */
    @Benchmark
    @NotNull
    public String render() {
        return this.renderer.renderToString(this.diagnostics, this.sources);
    }
}
