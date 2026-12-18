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

import de.splatgames.aether.nodes.control.BudgetDimension;
import de.splatgames.aether.nodes.control.BudgetExceededException;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.report.FatalDiagnosticException;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies memoization, failures, cancellation, builder validation and the single-root claim.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class QueryEvaluatorTest {

    @Test
    @DisplayName("memoized Fibonacci executes one provider per distinct key")
    void memoizesRecursiveGraph() {
        final AtomicInteger executions = new AtomicInteger();
        final AtomicReference<QueryDef<Integer, Integer>> reference = new AtomicReference<>();
        final QueryDef<Integer, Integer> fibonacci = QueryDef.of("fib", (context, key) -> {
            executions.incrementAndGet();
            return key < 2
                    ? key
                    : context.get(reference.get(), key - 1) + context.get(reference.get(), key - 2);
        });
        reference.set(fibonacci);
        final QueryEvaluator evaluator = QueryEvaluator.create();

        final int first = evaluator.get(fibonacci, 30);
        final int second = evaluator.get(fibonacci, 30);

        assertAll(
                () -> assertThat(first).isEqualTo(832_040),
                () -> assertThat(second).isEqualTo(832_040),
                () -> assertThat(executions).hasValue(31),
                () -> assertThat(evaluator.statistics().executions()).isEqualTo(31),
                () -> assertThat(evaluator.statistics().liveMemos()).isEqualTo(31),
                () -> assertThat(evaluator.statistics().memoHits()).isGreaterThan(1));
    }

    @Test
    @DisplayName("provider failures are wrapped, retain causes and retry instead of memoizing")
    void providerFailureRetries() {
        final AtomicInteger calls = new AtomicInteger();
        final IllegalArgumentException cause = new IllegalArgumentException("broken");
        final QueryDef<Integer, Integer> query = QueryDef.of("failing", (context, key) -> {
            calls.incrementAndGet();
            throw cause;
        });
        final QueryEvaluator evaluator = QueryEvaluator.create();

        assertAll(
                () -> assertThatThrownBy(() -> evaluator.get(query, 7))
                        .isInstanceOf(QueryFailedException.class)
                        .hasCause(cause)
                        .hasMessage("query failing(7) threw java.lang.IllegalArgumentException: broken"),
                () -> assertThatThrownBy(() -> evaluator.get(query, 7))
                        .isInstanceOf(QueryFailedException.class),
                () -> assertThat(calls).hasValue(2),
                () -> assertThat(evaluator.statistics().executions()).isEqualTo(2),
                () -> assertThat(evaluator.statistics().liveMemos()).isZero());
    }

    @Test
    @DisplayName("null provider results synthesize a non-null failure cause and leave the slot empty")
    void nullProviderResultFails() {
        final QueryDef<Integer, Integer> query = QueryDef.of("nulling", (context, key) -> null);
        final QueryEvaluator evaluator = QueryEvaluator.create();

        assertThatThrownBy(() -> evaluator.get(query, 3))
                .isInstanceOfSatisfying(QueryFailedException.class, failure -> assertAll(
                        () -> assertThat(failure.getCause()).isInstanceOf(NullPointerException.class),
                        () -> assertThat(failure.getCause())
                                .hasMessage("query \"nulling\" returned null for key 3"),
                        () -> assertThat(failure.failedFrame().description()).isEqualTo("nulling(3)")));
        assertThat(evaluator.statistics().liveMemos()).isZero();
    }

    @Test
    @DisplayName("fatal diagnostic and budget signals propagate unchanged")
    void controlFailuresPropagateUnchanged() {
        final AtomicReference<FatalDiagnosticException> fatal = new AtomicReference<>();
        final QueryDef<Integer, Integer> fatalQuery = QueryDef.of("fatal", (context, key) -> {
            final FatalDiagnosticException failure = context.diagnostics()
                    .fatal(Diagnostic.error(Span.of(0, 0, 0), "fatal"));
            fatal.set(failure);
            throw failure;
        });
        final BudgetExceededException budget =
                new BudgetExceededException(BudgetDimension.STEPS, 2, "query");
        final QueryDef<Integer, Integer> budgetQuery = QueryDef.of("budget", (context, key) -> {
            throw budget;
        });
        final QueryEvaluator evaluator = QueryEvaluator.create();

        assertAll(
                () -> assertThatThrownBy(() -> evaluator.get(fatalQuery, 1)).isSameAs(fatal.get()),
                () -> assertThatThrownBy(() -> evaluator.get(budgetQuery, 1)).isSameAs(budget),
                () -> assertThat(evaluator.statistics().liveMemos()).isZero());
    }

    @Test
    @DisplayName("cancellation before execution and after provider return never publishes a memo")
    void cancellationDiscardsWork() {
        final ToggleCancellation initiallyCancelled = new ToggleCancellation(true);
        final AtomicInteger untouched = new AtomicInteger();
        final QueryDef<Integer, Integer> first = QueryDef.of("first", (context, key) -> {
            untouched.incrementAndGet();
            return key;
        });
        final QueryEvaluator cancelledEvaluator = QueryEvaluator.builder()
                .cancellation(initiallyCancelled)
                .build();
        final ToggleCancellation during = new ToggleCancellation(false);
        final QueryDef<Integer, Integer> second = QueryDef.of("second", (context, key) -> {
            during.cancel();
            return key;
        });
        final QueryEvaluator duringEvaluator = QueryEvaluator.builder().cancellation(during).build();

        assertAll(
                () -> assertThatThrownBy(() -> cancelledEvaluator.get(first, 1))
                        .isSameAs(CancelledException.shared()),
                () -> assertThat(untouched).hasValue(0),
                () -> assertThatThrownBy(() -> duringEvaluator.get(second, 1))
                        .isSameAs(CancelledException.shared()),
                () -> assertThat(duringEvaluator.statistics().cancellations()).isOne(),
                () -> assertThat(duringEvaluator.statistics().liveMemos()).isZero());
    }

    @Test
    @DisplayName("a second root fetch of another key completes while the first is blocked")
    void concurrentRootFetchesComplete() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final QueryDef<Integer, Integer> query = QueryDef.of("blocking", (context, key) -> {
            if (key == 1) {
                entered.countDown();
                await(release);
            }
            return key;
        });
        final QueryEvaluator evaluator = QueryEvaluator.create();
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Integer> first = executor.submit(() -> evaluator.get(query, 1));
            entered.await();

            assertThat(evaluator.get(query, 2)).isEqualTo(2);
            release.countDown();
            assertThat(first.get()).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("array keys, invalid limits, duplicate inputs and null builder arguments are rejected")
    void builderValidation() {
        final InputDef<Object, String> input = InputDef.of("source");
        final QueryEvaluator.Builder builder = QueryEvaluator.builder().input(input, "key", "first");
        final QueryDef<Object, Object> query = QueryDef.of("q", (context, key) -> key);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> QueryEvaluator.create().get(query, new int[]{1}))
                        .withMessageContaining("int[]"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> QueryEvaluator.builder().input(input, new String[]{"x"}, "value"))
                        .withMessageContaining("java.lang.String[]"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> builder.input(input, "key", "second"))
                        .withMessage("input \"source\" already has a value for key key"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> QueryEvaluator.builder().maxDepth(0))
                        .withMessage("maxDepth must be between 1 and 100000: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> QueryEvaluator.builder().maxDepth(100_001))
                        .withMessage("maxDepth must be between 1 and 100000: 100001"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> QueryEvaluator.builder().waitPollNanos(0L))
                        .withMessage("waitPollNanos must be positive: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> QueryEvaluator.builder().maxYields(-1))
                        .withMessage("maxYields must be between 0 and 1000000: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> QueryEvaluator.builder().maxYields(1_000_001))
                        .withMessage("maxYields must be between 0 and 1000000: 1000001"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> QueryEvaluator.builder().scheduleHook(null))
                        .withMessage("hook"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> QueryEvaluator.builder().cancellation(null))
                        .withMessage("cancellation"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> QueryEvaluator.builder().diagnosticPolicy(null))
                        .withMessage("policy"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> QueryEvaluator.builder().executor(null))
                        .withMessage("executor"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> QueryEvaluator.builder().listener(null))
                        .withMessage("listener"));
    }

    @Test
    @DisplayName("input seed duplicate checks use a membership index instead of scanning prior seeds")
    void inputSeedsAvoidQuadraticDuplicateScans() {
        final AtomicInteger comparisons = new AtomicInteger();
        final InputDef<ComparisonKey, String> input = InputDef.of("source");
        final QueryEvaluator.Builder builder = QueryEvaluator.builder();

        for (int index = 0; index < 100; index++) {
            builder.input(input, new ComparisonKey(index, comparisons), "value");
        }

        assertThat(comparisons).hasValue(0);
    }

    @Test
    @DisplayName("reusable builders produce independent evaluators and bounded displays")
    void builderIsReusable() {
        final InputDef<String, String> input = InputDef.of("source");
        final QueryEvaluator.Builder builder = QueryEvaluator.builder().input(input, "a", "one");
        final QueryEvaluator first = builder.build();
        builder.input(input, "b", "two");
        final QueryEvaluator second = builder.build();

        assertAll(
                () -> assertThat(first.inputOrNull(input, "a")).isEqualTo("one"),
                () -> assertThat(first.inputOrNull(input, "b")).isNull(),
                () -> assertThat(second.inputOrNull(input, "b")).isEqualTo("two"),
                () -> assertThat(QueryEvaluator.create().toString())
                        .isEqualTo("QueryEvaluator[definitions=0, memos=0]"));
    }


    @Test
    @DisplayName("a provider cannot swallow a cycle signal and publish a replacement value")
    void swallowedCycleSignalIsRethrown() {
        final AtomicReference<QueryDef<Integer, Integer>> reference = new AtomicReference<>();
        final QueryDef<Integer, Integer> query = QueryDef.of("swallow", (context, key) -> {
            try {
                return context.get(reference.get(), key);
            } catch (final RuntimeException ignored) {
                return 42;
            }
        });
        reference.set(query);
        final QueryEvaluator evaluator = QueryEvaluator.create();

        assertAll(
                () -> assertThatThrownBy(() -> evaluator.get(query, 1))
                        .isInstanceOf(QueryCycleException.class),
                () -> assertThat(evaluator.statistics().liveMemos()).isZero(),
                () -> assertThat(evaluator.statistics().cycles()).isOne());
    }

    @Test
    @DisplayName("a caller outside a cycle may recover and publish its ordinary result")
    void callerOutsideCycleMayRecover() {
        final AtomicReference<QueryDef<Integer, Integer>> firstReference = new AtomicReference<>();
        final AtomicReference<QueryDef<Integer, Integer>> secondReference = new AtomicReference<>();
        final Accumulator<String> accumulator = Accumulator.of("recovery");
        final QueryDef<Integer, Integer> first = QueryDef.of("first", (context, key) ->
                context.get(secondReference.get(), key));
        final QueryDef<Integer, Integer> second = QueryDef.of("second", (context, key) ->
                context.get(firstReference.get(), key));
        firstReference.set(first);
        secondReference.set(second);
        final QueryDef<Integer, Integer> caller = QueryDef.of("caller", (context, key) -> {
            context.accumulate(accumulator, "caller");
            try {
                return context.get(first, key);
            } catch (final QueryCycleException ignored) {
                return 42;
            }
        });
        final QueryEvaluator evaluator = QueryEvaluator.create();

        assertAll(
                () -> assertThat(evaluator.get(caller, 1)).isEqualTo(42),
                () -> assertThat(evaluator.get(caller, 1)).isEqualTo(42),
                () -> assertThat(evaluator.accumulated(caller, 1, accumulator)).containsExactly("caller"),
                () -> assertThat(evaluator.statistics().executions()).isEqualTo(3),
                () -> assertThat(evaluator.statistics().cycles()).isOne(),
                () -> assertThat(evaluator.statistics().liveMemos()).isOne());
    }

    @Test
    @DisplayName("a provider cannot swallow a child provider failure and publish a replacement value")
    void swallowedProviderFailureSignalIsRethrown() {
        final QueryDef<Integer, Integer> leaf = QueryDef.of("leaf", (context, key) -> {
            throw new IllegalArgumentException("broken");
        });
        final QueryDef<Integer, Integer> middle = QueryDef.of("middle", (context, key) -> {
            try {
                return context.get(leaf, key);
            } catch (final QueryFailedException ignored) {
                return -1;
            }
        });
        final QueryEvaluator evaluator = QueryEvaluator.create();

        assertAll(
                () -> assertThatThrownBy(() -> evaluator.get(middle, 1))
                        .isInstanceOf(QueryFailedException.class),
                () -> assertThat(evaluator.statistics().liveMemos()).isZero());
    }

    @Test
    @DisplayName("a provider cannot swallow a child fan-out failure and publish a replacement value")
    void swallowedFanOutFailureSignalIsRethrown() {
        final QueryDef<Integer, Integer> leaf = QueryDef.of("leaf", (context, key) -> {
            throw new IllegalArgumentException("broken");
        });
        final QueryDef<Integer, Integer> middle = QueryDef.of("middle", (context, key) -> {
            try {
                return context.forkAll(leaf, List.of(key)).getFirst();
            } catch (final QueryFailedException ignored) {
                return -1;
            }
        });
        final QueryEvaluator evaluator = QueryEvaluator.create();

        assertAll(
                () -> assertThatThrownBy(() -> evaluator.get(middle, 1))
                        .isInstanceOf(QueryFailedException.class),
                () -> assertThat(evaluator.statistics().liveMemos()).isZero());
    }

    @Test
    @DisplayName("a provider cannot swallow a child depth signal and publish a replacement value")
    void swallowedDepthSignalIsRethrown() {
        final QueryDef<Integer, Integer> leaf = QueryDef.of("leaf", (context, key) -> key);
        final QueryDef<Integer, Integer> middle = QueryDef.of("middle", (context, key) -> {
            try {
                return context.get(leaf, key);
            } catch (final QueryDepthException ignored) {
                return -1;
            }
        });
        final QueryEvaluator evaluator = QueryEvaluator.builder().maxDepth(1).build();

        assertAll(
                () -> assertThatThrownBy(() -> evaluator.get(middle, 1))
                        .isInstanceOf(QueryDepthException.class),
                () -> assertThat(evaluator.statistics().liveMemos()).isZero());
    }

    @Test
    @DisplayName("a description failure during cycle reporting reverts the claimed slot")
    void descriptionFailureRevertsSlot() {
        final AtomicInteger calls = new AtomicInteger();
        final IllegalStateException descriptionFailure = new IllegalStateException("broken description");
        final AtomicReference<QueryDef<Integer, Integer>> reference = new AtomicReference<>();
        final QueryDef<Integer, Integer> query = QueryDef
                .<Integer, Integer>builder("broken", (context, key) -> {
                    calls.incrementAndGet();
                    return context.get(reference.get(), key);
                })
                .describe(key -> {
                    throw descriptionFailure;
                })
                .build();
        reference.set(query);
        final QueryEvaluator evaluator = QueryEvaluator.create();

        assertAll(
                () -> assertThatThrownBy(() -> evaluator.get(query, 1)).isSameAs(descriptionFailure),
                () -> assertThatThrownBy(() -> evaluator.get(query, 1)).isSameAs(descriptionFailure),
                () -> assertThat(calls).hasValue(2),
                () -> assertThat(evaluator.statistics().liveMemos()).isZero());
    }

    @Test
    @DisplayName("stack overflow propagates unchanged and leaves the claimed slot empty")
    void stackOverflowRevertsSlot() {
        final QueryDef<Integer, Integer> query = QueryDef.of("overflow", (context, key) -> overflow(key));
        final QueryEvaluator evaluator = QueryEvaluator.create();

        assertAll(
                () -> assertThatThrownBy(() -> evaluator.get(query, 1))
                        .isInstanceOf(StackOverflowError.class),
                () -> assertThatThrownBy(() -> evaluator.get(query, 1))
                        .isInstanceOf(StackOverflowError.class),
                () -> assertThat(evaluator.statistics().executions()).isEqualTo(2),
                () -> assertThat(evaluator.statistics().liveMemos()).isZero());
    }

    @Test
    @DisplayName("record key equality controls memo identity for arrays and floating-point values")
    void recordKeySemanticsDriveMemoization() {
        final AtomicInteger arrayCalls = new AtomicInteger();
        final QueryDef<ArrayKey, Integer> arrays = QueryDef.of("arrays", (context, key) -> {
            arrayCalls.incrementAndGet();
            return key.values().length;
        });
        final AtomicInteger doubleCalls = new AtomicInteger();
        final QueryDef<DoubleKey, Integer> doubles = QueryDef.of("doubles", (context, key) -> {
            doubleCalls.incrementAndGet();
            return 1;
        });
        final QueryEvaluator evaluator = QueryEvaluator.create();
        final int[] shared = {1};

        evaluator.get(arrays, new ArrayKey(new int[]{1}));
        evaluator.get(arrays, new ArrayKey(new int[]{1}));
        evaluator.get(arrays, new ArrayKey(shared));
        evaluator.get(arrays, new ArrayKey(shared));
        evaluator.get(doubles, new DoubleKey(0.0));
        evaluator.get(doubles, new DoubleKey(-0.0));
        evaluator.get(doubles, new DoubleKey(Double.NaN));
        evaluator.get(doubles, new DoubleKey(Double.NaN));

        assertAll(
                () -> assertThat(arrayCalls).hasValue(3),
                () -> assertThat(doubleCalls).hasValue(3));
    }

    /**
     * Waits without sleeping and converts interruption into an assertion failure.
     *
     * @param latch the release latch
     */
    private static void await(@NotNull final CountDownLatch latch) {
        try {
            latch.await();
        } catch (final InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new AssertionError(failure);
        }
    }

    /**
     * Recurses deliberately until the Java stack is exhausted.
     *
     * @param value the changing value that prevents a constant result
     * @return no value because recursion does not terminate
     */
    @SuppressWarnings("InfiniteRecursion")
    private static int overflow(final int value) {
        return value + overflow(value + 1);
    }

    /**
     * Uses Java record array-identity equality for a component.
     *
     * @param values the identity-compared array component
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ArrayKey(@NotNull int[] values) {
    }

    /**
     * Uses record floating-point equality for signed zero and NaN.
     *
     * @param value the floating-point component
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record DoubleKey(double value) {
    }

    /**
     * Counts equality checks used by builder duplicate detection.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ComparisonKey {

        /**
         * Distinct hash and equality component.
         */
        private final int identifier;

        /**
         * Shared counter incremented by every equality comparison.
         */
        @NotNull
        private final AtomicInteger comparisons;

        /**
         * Creates one key with a distinct structural identity.
         *
         * @param identifier the distinct value
         * @param comparisons the counter shared by this test's keys
         * @throws NullPointerException if {@code comparisons} is {@code null}
         */
        private ComparisonKey(final int identifier, @NotNull final AtomicInteger comparisons) {
            this.identifier = identifier;
            this.comparisons = java.util.Objects.requireNonNull(comparisons, "comparisons");
        }

        /**
         * Counts and compares structural keys.
         *
         * @param object the possible matching key
         * @return {@code true} when the identifiers match
         */
        @Override
        public boolean equals(@Nullable final Object object) {
            this.comparisons.incrementAndGet();
            return object instanceof ComparisonKey other && this.identifier == other.identifier;
        }

        /**
         * Returns a distinct hash for each test identifier.
         *
         * @return the identifier hash
         */
        @Override
        public int hashCode() {
            return this.identifier;
        }
    }

    /**
     * Supplies deterministic mutable cancellation state to one test.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ToggleCancellation implements Cancellation {

        /**
         * Current cancellation state.
         */
        @NotNull
        private final AtomicBoolean cancelled;

        /**
         * Creates one token in the requested state.
         *
         * @param cancelled the initial state
         */
        private ToggleCancellation(final boolean cancelled) {
            this.cancelled = new AtomicBoolean(cancelled);
        }

        /**
         * Requests cancellation.
         */
        private void cancel() {
            this.cancelled.set(true);
        }

        /**
         * Returns the current deterministic state.
         *
         * @return whether cancellation was requested
         */
        @Override
        public boolean isCancelled() {
            return this.cancelled.get();
        }
    }
}
