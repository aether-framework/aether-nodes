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

package de.splatgames.aether.nodes.ir.pass;

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.graph.Dominators;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies cache identity, dependency invalidation, cancellation and misuse guards.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AnalysisCacheTest {

    @Test
    @DisplayName("a cache hit preserves result identity and emits no second analysis event")
    void cachesOneIdentityOnHit() {
        final RecordingInstrumentation instrumentation = new RecordingInstrumentation();
        final AnalysisCache<TestUnit> cache = AnalysisCache.create(TestUnit::id, instrumentation);
        final CountingAnalysis analysis = new CountingAnalysis("count");
        final TestUnit unit = TestUnit.single("main");

        final CountingAnalysis.Value first = cache.get(analysis, unit);
        final CountingAnalysis.Value second = cache.get(analysis, unit);

        assertAll(
                () -> assertThat(second).isSameAs(first),
                () -> assertThat(analysis.count()).isEqualTo(1),
                () -> assertThat(instrumentation.events()).containsExactly(
                        "beforeAnalysis:count", "afterAnalysis:count"));
    }

    @Test
    @DisplayName("invalidation exposes a miss, recomputes a new instance and emits a second event")
    void invalidatesWithThreeIndependentObservations() {
        final RecordingInstrumentation instrumentation = new RecordingInstrumentation();
        final AnalysisCache<TestUnit> cache = AnalysisCache.create(TestUnit::id, instrumentation);
        final CountingAnalysis analysis = new CountingAnalysis("count");
        final TestUnit unit = TestUnit.single("main");
        final CountingAnalysis.Value before = cache.get(analysis, unit);

        cache.invalidate(unit, PreservedAnalyses.none());
        final CountingAnalysis.Value cachedAfterInvalidation = cache.cached(analysis, unit);
        final CountingAnalysis.Value recomputed = cache.get(analysis, unit);
        final long beforeEvents = instrumentation.events().stream()
                .filter("beforeAnalysis:count"::equals)
                .count();

        assertAll(
                () -> assertThat(cachedAfterInvalidation).isNull(),
                () -> assertThat(recomputed).isNotSameAs(before),
                () -> assertThat(beforeEvents).isEqualTo(2));
    }

    @Test
    @DisplayName("an explicit preservation claim keeps the same instance without instrumentation")
    void preservesWithThreeIndependentObservations() {
        final RecordingInstrumentation instrumentation = new RecordingInstrumentation();
        final AnalysisCache<TestUnit> cache = AnalysisCache.create(TestUnit::id, instrumentation);
        final CountingAnalysis analysis = new CountingAnalysis("count");
        final TestUnit unit = TestUnit.single("main");
        final CountingAnalysis.Value before = cache.get(analysis, unit);

        cache.invalidate(unit, PreservedAnalyses.of(analysis));
        final CountingAnalysis.Value cached = cache.cached(analysis, unit);
        final CountingAnalysis.Value read = cache.get(analysis, unit);
        final long beforeEvents = instrumentation.events().stream()
                .filter("beforeAnalysis:count"::equals)
                .count();

        assertAll(
                () -> assertThat(cached).isSameAs(before),
                () -> assertThat(read).isSameAs(before),
                () -> assertThat(beforeEvents).isEqualTo(1));
    }

    @Test
    @DisplayName("CFG shape preservation keeps a real dominator result")
    void preservesByDeclaredSet() {
        final RecordingInstrumentation instrumentation = new RecordingInstrumentation();
        final AnalysisCache<TestUnit> cache = AnalysisCache.create(TestUnit::id, instrumentation);
        final Analysis<TestUnit, Dominators> dominators = CfgAnalyses.dominators(TestUnit::cfg);
        final TestUnit unit = TestUnit.diamond("diamond");
        final Dominators before = cache.get(dominators, unit);

        cache.invalidate(unit, PreservedAnalyses.ofSets(AnalysisSet.CFG_SHAPE));
        final Dominators cached = cache.cached(dominators, unit);
        final Dominators read = cache.get(dominators, unit);
        final long beforeEvents = instrumentation.events().stream()
                .filter("beforeAnalysis:dominators"::equals)
                .count();

        assertAll(
                () -> assertThat(cached).isSameAs(before),
                () -> assertThat(read).isSameAs(before),
                () -> assertThat(beforeEvents).isEqualTo(1));
    }

    @Test
    @DisplayName("dropping a dependency also drops a claimed dependent")
    void invalidatesTransitively() {
        final AnalysisCache<TestUnit> cache = AnalysisCache.create(TestUnit::id);
        final CountingAnalysis dependency = new CountingAnalysis("dependency");
        final DependentAnalysis dependent = new DependentAnalysis("dependent", dependency);
        final TestUnit unit = TestUnit.single("main");
        cache.get(dependent, unit);

        cache.invalidate(unit, PreservedAnalyses.of(dependent));

        assertAll(
                () -> assertThat(cache.cached(dependency, unit)).isNull(),
                () -> assertThat(cache.cached(dependent, unit)).isNull(),
                () -> assertThat(cache.cachedResults()).isZero(),
                () -> assertThat(cache.cachedUnits()).isZero());
    }

    @Test
    @DisplayName("a diamond invalidation drops one branch and its join while preserving the other branch")
    void invalidatesDependencyDiamondOnce() {
        final AnalysisCache<TestUnit> cache = AnalysisCache.create(TestUnit::id);
        final CountingAnalysis left = new CountingAnalysis("left");
        final CountingAnalysis right = new CountingAnalysis("right");
        final Analysis<TestUnit, String> join = readsBoth(left, right);
        final TestUnit unit = TestUnit.single("main");
        cache.get(join, unit);

        cache.invalidate(unit, PreservedAnalyses.of(right, join));

        assertAll(
                () -> assertThat(cache.cached(left, unit)).isNull(),
                () -> assertThat(cache.cached(right, unit)).isNotNull(),
                () -> assertThat(cache.cached(join, unit)).isNull(),
                () -> assertThat(cache.cachedResults()).isEqualTo(1));
    }

    @Test
    @DisplayName("invalidating an uncomputed unit creates no empty table")
    void ignoresNeverComputedAnalyses() {
        final AnalysisCache<TestUnit> cache = AnalysisCache.create(TestUnit::id);
        final CountingAnalysis analysis = new CountingAnalysis("count");
        final TestUnit unit = TestUnit.single("main");

        cache.invalidate(unit, PreservedAnalyses.none());

        assertAll(
                () -> assertThat(cache.cached(analysis, unit)).isNull(),
                () -> assertThat(cache.cachedUnits()).isZero());
    }

    @Test
    @DisplayName("reusing an id is stale until clear removes the prior unit table")
    void clearHandlesReusedUnitIds() {
        final AnalysisCache<TestUnit> cache = AnalysisCache.create(TestUnit::id);
        final Analysis<TestUnit, Cfg<PassInst>> cfg = cfgIdentityAnalysis();
        final TestUnit first = TestUnit.single("same");
        final TestUnit replacement = TestUnit.diamond("same");
        final Cfg<PassInst> cachedFirst = cache.get(cfg, first);

        final Cfg<PassInst> stale = cache.get(cfg, replacement);
        cache.clear(replacement);
        final Cfg<PassInst> fresh = cache.get(cfg, replacement);

        assertAll(
                () -> assertThat(stale).isSameAs(cachedFirst),
                () -> assertThat(fresh).isSameAs(replacement.cfg()),
                () -> assertThat(fresh).isNotSameAs(stale));
    }

    @Test
    @DisplayName("identity cycle detection renders the complete call chain")
    void detectsAnalysisCycles() {
        final AnalysisCache<TestUnit> cache = AnalysisCache.create(TestUnit::id);
        final MutableDependent first = new MutableDependent("a");
        final MutableDependent second = new MutableDependent("b");
        first.dependency(second);
        second.dependency(first);

        assertThatIllegalStateException()
                .isThrownBy(() -> cache.get(first, TestUnit.single("main")))
                .withMessage("analysis cycle: a -> b -> a");
    }

    @Test
    @DisplayName("a nested read rejects a foreign stable unit before computing it")
    void rejectsCrossUnitDependencies() {
        final AnalysisCache<TestUnit> cache = AnalysisCache.create(TestUnit::id);
        final CountingAnalysis nested = new CountingAnalysis("nested");
        final TestUnit main = TestUnit.single("main");
        final TestUnit other = TestUnit.single("other");
        final Analysis<TestUnit, CountingAnalysis.Value> foreign = foreignReader(nested, other);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> cache.get(foreign, main))
                        .withMessage("analysis foreign may only read results of unit \"main\", not \"other\""),
                () -> assertThat(nested.count()).isZero(),
                () -> assertThat(cache.cachedResults()).isZero());
    }

    @Test
    @DisplayName("a null result names the analysis and leaves a clean computation stack")
    void rejectsNullAnalysisResults() {
        final AnalysisCache<TestUnit> cache = AnalysisCache.create(TestUnit::id);
        final Analysis<TestUnit, Object> analysis = nullAnalysis();
        final TestUnit unit = TestUnit.single("main");

        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> cache.get(analysis, unit))
                        .withMessageContaining("analysis null-result")
                        .withMessageContaining("returned null"),
                () -> assertThat(cache.cached(analysis, unit)).isNull(),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> cache.get(analysis, unit))
                        .withMessageContaining("returned null"));
    }

    @Test
    @DisplayName("a failed caller keeps its successful nested result and can later recompute")
    void discardsEdgesAndEntryAfterComputeFailure() {
        final AnalysisCache<TestUnit> cache = AnalysisCache.create(TestUnit::id);
        final CountingAnalysis nested = new CountingAnalysis("nested");
        final AtomicBoolean fail = new AtomicBoolean(true);
        final Analysis<TestUnit, String> caller = failsOnceAfterReading(nested, fail);
        final TestUnit unit = TestUnit.single("main");

        assertThatThrownBy(() -> cache.get(caller, unit))
                .isInstanceOf(TestFailure.class)
                .hasMessage("boom");
        final String recovered = cache.get(caller, unit);

        assertAll(
                () -> assertThat(cache.cached(nested, unit)).isNotNull(),
                () -> assertThat(recovered).startsWith("ok:"),
                () -> assertThat(nested.count()).isEqualTo(1),
                () -> assertThat(cache.cachedResults()).isEqualTo(2));
    }

    @Test
    @DisplayName("all unit-keyed operations reject a null id with the unit type")
    void rejectsNullUnitIds() {
        final AnalysisCache<TestUnit> cache = AnalysisCache.create(ignored -> null);
        final CountingAnalysis analysis = new CountingAnalysis("count");
        final TestUnit unit = TestUnit.single("main");

        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> cache.get(analysis, unit))
                        .withMessage("the unit-id function returned null for a unit of type TestUnit"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> cache.cached(analysis, unit))
                        .withMessage("the unit-id function returned null for a unit of type TestUnit"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> cache.invalidate(unit, PreservedAnalyses.none()))
                        .withMessage("the unit-id function returned null for a unit of type TestUnit"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> cache.invalidate(unit, PreservedAnalyses.all()))
                        .withMessage("the unit-id function returned null for a unit of type TestUnit"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> cache.clear(unit))
                        .withMessage("the unit-id function returned null for a unit of type TestUnit"));
    }

    @Test
    @DisplayName("a mutable key that changes hash becomes unreachable and causes recomputation")
    void recomputesAfterMutableKeyHashChanges() {
        final MutableKey key = new MutableKey(1);
        final MutableKeyUnit unit = new MutableKeyUnit(key);
        final AtomicInteger count = new AtomicInteger();
        final Analysis<MutableKeyUnit, Integer> analysis = mutableUnitAnalysis(count);
        final AnalysisCache<MutableKeyUnit> cache = AnalysisCache.create(MutableKeyUnit::key);
        final Integer before = cache.get(analysis, unit);

        key.hash(2);
        final Integer after = cache.get(analysis, unit);

        assertAll(
                () -> assertThat(before).isEqualTo(1),
                () -> assertThat(after).isEqualTo(2),
                () -> assertThat(count).hasValue(2));
    }

    @Test
    @DisplayName("cache mutation during compute is rejected without removing the active result")
    void rejectsInvalidationDuringCompute() {
        final AnalysisCache<TestUnit> cache = AnalysisCache.create(TestUnit::id);
        final TestUnit unit = TestUnit.single("main");
        final Analysis<TestUnit, Integer> analysis = mutatingAnalysis(cache);

        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> cache.get(analysis, unit))
                        .withMessage("cannot invalidate unit \"main\" while analysis mutate is being computed"),
                () -> assertThat(cache.cachedResults()).isZero());
    }

    @Test
    @DisplayName("equal but non-identical analysis instances occupy two independent entries")
    void keysAnalysesByIdentity() {
        final AtomicInteger firstCount = new AtomicInteger();
        final AtomicInteger secondCount = new AtomicInteger();
        final EqualAnalysis first = new EqualAnalysis("equal", firstCount);
        final EqualAnalysis second = new EqualAnalysis("equal", secondCount);
        final AnalysisCache<TestUnit> cache = AnalysisCache.create(TestUnit::id);
        final TestUnit unit = TestUnit.single("main");

        final Integer firstResult = cache.get(first, unit);
        final Integer secondResult = cache.get(second, unit);
        cache.invalidate(unit, PreservedAnalyses.of(first));

        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(firstResult).isEqualTo(1),
                () -> assertThat(secondResult).isEqualTo(1),
                () -> assertThat(cache.cached(first, unit)).isEqualTo(1),
                () -> assertThat(cache.cached(second, unit)).isNull(),
                () -> assertThat(cache.cachedResults()).isEqualTo(1));
    }

    @Test
    @DisplayName("counters and toString follow entries across two units and clearAll")
    void reportsBoundedCounters() {
        final AnalysisCache<TestUnit> cache = AnalysisCache.create(TestUnit::id);
        final CountingAnalysis analysis = new CountingAnalysis("count");
        cache.get(analysis, TestUnit.single("one"));
        cache.get(analysis, TestUnit.single("two"));

        assertAll(
                () -> assertThat(cache.cachedUnits()).isEqualTo(2),
                () -> assertThat(cache.cachedResults()).isEqualTo(2),
                () -> assertThat(cache.toString()).isEqualTo("AnalysisCache[units=2, results=2]"));

        cache.clearAll();
        assertThat(cache.toString()).isEqualTo("AnalysisCache[units=0, results=0]");
    }

    @Test
    @DisplayName("cancellation before and inside compute leaves no result cached")
    void honorsCancellation() {
        final AtomicInteger unitIdCalls = new AtomicInteger();
        final AnalysisCache<TestUnit> cache = AnalysisCache.create(current -> {
            unitIdCalls.incrementAndGet();
            return current.id();
        });
        final CountingAnalysis neverCalled = new CountingAnalysis("never");
        final TestUnit unit = TestUnit.single("main");
        final CancellationSource before = CancellationSource.create();
        before.cancel();
        final CancellationSource inside = CancellationSource.create();
        final Analysis<TestUnit, Integer> cancelsInside = cancellingAnalysis(inside);

        assertAll(
                () -> assertThatThrownBy(() -> cache.get(neverCalled, unit, before.token()))
                        .isInstanceOf(de.splatgames.aether.nodes.control.CancelledException.class),
                () -> assertThat(neverCalled.count()).isZero(),
                () -> assertThat(unitIdCalls).hasValue(0),
                () -> assertThatThrownBy(() -> cache.get(cancelsInside, unit, inside.token()))
                        .isInstanceOf(de.splatgames.aether.nodes.control.CancelledException.class),
                () -> assertThat(cache.cachedResults()).isZero());
        before.close();
        inside.close();
    }

    @Test
    @DisplayName("a retained analysis context rejects every method after compute")
    void invalidatesAnalysisContextAfterCompute() {
        final AtomicReference<AnalysisContext<TestUnit>> captured = new AtomicReference<>();
        final Analysis<TestUnit, Integer> analysis = capturingAnalysis(captured);
        final AnalysisCache<TestUnit> cache = AnalysisCache.create(TestUnit::id);
        final TestUnit unit = TestUnit.single("main");
        cache.get(analysis, unit);
        final AnalysisContext<TestUnit> context = Objects.requireNonNull(captured.get());

        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(context::cancellation)
                        .withMessage("the analysis context of capture is no longer valid"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> context.get(analysis, unit))
                        .withMessage("the analysis context of capture is no longer valid"));
    }

    @Test
    @DisplayName("a retained analysis context rejects access from another thread after compute")
    void invalidatesAnalysisContextAcrossThreads() throws InterruptedException {
        final AtomicReference<AnalysisContext<TestUnit>> captured = new AtomicReference<>();
        final Analysis<TestUnit, Integer> analysis = capturingAnalysis(captured);
        final TestUnit unit = TestUnit.single("main");
        AnalysisCache.create(TestUnit::id).get(analysis, unit);
        final AnalysisContext<TestUnit> context = Objects.requireNonNull(captured.get());
        final AtomicReference<Throwable> observed = new AtomicReference<>();
        final Thread worker = Thread.ofPlatform().start(() -> {
            try {
                context.cancellation();
            } catch (final Throwable thrown) {
                observed.set(thrown);
            }
        });

        worker.join();

        assertThat(observed.get()).isInstanceOf(IllegalStateException.class)
                .hasMessage("the analysis context of capture is no longer valid");
    }

    /**
     * Creates an analysis that reads two independent dependencies.
     *
     * @param left first dependency
     * @param right second dependency
     * @return the join analysis
     */
    @NotNull
    private static Analysis<TestUnit, String> readsBoth(@NotNull final Analysis<TestUnit, ?> left,
            @NotNull final Analysis<TestUnit, ?> right) {
        return new Analysis<>() {
            /**
             * Returns the stable test name.
             *
             * @return the stable name
             */
            @NotNull
            @Override
            public String name() {
                return "join";
            }

            /**
             * Computes the test result.
             *
             * @param context active analysis context
             * @param unit current test unit
             * @return the computed result
             */
            @NotNull
            @Override
            public String compute(@NotNull final AnalysisContext<TestUnit> context,
                    @NotNull final TestUnit unit) {
                return context.get(left, unit) + ":" + context.get(right, unit);
            }
        };
    }

    /**
     * Creates an analysis returning the exact CFG object for replacement tests.
     *
     * @return the identity analysis
     */
    @NotNull
    private static Analysis<TestUnit, Cfg<PassInst>> cfgIdentityAnalysis() {
        return new Analysis<>() {
            /**
             * Returns the stable test name.
             *
             * @return the stable name
             */
            @NotNull
            @Override
            public String name() {
                return "cfg";
            }

            /**
             * Computes the test result.
             *
             * @param context active analysis context
             * @param unit current test unit
             * @return the computed result
             */
            @NotNull
            @Override
            public Cfg<PassInst> compute(@NotNull final AnalysisContext<TestUnit> context,
                    @NotNull final TestUnit unit) {
                return unit.cfg();
            }
        };
    }

    /**
     * Creates an analysis that deliberately asks for another unit.
     *
     * @param nested nested analysis
     * @param foreign foreign unit
     * @return the contract-breaking caller
     */
    @NotNull
    private static Analysis<TestUnit, CountingAnalysis.Value> foreignReader(
            @NotNull final Analysis<TestUnit, CountingAnalysis.Value> nested,
            @NotNull final TestUnit foreign) {
        return new Analysis<>() {
            /**
             * Returns the stable test name.
             *
             * @return the stable name
             */
            @NotNull
            @Override
            public String name() {
                return "foreign";
            }

            /**
             * Computes the test result.
             *
             * @param context active analysis context
             * @param unit current test unit
             * @return the computed result
             */
            @NotNull
            @Override
            public CountingAnalysis.Value compute(@NotNull final AnalysisContext<TestUnit> context,
                    @NotNull final TestUnit unit) {
                return context.get(nested, foreign);
            }
        };
    }

    /**
     * Creates a deliberately null-returning analysis.
     *
     * @return the contract-breaking analysis
     */
    @NotNull
    private static Analysis<TestUnit, Object> nullAnalysis() {
        return new Analysis<>() {
            /**
             * Returns the stable test name.
             *
             * @return the stable name
             */
            @NotNull
            @Override
            public String name() {
                return "null-result";
            }

            /**
             * Computes the test result.
             *
             * @param context active analysis context
             * @param unit current test unit
             * @return the computed result
             */
            @NotNull
            @SuppressWarnings("NullAway")
            @Override
            public Object compute(@NotNull final AnalysisContext<TestUnit> context,
                    @NotNull final TestUnit unit) {
                return null;
            }
        };
    }

    /**
     * Creates a caller that fails once after a successful nested read.
     *
     * @param nested nested analysis
     * @param fail mutable first-call flag
     * @return the test caller
     */
    @NotNull
    private static Analysis<TestUnit, String> failsOnceAfterReading(@NotNull final Analysis<TestUnit, ?> nested,
            @NotNull final AtomicBoolean fail) {
        return new Analysis<>() {
            /**
             * Returns the stable test name.
             *
             * @return the stable name
             */
            @NotNull
            @Override
            public String name() {
                return "caller";
            }

            /**
             * Computes the test result.
             *
             * @param context active analysis context
             * @param unit current test unit
             * @return the computed result
             */
            @NotNull
            @Override
            public String compute(@NotNull final AnalysisContext<TestUnit> context,
                    @NotNull final TestUnit unit) {
                final Object value = context.get(nested, unit);
                if (fail.getAndSet(false)) {
                    throw new TestFailure("boom");
                }
                return "ok:" + value;
            }
        };
    }

    /**
     * Creates an analysis over a mutable-key unit.
     *
     * @param count computation counter
     * @return the counting analysis
     */
    @NotNull
    private static Analysis<MutableKeyUnit, Integer> mutableUnitAnalysis(@NotNull final AtomicInteger count) {
        return new Analysis<>() {
            /**
             * Returns the stable test name.
             *
             * @return the stable name
             */
            @NotNull
            @Override
            public String name() {
                return "mutable-key";
            }

            /**
             * Computes the test result.
             *
             * @param context active analysis context
             * @param unit current test unit
             * @return the computed result
             */
            @NotNull
            @Override
            public Integer compute(@NotNull final AnalysisContext<MutableKeyUnit> context,
                    @NotNull final MutableKeyUnit unit) {
                return count.incrementAndGet();
            }
        };
    }

    /**
     * Creates an analysis that attempts to invalidate its own unit.
     *
     * @param cache cache under test
     * @return the mutating analysis
     */
    @NotNull
    private static Analysis<TestUnit, Integer> mutatingAnalysis(@NotNull final AnalysisCache<TestUnit> cache) {
        return new Analysis<>() {
            /**
             * Returns the stable test name.
             *
             * @return the stable name
             */
            @NotNull
            @Override
            public String name() {
                return "mutate";
            }

            /**
             * Computes the test result.
             *
             * @param context active analysis context
             * @param unit current test unit
             * @return the computed result
             */
            @NotNull
            @Override
            public Integer compute(@NotNull final AnalysisContext<TestUnit> context,
                    @NotNull final TestUnit unit) {
                cache.invalidate(unit, PreservedAnalyses.none());
                return 1;
            }
        };
    }

    /**
     * Creates an analysis that requests cancellation during its own compute call.
     *
     * @param source source whose token the cache receives
     * @return the cancelling analysis
     */
    @NotNull
    private static Analysis<TestUnit, Integer> cancellingAnalysis(@NotNull final CancellationSource source) {
        return new Analysis<>() {
            /**
             * Returns the stable test name.
             *
             * @return the stable name
             */
            @NotNull
            @Override
            public String name() {
                return "cancel";
            }

            /**
             * Computes the test result.
             *
             * @param context active analysis context
             * @param unit current test unit
             * @return the computed result
             */
            @NotNull
            @Override
            public Integer compute(@NotNull final AnalysisContext<TestUnit> context,
                    @NotNull final TestUnit unit) {
                source.cancel();
                context.cancellation().checkCancelled();
                return 1;
            }
        };
    }

    /**
     * Creates an analysis that retains its context for lifecycle assertions.
     *
     * @param captured context destination
     * @return the capturing analysis
     */
    @NotNull
    private static Analysis<TestUnit, Integer> capturingAnalysis(
            @NotNull final AtomicReference<AnalysisContext<TestUnit>> captured) {
        return new Analysis<>() {
            /**
             * Returns the stable test name.
             *
             * @return the stable name
             */
            @NotNull
            @Override
            public String name() {
                return "capture";
            }

            /**
             * Computes the test result.
             *
             * @param context active analysis context
             * @param unit current test unit
             * @return the computed result
             */
            @NotNull
            @Override
            public Integer compute(@NotNull final AnalysisContext<TestUnit> context,
                    @NotNull final TestUnit unit) {
                captured.set(context);
                return 1;
            }
        };
    }

    /**
     * Supports two-node dependency cycles configured after construction.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MutableDependent implements Analysis<TestUnit, Integer> {

        /**
         * Stable analysis name.
         */
        @NotNull
        private final String name;

        /**
         * Nested dependency set after construction.
         */
        @Nullable
        private Analysis<TestUnit, Integer> dependency;

        /**
         * Creates an analysis with no dependency yet.
         *
         * @param name stable name
         */
        private MutableDependent(@NotNull final String name) {
            this.name = name;
        }

        /**
         * Sets the nested dependency before computation.
         *
         * @param dependency nested analysis
         */
        private void dependency(@NotNull final Analysis<TestUnit, Integer> dependency) {
            this.dependency = dependency;
        }

        /**
         * Returns the configured name.
         *
         * @return stable name
         */
        @NotNull
        @Override
        public String name() {
            return this.name;
        }

        /**
         * Reads the configured dependency.
         *
         * @param context active context
         * @param unit current unit
         * @return nested result
         */
        @NotNull
        @Override
        public Integer compute(@NotNull final AnalysisContext<TestUnit> context,
                @NotNull final TestUnit unit) {
            return context.get(Objects.requireNonNull(this.dependency), unit);
        }
    }

    /**
     * Provides a structurally equal analysis record with an external counter.
     *
     * @param name stable name
     * @param count per-instance counter excluded from equality by shared test values
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record EqualAnalysis(@NotNull String name,
            @NotNull AtomicInteger count) implements Analysis<TestUnit, Integer> {

        /**
         * Increments the per-instance counter.
         *
         * @param context active context
         * @param unit current unit
         * @return one-based count
         */
        @NotNull
        @Override
        public Integer compute(@NotNull final AnalysisContext<TestUnit> context,
                @NotNull final TestUnit unit) {
            return this.count.incrementAndGet();
        }

        /**
         * Compares only the name so two analyses can be equal with distinct counters.
         *
         * @param object candidate
         * @return {@code true} for the same test name
         */
        @Override
        public boolean equals(@Nullable final Object object) {
            return this == object || (object instanceof EqualAnalysis other && this.name.equals(other.name));
        }

        /**
         * Hashes the name used by equality.
         *
         * @return name hash
         */
        @Override
        public int hashCode() {
            return this.name.hashCode();
        }
    }

    /**
     * Holds one mutable hash code for conservative-unreachability testing.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MutableKey {

        /**
         * Current hash code.
         */
        private int hash;

        /**
         * Creates a key with one hash value.
         *
         * @param hash initial hash
         */
        private MutableKey(final int hash) {
            this.hash = hash;
        }

        /**
         * Changes the hash code after insertion.
         *
         * @param hash replacement hash
         */
        private void hash(final int hash) {
            this.hash = hash;
        }

        /**
         * Returns the mutable hash code.
         *
         * @return current hash
         */
        @Override
        public int hashCode() {
            return this.hash;
        }

        /**
         * Keeps key equality at object identity.
         *
         * @param object candidate
         * @return {@code true} only for this instance
         */
        @Override
        public boolean equals(@Nullable final Object object) {
            return this == object;
        }
    }

    /**
     * Wraps one mutable cache key.
     *
     * @param key mutable key
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record MutableKeyUnit(@NotNull MutableKey key) {
    }

    /**
     * Supplies a distinct unchecked failure for abrupt-compute assertions.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TestFailure extends RuntimeException {

        /**
         * Serialization identity for the test exception.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Creates the test failure.
         *
         * @param message failure message
         */
        private TestFailure(@NotNull final String message) {
            super(message);
        }
    }
}
