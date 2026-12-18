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

package de.splatgames.aether.nodes.pipeline.query;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.pipeline.query.engine.FixpointLoop;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies cross-thread publication of an execution frame's lazy description.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExecutionFrameTest {

    /**
     * Timeout for deterministic worker coordination.
     */
    private static final long TIMEOUT_SECONDS = 10L;

    @Test
    @DisplayName("concurrent description calls return the same winning frame instance")
    void descriptionIsPublishedAtomically() throws Exception {
        final CyclicBarrier barrier = new CyclicBarrier(2);
        final AtomicInteger descriptions = new AtomicInteger();
        final QueryDef<Integer, Integer> query = QueryDef
                .<Integer, Integer>builder("q", (context, key) -> key)
                .describe(key -> {
                    descriptions.incrementAndGet();
                    await(barrier);
                    return "q(" + key + ")";
                })
                .build();
        final QueryTask task = new QueryTask(null, Cancellation.NONE, 0);
        final ExecutionFrame frame = new ExecutionFrame(
                QueryEvaluator.create(), task, new Slot(query, 1), query, 1, 0);

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<QueryFrame> first = executor.submit(frame::description);
            final Future<QueryFrame> second = executor.submit(frame::description);
            final QueryFrame firstResult = first.get();
            final QueryFrame secondResult = second.get();

            assertAll(
                    () -> assertThat(firstResult).isSameAs(secondResult),
                    () -> assertThat(firstResult.description()).isEqualTo("q(1)"),
                    () -> assertThat(descriptions).hasValue(2));
        }
    }

    @Test
    @DisplayName("position combines inherited depth with the task-local frame index")
    void positionUsesGlobalTaskDepth() {
        final QueryTask task = new QueryTask(null, Cancellation.NONE, 5);
        final QueryDef<Integer, Integer> query = QueryDef.of("q", (context, key) -> key);
        final ExecutionFrame frame = new ExecutionFrame(
                QueryEvaluator.create(), task, new Slot(query, 1), query, 1, 3);

        assertThat(frame.position()).isEqualTo(8);
    }

    @Test
    @DisplayName("racing loop and fallback registry installation return one winning identity")
    void lazyCycleStateIsPublishedAtomically() throws Exception {
        final CyclicBarrier barrier = new CyclicBarrier(2);
        final QueryDef<Integer, Integer> query = QueryDef.of("q", (context, key) -> key);
        final QueryTask task = new QueryTask(null, Cancellation.NONE, 0);
        final ExecutionFrame frame = new ExecutionFrame(
                QueryEvaluator.create(), task, new Slot(query, 1), query, 1, 0);
        final FixpointLoop firstLoop = loop(frame, query, 0);
        final FixpointLoop secondLoop = loop(frame, query, 1);

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<FixpointLoop> first = executor.submit(() -> {
                await(barrier);
                return frame.installLoop(firstLoop);
            });
            final Future<FixpointLoop> second = executor.submit(() -> {
                await(barrier);
                return frame.installLoop(secondLoop);
            });
            final Future<ConcurrentLinkedQueue<Slot>> firstQueue = executor.submit(frame::fallbackSlots);
            final Future<ConcurrentLinkedQueue<Slot>> secondQueue = executor.submit(frame::fallbackSlots);

            final FixpointLoop firstResult = first.get();
            final FixpointLoop secondResult = second.get();
            assertAll(
                    () -> assertThat(firstResult).isSameAs(secondResult),
                    () -> assertThat(frame.loop()).isSameAs(firstResult),
                    () -> assertThat(firstQueue.get()).isSameAs(secondQueue.get()),
                    () -> assertThat(frame.existingFallbackSlots()).isSameAs(firstQueue.get()));
        }
    }

    @Test
    @DisplayName("iteration reset clears dependencies accumulations and the diagnostic collector")
    void resetForIterationDropsTransientBuffers() {
        final QueryDef<Integer, Integer> query = QueryDef.of("q", (context, key) -> key);
        final QueryTask task = new QueryTask(null, Cancellation.NONE, 0);
        final ExecutionFrame frame = new ExecutionFrame(
                QueryEvaluator.create(), task, new Slot(query, 1), query, 1, 0);
        frame.activate();
        frame.addDependency(new Slot(query, 2));
        frame.accumulate(Accumulator.of("trace"), "value");
        frame.diagnostics();

        frame.resetForIteration();

        assertAll(
                () -> assertThat(frame.dependencies()).isEmpty(),
                () -> assertThat(frame.tags()).isNull(),
                () -> assertThat(frame.accumulatedValues()).isNull(),
                () -> assertThat(frame.allocatedDiagnostics()).isNull());
    }

    /**
     * Creates a fixpoint-loop candidate for one head.
     *
     * @param owner the candidate owner
     * @param query the owner's query definition
     * @param initial the distinct initial value
     * @return the fresh loop candidate
     */
    @NotNull
    private static FixpointLoop loop(@NotNull final ExecutionFrame owner,
                                     @NotNull final QueryDef<Integer, Integer> query,
                                     final int initial) {
        final QueryCycle cycle = new QueryCycle(List.of(new QueryFrame(query, 1, "q(1)")));
        final CycleStrategy.Fixpoint<Object, Object> strategy =
                new CycleStrategy.Fixpoint<>(key -> 0, (assumed, computed) -> computed, 3);
        return new FixpointLoop(owner, strategy, cycle, initial);
    }

    /**
     * Meets a two-party barrier or fails the test task.
     *
     * @param barrier the deterministic rendezvous
     */
    private static void await(@NotNull final CyclicBarrier barrier) {
        try {
            barrier.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (final Exception failure) {
            throw new AssertionError(failure);
        }
    }
}
