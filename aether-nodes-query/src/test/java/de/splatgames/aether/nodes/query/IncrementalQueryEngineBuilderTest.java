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

package de.splatgames.aether.nodes.query;

import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.pipeline.query.InputDef;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryDepthException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies incremental engine builder bounds, defaults and reusable snapshots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class IncrementalQueryEngineBuilderTest {

    @Test
    @DisplayName("default depth accepts 128 executions and rejects 129")
    void appliesDefaultDepth() throws InterruptedException {
        final AtomicReference<QueryDef<Integer, Integer>> reference = new AtomicReference<>();
        final QueryDef<Integer, Integer> chain = QueryDef.of("chain", (context, key) ->
                key == 0 ? 0 : context.get(reference.get(), key - 1));
        reference.set(chain);

        final AtomicReference<Throwable> successFailure = new AtomicReference<>();
        final Thread success = new Thread(null, () -> {
            try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
                 Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(chain, 127)).isZero();
            } catch (final Throwable failure) {
                successFailure.set(failure);
            }
        }, "incremental-depth-128", 16L * 1_024L * 1_024L);
        success.start();
        success.join(java.time.Duration.ofSeconds(60));
        assertAll(
                () -> assertThat(success.isAlive()).isFalse(),
                () -> assertThat(successFailure.get()).isNull());

        final AtomicReference<Throwable> limitFailure = new AtomicReference<>();
        final Thread limit = new Thread(null, () -> {
            try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
                 Snapshot snapshot = engine.snapshot()) {
                snapshot.get(chain, 128);
            } catch (final Throwable failure) {
                limitFailure.set(failure);
            }
        }, "incremental-depth-129", 16L * 1_024L * 1_024L);
        limit.start();
        limit.join(java.time.Duration.ofSeconds(60));
        assertThat(limitFailure.get()).isInstanceOf(QueryDepthException.class);
        final QueryDepthException depth = (QueryDepthException) limitFailure.get();
        assertAll(
                () -> assertThat(limit.isAlive()).isFalse(),
                () -> assertThat(depth.limit()).isEqualTo(128),
                () -> assertThat(depth.frames()).hasSize(128));
    }

    @Test
    @DisplayName("the default depth stops a 129-level chain on a default-stack platform thread before it overflows")
    void defaultDepthFitsDefaultStack() throws InterruptedException {
        final AtomicReference<QueryDef<Integer, Integer>> reference = new AtomicReference<>();
        final QueryDef<Integer, Integer> chain = QueryDef.of("chain", (context, key) ->
                key == 0 ? 0 : context.get(reference.get(), key - 1));
        reference.set(chain);
        final AtomicReference<QueryDef<Integer, Integer>> forkReference = new AtomicReference<>();
        final QueryDef<Integer, Integer> forkChain = QueryDef.of("forkChain", (context, key) ->
                key == 0 ? 0 : context.forkAll(forkReference.get(), List.of(key - 1)).getFirst());
        forkReference.set(forkChain);

        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final AtomicReference<Throwable> forkFailure = new AtomicReference<>();
        final Thread worker = new Thread(() -> {
            try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
                 Snapshot snapshot = engine.snapshot()) {
                try {
                    snapshot.get(chain, 128);
                } catch (final Throwable thrown) {
                    failure.set(thrown);
                }
                try {
                    snapshot.get(forkChain, 128);
                } catch (final Throwable thrown) {
                    forkFailure.set(thrown);
                }
            } catch (final Throwable thrown) {
                failure.compareAndSet(null, thrown);
            }
        }, "incremental-default-stack");
        worker.setDaemon(true);
        worker.start();
        worker.join(java.time.Duration.ofSeconds(60));
        assertAll(
                () -> assertThat(worker.isAlive()).isFalse(),
                () -> assertThat(failure.get()).isInstanceOfSatisfying(QueryDepthException.class, depth -> assertAll(
                        () -> assertThat(depth.limit()).isEqualTo(128),
                        () -> assertThat(depth.frames()).hasSize(128))),
                () -> assertThat(forkFailure.get()).isInstanceOfSatisfying(QueryDepthException.class, depth ->
                        assertThat(depth.limit()).isEqualTo(128)));
    }

    @Test
    @DisplayName("depth and writer interval reject values outside their documented bounds")
    void validatesNumericBounds() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> IncrementalQueryEngine.builder().maxDepth(0))
                        .withMessage("maxDepth must be between 1 and 100000: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> IncrementalQueryEngine.builder().maxDepth(100_001))
                        .withMessage("maxDepth must be between 1 and 100000: 100001"),
                () -> assertThat(IncrementalQueryEngine.builder().maxDepth(1)).isNotNull(),
                () -> assertThat(IncrementalQueryEngine.builder().maxDepth(100_000)).isNotNull(),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> IncrementalQueryEngine.builder().writerWaitingInterval(0L))
                        .withMessage("writerWaitingInterval must be positive: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> IncrementalQueryEngine.builder().waitPollNanos(0L))
                        .withMessage("waitPollNanos must be positive: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> IncrementalQueryEngine.builder().maxYields(-1))
                        .withMessage("maxYields must be between 0 and 1000000: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> IncrementalQueryEngine.builder().maxYields(1_000_001))
                        .withMessage("maxYields must be between 0 and 1000000: 1000001"),
                () -> assertThat(IncrementalQueryEngine.builder().maxYields(0)).isNotNull(),
                () -> assertThat(IncrementalQueryEngine.builder().maxYields(1_000_000)).isNotNull());
    }

    @Test
    @DisplayName("reference settings reject null")
    void validatesReferenceSettings() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> IncrementalQueryEngine.builder().diagnosticPolicy(null))
                        .withMessage("policy"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> IncrementalQueryEngine.builder().listener(null))
                        .withMessage("listener"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> IncrementalQueryEngine.builder().executor(null))
                        .withMessage("executor"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> IncrementalQueryEngine.builder().scheduleHook(null))
                        .withMessage("hook"));
    }

    @Test
    @DisplayName("builder reuse snapshots listener registrations")
    void reusesBuilderIndependently() {
        final AtomicInteger executions = new AtomicInteger();
        final IncrementalQueryListener listener = new IncrementalQueryListener() {
            /* Records one provider execution. */
            @Override
            @SuppressWarnings("RequireJavadocPresent")
            public void executed(@NotNull final de.splatgames.aether.nodes.pipeline.query.QueryFrame frame,
                    final long durationNanos) {
                executions.incrementAndGet();
            }
        };
        final IncrementalQueryEngine.Builder builder = IncrementalQueryEngine.builder()
                .diagnosticPolicy(DiagnosticPolicy.DEFAULT);
        final IncrementalQueryEngine first = builder.build();
        builder.listener(listener);
        final IncrementalQueryEngine second = builder.build();
        final QueryDef<Integer, Integer> identity = QueryDef.of("identity", (context, key) -> key);

        try (first; second; Snapshot firstSnapshot = first.snapshot(); Snapshot secondSnapshot = second.snapshot()) {
            assertThat(firstSnapshot.get(identity, 1)).isEqualTo(1);
            assertThat(secondSnapshot.get(identity, 2)).isEqualTo(2);
            assertThat(executions).hasValue(1);
        }
    }

    @Test
    @DisplayName("memory and loader settings validate bounds, nulls and loader presence")
    @SuppressWarnings("NullArgumentForNonNullParameter") // Deliberately verifies public null rejection.
    void validatesMaintenanceSettings() {
        final QueryDef<String, Integer> query = QueryDef.of("query", (context, key) -> 1);
        final InputDef<String, Integer> plain = InputDef.of("plain");
        final InputDef<String, Integer> loaded = InputDef.<String, Integer>builder("loaded")
                .loader(key -> 1).build();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> IncrementalQueryEngine.builder().lru(null, 1))
                        .withMessage("query"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> IncrementalQueryEngine.builder().lru(query, 0))
                        .withMessage("capacity must be positive: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> IncrementalQueryEngine.builder().sweepAfter(0))
                        .withMessage("sweepAfter must be positive: 0"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> IncrementalQueryEngine.builder().loaderDurability(null, Durability.LOW))
                        .withMessage("input"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> IncrementalQueryEngine.builder().loaderDurability(loaded, null))
                        .withMessage("durability"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> IncrementalQueryEngine.builder().loaderDurability(plain, Durability.HIGH))
                        .withMessage("input \"plain\" has no loader"));
    }

    @Test
    @DisplayName("builder reuse snapshots replacement memory and loader settings")
    void reusesBuilderWithIndependentMaintenanceSettings() {
        final QueryDef<Integer, Integer> query = QueryDef.of("query", (context, key) -> key);
        final QueryDef<String, Integer> sweepQuery = QueryDef.of("sweepQuery", (context, key) -> 1);
        final InputDef<String, Integer> loaded = InputDef.<String, Integer>builder("loaded")
                .loader(key -> 1).build();
        final InputDef<String, Integer> clock = InputDef.of("clock");
        final QueryDef<String, Integer> loadedQuery = QueryDef.of(
                "loadedQuery", (context, key) -> context.input(loaded, key));
        final IncrementalQueryEngine.Builder builder = IncrementalQueryEngine.builder()
                .lru(query, 2).lru(query, 1)
                .sweepAfter(3).sweepAfter(2)
                .loaderDurability(loaded, Durability.HIGH);
        final IncrementalQueryEngine first = builder.build();
        builder.lru(query, 3).sweepAfter(1).loaderDurability(loaded, Durability.LOW);
        final IncrementalQueryEngine second = builder.build();

        try (first; second) {
            try (Snapshot snapshot = first.snapshot()) {
                snapshot.get(query, 0);
                snapshot.get(query, 1);
                snapshot.get(sweepQuery, "k");
                snapshot.get(loadedQuery, "k");
            }
            try (Snapshot snapshot = second.snapshot()) {
                snapshot.get(query, 0);
                snapshot.get(query, 1);
                snapshot.get(sweepQuery, "k");
                snapshot.get(loadedQuery, "k");
            }
            final int firstLoaderDurability = first.inspect(loadedQuery, "k").durability();
            final int secondLoaderDurability = second.inspect(loadedQuery, "k").durability();
            first.update(writer -> writer.set(clock, "k", 1));
            second.update(writer -> writer.set(clock, "k", 1));
            first.update(writer -> writer.set(clock, "k", 2));
            second.update(writer -> writer.set(clock, "k", 2));

            assertAll(
                    () -> assertThat(first.statistics().evictions()).isEqualTo(1L),
                    () -> assertThat(second.statistics().evictions()).isEqualTo(4L),
                    () -> assertThat(first.inspect(sweepQuery, "k").state()).isEqualTo("MEMO"),
                    () -> assertThat(second.inspect(sweepQuery, "k").state()).isEqualTo("EMPTY"),
                    () -> assertThat(firstLoaderDurability).isEqualTo(Durability.HIGH.ordinal()),
                    () -> assertThat(secondLoaderDurability).isEqualTo(Durability.LOW.ordinal()));
        }
    }

    @Test
    @DisplayName("builder reuse snapshots each configured executor")
    void reusesBuilderWithIndependentExecutors() {
        final AtomicInteger firstDispatches = new AtomicInteger();
        final AtomicInteger secondDispatches = new AtomicInteger();
        final Executor firstExecutor = command -> {
            firstDispatches.incrementAndGet();
            command.run();
        };
        final Executor secondExecutor = command -> {
            secondDispatches.incrementAndGet();
            command.run();
        };
        final IncrementalQueryEngine.Builder builder = IncrementalQueryEngine.builder().executor(firstExecutor);
        final IncrementalQueryEngine first = builder.build();
        builder.executor(secondExecutor);
        final IncrementalQueryEngine second = builder.build();
        final QueryDef<Integer, Integer> child = QueryDef.of("child", (context, key) -> key);
        final QueryDef<String, Integer> root = QueryDef.of("root", (context, key) ->
                context.forkAll(child, List.of(1, 2)).stream().mapToInt(Integer::intValue).sum());

        try (first; second; Snapshot firstSnapshot = first.snapshot(); Snapshot secondSnapshot = second.snapshot()) {
            assertAll(
                    () -> assertThat(firstSnapshot.get(root, "first")).isEqualTo(3),
                    () -> assertThat(secondSnapshot.get(root, "second")).isEqualTo(3),
                    () -> assertThat(firstDispatches.get()).isGreaterThanOrEqualTo(1),
                    () -> assertThat(secondDispatches.get()).isGreaterThanOrEqualTo(1));
        }
    }
}
