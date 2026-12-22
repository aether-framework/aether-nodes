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

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.InputDef;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryFailedException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.NoSuchElementException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies provider completion, cancellation, failure conversion, budgets and context confinement.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class ProviderContractTest {

    @Test
    @DisplayName("provider result is discarded when its request token is cancelled before publication")
    void discardsResultAfterSelfCancellation() {
        final CancellationSource source = CancellationSource.create();
        final QueryDef<String, Integer> query = QueryDef.of("cancel", (context, key) -> {
            source.cancel();
            return 1;
        });
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot snapshot = engine.snapshot(source.token())) {
            assertThatThrownBy(() -> snapshot.get(query, "k"))
                    .isSameAs(QueryCancelledException.of(CancelReason.REQUESTED));
            assertAll(
                    () -> assertThat(engine.statistics().cancellations()).isEqualTo(1L),
                    () -> assertThat(engine.inspect(query, "k").state()).isEqualTo("EMPTY"));
        }
    }

    @Test
    @DisplayName("plain provider cancellation is replaced only when the snapshot has a reason")
    void handlesPlainCancellationBothWays() {
        final QueryDef<String, Integer> plain = QueryDef.of("plain", (context, key) -> {
            throw CancelledException.shared();
        });
        final CancellationSource source = CancellationSource.create();
        final QueryDef<String, Integer> requested = QueryDef.of("requested", (context, key) -> {
            source.cancel();
            throw CancelledException.shared();
        });
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            try (Snapshot snapshot = engine.snapshot()) {
                assertThatThrownBy(() -> snapshot.get(plain, "k"))
                        .isSameAs(CancelledException.shared());
            }
            try (Snapshot snapshot = engine.snapshot(source.token())) {
                assertThatThrownBy(() -> snapshot.get(requested, "k"))
                        .isSameAs(QueryCancelledException.of(CancelReason.REQUESTED));
            }
        }
    }

    @Test
    @DisplayName("protected query failure survives provider catch code")
    void preservesSwallowedQueryFailure() {
        final QueryDef<String, Integer> child = QueryDef.of("child", (context, key) -> {
            throw new IllegalArgumentException("broken child");
        });
        final QueryDef<String, Integer> parent = QueryDef.of("parent", (context, key) -> {
            try {
                return context.get(child, key);
            } catch (final QueryFailedException ignored) {
                return 7;
            }
        });
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot snapshot = engine.snapshot()) {
            assertThatThrownBy(() -> snapshot.get(parent, "k"))
                    .isInstanceOf(QueryFailedException.class)
                    .hasRootCauseMessage("broken child");
            assertThat(engine.inspect(parent, "k").state()).isEqualTo("EMPTY");
        }
    }

    @Test
    @DisplayName("ordinary failure is not memoized and a later read retries")
    void retriesProviderFailure() {
        final AtomicInteger executions = new AtomicInteger();
        final QueryDef<String, Integer> query = QueryDef.of("flaky", (context, key) -> {
            if (executions.getAndIncrement() == 0) {
                throw new IllegalStateException("first");
            }
            return 2;
        });
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            try (Snapshot snapshot = engine.snapshot()) {
                assertThatThrownBy(() -> snapshot.get(query, "k"))
                        .isInstanceOf(QueryFailedException.class);
            }
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(query, "k")).isEqualTo(2);
            }
            assertThat(executions).hasValue(2);
        }
    }

    @Test
    @DisplayName("error cleanup sweeps root and nested claims")
    void sweepsClaimsAfterError() {
        final AtomicBoolean first = new AtomicBoolean(true);
        final QueryDef<String, Integer> child = QueryDef.of("child", (context, key) -> 3);
        final QueryDef<String, Integer> root = QueryDef.of("root", (context, key) -> {
            final int value = context.get(child, key);
            if (first.getAndSet(false)) {
                throw new OutOfMemoryError("test");
            }
            return value;
        });
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            try (Snapshot snapshot = engine.snapshot()) {
                assertThatThrownBy(() -> snapshot.get(root, "k"))
                        .isInstanceOf(OutOfMemoryError.class)
                        .hasMessage("test");
            }
            assertAll(
                    () -> assertThat(engine.inspect(root, "k").state()).isNotEqualTo("RUNNING"),
                    () -> assertThat(engine.inspect(child, "k").state()).isNotEqualTo("RUNNING"));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(root, "k")).isEqualTo(3);
            }
        }
    }

    @Test
    @DisplayName("null provider result becomes a literal provider failure")
    void rejectsNullResult() {
        final QueryDef<String, Integer> query = QueryDef.of("nuller", (context, key) -> null);
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot snapshot = engine.snapshot()) {
            assertThatThrownBy(() -> snapshot.get(query, "k"))
                    .isInstanceOf(QueryFailedException.class)
                    .hasRootCauseMessage("query \"nuller\" returned null for key k");
        }
    }

    @Test
    @DisplayName("context expires when provider invocation finishes")
    void expiresContext() {
        final AtomicReference<QueryContext> retained = new AtomicReference<>();
        final QueryDef<String, Integer> query = QueryDef.of("retain", (context, key) -> {
            retained.set(context);
            return 1;
        });
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot snapshot = engine.snapshot()) {
            assertThat(snapshot.get(query, "k")).isEqualTo(1);
            assertThatIllegalStateException().isThrownBy(() -> retained.get().revision())
                    .withMessage("this query context belongs to an execution that already finished");
        }
    }

    @Test
    @DisplayName("provider rejects same-engine root re-entry but permits another engine")
    void rejectsSameEngineRootReadFromProvider() {
        final AtomicReference<Snapshot> sameSnapshot = new AtomicReference<>();
        final AtomicReference<Snapshot> otherSnapshot = new AtomicReference<>();
        final QueryDef<String, Integer> child = QueryDef.of("child", (context, key) -> 1);
        final QueryDef<String, Integer> sameRoot = QueryDef.of("sameRoot", (context, key) ->
                sameSnapshot.get().get(child, key));
        final QueryDef<String, Integer> otherRoot = QueryDef.of("otherRoot", (context, key) ->
                otherSnapshot.get().get(child, key));
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             IncrementalQueryEngine otherEngine = IncrementalQueryEngine.builder().build();
             Snapshot snapshot = engine.snapshot();
             Snapshot other = otherEngine.snapshot()) {
            sameSnapshot.set(snapshot);
            otherSnapshot.set(other);
            assertAll(
                    () -> assertThatThrownBy(() -> snapshot.get(sameRoot, "k"))
                            .isInstanceOf(QueryFailedException.class)
                            .hasRootCauseInstanceOf(IllegalStateException.class)
                            .hasRootCauseMessage(
                                    "a query provider or input loader of this incremental engine is running "
                                            + "on this thread; providers read through QueryContext.get and "
                                            + "loaders must not call the engine"),
                    () -> assertThat(snapshot.get(otherRoot, "k")).isEqualTo(1));
        }
    }

    @Test
    @DisplayName("concurrent root reads on one snapshot complete independently")
    void servesConcurrentRootReads() throws InterruptedException {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicReference<Throwable> firstFailure = new AtomicReference<>();
        final AtomicReference<Integer> firstResult = new AtomicReference<>();
        final QueryDef<String, Integer> blocking = QueryDef.of("blocking", (context, key) -> {
            entered.countDown();
            await(release);
            return 7;
        });
        final QueryDef<String, Integer> immediate = QueryDef.of("immediate", (context, key) -> 3);
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot snapshot = engine.snapshot()) {
            final Thread first = Thread.ofVirtual().unstarted(() -> {
                try {
                    firstResult.set(snapshot.get(blocking, "first"));
                } catch (final Throwable failure) {
                    firstFailure.set(failure);
                }
            });
            try {
                first.start();
                assertThat(entered.await(60L, TimeUnit.SECONDS)).as("first root did not start").isTrue();
                assertThat(snapshot.get(immediate, "second")).isEqualTo(3);
            } finally {
                release.countDown();
                first.join(Duration.ofSeconds(60));
            }
            assertAll(
                    () -> assertThat(first.isAlive()).as("first root did not finish").isFalse(),
                    () -> assertThat(firstFailure.get()).isNull(),
                    () -> assertThat(firstResult.get()).isEqualTo(7));
        }
    }

    @Test
    @DisplayName("structural keys preserve record array identity and floating-point equality")
    void preservesStructuralKeySemantics() {
        final AtomicInteger arrayExecutions = new AtomicInteger();
        final AtomicInteger doubleExecutions = new AtomicInteger();
        final QueryDef<ArrayKey, Integer> arrays = QueryDef.of(
                "arrays", (context, key) -> arrayExecutions.incrementAndGet());
        final QueryDef<DoubleKey, Integer> doubles = QueryDef.of(
                "doubles", (context, key) -> doubleExecutions.incrementAndGet());
        final int[] shared = {1};

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot snapshot = engine.snapshot()) {
            snapshot.get(arrays, new ArrayKey(new int[]{1}));
            snapshot.get(arrays, new ArrayKey(new int[]{1}));
            snapshot.get(arrays, new ArrayKey(shared));
            snapshot.get(arrays, new ArrayKey(shared));
            snapshot.get(doubles, new DoubleKey(0.0));
            snapshot.get(doubles, new DoubleKey(-0.0));
            snapshot.get(doubles, new DoubleKey(Double.NaN));
            snapshot.get(doubles, new DoubleKey(Double.longBitsToDouble(0x7ff8_0000_0000_0001L)));

            assertAll(
                    () -> assertThat(arrayExecutions).hasValue(3),
                    () -> assertThat(doubleExecutions).hasValue(3));
        }
    }

    @Test
    @DisplayName("loader-backed input loads once and a throwing loader is attributed to its reading provider")
    void loadsLoaderBackedInput() {
        final AtomicInteger loads = new AtomicInteger();
        final InputDef<String, Integer> input = InputDef.<String, Integer>builder("loaded")
                .loader(key -> loads.incrementAndGet()).build();
        final QueryDef<String, Integer> query = QueryDef.of("query", (context, key) -> context.input(input, key));
        final UnsupportedOperationException failure = new UnsupportedOperationException("disk");
        final InputDef<String, Integer> throwingInput = InputDef.<String, Integer>builder("throwingInput")
                .loader(key -> {
                    throw failure;
                }).build();
        final QueryDef<String, Integer> throwing = QueryDef.of(
                "throwing", (context, key) -> context.input(throwingInput, key));
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot snapshot = engine.snapshot()) {
            assertAll(
                    () -> assertThat(snapshot.inputOrNull(input, "k")).isEqualTo(1),
                    () -> assertThat(snapshot.get(query, "k")).isEqualTo(1),
                    () -> assertThat(loads).hasValue(1),
                    () -> assertThatThrownBy(() -> snapshot.get(throwing, "k"))
                            .isInstanceOfSatisfying(QueryFailedException.class, failed -> assertAll(
                                    () -> assertThat(failed.getCause()).isSameAs(failure),
                                    () -> assertThat(failed.frames())
                                            .extracting(frame -> frame.description())
                                            .containsExactly("throwing(k)"))));
        }
    }


    @Test
    @DisplayName("provider observes snapshot revision and absent required input becomes provider failure")
    void exposesRevisionAndConvertsAbsence() {
        final InputDef<String, Integer> input = InputDef.of("number");
        final QueryDef<String, Long> revision = QueryDef.of("revision", (context, key) -> context.revision());
        final QueryDef<String, Integer> required = QueryDef.of("required", (context, key) ->
                context.input(input, key));
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> writer.set(input, "other", 1));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(revision, "k")).isEqualTo(snapshot.revision());
                assertThatThrownBy(() -> snapshot.get(required, "missing"))
                        .isInstanceOf(QueryFailedException.class)
                        .hasRootCauseInstanceOf(NoSuchElementException.class)
                        .hasRootCauseMessage("no value for input \"number\" and key missing");
            }
        }
    }

    @Test
    @DisplayName("per-execution accumulator and dependency budgets are exact")
    void enforcesExecutionBudgets() {
        final int overflow = 1_048_577;
        final Accumulator<Integer> accumulator = Accumulator.of("values");
        final InputDef<String, Integer> input = InputDef.of("input");
        final QueryDef<String, Integer> tooManyValues = QueryDef.of("values", (context, key) -> {
            for (int index = 0; index < overflow; index++) {
                context.accumulate(accumulator, 1);
            }
            return 1;
        });
        final QueryDef<String, Integer> tooManyDependencies = QueryDef.of("dependencies", (context, key) -> {
            int sum = 0;
            for (int index = 0; index < overflow; index++) {
                final Integer value = context.inputOrNull(input, key);
                sum += value == null ? 0 : value;
            }
            return sum;
        });
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            try (Snapshot snapshot = engine.snapshot()) {
                assertAll(
                        () -> assertThatThrownBy(() -> snapshot.get(tooManyValues, "k"))
                                .isInstanceOf(QueryFailedException.class)
                                .hasRootCauseMessage("query \"values\" accumulated more than 1048576 values"),
                        () -> assertThatThrownBy(() -> snapshot.get(tooManyDependencies, "k"))
                                .isInstanceOf(QueryFailedException.class)
                                .hasRootCauseMessage(
                                        "query \"dependencies\" recorded more than 1048576 dependencies"));
            }
        }
    }

    /**
     * Awaits a worker release with the class-wide concurrency bound.
     *
     * @param latch the release latch
     */
    private static void await(@NotNull final CountDownLatch latch) {
        try {
            if (!latch.await(60L, TimeUnit.SECONDS)) {
                throw new AssertionError("worker latch timed out");
            }
        } catch (final InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new AssertionError(failure);
        }
    }

    /**
     * Uses Java record array-identity equality for a component.
     *
     * @param values the identity-compared array component
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ArrayRecordComponent") // The test deliberately verifies array identity in record equality.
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
}
