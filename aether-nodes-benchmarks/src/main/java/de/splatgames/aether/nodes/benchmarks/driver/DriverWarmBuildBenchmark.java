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

package de.splatgames.aether.nodes.benchmarks.driver;

import de.splatgames.aether.nodes.driver.CompilerDriver;
import de.splatgames.aether.nodes.driver.CompilerIdentity;
import de.splatgames.aether.nodes.driver.DriverInvocation;
import de.splatgames.aether.nodes.driver.DriverResult;
import de.splatgames.aether.nodes.driver.ExitCode;
import de.splatgames.aether.nodes.driver.build.UnitResult;
import de.splatgames.aether.nodes.driver.cache.Digest;
import de.splatgames.aether.nodes.driver.input.InputScanner;
import de.splatgames.aether.nodes.driver.output.OutputKind;
import de.splatgames.aether.nodes.driver.output.OutputPath;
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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Measures a warm content-addressed driver build over independent calculation units.
 *
 * <p>Trial setup creates source, persistent output and cache state outside measurement. Each operation supplies fresh
 * embedded destinations while reusing the immutable driver and the warmed file-system state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class DriverWarmBuildBenchmark {

    /**
     * Number of independent source units in one build.
     */
    @Param({"1000"})
    public int units;

    /**
     * Trial-owned working tree.
     */
    @NotNull
    private Path directory = Path.of(".");

    /**
     * Immutable driver reused for measured invocations.
     */
    @NotNull
    private CompilerDriver driver = CompilerDriver.builder(new CompilerIdentity(
                    "bench", "1.0.0", Digest.of(new byte[] {1})))
            .sources(InputScanner.extensions(".calc"))
            .compiler(_ -> UnitResult.none(), null)
            .build();

    /**
     * Creates benchmark state through JMH's public constructor.
     */
    public DriverWarmBuildBenchmark() {
        // JMH constructs benchmark state reflectively.
    }

    /**
     * Creates source units and performs one required cold build.
     *
     * @throws IOException if trial files cannot be created
     * @throws IllegalStateException if the cold build does not succeed
     */
    @Setup(Level.Trial)
    public void setUp() throws IOException {
        this.directory = Files.createTempDirectory("aether-driver-benchmark-");
        final Path source = Files.createDirectories(this.directory.resolve("src"));
        for (int index = 0; index < this.units; index++) {
            Files.writeString(
                    source.resolve("u" + String.format(Locale.ROOT, "%04d", index) + ".calc"),
                    "value " + index + "\n");
        }
        this.driver = CompilerDriver.builder(new CompilerIdentity(
                        "bench", "1.0.0", Digest.of(new byte[] {1})))
                .sources(InputScanner.extensions(".calc"))
                .compiler(context -> {
                    final String sourceName = context.unitId().path();
                    final String stem = sourceName.substring(0, sourceName.length() - ".calc".length());
                    final OutputPath output = OutputPath.of(stem + ".txt");
                    context.outputs().writeString(output, context.source().text().asString());
                    context.artifact(output, OutputKind.SOURCE);
                    return UnitResult.none();
                }, null)
                .build();
        final DriverResult cold = this.run();
        if (cold.exitCode() != ExitCode.SUCCESS) {
            throw new IllegalStateException("cold benchmark build failed: " + cold);
        }
    }

    /**
     * Runs one warm build with fresh embedded stream destinations.
     *
     * @return complete warm-build result
     */
    @NotNull
    @Benchmark
    public DriverResult warmBuild() {
        return this.run();
    }

    /**
     * Deletes the exact trial-owned tree deepest paths first.
     *
     * @throws IOException if cleanup fails
     */
    @TearDown(Level.Trial)
    public void tearDown() throws IOException {
        if (!Files.exists(this.directory)) {
            return;
        }
        try (var paths = Files.walk(this.directory)) {
            for (final Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        }
    }

    /**
     * Builds one fresh invocation around persistent trial state.
     *
     * @return complete result
     */
    @NotNull
    private DriverResult run() {
        final DriverInvocation invocation = DriverInvocation.builder(List.of(
                        "-o", "out", "--cache-dir", "cache", "src"))
                .workingDirectory(this.directory)
                .iceReportDirectory(this.directory.resolve("ice"))
                .environment(Map.of())
                .stdout(new StringBuilder())
                .stderr(new StringBuilder())
                .build();
        return this.driver.run(invocation);
    }
}
