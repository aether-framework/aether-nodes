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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies helping task-group fan-out semantics and child-task ancestry.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ForkAllTest {

    /**
     * Provider levels of the fan-out tree, root included.
     */
    private static final int TREE_LEVELS = 4;

    /**
     * First leaf of the eight-way fan-out tree: {@code 1 + 8 + 64} inner nodes precede it.
     */
    private static final int FIRST_LEAF = 73;

    /**
     * Watchdog for every pooled root evaluation.
     */
    private static final long TIMEOUT_SECONDS = 10L;

    @Test
    @DisplayName("forkAll preserves key order in results and recorded dependencies")
    void preservesKeyOrder() {
        final Accumulator<Integer> values = Accumulator.of("values");
        final QueryDef<Integer, Integer> child = QueryDef.of("child", (context, key) -> {
            context.accumulate(values, key);
            return key * 10;
        });
        final QueryDef<Integer, Integer> parent = QueryDef.of("parent", (context, key) -> {
            final List<Integer> results = context.forkAll(child, List.of(3, 1, 2));
            return results.get(0) + results.get(1) + results.get(2);
        });
        final QueryEvaluator evaluator = QueryEvaluator.create();

        assertAll(
                () -> assertThat(evaluator.get(parent, 0)).isEqualTo(60),
                () -> assertThat(evaluator.accumulated(parent, 0, values)).containsExactly(3, 1, 2));
    }

    @Test
    @DisplayName("empty fan-out creates no children and duplicate keys execute once")
    void emptyAndDuplicateKeys() {
        final AtomicInteger calls = new AtomicInteger();
        final QueryDef<Integer, Integer> child = QueryDef.of("child", (context, key) -> {
            calls.incrementAndGet();
            return key;
        });
        final QueryDef<Integer, Integer> empty = QueryDef.of("empty", (context, key) ->
                context.forkAll(child, List.of()).size());
        final QueryDef<Integer, Integer> duplicate = QueryDef.of("duplicate", (context, key) -> {
            final List<Integer> values = context.forkAll(child, List.of(key, key));
            return values.get(0) + values.get(1);
        });
        final QueryEvaluator evaluator = QueryEvaluator.create();

        assertAll(
                () -> assertThat(evaluator.get(empty, 1)).isZero(),
                () -> assertThat(calls).hasValue(0),
                () -> assertThat(evaluator.get(duplicate, 2)).isEqualTo(4),
                () -> assertThat(calls).hasValue(1));
    }

    @Test
    @DisplayName("child failure wins by index and later siblings observe cancellation")
    void childFailureCancelsLaterSiblings() {
        final AtomicInteger calls = new AtomicInteger();
        final IllegalArgumentException failure = new IllegalArgumentException("child one");
        final QueryDef<Integer, Integer> child = QueryDef.of("child", (context, key) -> {
            calls.incrementAndGet();
            if (key == 1) {
                throw failure;
            }
            return key;
        });
        final QueryDef<Integer, Integer> parent = QueryDef.of("parent", (context, key) ->
                context.forkAll(child, List.of(0, 1, 2)).size());

        assertAll(
                () -> assertThatThrownBy(() -> QueryEvaluator.create().get(parent, 0))
                        .isInstanceOf(QueryFailedException.class)
                        .hasCause(failure),
                () -> assertThat(calls).hasValue(2));
    }

    @Test
    @DisplayName("child re-entry into an ancestor slot reports a query cycle")
    void childDetectsAncestorCycle() {
        final AtomicReference<QueryDef<Integer, Integer>> reference = new AtomicReference<>();
        final QueryDef<Integer, Integer> query = QueryDef.of("cycle", (context, key) ->
                context.forkAll(reference.get(), List.of(key)).getFirst());
        reference.set(query);

        assertThatThrownBy(() -> QueryEvaluator.create().get(query, 1))
                .isInstanceOf(QueryCycleException.class)
                .hasMessageContaining("cycle detected while cycle(1)");
    }

    @Test
    @DisplayName("child tasks inherit parent depth and cannot restart the nesting budget")
    void childInheritsDepth() {
        final AtomicReference<QueryDef<Integer, Integer>> chainReference = new AtomicReference<>();
        final QueryDef<Integer, Integer> chain = QueryDef.of("chain", (context, key) ->
                key == 0 ? 0 : context.get(chainReference.get(), key - 1));
        chainReference.set(chain);
        final QueryDef<Integer, Integer> fan = QueryDef.of("fan", (context, key) ->
                context.forkAll(chain, List.of(2)).getFirst());
        final QueryDef<Integer, Integer> root = QueryDef.of("root", (context, key) -> context.get(fan, key));
        final QueryEvaluator evaluator = QueryEvaluator.builder().maxDepth(4).build();

        assertThatThrownBy(() -> evaluator.get(root, 1))
                .isInstanceOfSatisfying(QueryDepthException.class, failure -> assertAll(
                        () -> assertThat(failure.limit()).isEqualTo(4),
                        () -> assertThat(failure.frames()).hasSize(4)));
    }

    @Test
    @DisplayName("a dropping executor submits every child and the joining thread runs them")
    void droppingExecutorFallsBackToJoiningThread() {
        final AtomicInteger submissions = new AtomicInteger();
        final QueryDef<Integer, Integer> child = QueryDef.of("child", (context, key) -> key);
        final QueryDef<Integer, Integer> parent = QueryDef.of("parent", (context, key) ->
                context.forkAll(child, List.of(1, 2)).size());
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .executor(command -> submissions.incrementAndGet())
                .build();

        assertAll(
                () -> assertThat(evaluator.get(parent, 0)).isEqualTo(2),
                () -> assertThat(submissions).hasValue(2));
    }

    @Test
    @DisplayName("a rejecting executor submits every child and the joining thread runs them")
    void rejectingExecutorFallsBackToJoiningThread() {
        final AtomicInteger submissions = new AtomicInteger();
        final QueryDef<Integer, Integer> child = QueryDef.of("child", (context, key) -> key);
        final QueryDef<Integer, Integer> parent = QueryDef.of("parent", (context, key) -> {
            final List<Integer> values = context.forkAll(child, List.of(1, 2));
            return values.get(0) + values.get(1);
        });
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .executor(command -> {
                    submissions.incrementAndGet();
                    throw new RejectedExecutionException("rejected for test");
                })
                .build();

        assertAll(
                () -> assertThat(evaluator.get(parent, 0)).isEqualTo(3),
                () -> assertThat(submissions).hasValue(2));
    }

    @Test
    @DisplayName("a helping join nests at most one provider per query level on any thread")
    void helpingNestsNoDeeperThanQueryDepth() throws Exception {
        final int expected = QueryEvaluator.create().get(fanOutTree(new NestingProbe()), 0);

        final NestingProbe dropped = new NestingProbe();
        final QueryEvaluator dropping = QueryEvaluator.builder().executor(command -> { }).build();
        assertAll(
                () -> assertThat(dropping.get(fanOutTree(dropped), 0)).isEqualTo(expected),
                () -> assertThat(dropped.deepest).hasValue(TREE_LEVELS));

        for (final int threads : new int[]{1, 4}) {
            final NestingProbe pooled = new NestingProbe();
            try (ExecutorService children = Executors.newFixedThreadPool(threads);
                 ExecutorService root = Executors.newSingleThreadExecutor()) {
                final QueryEvaluator evaluator = QueryEvaluator.builder().executor(children).build();
                final Future<Integer> value = root.submit(() -> evaluator.get(fanOutTree(pooled), 0));
                assertAll(
                        () -> assertThat(value.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo(expected),
                        () -> assertThat(pooled.deepest.get()).isBetween(1, TREE_LEVELS));
            }
        }
    }

    @Test
    @DisplayName("successful joins propagate observed fixpoint heads while failed joins leave the parent unmarked")
    void propagatesObservedHeadOnlyAfterSuccessfulJoin() {
        final ForkFixture successful = forkFixture();
        final QueryDef<Integer, Integer> successfulChild = QueryDef.of(
                "successfulChild", (context, key) -> context.get(successful.headDefinition(), 0));

        final List<Integer> values = successful.evaluator().forkAll(
                successful.parent(), successfulChild, List.of(0));

        assertAll(
                () -> assertThat(values).containsExactly(0),
                () -> assertThat(successful.parent().dependsOn).isSameAs(successful.head()));

        final ForkFixture failed = forkFixture();
        final IllegalArgumentException cause = new IllegalArgumentException("child failed");
        final QueryDef<Integer, Integer> failingChild = QueryDef.of("failingChild", (context, key) -> {
            if (key == 1) {
                throw cause;
            }
            return context.get(failed.headDefinition(), 0);
        });

        assertThatThrownBy(() -> failed.evaluator().forkAll(
                failed.parent(), failingChild, List.of(0, 1)))
                .isInstanceOf(QueryFailedException.class)
                .hasCause(cause);
        assertThat(failed.parent().dependsOn).isNull();
    }

    @Test
    @DisplayName("forkAll rejects null lists, null elements and array keys before starting children")
    void validatesKeys() {
        final QueryDef<Object, Object> child = QueryDef.of("child", (context, key) -> key);
        final QueryDef<Integer, Integer> nullList = QueryDef.of("nullList", (context, key) -> {
            context.forkAll(child, null);
            return key;
        });
        final QueryDef<Integer, Integer> nullElement = QueryDef.of("nullElement", (context, key) -> {
            context.forkAll(child, java.util.Arrays.asList("ok", null));
            return key;
        });
        final QueryDef<Integer, Integer> array = QueryDef.of("array", (context, key) -> {
            context.forkAll(child, List.of(new int[]{1}));
            return key;
        });

        assertAll(
                () -> assertThatThrownBy(() -> QueryEvaluator.create().get(nullList, 1))
                        .isInstanceOf(QueryFailedException.class)
                        .hasCauseInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> QueryEvaluator.create().get(nullElement, 1))
                        .isInstanceOf(QueryFailedException.class)
                        .rootCause()
                        .isInstanceOf(NullPointerException.class)
                        .hasMessage("key 1 of forkAll is null"),
                () -> assertThatThrownBy(() -> QueryEvaluator.create().get(array, 1))
                        .isInstanceOf(QueryFailedException.class)
                        .rootCause()
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("int[]"));
    }

    /**
     * Creates a complete eight-way fan-out tree of {@link #TREE_LEVELS} provider levels whose providers report their
     * per-thread nesting to {@code probe}.
     *
     * <p>Node {@code n} forks nodes {@code 8n + 1} through {@code 8n + 8}; nodes from {@link #FIRST_LEAF} on are
     * leaves. Every node is distinct, so each fan-out runs fresh children that a helping join may execute on its own
     * thread.
     *
     * @param probe the nesting probe updated by every provider
     * @return a fresh definition, distinct per call
     */
    @NotNull
    private static QueryDef<Integer, Integer> fanOutTree(@NotNull final NestingProbe probe) {
        final AtomicReference<QueryDef<Integer, Integer>> reference = new AtomicReference<>();
        final QueryDef<Integer, Integer> tree = QueryDef.of("tree", (context, key) -> {
            final int[] nesting = probe.nesting.get();
            nesting[0]++;
            probe.deepest.accumulateAndGet(nesting[0], Math::max);
            try {
                if (key >= FIRST_LEAF) {
                    return key;
                }
                final List<Integer> keys = new ArrayList<>();
                for (int child = 1; child <= 8; child++) {
                    keys.add((8 * key) + child);
                }
                int sum = key;
                for (final int value : context.forkAll(reference.get(), keys)) {
                    sum = (sum * 31) + value;
                }
                return sum;
            } finally {
                nesting[0]--;
            }
        });
        reference.set(tree);
        return tree;
    }

    /**
     * Records how many providers are nested on each thread and the deepest nesting any thread reached.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NestingProbe {

        /**
         * Providers currently active on the calling thread.
         */
        @NotNull
        private final ThreadLocal<int[]> nesting = ThreadLocal.withInitial(() -> new int[1]);

        /**
         * Deepest per-thread provider nesting observed.
         */
        @NotNull
        private final AtomicInteger deepest = new AtomicInteger();
    }

    /**
     * Creates an active fixpoint head and its immediately nested joining frame.
     *
     * @return the fresh hand-built fork fixture
     */
    @NotNull
    @SuppressWarnings("unchecked") // The helper creates a matching Integer fixpoint definition.
    private static ForkFixture forkFixture() {
        final QueryEvaluator evaluator = QueryEvaluator.create();
        final QueryTask task = new QueryTask(null, Cancellation.NONE, 0);
        final AtomicReference<Slot> capturedSlot = new AtomicReference<>();
        final QueryDef<Integer, Integer> headDefinition = QueryDef
                .<Integer, Integer>builder("head", (context, key) -> {
                    capturedSlot.compareAndSet(null, ((ExecutionFrame) context).slot);
                    return key;
                })
                .cycleStrategy(CycleStrategy.fixpoint(key -> 0, (assumed, computed) -> computed))
                .build();
        evaluator.get(headDefinition, 0);
        final Slot headSlot = capturedSlot.get();
        final ExecutionFrame head = new ExecutionFrame(
                evaluator, task, headSlot, headDefinition, 0, 0);
        task.push(head);
        head.activate();
        final FixpointLoop loop = new FixpointLoop(
                head,
                (CycleStrategy.Fixpoint<Object, Object>) head.definition.cycleStrategy(),
                new QueryCycle(List.of(head.description())),
                0);
        head.installLoop(loop);
        headSlot.state(new Running(task, head));

        final QueryDef<Integer, Integer> parentDefinition = QueryDef.of(
                "parent", (context, key) -> key);
        final ExecutionFrame parent = new ExecutionFrame(
                evaluator,
                task,
                new Slot(parentDefinition, 0),
                parentDefinition,
                0,
                1);
        task.push(parent);
        parent.activate();
        return new ForkFixture(evaluator, head, parent, headDefinition);
    }

    /**
     * Groups the active frames and definition needed for observed-head propagation tests.
     *
     * @param evaluator the fresh evaluator
     * @param head the active fixpoint head
     * @param parent the joining frame immediately above the head
     * @param headDefinition the definition read by child tasks
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ForkFixture(@NotNull QueryEvaluator evaluator,
                               @NotNull ExecutionFrame head,
                               @NotNull ExecutionFrame parent,
                               @NotNull QueryDef<Integer, Integer> headDefinition) {
    }
}
