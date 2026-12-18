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
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.process.isolation.worker.AotCache;
import de.splatgames.aether.nodes.process.isolation.worker.ClassPath;
import de.splatgames.aether.nodes.process.isolation.task.IsolatedTask;
import de.splatgames.aether.nodes.process.isolation.Isolation;
import de.splatgames.aether.nodes.process.isolation.IsolationResult;
import de.splatgames.aether.nodes.process.isolation.task.TaskContext;
import de.splatgames.aether.nodes.process.isolation.task.TaskOptions;
import de.splatgames.aether.nodes.process.isolation.pool.WorkerPool;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerSpec;
import de.splatgames.aether.nodes.source.SourceMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Measures an echo task through a warm worker, a fresh worker, and a fresh worker with managed JDK AOT caching.
 *
 * <p>The pooled variant excludes pool startup and teardown. Both fresh variants include complete worker startup,
 * protocol initialization, the task round trip, and teardown. Under the shaded benchmark jar the managed cache trains
 * during warm-up and later invocations use the stable content-keyed cache.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Fork(1)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
public class WorkerRoundTripBenchmark {

    /**
     * Maximum number of cache entries removed during trial teardown.
     */
    private static final int MAX_CACHE_ENTRIES = 1_000;

    /**
     * Single-worker warm pool owned by the current trial.
     */
    @Nullable
    private WorkerPool pool;

    /**
     * Specification backed by the current trial's managed AOT cache.
     */
    @Nullable
    private WorkerSpec aotSpec;

    /**
     * Temporary managed-cache directory owned by the current trial.
     */
    @Nullable
    private Path cacheDirectory;

    /**
     * Creates benchmark state populated by {@link #setUp()}.
     */
    public WorkerRoundTripBenchmark() {
    }

    /**
     * Creates the warm pool and managed-cache specification for one trial.
     *
     * @throws IOException if the temporary cache directory cannot be created
     */
    @Setup(Level.Trial)
    public void setUp() throws IOException {
        final Path directory = Files.createTempDirectory("aether-aot-bench-");
        this.cacheDirectory = directory;
        this.aotSpec = WorkerSpec.java()
                .classPath(ClassPath.current())
                .aotCache(AotCache.managed(directory))
                .build();
        final WorkerSpec spec = WorkerSpec.java().classPath(ClassPath.current()).build();
        try {
            this.pool = WorkerPool.builder(spec).minIdle(1).maxWorkers(1).build();
        } catch (final RuntimeException | Error failure) {
            this.aotSpec = null;
            this.cacheDirectory = null;
            try {
                Files.deleteIfExists(directory);
            } catch (final IOException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    /**
     * Submits one echo to the prestarted warm worker.
     *
     * @return echoed input
     * @throws Exception if the bounded future wait fails
     */
    @Benchmark
    @NotNull
    public String pooledRoundTrip() throws Exception {
        final WorkerPool current = Objects.requireNonNull(this.pool, "pool");
        return completed(current.submit(EchoTask.class, "x").get(30L, TimeUnit.SECONDS));
    }

    /**
     * Runs one echo in a fresh worker.
     *
     * @return echoed input
     */
    @Benchmark
    @NotNull
    public String freshWorker() {
        return completed(Isolation.run(EchoTask.class, "x"));
    }

    /**
     * Runs one echo in a fresh worker using the managed AOT cache when available.
     *
     * @return echoed input
     */
    @Benchmark
    @NotNull
    public String freshWorkerWithAotCache() {
        final WorkerSpec current = Objects.requireNonNull(this.aotSpec, "aotSpec");
        return completed(Isolation.run(
                current,
                EchoTask.class.getName(),
                JsonCodecs.STRING,
                JsonCodecs.STRING,
                "x",
                TaskOptions.defaults(),
                SourceMap.create(),
                Cancellation.none()));
    }

    /**
     * Closes the warm pool and removes the bounded managed-cache directory.
     *
     * @throws IOException if a cache entry or the cache directory cannot be deleted
     */
    @TearDown(Level.Trial)
    public void tearDown() throws IOException {
        final WorkerPool currentPool = this.pool;
        this.pool = null;
        try {
            if (currentPool != null) {
                currentPool.close();
            }
        } finally {
            final Path directory = this.cacheDirectory;
            if (directory != null) {
                try (DirectoryStream<Path> entries = Files.newDirectoryStream(directory)) {
                    int count = 0;
                    for (final Path entry : entries) {
                        count++;
                        if (count > MAX_CACHE_ENTRIES) {
                            throw new IOException(
                                    "managed AOT cache contains more than " + MAX_CACHE_ENTRIES + " entries");
                        }
                        Files.deleteIfExists(entry);
                    }
                }
                Files.deleteIfExists(directory);
            }
            this.cacheDirectory = null;
            this.aotSpec = null;
        }
    }

    /**
     * Extracts a successful benchmark value and rejects every unexpected outcome.
     *
     * @param result settled isolation result
     * @return completed echo value
     * @throws IllegalStateException if the worker does not complete successfully
     */
    @NotNull
    private static String completed(@NotNull final IsolationResult<String> result) {
        if (result instanceof IsolationResult.Completed<String> completed) {
            return completed.value();
        }
        throw new IllegalStateException("unexpected result " + result);
    }

    /**
     * Echoes one string without transformation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class EchoTask implements IsolatedTask<String, String> {

        /**
         * Creates a reflective echo task.
         */
        public EchoTask() {
        }

        /**
         * Returns the shared string input codec.
         *
         * @return string codec
         */
        @NotNull
        @Override
        public JsonCodec<String> inputCodec() {
            return JsonCodecs.STRING;
        }

        /**
         * Returns the shared string output codec.
         *
         * @return string codec
         */
        @NotNull
        @Override
        public JsonCodec<String> outputCodec() {
            return JsonCodecs.STRING;
        }

        /**
         * Returns the supplied input.
         *
         * @param input input text
         * @param context task context
         * @return supplied input
         */
        @NotNull
        @Override
        public String run(@NotNull final String input, @NotNull final TaskContext context) {
            return input;
        }
    }
}
