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

package de.splatgames.aether.nodes.process.isolation.internal.host;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.process.isolation.Isolation;
import de.splatgames.aether.nodes.process.isolation.IsolationResult;
import de.splatgames.aether.nodes.process.isolation.internal.worker.HostTasks;
import de.splatgames.aether.nodes.process.isolation.pool.RecyclePolicy;
import de.splatgames.aether.nodes.process.isolation.pool.WorkerPool;
import de.splatgames.aether.nodes.process.isolation.task.TaskOptions;
import de.splatgames.aether.nodes.process.isolation.worker.AotCache;
import de.splatgames.aether.nodes.process.isolation.worker.AotSession;
import de.splatgames.aether.nodes.process.isolation.worker.ClassPath;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerSpec;
import de.splatgames.aether.nodes.source.SourceMap;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Exercises managed JDK AOT caches against real worker JVMs with bounded whole-process waits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AotChildTest {

    /**
     * Maximum files copied from one class-path directory.
     */
    private static final int MAX_FILES_PER_DIRECTORY = 20_000;

    /**
     * Temporary jar, cache, and worker fixtures.
     */
    @TempDir
    Path temporaryDirectory;

    @Test
    @Timeout(value = 180, unit = TimeUnit.SECONDS)
    @DisplayName("trains, reuses, rekeys, and rejects a corrupt cache without breaking the worker protocol")
    void managesCacheAcrossRealWorkerLaunches() throws Exception {
        final ClassPath jarClassPath = jarDirectories(ClassPath.current());
        final Path cacheDirectory = this.temporaryDirectory.resolve("cache");
        final AotCache cache = AotCache.managed(cacheDirectory);
        final WorkerSpec spec = WorkerSpec.java().classPath(jarClassPath).aotCache(cache).build();

        final IsolationResult<String> first = run(spec, "first");
        final List<Path> firstFiles = cacheFiles(cacheDirectory);
        final IsolationResult<String> second = run(spec, "second");
        final Path changedJar = jarClassPath.entries().stream()
                .filter(path -> path.startsWith(this.temporaryDirectory.resolve("classpath")))
                .filter(Files::isRegularFile)
                .findFirst()
                .orElseThrow();
        Files.write(changedJar, new byte[]{0x41, 0x4f, 0x54}, StandardOpenOption.APPEND);
        final IsolationResult<String> third = run(spec, "third");
        final List<Path> secondFiles = cacheFiles(cacheDirectory);
        final AotSession current = cache.plan(spec);
        final Path currentCache = Path.of(current.jvmOptions().getFirst().substring("-XX:AOTCache=".length()));
        Files.write(currentCache, new byte[100]);
        final IsolationResult<String> corrupt = run(spec, "corrupt");
        final IsolationResult<String> afterRejection = run(spec, "after");

        assertAll(
                () -> assertCompleted(first, "first"),
                () -> assertCompleted(second, "second"),
                () -> assertCompleted(third, "third"),
                () -> assertCompleted(corrupt, "corrupt"),
                () -> assertCompleted(afterRejection, "after"),
                () -> assertThat(firstFiles).hasSize(1),
                () -> assertThat(secondFiles).hasSize(2),
                () -> assertThat(cacheDirectory).isDirectoryContaining(
                        path -> path.getFileName().toString().matches("[0-9a-f]{64}\\.aot")),
                () -> assertThat(cacheDirectory).isDirectoryNotContaining(
                        path -> path.getFileName().toString().endsWith(".tmp")
                                || path.getFileName().toString().endsWith(".config")),
                () -> assertThat(cache.warnings()).hasSize(1),
                () -> assertThat(cache.warnings().get(0).message().toPlainString())
                        .contains("the JVM rejected it:")
                        .contains("delete the file to rebuild it"));
    }

    @Test
    @Timeout(value = 90, unit = TimeUnit.SECONDS)
    @DisplayName("a recycled pooled worker publishes its managed training cache")
    void publishesCacheAfterPooledWorkerRecycling() throws Exception {
        final ClassPath jarClassPath = jarDirectories(ClassPath.current());
        final Path cacheDirectory = this.temporaryDirectory.resolve("pool-cache");
        final AotCache cache = AotCache.managed(cacheDirectory);
        final WorkerSpec spec = WorkerSpec.java().classPath(jarClassPath).aotCache(cache).build();
        final WorkerPool pool = WorkerPool.builder(spec)
                .maxWorkers(1)
                .recycle(RecyclePolicy.afterEveryTask())
                .build();
        try {
            final IsolationResult<String> result = pool.submit(HostTasks.EchoTask.class, "pooled")
                    .get(60, TimeUnit.SECONDS);

            assertAll(
                    () -> assertCompleted(result, "pooled"),
                    () -> assertThat(await(
                            () -> pool.statistics().workers() == 0, Duration.ofSeconds(30))).isTrue(),
                    () -> assertThat(cacheFiles(cacheDirectory)).hasSize(1),
                    () -> assertThat(cacheDirectory).isDirectoryNotContaining(
                            path -> path.getFileName().toString().endsWith(".tmp")
                                    || path.getFileName().toString().endsWith(".config")),
                    () -> assertThat(cache.warnings()).isEmpty());
        } finally {
            pool.close();
        }
    }

    @Test
    @Timeout(value = 90, unit = TimeUnit.SECONDS)
    @DisplayName("an idle-shrunk pooled worker publishes its managed training cache")
    void publishesCacheAfterPooledWorkerShrinking() throws Exception {
        final ClassPath jarClassPath = jarDirectories(ClassPath.current());
        final Path cacheDirectory = this.temporaryDirectory.resolve("pool-shrink-cache");
        final AotCache cache = AotCache.managed(cacheDirectory);
        final WorkerSpec spec = WorkerSpec.java().classPath(jarClassPath).aotCache(cache).build();
        final AtomicLong clock = new AtomicLong();
        final WorkerPool pool = WorkerPool.builder(spec)
                .maxWorkers(1)
                .idleTimeout(Duration.ofMinutes(1))
                .recycle(RecyclePolicy.afterTasks(Integer.MAX_VALUE))
                .clock(clock::get)
                .build();
        try {
            final IsolationResult<String> result = pool.submit(HostTasks.EchoTask.class, "shrink")
                    .get(60, TimeUnit.SECONDS);
            clock.set(Duration.ofMinutes(1).toNanos());

            assertAll(
                    () -> assertCompleted(result, "shrink"),
                    () -> assertThat(await(
                            () -> pool.statistics().workers() == 0, Duration.ofSeconds(30))).isTrue(),
                    () -> assertThat(cacheFiles(cacheDirectory)).hasSize(1),
                    () -> assertThat(cache.warnings()).isEmpty());
        } finally {
            pool.close();
        }
    }

    @Test
    @Timeout(value = 90, unit = TimeUnit.SECONDS)
    @DisplayName("closing an idle pooled worker publishes its managed training cache")
    void publishesCacheAfterPooledWorkerClose() throws Exception {
        final ClassPath jarClassPath = jarDirectories(ClassPath.current());
        final Path cacheDirectory = this.temporaryDirectory.resolve("pool-close-cache");
        final AotCache cache = AotCache.managed(cacheDirectory);
        final WorkerSpec spec = WorkerSpec.java().classPath(jarClassPath).aotCache(cache).build();
        final WorkerPool pool = WorkerPool.builder(spec)
                .maxWorkers(1)
                .recycle(RecyclePolicy.afterTasks(Integer.MAX_VALUE))
                .build();
        try {
            final IsolationResult<String> result = pool.submit(HostTasks.EchoTask.class, "close")
                    .get(60, TimeUnit.SECONDS);
            pool.close();

            assertAll(
                    () -> assertCompleted(result, "close"),
                    () -> assertThat(pool.statistics().workers()).isZero(),
                    () -> assertThat(cacheFiles(cacheDirectory)).hasSize(1),
                    () -> assertThat(cache.warnings()).isEmpty());
        } finally {
            pool.close();
        }
    }

    @Test
    @Timeout(value = 90, unit = TimeUnit.SECONDS)
    @DisplayName("a non-empty Surefire class-path directory warns and launches without AOT")
    void bypassesNonEmptyDirectoryAndStillRuns() {
        final Path cacheDirectory = this.temporaryDirectory.resolve("directory-cache");
        final AotCache cache = AotCache.managed(cacheDirectory);
        final WorkerSpec spec = WorkerSpec.java()
                .classPath(ClassPath.current())
                .aotCache(cache)
                .build();

        final IsolationResult<String> result = run(spec, "hello");

        assertAll(
                () -> assertCompleted(result, "hello"),
                () -> assertThat(cache.warnings()).hasSize(1),
                () -> assertThat(cache.warnings().get(0).message().toPlainString())
                        .contains("is a directory with content"));
    }

    /**
     * Runs the public echo fixture through the complete worker-spec overload.
     *
     * @param spec worker launch specification
     * @param input echo input
     * @return settled isolation result
     */
    @NotNull
    private static IsolationResult<String> run(@NotNull final WorkerSpec spec, @NotNull final String input) {
        return Isolation.run(
                spec,
                HostTasks.EchoTask.class.getName(),
                JsonCodecs.STRING,
                JsonCodecs.STRING,
                input,
                TaskOptions.defaults(),
                SourceMap.create(),
                Cancellation.none());
    }

    /**
     * Asserts one completed echo value without reimplementing result classification.
     *
     * @param result isolation result
     * @param expected expected echoed value
     */
    private static void assertCompleted(@NotNull final IsolationResult<String> result,
            @NotNull final String expected) {
        assertThat(result).isInstanceOfSatisfying(
                IsolationResult.Completed.class,
                completed -> assertThat(completed.value()).isEqualTo(expected));
    }

    /**
     * Polls one lifecycle state with a bounded platform-thread pause.
     *
     * @param condition state predicate
     * @param timeout positive observation bound
     * @return whether the condition became true
     * @throws InterruptedException if the test thread is interrupted
     */
    private static boolean await(@NotNull final BooleanSupplier condition,
            @NotNull final Duration timeout) throws InterruptedException {
        final long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() - deadline < 0L) {
            if (condition.getAsBoolean()) {
                return true;
            }
            Thread.sleep(1L);
        }
        return condition.getAsBoolean();
    }

    /**
     * Replaces every class-path directory with a bounded temporary jar and preserves existing entries in order.
     *
     * @param source source class path
     * @return class path containing no non-empty directories
     * @throws IOException if a directory cannot be copied
     */
    @NotNull
    private ClassPath jarDirectories(@NotNull final ClassPath source) throws IOException {
        final Path jars = this.temporaryDirectory.resolve("classpath");
        Files.createDirectories(jars);
        final List<Path> entries = new ArrayList<>();
        int index = 0;
        for (final Path entry : source.entries()) {
            if (Files.isDirectory(entry)) {
                final Path jar = jars.resolve("entry-" + index + ".jar");
                writeDirectoryJar(entry, jar);
                entries.add(jar);
            } else {
                entries.add(entry);
            }
            index++;
        }
        return ClassPath.of(entries);
    }

    /**
     * Copies regular files from one directory into a deterministic jar.
     *
     * @param directory source directory
     * @param jar destination jar
     * @throws IOException if traversal or writing fails
     * @throws IllegalStateException if more than 20,000 regular files are present
     */
    private static void writeDirectoryJar(@NotNull final Path directory,
            @NotNull final Path jar) throws IOException {
        final List<Path> files;
        try (Stream<Path> walked = Files.walk(directory)) {
            files = walked.filter(Files::isRegularFile)
                    .sorted(Comparator.comparing(path -> directory.relativize(path).toString()))
                    .limit(MAX_FILES_PER_DIRECTORY + 1L)
                    .toList();
        }
        if (files.size() > MAX_FILES_PER_DIRECTORY) {
            throw new IllegalStateException(
                    "class-path directory contains more than " + MAX_FILES_PER_DIRECTORY + " files: " + directory);
        }
        try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(jar))) {
            for (final Path file : files) {
                final String name = directory.relativize(file).toString().replace('\\', '/');
                final JarEntry entry = new JarEntry(name);
                entry.setTime(0L);
                output.putNextEntry(entry);
                try (InputStream input = Files.newInputStream(file)) {
                    input.transferTo(output);
                }
                output.closeEntry();
            }
        }
    }

    /**
     * Lists at most 1,000 stable cache files in lexical order.
     *
     * @param directory cache directory
     * @return stable cache files
     * @throws IOException if the directory cannot be read
     */
    @NotNull
    private static List<Path> cacheFiles(@NotNull final Path directory) throws IOException {
        final List<Path> result = new ArrayList<>();
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(directory, "*.aot")) {
            for (final Path entry : entries) {
                if (result.size() >= 1_000) {
                    throw new IllegalStateException("cache directory contains more than 1000 AOT files");
                }
                result.add(entry);
            }
        }
        result.sort(Comparator.comparing(Path::toString));
        return List.copyOf(result);
    }
}
