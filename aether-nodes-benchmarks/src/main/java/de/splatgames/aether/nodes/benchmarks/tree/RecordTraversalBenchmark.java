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

package de.splatgames.aether.nodes.benchmarks.tree;

import de.splatgames.aether.nodes.tree.Strategy;
import de.splatgames.aether.nodes.tree.TreeFold;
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

import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Measures generic record traversal, rewriting and dumping against a hand-written pattern switch.
 *
 * <p>Heights 10 and 14 contain 2,047 and 32,767 nodes, respectively, exposing changes in cost per node as a balanced
 * tree grows. The immutable tree, fold callback and rewrite strategies are prepared outside the measurement. Generic
 * operations target compilation passes rather than interpreter loops; the recursive hand-written baseline is bounded at
 * height 20. Mutable rewriter state is confined to one benchmark thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class RecordTraversalBenchmark {

    /**
     * Height of the complete balanced expression tree.
     */
    @Param({"10", "14"})
    public int height;

    /**
     * Prepared immutable expression root.
     */
    @NotNull
    private BenchmarkExpr root = BenchmarkExpr.balanced(0);

    /**
     * Post-order arithmetic reduction used by the generic fold.
     */
    @NotNull
    private TreeFold<BenchmarkExpr, Long> fold = RecordTraversalBenchmark::foldNode;

    /**
     * Always-failing strategy used to measure unchanged bottom-up rewrites.
     */
    @NotNull
    private Strategy<BenchmarkExpr> noOp = Strategy.fail();

    /**
     * Leaf rule that changes values divisible by ten.
     */
    @NotNull
    private Strategy<BenchmarkExpr> tenPercent = Strategy.rule(BenchmarkExpr.Num.class,
            number -> number.value() % 10L == 0L ? new BenchmarkExpr.Num(number.value() + 1L) : null);

    /**
     * Creates state for the JMH harness.
     */
    public RecordTraversalBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Builds the selected tree and prepares callbacks once per trial.
     */
    @Setup(Level.Trial)
    public void setUp() {
        this.root = BenchmarkExpr.balanced(this.height);
        this.fold = RecordTraversalBenchmark::foldNode;
        this.noOp = Strategy.fail();
        this.tenPercent = Strategy.rule(BenchmarkExpr.Num.class,
                number -> number.value() % 10L == 0L ? new BenchmarkExpr.Num(number.value() + 1L) : null);
    }

    /**
     * Evaluates the tree through generic post-order folding.
     *
     * @return the arithmetic result
     */
    @Benchmark
    public long foldGeneric() {
        return BenchmarkExpr.TREES.traversal().fold(this.root, this.fold);
    }

    /**
     * Evaluates the tree through the hand-written recursive pattern switch.
     *
     * @return the arithmetic result
     */
    @Benchmark
    public long foldHandWritten() {
        return BenchmarkExpr.evaluate(this.root);
    }

    /**
     * Counts nodes produced by generic preorder traversal.
     *
     * @return the total node count
     */
    @Benchmark
    public int preorderGeneric() {
        int count = 0;
        for (final BenchmarkExpr ignored : BenchmarkExpr.TREES.traversal().preorder(this.root)) {
            count++;
        }
        return count;
    }

    /**
     * Applies an always-failing bottom-up strategy.
     *
     * @return the unchanged root instance
     */
    @NotNull
    @Benchmark
    public BenchmarkExpr rewriteNoOp() {
        return BenchmarkExpr.TREES.rewriter().bottomUp(this.root, this.noOp);
    }

    /**
     * Increments every leaf whose value is divisible by ten.
     *
     * @return the rebuilt root containing changed leaves
     */
    @NotNull
    @Benchmark
    public BenchmarkExpr rewriteTenPercent() {
        return BenchmarkExpr.TREES.rewriter().bottomUp(this.root, this.tenPercent);
    }

    /**
     * Renders the complete deterministic record-tree dump.
     *
     * @return the indented record-tree dump
     */
    @NotNull
    @Benchmark
    public String dump() {
        return BenchmarkExpr.TREES.dump(this.root);
    }

    /**
     * Returns the prepared root for package-local identity assertions.
     *
     * @return the immutable benchmark root
     */
    @NotNull
    BenchmarkExpr root() {
        return this.root;
    }

    /**
     * Combines a node with its already-computed child values.
     *
     * @param node the record node being reduced
     * @param children child results in declaration order
     * @return the arithmetic result for the subtree
     */
    @NotNull
    private static Long foldNode(@NotNull final BenchmarkExpr node, @NotNull final List<Long> children) {
        return switch (node) {
            case BenchmarkExpr.Num(final long value) -> value;
            case BenchmarkExpr.Add _ -> children.get(0) + children.get(1);
            case BenchmarkExpr.Mul _ -> children.get(0) * children.get(1);
        };
    }
}
