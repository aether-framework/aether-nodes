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

package de.splatgames.aether.nodes.benchmarks.report;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.driver.report.JsonLinesDiagnosticWriter;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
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

import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Measures JSON Lines serialization of ten thousand diagnostics anchored in one included source.
 *
 * <p>Every prepared diagnostic has a resolvable include origin. The parameter therefore isolates the cost and output
 * size of provenance emission without changing the source map or diagnostic model. Trial setup constructs all source
 * and diagnostic objects outside the measured operation.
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
public class JsonLinesWriterBenchmark {

    /**
     * Number of diagnostics serialized by each invocation.
     */
    private static final int DIAGNOSTIC_COUNT = 10_000;

    /**
     * Whether the writer emits the prepared include origins.
     */
    @Param({"true", "false"})
    public boolean origins;

    /**
     * Source map containing the root and included benchmark source.
     */
    @NotNull
    private SourceMap sources = SourceMap.create();

    /**
     * Ordered diagnostics prepared for the current trial.
     */
    @NotNull
    private List<Diagnostic> diagnostics = List.of();

    /**
     * Creates state for the JMH harness.
     */
    public JsonLinesWriterBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Builds the fixed source lineage and ten-thousand-diagnostic workload once per trial.
     */
    @Setup(Level.Trial)
    public void setUp() {
        this.sources = SourceMap.create();
        final SourceUnit root = this.sources.addRoot(SourceText.of(
                "benchmark.an", "@include \"values.inc\"\n"));
        final SourceUnit included = this.sources.addIncluded(
                root.span(),
                SourceText.of("values.inc", "value = 1\n".repeat(DIAGNOSTIC_COUNT)),
                ResourceId.parse("file:///benchmark/values.inc"));
        final ArrayList<Diagnostic> values = new ArrayList<>(DIAGNOSTIC_COUNT);
        for (int index = 0; index < DIAGNOSTIC_COUNT; index++) {
            final int offset = 10 * index + 8;
            values.add(Diagnostic.error(included.span(offset, offset + 1), "invalid value"));
        }
        this.diagnostics = List.copyOf(values);
    }

    /**
     * Serializes every prepared diagnostic to one compact JSON Lines stream.
     *
     * @return ten thousand LF-terminated diagnostic records
     */
    @NotNull
    @Benchmark
    public String write() {
        final StringWriter out = new StringWriter();
        try (JsonLinesDiagnosticWriter writer = JsonLinesDiagnosticWriter.builder(out, this.sources)
                .origins(this.origins)
                .build()) {
            for (final Diagnostic diagnostic : this.diagnostics) {
                writer.accept(diagnostic);
            }
        }
        return out.toString();
    }
}
