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

package de.splatgames.aether.nodes.benchmarks.process;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.process.exec.Command;
import de.splatgames.aether.nodes.process.exec.Exec;
import de.splatgames.aether.nodes.process.exec.ExecLimits;
import de.splatgames.aether.nodes.process.exec.ExecResult;
import de.splatgames.aether.nodes.process.exec.RunningProcess;
import de.splatgames.aether.nodes.process.exec.Streams;
import org.jetbrains.annotations.NotNull;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Measures one child-JVM spawn with bounded capture and batches of concurrently owned child JVMs.
 *
 * <p>Each invocation includes child startup, isolated working-directory creation and deletion, stream pumping, exit
 * observation, and result construction. The child class uses only JDK output and the command class path contains its
 * code-source directory.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Fork(1)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
public class ExecBenchmark {

    /**
     * Default number of children started by the concurrent benchmark.
     */
    private static final int DEFAULT_CONCURRENCY = 100;

    /**
     * Output size selected by JMH for the single-spawn benchmark.
     */
    @Param({"1024", "67108864"})
    public int outputBytes;

    /**
     * Number of children started before concurrent settlement waits.
     */
    private final int concurrency;

    /**
     * Creates the full JMH benchmark state.
     */
    public ExecBenchmark() {
        this(DEFAULT_CONCURRENCY);
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Creates bounded state for the package-local smoke test.
     *
     * @param concurrency positive concurrent child count
     * @throws IllegalArgumentException if {@code concurrency} is not positive
     */
    ExecBenchmark(final int concurrency) {
        if (concurrency < 1) {
            throw new IllegalArgumentException("concurrency must be at least 1: " + concurrency);
        }
        this.concurrency = concurrency;
    }

    /**
     * Starts one child, captures its configured output, and consumes the exact byte count.
     *
     * @return captured byte count
     */
    @Benchmark
    public long spawnAndCapture() {
        return Exec.run(command(this.outputBytes)).stdout().totalBytes();
    }

    /**
     * Starts all configured children before awaiting them and consumes their combined capture size.
     *
     * @return 1,024 times the configured concurrency
     */
    @Benchmark
    public long concurrentSpawns() {
        final List<RunningProcess> processes = new ArrayList<>(this.concurrency);
        long total = 0L;
        try {
            for (int index = 0; index < this.concurrency; index++) {
                processes.add(Exec.start(command(1_024), ExecLimits.defaults(), Streams.capture()));
            }
            for (final RunningProcess process : processes) {
                final ExecResult result = process.await(Cancellation.NONE);
                total += result.stdout().totalBytes();
            }
            return total;
        } finally {
            for (final RunningProcess process : processes) {
                process.close();
            }
        }
    }

    /**
     * Builds one optimized child-JVM invocation.
     *
     * @param bytes requested output bytes
     * @return immutable child command
     */
    @NotNull
    private static Command command(final int bytes) {
        return Command.of(
                javaExecutable().toString(),
                "-Xshare:auto",
                "-XX:TieredStopAtLevel=1",
                "-XX:+UseSerialGC",
                "-Xmx32m",
                "-cp",
                codeSource().toString(),
                ExecBenchmarkChild.class.getName(),
                Integer.toString(bytes));
    }

    /**
     * Resolves the current JVM executable.
     *
     * @return absolute executable path
     */
    @NotNull
    private static Path javaExecutable() {
        final String executable = System.getProperty("os.name", "").startsWith("Windows") ? "java.exe" : "java";
        return Path.of(System.getProperty("java.home"), "bin", executable).toAbsolutePath().normalize();
    }

    /**
     * Resolves the benchmark classes code source.
     *
     * @return absolute classes directory or benchmark jar
     * @throws IllegalStateException if the code-source location is not a file URI
     */
    @NotNull
    private static Path codeSource() {
        try {
            return Path.of(ExecBenchmarkChild.class.getProtectionDomain().getCodeSource().getLocation().toURI())
                    .toAbsolutePath().normalize();
        } catch (final URISyntaxException exception) {
            throw new IllegalStateException("benchmark child code source is not a file URI", exception);
        }
    }
}
