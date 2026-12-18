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
import de.splatgames.aether.nodes.benchmarks.inputs.ConfigKind;
import de.splatgames.aether.nodes.benchmarks.inputs.ConfigSyntax;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.green.GreenElement;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import de.splatgames.aether.nodes.syntax.green.GreenTrivia;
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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Measures indexed child and offset lookup around the green node's wide-node threshold.
 *
 * <p>The prepared root has 4, 7, 8, 16, 64 or 10,000 three-character token children. Arity seven is the largest shape
 * without a child-offset table, and arity eight is the smallest shape with one. Each invocation performs 1,024 pinned
 * pseudo-random probes and returns the sum of located offsets. Prepared immutable state is used by one JMH thread.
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
public class WideNodeBenchmark {

    /**
     * Number of lookups performed by each measured invocation.
     */
    private static final int PROBES = 1024;

    /**
     * Number of direct token children in the prepared root.
     */
    @Param({"4", "7", "8", "16", "64", "10000"})
    public int arity;

    /**
     * Root cursor of the prepared detached tree.
     */
    @NotNull
    private SyntaxNode root = ConfigSyntax.emptyTree().root();

    /**
     * Child indexes used by the indexed-access benchmark.
     */
    @NotNull
    private int[] indexes = new int[0];

    /**
     * Text offsets used by the token lookup benchmark.
     */
    @NotNull
    private int[] offsets = new int[0];

    /**
     * Creates state for the JMH harness.
     */
    public WideNodeBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Builds the selected wide node and deterministic lookup sequences.
     *
     * @throws IllegalArgumentException if {@link #arity} is less than one
     */
    @Setup(Level.Trial)
    public void setUp() {
        if (this.arity < 1) {
            throw new IllegalArgumentException("arity must be positive: " + this.arity);
        }
        final List<GreenElement> children = new ArrayList<>(this.arity);
        final GreenTrivia space = new GreenTrivia(ConfigSyntax.kind(ConfigKind.WHITESPACE), " ");
        for (int index = 0; index < this.arity; index++) {
            children.add(GreenToken.of(ConfigSyntax.kind(ConfigKind.IDENT), "ab", List.of(), List.of(space)));
        }
        final GreenNode node = GreenNode.of(ConfigSyntax.kind(ConfigKind.FILE), children);
        this.root = SyntaxTree.detached(node).root();
        this.indexes = BenchmarkInputs.randomOffsets(
                "x".repeat(this.arity - 1), PROBES, BenchmarkInputs.DEFAULT_SEED);
        this.offsets = BenchmarkInputs.randomOffsets(
                this.root.tree().text(), PROBES, BenchmarkInputs.DEFAULT_SEED + 1L);
    }

    /**
     * Looks up direct children by index and sums their full-range starts.
     *
     * @return the sum over 1,024 located child starts
     */
    @Benchmark
    @OperationsPerInvocation(PROBES)
    public long element() {
        long sum = 0L;
        for (final int index : this.indexes) {
            sum += this.root.element(index).fullRange().start();
        }
        return sum;
    }

    /**
     * Looks up tokens by inclusive text offset and sums right-preferred token starts.
     *
     * @return the sum over 1,024 located token starts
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
     * Returns a defensive copy of the prepared child-index sequence for smoke tests.
     *
     * @return a fresh copy of all 1,024 indexes
     */
    @NotNull
    int[] indexes() {
        return this.indexes.clone();
    }

    /**
     * Returns a defensive copy of the prepared text-offset sequence for smoke tests.
     *
     * @return a fresh copy of all 1,024 offsets
     */
    @NotNull
    int[] offsets() {
        return this.offsets.clone();
    }
}
