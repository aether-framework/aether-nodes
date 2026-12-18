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

package de.splatgames.aether.nodes.benchmarks.emit;

import de.splatgames.aether.nodes.emit.CodeWriter;
import de.splatgames.aether.nodes.emit.MappedRegion;
import de.splatgames.aether.nodes.emit.OutputSourceMap;
import de.splatgames.aether.nodes.emit.sourcemap.SourceMapV3Options;
import de.splatgames.aether.nodes.emit.sourcemap.SourceMapV3Writer;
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
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import java.util.concurrent.TimeUnit;

/**
 * Measures mapped generated-text writing, immutable snapshots and Source Map v3 export at compiler scale.
 *
 * <p>The full state records one million nine-character mapped tokens, separated by one character and broken after every
 * eighth token. The resulting generated text is exactly ten million UTF-16 units. Its source unit contains 100,000
 * ten-unit lines, and mapping spans cycle through those lines. Trial setup prepares one writer and snapshot so snapshot
 * and export measurements exclude the initial write.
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
public class CodeWriterBenchmark {

    /**
     * Region count used by the full benchmark.
     */
    private static final int REGION_COUNT = 1_000_000;

    /**
     * Number of source lines shared by benchmark states.
     */
    private static final int SOURCE_LINES = 100_000;

    /**
     * Nine-character token mapped by every region.
     */
    @NotNull
    private static final String TOKEN = "token0000";

    /**
     * Number of regions selected for this benchmark state.
     */
    private final int regions;

    /**
     * Source lineage prepared once for this trial.
     */
    @NotNull
    private SourceMap sources = SourceMap.create();

    /**
     * Source unit whose line starts provide benchmark spans.
     */
    @NotNull
    private SourceUnit source = this.sources.addRoot(SourceText.of("benchmark.pk", ""));

    /**
     * Fully written state used by the snapshot benchmark.
     */
    @NotNull
    private CodeWriter prebuiltWriter = CodeWriter.create();

    /**
     * Immutable snapshot used by the export benchmark.
     */
    @NotNull
    private OutputSourceMap prebuiltMap = OutputSourceMap.empty();

    /**
     * Creates the full JMH benchmark state.
     */
    public CodeWriterBenchmark() {
        this(REGION_COUNT);
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Creates bounded state for the package-local smoke test.
     *
     * @param regions the positive number of mapped regions
     * @throws IllegalArgumentException if {@code regions} is not positive
     */
    CodeWriterBenchmark(final int regions) {
        if (regions < 1) {
            throw new IllegalArgumentException("regions must be at least 1: " + regions);
        }
        this.regions = regions;
    }

    /**
     * Builds the source unit, writer and immutable map once per JMH trial.
     */
    @Setup(Level.Trial)
    public void setUp() {
        this.sources = SourceMap.create();
        this.source = this.sources.addRoot(SourceText.of("benchmark.pk", "token0000\n".repeat(SOURCE_LINES)));
        this.prebuiltWriter = this.buildWriter();
        this.prebuiltMap = this.prebuiltWriter.sourceMap();
    }

    /**
     * Builds all mapped text and consumes its exact length.
     *
     * @return ten times the configured region count
     */
    @Benchmark
    public int write() {
        return this.buildWriter().length();
    }

    /**
     * Snapshots the prebuilt writer and consumes its mapping count.
     *
     * @return the configured region count
     */
    @Benchmark
    public int snapshot() {
        return this.prebuiltWriter.sourceMap().mappings().size();
    }

    /**
     * Exports the prebuilt immutable map and consumes the JSON length.
     *
     * @return the generated Source Map v3 JSON length
     */
    @Benchmark
    public int exportV3() {
        return SourceMapV3Writer.write(
                "benchmark.js", this.prebuiltMap, this.sources, SourceMapV3Options.defaults()).length();
    }

    /**
     * Builds one deterministic writer containing the configured number of regions.
     *
     * @return a writer with no open regions and exactly ten characters per region
     */
    @NotNull
    private CodeWriter buildWriter() {
        final CodeWriter writer = CodeWriter.create();
        for (int region = 0; region < this.regions; region++) {
            final int sourceStart = region % SOURCE_LINES * 10;
            try (final MappedRegion _ = writer.mapped(this.source.span(sourceStart, sourceStart + TOKEN.length()))) {
                writer.write(TOKEN);
            }
            if ((region + 1) % 8 == 0) {
                writer.newline();
            } else {
                writer.write(" ");
            }
        }
        return writer;
    }
}
