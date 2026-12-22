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

package de.splatgames.aether.nodes.process.isolation.pool;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.process.isolation.IsolationResult;
import de.splatgames.aether.nodes.process.isolation.PoolTasks;
import de.splatgames.aether.nodes.process.isolation.internal.host.WorkerLauncher;
import de.splatgames.aether.nodes.process.isolation.internal.worker.FakeWorkerProcess;
import de.splatgames.aether.nodes.process.isolation.internal.worker.HostTasks;
import de.splatgames.aether.nodes.process.isolation.limit.HardLimit;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationLimits;
import de.splatgames.aether.nodes.process.isolation.task.IsolatedTask;
import de.splatgames.aether.nodes.process.isolation.task.TaskOptions;
import de.splatgames.aether.nodes.process.isolation.task.TaskRegistry;
import de.splatgames.aether.nodes.process.isolation.worker.ClassPath;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerFailure;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerMain;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerSpec;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies worker prestart, idle lifecycle, health, failures, preflight, caller faults, and concurrent submission.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class WorkerPoolLifecycleTest {

    /**
     * Temporary class-path fixture directory.
     */
    @TempDir
    Path temporaryDirectory;

    /**
     * Pools retained so failed assertions cannot leak fake worker threads.
     */
    @NotNull
    private final List<WorkerPool> pools = new CopyOnWriteArrayList<>();

    @BeforeEach
    void resetFixtures() {
        PoolTasks.reset();
    }

    @AfterEach
    void closePools() {
        for (final WorkerPool pool : this.pools) {
            pool.close();
        }
        this.pools.clear();
    }

    @Test
    @DisplayName("prestarts the minimum idle worker and reuses it for the first task")
    void prestartsMinimumIdle() throws Exception {
        final Harness harness = new Harness(registry(), false);
        final WorkerPool pool = this.pool(
                WorkerPool.builder(spec())
                        .minIdle(1)
                        .maxWorkers(1)
                        .recycle(RecyclePolicy.afterTasks(Integer.MAX_VALUE))
                        .launcher(harness::launch));

        assertThat(await(() -> pool.statistics().idle() == 1, Duration.ofSeconds(60))).isTrue();
        final String value = completedValue(pool.submit(HostTasks.EchoTask.class, "hello")
                .get(60, TimeUnit.SECONDS));

        assertAll(
                () -> assertThat(value).isEqualTo("hello"),
                () -> assertThat(harness.launches()).isEqualTo(1),
                () -> assertThat(pool.statistics().idle()).isEqualTo(1));
    }

    @Test
    @DisplayName("maintains minimum idle capacity while a worker is busy")
    void maintainsMinimumIdleWhileBusy() throws Exception {
        final Harness harness = new Harness(registry(), false);
        final WorkerPool pool = this.pool(
                WorkerPool.builder(spec())
                        .minIdle(1)
                        .maxWorkers(2)
                        .recycle(RecyclePolicy.afterTasks(Integer.MAX_VALUE))
                        .launcher(harness::launch));
        assertThat(await(() -> pool.statistics().idle() == 1, Duration.ofSeconds(60))).isTrue();
        final PoolTasks.Gate gate = PoolTasks.gate("busy");
        final CompletableFuture<IsolationResult<String>> future = pool.submit(
                "gate",
                JsonCodecs.STRING,
                JsonCodecs.STRING,
                "busy",
                TaskOptions.defaults(),
                SourceMap.create(),
                Cancellation.none());
        try {
            assertAll(
                    () -> assertThat(gate.awaitStarted(Duration.ofSeconds(60))).isTrue(),
                    () -> assertThat(await(
                            () -> pool.statistics().workers() == 2 && pool.statistics().idle() == 1,
                            Duration.ofSeconds(60))).isTrue());
        } finally {
            gate.release();
        }
        assertThat(completedValue(future.get(60, TimeUnit.SECONDS))).isEqualTo("busy");
    }

    @Test
    @DisplayName("shrinks an excess idle worker when the injected elapsed clock reaches the timeout")
    void shrinksIdleWorker() throws Exception {
        final Harness harness = new Harness(registry(), false);
        final AtomicLong clock = new AtomicLong();
        final WorkerPool pool = this.pool(
                WorkerPool.builder(spec())
                        .maxWorkers(1)
                        .idleTimeout(Duration.ofMinutes(1))
                        .recycle(RecyclePolicy.afterTasks(Integer.MAX_VALUE))
                        .clock(clock::get)
                        .launcher(harness::launch));
        completedValue(pool.submit(HostTasks.EchoTask.class, "hello").get(60, TimeUnit.SECONDS));

        clock.set(Duration.ofMinutes(1).toNanos());

        assertThat(await(() -> pool.statistics().workers() == 0, Duration.ofSeconds(60))).isTrue();
        assertAll(
                () -> assertThat(pool.statistics().recycled()).isZero(),
                () -> assertThat(pool.statistics().failed()).isZero());
    }

    @Test
    @DisplayName("rejects a minimum idle count greater than the worker bound")
    void rejectsImpossibleMinimumIdle() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> WorkerPool.builder(spec()).minIdle(2).maxWorkers(1).build())
                .withMessageContaining("minIdle");
    }

    @Test
    @DisplayName("validates every builder range and required reference eagerly")
    void validatesBuilderConfiguration() {
        final WorkerSpec workerSpec = spec();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> WorkerPool.builder(null)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> WorkerPool.builder(workerSpec).minIdle(-1)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> WorkerPool.builder(workerSpec).minIdle(1_025)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> WorkerPool.builder(workerSpec).maxWorkers(0)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> WorkerPool.builder(workerSpec).maxWorkers(1_025)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> WorkerPool.builder(workerSpec).maxQueued(-1)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> WorkerPool.builder(workerSpec).maxQueued(1_000_001)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> WorkerPool.builder(workerSpec).idleTimeout(null)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> WorkerPool.builder(workerSpec).idleTimeout(Duration.ZERO)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> WorkerPool.builder(workerSpec).idleTimeout(Duration.ofNanos(-1L))),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> WorkerPool.builder(workerSpec).idleTimeout(Duration.ofSeconds(Long.MAX_VALUE))),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> WorkerPool.builder(workerSpec).recycle(null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> WorkerPool.builder(workerSpec).launcher(null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> WorkerPool.builder(workerSpec).settings(null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> WorkerPool.builder(workerSpec).clock(null)));
    }

    @Test
    @DisplayName("a configured builder creates independent pools on repeated builds")
    void reusesBuilder() {
        final WorkerSpec workerSpec = spec();
        final WorkerPool.Builder builder = WorkerPool.builder(workerSpec).maxWorkers(1);
        final WorkerPool first = this.pool(builder);
        final WorkerPool second = this.pool(builder);

        assertAll(
                () -> assertThat(first).isNotSameAs(second),
                () -> assertThat(first.spec()).isSameAs(workerSpec),
                () -> assertThat(second.spec()).isSameAs(workerSpec),
                () -> assertThat(first.statistics().workers()).isZero(),
                () -> assertThat(second.statistics().workers()).isZero());
    }

    @Test
    @DisplayName("retires an idle worker whose process dies and replaces it for later work")
    void retiresUnhealthyIdleWorker() throws Exception {
        final Harness harness = new Harness(registry(), false);
        final WorkerPool pool = this.pool(
                WorkerPool.builder(spec())
                        .maxWorkers(1)
                        .recycle(RecyclePolicy.afterTasks(Integer.MAX_VALUE))
                        .launcher(harness::launch));
        completedValue(pool.submit(HostTasks.EchoTask.class, "first").get(60, TimeUnit.SECONDS));
        final FakeWorkerProcess first = harness.processes().getFirst();

        first.exit(1, "", Duration.ZERO);

        assertThat(await(
                () -> pool.statistics().workers() == 0 && pool.statistics().failed() == 1,
                Duration.ofSeconds(60))).isTrue();
        assertThat(completedValue(pool.submit(HostTasks.EchoTask.class, "second")
                .get(60, TimeUnit.SECONDS))).isEqualTo("second");
        assertThat(harness.launches()).isEqualTo(2);
    }

    @Test
    @DisplayName("returns assigned launch failure as a value and increments failed")
    void reportsAssignedLaunchFailure() throws Exception {
        final WorkerPool pool = this.pool(WorkerPool.builder(spec())
                .maxWorkers(1)
                .launcher(ignored -> new WorkerLauncher.Failed("x")));

        final IsolationResult<String> result = pool.submit(HostTasks.EchoTask.class, "x")
                .get(60, TimeUnit.SECONDS);

        assertAll(
                () -> assertThat(result).isInstanceOfSatisfying(
                        IsolationResult.WorkerFailed.class,
                        failure -> assertAll(
                                () -> assertThat(failure.failure()).isEqualTo(WorkerFailure.LAUNCH_FAILED),
                                () -> assertThat(failure.detail()).isEqualTo("x"),
                                () -> assertThat(failure.stderrTail()).isEmpty())),
                () -> assertThat(pool.statistics().failed()).isEqualTo(1),
                () -> assertThat(pool.statistics().workers()).isZero());
    }

    @Test
    @DisplayName("an assigned heap-limit start ending counts as failed rather than recycled")
    void countsAssignedStartLimitAsFailure() throws Exception {
        final AtomicReference<FakeWorkerProcess> process = new AtomicReference<>();
        final WorkerPool pool = this.pool(WorkerPool.builder(spec())
                .maxWorkers(1)
                .launcher(ignored -> {
                    try {
                        final FakeWorkerProcess fake = new FakeWorkerProcess();
                        process.compareAndSet(null, fake);
                        return new WorkerLauncher.Started(fake);
                    } catch (final IOException exception) {
                        throw new UncheckedIOException(exception);
                    }
                }));
        final CompletableFuture<IsolationResult<String>> future = pool.submit(HostTasks.EchoTask.class, "x");
        assertThat(await(() -> process.get() != null, Duration.ofSeconds(60))).isTrue();
        process.get().exit(
                3,
                "Terminating due to java.lang.OutOfMemoryError: Java heap space\n",
                Duration.ZERO);

        final IsolationResult<String> result = future.get(60, TimeUnit.SECONDS);

        assertAll(
                () -> assertThat(result).isInstanceOfSatisfying(
                        IsolationResult.LimitExceeded.class,
                        limit -> assertThat(limit.limit()).isEqualTo(HardLimit.HEAP)),
                () -> assertThat(await(
                        () -> pool.statistics().workers() == 0, Duration.ofSeconds(60))).isTrue(),
                () -> assertThat(pool.statistics().recycled()).isZero(),
                () -> assertThat(pool.statistics().failed()).isEqualTo(1));
    }

    @Test
    @DisplayName("caller cancellation of work assigned to a launching prestart retires the worker")
    void cancelsTaskAssignedToLaunchingPrestart() throws Exception {
        final AtomicReference<FakeWorkerProcess> process = new AtomicReference<>();
        final WorkerPool pool = this.pool(WorkerPool.builder(spec())
                .minIdle(1)
                .maxWorkers(1)
                .launcher(ignored -> {
                    try {
                        final FakeWorkerProcess fake = new FakeWorkerProcess();
                        process.compareAndSet(null, fake);
                        return new WorkerLauncher.Started(fake);
                    } catch (final IOException exception) {
                        throw new UncheckedIOException(exception);
                    }
                }));
        assertThat(await(() -> process.get() != null, Duration.ofSeconds(60))).isTrue();
        final CancellationSource source = CancellationSource.create();
        try {
            final CompletableFuture<IsolationResult<String>> future = pool.submit(
                    HostTasks.EchoTask.class,
                    "cancel",
                    TaskOptions.defaults(),
                    SourceMap.create(),
                    source.token());
            source.cancel();

            assertAll(
                    () -> assertThat(future.get(60, TimeUnit.SECONDS)).isInstanceOf(IsolationResult.Cancelled.class),
                    () -> assertThat(await(
                            () -> pool.statistics().recycled() == 1, Duration.ofSeconds(60))).isTrue(),
                    () -> assertThat(process.get().killCount()).isEqualTo(1),
                    () -> assertThat(pool.statistics().failed()).isZero());
        } finally {
            source.close();
        }
    }

    @Test
    @DisplayName("future cancellation of work assigned to a launching prestart retires the worker")
    void cancelsFutureAssignedToLaunchingPrestart() throws Exception {
        final AtomicReference<FakeWorkerProcess> process = new AtomicReference<>();
        final WorkerPool pool = this.pool(WorkerPool.builder(spec())
                .minIdle(1)
                .maxWorkers(1)
                .launcher(ignored -> {
                    try {
                        final FakeWorkerProcess fake = new FakeWorkerProcess();
                        process.compareAndSet(null, fake);
                        return new WorkerLauncher.Started(fake);
                    } catch (final IOException exception) {
                        throw new UncheckedIOException(exception);
                    }
                }));
        assertThat(await(() -> process.get() != null, Duration.ofSeconds(60))).isTrue();
        final CompletableFuture<IsolationResult<String>> future = pool.submit(HostTasks.EchoTask.class, "cancel");

        assertAll(
                () -> assertThat(future.cancel(true)).isTrue(),
                () -> assertThat(await(
                        () -> pool.statistics().recycled() == 1, Duration.ofSeconds(60))).isTrue(),
                () -> assertThat(process.get().killCount()).isEqualTo(1),
                () -> assertThat(pool.statistics().failed()).isZero());
    }

    @Test
    @DisplayName("a prestart that ends during readiness increments failed and suspends replacement")
    void countsFailedPrestartReadinessAndSuspendsReplacement() throws Exception {
        final AtomicInteger launches = new AtomicInteger();
        final AtomicReference<FakeWorkerProcess> failing = new AtomicReference<>();
        final WorkerPool pool = this.pool(WorkerPool.builder(spec())
                .minIdle(1)
                .maxWorkers(2)
                .launcher(ignored -> {
                    final int launch = launches.incrementAndGet();
                    try {
                        final FakeWorkerProcess fake = new FakeWorkerProcess();
                        if (launch == 1) {
                            failing.set(fake);
                        } else {
                            fake.serve(registry());
                        }
                        return new WorkerLauncher.Started(fake);
                    } catch (final IOException exception) {
                        throw new UncheckedIOException(exception);
                    }
                }));
        assertThat(await(() -> failing.get() != null, Duration.ofSeconds(60))).isTrue();
        failing.get().exit(1, "", Duration.ZERO);

        assertAll(
                () -> assertThat(await(
                        () -> pool.statistics().failed() == 1 && pool.statistics().workers() == 0,
                        Duration.ofSeconds(60))).isTrue(),
                () -> assertThat(await(() -> launches.get() > 1, Duration.ofMillis(500))).isFalse());
        assertThat(completedValue(pool.submit(HostTasks.EchoTask.class, "next")
                .get(60, TimeUnit.SECONDS))).isEqualTo("next");
    }

    @Test
    @DisplayName("a failed prestart suspends respawn until an assigned worker becomes ready")
    void suspendsFailedPrestartRespawn() throws Exception {
        final Harness harness = new Harness(registry(), true);
        final WorkerPool pool = this.pool(
                WorkerPool.builder(spec())
                        .minIdle(1)
                        .maxWorkers(2)
                        .recycle(RecyclePolicy.afterTasks(Integer.MAX_VALUE))
                        .launcher(harness::launch));
        assertThat(await(() -> harness.launches() == 1, Duration.ofSeconds(60))).isTrue();

        assertThat(await(() -> harness.launches() > 1, Duration.ofMillis(500))).isFalse();
        assertThat(completedValue(pool.submit(HostTasks.EchoTask.class, "hello")
                .get(60, TimeUnit.SECONDS))).isEqualTo("hello");

        assertAll(
                () -> assertThat(await(() -> harness.launches() >= 3, Duration.ofSeconds(60))).isTrue(),
                () -> assertThat(pool.statistics().failed()).isEqualTo(1));
    }

    @Test
    @DisplayName("rejects oversized input and missing classes before launching")
    void performsIsolationPreflightBeforeLaunch() throws Exception {
        final Harness frameHarness = new Harness(registry(), false);
        final WorkerSpec frameSpec = WorkerSpec.java()
                .classPath(ClassPath.current())
                .limits(IsolationLimits.defaults().withMaxFrameBytes(1_024))
                .build();
        final WorkerPool framePool = this.pool(WorkerPool.builder(frameSpec)
                .launcher(frameHarness::launch));

        final IsolationResult<String> frame = framePool.submit(HostTasks.EchoTask.class, "x".repeat(2_000))
                .get(60, TimeUnit.SECONDS);

        final Harness classHarness = new Harness(registry(), false);
        final WorkerSpec classSpec = WorkerSpec.java()
                .classPath(ClassPath.containing(WorkerMain.class))
                .build();
        final WorkerPool classPool = this.pool(WorkerPool.builder(classSpec)
                .launcher(classHarness::launch));
        final IsolationResult<String> missing = classPool.submit(HostTasks.EchoTask.class, "x")
                .get(60, TimeUnit.SECONDS);

        assertAll(
                () -> assertThat(frame).isInstanceOfSatisfying(
                        IsolationResult.LimitExceeded.class,
                        failure -> assertThat(failure.limit()).isEqualTo(HardLimit.FRAME_SIZE)),
                () -> assertThat(missing).isInstanceOfSatisfying(
                        IsolationResult.WorkerFailed.class,
                        failure -> assertAll(
                                () -> assertThat(failure.failure()).isEqualTo(WorkerFailure.CLASS_NOT_FOUND),
                                () -> assertThat(failure.detail()).isEqualTo(HostTasks.EchoTask.class.getName()))),
                () -> assertThat(frameHarness.launches()).isZero(),
                () -> assertThat(classHarness.launches()).isZero());
    }

    @Test
    @DisplayName("propagates input codec failure and validates null, key, and source misuse synchronously")
    void validatesCallerMisuseBeforeAcceptance() {
        final Harness harness = new Harness(registry(), false);
        final WorkerPool pool = this.pool(WorkerPool.builder(spec()).launcher(harness::launch));
        final JsonCodec<String> throwing = new ThrowingCodec();
        final SourceMap owner = SourceMap.create();
        final SourceMap foreign = SourceMap.create();
        final SourceUnit unit = owner.addRoot(SourceText.of("main", "x"));
        final TaskOptions foreignOptions = TaskOptions.defaults().withSource("main", unit);

        assertAll(
                () -> assertThatThrownBy(() -> pool.submit(
                        "echo", throwing, JsonCodecs.STRING, "x", TaskOptions.defaults(),
                        SourceMap.create(), Cancellation.none()))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("encode failed"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> pool.submit(
                        "", JsonCodecs.STRING, JsonCodecs.STRING, "x", TaskOptions.defaults(),
                        SourceMap.create(), Cancellation.none())),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> pool.submit(
                        "echo", JsonCodecs.STRING, JsonCodecs.STRING, "x", foreignOptions,
                        foreign, Cancellation.none())),
                () -> assertThatNullPointerException().isThrownBy(() -> pool.submit(
                        (String) null, JsonCodecs.STRING, JsonCodecs.STRING, "x", TaskOptions.defaults(),
                        SourceMap.create(), Cancellation.none())),
                () -> assertThatNullPointerException().isThrownBy(() -> pool.submit(
                        "echo", JsonCodecs.STRING, JsonCodecs.STRING, nullString(), TaskOptions.defaults(),
                        SourceMap.create(), Cancellation.none())),
                () -> assertThatNullPointerException().isThrownBy(() -> pool.submit(
                        "echo", (JsonCodec<String>) null, JsonCodecs.STRING, "x", TaskOptions.defaults(),
                        SourceMap.create(), Cancellation.none())),
                () -> assertThatNullPointerException().isThrownBy(() -> pool.submit(
                        "echo", JsonCodecs.STRING, (JsonCodec<String>) null, "x", TaskOptions.defaults(),
                        SourceMap.create(), Cancellation.none())),
                () -> assertThatNullPointerException().isThrownBy(() -> pool.submit(
                        "echo", JsonCodecs.STRING, JsonCodecs.STRING, "x", (TaskOptions) null,
                        SourceMap.create(), Cancellation.none())),
                () -> assertThatNullPointerException().isThrownBy(() -> pool.submit(
                        "echo", JsonCodecs.STRING, JsonCodecs.STRING, "x", TaskOptions.defaults(),
                        (SourceMap) null, Cancellation.none())),
                () -> assertThatNullPointerException().isThrownBy(() -> pool.submit(
                        "echo", JsonCodecs.STRING, JsonCodecs.STRING, "x", TaskOptions.defaults(),
                        SourceMap.create(), (Cancellation) null)),
                () -> assertThatNullPointerException().isThrownBy(() -> pool.submit(
                        (Class<? extends IsolatedTask<String, String>>) null, "x")),
                () -> assertThatNullPointerException().isThrownBy(() -> pool.submit(
                        HostTasks.EchoTask.class, nullString())),
                () -> assertThatNullPointerException().isThrownBy(() -> pool.submit(
                        HostTasks.EchoTask.class, "x", (TaskOptions) null,
                        SourceMap.create(), Cancellation.none())),
                () -> assertThatNullPointerException().isThrownBy(() -> pool.submit(
                        HostTasks.EchoTask.class, "x", TaskOptions.defaults(),
                        (SourceMap) null, Cancellation.none())),
                () -> assertThatNullPointerException().isThrownBy(() -> pool.submit(
                        HostTasks.EchoTask.class, "x", TaskOptions.defaults(),
                        SourceMap.create(), (Cancellation) null)),
                () -> assertThat(harness.launches()).isZero());
    }

    @Test
    @DisplayName("a cancellation callback failure on a worker completes exceptionally and leaves the pool usable")
    void isolatesThrowingCallerCancellation() throws Exception {
        final Harness harness = new Harness(registry(), false);
        final WorkerPool pool = this.pool(
                WorkerPool.builder(spec())
                        .maxWorkers(1)
                        .recycle(RecyclePolicy.afterTasks(Integer.MAX_VALUE))
                        .launcher(harness::launch));
        final Cancellation throwing = () -> {
            if (Thread.currentThread().getName().contains("-worker-")) {
                throw new IllegalStateException("cancel failed");
            }
            return false;
        };
        final CompletableFuture<IsolationResult<String>> failed = pool.submit(
                "echo",
                JsonCodecs.STRING,
                JsonCodecs.STRING,
                "x",
                TaskOptions.defaults(),
                SourceMap.create(),
                throwing);

        assertThatThrownBy(() -> failed.get(60, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .cause()
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("cancel failed");
        assertThat(completedValue(pool.submit(HostTasks.EchoTask.class, "next")
                .get(60, TimeUnit.SECONDS))).isEqualTo("next");
    }

    @Test
    @DisplayName("close called by an output codec on the worker thread does not self-join")
    void closesFromWorkerThread() throws Exception {
        final Harness harness = new Harness(registry(), false);
        final WorkerPool pool = this.pool(
                WorkerPool.builder(spec())
                        .maxWorkers(1)
                        .recycle(RecyclePolicy.afterTasks(Integer.MAX_VALUE))
                        .launcher(harness::launch));
        final JsonCodec<String> closing = new ClosingCodec(pool);

        final IsolationResult<String> result = pool.submit(
                "echo",
                JsonCodecs.STRING,
                closing,
                "x",
                TaskOptions.defaults(),
                SourceMap.create(),
                Cancellation.none()).get(60, TimeUnit.SECONDS);

        assertAll(
                () -> assertThat(completedValue(result)).isEqualTo("x"),
                () -> assertThat(await(() -> pool.statistics().workers() == 0, Duration.ofSeconds(60))).isTrue());
    }

    @Test
    @DisplayName("a worker close returns while another thread is already closing the pool")
    void returnsFromConcurrentCloseOnWorkerThread() throws Exception {
        final Harness harness = new Harness(registry(), false);
        final WorkerPool pool = this.pool(
                WorkerPool.builder(spec())
                        .maxWorkers(1)
                        .recycle(RecyclePolicy.afterTasks(Integer.MAX_VALUE))
                        .launcher(harness::launch));
        final CountDownLatch decoding = new CountDownLatch(1);
        final CountDownLatch externalCloseStarted = new CountDownLatch(1);
        final CountDownLatch workerCloseReturned = new CountDownLatch(1);
        final CountDownLatch externalCloseReturned = new CountDownLatch(1);
        final AtomicReference<Throwable> closeFailure = new AtomicReference<>();
        final JsonCodec<String> closing = new ConcurrentClosingCodec(
                pool, decoding, externalCloseStarted, workerCloseReturned);
        final CompletableFuture<IsolationResult<String>> result = pool.submit(
                "echo",
                JsonCodecs.STRING,
                closing,
                "x",
                TaskOptions.defaults(),
                SourceMap.create(),
                Cancellation.none());
        final Thread closer = Thread.ofPlatform().daemon(true).name("concurrent-pool-close").unstarted(() -> {
            try {
                if (!decoding.await(60, TimeUnit.SECONDS)) {
                    throw new AssertionError("output codec did not begin decoding");
                }
                externalCloseStarted.countDown();
                pool.close();
            } catch (final Throwable failure) {
                closeFailure.set(failure);
            } finally {
                externalCloseReturned.countDown();
            }
        });
        closer.start();
        try {
            assertAll(
                    () -> assertThat(workerCloseReturned.await(60, TimeUnit.SECONDS)).isTrue(),
                    () -> assertThat(completedValue(result.get(60, TimeUnit.SECONDS))).isEqualTo("x"),
                    () -> assertThat(externalCloseReturned.await(60, TimeUnit.SECONDS)).isTrue(),
                    () -> assertThat(closeFailure.get()).isNull());
        } finally {
            closer.join(60_000L);
            assertThat(closer.isAlive()).isFalse();
        }
    }

    @Test
    @DisplayName("concurrent submitters complete 200 tasks within the three-worker bound")
    void boundsConcurrentSubmissions() throws Exception {
        final Harness harness = new Harness(registry(), false);
        final WorkerPool pool = this.pool(
                WorkerPool.builder(spec())
                        .maxWorkers(3)
                        .maxQueued(1_024)
                        .recycle(RecyclePolicy.afterTasks(Integer.MAX_VALUE))
                        .launcher(harness::launch));
        final CountDownLatch start = new CountDownLatch(1);
        final CountDownLatch done = new CountDownLatch(8);
        final List<Throwable> failures = new CopyOnWriteArrayList<>();
        final List<Thread> threads = new ArrayList<>();
        for (int threadIndex = 0; threadIndex < 8; threadIndex++) {
            final int owner = threadIndex;
            final Thread thread = Thread.ofPlatform().name("pool-submitter-" + owner).unstarted(() -> {
                try {
                    if (!start.await(60, TimeUnit.SECONDS)) {
                        throw new AssertionError("submit start latch did not open");
                    }
                    for (int task = 0; task < 25; task++) {
                        final String input = owner + ":" + task;
                        final IsolationResult<String> result = pool.submit(HostTasks.EchoTask.class, input)
                                .get(60, TimeUnit.SECONDS);
                        if (!input.equals(completedValue(result))) {
                            throw new AssertionError("unexpected echo result for " + input);
                        }
                    }
                } catch (final Throwable failure) {
                    failures.add(failure);
                } finally {
                    done.countDown();
                }
            });
            threads.add(thread);
            thread.start();
        }

        start.countDown();
        assertThat(done.await(60, TimeUnit.SECONDS)).isTrue();
        for (final Thread thread : threads) {
            thread.join(60_000L);
            assertThat(thread.isAlive()).isFalse();
        }

        assertAll(
                () -> assertThat(failures).isEmpty(),
                () -> assertThat(harness.launches()).isLessThanOrEqualTo(3),
                () -> assertThat(pool.statistics().workers()).isLessThanOrEqualTo(3));
    }

    /**
     * Builds and tracks one pool for guaranteed cleanup.
     *
     * @param builder configured builder
     * @return running pool
     */
    @NotNull
    private WorkerPool pool(@NotNull final WorkerPool.Builder builder) {
        final WorkerPool pool = builder.build();
        this.pools.add(pool);
        return pool;
    }

    /**
     * Returns the standard fake-worker specification.
     *
     * @return worker spec
     */
    @NotNull
    private static WorkerSpec spec() {
        return WorkerSpec.java().classPath(ClassPath.current()).build();
    }

    /**
     * Builds lifecycle test tasks.
     *
     * @return immutable registry
     */
    @NotNull
    private static TaskRegistry registry() {
        return TaskRegistry.builder()
                .add("echo", HostTasks.EchoTask::new)
                .add(HostTasks.EchoTask.class.getName(), HostTasks.EchoTask::new)
                .add("identity", PoolTasks.IdentityTask::new)
                .add("gate", PoolTasks.GateTask::new)
                .build();
    }

    /**
     * Supplies Java null without a direct null-literal call-site diagnostic.
     *
     * @return Java null
     */
    @Nullable
    private static String nullString() {
        return null;
    }

    /**
     * Polls a deterministic state predicate with a bounded one-millisecond platform-thread pause.
     *
     * @param condition state predicate
     * @param timeout positive bound
     * @return whether the predicate became true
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
     * Extracts a completed value or fails the scenario.
     *
     * @param <O> output type
     * @param result result to inspect
     * @return completed value
     */
    @NotNull
    private static <O> O completedValue(@NotNull final IsolationResult<O> result) {
        if (result instanceof IsolationResult.Completed<O> completed) {
            return completed.value();
        }
        throw new AssertionError("expected completed result, but was " + result);
    }

    /**
     * Starts pipe-backed workers and optionally fails the first prestart.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Harness {

        /**
         * Registry served by successful fake workers.
         */
        @NotNull
        private final TaskRegistry registry;

        /**
         * Whether the first launch returns a value failure.
         */
        private final boolean failFirst;

        /**
         * Launch attempts.
         */
        @NotNull
        private final AtomicInteger attempts = new AtomicInteger();

        /**
         * Successfully started fake processes in launch order.
         */
        @NotNull
        private final List<FakeWorkerProcess> processes = new CopyOnWriteArrayList<>();

        /**
         * Creates one harness.
         *
         * @param registry task registry
         * @param failFirst whether the first launch fails
         */
        private Harness(@NotNull final TaskRegistry registry, final boolean failFirst) {
            this.registry = registry;
            this.failFirst = failFirst;
        }

        /**
         * Returns a value failure first when configured, otherwise starts a worker server.
         *
         * @param ignored worker spec
         * @return launch result
         */
        @NotNull
        private WorkerLauncher.Launch launch(@NotNull final WorkerSpec ignored) {
            Objects.requireNonNull(ignored, "ignored");
            final int attempt = this.attempts.incrementAndGet();
            if (this.failFirst && attempt == 1) {
                return new WorkerLauncher.Failed("prestart failed");
            }
            try {
                final FakeWorkerProcess process = new FakeWorkerProcess();
                this.processes.add(process);
                process.serve(this.registry);
                return new WorkerLauncher.Started(process);
            } catch (final IOException exception) {
                throw new UncheckedIOException(exception);
            }
        }

        /**
         * Returns launch attempts.
         *
         * @return count
         */
        private int launches() {
            return this.attempts.get();
        }

        /**
         * Returns successful fake processes in launch order.
         *
         * @return immutable snapshot
         */
        @NotNull
        private List<FakeWorkerProcess> processes() {
            return List.copyOf(this.processes);
        }
    }

    /**
     * Throws during caller-thread encoding.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ThrowingCodec implements JsonCodec<String> {

        /**
         * Creates the stateless codec.
         */
        private ThrowingCodec() {
        }

        /**
         * Throws the fixture failure.
         *
         * @param value ignored input
         * @return never returns
         * @throws IllegalStateException always
         */
        @NotNull
        @Override
        public JsonValue encode(@NotNull final String value) {
            Objects.requireNonNull(value, "value");
            throw new IllegalStateException("encode failed");
        }

        /**
         * Delegates unused decoding to the string codec.
         *
         * @param json JSON value
         * @return decoded string
         */
        @NotNull
        @Override
        public String decode(@NotNull final JsonValue json) {
            return JsonCodecs.STRING.decode(json);
        }
    }

    /**
     * Closes its pool while decoding a successful run response on the worker lifecycle thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ClosingCodec implements JsonCodec<String> {

        /**
         * Pool closed during decoding.
         */
        @NotNull
        private final WorkerPool pool;

        /**
         * Creates a closing codec.
         *
         * @param pool target pool
         */
        private ClosingCodec(@NotNull final WorkerPool pool) {
            this.pool = pool;
        }

        /**
         * Delegates encoding to the string codec.
         *
         * @param value value
         * @return JSON string
         */
        @NotNull
        @Override
        public JsonValue encode(@NotNull final String value) {
            return JsonCodecs.STRING.encode(value);
        }

        /**
         * Closes the pool and decodes the value.
         *
         * @param json JSON string
         * @return decoded string
         */
        @NotNull
        @Override
        public String decode(@NotNull final JsonValue json) {
            this.pool.close();
            return JsonCodecs.STRING.decode(json);
        }
    }

    /**
     * Coordinates a worker-thread close after an external caller has begun pool shutdown.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ConcurrentClosingCodec implements JsonCodec<String> {

        /**
         * Pool closed during response decoding.
         */
        @NotNull
        private final WorkerPool pool;

        /**
         * Signals that response decoding runs on the worker thread.
         */
        @NotNull
        private final CountDownLatch decoding;

        /**
         * Signals that the external closer is awaiting worker termination.
         */
        @NotNull
        private final CountDownLatch externalCloseStarted;

        /**
         * Signals that the nested worker-thread close returned.
         */
        @NotNull
        private final CountDownLatch workerCloseReturned;

        /**
         * Creates the coordinated codec.
         *
         * @param pool target pool
         * @param decoding worker-decoder signal
         * @param externalCloseStarted external-closer signal
         * @param workerCloseReturned nested-close completion signal
         */
        private ConcurrentClosingCodec(@NotNull final WorkerPool pool,
                @NotNull final CountDownLatch decoding,
                @NotNull final CountDownLatch externalCloseStarted,
                @NotNull final CountDownLatch workerCloseReturned) {
            this.pool = pool;
            this.decoding = decoding;
            this.externalCloseStarted = externalCloseStarted;
            this.workerCloseReturned = workerCloseReturned;
        }

        /**
         * Delegates encoding to the string codec.
         *
         * @param value value
         * @return JSON string
         */
        @NotNull
        @Override
        public JsonValue encode(@NotNull final String value) {
            return JsonCodecs.STRING.encode(value);
        }

        /**
         * Waits for the external close, closes from the worker thread, and decodes the value.
         *
         * @param json JSON string
         * @return decoded string
         */
        @NotNull
        @Override
        public String decode(@NotNull final JsonValue json) {
            this.decoding.countDown();
            try {
                if (!this.externalCloseStarted.await(60, TimeUnit.SECONDS)) {
                    throw new AssertionError("external pool close did not begin");
                }
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new AssertionError("interrupted while waiting for external pool close", exception);
            }
            this.pool.close();
            this.workerCloseReturned.countDown();
            return JsonCodecs.STRING.decode(json);
        }
    }
}
