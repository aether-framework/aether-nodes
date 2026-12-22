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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies query listener ordering, arguments, zero-listener cost and disabling.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class QueryListenerTest {

    /**
     * Timeout for listener callback coordination and result collection.
     */
    private static final long TIMEOUT_SECONDS = 60L;

    @Test
    @DisplayName("successful execution reports a bounded frame and elapsed time after publication")
    void reportsSuccessfulExecution() {
        final RecordingListener listener = new RecordingListener();
        final QueryDef<Integer, Integer> query = QueryDef.of("q", (context, key) -> key);
        final QueryEvaluator evaluator = QueryEvaluator.builder().listener(listener).build();

        evaluator.get(query, 1);

        assertAll(
                () -> assertThat(listener.events).containsExactly("executed:q(1)"),
                () -> assertThat(listener.lastNanos).isNotNegative(),
                () -> assertThat(evaluator.statistics().liveMemos()).isOne());
    }

    @Test
    @DisplayName("failure and cycle callbacks receive original values")
    void reportsFailuresAndCycles() {
        final RecordingListener listener = new RecordingListener();
        final IllegalArgumentException providerFailure = new IllegalArgumentException("broken");
        final QueryDef<Integer, Integer> failing = QueryDef.of("failing", (context, key) -> {
            throw providerFailure;
        });
        final AtomicReference<QueryDef<Integer, Integer>> reference = new AtomicReference<>();
        final QueryDef<Integer, Integer> cyclic = QueryDef.of("cyclic", (context, key) ->
                context.get(reference.get(), key));
        reference.set(cyclic);
        final QueryEvaluator evaluator = QueryEvaluator.builder().listener(listener).build();

        assertAll(
                () -> assertThatThrownBy(() -> evaluator.get(failing, 1))
                        .isInstanceOf(QueryFailedException.class),
                () -> assertThatThrownBy(() -> evaluator.get(cyclic, 2))
                        .isInstanceOf(QueryCycleException.class),
                () -> assertThat(listener.events).containsExactly(
                        "failed:failing(1):IllegalArgumentException",
                        "cycle:cyclic(2):Fail",
                        "failed:cyclic(2):QueryCycleException"));
    }

    @Test
    @DisplayName("fixpoint listeners report one cycle and each converged memo in publication order")
    void reportsConvergedFixpointMemos() {
        final RecordingListener listener = new RecordingListener();
        final AtomicReference<QueryDef<String, Set<String>>> reference = new AtomicReference<>();
        final QueryDef<String, Set<String>> query = QueryDef
                .<String, Set<String>>builder("reach", (context, node) -> {
                    final TreeSet<String> result = new TreeSet<>();
                    result.add(node);
                    final List<String> successors = switch (node) {
                        case "a" -> List.of("b");
                        case "b" -> List.of("c");
                        case "c" -> List.of("a", "d");
                        default -> List.of();
                    };
                    for (final String successor : successors) {
                        result.addAll(context.get(reference.get(), successor));
                    }
                    return Collections.unmodifiableSortedSet(result);
                })
                .cycleStrategy(CycleStrategy.fixpoint(key -> Set.of(), QueryListenerTest::union))
                .build();
        reference.set(query);
        final QueryEvaluator evaluator = QueryEvaluator.builder().listener(listener).build();

        evaluator.get(query, "a");

        assertThat(listener.events).containsExactly(
                "cycle:reach(a):Fixpoint",
                "executed:reach(d)",
                "executed:reach(c)",
                "executed:reach(b)",
                "executed:reach(a)");
    }

    @Test
    @DisplayName("fallback recovery reports a cycle but no executed or failed callback")
    void recoveredFallbackSuppressesExecutionAndFailureEvents() {
        final RecordingListener listener = new RecordingListener();
        final AtomicReference<QueryDef<Integer, Integer>> reference = new AtomicReference<>();
        final QueryDef<Integer, Integer> query = QueryDef
                .<Integer, Integer>builder("fallback", (context, key) ->
                        context.get(reference.get(), key))
                .cycleStrategy(CycleStrategy.fallback((cycle, key, diagnostics) -> 7))
                .build();
        reference.set(query);
        final QueryEvaluator evaluator = QueryEvaluator.builder().listener(listener).build();

        assertAll(
                () -> assertThat(evaluator.get(query, 1)).isEqualTo(7),
                () -> assertThat(listener.events).containsExactly("cycle:fallback(1):Fallback"));
    }

    @Test
    @DisplayName("nested fixpoint loops report creation but not their later merge")
    void reportsDemotedHeadStrategy() {
        final RecordingListener listener = new RecordingListener();
        final AtomicReference<QueryDef<Integer, Set<String>>> aRef = new AtomicReference<>();
        final AtomicReference<QueryDef<Integer, Set<String>>> bRef = new AtomicReference<>();
        final QueryDef<Integer, Set<String>> a = QueryDef
                .<Integer, Set<String>>builder("A", (context, key) -> {
                    final TreeSet<String> result = new TreeSet<>(context.get(bRef.get(), key));
                    result.add("a");
                    return Collections.unmodifiableSortedSet(result);
                })
                .cycleStrategy(new CycleStrategy.Fixpoint<>(
                        key -> Set.of(), QueryListenerTest::union, 11))
                .build();
        final QueryDef<Integer, Set<String>> b = QueryDef
                .<Integer, Set<String>>builder("B", (context, key) -> {
                    final TreeSet<String> result = new TreeSet<>(context.get(bRef.get(), key));
                    result.add("b");
                    result.addAll(context.get(aRef.get(), key));
                    return Collections.unmodifiableSortedSet(result);
                })
                .cycleStrategy(new CycleStrategy.Fixpoint<>(
                        key -> Set.of(), QueryListenerTest::union, 12))
                .build();
        aRef.set(a);
        bRef.set(b);
        final LimitRecordingListener strategyListener = new LimitRecordingListener();
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .listener(listener)
                .listener(strategyListener)
                .build();

        evaluator.get(a, 0);

        assertAll(
                () -> assertThat(listener.events).filteredOn(event -> event.startsWith("cycle:"))
                        .containsExactly("cycle:B(0):Fixpoint", "cycle:A(0):Fixpoint"),
                () -> assertThat(strategyListener.limits).containsExactly(12, 11));
    }

    @Test
    @DisplayName("a listener throwing from cycle is disabled while fixpoint convergence continues")
    void throwingCycleListenerDoesNotAbortFixpoint() {
        final FailingCycleListener listener = new FailingCycleListener();
        final AtomicReference<QueryDef<Integer, Integer>> reference = new AtomicReference<>();
        final QueryDef<Integer, Integer> query = QueryDef
                .<Integer, Integer>builder("q", (context, key) -> context.get(reference.get(), key))
                .cycleStrategy(CycleStrategy.fixpoint(key -> 7, (assumed, computed) -> computed))
                .build();
        reference.set(query);
        final QueryEvaluator evaluator = QueryEvaluator.builder().listener(listener).build();

        assertAll(
                () -> assertThat(evaluator.get(query, 0)).isEqualTo(7),
                () -> assertThat(listener.calls).hasValue(1));
    }

    @Test
    @DisplayName("a cycle listener can inspect statistics while a fixpoint loop is established")
    void cycleListenerCanInspectStatistics() {
        final AtomicReference<QueryEvaluator> evaluatorRef = new AtomicReference<>();
        final StatisticsCycleListener listener = new StatisticsCycleListener(evaluatorRef);
        final AtomicReference<QueryDef<Integer, Integer>> queryRef = new AtomicReference<>();
        final QueryDef<Integer, Integer> query = QueryDef
                .<Integer, Integer>builder("q", (context, key) -> context.get(queryRef.get(), key))
                .cycleStrategy(CycleStrategy.fixpoint(key -> 7, (assumed, computed) -> computed))
                .build();
        queryRef.set(query);
        final QueryEvaluator evaluator = QueryEvaluator.builder().listener(listener).build();
        evaluatorRef.set(evaluator);

        assertAll(
                () -> assertThat(evaluator.get(query, 0)).isEqualTo(7),
                () -> assertThat(listener.observed).hasValueSatisfying(statistics ->
                        assertThat(statistics.cycles()).isOne()));
    }

    @Test
    @DisplayName("no listener avoids description allocation")
    void noListenerAvoidsDescriptions() {
        final AtomicInteger descriptions = new AtomicInteger();
        final QueryDef<Integer, Integer> query = QueryDef
                .<Integer, Integer>builder("q", (context, key) -> key)
                .describe(key -> {
                    descriptions.incrementAndGet();
                    return "described";
                })
                .build();

        assertAll(
                () -> assertThat(QueryEvaluator.create().get(query, 1)).isOne(),
                () -> assertThat(descriptions).hasValue(0));
    }

    @Test
    @DisplayName("throwing listener is disabled while later listeners continue")
    void throwingListenerIsDisabled() {
        final AtomicInteger throwingCalls = new AtomicInteger();
        final QueryListener throwing = new FailingExecutedListener(throwingCalls);
        final RecordingListener recording = new RecordingListener();
        final QueryDef<Integer, Integer> query = QueryDef.of("q", (context, key) -> key);
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .listener(throwing)
                .listener(recording)
                .build();

        evaluator.get(query, 1);
        evaluator.get(query, 2);

        assertAll(
                () -> assertThat(throwingCalls).hasValue(1),
                () -> assertThat(recording.events).containsExactly("executed:q(1)", "executed:q(2)"),
                () -> assertThat(evaluator.statistics().liveMemos()).isEqualTo(2));
    }

    @Test
    @DisplayName("a listener throwing in eight concurrent callbacks remains disabled afterwards")
    void concurrentFailureDisablesListener() throws Exception {
        final CyclicBarrier callbacks = new CyclicBarrier(8);
        final AtomicInteger calls = new AtomicInteger();
        final QueryListener listener = new BarrierFailingListener(callbacks, calls);
        final QueryDef<Integer, Integer> query = QueryDef.of("q", (context, key) -> key);
        final QueryEvaluator evaluator = QueryEvaluator.builder().listener(listener).build();

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final List<Future<Integer>> results = new ArrayList<>();
            for (int key = 0; key < 8; key++) {
                final int submittedKey = key;
                results.add(executor.submit(() -> evaluator.get(query, submittedKey)));
            }
            for (int key = 0; key < results.size(); key++) {
                assertThat(results.get(key).get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo(key);
            }
        }
        assertThat(evaluator.get(query, 8)).isEqualTo(8);

        assertAll(
                () -> assertThat(calls).hasValue(8),
                () -> assertThat(evaluator.statistics().liveMemos()).isEqualTo(9));
    }

    @Test
    @DisplayName("a virtual-machine listener failure propagates after the successful memo remains published")
    void virtualMachineErrorPreservesPublishedMemo() {
        final ListenerVirtualMachineError failure = new ListenerVirtualMachineError();
        final QueryListener listener = new VirtualMachineErrorListener(failure);
        final QueryDef<Integer, Integer> query = QueryDef.of("q", (context, key) -> key);
        final QueryEvaluator evaluator = QueryEvaluator.builder().listener(listener).build();

        assertAll(
                () -> assertThatThrownBy(() -> evaluator.get(query, 1)).isSameAs(failure),
                () -> assertThat(evaluator.get(query, 1)).isOne(),
                () -> assertThat(evaluator.statistics().executions()).isOne(),
                () -> assertThat(evaluator.statistics().liveMemos()).isOne());
    }

    /**
     * Returns an immutable sorted union for listener fixpoint scenarios.
     *
     * @param left the first set
     * @param right the second set
     * @return the immutable sorted union
     */
    @NotNull
    private static Set<String> union(@NotNull final Set<String> left, @NotNull final Set<String> right) {
        final TreeSet<String> result = new TreeSet<>(left);
        result.addAll(right);
        return Collections.unmodifiableSortedSet(result);
    }

    /**
     * Reads evaluator statistics from the cycle callback to exercise callback lock freedom.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class StatisticsCycleListener implements QueryListener {

        /**
         * Evaluator published after construction and before any callback.
         */
        @NotNull
        private final AtomicReference<QueryEvaluator> evaluator;

        /**
         * Statistics observed from the cycle callback.
         */
        @NotNull
        private final AtomicReference<QueryStatistics> observed = new AtomicReference<>();

        /**
         * Creates a listener backed by the evaluator publication reference.
         *
         * @param evaluator the evaluator reference populated before execution
         */
        private StatisticsCycleListener(@NotNull final AtomicReference<QueryEvaluator> evaluator) {
            this.evaluator = evaluator;
        }

        /**
         * Captures statistics while the fixpoint loop is being established.
         *
         * @param cycle the detected cycle
         * @param strategy the loop owner's strategy
         */
        @Override
        public void cycle(@NotNull final QueryCycle cycle,
                          @NotNull final CycleStrategy<?, ?> strategy) {
            this.observed.set(this.evaluator.get().statistics());
        }
    }

    /**
     * Records each fixpoint strategy limit observed for a newly connected head.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class LimitRecordingListener implements QueryListener {

        /**
         * Observed limits in callback order.
         */
        @NotNull
        private final List<Integer> limits = new ArrayList<>();

        /**
         * Creates one empty recorder.
         */
        private LimitRecordingListener() {
        }

        /**
         * Records the fixpoint strategy's configured limit.
         *
         * @param cycle the detected cycle
         * @param strategy the newly connected head's strategy
         */
        @Override
        public void cycle(@NotNull final QueryCycle cycle,
                          @NotNull final CycleStrategy<?, ?> strategy) {
            this.limits.add(((CycleStrategy.Fixpoint<?, ?>) strategy).maxIterations());
        }
    }

    /**
     * Counts and rejects the first cycle callback so disablement can be observed.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FailingCycleListener implements QueryListener {

        /**
         * Callback count.
         */
        @NotNull
        private final AtomicInteger calls = new AtomicInteger();

        /**
         * Creates one failing listener.
         */
        private FailingCycleListener() {
        }

        /**
         * Counts and rejects one cycle callback.
         *
         * @param cycle the detected cycle
         * @param strategy the head strategy
         */
        @Override
        public void cycle(@NotNull final QueryCycle cycle,
                          @NotNull final CycleStrategy<?, ?> strategy) {
            this.calls.incrementAndGet();
            throw new IllegalStateException("listener failed");
        }
    }

    /**
     * Counts and fails every successful-execution callback.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FailingExecutedListener implements QueryListener {

        /**
         * Shared callback count.
         */
        @NotNull
        private final AtomicInteger calls;

        /**
         * Creates one failing listener.
         *
         * @param calls the callback count
         */
        private FailingExecutedListener(@NotNull final AtomicInteger calls) {
            this.calls = calls;
        }

        /**
         * Counts and rejects one callback.
         *
         * @param frame the completed frame
         * @param nanos the measured duration
         */
        @Override
        public void executed(@NotNull final QueryFrame frame, final long nanos) {
            this.calls.incrementAndGet();
            throw new IllegalStateException("listener failed");
        }
    }

    /**
     * Rendezvouses concurrent callbacks before failing each one.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class BarrierFailingListener implements QueryListener {

        /**
         * Callback rendezvous.
         */
        @NotNull
        private final CyclicBarrier callbacks;

        /**
         * Shared callback count.
         */
        @NotNull
        private final AtomicInteger calls;

        /**
         * Creates one barrier-backed failing listener.
         *
         * @param callbacks the callback rendezvous
         * @param calls the callback count
         */
        private BarrierFailingListener(@NotNull final CyclicBarrier callbacks,
                                       @NotNull final AtomicInteger calls) {
            this.callbacks = callbacks;
            this.calls = calls;
        }

        /**
         * Meets the callback barrier and fails.
         *
         * @param frame the completed frame
         * @param nanos the measured duration
         */
        @Override
        public void executed(@NotNull final QueryFrame frame, final long nanos) {
            this.calls.incrementAndGet();
            try {
                this.callbacks.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (final Exception failure) {
                throw new AssertionError(failure);
            }
            throw new IllegalStateException("listener failed");
        }
    }

    /**
     * Throws one fixed virtual-machine error from successful-execution callbacks.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class VirtualMachineErrorListener implements QueryListener {

        /**
         * Fixed callback failure.
         */
        @NotNull
        private final ListenerVirtualMachineError failure;

        /**
         * Creates one terminal listener.
         *
         * @param failure the fixed failure
         */
        private VirtualMachineErrorListener(@NotNull final ListenerVirtualMachineError failure) {
            this.failure = failure;
        }

        /**
         * Raises the terminal listener failure after memo publication.
         *
         * @param frame the completed frame
         * @param nanos the measured duration
         */
        @Override
        public void executed(@NotNull final QueryFrame frame, final long nanos) {
            throw this.failure;
        }
    }

    /**
     * Supplies a deterministic virtual-machine listener failure.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ListenerVirtualMachineError extends VirtualMachineError {

        /**
         * Serialization identity for the test failure.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Creates one listener failure.
         */
        private ListenerVirtualMachineError() {
            super("listener failed");
        }
    }

    /**
     * Records concise callback values in invocation order.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RecordingListener implements QueryListener {

        /**
         * Ordered callback descriptions.
         */
        @NotNull
        private final List<String> events = new ArrayList<>();

        /**
         * Last measured elapsed time.
         */
        private long lastNanos;

        /**
         * Creates one empty recorder.
         */
        private RecordingListener() {
        }

        /**
         * Records one successful execution.
         *
         * @param frame the completed frame
         * @param nanos the measured duration
         */
        @Override
        public void executed(@NotNull final QueryFrame frame, final long nanos) {
            this.events.add("executed:" + frame.description());
            this.lastNanos = nanos;
        }

        /**
         * Records one detected cycle and strategy kind.
         *
         * @param cycle the detected cycle
         * @param headStrategy the head strategy
         */
        @Override
        public void cycle(@NotNull final QueryCycle cycle,
                          @NotNull final CycleStrategy<?, ?> headStrategy) {
            this.events.add("cycle:" + cycle.head().description() + ":"
                    + headStrategy.getClass().getSimpleName());
        }

        /**
         * Records one failed frame and original failure kind.
         *
         * @param frame the failed frame
         * @param failure the original failure
         */
        @Override
        public void failed(@NotNull final QueryFrame frame, @NotNull final Throwable failure) {
            this.events.add("failed:" + frame.description() + ":" + failure.getClass().getSimpleName());
        }
    }
}
