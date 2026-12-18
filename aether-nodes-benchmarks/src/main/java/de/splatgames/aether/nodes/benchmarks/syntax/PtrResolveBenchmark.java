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
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxNodePtr;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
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

import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Measures resolution of entry pointers in a one-mebibyte configuration syntax tree.
 *
 * <p>The file root has one child per section. Pointer resolution inspects every child of each node on its path, so the
 * wide root contributes directly to the measured cost. The immutable tree and 256 evenly distributed pointers are
 * prepared outside the measurement and consumed by one JMH thread.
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
public class PtrResolveBenchmark {

    /**
     * Number of pointers resolved by each measured invocation.
     */
    private static final int PROBES = 256;

    /**
     * Requested lower bound for generated source characters.
     */
    @Param({"1048576"})
    public int sourceChars;

    /**
     * Prepared attached syntax tree.
     */
    @NotNull
    private SyntaxTree tree = ConfigSyntax.emptyTree();

    /**
     * Evenly distributed pointers into configuration entries.
     */
    @NotNull
    private SyntaxNodePtr[] pointers = new SyntaxNodePtr[0];

    /**
     * Creates state for the JMH harness.
     */
    public PtrResolveBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Builds the tree and captures evenly distributed entry pointers once per trial.
     *
     * @throws IllegalStateException if the generated input has no configuration entry
     */
    @Setup(Level.Trial)
    public void setUp() {
        this.tree = ConfigSyntax.tree(BenchmarkInputs.config(this.sourceChars));
        final List<SyntaxNode> entries = ConfigSyntax.entries(this.tree);
        if (entries.isEmpty()) {
            throw new IllegalStateException("source has no entries: " + this.sourceChars + " characters");
        }
        this.pointers = new SyntaxNodePtr[PROBES];
        for (int index = 0; index < PROBES; index++) {
            final int entryIndex = (int) ((long) index * entries.size() / PROBES);
            this.pointers[index] = SyntaxNodePtr.of(entries.get(entryIndex));
        }
    }

    /**
     * Resolves every prepared pointer and sums the semantic-range starts.
     *
     * @return the sum over 256 resolved entry starts
     */
    @Benchmark
    @OperationsPerInvocation(PROBES)
    public long resolve() {
        long sum = 0L;
        for (final SyntaxNodePtr pointer : this.pointers) {
            sum += pointer.require(this.tree).range().start();
        }
        return sum;
    }
}
