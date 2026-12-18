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

package de.splatgames.aether.nodes.benchmarks.preprocess;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.text.SubstitutionSyntax;
import de.splatgames.aether.nodes.preprocess.text.TemplateTextMacro;
import de.splatgames.aether.nodes.preprocess.text.TextMacroTable;
import de.splatgames.aether.nodes.preprocess.text.TextPreprocessor;
import de.splatgames.aether.nodes.source.ProvenanceDetail;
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
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import java.util.ArrayList;
import java.util.List;

/**
 * Measures complete text-preprocessor runs over mixed literal and substituted configuration lines.
 *
 * <p>Every invocation creates a fresh source map and output assembly. Setup prepares 64 predefined value macros and an
 * exact-size deterministic input whose alternating lines are literal or contain one substitution. A JDK 25 probe with
 * 200,000 small substitutions retained about 700 bytes per {@link ProvenanceDetail#FULL} expansion unit, so the
 * provenance parameter exposes the allocation-heavy and provenance-free paths separately.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TextPreprocessor
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.Throughput)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class TextPreprocessorBenchmark {

    /**
     * Defines how many predefined value macros appear in the generated workload.
     */
    private static final int VALUE_MACROS = 64;

    /**
     * Selects the exact UTF-16 size of the root configuration text.
     */
    @Param({"10485760"})
    public int chars = 10_485_760;

    /**
     * Selects full or absent intermediate provenance.
     */
    @NotNull
    @Param({"FULL", "NONE"})
    public String detail = "FULL";

    /**
     * Stores the deterministic configuration text prepared outside measurement.
     */
    @NotNull
    private String input = "";

    /**
     * Stores the immutable predefined macro table prepared outside measurement.
     */
    @NotNull
    private TextMacroTable predefined = TextMacroTable.empty();

    /**
     * Stores the immutable processor configured for the selected detail mode.
     */
    @NotNull
    private TextPreprocessor processor = TextPreprocessor.builder().build();

    /**
     * Creates state for the JMH harness.
     */
    public TextPreprocessorBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Builds the exact-size input, predefined macros, and processor once per trial.
     *
     * @throws IllegalArgumentException if {@link #chars} is negative or {@link #detail} is not a provenance detail
     */
    @Setup(Level.Trial)
    public void setUp() {
        if (this.chars < 0) {
            throw new IllegalArgumentException("chars must be non-negative: " + this.chars);
        }
        this.input = input(this.chars);
        final List<TemplateTextMacro> macros = new ArrayList<>(VALUE_MACROS);
        for (int index = 0; index < VALUE_MACROS; index++) {
            macros.add(TemplateTextMacro.of("VALUE" + index, "v" + index));
        }
        this.predefined = TextMacroTable.of(macros);
        this.processor = TextPreprocessor.builder()
                .substitution(SubstitutionSyntax.delimited("${", "}"))
                .detail(ProvenanceDetail.valueOf(this.detail))
                .build();
    }

    /**
     * Runs one complete preprocessing session on a fresh source-map lineage.
     *
     * @return the exact UTF-16 output length
     */
    @Benchmark
    public int run() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("benchmark.cfg", this.input));
        final Diagnostics diagnostics = Diagnostics.create();
        return this.processor.run(PreprocessRequest.of(root, diagnostics), this.predefined).text().length();
    }

    /**
     * Generates alternating substitution and literal lines without truncating a substitution spelling.
     *
     * @param chars the exact desired UTF-16 length
     * @return deterministic text of exactly {@code chars} UTF-16 units
     */
    @NotNull
    private static String input(final int chars) {
        final StringBuilder result = new StringBuilder(chars);
        int line = 0;
        while (result.length() < chars) {
            final String next = (line & 1) == 0
                    ? "key" + line + " = ${VALUE" + line % VALUE_MACROS + "}\n"
                    : "plain" + line + " = text\n";
            final int remaining = chars - result.length();
            if (next.length() > remaining) {
                result.append("x".repeat(remaining));
                break;
            }
            result.append(next);
            line++;
        }
        return result.toString();
    }
}
