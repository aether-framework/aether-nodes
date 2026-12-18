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

package de.splatgames.aether.nodes.benchmarks.query;

import de.splatgames.aether.nodes.pipeline.query.InputDef;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.query.IncrementalQueryEngine;
import de.splatgames.aether.nodes.query.QueryCancelledException;
import de.splatgames.aether.nodes.query.Snapshot;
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
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;
import org.openjdk.jmh.infra.Blackhole;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

/**
 * Measures the time for an incremental writer to cancel and pass a polling reader.
 *
 * <p>The reader remains in a provider and checks cancellation at the configured interval. Each invocation starts after
 * the reader has entered the current revision, then measures the update that cancels that revision, waits for its
 * snapshot to close and publishes the next tick. Results are recorded and never gate the build.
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
public class CancellationLatencyBenchmark {

    /**
     * Tick read by the polling provider.
     */
    private static final InputDef<Integer, Integer> TICK = InputDef.of("benchmarkCancellationTick");

    /**
     * Maximum time for one reader-entry or reader-stop handshake.
     */
    private static final Duration HANDSHAKE_TIMEOUT = Duration.ofSeconds(2);

    /**
     * Number of provider iterations between cancellation checks.
     */
    @Param({"4096"})
    public int pollInterval;

    /**
     * Reader implementation selected by the JMH parameter.
     */
    @NotNull
    @Param({"platform", "virtual"})
    public String readerThread = "platform";

    /**
     * Engine contested by the reader and benchmark writer.
     */
    @NotNull
    private IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();

    /**
     * Non-terminating provider definition rebuilt for each trial.
     */
    @NotNull
    private QueryDef<Integer, Long> spin = QueryDef.of("benchmarkCancellationSpin", (context, key) -> 0L);

    /**
     * Reader thread rebuilt and started for each trial.
     */
    @NotNull
    private Thread reader = Thread.ofPlatform().unstarted(() -> {
    });

    /**
     * Revision most recently entered by the polling provider.
     */
    private volatile long enteredRevision;

    /**
     * Requests that the reader stop after its active provider is cancelled.
     */
    private volatile boolean stop;

    /**
     * Value published by the next measured update.
     */
    private int tick;

    /**
     * Creates state for the JMH harness.
     */
    public CancellationLatencyBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Builds the engine and starts the configured reader for one trial.
     *
     * @throws IllegalArgumentException if the polling interval is not positive or the reader kind is unknown
     */
    @Setup(Level.Trial)
    public void setUp() {
        this.engine.close();
        if (this.pollInterval <= 0) {
            throw new IllegalArgumentException("pollInterval must be positive: " + this.pollInterval);
        }
        this.engine = IncrementalQueryEngine.builder().build();
        this.spin = QueryDef.of("benchmarkCancellationSpin", this::spin);
        this.enteredRevision = Long.MIN_VALUE;
        this.stop = false;
        this.tick = 0;
        this.reader = switch (this.readerThread) {
            case "platform" -> Thread.ofPlatform().name("cancellation-latency-reader").unstarted(this::read);
            case "virtual" -> Thread.ofVirtual().name("cancellation-latency-reader").unstarted(this::read);
            default -> throw new IllegalArgumentException("unknown readerThread: " + this.readerThread);
        };
        this.reader.start();
    }

    /**
     * Waits until the provider has entered the engine's current revision.
     *
     * @throws IllegalStateException if the reader does not enter within two seconds
     */
    @Setup(Level.Invocation)
    public void awaitReader() {
        final long revision = this.engine.revision();
        final long deadline = System.nanoTime() + HANDSHAKE_TIMEOUT.toNanos();
        while (this.enteredRevision != revision) {
            if (System.nanoTime() - deadline >= 0L) {
                throw new IllegalStateException("the reader did not enter the provider");
            }
            Thread.onSpinWait();
        }
    }

    /**
     * Acquires the writer gate, cancels the reader and publishes the next tick.
     *
     * @return the newly published revision
     */
    @Benchmark
    public long acquireWriter() {
        this.tick++;
        this.engine.update(writer -> writer.set(TICK, 0, this.tick));
        return this.engine.revision();
    }

    /**
     * Stops and joins the reader, then closes the engine.
     *
     * @throws IllegalStateException if the reader does not stop within two seconds or joining is interrupted
     */
    @TearDown(Level.Trial)
    public void tearDown() {
        this.stop = true;
        this.engine.close();
        try {
            this.reader.join(HANDSHAKE_TIMEOUT);
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while stopping the reader", interrupted);
        }
        if (this.reader.isAlive()) {
            throw new IllegalStateException("the reader did not stop");
        }
    }

    /**
     * Runs snapshots until trial teardown cancels the active provider.
     */
    private void read() {
        while (!this.stop) {
            try (Snapshot snapshot = this.engine.snapshot()) {
                snapshot.get(this.spin, 0);
            } catch (final QueryCancelledException expected) {
                // The measured writer cancels each active revision.
            } catch (final IllegalStateException closed) {
                return;
            }
        }
    }

    /**
     * Polls cancellation after each configured number of units of CPU work.
     *
     * @param context the active query context
     * @param key the tick key
     * @return no value because cancellation ends every invocation
     */
    @NotNull
    private Long spin(@NotNull final QueryContext context, @NotNull final Integer key) {
        context.inputOrNull(TICK, key);
        this.enteredRevision = context.revision();
        int iteration = 0;
        while (true) {
            Blackhole.consumeCPU(1L);
            iteration++;
            if (iteration == this.pollInterval) {
                context.checkCancelled();
                iteration = 0;
            }
        }
    }
}
