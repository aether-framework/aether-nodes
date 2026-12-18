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
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.process.isolation.IsolationResult;
import de.splatgames.aether.nodes.process.isolation.PoolTasks;
import de.splatgames.aether.nodes.process.isolation.internal.host.WorkerLauncher;
import de.splatgames.aether.nodes.process.isolation.internal.worker.FakeWorkerProcess;
import de.splatgames.aether.nodes.process.isolation.internal.worker.HostTasks;
import de.splatgames.aether.nodes.process.isolation.internal.worker.Tasks;
import de.splatgames.aether.nodes.process.isolation.limit.HardLimit;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationLimits;
import de.splatgames.aether.nodes.process.isolation.task.TaskOptions;
import de.splatgames.aether.nodes.process.isolation.task.TaskRegistry;
import de.splatgames.aether.nodes.process.isolation.worker.ClassPath;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerFailure;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerSpec;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies warm worker dispatch, bounds, recycling, cancellation, completion threads, and close.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class WorkerPoolTest {

    /**
     * Seconds a fake-worker response may take before the test identifies a stuck task.
     */
    private static final long WORKER_RESPONSE_SECONDS = 10L;

    /**
     * Pools retained only so a failed assertion cannot leak a fake worker.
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
    @DisplayName("completes a registry-key echo and publishes idle statistics first")
    void completesRegistryEcho() throws Exception {
        final Harness harness = new Harness(registry());
        final WorkerPool pool = this.pool(harness, stableBuilder(1));

        final IsolationResult<String> result = submit(
                pool, "echo", JsonCodecs.STRING, JsonCodecs.STRING, "hello").get(60, TimeUnit.SECONDS);

        assertAll(
                () -> assertThat(completedValue(result)).isEqualTo("hello"),
                () -> assertThat(pool.statistics()).isEqualTo(
                        new PoolStatistics(1, 1, 0, 1, 0, 0)),
                () -> assertThat(harness.launches()).isEqualTo(1));
    }

    @Test
    @DisplayName("reuses one bound worker for sequential matching tasks")
    void reusesMatchingWorker() throws Exception {
        final Harness harness = new Harness(registry());
        final WorkerPool pool = this.pool(harness, stableBuilder(1));

        final int first = completedValue(submit(
                pool, "identity", JsonCodecs.STRING, JsonCodecs.INT, "a").get(60, TimeUnit.SECONDS));
        final int second = completedValue(submit(
                pool, "identity", JsonCodecs.STRING, JsonCodecs.INT, "b").get(60, TimeUnit.SECONDS));

        assertAll(
                () -> assertThat(second).isEqualTo(first),
                () -> assertThat(harness.launches()).isEqualTo(1));
    }

    @Test
    @DisplayName("runs at most two tasks and dispatches the queued head when one worker becomes idle")
    void dispatchesFifoWithoutMultiplexing() throws Exception {
        final Harness harness = new Harness(registry());
        final WorkerPool pool = this.pool(harness, stableBuilder(2));
        final CompletableFuture<IsolationResult<String>> first = submit(
                pool, "gate", JsonCodecs.STRING, JsonCodecs.STRING, "first");
        final CompletableFuture<IsolationResult<String>> second = submit(
                pool, "gate", JsonCodecs.STRING, JsonCodecs.STRING, "second");
        final CompletableFuture<IsolationResult<String>> third = submit(
                pool, "gate", JsonCodecs.STRING, JsonCodecs.STRING, "third");

        assertAll(
                () -> assertThat(PoolTasks.gate("first").awaitStarted(Duration.ofSeconds(60))).isTrue(),
                () -> assertThat(PoolTasks.gate("second").awaitStarted(Duration.ofSeconds(60))).isTrue(),
                () -> assertThat(pool.statistics().queued()).isEqualTo(1));
        PoolTasks.gate("first").release();
        assertThat(PoolTasks.gate("third").awaitStarted(Duration.ofSeconds(60))).isTrue();
        PoolTasks.gate("second").release();
        PoolTasks.gate("third").release();

        assertAll(
                () -> assertThat(completedValue(first.get(60, TimeUnit.SECONDS))).isEqualTo("first"),
                () -> assertThat(completedValue(second.get(60, TimeUnit.SECONDS))).isEqualTo("second"),
                () -> assertThat(completedValue(third.get(60, TimeUnit.SECONDS))).isEqualTo("third"),
                () -> assertThat(PoolTasks.startOrder().subList(0, 2))
                        .containsExactlyInAnyOrder("first", "second"),
                () -> assertThat(PoolTasks.startOrder().get(2)).isEqualTo("third"),
                () -> assertThat(harness.launches()).isEqualTo(2));
    }

    @Test
    @DisplayName("rejects exactly the 1,025th task waiting beyond the default queue bound")
    void rejectsBeyondQueueBound() throws Exception {
        final Harness harness = new Harness(registry());
        final WorkerPool pool = this.pool(
                harness, stableBuilder(1).maxQueued(1_024));
        final CompletableFuture<IsolationResult<String>> running = submit(
                pool, "gate", JsonCodecs.STRING, JsonCodecs.STRING, "running");
        assertThat(PoolTasks.gate("running").awaitStarted(Duration.ofSeconds(60))).isTrue();
        final List<CompletableFuture<IsolationResult<String>>> queued = new ArrayList<>(1_024);
        for (int index = 0; index < 1_024; index++) {
            queued.add(submit(
                    pool, "echo", JsonCodecs.STRING, JsonCodecs.STRING, "queued-" + index));
        }

        final CompletableFuture<IsolationResult<String>> rejected = submit(
                pool, "echo", JsonCodecs.STRING, JsonCodecs.STRING, "overflow");

        assertAll(
                () -> assertThat(pool.statistics().queued()).isEqualTo(1_024),
                () -> assertThatThrownBy(() -> rejected.get(60, TimeUnit.SECONDS))
                        .isInstanceOf(ExecutionException.class)
                        .cause()
                        .isInstanceOfSatisfying(
                                PoolSaturatedException.class,
                                failure -> assertThat(failure.maxQueued()).isEqualTo(1_024)));
        PoolTasks.gate("running").release();
        assertThat(completedValue(running.get(60, TimeUnit.SECONDS))).isEqualTo("running");
        CompletableFuture.allOf(queued.toArray(CompletableFuture<?>[]::new))
                .get(60, TimeUnit.SECONDS);
        for (int index = 0; index < queued.size(); index++) {
            assertThat(completedValue(queued.get(index).get(60, TimeUnit.SECONDS)))
                    .isEqualTo("queued-" + index);
        }
    }

    @Test
    @DisplayName("a zero queue accepts only a task that can start immediately")
    void enforcesZeroQueue() throws Exception {
        final Harness harness = new Harness(registry());
        final WorkerPool pool = this.pool(
                harness, stableBuilder(1).maxQueued(0));
        final CompletableFuture<IsolationResult<String>> running = submit(
                pool, "gate", JsonCodecs.STRING, JsonCodecs.STRING, "zero-running");
        assertThat(PoolTasks.gate("zero-running").awaitStarted(Duration.ofSeconds(60))).isTrue();

        final CompletableFuture<IsolationResult<String>> rejected = submit(
                pool, "echo", JsonCodecs.STRING, JsonCodecs.STRING, "x");

        assertThatThrownBy(() -> rejected.get(60, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .cause()
                .isInstanceOf(PoolSaturatedException.class);
        PoolTasks.gate("zero-running").release();
        assertThat(completedValue(running.get(60, TimeUnit.SECONDS))).isEqualTo("zero-running");
    }

    @Test
    @DisplayName("recycles after the configured completed-task count")
    void recyclesByTaskCount() throws Exception {
        final Harness harness = new Harness(registry());
        final WorkerPool pool = this.pool(
                harness,
                stableBuilder(1).recycle(RecyclePolicy.afterTasks(2)));

        final int first = completedValue(submit(
                pool, "identity", JsonCodecs.STRING, JsonCodecs.INT, "a").get(60, TimeUnit.SECONDS));
        final int second = completedValue(submit(
                pool, "identity", JsonCodecs.STRING, JsonCodecs.INT, "b").get(60, TimeUnit.SECONDS));
        final int third = completedValue(submit(
                pool, "identity", JsonCodecs.STRING, JsonCodecs.INT, "c").get(60, TimeUnit.SECONDS));

        assertAll(
                () -> assertThat(second).isEqualTo(first),
                () -> assertThat(third).isNotEqualTo(first),
                () -> assertThat(harness.launches()).isEqualTo(2),
                () -> assertThat(pool.statistics().recycled()).isEqualTo(1));
    }

    @Test
    @DisplayName("after-every-task policy launches a new worker for each task")
    void recyclesAfterEveryTask() throws Exception {
        final Harness harness = new Harness(registry());
        final WorkerPool pool = this.pool(
                harness,
                stableBuilder(1).recycle(RecyclePolicy.afterEveryTask()));

        final int first = completedValue(submit(
                pool, "identity", JsonCodecs.STRING, JsonCodecs.INT, "a").get(60, TimeUnit.SECONDS));
        final int second = completedValue(submit(
                pool, "identity", JsonCodecs.STRING, JsonCodecs.INT, "b").get(60, TimeUnit.SECONDS));
        final int third = completedValue(submit(
                pool, "identity", JsonCodecs.STRING, JsonCodecs.INT, "c").get(60, TimeUnit.SECONDS));

        assertAll(
                () -> assertThat(List.of(first, second, third)).doesNotHaveDuplicates(),
                () -> assertThat(harness.launches()).isEqualTo(3),
                () -> assertThat(pool.statistics().recycled()).isEqualTo(3));
    }

    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("recycles by elapsed launch age measured with the pool clock")
    void recyclesByElapsedAge() throws Exception {
        final Harness harness = new Harness(registry());
        final AtomicLong clock = new AtomicLong();
        final WorkerPool pool = this.pool(
                harness,
                stableBuilder(1)
                        .clock(clock::get)
                        .idleTimeout(Duration.ofMinutes(2))
                        .recycle(RecyclePolicy.afterTasks(Integer.MAX_VALUE)
                                .orAge(Duration.ofMinutes(1))));

        final int first = completedValue(submit(
                pool, "identity", JsonCodecs.STRING, JsonCodecs.INT, "a")
                .get(WORKER_RESPONSE_SECONDS, TimeUnit.SECONDS));
        clock.set(Duration.ofMinutes(1).toNanos());
        final int second = completedValue(submit(
                pool, "identity", JsonCodecs.STRING, JsonCodecs.INT, "b")
                .get(WORKER_RESPONSE_SECONDS, TimeUnit.SECONDS));
        final int third = completedValue(submit(
                pool, "identity", JsonCodecs.STRING, JsonCodecs.INT, "c")
                .get(WORKER_RESPONSE_SECONDS, TimeUnit.SECONDS));

        assertAll(
                () -> assertThat(second).isEqualTo(first),
                () -> assertThat(third).isNotEqualTo(first),
                () -> assertThat(pool.statistics().recycled()).isEqualTo(1));
    }

    @Test
    @DisplayName("recycles above the heap fraction and keeps a worker at a one-hundred-percent threshold")
    void recyclesByHeapUse() throws Exception {
        final Harness recyclingHarness = new Harness(registry());
        final WorkerSpec constrained = WorkerSpec.java()
                .classPath(ClassPath.current())
                .limits(IsolationLimits.defaults().withHeapBytes(16_777_216L))
                .build();
        final WorkerPool recycling = this.pool(
                recyclingHarness,
                WorkerPool.builder(constrained)
                        .maxWorkers(1)
                        .recycle(RecyclePolicy.afterTasks(Integer.MAX_VALUE).orHeapAbove(0.01)));
        completedValue(submit(
                recycling, "identity", JsonCodecs.STRING, JsonCodecs.INT, "a").get(60, TimeUnit.SECONDS));

        final Harness keepingHarness = new Harness(registry());
        final WorkerSpec generous = WorkerSpec.java()
                .classPath(ClassPath.current())
                .limits(IsolationLimits.defaults().withHeapBytes(Long.MAX_VALUE))
                .build();
        final WorkerPool keeping = this.pool(
                keepingHarness,
                WorkerPool.builder(generous)
                        .maxWorkers(1)
                        .recycle(RecyclePolicy.afterTasks(Integer.MAX_VALUE).orHeapAbove(1.0)));
        final int first = completedValue(submit(
                keeping, "identity", JsonCodecs.STRING, JsonCodecs.INT, "a").get(60, TimeUnit.SECONDS));
        final int second = completedValue(submit(
                keeping, "identity", JsonCodecs.STRING, JsonCodecs.INT, "b").get(60, TimeUnit.SECONDS));

        assertAll(
                () -> assertThat(recyclingHarness.launches()).isEqualTo(1),
                () -> assertThat(recycling.statistics().recycled()).isEqualTo(1),
                () -> assertThat(second).isEqualTo(first),
                () -> assertThat(keepingHarness.launches()).isEqualTo(1),
                () -> assertThat(keeping.statistics().recycled()).isZero());
    }

    @Test
    @DisplayName("keeps a worker after guest failure and cooperative budget exhaustion")
    void keepsWorkerAfterReusableOutcomes() throws Exception {
        final Harness harness = new Harness(registry());
        final WorkerPool pool = this.pool(harness, stableBuilder(1));
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("main", "x"));
        final TaskOptions guestOptions = TaskOptions.defaults().withSource("main", unit);
        final JsonValue guestInput = JsonObject.builder().put("op", "fail").build();
        final JsonValue budget = JsonObject.builder()
                .put("op", "budget")
                .put("dimension", "STEPS")
                .build();
        final JsonValue echo = JsonObject.builder().put("op", "echo").put("value", "ok").build();

        final IsolationResult<JsonValue> guest = submit(
                pool, "fixture", JsonCodecs.RAW, JsonCodecs.RAW, guestInput,
                guestOptions, sources, Cancellation.none()).get(60, TimeUnit.SECONDS);
        final IsolationResult<JsonValue> exceeded = submit(
                pool, "fixture", JsonCodecs.RAW, JsonCodecs.RAW, budget).get(60, TimeUnit.SECONDS);
        final IsolationResult<JsonValue> completed = submit(
                pool, "fixture", JsonCodecs.RAW, JsonCodecs.RAW, echo).get(60, TimeUnit.SECONDS);

        assertAll(
                () -> assertThat(guest).isInstanceOf(IsolationResult.GuestFailure.class),
                () -> assertThat(exceeded).isInstanceOf(IsolationResult.BudgetExceeded.class),
                () -> assertThat(completedValue(completed)).isEqualTo(JsonCodecs.STRING.encode("ok")),
                () -> assertThat(harness.launches()).isEqualTo(1));
    }

    @Test
    @DisplayName("recycles without a failure count after a wall-time limit")
    void recyclesAfterWallTimeLimit() throws Exception {
        final Harness harness = new Harness(registry());
        final WorkerPool pool = this.pool(harness, stableBuilder(1));
        final IsolationResult<String> limited = submit(
                pool,
                "gate",
                JsonCodecs.STRING,
                JsonCodecs.STRING,
                "deadline",
                TaskOptions.defaults().withDeadline(Duration.ofMillis(200)),
                SourceMap.create(),
                Cancellation.none()).get(60, TimeUnit.SECONDS);
        final String next = completedValue(submit(
                pool, "echo", JsonCodecs.STRING, JsonCodecs.STRING, "next").get(60, TimeUnit.SECONDS));

        assertAll(
                () -> assertThat(limited).isInstanceOfSatisfying(
                        IsolationResult.LimitExceeded.class,
                        failure -> assertThat(failure.limit()).isEqualTo(HardLimit.WALL_TIME)),
                () -> assertThat(next).isEqualTo("next"),
                () -> assertThat(harness.launches()).isEqualTo(2),
                () -> assertThat(pool.statistics().recycled()).isEqualTo(1),
                () -> assertThat(pool.statistics().failed()).isZero());
    }

    @Test
    @DisplayName("replaces a worker whose task key or exact configuration differs")
    void replacesDifferentBinding() throws Exception {
        final Harness harness = new Harness(registry());
        final WorkerPool pool = this.pool(harness, stableBuilder(1));
        final TaskOptions integer = TaskOptions.defaults().withConfig(
                JsonObject.builder().put("n", JsonNumber.parse("1")).build());
        final TaskOptions decimal = TaskOptions.defaults().withConfig(
                JsonObject.builder().put("n", JsonNumber.parse("1.0")).build());

        completedValue(submit(
                pool, "echo", JsonCodecs.STRING, JsonCodecs.STRING, "a", integer,
                SourceMap.create(), Cancellation.none()).get(60, TimeUnit.SECONDS));
        completedValue(submit(
                pool, "echo", JsonCodecs.STRING, JsonCodecs.STRING, "same", integer,
                SourceMap.create(), Cancellation.none()).get(60, TimeUnit.SECONDS));
        assertThat(harness.launches()).isEqualTo(1);
        completedValue(submit(
                pool, "echo", JsonCodecs.STRING, JsonCodecs.STRING, "b", decimal,
                SourceMap.create(), Cancellation.none()).get(60, TimeUnit.SECONDS));
        completedValue(submit(
                pool, "other", JsonCodecs.STRING, JsonCodecs.STRING, "c").get(60, TimeUnit.SECONDS));

        assertAll(
                () -> assertThat(harness.launches()).isEqualTo(3),
                () -> assertThat(pool.statistics().recycled()).isEqualTo(2));
    }

    @Test
    @DisplayName("removes caller-cancelled queued work without launching it")
    void cancelsQueuedTask() throws Exception {
        final Harness harness = new Harness(registry());
        final WorkerPool pool = this.pool(harness, stableBuilder(1));
        final CompletableFuture<IsolationResult<String>> running = submit(
                pool, "gate", JsonCodecs.STRING, JsonCodecs.STRING, "cancel-running");
        assertThat(PoolTasks.gate("cancel-running").awaitStarted(Duration.ofSeconds(60))).isTrue();
        final CancellationSource source = CancellationSource.create();
        final CompletableFuture<IsolationResult<String>> queued = submit(
                pool,
                "echo",
                JsonCodecs.STRING,
                JsonCodecs.STRING,
                "never",
                TaskOptions.defaults(),
                SourceMap.create(),
                source.token());

        source.cancel();

        assertThat(queued.get(60, TimeUnit.SECONDS)).isInstanceOf(IsolationResult.Cancelled.class);
        PoolTasks.gate("cancel-running").release();
        assertThat(completedValue(running.get(60, TimeUnit.SECONDS))).isEqualTo("cancel-running");
        source.close();
    }

    @Test
    @DisplayName("sweeps interleaved cancelled work without disturbing live FIFO entries")
    void sweepsInterleavedCancelledTasks() throws Exception {
        final Harness harness = new Harness(registry());
        final WorkerPool pool = this.pool(harness, stableBuilder(1));
        final CompletableFuture<IsolationResult<String>> running = submit(
                pool, "gate", JsonCodecs.STRING, JsonCodecs.STRING, "sweep-running");
        assertThat(PoolTasks.gate("sweep-running").awaitStarted(Duration.ofSeconds(60))).isTrue();
        final List<CancellationSource> sources = new ArrayList<>();
        final List<CompletableFuture<IsolationResult<String>>> cancelled = new ArrayList<>();
        final List<CompletableFuture<IsolationResult<String>>> live = new ArrayList<>();
        try {
            for (int index = 0; index < 16; index++) {
                if (index % 2 == 0) {
                    final CancellationSource source = CancellationSource.create();
                    sources.add(source);
                    cancelled.add(submit(
                            pool,
                            "echo",
                            JsonCodecs.STRING,
                            JsonCodecs.STRING,
                            "cancel-" + index,
                            TaskOptions.defaults(),
                            SourceMap.create(),
                            source.token()));
                } else {
                    live.add(submit(
                            pool, "echo", JsonCodecs.STRING, JsonCodecs.STRING, "live-" + index));
                }
            }
            for (final CancellationSource source : sources) {
                source.cancel();
            }

            for (final CompletableFuture<IsolationResult<String>> future : cancelled) {
                assertThat(future.get(60, TimeUnit.SECONDS)).isInstanceOf(IsolationResult.Cancelled.class);
            }
            assertThat(pool.statistics().queued()).isEqualTo(live.size());
            PoolTasks.gate("sweep-running").release();
            assertThat(completedValue(running.get(60, TimeUnit.SECONDS))).isEqualTo("sweep-running");
            for (int index = 0; index < live.size(); index++) {
                assertThat(completedValue(live.get(index).get(60, TimeUnit.SECONDS)))
                        .isEqualTo("live-" + (index * 2 + 1));
            }
        } finally {
            for (final CancellationSource source : sources) {
                source.close();
            }
        }
    }

    @Test
    @DisplayName("running cancellation retires the worker before the next task")
    void cancelsRunningTaskAndRetiresWorker() throws Exception {
        final Harness harness = new Harness(registry());
        final WorkerPool pool = this.pool(harness, stableBuilder(1));
        final CancellationSource source = CancellationSource.create();
        final CompletableFuture<IsolationResult<String>> running = submit(
                pool,
                "gate",
                JsonCodecs.STRING,
                JsonCodecs.STRING,
                "cancel-active",
                TaskOptions.defaults(),
                SourceMap.create(),
                source.token());
        assertThat(PoolTasks.gate("cancel-active").awaitStarted(Duration.ofSeconds(60))).isTrue();

        source.cancel();
        final IsolationResult<String> cancelled = running.get(60, TimeUnit.SECONDS);
        final String next = completedValue(submit(
                pool, "echo", JsonCodecs.STRING, JsonCodecs.STRING, "next").get(60, TimeUnit.SECONDS));

        assertAll(
                () -> assertThat(cancelled).isInstanceOf(IsolationResult.Cancelled.class),
                () -> assertThat(next).isEqualTo("next"),
                () -> assertThat(harness.launches()).isEqualTo(2),
                () -> assertThat(pool.statistics().recycled()).isEqualTo(1));
        source.close();
    }

    @Test
    @DisplayName("direct cancellation of a running future retires its worker")
    void futureCancellationRetiresRunningWorker() throws Exception {
        final Harness harness = new Harness(registry());
        final WorkerPool pool = this.pool(harness, stableBuilder(1));
        final CompletableFuture<IsolationResult<String>> running = submit(
                pool, "gate", JsonCodecs.STRING, JsonCodecs.STRING, "future-active");
        assertThat(PoolTasks.gate("future-active").awaitStarted(Duration.ofSeconds(60))).isTrue();

        final boolean cancelled = running.cancel(true);
        final String next = completedValue(submit(
                pool, "echo", JsonCodecs.STRING, JsonCodecs.STRING, "next").get(60, TimeUnit.SECONDS));

        assertAll(
                () -> assertThat(cancelled).isTrue(),
                () -> assertThat(running).isCancelled(),
                () -> assertThat(next).isEqualTo("next"),
                () -> assertThat(harness.launches()).isEqualTo(2),
                () -> assertThat(pool.statistics().recycled()).isEqualTo(1));
    }

    @Test
    @DisplayName("an already cancelled caller token avoids worker launch")
    void skipsAlreadyCancelledSubmission() throws Exception {
        final Harness harness = new Harness(registry());
        final WorkerPool pool = this.pool(harness, stableBuilder(1));
        final CancellationSource source = CancellationSource.create();
        source.cancel();
        try {
            final IsolationResult<String> result = submit(
                    pool,
                    "echo",
                    JsonCodecs.STRING,
                    JsonCodecs.STRING,
                    "never",
                    TaskOptions.defaults(),
                    SourceMap.create(),
                    source.token()).get(60, TimeUnit.SECONDS);

            assertAll(
                    () -> assertThat(result).isInstanceOf(IsolationResult.Cancelled.class),
                    () -> assertThat(harness.launches()).isZero(),
                    () -> assertThat(pool.statistics()).isEqualTo(
                            new PoolStatistics(0, 0, 0, 0, 0, 0)));
        } finally {
            source.close();
        }
    }

    @Test
    @DisplayName("task implementation failure completes after teardown and counts as failed")
    void classifiesWorkerFailureAfterTeardown() throws Exception {
        final Harness harness = new Harness(registry());
        final WorkerPool pool = this.pool(harness, stableBuilder(1));
        final JsonValue bug = JsonObject.builder().put("op", "bug").build();

        final IsolationResult<JsonValue> result = submit(
                pool, "fixture", JsonCodecs.RAW, JsonCodecs.RAW, bug).get(60, TimeUnit.SECONDS);

        assertAll(
                () -> assertThat(result).isInstanceOfSatisfying(
                        IsolationResult.WorkerFailed.class,
                        failure -> assertThat(failure.failure()).isEqualTo(WorkerFailure.TASK_BUG)),
                () -> assertThat(pool.statistics().failed()).isEqualTo(1),
                () -> assertThat(pool.statistics().workers()).isZero());
    }

    @Test
    @DisplayName("future cancellation removes a queued task immediately")
    void futureCancellationRemovesQueuedTask() throws Exception {
        final Harness harness = new Harness(registry());
        final WorkerPool pool = this.pool(harness, stableBuilder(1));
        final CompletableFuture<IsolationResult<String>> running = submit(
                pool, "gate", JsonCodecs.STRING, JsonCodecs.STRING, "future-running");
        assertThat(PoolTasks.gate("future-running").awaitStarted(Duration.ofSeconds(60))).isTrue();
        final CompletableFuture<IsolationResult<String>> queued = submit(
                pool, "echo", JsonCodecs.STRING, JsonCodecs.STRING, "never");

        final boolean cancelled = queued.cancel(true);

        assertAll(
                () -> assertThat(cancelled).isTrue(),
                () -> assertThat(pool.statistics().queued()).isZero(),
                () -> assertThat(queued).isCancelled());
        PoolTasks.gate("future-running").release();
        assertThat(completedValue(running.get(60, TimeUnit.SECONDS))).isEqualTo("future-running");
    }

    @Test
    @DisplayName("a fresh virtual completion dependent may block on work and close the pool")
    void isolatesCompletionDependents() throws Exception {
        final Harness harness = new Harness(registry());
        final WorkerPool pool = this.pool(harness, stableBuilder(1));
        final AtomicReference<String> threadName = new AtomicReference<>();
        final AtomicBoolean virtual = new AtomicBoolean();

        final CompletableFuture<String> dependent = submit(
                pool, "echo", JsonCodecs.STRING, JsonCodecs.STRING, "first")
                .thenApply(result -> {
                    threadName.set(Thread.currentThread().getName());
                    virtual.set(Thread.currentThread().isVirtual());
                    try {
                        final String value = completedValue(submit(
                                pool, "echo", JsonCodecs.STRING, JsonCodecs.STRING, "second")
                                .get(60, TimeUnit.SECONDS));
                        pool.close();
                        return value;
                    } catch (final InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(exception);
                    } catch (final ExecutionException | java.util.concurrent.TimeoutException exception) {
                        throw new IllegalStateException(exception);
                    }
                });

        assertAll(
                () -> assertThat(dependent.get(60, TimeUnit.SECONDS)).isEqualTo("second"),
                () -> assertThat(threadName.get())
                        .startsWith("aether-worker-pool-")
                        .endsWith("-complete"),
                () -> assertThat(virtual).isTrue(),
                () -> assertThat(pool.statistics().workers()).isZero());
    }

    @Test
    @DisplayName("close fails queued work, cancels running work, and rejects later submissions")
    void closesIdempotently() throws Exception {
        final Harness harness = new Harness(registry());
        final WorkerPool pool = this.pool(harness, stableBuilder(1));
        final CompletableFuture<IsolationResult<String>> running = submit(
                pool, "gate", JsonCodecs.STRING, JsonCodecs.STRING, "close-running");
        assertThat(PoolTasks.gate("close-running").awaitStarted(Duration.ofSeconds(60))).isTrue();
        final CompletableFuture<IsolationResult<String>> queued = submit(
                pool, "echo", JsonCodecs.STRING, JsonCodecs.STRING, "queued");
        final List<Thread> workerThreads = Thread.getAllStackTraces().keySet().stream()
                .filter(thread -> thread.getName().startsWith("aether-worker-pool-")
                        && thread.getName().contains("-worker-"))
                .toList();

        pool.close();
        pool.close();
        final CompletableFuture<IsolationResult<String>> after = submit(
                pool, "echo", JsonCodecs.STRING, JsonCodecs.STRING, "after");

        assertAll(
                () -> assertThat(running.get(60, TimeUnit.SECONDS))
                        .isInstanceOf(IsolationResult.Cancelled.class),
                () -> assertThatThrownBy(() -> queued.get(60, TimeUnit.SECONDS))
                        .isInstanceOf(ExecutionException.class)
                        .cause()
                        .isInstanceOf(PoolClosedException.class),
                () -> assertThatThrownBy(() -> after.get(60, TimeUnit.SECONDS))
                        .isInstanceOf(ExecutionException.class)
                        .cause()
                        .isInstanceOf(PoolClosedException.class),
                () -> assertThat(pool.statistics().workers()).isZero(),
                () -> assertThat(workerThreads).isNotEmpty().allSatisfy(
                        thread -> assertThat(thread.isAlive()).isFalse()));
    }

    /**
     * Creates and tracks one pool from a harness-wired builder.
     *
     * @param harness fake worker harness
     * @param builder pool builder
     * @return running pool
     */
    @NotNull
    private WorkerPool pool(@NotNull final Harness harness,
            @NotNull final WorkerPool.Builder builder) {
        final WorkerPool pool = builder.launcher(harness::launch).build();
        this.pools.add(pool);
        return pool;
    }

    /**
     * Returns the worker spec used by pipe-backed fake workers.
     *
     * @return standard worker spec
     */
    @NotNull
    private static WorkerSpec spec() {
        return WorkerSpec.java().classPath(ClassPath.current()).build();
    }

    /**
     * Creates a builder whose fake in-process heap statistics cannot trigger incidental recycling.
     *
     * @param maxWorkers worker bound
     * @return configured builder
     */
    @NotNull
    private static WorkerPool.Builder stableBuilder(final int maxWorkers) {
        return WorkerPool.builder(spec())
                .maxWorkers(maxWorkers)
                .recycle(RecyclePolicy.afterTasks(Integer.MAX_VALUE));
    }

    /**
     * Builds all registry-key fixtures used by the pool scenarios.
     *
     * @return immutable registry
     */
    @NotNull
    private static TaskRegistry registry() {
        return TaskRegistry.builder()
                .add("echo", HostTasks.EchoTask::new)
                .add("other", HostTasks.EchoTask::new)
                .add("identity", PoolTasks.IdentityTask::new)
                .add("gate", PoolTasks.GateTask::new)
                .add("fixture", Tasks.FixtureTask::new)
                .build();
    }

    /**
     * Submits one registry-key task with default options and ownership context.
     *
     * @param <I> input type
     * @param <O> output type
     * @param pool target pool
     * @param key registry key
     * @param inputCodec input codec
     * @param outputCodec output codec
     * @param input input
     * @return task future
     */
    @NotNull
    private static <I, O> CompletableFuture<IsolationResult<O>> submit(@NotNull final WorkerPool pool,
            @NotNull final String key,
            @NotNull final JsonCodec<I> inputCodec,
            @NotNull final JsonCodec<O> outputCodec,
            @NotNull final I input) {
        return submit(
                pool,
                key,
                inputCodec,
                outputCodec,
                input,
                TaskOptions.defaults(),
                SourceMap.create(),
                Cancellation.none());
    }

    /**
     * Submits one registry-key task with explicit options and ownership context.
     *
     * @param <I> input type
     * @param <O> output type
     * @param pool target pool
     * @param key registry key
     * @param inputCodec input codec
     * @param outputCodec output codec
     * @param input input
     * @param options task options
     * @param sources source map
     * @param cancellation caller cancellation
     * @return task future
     */
    @NotNull
    private static <I, O> CompletableFuture<IsolationResult<O>> submit(@NotNull final WorkerPool pool,
            @NotNull final String key,
            @NotNull final JsonCodec<I> inputCodec,
            @NotNull final JsonCodec<O> outputCodec,
            @NotNull final I input,
            @NotNull final TaskOptions options,
            @NotNull final SourceMap sources,
            @NotNull final Cancellation cancellation) {
        return pool.submit(key, inputCodec, outputCodec, input, options, sources, cancellation);
    }

    /**
     * Extracts the completed value and fails the test for any other result.
     *
     * @param <O> value type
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
     * Launches a real worker server over each fake process and records launch count.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Harness {

        /**
         * Worker registry.
         */
        @NotNull
        private final TaskRegistry registry;

        /**
         * Successful fake launches.
         */
        @NotNull
        private final AtomicInteger launchCount = new AtomicInteger();

        /**
         * Creates one harness.
         *
         * @param registry worker registry
         */
        private Harness(@NotNull final TaskRegistry registry) {
            this.registry = registry;
        }

        /**
         * Starts one pipe-backed worker server.
         *
         * @param ignored immutable worker spec
         * @return started fake process
         */
        @NotNull
        private WorkerLauncher.Launch launch(@NotNull final WorkerSpec ignored) {
            Objects.requireNonNull(ignored, "ignored");
            try {
                final FakeWorkerProcess process = new FakeWorkerProcess();
                process.serve(this.registry);
                this.launchCount.incrementAndGet();
                return new WorkerLauncher.Started(process);
            } catch (final IOException exception) {
                throw new UncheckedIOException(exception);
            }
        }

        /**
         * Returns successful fake launch count.
         *
         * @return count
         */
        private int launches() {
            return this.launchCount.get();
        }
    }
}
