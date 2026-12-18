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

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.CancellationSource;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies fixpoint convergence, nested-head ownership, limits and recovery interactions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CycleStrategyFixpointTest {

    @Test
    @DisplayName("oscillation executes exactly the configured limit and never memoizes failure")
    void oscillationStopsAtIterationLimit() {
        final AtomicInteger invocations = new AtomicInteger();
        final AtomicReference<QueryDef<Integer, Integer>> reference = new AtomicReference<>();
        final QueryDef<Integer, Integer> query = QueryDef
                .<Integer, Integer>builder("q", (context, key) -> {
                    invocations.incrementAndGet();
                    return 1 - context.get(reference.get(), key);
                })
                .cycleStrategy(CycleStrategy.fixpoint(key -> 0, (assumed, computed) -> computed))
                .build();
        reference.set(query);
        final QueryEvaluator evaluator = QueryEvaluator.create();

        assertThatThrownBy(() -> evaluator.get(query, 0))
                .isInstanceOfSatisfying(QueryCycleException.class, exception -> assertAll(
                        () -> assertThat(exception.iterationLimitExceeded()).isTrue(),
                        () -> assertThat(exception.cycle().frames()).extracting(QueryFrame::description)
                                .containsExactly("q(0)"),
                        () -> assertThat(exception.getMessage()).isEqualTo("""
                                fixpoint iteration did not converge after 200 iterations
                                cycle detected while q(0)
                                  which again requires q(0)""")));
        assertAll(
                () -> assertThat(invocations).hasValue(200),
                () -> assertThat(evaluator.statistics().liveMemos()).isZero());

        assertThatThrownBy(() -> evaluator.get(query, 0))
                .isInstanceOf(QueryCycleException.class);
        assertThat(invocations).hasValue(400);
    }

    @Test
    @DisplayName("an explicit one-iteration limit fails after one owner execution")
    void explicitOneIterationLimit() {
        final AtomicInteger invocations = new AtomicInteger();
        final AtomicReference<QueryDef<Integer, Integer>> reference = new AtomicReference<>();
        final QueryDef<Integer, Integer> query = QueryDef
                .<Integer, Integer>builder("q", (context, key) -> {
                    invocations.incrementAndGet();
                    return context.get(reference.get(), key) + 1;
                })
                .cycleStrategy(new CycleStrategy.Fixpoint<>(
                        key -> 0, (assumed, computed) -> computed, 1))
                .build();
        reference.set(query);

        assertThatThrownBy(() -> QueryEvaluator.create().get(query, 0))
                .isInstanceOfSatisfying(QueryCycleException.class, exception ->
                        assertThat(exception.iterationLimitExceeded()).isTrue());
        assertThat(invocations).hasValue(1);
    }

    @Test
    @DisplayName("widening converges against the iterated assumption and publishes the provider value")
    void wideningPublishesComputedValue() {
        final AtomicInteger invocations = new AtomicInteger();
        final AtomicReference<QueryDef<Integer, Integer>> reference = new AtomicReference<>();
        final QueryDef<Integer, Integer> query = QueryDef
                .<Integer, Integer>builder("widen", (context, key) -> {
                    invocations.incrementAndGet();
                    final int value = context.get(reference.get(), key);
                    return value >= 100 ? 100 : value + 1;
                })
                .cycleStrategy(CycleStrategy.fixpoint(
                        key -> 0,
                        (assumed, computed) -> computed <= assumed ? assumed : Integer.MAX_VALUE))
                .build();
        reference.set(query);

        final int value = QueryEvaluator.create().get(query, 0);

        assertAll(
                () -> assertThat(value).isEqualTo(100),
                () -> assertThat(invocations).hasValue(2));
    }

    @Test
    @DisplayName("noBackdate does not disable fixpoint convergence")
    void noBackdateStillConverges() {
        final AtomicInteger invocations = new AtomicInteger();
        final AtomicReference<QueryDef<Integer, Integer>> reference = new AtomicReference<>();
        final QueryDef<Integer, Integer> query = QueryDef
                .<Integer, Integer>builder("q", (context, key) -> {
                    invocations.incrementAndGet();
                    return context.get(reference.get(), key);
                })
                .cycleStrategy(CycleStrategy.fixpoint(key -> 7, (assumed, computed) -> computed))
                .noBackdate()
                .build();
        reference.set(query);

        assertAll(
                () -> assertThat(QueryEvaluator.create().get(query, 0)).isEqualTo(7),
                () -> assertThat(invocations).hasValue(1));
    }

    @Test
    @DisplayName("three-cycle reachability converges identically from every cycle entry")
    void threeCycleConvergesFromDifferentEntries() {
        verifyReachabilityEntry("a", Map.of("a", 2, "b", 2, "c", 2, "d", 1));
        verifyReachabilityEntry("b", Map.of("a", 2, "b", 2, "c", 2, "d", 1));
    }

    @Test
    @DisplayName("nested heads are demoted into one outer convergence loop")
    void nestedHeadsConvergeTogether() {
        final NestedFixture fromA = nestedFixture(false);
        final Set<String> aValue = fromA.evaluator().get(fromA.a(), 0);
        assertAll(
                () -> assertThat(aValue).containsExactly("a", "b", "c"),
                () -> assertThat(fromA.evaluator().get(fromA.b(), 0)).containsExactly("a", "b", "c"),
                () -> assertThat(fromA.evaluator().get(fromA.c(), 0)).containsExactly("a", "b", "c"),
                () -> assertThat(fromA.aCalls()).hasValue(3),
                () -> assertThat(fromA.bCalls()).hasValue(3),
                () -> assertThat(fromA.cCalls()).hasValue(3));

        final NestedFixture fromB = nestedFixture(false);
        final Set<String> bValue = fromB.evaluator().get(fromB.b(), 0);
        assertAll(
                () -> assertThat(bValue).containsExactly("a", "b", "c"),
                () -> assertThat(fromB.aCalls()).hasValue(2),
                () -> assertThat(fromB.bCalls()).hasValue(2),
                () -> assertThat(fromB.cCalls()).hasValue(2));
    }

    @Test
    @DisplayName("a locally iterated inner head carries its seed when demoted")
    void demotedHeadCarriesLocalSeed() {
        final NestedFixture fixture = nestedFixture(true);

        final Set<String> value = fixture.evaluator().get(fixture.a(), 0);

        assertAll(
                () -> assertThat(value).containsExactly("a", "b", "c"),
                () -> assertThat(fixture.aCalls()).hasValue(3),
                () -> assertThat(fixture.bCalls()).hasValue(4),
                () -> assertThat(fixture.cCalls()).hasValue(3));
    }

    @Test
    @DisplayName("initial and iterate nulls or failures become head-attributed query failures")
    void callbackFailuresAreAttributedToHead() {
        final IllegalArgumentException initialCause = new IllegalArgumentException("initial failed");
        final AtomicReference<QueryDef<Integer, Integer>> throwingRef = new AtomicReference<>();
        final QueryDef<Integer, Integer> throwing = QueryDef
                .<Integer, Integer>builder("throwing", (context, key) ->
                        context.get(throwingRef.get(), key))
                .cycleStrategy(CycleStrategy.fixpoint(key -> {
                    throw initialCause;
                }, (assumed, computed) -> computed))
                .build();
        throwingRef.set(throwing);

        final AtomicReference<QueryDef<Integer, Integer>> nullInitialRef = new AtomicReference<>();
        final QueryDef<Integer, Integer> nullInitial = QueryDef
                .<Integer, Integer>builder("nullInitial", (context, key) ->
                        context.get(nullInitialRef.get(), key))
                .cycleStrategy(CycleStrategy.fixpoint(key -> null, (assumed, computed) -> computed))
                .build();
        nullInitialRef.set(nullInitial);

        final AtomicReference<QueryDef<Integer, Integer>> nullIterateRef = new AtomicReference<>();
        final QueryDef<Integer, Integer> nullIterate = QueryDef
                .<Integer, Integer>builder("nullIterate", (context, key) ->
                        context.get(nullIterateRef.get(), key))
                .cycleStrategy(CycleStrategy.fixpoint(key -> 0, (assumed, computed) -> null))
                .build();
        nullIterateRef.set(nullIterate);

        assertAll(
                () -> assertThatThrownBy(() -> QueryEvaluator.create().get(throwing, 0))
                        .isInstanceOfSatisfying(QueryFailedException.class, exception -> assertAll(
                                () -> assertThat(exception.getCause()).isSameAs(initialCause),
                                () -> assertThat(exception.failedFrame().description())
                                        .isEqualTo("throwing(0)"))),
                () -> assertThatThrownBy(() -> QueryEvaluator.create().get(nullInitial, 0))
                        .isInstanceOf(QueryFailedException.class)
                        .cause()
                        .isInstanceOf(NullPointerException.class)
                        .hasMessage("fixpoint initial value of query \"nullInitial\" is null for key 0"),
                () -> assertThatThrownBy(() -> QueryEvaluator.create().get(nullIterate, 0))
                        .isInstanceOf(QueryFailedException.class)
                        .cause()
                        .isInstanceOf(NullPointerException.class)
                        .hasMessage("fixpoint iterate of query \"nullIterate\" returned null for key 0"));
    }

    @Test
    @DisplayName("provider failure aborts provisional values and allows a fresh retry")
    void participantFailureAbortsLoop() {
        final IllegalStateException cause = new IllegalStateException("iteration failed");
        final AtomicInteger invocations = new AtomicInteger();
        final AtomicReference<QueryDef<Integer, Integer>> reference = new AtomicReference<>();
        final QueryDef<Integer, Integer> query = QueryDef
                .<Integer, Integer>builder("q", (context, key) -> {
                    invocations.incrementAndGet();
                    final int assumed = context.get(reference.get(), key);
                    if (assumed > 0) {
                        throw cause;
                    }
                    return 1;
                })
                .cycleStrategy(CycleStrategy.fixpoint(key -> 0, (assumed, computed) -> computed))
                .build();
        reference.set(query);
        final QueryEvaluator evaluator = QueryEvaluator.create();

        assertAll(
                () -> assertThatThrownBy(() -> evaluator.get(query, 0))
                        .isInstanceOf(QueryFailedException.class)
                        .hasCause(cause),
                () -> assertThat(evaluator.statistics().liveMemos()).isZero(),
                () -> assertThatThrownBy(() -> evaluator.get(query, 0))
                        .isInstanceOf(QueryFailedException.class)
                        .hasCause(cause),
                () -> assertThat(invocations).hasValue(4));
    }

    @Test
    @DisplayName("cancellation between fixpoint iterations aborts every provisional participant")
    void cancellationAbortsProvisionalValues() {
        final CancellationSource source = CancellationSource.create();
        final AtomicInteger aCalls = new AtomicInteger();
        final AtomicInteger bCalls = new AtomicInteger();
        final AtomicReference<Slot> aSlot = new AtomicReference<>();
        final AtomicReference<Slot> bSlot = new AtomicReference<>();
        final AtomicReference<QueryDef<Integer, Integer>> aRef = new AtomicReference<>();
        final AtomicReference<QueryDef<Integer, Integer>> bRef = new AtomicReference<>();
        final QueryDef<Integer, Integer> a = QueryDef
                .<Integer, Integer>builder("A", (context, key) -> {
                    aSlot.compareAndSet(null, ((ExecutionFrame) context).slot);
                    final int invocation = aCalls.incrementAndGet();
                    final int value = context.get(bRef.get(), key);
                    if (invocation == 2) {
                        source.cancel();
                    }
                    return value;
                })
                .cycleStrategy(CycleStrategy.fixpoint(key -> 0, (assumed, computed) -> computed))
                .build();
        final QueryDef<Integer, Integer> b = QueryDef
                .<Integer, Integer>builder("B", (context, key) -> {
                    bSlot.compareAndSet(null, ((ExecutionFrame) context).slot);
                    bCalls.incrementAndGet();
                    return context.get(aRef.get(), key) + 1;
                })
                .cycleStrategy(CycleStrategy.fixpoint(key -> 0, (assumed, computed) -> computed))
                .build();
        aRef.set(a);
        bRef.set(b);
        final QueryEvaluator evaluator = QueryEvaluator.builder().cancellation(source.token()).build();

        try (source) {
            assertThatThrownBy(() -> evaluator.get(a, 0))
                    .isInstanceOf(CancelledException.class);
        }
        assertAll(
                () -> assertThat(aCalls).hasValue(2),
                () -> assertThat(bCalls).hasValue(2),
                () -> assertThat(aSlot.get().state()).isNull(),
                () -> assertThat(bSlot.get().state()).isNull(),
                () -> assertThat(evaluator.statistics().liveMemos()).isZero());
    }

    @Test
    @DisplayName("fallback values inside a fixpoint remain provisional until convergence")
    void fallbackInsideFixpointIsRecomputed() {
        final AtomicInteger zCalls = new AtomicInteger();
        final AtomicInteger hCalls = new AtomicInteger();
        final AtomicInteger pCalls = new AtomicInteger();
        final AtomicInteger hFallbacks = new AtomicInteger();
        final AtomicInteger pFallbacks = new AtomicInteger();
        final AtomicReference<QueryDef<Integer, Integer>> zRef = new AtomicReference<>();
        final AtomicReference<QueryDef<Integer, Integer>> hRef = new AtomicReference<>();
        final AtomicReference<QueryDef<Integer, Integer>> pRef = new AtomicReference<>();
        final QueryDef<Integer, Integer> z = QueryDef
                .<Integer, Integer>builder("Z", (context, key) -> {
                    zCalls.incrementAndGet();
                    return context.get(hRef.get(), key);
                })
                .cycleStrategy(CycleStrategy.fixpoint(key -> 5, (assumed, computed) -> computed))
                .build();
        final QueryDef<Integer, Integer> h = QueryDef
                .<Integer, Integer>builder("H", (context, key) -> {
                    hCalls.incrementAndGet();
                    return context.get(pRef.get(), key);
                })
                .cycleStrategy(CycleStrategy.fallback((cycle, key, diagnostics) -> {
                    hFallbacks.incrementAndGet();
                    return 10;
                }))
                .build();
        final QueryDef<Integer, Integer> p = QueryDef
                .<Integer, Integer>builder("P", (context, key) -> {
                    pCalls.incrementAndGet();
                    return context.get(zRef.get(), key) + context.get(hRef.get(), key);
                })
                .cycleStrategy(CycleStrategy.fallback((cycle, key, diagnostics) -> {
                    pFallbacks.incrementAndGet();
                    return 20;
                }))
                .build();
        zRef.set(z);
        hRef.set(h);
        pRef.set(p);
        final QueryEvaluator evaluator = QueryEvaluator.create();

        assertAll(
                () -> assertThat(evaluator.get(z, 0)).isEqualTo(10),
                () -> assertThat(evaluator.get(h, 0)).isEqualTo(10),
                () -> assertThat(evaluator.get(p, 0)).isEqualTo(20),
                () -> assertThat(zCalls).hasValue(2),
                () -> assertThat(hCalls).hasValue(2),
                () -> assertThat(pCalls).hasValue(2),
                () -> assertThat(hFallbacks).hasValue(2),
                () -> assertThat(pFallbacks).hasValue(2));
    }

    @Test
    @DisplayName("a fixpoint owner aborted as fallback participant can converge on a later root read")
    void fixpointOwnerAbortedByFallbackRetries() {
        final AtomicInteger hCalls = new AtomicInteger();
        final AtomicInteger rCalls = new AtomicInteger();
        final AtomicReference<QueryDef<Integer, Integer>> hRef = new AtomicReference<>();
        final AtomicReference<QueryDef<Integer, Integer>> rRef = new AtomicReference<>();
        final QueryDef<Integer, Integer> h = QueryDef
                .<Integer, Integer>builder("H", (context, key) -> {
                    hCalls.incrementAndGet();
                    return context.get(rRef.get(), key);
                })
                .cycleStrategy(CycleStrategy.fallback((cycle, key, diagnostics) -> 9))
                .build();
        final QueryDef<Integer, Integer> r = QueryDef
                .<Integer, Integer>builder("R", (context, key) -> {
                    rCalls.incrementAndGet();
                    return Math.max(
                            context.get(rRef.get(), key),
                            context.get(hRef.get(), key));
                })
                .cycleStrategy(CycleStrategy.fixpoint(key -> 0, (assumed, computed) -> computed))
                .build();
        hRef.set(h);
        rRef.set(r);
        final QueryEvaluator evaluator = QueryEvaluator.create();

        assertAll(
                () -> assertThat(evaluator.get(h, 0)).isEqualTo(9),
                () -> assertThat(evaluator.get(r, 0)).isEqualTo(9),
                () -> assertThat(rCalls).hasValue(3),
                () -> assertThat(hCalls).hasValue(1));
    }

    @Test
    @DisplayName("only the converging iteration contributes accumulated side-channel values")
    void accumulatedValuesComeFromConvergingIteration() {
        final Accumulator<String> trace = Accumulator.of("trace");
        final Map<String, List<String>> edges = edges();
        final AtomicReference<QueryDef<String, Set<String>>> reference = new AtomicReference<>();
        final QueryDef<String, Set<String>> query = QueryDef
                .<String, Set<String>>builder("reach", (context, node) -> {
                    final TreeSet<String> result = new TreeSet<>();
                    result.add(node);
                    for (final String successor : edges.get(node)) {
                        result.addAll(context.get(reference.get(), successor));
                    }
                    context.accumulate(trace, node + ":" + result.size());
                    return Collections.unmodifiableSortedSet(result);
                })
                .cycleStrategy(CycleStrategy.fixpoint(node -> Set.of(), CycleStrategyFixpointTest::union))
                .build();
        reference.set(query);
        final QueryEvaluator evaluator = QueryEvaluator.create();

        evaluator.get(query, "a");

        assertThat(evaluator.accumulated(query, "a", trace))
                .containsExactly("d:1", "c:4", "b:4", "a:4");
    }

    /**
     * Verifies reachability and invocation counts for one selected entry.
     *
     * @param entry the root cycle member
     * @param expectedCounts the literal invocation counts
     */
    private static void verifyReachabilityEntry(@NotNull final String entry,
                                                @NotNull final Map<String, Integer> expectedCounts) {
        final Map<String, List<String>> edges = edges();
        final Map<String, AtomicInteger> counts = counters();
        final AtomicReference<QueryDef<String, Set<String>>> reference = new AtomicReference<>();
        final QueryDef<String, Set<String>> query = QueryDef
                .<String, Set<String>>builder("reach", (context, node) -> {
                    counts.get(node).incrementAndGet();
                    final TreeSet<String> result = new TreeSet<>();
                    result.add(node);
                    for (final String successor : edges.get(node)) {
                        result.addAll(context.get(reference.get(), successor));
                    }
                    return Collections.unmodifiableSortedSet(result);
                })
                .cycleStrategy(CycleStrategy.fixpoint(node -> Set.of(), CycleStrategyFixpointTest::union))
                .build();
        reference.set(query);
        final QueryEvaluator evaluator = QueryEvaluator.create();

        final Set<String> value = evaluator.get(query, entry);

        assertAll(
                () -> assertThat(value).containsExactly("a", "b", "c", "d"),
                () -> assertThat(counts.get("a")).hasValue(expectedCounts.get("a")),
                () -> assertThat(counts.get("b")).hasValue(expectedCounts.get("b")),
                () -> assertThat(counts.get("c")).hasValue(expectedCounts.get("c")),
                () -> assertThat(counts.get("d")).hasValue(expectedCounts.get("d")));
    }

    /**
     * Creates the three nested fixpoint heads, optionally making B iterate locally before it reaches C.
     *
     * @param delayedC whether B reaches C only after its self-assumption contains {@code "b"}
     * @return the fresh fixture
     */
    @NotNull
    private static NestedFixture nestedFixture(final boolean delayedC) {
        final AtomicInteger aCalls = new AtomicInteger();
        final AtomicInteger bCalls = new AtomicInteger();
        final AtomicInteger cCalls = new AtomicInteger();
        final AtomicReference<QueryDef<Integer, Set<String>>> aRef = new AtomicReference<>();
        final AtomicReference<QueryDef<Integer, Set<String>>> bRef = new AtomicReference<>();
        final AtomicReference<QueryDef<Integer, Set<String>>> cRef = new AtomicReference<>();
        final QueryDef<Integer, Set<String>> a = fixpointSetQuery("A", (context, key) -> {
            aCalls.incrementAndGet();
            return add("a", context.get(bRef.get(), key));
        });
        final QueryDef<Integer, Set<String>> b = fixpointSetQuery("B", (context, key) -> {
            bCalls.incrementAndGet();
            final Set<String> self = context.get(bRef.get(), key);
            final TreeSet<String> result = new TreeSet<>(self);
            result.add("b");
            if (!delayedC || self.contains("b")) {
                result.addAll(context.get(cRef.get(), key));
            }
            return Collections.unmodifiableSortedSet(result);
        });
        final QueryDef<Integer, Set<String>> c = fixpointSetQuery("C", (context, key) -> {
            cCalls.incrementAndGet();
            return add("c", context.get(aRef.get(), key));
        });
        aRef.set(a);
        bRef.set(b);
        cRef.set(c);
        return new NestedFixture(QueryEvaluator.create(), a, b, c, aCalls, bCalls, cCalls);
    }

    /**
     * Creates a set-valued fixpoint query using empty-set initial values and sorted union.
     *
     * @param name the query name
     * @param function the provider
     * @return the query definition
     */
    @NotNull
    private static QueryDef<Integer, Set<String>> fixpointSetQuery(@NotNull final String name,
            @NotNull final QueryFunction<Integer, Set<String>> function) {
        return QueryDef
                .<Integer, Set<String>>builder(name, function)
                .cycleStrategy(CycleStrategy.fixpoint(key -> Set.of(), CycleStrategyFixpointTest::union))
                .build();
    }

    /**
     * Adds one value to an immutable sorted set.
     *
     * @param value the value to add
     * @param source the source values
     * @return the immutable sorted union
     */
    @NotNull
    private static Set<String> add(@NotNull final String value, @NotNull final Set<String> source) {
        final TreeSet<String> result = new TreeSet<>(source);
        result.add(value);
        return Collections.unmodifiableSortedSet(result);
    }

    /**
     * Returns the immutable sorted union of two sets.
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
     * Returns the cyclic reachability graph with one acyclic leaf.
     *
     * @return the fixed adjacency map
     */
    @NotNull
    private static Map<String, List<String>> edges() {
        return Map.of(
                "a", List.of("b"),
                "b", List.of("c"),
                "c", List.of("a", "d"),
                "d", List.of());
    }

    /**
     * Creates deterministic counters for every reachability node.
     *
     * @return the insertion-ordered counter map
     */
    @NotNull
    private static Map<String, AtomicInteger> counters() {
        final Map<String, AtomicInteger> result = new LinkedHashMap<>();
        result.put("a", new AtomicInteger());
        result.put("b", new AtomicInteger());
        result.put("c", new AtomicInteger());
        result.put("d", new AtomicInteger());
        return result;
    }

    /**
     * Groups nested query definitions, evaluator and provider counters.
     *
     * @param evaluator the fresh evaluator
     * @param a the outer query
     * @param b the self-cycling inner query
     * @param c the query that closes the outer cycle
     * @param aCalls provider invocations for A
     * @param bCalls provider invocations for B
     * @param cCalls provider invocations for C
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record NestedFixture(@NotNull QueryEvaluator evaluator,
                                 @NotNull QueryDef<Integer, Set<String>> a,
                                 @NotNull QueryDef<Integer, Set<String>> b,
                                 @NotNull QueryDef<Integer, Set<String>> c,
                                 @NotNull AtomicInteger aCalls,
                                 @NotNull AtomicInteger bCalls,
                                 @NotNull AtomicInteger cCalls) {
    }
}
