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

package de.splatgames.aether.nodes.pipeline.query.parity;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.pipeline.PipelineCodes;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.CycleStrategy;
import de.splatgames.aether.nodes.pipeline.query.InputDef;
import de.splatgames.aether.nodes.pipeline.query.QueryCycleException;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryEngine;
import de.splatgames.aether.nodes.pipeline.query.QueryFailedException;
import de.splatgames.aether.nodes.pipeline.query.QueryFrame;
import de.splatgames.aether.nodes.pipeline.query.QueryFunction;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Supplies stateless cycle-recovery fixtures shared by batch and incremental query engines.
 *
 * <p>Every fixture creates its definitions, counters and engines during verification. Assertions use only public,
 * engine-neutral observations so the same ordered list can validate distinct engine implementations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CycleParityFixtures {

    /**
     * Fixed fixture order used by every parity runner.
     */
    @NotNull
    private static final List<CycleFixture> ALL = List.of(
            new Fixture("fixpoint self cycle", CycleParityFixtures::verifyFixpointSelfCycle),
            new Fixture("fixpoint no-backdate cycle", CycleParityFixtures::verifyFixpointNoBackdate),
            new Fixture("fixpoint oscillation limit", CycleParityFixtures::verifyFixpointOscillationLimit),
            new Fixture("fixpoint widening", CycleParityFixtures::verifyFixpointWidening),
            new Fixture("fixpoint three-cycle entries", CycleParityFixtures::verifyFixpointThreeCycleEntries),
            new Fixture("fixpoint nested-head entries", CycleParityFixtures::verifyFixpointNestedHeadsEntries),
            new Fixture("fixpoint demoted after local iteration",
                    CycleParityFixtures::verifyFixpointDemotedAfterLocalIteration),
            new Fixture("fixpoint fork inline", CycleParityFixtures::verifyFixpointForkInline),
            new Fixture("fixpoint fork parallel", CycleParityFixtures::verifyFixpointForkParallel),
            new Fixture("fixpoint accumulated trace", CycleParityFixtures::verifyFixpointAccumulatedTrace),
            new Fixture("fallback self cycle", CycleParityFixtures::verifyFallbackSelfCycle),
            new Fixture("fallback both entries", CycleParityFixtures::verifyFallbackBothEntries),
            new Fixture("fallback head-only entries", CycleParityFixtures::verifyFallbackHeadOnlyEntries),
            new Fixture("fallback inside fixpoint", CycleParityFixtures::verifyFallbackInsideFixpoint),
            new Fixture("fixpoint aborted by fallback", CycleParityFixtures::verifyFixpointAbortedByFallback),
            new Fixture("fallback callback failure", CycleParityFixtures::verifyFallbackCallbackFailure),
            new Fixture("fail strategy unchanged", CycleParityFixtures::verifyFailUnchanged));

    /**
     * Prevents construction of the static fixture catalog.
     */
    private CycleParityFixtures() {
    }

    /**
     * Returns every reusable fixture in stable order.
     *
     * @return the fixed unmodifiable fixture list
     */
    @NotNull
    public static @Unmodifiable List<CycleFixture> all() {
        return ALL;
    }

    /**
     * Verifies a converged self-cycle on its first provider execution.
     *
     * @param factory the engine factory under test
     */
    private static void verifyFixpointSelfCycle(@NotNull final QueryEngineFactory factory) {
        final AtomicInteger calls = new AtomicInteger();
        final AtomicReference<QueryDef<Integer, Integer>> reference = new AtomicReference<>();
        final QueryDef<Integer, Integer> query = QueryDef
                .<Integer, Integer>builder("q", (context, key) -> {
                    calls.incrementAndGet();
                    return context.get(reference.get(), key);
                })
                .cycleStrategy(CycleStrategy.fixpoint(key -> 7, (assumed, computed) -> computed))
                .build();
        reference.set(query);
        final QueryEngine engine = factory.create(List.of(), null);

        assertAll(
                () -> assertThat(engine.get(query, 1)).isEqualTo(7),
                () -> assertThat(calls).hasValue(1),
                () -> assertThat(engine.get(query, 1)).isEqualTo(7),
                () -> assertThat(calls).hasValue(1));
    }

    /**
     * Verifies that disabling backdating does not disable the configured convergence relation.
     *
     * @param factory the engine factory under test
     */
    private static void verifyFixpointNoBackdate(@NotNull final QueryEngineFactory factory) {
        final AtomicInteger calls = new AtomicInteger();
        final AtomicReference<QueryDef<Integer, Integer>> reference = new AtomicReference<>();
        final QueryDef<Integer, Integer> query = QueryDef
                .<Integer, Integer>builder("q", (context, key) -> {
                    calls.incrementAndGet();
                    return context.get(reference.get(), key);
                })
                .cycleStrategy(CycleStrategy.fixpoint(key -> 7, (assumed, computed) -> computed))
                .noBackdate()
                .build();
        reference.set(query);

        assertAll(
                () -> assertThat(factory.create(List.of(), null).get(query, 1)).isEqualTo(7),
                () -> assertThat(calls).hasValue(1));
    }

    /**
     * Verifies the default and minimum owner-execution iteration limits.
     *
     * @param factory the engine factory under test
     */
    private static void verifyFixpointOscillationLimit(@NotNull final QueryEngineFactory factory) {
        final AtomicInteger defaultCalls = new AtomicInteger();
        final AtomicReference<QueryDef<Integer, Integer>> defaultReference = new AtomicReference<>();
        final QueryDef<Integer, Integer> defaultQuery = QueryDef
                .<Integer, Integer>builder("q", (context, key) -> {
                    defaultCalls.incrementAndGet();
                    return 1 - context.get(defaultReference.get(), key);
                })
                .cycleStrategy(CycleStrategy.fixpoint(key -> 0, (assumed, computed) -> computed))
                .build();
        defaultReference.set(defaultQuery);
        final QueryEngine defaultEngine = factory.create(List.of(), null);

        assertThatThrownBy(() -> defaultEngine.get(defaultQuery, 0))
                .isInstanceOfSatisfying(QueryCycleException.class, exception -> assertAll(
                        () -> assertThat(exception.iterationLimitExceeded()).isTrue(),
                        () -> assertThat(exception.cycle().frames()).extracting(QueryFrame::description)
                                .containsExactly("q(0)"),
                        () -> assertThat(exception.getMessage()).isEqualTo("""
                                fixpoint iteration did not converge after 200 iterations
                                cycle detected while q(0)
                                  which again requires q(0)""")));
        assertThat(defaultCalls).hasValue(200);

        final AtomicInteger oneCall = new AtomicInteger();
        final AtomicReference<QueryDef<Integer, Integer>> oneReference = new AtomicReference<>();
        final QueryDef<Integer, Integer> oneQuery = QueryDef
                .<Integer, Integer>builder("one", (context, key) -> {
                    oneCall.incrementAndGet();
                    return context.get(oneReference.get(), key) + 1;
                })
                .cycleStrategy(new CycleStrategy.Fixpoint<>(
                        key -> 0, (assumed, computed) -> computed, 1))
                .build();
        oneReference.set(oneQuery);

        assertThatThrownBy(() -> factory.create(List.of(), null).get(oneQuery, 0))
                .isInstanceOfSatisfying(QueryCycleException.class, exception ->
                        assertThat(exception.iterationLimitExceeded()).isTrue());
        assertThat(oneCall).hasValue(1);
    }

    /**
     * Verifies that widening converges against its next assumption while publishing the provider value.
     *
     * @param factory the engine factory under test
     */
    private static void verifyFixpointWidening(@NotNull final QueryEngineFactory factory) {
        final AtomicInteger calls = new AtomicInteger();
        final AtomicReference<QueryDef<Integer, Integer>> reference = new AtomicReference<>();
        final QueryDef<Integer, Integer> query = QueryDef
                .<Integer, Integer>builder("widen", (context, key) -> {
                    calls.incrementAndGet();
                    final int value = context.get(reference.get(), key);
                    return value >= 100 ? 100 : value + 1;
                })
                .cycleStrategy(CycleStrategy.fixpoint(
                        key -> 0,
                        (assumed, computed) -> computed <= assumed ? assumed : Integer.MAX_VALUE))
                .build();
        reference.set(query);

        assertAll(
                () -> assertThat(factory.create(List.of(), null).get(query, 0)).isEqualTo(100),
                () -> assertThat(calls).hasValue(2));
    }

    /**
     * Verifies three-member reachability from two distinct cycle heads.
     *
     * @param factory the engine factory under test
     */
    private static void verifyFixpointThreeCycleEntries(@NotNull final QueryEngineFactory factory) {
        verifyReachabilityEntry(factory, "a");
        verifyReachabilityEntry(factory, "b");
    }

    /**
     * Verifies nested fixpoint heads entered through both possible outer roots.
     *
     * @param factory the engine factory under test
     */
    private static void verifyFixpointNestedHeadsEntries(@NotNull final QueryEngineFactory factory) {
        final NestedFixture fromA = nestedFixture(factory, false);
        assertAll(
                () -> assertThat(fromA.engine().get(fromA.a(), 0)).containsExactly("a", "b", "c"),
                () -> assertThat(fromA.engine().get(fromA.b(), 0)).containsExactly("a", "b", "c"),
                () -> assertThat(fromA.engine().get(fromA.c(), 0)).containsExactly("a", "b", "c"),
                () -> assertThat(fromA.aCalls()).hasValue(3),
                () -> assertThat(fromA.bCalls()).hasValue(3),
                () -> assertThat(fromA.cCalls()).hasValue(3));

        final NestedFixture fromB = nestedFixture(factory, false);
        assertAll(
                () -> assertThat(fromB.engine().get(fromB.b(), 0)).containsExactly("a", "b", "c"),
                () -> assertThat(fromB.aCalls()).hasValue(2),
                () -> assertThat(fromB.bCalls()).hasValue(2),
                () -> assertThat(fromB.cCalls()).hasValue(2));
    }

    /**
     * Verifies that a locally iterated inner head carries its seed when demoted.
     *
     * @param factory the engine factory under test
     */
    private static void verifyFixpointDemotedAfterLocalIteration(@NotNull final QueryEngineFactory factory) {
        final NestedFixture fixture = nestedFixture(factory, true);

        assertAll(
                () -> assertThat(fixture.engine().get(fixture.a(), 0)).containsExactly("a", "b", "c"),
                () -> assertThat(fixture.aCalls()).hasValue(3),
                () -> assertThat(fixture.bCalls()).hasValue(4),
                () -> assertThat(fixture.cCalls()).hasValue(3));
    }

    /**
     * Verifies fixpoint fan-out with inline child execution.
     *
     * @param factory the engine factory under test
     */
    private static void verifyFixpointForkInline(@NotNull final QueryEngineFactory factory) {
        verifyFixpointFork(factory, null);
    }

    /**
     * Verifies fixpoint fan-out with two concurrent child workers.
     *
     * @param factory the engine factory under test
     */
    private static void verifyFixpointForkParallel(@NotNull final QueryEngineFactory factory) {
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            verifyFixpointFork(factory, executor);
        }
    }

    /**
     * Verifies that only the converging iteration contributes accumulated values.
     *
     * @param factory the engine factory under test
     */
    private static void verifyFixpointAccumulatedTrace(@NotNull final QueryEngineFactory factory) {
        final Accumulator<String> trace = Accumulator.of("trace");
        final Map<String, List<String>> edges = reachabilityEdges();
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
                .cycleStrategy(CycleStrategy.fixpoint(node -> Set.of(), CycleParityFixtures::union))
                .build();
        reference.set(query);
        final QueryEngine engine = factory.create(List.of(), null);

        engine.get(query, "a");

        assertThat(engine.accumulated(query, "a", trace))
                .containsExactly("d:1", "c:4", "b:4", "a:4");
    }

    /**
     * Verifies fallback recovery for a one-frame cycle and its memo hit.
     *
     * @param factory the engine factory under test
     */
    private static void verifyFallbackSelfCycle(@NotNull final QueryEngineFactory factory) {
        final AtomicInteger providers = new AtomicInteger();
        final AtomicInteger fallbacks = new AtomicInteger();
        final AtomicReference<QueryDef<Integer, Integer>> reference = new AtomicReference<>();
        final QueryDef<Integer, Integer> query = QueryDef
                .<Integer, Integer>builder("q", (context, key) -> {
                    providers.incrementAndGet();
                    return context.get(reference.get(), key);
                })
                .cycleStrategy(CycleStrategy.fallback((cycle, key, diagnostics) -> {
                    fallbacks.incrementAndGet();
                    return key + 1;
                }))
                .build();
        reference.set(query);
        final QueryEngine engine = factory.create(List.of(), null);

        assertAll(
                () -> assertThat(engine.get(query, 1)).isEqualTo(2),
                () -> assertThat(engine.get(query, 1)).isEqualTo(2),
                () -> assertThat(providers).hasValue(1),
                () -> assertThat(fallbacks).hasValue(1));
    }

    /**
     * Verifies that both members of a fallback cycle are memoized for either selected head.
     *
     * @param factory the engine factory under test
     */
    private static void verifyFallbackBothEntries(@NotNull final QueryEngineFactory factory) {
        verifyFallbackPair(factory, true);
        verifyFallbackPair(factory, false);
    }

    /**
     * Verifies order-dependent recovery when only one potential head declares fallback.
     *
     * @param factory the engine factory under test
     */
    private static void verifyFallbackHeadOnlyEntries(@NotNull final QueryEngineFactory factory) {
        final AtomicInteger aCalls = new AtomicInteger();
        final AtomicInteger bCalls = new AtomicInteger();
        final AtomicReference<QueryDef<Integer, Integer>> aRef = new AtomicReference<>();
        final AtomicReference<QueryDef<Integer, Integer>> bRef = new AtomicReference<>();
        final QueryDef<Integer, Integer> a = QueryDef
                .<Integer, Integer>builder("A", (context, key) -> {
                    aCalls.incrementAndGet();
                    return context.get(bRef.get(), key) + 1;
                })
                .cycleStrategy(CycleStrategy.fallback((cycle, key, diagnostics) -> -1))
                .build();
        final QueryDef<Integer, Integer> b = QueryDef.of("B", (context, key) -> {
            bCalls.incrementAndGet();
            return context.get(aRef.get(), key) + 1;
        });
        aRef.set(a);
        bRef.set(b);
        final QueryEngine fromA = factory.create(List.of(), null);

        assertAll(
                () -> assertThat(fromA.get(a, 1)).isEqualTo(-1),
                () -> assertThat(fromA.get(b, 1)).isZero(),
                () -> assertThat(aCalls).hasValue(1),
                () -> assertThat(bCalls).hasValue(2));

        final AtomicInteger failingACalls = new AtomicInteger();
        final AtomicInteger failingBCalls = new AtomicInteger();
        final AtomicReference<QueryDef<Integer, Integer>> failingARef = new AtomicReference<>();
        final AtomicReference<QueryDef<Integer, Integer>> failingBRef = new AtomicReference<>();
        final QueryDef<Integer, Integer> failingA = QueryDef
                .<Integer, Integer>builder("A", (context, key) -> {
                    failingACalls.incrementAndGet();
                    return context.get(failingBRef.get(), key) + 1;
                })
                .cycleStrategy(CycleStrategy.fallback((cycle, key, diagnostics) -> -1))
                .build();
        final QueryDef<Integer, Integer> failingB = QueryDef.of("B", (context, key) -> {
            failingBCalls.incrementAndGet();
            return context.get(failingARef.get(), key) + 1;
        });
        failingARef.set(failingA);
        failingBRef.set(failingB);
        final QueryEngine fromB = factory.create(List.of(), null);

        assertThatThrownBy(() -> fromB.get(failingB, 1))
                .isInstanceOf(QueryCycleException.class)
                .hasMessage("""
                        cycle detected while B(1)
                          which requires A(1)
                          which again requires B(1)""");
        assertAll(
                () -> assertThat(failingACalls).hasValue(1),
                () -> assertThat(failingBCalls).hasValue(1));
    }

    /**
     * Verifies that fallback values nested in a fixpoint remain provisional until convergence.
     *
     * @param factory the engine factory under test
     */
    private static void verifyFallbackInsideFixpoint(@NotNull final QueryEngineFactory factory) {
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
        final QueryEngine engine = factory.create(List.of(), null);

        assertAll(
                () -> assertThat(engine.get(z, 0)).isEqualTo(10),
                () -> assertThat(engine.get(h, 0)).isEqualTo(10),
                () -> assertThat(engine.get(p, 0)).isEqualTo(20),
                () -> assertThat(zCalls).hasValue(2),
                () -> assertThat(hCalls).hasValue(2),
                () -> assertThat(pCalls).hasValue(2),
                () -> assertThat(hFallbacks).hasValue(2),
                () -> assertThat(pFallbacks).hasValue(2));
    }

    /**
     * Verifies that a fixpoint owner aborted as a fallback participant can later converge.
     *
     * @param factory the engine factory under test
     */
    private static void verifyFixpointAbortedByFallback(@NotNull final QueryEngineFactory factory) {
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
                    return Math.max(context.get(rRef.get(), key), context.get(hRef.get(), key));
                })
                .cycleStrategy(CycleStrategy.fixpoint(key -> 0, (assumed, computed) -> computed))
                .build();
        hRef.set(h);
        rRef.set(r);
        final QueryEngine engine = factory.create(List.of(), null);

        assertAll(
                () -> assertThat(engine.get(h, 0)).isEqualTo(9),
                () -> assertThat(engine.get(r, 0)).isEqualTo(9),
                () -> assertThat(rCalls).hasValue(3),
                () -> assertThat(hCalls).hasValue(1));
    }

    /**
     * Verifies all-or-nothing fallback callback failure and a later retry.
     *
     * @param factory the engine factory under test
     */
    private static void verifyFallbackCallbackFailure(@NotNull final QueryEngineFactory factory) {
        final IllegalStateException cause = new IllegalStateException("fallback failed");
        final AtomicInteger providers = new AtomicInteger();
        final AtomicInteger fallbacks = new AtomicInteger();
        final AtomicReference<QueryDef<Integer, Integer>> aRef = new AtomicReference<>();
        final AtomicReference<QueryDef<Integer, Integer>> bRef = new AtomicReference<>();
        final QueryDef<Integer, Integer> a = QueryDef
                .<Integer, Integer>builder("A", (context, key) -> {
                    providers.incrementAndGet();
                    return context.get(bRef.get(), key);
                })
                .cycleStrategy(CycleStrategy.fallback((cycle, key, diagnostics) -> {
                    fallbacks.incrementAndGet();
                    throw cause;
                }))
                .build();
        final QueryDef<Integer, Integer> b = fallbackQuery("B", (context, key) -> {
            providers.incrementAndGet();
            return context.get(aRef.get(), key);
        }, 7);
        aRef.set(a);
        bRef.set(b);
        final QueryEngine engine = factory.create(List.of(), null);

        assertThatThrownBy(() -> engine.get(a, 1))
                .isInstanceOf(QueryFailedException.class)
                .hasCause(cause);
        assertThatThrownBy(() -> engine.get(a, 1))
                .isInstanceOf(QueryFailedException.class)
                .hasCause(cause);
        assertAll(
                () -> assertThat(providers).hasValue(4),
                () -> assertThat(fallbacks).hasValue(2));
    }

    /**
     * Verifies the unchanged default failing strategy and retry behavior.
     *
     * @param factory the engine factory under test
     */
    private static void verifyFailUnchanged(@NotNull final QueryEngineFactory factory) {
        final AtomicInteger calls = new AtomicInteger();
        final AtomicReference<QueryDef<Integer, Integer>> reference = new AtomicReference<>();
        final QueryDef<Integer, Integer> query = QueryDef.of("q", (context, key) -> {
            calls.incrementAndGet();
            return context.get(reference.get(), key);
        });
        reference.set(query);
        final QueryEngine engine = factory.create(List.of(), null);

        assertThatThrownBy(() -> engine.get(query, 1))
                .isInstanceOfSatisfying(QueryCycleException.class, exception -> assertAll(
                        () -> assertThat(exception.iterationLimitExceeded()).isFalse(),
                        () -> assertThat(exception.cycle().render()).isEqualTo("""
                                cycle detected while q(1)
                                  which again requires q(1)""")));
        assertThatThrownBy(() -> engine.get(query, 1)).isInstanceOf(QueryCycleException.class);
        assertThat(calls).hasValue(2);
    }

    /**
     * Verifies reachability and invocation counts for one selected cycle entry.
     *
     * @param factory the engine factory under test
     * @param entry the selected root member
     */
    private static void verifyReachabilityEntry(@NotNull final QueryEngineFactory factory,
                                                @NotNull final String entry) {
        final InputDef<String, List<String>> edges = InputDef.of("edges");
        final List<InputSeed<?, ?>> inputs = List.of(
                new InputSeed<>(edges, "a", List.of("b")),
                new InputSeed<>(edges, "b", List.of("c")),
                new InputSeed<>(edges, "c", List.of("a", "d")),
                new InputSeed<>(edges, "d", List.of()));
        final Map<String, AtomicInteger> counts = counters("a", "b", "c", "d");
        final AtomicReference<QueryDef<String, Set<String>>> reference = new AtomicReference<>();
        final QueryDef<String, Set<String>> query = QueryDef
                .<String, Set<String>>builder("reach", (context, node) -> {
                    counts.get(node).incrementAndGet();
                    final TreeSet<String> result = new TreeSet<>();
                    result.add(node);
                    for (final String successor : context.input(edges, node)) {
                        result.addAll(context.get(reference.get(), successor));
                    }
                    return Collections.unmodifiableSortedSet(result);
                })
                .cycleStrategy(CycleStrategy.fixpoint(node -> Set.of(), CycleParityFixtures::union))
                .build();
        reference.set(query);

        final Set<String> value = factory.create(inputs, null).get(query, entry);

        assertAll(
                () -> assertThat(value).containsExactly("a", "b", "c", "d"),
                () -> assertThat(counts.get("a")).hasValue(2),
                () -> assertThat(counts.get("b")).hasValue(2),
                () -> assertThat(counts.get("c")).hasValue(2),
                () -> assertThat(counts.get("d")).hasValue(1));
    }

    /**
     * Creates the nested-head fixture, optionally delaying the edge from B to C.
     *
     * @param factory the engine factory under test
     * @param delayedC whether B first performs one local iteration
     * @return a fresh nested-head fixture
     */
    @NotNull
    private static NestedFixture nestedFixture(@NotNull final QueryEngineFactory factory, final boolean delayedC) {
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
        return new NestedFixture(
                factory.create(List.of(), null), a, b, c, aCalls, bCalls, cCalls);
    }

    /**
     * Verifies one fan-out fixpoint with the supplied child executor mode.
     *
     * @param factory the engine factory under test
     * @param executor the child executor, or {@code null} for inline execution
     */
    private static void verifyFixpointFork(@NotNull final QueryEngineFactory factory,
                                           @Nullable final Executor executor) {
        final AtomicInteger aCalls = new AtomicInteger();
        final Map<String, AtomicInteger> bCalls = counters("x", "y");
        final AtomicReference<QueryDef<String, Set<String>>> aRef = new AtomicReference<>();
        final AtomicReference<QueryDef<String, Set<String>>> bRef = new AtomicReference<>();
        final QueryDef<String, Set<String>> a = QueryDef
                .<String, Set<String>>builder("A", (context, key) -> {
                    aCalls.incrementAndGet();
                    final TreeSet<String> result = new TreeSet<>();
                    result.add("a");
                    for (final Set<String> child : context.forkAll(bRef.get(), List.of("x", "y"))) {
                        result.addAll(child);
                    }
                    return Collections.unmodifiableSortedSet(result);
                })
                .cycleStrategy(CycleStrategy.fixpoint(key -> Set.of(), CycleParityFixtures::union))
                .build();
        final QueryDef<String, Set<String>> b = QueryDef
                .<String, Set<String>>builder("B", (context, key) -> {
                    bCalls.get(key).incrementAndGet();
                    return add(key, context.get(aRef.get(), "root"));
                })
                .cycleStrategy(CycleStrategy.fixpoint(key -> Set.of(), CycleParityFixtures::union))
                .build();
        aRef.set(a);
        bRef.set(b);
        final QueryEngine engine = factory.create(List.of(), executor);

        assertAll(
                () -> assertThat(engine.get(a, "root")).containsExactly("a", "x", "y"),
                () -> assertThat(engine.get(b, "x")).containsExactly("a", "x", "y"),
                () -> assertThat(engine.get(b, "y")).containsExactly("a", "x", "y"),
                () -> assertThat(aCalls).hasValue(2),
                () -> assertThat(bCalls.get("x")).hasValue(2),
                () -> assertThat(bCalls.get("y")).hasValue(2));
    }

    /**
     * Verifies a two-member fallback cycle entered through one selected head.
     *
     * @param factory the engine factory under test
     * @param enterA whether the root enters A instead of B
     */
    private static void verifyFallbackPair(@NotNull final QueryEngineFactory factory, final boolean enterA) {
        final AtomicInteger aProviders = new AtomicInteger();
        final AtomicInteger bProviders = new AtomicInteger();
        final AtomicInteger aFallbacks = new AtomicInteger();
        final AtomicInteger bFallbacks = new AtomicInteger();
        final AtomicReference<QueryDef<Integer, Integer>> aRef = new AtomicReference<>();
        final AtomicReference<QueryDef<Integer, Integer>> bRef = new AtomicReference<>();
        final QueryDef<Integer, Integer> a = QueryDef
                .<Integer, Integer>builder("A", (context, key) -> {
                    aProviders.incrementAndGet();
                    return context.get(bRef.get(), key) + 1;
                })
                .cycleStrategy(CycleStrategy.fallback((cycle, key, diagnostics) -> {
                    aFallbacks.incrementAndGet();
                    if (cycle.isCanonicalMember(aRef.get(), key)) {
                        diagnostics.emit(cycle.toDiagnostic(Span.of(0, 0, 0)));
                    }
                    return -1;
                }))
                .build();
        final QueryDef<Integer, Integer> b = QueryDef
                .<Integer, Integer>builder("B", (context, key) -> {
                    bProviders.incrementAndGet();
                    return context.get(aRef.get(), key) + 1;
                })
                .cycleStrategy(CycleStrategy.fallback((cycle, key, diagnostics) -> {
                    bFallbacks.incrementAndGet();
                    if (cycle.isCanonicalMember(bRef.get(), key)) {
                        diagnostics.emit(cycle.toDiagnostic(Span.of(0, 0, 0)));
                    }
                    return -2;
                }))
                .build();
        aRef.set(a);
        bRef.set(b);
        final QueryEngine engine = factory.create(List.of(), null);

        final int entered = engine.get(enterA ? a : b, 1);
        final List<Diagnostic> fromA = engine.accumulated(a, 1, Accumulator.DIAGNOSTICS);
        final List<Diagnostic> fromB = engine.accumulated(b, 1, Accumulator.DIAGNOSTICS);
        final String headName = enterA ? "A" : "B";
        assertAll(
                () -> assertThat(entered).isEqualTo(enterA ? -1 : -2),
                () -> assertThat(engine.get(a, 1)).isEqualTo(-1),
                () -> assertThat(engine.get(b, 1)).isEqualTo(-2),
                () -> assertThat(aProviders).hasValue(1),
                () -> assertThat(bProviders).hasValue(1),
                () -> assertThat(aFallbacks).hasValue(1),
                () -> assertThat(bFallbacks).hasValue(1),
                () -> assertThat(fromA).singleElement().extracting(Diagnostic::code)
                        .isEqualTo(PipelineCodes.QUERY_CYCLE),
                () -> assertThat(fromB).singleElement().extracting(Diagnostic::code)
                        .isEqualTo(PipelineCodes.QUERY_CYCLE),
                () -> assertThat(fromA.getFirst().message().toPlainString())
                        .isEqualTo("cycle detected while " + headName + "(1)"),
                () -> assertThat(fromB.getFirst().message().toPlainString())
                        .isEqualTo("cycle detected while " + headName + "(1)"));
    }

    /**
     * Builds one constant-valued fallback definition.
     *
     * @param name the query name
     * @param function the provider
     * @param fallback the constant fallback value
     * @return the fresh definition
     */
    @NotNull
    private static QueryDef<Integer, Integer> fallbackQuery(@NotNull final String name,
            @NotNull final QueryFunction<Integer, Integer> function,
            final int fallback) {
        return QueryDef
                .<Integer, Integer>builder(name, function)
                .cycleStrategy(CycleStrategy.fallback((cycle, key, diagnostics) -> fallback))
                .build();
    }

    /**
     * Builds one sorted-set fixpoint definition.
     *
     * @param name the query name
     * @param function the provider
     * @return the fresh definition
     */
    @NotNull
    private static QueryDef<Integer, Set<String>> fixpointSetQuery(@NotNull final String name,
            @NotNull final QueryFunction<Integer, Set<String>> function) {
        return QueryDef
                .<Integer, Set<String>>builder(name, function)
                .cycleStrategy(CycleStrategy.fixpoint(key -> Set.of(), CycleParityFixtures::union))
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
     * Returns the fixed three-cycle reachability graph with one acyclic leaf.
     *
     * @return the immutable adjacency map
     */
    @NotNull
    private static Map<String, List<String>> reachabilityEdges() {
        return Map.of(
                "a", List.of("b"),
                "b", List.of("c"),
                "c", List.of("a", "d"),
                "d", List.of());
    }

    /**
     * Creates insertion-ordered counters for the supplied names.
     *
     * @param names the names to register
     * @return the fresh counter map
     */
    @NotNull
    private static Map<String, AtomicInteger> counters(@NotNull final String... names) {
        final Map<String, AtomicInteger> result = new LinkedHashMap<>();
        for (final String name : names) {
            result.put(name, new AtomicInteger());
        }
        return result;
    }

    /**
     * Runs one fixture body against an engine factory.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface FixtureVerifier {

        /**
         * Verifies the fixture body.
         *
         * @param factory the engine factory under test
         */
        void verify(@NotNull final QueryEngineFactory factory);
    }

    /**
     * Associates a stable display name with one stateless verifier.
     *
     * @param name the stable non-blank display name
     * @param verifier the stateless fixture body
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Fixture(@NotNull String name, @NotNull FixtureVerifier verifier) implements CycleFixture {

        /**
         * Validates fixture components.
         *
         * @throws NullPointerException if a component is {@code null}
         * @throws IllegalArgumentException if {@code name} is blank
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Fixture {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(verifier, "verifier");
            if (name.isBlank()) {
                throw new IllegalArgumentException("name must not be blank");
            }
        }

        /**
         * Delegates to the stateless fixture body.
         *
         * @param factory the engine factory under test
         */
        @Override
        public void verify(@NotNull final QueryEngineFactory factory) {
            this.verifier.verify(Objects.requireNonNull(factory, "factory"));
        }

        /**
         * Returns the stable name used by parameterized-test displays.
         *
         * @return the fixture name
         */
        @NotNull
        @Override
        public String toString() {
            return this.name;
        }
    }

    /**
     * Groups one nested-head engine, definitions and invocation counters.
     *
     * @param engine the fresh query engine
     * @param a the outer query
     * @param b the self-cycling inner query
     * @param c the query closing the outer cycle
     * @param aCalls provider invocations for A
     * @param bCalls provider invocations for B
     * @param cCalls provider invocations for C
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record NestedFixture(@NotNull QueryEngine engine,
                                 @NotNull QueryDef<Integer, Set<String>> a,
                                 @NotNull QueryDef<Integer, Set<String>> b,
                                 @NotNull QueryDef<Integer, Set<String>> c,
                                 @NotNull AtomicInteger aCalls,
                                 @NotNull AtomicInteger bCalls,
                                 @NotNull AtomicInteger cCalls) {
    }
}
