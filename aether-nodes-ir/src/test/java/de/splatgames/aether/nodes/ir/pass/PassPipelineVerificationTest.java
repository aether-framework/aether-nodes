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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.ir.IrCodes;
import de.splatgames.aether.nodes.ir.cfg.BlockCall;
import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.InstId;
import de.splatgames.aether.nodes.ir.graph.Dominators;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies scratch-cache preservation checking and structural-verifier ordering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PassPipelineVerificationTest {

    @Test
    @DisplayName("a false all claim after block removal emits AN0552 and drops dominators")
    void reportsChangedPreservedDominators() {
        final TestUnit unit = TestUnit.diamond("diamond");
        final BlockId removable = unit.cfg().addBlock();
        unit.cfg().append(removable, new PassInst.Jump(
                new BlockCall(new BlockId(3), List.of())));
        final Analysis<TestUnit, Dominators> dominators = CfgAnalyses.dominators(TestUnit::cfg);
        final AnalysisCache<TestUnit> cache = AnalysisCache.create(TestUnit::id);
        cache.get(dominators, unit);
        final Diagnostics diagnostics = Diagnostics.create();
        final PassPipeline<TestUnit> pipeline = PassPipeline.<TestUnit>builder()
                .add(pass("fold-constants", (context, current) -> {
                    current.cfg().removeBlock(removable);
                    return PreservedAnalyses.all();
                }))
                .verifyPreserved(true)
                .build();

        final PassRunResult result = pipeline.run(unit, cache, diagnostics);
        final Diagnostic diagnostic = diagnostics.snapshot().get(0);

        assertAll(
                () -> assertThat(result.completed()).isTrue(),
                () -> assertThat(diagnostic.code()).isSameAs(IrCodes.PRESERVED_ANALYSIS_CHANGED),
                () -> assertThat(diagnostic.message().toPlainString()).isEqualTo(
                        "pass `fold-constants` reported `dominators` as preserved but its result changed"),
                () -> assertThat(cache.cached(dominators, unit)).isNull());
    }

    @Test
    @DisplayName("an honest CFG-shape claim keeps the cached instance and emits no analysis event")
    void leavesMatchingCachedInstanceUntouched() {
        final RecordingInstrumentation instrumentation = new RecordingInstrumentation();
        final TestUnit unit = TestUnit.diamond("diamond");
        final Analysis<TestUnit, Dominators> dominators = CfgAnalyses.dominators(TestUnit::cfg);
        final AnalysisCache<TestUnit> cache = AnalysisCache.create(TestUnit::id, instrumentation);
        final Dominators before = cache.get(dominators, unit);
        final InstId terminator = unit.cfg().terminator(unit.cfg().entry());
        final PassPipeline<TestUnit> pipeline = PassPipeline.<TestUnit>builder()
                .add(pass("rewrite", (context, current) -> {
                    current.cfg().insertBefore(terminator, new PassInst.Nop("new"));
                    return PreservedAnalyses.ofSets(AnalysisSet.CFG_SHAPE);
                }))
                .verifyPreserved(true)
                .build();
        final Diagnostics diagnostics = Diagnostics.create();

        final PassRunResult result = pipeline.run(unit, cache, diagnostics);
        final long beforeEvents = instrumentation.events().stream()
                .filter("beforeAnalysis:dominators"::equals)
                .count();

        assertAll(
                () -> assertThat(result.completed()).isTrue(),
                () -> assertThat(cache.cached(dominators, unit)).isSameAs(before),
                () -> assertThat(beforeEvents).isEqualTo(1),
                () -> assertThat(diagnostics.snapshot()).isEmpty());
    }

    @Test
    @DisplayName("a none claim drops results without recomputing or resurrecting them")
    void skipsVerificationAfterNoneClaim() {
        final AtomicInteger computations = new AtomicInteger();
        final Analysis<TestUnit, Long> analysis = versionAnalysis(computations);
        final TestUnit unit = TestUnit.single("main");
        final AnalysisCache<TestUnit> cache = AnalysisCache.create(TestUnit::id);
        cache.get(analysis, unit);
        final PassPipeline<TestUnit> pipeline = PassPipeline.<TestUnit>builder()
                .add(pass("drop", (context, current) -> PreservedAnalyses.none()))
                .verifyPreserved(true)
                .build();

        pipeline.run(unit, cache, Diagnostics.create());

        assertAll(
                () -> assertThat(cache.cached(analysis, unit)).isNull(),
                () -> assertThat(computations).hasValue(1));
    }

    @Test
    @DisplayName("identity equality reports every freshly recomputed surviving result as changed")
    void reportsIdentityOnlyResults() {
        final Analysis<TestUnit, Object> analysis = identityResultAnalysis();
        final TestUnit unit = TestUnit.single("main");
        final AnalysisCache<TestUnit> cache = AnalysisCache.create(TestUnit::id);
        cache.get(analysis, unit);
        final Diagnostics diagnostics = Diagnostics.create();
        final PassPipeline<TestUnit> pipeline = PassPipeline.<TestUnit>builder()
                .add(pass("claim-all", (context, current) -> PreservedAnalyses.all()))
                .verifyPreserved(true)
                .build();

        pipeline.run(unit, cache, diagnostics);

        assertAll(
                () -> assertThat(diagnostics.snapshot()).hasSize(1),
                () -> assertThat(diagnostics.snapshot().get(0).code())
                        .isSameAs(IrCodes.PRESERVED_ANALYSIS_CHANGED),
                () -> assertThat(cache.cached(analysis, unit)).isNull());
    }

    @Test
    @DisplayName("verification uses a fresh scratch cache after each of two passes")
    void verifiesEveryPassWithAnIndependentScratchCache() {
        final TestUnit unit = TestUnit.diamond("diamond");
        final BlockId removable = unit.cfg().addBlock();
        unit.cfg().append(removable, new PassInst.Jump(
                new BlockCall(new BlockId(3), List.of())));
        final AtomicInteger computations = new AtomicInteger();
        final Analysis<TestUnit, Long> analysis = versionAnalysis(computations);
        final AnalysisCache<TestUnit> cache = AnalysisCache.create(TestUnit::id);
        cache.get(analysis, unit);
        final Diagnostics diagnostics = Diagnostics.create();
        final PassPipeline<TestUnit> pipeline = PassPipeline.<TestUnit>builder()
                .add(pass("honest", (context, current) -> PreservedAnalyses.all()))
                .add(pass("remove", (context, current) -> {
                    current.cfg().removeBlock(removable);
                    return PreservedAnalyses.all();
                }))
                .verifyPreserved(true)
                .build();

        final PassRunResult result = pipeline.run(unit, cache, diagnostics);

        assertAll(
                () -> assertThat(result.completed()).isTrue(),
                () -> assertThat(computations).hasValue(3),
                () -> assertThat(diagnostics.snapshot()).hasSize(1),
                () -> assertThat(diagnostics.snapshot().get(0).code())
                        .isSameAs(IrCodes.PRESERVED_ANALYSIS_CHANGED),
                () -> assertThat(diagnostics.snapshot().get(0).message().toPlainString()).isEqualTo(
                        "pass `remove` reported `version` as preserved but its result changed"),
                () -> assertThat(cache.cached(analysis, unit)).isNull());
    }

    @Test
    @DisplayName("a preservation recomputation failure maps to AN0551 and clears the cache")
    void mapsRecomputationFailureToPassFailure() {
        final AtomicBoolean fail = new AtomicBoolean();
        final Analysis<TestUnit, Integer> analysis = failsWhenEnabled(fail);
        final TestUnit unit = TestUnit.single("main");
        final AnalysisCache<TestUnit> cache = AnalysisCache.create(TestUnit::id);
        cache.get(analysis, unit);
        final Diagnostics diagnostics = Diagnostics.create();
        final PassPipeline<TestUnit> pipeline = PassPipeline.<TestUnit>builder()
                .add(pass("break-analysis", (context, current) -> {
                    fail.set(true);
                    return PreservedAnalyses.all();
                }))
                .verifyPreserved(true)
                .build();

        final PassRunResult result = pipeline.run(unit, cache, diagnostics);

        assertAll(
                () -> assertThat(result.completed()).isFalse(),
                () -> assertThat(result.failedPass()).isEqualTo("break-analysis"),
                () -> assertThat(result.failure()).isInstanceOf(IllegalStateException.class)
                        .hasMessage("cannot analyse"),
                () -> assertThat(diagnostics.snapshot()).hasSize(1),
                () -> assertThat(diagnostics.snapshot().get(0).code()).isSameAs(IrCodes.PASS_FAILED),
                () -> assertThat(cache.cachedResults()).isZero());
    }

    @Test
    @DisplayName("structural verification runs before preserved-result verification")
    void runsStructuralVerifierFirst() {
        final AtomicInteger computations = new AtomicInteger();
        final Analysis<TestUnit, Long> analysis = versionAnalysis(computations);
        final TestUnit unit = TestUnit.single("main");
        final AnalysisCache<TestUnit> cache = AnalysisCache.create(TestUnit::id);
        cache.get(analysis, unit);
        final PassPipeline<TestUnit> pipeline = PassPipeline.<TestUnit>builder()
                .add(pass("pass", (context, current) -> PreservedAnalyses.all()))
                .verifyAfterEachPass((current, diagnostics) -> 1)
                .verifyPreserved(true)
                .build();

        final PassRunResult result = pipeline.run(unit, cache, Diagnostics.create());

        assertAll(
                () -> assertThat(result.completed()).isFalse(),
                () -> assertThat(result.failure()).isNull(),
                () -> assertThat(computations).hasValue(1),
                () -> assertThat(cache.cachedResults()).isZero());
    }

    /**
     * Creates a simple named pass around one body.
     *
     * @param name stable name
     * @param body pass body
     * @return the pass
     */
    @NotNull
    private static Pass<TestUnit> pass(@NotNull final String name, @NotNull final PassBody body) {
        return new Pass<>() {
            /**
             * Returns the stable test name.
             *
             * @return the stable name
             */
            @NotNull
            @Override
            public String name() {
                return name;
            }

            /**
             * Runs the test pass body.
             *
             * @param context active pass context
             * @param unit current test unit
             * @return the preservation claim
             */
            @NotNull
            @Override
            public PreservedAnalyses run(@NotNull final PassContext<TestUnit> context,
                    @NotNull final TestUnit unit) {
                return body.run(context, unit);
            }
        };
    }

    /**
     * Creates a structural result based only on current CFG version.
     *
     * @param computations computation counter
     * @return the structural analysis
     */
    @NotNull
    private static Analysis<TestUnit, Long> versionAnalysis(@NotNull final AtomicInteger computations) {
        return new Analysis<>() {
            /**
             * Returns the stable test name.
             *
             * @return the stable name
             */
            @NotNull
            @Override
            public String name() {
                return "version";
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
            public Long compute(@NotNull final AnalysisContext<TestUnit> context,
                    @NotNull final TestUnit unit) {
                computations.incrementAndGet();
                return unit.cfg().version();
            }

            /**
             * Returns the test preservation sets.
             *
             * @return the declared sets
             */
            @NotNull
            @Override
            public Set<AnalysisSet> sets() {
                return Set.of(AnalysisSet.CFG_SHAPE);
            }
        };
    }

    /**
     * Creates an analysis whose fresh values only compare by identity.
     *
     * @return the identity-result analysis
     */
    @NotNull
    private static Analysis<TestUnit, Object> identityResultAnalysis() {
        return new Analysis<>() {
            /**
             * Returns the stable test name.
             *
             * @return the stable name
             */
            @NotNull
            @Override
            public String name() {
                return "identity";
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
            public Object compute(@NotNull final AnalysisContext<TestUnit> context,
                    @NotNull final TestUnit unit) {
                return new Object();
            }
        };
    }

    /**
     * Creates an analysis whose scratch recomputation can be made to fail.
     *
     * @param fail mutable failure flag
     * @return the controlled analysis
     */
    @NotNull
    private static Analysis<TestUnit, Integer> failsWhenEnabled(@NotNull final AtomicBoolean fail) {
        return new Analysis<>() {
            /**
             * Returns the stable test name.
             *
             * @return the stable name
             */
            @NotNull
            @Override
            public String name() {
                return "controlled";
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
                if (fail.get()) {
                    throw new IllegalStateException("cannot analyse");
                }
                return 1;
            }
        };
    }

    /**
     * Executes one verification-test pass body.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface PassBody {

        /**
         * Runs the body.
         *
         * @param context active context
         * @param unit current unit
         * @return preservation claim
         */
        @NotNull
        PreservedAnalyses run(@NotNull final PassContext<TestUnit> context, @NotNull final TestUnit unit);
    }
}
