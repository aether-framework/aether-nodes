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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import org.jetbrains.annotations.NotNull;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OperationsPerInvocation;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;

import java.util.List;

/**
 * Measures polling of one source and normalized combinations.
 *
 * <p>The combined tokens contain distinct live sources so normalization cannot collapse them. No source is cancelled.
 * {@link Cancellation#NONE} measures the cost paid by a caller that passes the ubiquitous no-cancellation token. The
 * JIT can hoist its monomorphic check, so that score is a lower bound rather than a per-call cost. All measured tokens
 * use one worker per instance.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Cancellation#anyOf(Cancellation, Cancellation)
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.Throughput)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class CancellationBenchmark {

    /**
     * Defines the number of polls performed by each invocation.
     */
    private static final int POLLS = 1024;

    /**
     * Owns the first independent live cancellation token.
     */
    @NotNull
    private final CancellationSource first = CancellationSource.create();

    /**
     * Owns the second independent live cancellation token.
     */
    @NotNull
    private final CancellationSource second = CancellationSource.create();

    /**
     * Owns the third independent live cancellation token.
     */
    @NotNull
    private final CancellationSource third = CancellationSource.create();

    /**
     * Owns the fourth independent live cancellation token.
     */
    @NotNull
    private final CancellationSource fourth = CancellationSource.create();

    /**
     * Holds the no-cancellation token measured as a lower-bound polling baseline.
     */
    @NotNull
    private Cancellation none = Cancellation.NONE;

    /**
     * Holds one source token without combination overhead.
     */
    @NotNull
    private Cancellation single = Cancellation.NONE;

    /**
     * Holds a normalized combination of two distinct source tokens.
     */
    @NotNull
    private Cancellation anyOfTwo = Cancellation.NONE;

    /**
     * Holds a normalized combination of four distinct source tokens.
     */
    @NotNull
    private Cancellation anyOfFour = Cancellation.NONE;

    /**
     * Creates state for the JMH harness.
     */
    public CancellationBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Builds one direct token and two non-collapsible combinations once per trial.
     */
    @Setup(Level.Trial)
    public void setUp() {
        this.single = this.first.token();
        this.anyOfTwo = Cancellation.anyOf(this.first.token(), this.second.token());
        this.anyOfFour = Cancellation.anyOf(List.of(
                this.first.token(), this.second.token(), this.third.token(), this.fourth.token()));
    }

    /**
     * Closes every source after a trial; repeated calls remain valid.
     */
    @TearDown(Level.Trial)
    public void tearDown() {
        this.first.close();
        this.second.close();
        this.third.close();
        this.fourth.close();
    }

    /**
     * Polls the no-cancellation token as a lower-bound baseline.
     *
     * @return the number of observed cancellation requests
     */
    @Benchmark
    @OperationsPerInvocation(POLLS)
    public int pollNone() {
        int result = 0;
        for (int index = 0; index < POLLS; index++) {
            if (this.none.isCancelled()) {
                result++;
            }
        }
        return result;
    }

    /**
     * Polls one live source token.
     *
     * @return the number of observed cancellation requests
     */
    @Benchmark
    @OperationsPerInvocation(POLLS)
    public int pollSingle() {
        int result = 0;
        for (int index = 0; index < POLLS; index++) {
            if (this.single.isCancelled()) {
                result++;
            }
        }
        return result;
    }

    /**
     * Polls a normalized pair of live source tokens.
     *
     * @return the number of observed cancellation requests
     */
    @Benchmark
    @OperationsPerInvocation(POLLS)
    public int pollAnyOfTwo() {
        int result = 0;
        for (int index = 0; index < POLLS; index++) {
            if (this.anyOfTwo.isCancelled()) {
                result++;
            }
        }
        return result;
    }

    /**
     * Polls a normalized combination of four live source tokens.
     *
     * @return the number of observed cancellation requests
     */
    @Benchmark
    @OperationsPerInvocation(POLLS)
    public int pollAnyOfFour() {
        int result = 0;
        for (int index = 0; index < POLLS; index++) {
            if (this.anyOfFour.isCancelled()) {
                result++;
            }
        }
        return result;
    }
}
