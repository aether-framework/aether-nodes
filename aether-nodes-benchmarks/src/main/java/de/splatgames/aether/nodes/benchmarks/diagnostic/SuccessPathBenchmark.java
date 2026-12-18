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

import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import org.jetbrains.annotations.NotNull;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

/**
 * Measures allocation and latency of creating a default collector and checking its no-error success path.
 *
 * <p>Run with JMH's garbage-collection profiler to observe the allocation floor. No diagnostic, collection or proof
 * state is allocated after the collector itself.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Diagnostics#hasErrors()
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class SuccessPathBenchmark {

    /**
     * Policy passed through the explicit factory to keep trial state observable.
     */
    @NotNull
    private DiagnosticPolicy policy = DiagnosticPolicy.DEFAULT;

    /**
     * Creates state for the JMH harness.
     */
    public SuccessPathBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Restores the default policy before each trial.
     */
    @Setup(Level.Trial)
    public void setUp() {
        this.policy = DiagnosticPolicy.DEFAULT;
    }

    /**
     * Creates a collector and reads its field-only no-error state.
     *
     * @return {@code false}
     */
    @Benchmark
    public boolean createAndCheck() {
        return Diagnostics.create(this.policy).hasErrors();
    }
}
