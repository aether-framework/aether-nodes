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
import de.splatgames.aether.nodes.process.isolation.IsolationResult;
import de.splatgames.aether.nodes.process.isolation.PoolTasks;
import de.splatgames.aether.nodes.process.isolation.internal.worker.HostTasks;
import de.splatgames.aether.nodes.process.isolation.limit.HardLimit;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationLimits;
import de.splatgames.aether.nodes.process.isolation.task.TaskOptions;
import de.splatgames.aether.nodes.process.isolation.worker.ClassPath;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerSpec;
import de.splatgames.aether.nodes.source.SourceMap;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Exercises warm-pool reuse, recycling, hard limits, and process cleanup against real child JVMs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 180, unit = TimeUnit.SECONDS)
class WorkerPoolChildTest {

    /**
     * Bound around each child-backed future.
     */
    private static final long CHILD_JVM_SECONDS = 30L;

    @Test
    @DisplayName("reuses one warm child JVM for matching sequential tasks")
    void reusesWarmChild() throws Exception {
        final WorkerSpec spec = WorkerSpec.java().classPath(ClassPath.current()).build();
        try (WorkerPool pool = WorkerPool.builder(spec)
                .maxWorkers(1)
                .recycle(RecyclePolicy.afterTasks(Integer.MAX_VALUE))
                .build()) {
            final long first = completedValue(pool.submit(PoolTasks.PidTask.class, "first")
                    .get(CHILD_JVM_SECONDS, TimeUnit.SECONDS));
            final long second = completedValue(pool.submit(PoolTasks.PidTask.class, "second")
                    .get(CHILD_JVM_SECONDS, TimeUnit.SECONDS));

            assertAll(
                    () -> assertThat(second).isEqualTo(first),
                    () -> assertThat(pool.statistics().started()).isEqualTo(1));
        }
    }

    @Test
    @DisplayName("retires real workers after a wall-time limit and a heap hard limit")
    void retiresLimitedChildren() throws Exception {
        final WorkerSpec deadlineSpec = WorkerSpec.java().classPath(ClassPath.current()).build();
        try (WorkerPool pool = WorkerPool.builder(deadlineSpec)
                .maxWorkers(1)
                .recycle(RecyclePolicy.afterTasks(Integer.MAX_VALUE))
                .build()) {
            final IsolationResult<String> deadline = pool.submit(
                    HostTasks.SpinTask.class,
                    "spin",
                    TaskOptions.defaults().withDeadline(Duration.ofMillis(300)),
                    SourceMap.create(),
                    Cancellation.none()).get(CHILD_JVM_SECONDS, TimeUnit.SECONDS);
            final long pid = completedValue(pool.submit(PoolTasks.PidTask.class, "after")
                    .get(CHILD_JVM_SECONDS, TimeUnit.SECONDS));

            assertAll(
                    () -> assertThat(deadline).isInstanceOfSatisfying(
                            IsolationResult.LimitExceeded.class,
                            failure -> assertThat(failure.limit()).isEqualTo(HardLimit.WALL_TIME)),
                    () -> assertThat(pid).isPositive(),
                    () -> assertThat(pool.statistics().started()).isEqualTo(2),
                    () -> assertThat(pool.statistics().recycled()).isEqualTo(1),
                    () -> assertThat(pool.statistics().failed()).isZero());
        }

        final WorkerSpec heapSpec = WorkerSpec.java()
                .classPath(ClassPath.current())
                .limits(IsolationLimits.defaults().withHeapBytes(16_777_216L))
                .build();
        try (WorkerPool pool = WorkerPool.builder(heapSpec)
                .maxWorkers(1)
                .recycle(RecyclePolicy.afterTasks(Integer.MAX_VALUE))
                .build()) {
            final IsolationResult<String> heap = pool.submit(HostTasks.HeapTask.class, "heap")
                    .get(CHILD_JVM_SECONDS, TimeUnit.SECONDS);
            final String echo = completedValue(pool.submit(HostTasks.EchoTask.class, "after")
                    .get(CHILD_JVM_SECONDS, TimeUnit.SECONDS));

            assertAll(
                    () -> assertThat(heap).isInstanceOfSatisfying(
                            IsolationResult.LimitExceeded.class,
                            failure -> assertThat(failure.limit()).isEqualTo(HardLimit.HEAP)),
                    () -> assertThat(echo).isEqualTo("after"),
                    () -> assertThat(pool.statistics().started()).isEqualTo(2));
        }
    }

    @Test
    @DisplayName("after-every-task policy uses three distinct child JVMs")
    void recyclesEveryChild() throws Exception {
        final WorkerSpec spec = WorkerSpec.java().classPath(ClassPath.current()).build();
        try (WorkerPool pool = WorkerPool.builder(spec)
                .maxWorkers(1)
                .recycle(RecyclePolicy.afterEveryTask())
                .build()) {
            final Set<Long> pids = new HashSet<>();
            for (int index = 0; index < 3; index++) {
                pids.add(completedValue(pool.submit(PoolTasks.PidTask.class, "pid")
                        .get(CHILD_JVM_SECONDS, TimeUnit.SECONDS)));
            }

            assertAll(
                    () -> assertThat(pids).hasSize(3),
                    () -> assertThat(pool.statistics().started()).isEqualTo(3),
                    () -> assertThat(pool.statistics().recycled()).isEqualTo(3));
        }
    }

    @Test
    @DisplayName("prestarts two real workers and close restores the descendant baseline")
    void prestartsAndReapsChildren() throws Exception {
        final long baseline = ProcessHandle.current().descendants().count();
        final WorkerSpec spec = WorkerSpec.java().classPath(ClassPath.current()).build();
        final WorkerPool pool = WorkerPool.builder(spec)
                .minIdle(2)
                .maxWorkers(2)
                .recycle(RecyclePolicy.afterTasks(Integer.MAX_VALUE))
                .build();
        try {
            assertThat(await(
                    () -> pool.statistics().idle() == 2,
                    Duration.ofSeconds(CHILD_JVM_SECONDS))).isTrue();
        } finally {
            pool.close();
        }

        awaitDescendantCount(baseline);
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
     * Polls one process-backed state under a whole-child-lifetime bound.
     *
     * @param condition state condition
     * @param timeout whole-life bound
     * @return whether the condition became true
     * @throws InterruptedException if the test thread is interrupted
     */
    private static boolean await(@NotNull final java.util.function.BooleanSupplier condition,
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
     * Waits boundedly for descendant count to return to baseline after pool close.
     *
     * @param baseline descendant baseline
     * @throws InterruptedException if the test thread is interrupted
     */
    private static void awaitDescendantCount(final long baseline) throws InterruptedException {
        final long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (ProcessHandle.current().descendants().count() > baseline
                && System.nanoTime() - deadline < 0L) {
            Thread.sleep(1L);
        }
        assertThat(ProcessHandle.current().descendants().count()).isLessThanOrEqualTo(baseline);
    }
}
