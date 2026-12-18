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
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTraversal;
import de.splatgames.aether.nodes.tree.WalkEvent;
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

import java.util.concurrent.TimeUnit;

/**
 * Measures red-tree iteration through specialized node views and the generic syntax traversal.
 *
 * <p>A one-mebibyte immutable tree is prepared outside the measurement. Each operation consumes one complete iteration
 * and returns its element count. The state is immutable after setup and the benchmark runs single-threaded.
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
public class RedWalkBenchmark {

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
     * Creates state for the JMH harness.
     */
    public RedWalkBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Builds the immutable benchmark tree once per trial.
     */
    @Setup(Level.Trial)
    public void setUp() {
        this.root = ConfigSyntax.tree(BenchmarkInputs.config(this.sourceChars)).root();
    }

    /**
     * Counts enter and leave events from the node-only preorder walk.
     *
     * @return the number of walk events
     */
    @Benchmark
    public int preorder() {
        int count = 0;
        for (final WalkEvent<SyntaxNode> ignored : this.root.preorder()) {
            count++;
        }
        return count;
    }

    /**
     * Counts enter and leave events from the node-and-token preorder walk.
     *
     * @return the number of walk events
     */
    @Benchmark
    public int preorderWithTokens() {
        int count = 0;
        for (final WalkEvent<SyntaxElement> ignored : this.root.preorderWithTokens()) {
            count++;
        }
        return count;
    }

    /**
     * Counts proper descendant nodes.
     *
     * @return the number of descendants excluding the root
     */
    @Benchmark
    public int descendants() {
        int count = 0;
        for (final SyntaxNode ignored : this.root.descendants()) {
            count++;
        }
        return count;
    }

    /**
     * Counts descendant tokens.
     *
     * @return the number of tokens below the root
     */
    @Benchmark
    public int descendantTokens() {
        int count = 0;
        for (final SyntaxToken ignored : this.root.descendantTokens()) {
            count++;
        }
        return count;
    }

    /**
     * Counts nodes from the reusable generic preorder traversal.
     *
     * @return the number of nodes including the root
     */
    @Benchmark
    public int genericPreorder() {
        int count = 0;
        for (final SyntaxNode ignored : SyntaxTraversal.nodes().preorder(this.root)) {
            count++;
        }
        return count;
    }
}
