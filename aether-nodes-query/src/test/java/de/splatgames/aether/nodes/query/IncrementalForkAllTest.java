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

import de.splatgames.aether.nodes.pipeline.query.CycleStrategy;
import de.splatgames.aether.nodes.pipeline.query.InputDef;
import de.splatgames.aether.nodes.pipeline.query.QueryCycle;
import de.splatgames.aether.nodes.pipeline.query.QueryCycleException;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryDepthException;
import de.splatgames.aether.nodes.pipeline.query.QueryFailedException;
import de.splatgames.aether.nodes.pipeline.query.engine.ScheduleHook;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic fan-out ordering, parallel scheduling, failures and inherited depth.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
@SuppressWarnings("EnumOrdinal")
class IncrementalForkAllTest {

    @Test
    @DisplayName("forkAll preserves key order and duplicate dependency edges")
    void preservesOrderAndDuplicates() {
        final AtomicInteger childExecutions = new AtomicInteger();
        final QueryDef<Integer, Integer> child = QueryDef.of("child", (context, key) -> {
            childExecutions.incrementAndGet();
            return key * 10;
        });
        final QueryDef<String, List<Integer>> ordered = QueryDef.of("ordered", (context, key) ->
                context.forkAll(child, List.of(3, 1, 2)));
        final QueryDef<String, List<Integer>> duplicated = QueryDef.of("duplicated", (context, key) ->
                context.forkAll(child, List.of(4, 4)));

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot snapshot = engine.snapshot()) {
            assertAll(
                    () -> assertThat(snapshot.get(ordered, "k")).containsExactly(30, 10, 20),
                    () -> assertThat(snapshot.get(duplicated, "k")).containsExactly(40, 40),
                    () -> assertThat(snapshot.get(ordered, "k")).isUnmodifiable());
            assertAll(
                    () -> assertThat(childExecutions).hasValue(4),
                    () -> assertThat(engine.inspect(duplicated, "k").dependencies()).isEqualTo(2));
        }
    }

    @Test
    @DisplayName("empty forkAll returns an immutable empty result without dependencies")
    void handlesEmptyKeys() {
        final QueryDef<Integer, Integer> child = QueryDef.of("child", (context, key) -> key);
        final QueryDef<String, List<Integer>> root = QueryDef.of("root", (context, key) ->
                context.forkAll(child, List.of()));
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot snapshot = engine.snapshot()) {
            assertThat(snapshot.get(root, "k")).isEmpty();
            assertThat(engine.inspect(root, "k").dependencies()).isZero();
        }
    }

    @Test
    @DisplayName("forkAll validates null and array elements before executing any child")
    void validatesEveryKeyBeforeExecution() {
        final AtomicInteger executions = new AtomicInteger();
        final QueryDef<Object, Integer> child = QueryDef.of("child", (context, key) -> executions.incrementAndGet());
        final ArrayList<Object> nullKeys = new ArrayList<>();
        nullKeys.add("first");
        nullKeys.add(null);
        final QueryDef<String, Integer> nullRoot = QueryDef.of("nullRoot", (context, key) ->
                context.forkAll(child, nullKeys).size());
        final QueryDef<String, Integer> arrayRoot = QueryDef.of("arrayRoot", (context, key) ->
                context.forkAll(child, List.of("first", new int[0])).size());

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot snapshot = engine.snapshot()) {
            assertAll(
                    () -> assertThatThrownBy(() -> snapshot.get(nullRoot, "k"))
                            .isInstanceOf(QueryFailedException.class)
                            .hasRootCauseInstanceOf(NullPointerException.class)
                            .hasRootCauseMessage("key 1 of forkAll is null"),
                    () -> assertThatThrownBy(() -> snapshot.get(arrayRoot, "k"))
                            .isInstanceOf(QueryFailedException.class)
                            .hasRootCauseInstanceOf(IllegalArgumentException.class)
                            .hasRootCauseMessage("a query key must not be an array: int[]"),
                    () -> assertThat(executions).hasValue(0));
        }
    }

    @Test
    @DisplayName("first failing child stops later sequential children")
    void stopsAtFirstFailure() {
        final List<Integer> reached = new ArrayList<>();
        final QueryDef<Integer, Integer> child = QueryDef.of("child", (context, key) -> {
            reached.add(key);
            if (key == 1) {
                throw new IllegalArgumentException("child one failed");
            }
            return key;
        });
        final QueryDef<String, Integer> root = QueryDef.of("root", (context, key) ->
                context.forkAll(child, List.of(0, 1, 2)).size());

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot snapshot = engine.snapshot()) {
            assertThatThrownBy(() -> snapshot.get(root, "k"))
                    .isInstanceOf(QueryFailedException.class)
                    .hasRootCauseMessage("child one failed");
            assertThat(reached).containsExactly(0, 1);
            assertThat(engine.inspect(root, "k").state()).isEqualTo("EMPTY");
        }
    }

    @Test
    @DisplayName("forkAll retains child dependencies when a caught cycle later disappears")
    void recordsDependenciesBeforeRunningChildren() {
        final InputDef<String, String> mode = InputDef.of("mode");
        final AtomicReference<QueryDef<String, Integer>> cRef = new AtomicReference<>();
        final AtomicReference<QueryDef<String, Integer>> dRef = new AtomicReference<>();
        final QueryDef<String, Integer> c = QueryDef.of("c", (context, key) ->
                context.input(mode, key).equals("loop") ? context.get(dRef.get(), key) : 3);
        final QueryDef<String, Integer> d = QueryDef.of("d", (context, key) -> context.get(cRef.get(), key));
        cRef.set(c);
        dRef.set(d);
        final QueryDef<String, Integer> fork = QueryDef.of("fork", (context, key) -> {
            try {
                return context.forkAll(c, List.of(key)).getFirst();
            } catch (final QueryCycleException ignored) {
                return -2;
            }
        });

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> writer.set(mode, "k", "plain", Durability.HIGH));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(fork, "k")).isEqualTo(3);
            }
            engine.update(writer -> writer.set(mode, "k", "loop"));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(fork, "k")).isEqualTo(-2);
            }
            assertAll(
                    () -> assertThat(engine.inspect(fork, "k").dependencies()).isEqualTo(1),
                    () -> assertThat(engine.inspect(fork, "k").durability()).isZero());
            engine.update(writer -> writer.set(mode, "k", "plain"));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(fork, "k")).isEqualTo(3);
            }
        }
    }

    @Test
    @DisplayName("parallel forkAll preserves key order while children overlap")
    void preservesOrderUnderParallelExecution() {
        final CyclicBarrier barrier = new CyclicBarrier(2);
        final AtomicInteger entered = new AtomicInteger();
        final QueryDef<Integer, Integer> child = QueryDef.of("child", (context, key) -> {
            if (entered.incrementAndGet() <= 2) {
                await(barrier);
            }
            return key * 10;
        });
        final QueryDef<String, List<Integer>> root = QueryDef.of("root", (context, key) ->
                context.forkAll(child, List.of(3, 1, 2)));

        try (ExecutorService executor = Executors.newFixedThreadPool(2);
             IncrementalQueryEngine engine = IncrementalQueryEngine.builder().executor(executor).build();
             Snapshot snapshot = engine.snapshot()) {
            assertThat(snapshot.get(root, "k")).containsExactly(30, 10, 20);
            assertThat(entered).hasValue(3);
        }
    }

    @Test
    @DisplayName("helping join completes nested fan-out on one executor thread")
    void helpingJoinCompletesNestedFanOut() {
        final AtomicReference<QueryDef<Integer, Integer>> reference = new AtomicReference<>();
        final QueryDef<Integer, Integer> tree = QueryDef.of("tree", (context, depth) -> {
            if (depth == 0) {
                return 1;
            }
            return context.forkAll(reference.get(), List.of(depth - 1, depth - 1, depth - 1))
                    .stream().mapToInt(Integer::intValue).sum();
        });
        reference.set(tree);

        try (ExecutorService executor = Executors.newFixedThreadPool(1);
             IncrementalQueryEngine engine = IncrementalQueryEngine.builder().executor(executor).build();
             Snapshot snapshot = engine.snapshot()) {
            assertThat(snapshot.get(tree, 3)).isEqualTo(27);
        }
    }

    @Test
    @DisplayName("lowest failing child index wins regardless of completion order")
    void lowestIndexFailureWins() throws Exception {
        final CountDownLatch middleEntered = new CountDownLatch(1);
        final CountDownLatch releaseMiddle = new CountDownLatch(1);
        final CountDownLatch indexTwoFailed = new CountDownLatch(1);
        final AtomicBoolean middleCompleted = new AtomicBoolean();
        final QueryDef<Integer, Integer> child = QueryDef.of("child", (context, key) -> {
            if (key == 0) {
                require(indexTwoFailed);
                throw new IllegalArgumentException("zero failed");
            }
            if (key == 1) {
                middleEntered.countDown();
                require(releaseMiddle);
                middleCompleted.set(true);
                return 1;
            }
            require(middleEntered);
            indexTwoFailed.countDown();
            throw new IllegalArgumentException("two failed");
        });
        final QueryDef<String, Integer> root = QueryDef.of("root", (context, key) ->
                context.forkAll(child, List.of(0, 1, 2)).size());

        try (ExecutorService childExecutor = Executors.newFixedThreadPool(3);
             IncrementalQueryEngine engine = IncrementalQueryEngine.builder().executor(childExecutor).build();
             Snapshot snapshot = engine.snapshot();
             ExecutorService callers = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Integer> result = callers.submit(() -> snapshot.get(root, "k"));
            require(middleEntered);
            require(indexTwoFailed);
            releaseMiddle.countDown();
            assertAll(
                    () -> assertThat(failure(result)).isInstanceOf(QueryFailedException.class)
                            .hasRootCauseMessage("zero failed"),
                    () -> assertThat(middleCompleted).isTrue());
        } finally {
            releaseMiddle.countDown();
        }
    }

    @Test
    @DisplayName("parallel children determine parent durability from all dependencies")
    void parallelChildrenLowerParentDurability() {
        final InputDef<Integer, Integer> input = InputDef.of("input");
        final QueryDef<Integer, Integer> child = QueryDef.of(
                "child", (context, key) -> context.input(input, key));
        final QueryDef<String, Integer> mixed = QueryDef.of("mixed", (context, key) ->
                context.forkAll(child, List.of(1, 2)).stream().mapToInt(Integer::intValue).sum());
        final QueryDef<String, Integer> high = QueryDef.of("high", (context, key) ->
                context.forkAll(child, List.of(1, 3)).stream().mapToInt(Integer::intValue).sum());

        try (ExecutorService executor = Executors.newFixedThreadPool(2);
             IncrementalQueryEngine engine = IncrementalQueryEngine.builder().executor(executor).build()) {
            engine.update(writer -> {
                writer.set(input, 1, 1, Durability.HIGH);
                writer.set(input, 2, 2, Durability.LOW);
                writer.set(input, 3, 3, Durability.HIGH);
            });
            try (Snapshot snapshot = engine.snapshot()) {
                assertAll(
                        () -> assertThat(snapshot.get(mixed, "k")).isEqualTo(3),
                        () -> assertThat(snapshot.get(high, "k")).isEqualTo(4));
            }
            assertAll(
                    () -> assertThat(engine.inspect(mixed, "k").durability()).isZero(),
                    () -> assertThat(engine.inspect(high, "k").durability())
                            .isEqualTo(Durability.HIGH.ordinal()));
        }
    }

    @Test
    @DisplayName("parallel child re-entry reports the same fail cycle as inline fan-out")
    void childReenteringParentMatchesInlineCycle() {
        final AtomicReference<QueryDef<String, Integer>> rootRef = new AtomicReference<>();
        final QueryDef<String, Integer> child = QueryDef.of(
                "child", (context, key) -> context.get(rootRef.get(), key));
        final QueryDef<String, Integer> root = QueryDef.of("root", (context, key) ->
                context.forkAll(child, List.of(key)).getFirst());
        rootRef.set(root);

        final QueryCycleException inline;
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot snapshot = engine.snapshot()) {
            inline = org.junit.jupiter.api.Assertions.assertThrows(
                    QueryCycleException.class, () -> snapshot.get(root, "k"));
        }
        try (ExecutorService executor = Executors.newFixedThreadPool(2);
             IncrementalQueryEngine engine = IncrementalQueryEngine.builder().executor(executor).build();
             Snapshot snapshot = engine.snapshot()) {
            final QueryCycleException parallel = org.junit.jupiter.api.Assertions.assertThrows(
                    QueryCycleException.class, () -> snapshot.get(root, "k"));
            assertThat(parallel.cycle().normalized()).isEqualTo(inline.cycle().normalized());
        }
    }

    @Test
    @DisplayName("parallel and inline child replay maps retain equal cycle counts")
    void replayMapsRemainTaskLocalUntilJoin() {
        final AtomicReference<QueryDef<Integer, Integer>> cyclicRef = new AtomicReference<>();
        final AtomicInteger parentReplays = new AtomicInteger();
        final QueryDef<Integer, Integer> cyclic = QueryDef.of(
                "cyclic", (context, key) -> context.get(cyclicRef.get(), key));
        cyclicRef.set(cyclic);
        final QueryDef<Integer, Integer> catcher = QueryDef.of("catcher", (context, key) -> {
            try {
                return context.get(cyclic, 1);
            } catch (final QueryCycleException ignored) {
                return -1;
            }
        });
        final QueryDef<String, List<Integer>> root = QueryDef.of("root", (context, key) -> {
            final List<Integer> values = context.forkAll(catcher, List.of(1, 2));
            try {
                context.get(cyclic, 1);
                throw new AssertionError("parent did not replay the child cycle");
            } catch (final QueryCycleException ignored) {
                parentReplays.incrementAndGet();
            }
            return values;
        });

        final long inlineCycles;
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot snapshot = engine.snapshot()) {
            assertAll(
                    () -> assertThat(snapshot.get(root, "k")).containsExactly(-1, -1),
                    () -> assertThat(parentReplays).hasValue(1));
            inlineCycles = engine.statistics().cycles();
        }
        parentReplays.set(0);
        try (ExecutorService executor = Executors.newFixedThreadPool(2);
             IncrementalQueryEngine engine = IncrementalQueryEngine.builder().executor(executor).build();
             Snapshot snapshot = engine.snapshot()) {
            assertAll(
                    () -> assertThat(snapshot.get(root, "k")).containsExactly(-1, -1),
                    () -> assertThat(parentReplays).hasValue(1),
                    () -> assertThat(engine.statistics().cycles()).isEqualTo(inlineCycles));
        }
    }

    @Test
    @DisplayName("parallel siblings report the cycle from the selected lower-index child")
    void parallelSiblingsReportSelectedParentCycle() {
        final CountDownLatch higherChildFinished = new CountDownLatch(1);
        final AtomicBoolean synchronize = new AtomicBoolean();
        final AtomicInteger events = new AtomicInteger();
        final AtomicReference<QueryCycle> eventCycle = new AtomicReference<>();
        final AtomicReference<QueryDef<String, Integer>> parentReference = new AtomicReference<>();
        final QueryDef<Integer, Integer> child = QueryDef.of("child", (context, key) -> {
            if (synchronize.get() && key == 1) {
                require(higherChildFinished);
            }
            try {
                return context.get(parentReference.get(), "parent");
            } finally {
                if (synchronize.get() && key == 2) {
                    higherChildFinished.countDown();
                }
            }
        });
        final QueryDef<String, Integer> parent = QueryDef.of("parent", (context, key) ->
                context.forkAll(child, List.of(1, 2)).size());
        parentReference.set(parent);
        final IncrementalQueryListener listener = new IncrementalQueryListener() {
            /* Captures the one logical cycle notification. */
            @Override
            @SuppressWarnings("RequireJavadocPresent")
            public void cycle(@NotNull final QueryCycle cycle,
                              @NotNull final CycleStrategy<?, ?> headStrategy) {
                eventCycle.set(cycle);
                events.incrementAndGet();
            }
        };

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().listener(listener).build();
             Snapshot snapshot = engine.snapshot()) {
            assertThatThrownBy(() -> snapshot.get(parent, "parent"))
                    .isInstanceOf(QueryCycleException.class);
            assertAll(
                    () -> assertThat(engine.statistics().cycles()).isEqualTo(1L),
                    () -> assertThat(events).hasValue(1));
        }
        synchronize.set(true);
        events.set(0);
        eventCycle.set(null);
        try (ExecutorService executor = Executors.newFixedThreadPool(2);
             IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
                     .executor(executor)
                     .listener(listener)
                     .build();
             Snapshot snapshot = engine.snapshot()) {
            final QueryCycleException failure = org.junit.jupiter.api.Assertions.assertThrows(
                    QueryCycleException.class, () -> snapshot.get(parent, "parent"));
            assertAll(
                    () -> assertThat(engine.statistics().cycles()).isEqualTo(1L),
                    () -> assertThat(events).hasValue(1),
                    () -> assertThat(eventCycle.get()).isNotNull(),
                    () -> assertThat(eventCycle.get().normalized()).isEqualTo(failure.cycle().normalized()));
        }
    }

    @Test
    @DisplayName("parallel fallback recovery includes every current child hold")
    void parallelFallbackRecoveryIncludesEveryCurrentChildHold() {
        // Both children run concurrently. Key 1 (index 0) enters the cycle only after key 2 (index 1) has handed its
        // claim to the head as a fallback hold: a lower-index cycle signal published first cancels key 2 through its
        // fork token before it can hold, which is the key-order outcome of the batch engine and not this scenario.
        final CyclicBarrier barrier = new CyclicBarrier(2);
        final CountDownLatch keyTwoHeld = new CountDownLatch(1);
        final AtomicInteger childStarts = new AtomicInteger();
        final AtomicInteger fallbackCalls = new AtomicInteger();
        final AtomicReference<QueryDef<String, Integer>> parentReference = new AtomicReference<>();
        final QueryDef<Integer, Integer> child = QueryDef
                .<Integer, Integer>builder("child", (context, key) -> {
                    if (childStarts.incrementAndGet() <= 2) {
                        await(barrier);
                        if (key == 1) {
                            awaitHold(keyTwoHeld);
                        }
                    }
                    return context.get(parentReference.get(), "parent") + key;
                })
                .cycleStrategy(CycleStrategy.fallback((cycle, key, diagnostics) -> {
                    fallbackCalls.incrementAndGet();
                    return -key;
                }))
                .build();
        final QueryDef<String, Integer> parent = QueryDef
                .<String, Integer>builder("parent", (context, key) ->
                        context.forkAll(child, List.of(1, 2)).stream().mapToInt(Integer::intValue).sum())
                .cycleStrategy(CycleStrategy.fallback((cycle, key, diagnostics) -> -1))
                .build();
        parentReference.set(parent);

        try (ExecutorService executor = Executors.newFixedThreadPool(2);
             IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
                     .executor(executor)
                     .scheduleHook((point, key) -> {
                         // Key 2's first claim transition is the hand-over of its claim to the head's fallback hold.
                         if (point == ScheduleHook.Point.RELEASED && key.equals(2)) {
                             keyTwoHeld.countDown();
                         }
                     })
                     .build();
             Snapshot snapshot = engine.snapshot()) {
            assertAll(
                    () -> assertThat(snapshot.get(parent, "parent")).isEqualTo(-1),
                    () -> assertThat(engine.inspect(child, 2).state()).isEqualTo("MEMO"),
                    () -> assertThat(snapshot.get(child, 2)).isEqualTo(-2),
                    () -> assertThat(fallbackCalls).hasValue(2),
                    () -> assertThat(engine.statistics().cycles()).isEqualTo(1L));
        }
    }

    /**
     * Returns one bounded asynchronous query failure.
     *
     * @param future the query result expected to fail
     * @return the non-null query failure
     * @throws Exception if waiting is interrupted or times out
     */
    @NotNull
    private static Throwable failure(@NotNull final Future<?> future) throws Exception {
        try {
            future.get(60L, TimeUnit.SECONDS);
        } catch (final ExecutionException exception) {
            return java.util.Objects.requireNonNull(exception.getCause(), "future cause");
        }
        throw new AssertionError("future completed successfully");
    }

    /**
     * Waits at a two-party child barrier with a bounded timeout.
     *
     * @param barrier the coordination barrier
     */
    private static void await(@NotNull final CyclicBarrier barrier) {
        try {
            barrier.await(60L, TimeUnit.SECONDS);
        } catch (final Exception failure) {
            throw new AssertionError(failure);
        }
    }

    /**
     * Waits inside a child provider until a sibling's fallback hold is installed, with a bounded assertion.
     *
     * @param latch the hold latch
     */
    private static void awaitHold(@NotNull final CountDownLatch latch) {
        try {
            assertThat(latch.await(60L, TimeUnit.SECONDS)).as("key 2 did not hand over a fallback hold").isTrue();
        } catch (final InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new AssertionError(failure);
        }
    }

    /**
     * Awaits one child signal with a bounded assertion.
     *
     * @param latch the signal latch
     */
    private static void require(@NotNull final CountDownLatch latch) {
        try {
            assertThat(latch.await(60L, TimeUnit.SECONDS)).as("child two did not fail").isTrue();
        } catch (final InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new AssertionError(failure);
        }
    }

    @Test
    @DisplayName("fan-out child tasks inherit provider depth")
    void inheritsDepth() {
        final AtomicReference<QueryDef<Integer, Integer>> reference = new AtomicReference<>();
        final QueryDef<Integer, Integer> chain = QueryDef.of("chain", (context, key) ->
                key == 0 ? 0 : context.forkAll(reference.get(), List.of(key - 1)).getFirst());
        reference.set(chain);

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().maxDepth(2).build();
             Snapshot snapshot = engine.snapshot()) {
            assertThatThrownBy(() -> snapshot.get(chain, 2))
                    .isInstanceOf(QueryDepthException.class);
        }
    }
}
