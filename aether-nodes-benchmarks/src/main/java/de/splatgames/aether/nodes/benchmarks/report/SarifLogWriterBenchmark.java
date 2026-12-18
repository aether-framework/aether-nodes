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
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.driver.report.SarifLogWriter;
import de.splatgames.aether.nodes.driver.report.SarifOptions;
import de.splatgames.aether.nodes.driver.report.ToolDescriptor;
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
 * Measures compact SARIF serialization of ten thousand located results spanning twenty rules.
 *
 * <p>Immutable class state holds the code declarations, while trial setup creates the source map, diagnostics and
 * options outside measurement. The parameter isolates source-snippet extraction and emission while retaining the same
 * result and rule model.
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
public class SarifLogWriterBenchmark {

    /**
     * Number of SARIF results serialized by each invocation.
     */
    private static final int RESULT_COUNT = 10_000;

    /**
     * Number of distinct driver rules referenced by the workload.
     */
    private static final int RULE_COUNT = 20;

    /**
     * Code space used only by this benchmark's deterministic rule declarations.
     */
    @NotNull
    private static final CodeSpace CODE_SPACE = CodeSpace.numeric("BM")
            .displayName("Report benchmark")
            .build();

    /**
     * Ordered set of twenty benchmark rule declarations.
     */
    @NotNull
    private static final List<DiagnosticCode> CODES = createCodes();

    /**
     * Stable producer metadata written into each measured log.
     */
    @NotNull
    private static final ToolDescriptor TOOL = new ToolDescriptor("report-benchmark", "1.0", null);

    /**
     * Whether physical regions contain source snippets.
     */
    @Param({"true", "false"})
    public boolean snippets;

    /**
     * Source map containing the benchmark source.
     */
    @NotNull
    private SourceMap sources = SourceMap.create();

    /**
     * Ordered diagnostics prepared for the current trial.
     */
    @NotNull
    private List<Diagnostic> diagnostics = List.of();

    /**
     * Writer options prepared for the current trial.
     */
    @NotNull
    private SarifOptions options = SarifOptions.defaults();

    /**
     * Creates state for the JMH harness.
     */
    public SarifLogWriterBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Builds the fixed source, ten thousand coded diagnostics and compact writer options once per trial.
     */
    @Setup(Level.Trial)
    public void setUp() {
        this.sources = SourceMap.create();
        final SourceUnit unit = this.sources.addRoot(
                SourceText.of("benchmark.an", "value = 1\n".repeat(RESULT_COUNT)));
        final ArrayList<Diagnostic> values = new ArrayList<>(RESULT_COUNT);
        for (int index = 0; index < RESULT_COUNT; index++) {
            final int offset = 10 * index + 8;
            final DiagnosticCode code = CODES.get(index % RULE_COUNT);
            values.add(Diagnostic.builder(code, Message.text("invalid value"))
                    .label(Label.primary(unit.span(offset, offset + 1)))
                    .build());
        }
        this.diagnostics = List.copyOf(values);
        this.options = SarifOptions.builder()
                .snippets(this.snippets)
                .prettyPrint(false)
                .build();
    }

    /**
     * Serializes every prepared result and its twenty-rule catalog to one compact SARIF log.
     *
     * @return one LF-terminated SARIF 2.1.0 document
     */
    @NotNull
    @Benchmark
    public String write() {
        final StringWriter out = new StringWriter();
        try (SarifLogWriter writer = SarifLogWriter.create(out, this.sources, TOOL, this.options)) {
            for (final Diagnostic diagnostic : this.diagnostics) {
                writer.accept(diagnostic);
            }
        }
        return out.toString();
    }

    /**
     * Creates the twenty numeric declarations used to exercise SARIF rule cataloging.
     *
     * @return immutable declarations in numeric order
     */
    @NotNull
    private static List<DiagnosticCode> createCodes() {
        final ArrayList<DiagnosticCode> codes = new ArrayList<>(RULE_COUNT);
        for (int number = 1; number <= RULE_COUNT; number++) {
            final String id = number < 10 ? "BM000" + number : "BM00" + number;
            codes.add(CODE_SPACE.declare(id, Severity.ERROR, "benchmark rule " + number));
        }
        return List.copyOf(codes);
    }
}
