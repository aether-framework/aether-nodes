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

package de.splatgames.aether.nodes.benchmarks.control;

import de.splatgames.aether.nodes.benchmarks.inputs.BenchmarkInputs;
import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.control.BudgetLimits;
import org.jetbrains.annotations.NotNull;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OperationsPerInvocation;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

/**
 * Measures work-loop overhead from ordinary and reserving budget charges.
 *
 * <p>The step pool is set to {@link Long#MAX_VALUE} so one measurement iteration cannot exhaust it. Interval one forces
 * every ordinary step through periodic checks; interval 1,024 measures the unchecked window. Both charging loops use
 * the same plain budget hand-off, so their scores have equivalent compiler visibility. {@link Budget} is mutable and
 * not thread-safe, so benchmark state is confined to one worker thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Budget#step()
 * @see Budget#tryChargeSteps(long)
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.Throughput)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class BudgetStepBenchmark {

    /**
     * Defines the number of character visits and optional charges per invocation.
     */
    private static final int WORK = 1024;

    /**
     * Selects the number of ordinary steps between periodic checks.
     */
    @Param({"1", "1024"})
    public int checkInterval;

    /**
     * Holds exactly {@link #WORK} deterministic characters visited by each method.
     */
    @NotNull
    private String work = "";

    /**
     * Holds counters recreated for each benchmark iteration and shared by both charging loops.
     */
    @NotNull
    private Budget budget = Budget.builder().build();

    /**
     * Creates state for the JMH harness.
     */
    public BudgetStepBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Prepares an identical bounded character workload once per trial.
     */
    @Setup(Level.Trial)
    public void setUpText() {
        this.work = BenchmarkInputs.config(WORK).substring(0, WORK);
    }

    /**
     * Creates an effectively unbounded budget before each warmup or measurement iteration.
     *
     * @throws IllegalArgumentException if {@link #checkInterval} is outside the supported range
     */
    @Setup(Level.Iteration)
    public void newBudget() {
        this.budget = Budget.builder()
                .limits(BudgetLimits.defaults().withMaxSteps(Long.MAX_VALUE))
                .checkInterval(this.checkInterval)
                .build();
    }

    /**
     * Visits the prepared characters without charging a budget.
     *
     * @return the sum of visited UTF-16 units
     */
    @Benchmark
    @OperationsPerInvocation(WORK)
    public int workOnly() {
        int result = 0;
        for (int index = 0; index < WORK; index++) {
            result += this.work.charAt(index);
        }
        return result;
    }

    /**
     * Visits the prepared characters and charges one ordinary step per character.
     *
     * @return the sum of visited UTF-16 units
     */
    @Benchmark
    @OperationsPerInvocation(WORK)
    public int workWithStep() {
        int result = 0;
        for (int index = 0; index < WORK; index++) {
            result += this.work.charAt(index);
            this.budget.step();
        }
        return result;
    }

    /**
     * Visits the prepared characters and attempts one direct reservation per character.
     *
     * @return the sum of visited UTF-16 units, or {@code -1} if an unexpected reservation fails
     */
    @Benchmark
    @OperationsPerInvocation(WORK)
    public int workWithTryCharge() {
        int result = 0;
        for (int index = 0; index < WORK; index++) {
            result += this.work.charAt(index);
            if (!this.budget.tryChargeSteps(1L)) {
                return -1;
            }
        }
        return result;
    }
}
