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
import de.splatgames.aether.nodes.syntax.SyntaxDump;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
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
 * Measures deterministic indented and S-expression dumps of a one-mebibyte syntax tree.
 *
 * <p>The immutable tree is prepared outside the measurement. Each invocation renders the whole tree into a new string
 * and returns that string to the harness. The benchmark uses one thread.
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
public class SyntaxDumpBenchmark {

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
    public SyntaxDumpBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Builds the immutable tree once per trial.
     */
    @Setup(Level.Trial)
    public void setUp() {
        this.root = ConfigSyntax.tree(BenchmarkInputs.config(this.sourceChars)).root();
    }

    /**
     * Renders the complete indented tree dump.
     *
     * @return the deterministic indented dump
     */
    @NotNull
    @Benchmark
    public String indented() {
        return SyntaxDump.indented(this.root);
    }

    /**
     * Renders the complete S-expression tree dump.
     *
     * @return the deterministic S-expression dump
     */
    @NotNull
    @Benchmark
    public String sexpr() {
        return SyntaxDump.sexpr(this.root);
    }
}
