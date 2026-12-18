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

import de.splatgames.aether.nodes.diagnostic.render.Provenance;
import de.splatgames.aether.nodes.diagnostic.render.ResolvedSpan;
import de.splatgames.aether.nodes.source.ExpansionBuilder;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceLimits;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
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
 * Measures bounded provenance resolution across varying lineage depths and segment-table sizes.
 *
 * <p>Trial setup creates a legal expansion DAG whose selected one-code-unit argument maps through every level. Each
 * expansion has the requested number of one-code-unit segments, and the selected argument is the final segment so its
 * lookup exercises the complete binary-search range. Setup is outside measurement.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Provenance#resolve(Span, SourceMap)
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class ProvenanceBenchmark {

    /**
     * Number of expanded origins traversed by one resolution.
     */
    @Param({"1", "16", "256"})
    public int depth = 1;

    /**
     * Number of source segments stored in each expansion.
     */
    @Param({"1", "1000"})
    public int segmentCount = 1;

    /**
     * Source lineage prepared for the current trial.
     */
    @NotNull
    private SourceMap sources = SourceMap.create();

    /**
     * Deepest one-code-unit argument span resolved by the benchmark.
     */
    @NotNull
    private Span span = Span.empty(SourceId.of(0), 0);

    /**
     * Creates state for the JMH harness.
     */
    public ProvenanceBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Builds one legal lineage and its deterministic segment tables before measurement.
     *
     * @throws IllegalArgumentException if a parameter is outside its declared range
     */
    @Setup(Level.Trial)
    public void setUp() {
        if (this.depth < 1 || this.depth > 256) {
            throw new IllegalArgumentException("depth must be in [1, 256]: " + this.depth);
        }
        if (this.segmentCount < 1 || this.segmentCount > 1000) {
            throw new IllegalArgumentException("segmentCount must be in [1, 1000]: " + this.segmentCount);
        }
        this.sources = SourceMap.create(SourceLimits.defaults().withMaxExpansionDepth(4096));
        final SourceUnit root = this.sources.addRoot(SourceText.of("benchmark", "x"));
        final Span rootSpan = root.span();
        Span current = rootSpan;
        for (int level = 0; level < this.depth; level++) {
            final ExpansionBuilder expansion = this.sources.beginExpansion(
                    current, "M" + level, ExpansionKind.FUNCTION_MACRO);
            appendPrefix(expansion, rootSpan, this.segmentCount - 1);
            final SourceUnit next = expansion.appendCopied(current, SegmentRole.ARGUMENT).finish();
            current = next.span(this.segmentCount - 1, this.segmentCount);
        }
        this.span = current;
    }

    /**
     * Resolves the prepared deepest argument to editable source.
     *
     * @return the bounded structural resolution result
     */
    @NotNull
    @Benchmark
    public ResolvedSpan resolve() {
        return Provenance.resolve(this.span, this.sources);
    }

    /**
     * Appends distinct one-code-unit prefix segments so adjacent entries cannot merge.
     *
     * @param expansion the expansion receiving prefix segments
     * @param rootSpan the stable definition spelling used by alternating entries
     * @param count the number of prefix segments to append
     */
    @SuppressWarnings("CheckReturnValue")
    private static void appendPrefix(@NotNull final ExpansionBuilder expansion,
                                     @NotNull final Span rootSpan, final int count) {
        for (int index = 0; index < count; index++) {
            if ((index & 1) == 0) {
                expansion.appendCopied(rootSpan, SegmentRole.DEFINITION);
            } else {
                expansion.appendSynthesized("x");
            }
        }
    }
}
