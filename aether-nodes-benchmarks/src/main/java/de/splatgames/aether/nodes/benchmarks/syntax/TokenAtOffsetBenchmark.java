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

package de.splatgames.aether.nodes.benchmarks.syntax;

import de.splatgames.aether.nodes.benchmarks.inputs.BenchmarkInputs;
import de.splatgames.aether.nodes.benchmarks.inputs.ConfigSyntax;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import org.jetbrains.annotations.NotNull;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OperationsPerInvocation;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import java.util.concurrent.TimeUnit;

/**
 * Measures editor-shaped token and smallest-covering-element lookups over a one-mebibyte syntax tree.
 *
 * <p>The immutable tree and 1,024 deterministic UTF-16 offsets are prepared outside the measurement. Offsets include
 * the legal end boundary. Each invocation returns a sum derived from all located elements and runs on one JMH thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class TokenAtOffsetBenchmark {

    /**
     * Number of lookups performed by each measured invocation.
     */
    private static final int PROBES = 1024;

    /**
     * Requested lower bound for generated source characters.
     */
    @Param({"1048576"})
    public int sourceChars;

    /**
     * Root cursor of the prepared immutable tree.
     */
    @NotNull
    private SyntaxNode root = ConfigSyntax.emptyTree().root();

    /**
     * Deterministic UTF-16 offsets in the inclusive document range.
     */
    @NotNull
    private int[] offsets = new int[0];

    /**
     * Creates state for the JMH harness.
     */
    public TokenAtOffsetBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Builds the tree and deterministic lookup offsets once per trial.
     */
    @Setup(Level.Trial)
    public void setUp() {
        final String text = BenchmarkInputs.config(this.sourceChars);
        this.root = ConfigSyntax.tree(text).root();
        this.offsets = BenchmarkInputs.randomOffsets(text, PROBES, BenchmarkInputs.DEFAULT_SEED);
    }

    /**
     * Finds the right-preferred token at every prepared offset.
     *
     * @return the sum of located token full-range starts
     */
    @Benchmark
    @OperationsPerInvocation(PROBES)
    public long tokenAtOffset() {
        long sum = 0L;
        for (final int offset : this.offsets) {
            final SyntaxToken token = this.root.tokenAtOffset(offset).preferRight();
            if (token != null) {
                sum += token.fullRange().start();
            }
        }
        return sum;
    }

    /**
     * Finds the smallest element covering an empty range at every prepared offset.
     *
     * @return the sum of located element full-range starts
     */
    @Benchmark
    @OperationsPerInvocation(PROBES)
    public long coveringElement() {
        long sum = 0L;
        for (final int offset : this.offsets) {
            sum += this.root.coveringElement(TextRange.of(offset, offset)).fullRange().start();
        }
        return sum;
    }
}
