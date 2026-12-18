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

package de.splatgames.aether.nodes.process.isolation;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.process.internal.OsFamily;
import de.splatgames.aether.nodes.process.isolation.internal.worker.HostTasks;
import de.splatgames.aether.nodes.process.isolation.limit.HardLimit;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationLimits;
import de.splatgames.aether.nodes.process.isolation.task.TaskOptions;
import de.splatgames.aether.nodes.process.isolation.worker.ClassPath;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerFailure;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerSpec;
import de.splatgames.aether.nodes.source.SourceMap;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Exercises the host facade against real worker JVMs and bounded operating-system process lifecycle paths.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IsolationChildTest {

    /**
     * Bound used for ordinary child startup and completion.
     */
    private static final Duration CHILD_WAIT = Duration.ofSeconds(60);

    /**
     * Bound used for post-condition polling and process exit.
     */
    private static final Duration EXIT_WAIT = Duration.ofSeconds(60);

    /**
     * Temporary files and Unicode symlink fixtures.
     */
    @TempDir
    Path temporaryDirectory;

    @Test
    @DisplayName("starts a worker JVM and completes a string echo task")
    void completesEcho() {
        final IsolationResult<String> result = Isolation.run(HostTasks.EchoTask.class, "hello");
        assertThat(result).isInstanceOfSatisfying(IsolationResult.Completed.class,
                completed -> assertThat(completed.value()).isEqualTo("hello"));
    }

    @Test
    @DisplayName("starts a worker JVM and reports System exit zero as worker exit")
    void reportsSystemExit() {
        final IsolationResult<Integer> result = Isolation.run(HostTasks.ExitTask.class, 0);
        assertThat(result).isInstanceOfSatisfying(IsolationResult.WorkerFailed.class, failed -> {
            assertThat(failed.failure()).isSameAs(WorkerFailure.EXITED);
            assertThat(failed.detail()).isEqualTo("the worker exited with code 0");
        });
    }

    @Test
    @DisplayName("starts a worker JVM and classifies heap hard-limit exhaustion")
    void classifiesHeapExhaustion() {
        final IsolationLimits limits = IsolationLimits.defaults().withHeapBytes(16_777_216L);
        final IsolationResult<String> result = Isolation.run(
                HostTasks.HeapTask.class,
                "heap",
                limits,
                TaskOptions.defaults(),
                SourceMap.create(),
                Cancellation.none());
        assertThat(result).isInstanceOfSatisfying(IsolationResult.LimitExceeded.class,
                exceeded -> assertThat(exceeded.limit()).isSameAs(HardLimit.HEAP));
    }

    @Test
    @DisplayName("starts a worker JVM and classifies metaspace hard-limit exhaustion")
    void classifiesMetaspaceExhaustion() {
        final IsolationLimits limits = IsolationLimits.defaults().withMetaspaceBytes(16_777_216L);
        final IsolationResult<String> result = Isolation.run(
                HostTasks.MetaspaceTask.class,
                "metaspace",
                limits,
                TaskOptions.defaults(),
                SourceMap.create(),
                Cancellation.none());
        assertThat(result).isInstanceOfSatisfying(IsolationResult.LimitExceeded.class,
                exceeded -> assertThat(exceeded.limit()).isSameAs(HardLimit.METASPACE));
    }

    @Test
    @DisplayName("starts a worker JVM and kills a cancellation-ignoring task at its deadline")
    void enforcesDeadlineAndReapsWorker() throws Exception {
        final long descendants = ProcessHandle.current().descendants().count();
        final IsolationResult<String> result = Isolation.run(
                HostTasks.SpinTask.class,
                "spin",
                IsolationLimits.defaults().withWallTime(Duration.ofMillis(300)),
                TaskOptions.defaults().withDeadline(Duration.ofMillis(300)),
                SourceMap.create(),
                Cancellation.none());
        assertThat(result).isEqualTo(new IsolationResult.LimitExceeded<>(
                HardLimit.WALL_TIME,
                "the task did not finish within 300 ms"));
        awaitDescendantCount(descendants);
    }

    @Test
    @DisplayName("starts a worker JVM and cancels it from the ordered log sink")
    void cancelsFromLogSink() {
        try (CancellationSource source = CancellationSource.create()) {
            final TaskOptions options = TaskOptions.defaults()
                    .withDeadline(Duration.ofSeconds(5))
                    .withLog(text -> {
                        if (text.startsWith("started")) {
                            source.cancel();
                        }
                    });
            final IsolationResult<String> result = Isolation.run(
                    HostTasks.SpinTask.class,
                    "spin",
                    IsolationLimits.defaults().withWallTime(Duration.ofSeconds(5)),
                    options,
                    SourceMap.create(),
                    source.token());
            assertThat(result).isInstanceOf(IsolationResult.Cancelled.class);
        }
    }

    @Test
    @DisplayName("starts a worker JVM and classifies an external Linux SIGKILL")
    void classifiesExternalKill() throws Exception {
        Assumptions.assumeTrue(OsFamily.current() == OsFamily.LINUX, "Linux exit 137 is asserted");
        final Path pidFile = this.temporaryDirectory.resolve("worker.pid");
        final CompletableFuture<IsolationResult<String>> result = new CompletableFuture<>();
        final Thread runner = Thread.ofPlatform().daemon(true).unstarted(() -> {
            try {
                result.complete(Isolation.run(
                        HostTasks.PidFileTask.class,
                        pidFile.toString(),
                        IsolationLimits.defaults().withWallTime(Duration.ofSeconds(5)),
                        TaskOptions.defaults().withDeadline(Duration.ofSeconds(5)),
                        SourceMap.create(),
                        Cancellation.none()));
            } catch (final Throwable failure) {
                result.completeExceptionally(failure);
            }
        });
        runner.start();
        ProcessHandle worker = null;
        try {
            final long pid = awaitPid(pidFile, CHILD_WAIT);
            worker = ProcessHandle.of(pid).orElseThrow();
            assertThat(worker.destroyForcibly()).isTrue();
            final IsolationResult<String> outcome = result.get(
                    CHILD_WAIT.toMillis(), TimeUnit.MILLISECONDS);
            assertThat(outcome).isInstanceOfSatisfying(IsolationResult.WorkerFailed.class, failed -> {
                assertThat(failed.failure()).isSameAs(WorkerFailure.KILLED_EXTERNALLY);
                assertThat(failed.detail()).isEqualTo(
                        "the worker was terminated by signal 9 (exit code 137)");
            });
        } finally {
            if (worker != null && worker.isAlive()) {
                worker.destroyForcibly();
            }
            runner.join(EXIT_WAIT.toMillis());
            assertThat(runner.isAlive()).as("isolation runner ended").isFalse();
        }
    }

    @Test
    @DisplayName("starts a worker JVM and times out a silent main before ready")
    void timesOutSilentMain() {
        final IsolationLimits limits = IsolationLimits.defaults()
                .withStartTimeout(Duration.ofMillis(500))
                .withCancelGrace(Duration.ofMillis(100));
        final WorkerSpec spec = WorkerSpec.java()
                .classPath(ClassPath.current())
                .mainClass(SilentMain.class.getName())
                .limits(limits)
                .build();
        final IsolationResult<String> result = Isolation.run(
                spec,
                "unused",
                JsonCodecs.STRING,
                JsonCodecs.STRING,
                "input",
                TaskOptions.defaults(),
                SourceMap.create(),
                Cancellation.none());
        assertThat(result).isInstanceOfSatisfying(IsolationResult.WorkerFailed.class, failed -> {
            assertThat(failed.failure()).isSameAs(WorkerFailure.START_TIMEOUT);
            assertThat(failed.detail()).isEqualTo("the worker was not ready within 500 ms");
        });
    }

    @Test
    @DisplayName("starts a worker JVM and reports a missing reflective task class")
    void reportsMissingTask() {
        final WorkerSpec spec = WorkerSpec.java().classPath(ClassPath.current()).build();
        final IsolationResult<String> result = Isolation.run(
                spec,
                "com.example.Missing",
                JsonCodecs.STRING,
                JsonCodecs.STRING,
                "input",
                TaskOptions.defaults(),
                SourceMap.create(),
                Cancellation.none());
        assertThat(result).isInstanceOfSatisfying(IsolationResult.WorkerFailed.class, failed -> {
            assertThat(failed.failure()).isSameAs(WorkerFailure.TASK_LOAD_FAILED);
            assertThat(failed.detail()).contains("ClassNotFoundException");
        });
    }

    @Test
    @DisplayName("starts a worker JVM from Unicode Linux class-path symlinks")
    void supportsUnicodeClassPathSymlinks() throws Exception {
        Assumptions.assumeTrue(OsFamily.current() == OsFamily.LINUX, "Linux UTF-8 symlinks are asserted");
        final List<Path> replaced = new ArrayList<>();
        int linked = 0;
        for (final Path entry : ClassPath.current().entries()) {
            final String normalized = entry.toString().replace('\\', '/');
            if (normalized.contains("/aether-nodes-process/target/classes")
                    || normalized.contains("/aether-nodes-process/target/test-classes")) {
                final Path link = this.temporaryDirectory.resolve("klassen-ü-" + linked++);
                Files.createSymbolicLink(link, entry);
                replaced.add(link);
            } else {
                replaced.add(entry);
            }
        }
        assertThat(linked).isGreaterThanOrEqualTo(2);
        final WorkerSpec spec = WorkerSpec.java().classPath(ClassPath.of(replaced)).build();
        final IsolationResult<String> result = Isolation.run(
                spec,
                HostTasks.EchoTask.class.getName(),
                JsonCodecs.STRING,
                JsonCodecs.STRING,
                "unicode",
                TaskOptions.defaults(),
                SourceMap.create(),
                Cancellation.none());
        assertThat(result).isInstanceOfSatisfying(IsolationResult.Completed.class,
                completed -> assertThat(completed.value()).isEqualTo("unicode"));
    }

    @Test
    @DisplayName("starts a host and worker JVM then worker exits after forced host death on Linux")
    void workerExitsAfterHostDeath() throws Exception {
        Assumptions.assumeTrue(OsFamily.current() == OsFamily.LINUX, "Linux process lifetime is asserted");
        final Path pidFile = this.temporaryDirectory.resolve("host-death-worker.pid");
        final Path java = Path.of(System.getProperty("java.home"), "bin", "java");
        final Process host = new ProcessBuilder(
                java.toString(),
                "-cp",
                ClassPath.current().joined(),
                HostDeathMain.class.getName(),
                pidFile.toString())
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start();
        ProcessHandle worker = null;
        try {
            final long workerPid = awaitPid(pidFile, CHILD_WAIT);
            worker = ProcessHandle.of(workerPid).orElseThrow();
            assertThat(host.destroyForcibly()).isSameAs(host);
            assertThat(host.waitFor(EXIT_WAIT.toMillis(), TimeUnit.MILLISECONDS)).isTrue();
            awaitNotAlive(worker, EXIT_WAIT);
        } finally {
            if (host.isAlive()) {
                host.destroyForcibly();
                host.waitFor(EXIT_WAIT.toMillis(), TimeUnit.MILLISECONDS);
            }
            if (worker != null && worker.isAlive()) {
                worker.destroyForcibly();
            }
        }
    }

    /**
     * Waits boundedly for one pid file and parses its stable decimal content.
     *
     * @param file pid file
     * @param bound wait bound
     * @return parsed pid
     * @throws Exception if the file is absent at the deadline or cannot be read
     */
    private static long awaitPid(@NotNull final Path file, @NotNull final Duration bound) throws Exception {
        final long deadline = System.nanoTime() + bound.toNanos();
        while (System.nanoTime() - deadline < 0) {
            if (Files.isRegularFile(file)) {
                final String text = Files.readString(file).trim();
                if (!text.isEmpty()) {
                    return Long.parseLong(text);
                }
            }
            new CountDownLatch(1).await(1, TimeUnit.MILLISECONDS);
        }
        throw new AssertionError("pid file did not appear within " + bound + ": " + file);
    }

    /**
     * Waits boundedly until one process is no longer alive.
     *
     * @param process process handle
     * @param bound wait bound
     * @throws InterruptedException if interrupted
     */
    private static void awaitNotAlive(@NotNull final ProcessHandle process,
            @NotNull final Duration bound) throws InterruptedException {
        final long deadline = System.nanoTime() + bound.toNanos();
        while (process.isAlive() && System.nanoTime() - deadline < 0) {
            new CountDownLatch(1).await(1, TimeUnit.MILLISECONDS);
        }
        assertThat(process.isAlive()).as("process %s exited", process.pid()).isFalse();
    }

    /**
     * Waits boundedly for descendant count to return to its baseline.
     *
     * @param baseline descendant baseline
     * @throws InterruptedException if interrupted
     */
    private static void awaitDescendantCount(final long baseline) throws InterruptedException {
        final long deadline = System.nanoTime() + Duration.ofSeconds(2).toNanos();
        while (ProcessHandle.current().descendants().count() > baseline
                && System.nanoTime() - deadline < 0) {
            new CountDownLatch(1).await(1, TimeUnit.MILLISECONDS);
        }
        assertThat(ProcessHandle.current().descendants().count()).isLessThanOrEqualTo(baseline);
    }
}
