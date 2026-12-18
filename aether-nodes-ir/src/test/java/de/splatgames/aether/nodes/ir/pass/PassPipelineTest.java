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

import de.splatgames.aether.nodes.control.BudgetDimension;
import de.splatgames.aether.nodes.control.BudgetExceededException;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.FatalDiagnosticException;
import de.splatgames.aether.nodes.ir.IrCodes;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies pass order, terminal states, instrumentation and failure mapping.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PassPipelineTest {

    @Test
    @DisplayName("a successful run preserves order timings and instrumentation order")
    void runsPassesInOrder() {
        final ArrayList<String> order = new ArrayList<>();
        final RecordingInstrumentation instrumentation = new RecordingInstrumentation();
        final PassPipeline<TestUnit> pipeline = PassPipeline.<TestUnit>builder()
                .add(pass("p1", (context, unit) -> {
                    order.add("p1");
                    return PreservedAnalyses.all();
                }))
                .add(pass("p2", (context, unit) -> {
                    order.add("p2");
                    return PreservedAnalyses.none();
                }))
                .instrumentation(instrumentation)
                .build();

        final PassRunResult result = pipeline.run(
                TestUnit.single("main"), AnalysisCache.create(TestUnit::id), Diagnostics.create());

        assertAll(
                () -> assertThat(result.completed()).isTrue(),
                () -> assertThat(result.cancelled()).isFalse(),
                () -> assertThat(result.failedPass()).isNull(),
                () -> assertThat(result.failure()).isNull(),
                () -> assertThat(result.timings()).extracting(timing -> timing.phase())
                        .containsExactly("p1", "p2"),
                () -> assertThat(result.timings()).allSatisfy(timing -> {
                    assertThat(timing.nanos()).isNotNegative();
                    assertThat(timing.units()).isZero();
                }),
                () -> assertThat(order).containsExactly("p1", "p2"),
                () -> assertThat(instrumentation.events()).containsExactly(
                        "beforePass:p1", "afterPass:p1", "beforePass:p2", "afterPass:p2"),
                () -> assertThat(result.toString()).isEqualTo("PassRunResult[completed=true, passes=2]"));
    }

    @Test
    @DisplayName("an unexpected pass failure emits AN0551 stops and clears all unit analyses")
    void mapsUnexpectedFailure() {
        final RecordingInstrumentation instrumentation = new RecordingInstrumentation();
        final AnalysisCache<TestUnit> cache = AnalysisCache.create(TestUnit::id);
        final CountingAnalysis analysis = new CountingAnalysis("count");
        final TestUnit unit = TestUnit.single("main");
        cache.get(analysis, unit);
        final Diagnostics diagnostics = Diagnostics.create();
        final PassPipeline<TestUnit> pipeline = PassPipeline.<TestUnit>builder()
                .add(pass("fold-constants", (context, current) -> {
                    throw new IllegalStateException();
                }))
                .add(pass("unreached", (context, current) -> PreservedAnalyses.all()))
                .instrumentation(instrumentation)
                .build();

        final PassRunResult result = pipeline.run(unit, cache, diagnostics);
        final Diagnostic diagnostic = diagnostics.snapshot().get(0);

        assertAll(
                () -> assertThat(result.completed()).isFalse(),
                () -> assertThat(result.cancelled()).isFalse(),
                () -> assertThat(result.failedPass()).isEqualTo("fold-constants"),
                () -> assertThat(result.failure()).isInstanceOf(IllegalStateException.class),
                () -> assertThat(result.toString()).isEqualTo(
                        "PassRunResult[completed=false, failedPass=fold-constants, "
                                + "failure=java.lang.IllegalStateException]"),
                () -> assertThat(result.timings()).hasSize(1),
                () -> assertThat(cache.cachedResults()).isZero(),
                () -> assertThat(diagnostic.code()).isSameAs(IrCodes.PASS_FAILED),
                () -> assertThat(diagnostic.message().toPlainString()).isEqualTo(
                        "pass `fold-constants` threw `java.lang.IllegalStateException`: no message"),
                () -> assertThat(instrumentation.events()).containsExactly(
                        "beforePass:fold-constants", "afterPassFailed:fold-constants"));
    }

    @Test
    @DisplayName("a null pass result is converted to the same failed-pass state")
    void rejectsNullPassResult() {
        final Diagnostics diagnostics = Diagnostics.create();
        final PassPipeline<TestUnit> pipeline = PassPipeline.<TestUnit>builder()
                .add(pass("fold-constants", (context, unit) -> null))
                .build();

        final PassRunResult result = pipeline.run(
                TestUnit.single("main"), AnalysisCache.create(TestUnit::id), diagnostics);

        assertAll(
                () -> assertThat(result.failure()).isInstanceOf(IllegalStateException.class)
                        .hasMessage("pass fold-constants returned null"),
                () -> assertThat(diagnostics.snapshot().get(0).message().toPlainString()).isEqualTo(
                        "pass `fold-constants` threw `java.lang.IllegalStateException`: "
                                + "pass fold-constants returned null"));
    }

    @Test
    @DisplayName("VirtualMachineError propagates unchanged after clearing the unit cache")
    void propagatesVirtualMachineError() {
        final AnalysisCache<TestUnit> cache = AnalysisCache.create(TestUnit::id);
        final TestUnit unit = TestUnit.single("main");
        cache.get(new CountingAnalysis("count"), unit);
        final TestVmError failure = new TestVmError();
        final PassPipeline<TestUnit> pipeline = PassPipeline.<TestUnit>builder()
                .add(pass("fatal-vm", (context, current) -> {
                    throw failure;
                }))
                .build();

        assertAll(
                () -> assertThatThrownBy(() -> pipeline.run(unit, cache, Diagnostics.create()))
                        .isSameAs(failure),
                () -> assertThat(cache.cachedResults()).isZero());
    }

    @Test
    @DisplayName("budget and fatal diagnostic aborts stop without AN0551")
    void mapsExpectedAbortsWithoutPassDiagnostic() {
        final BudgetExceededException budget = new BudgetExceededException(BudgetDimension.STEPS, 10, "pass");
        final Diagnostics budgetDiagnostics = Diagnostics.create();
        final PassRunResult budgetResult = PassPipeline.<TestUnit>builder()
                .add(pass("budget", (context, unit) -> {
                    throw budget;
                }))
                .build()
                .run(TestUnit.single("budget"), AnalysisCache.create(TestUnit::id), budgetDiagnostics);

        final Diagnostics fatalDiagnostics = Diagnostics.create();
        final FatalDiagnosticException fatal = fatal(fatalDiagnostics);
        final PassRunResult fatalResult = PassPipeline.<TestUnit>builder()
                .add(pass("fatal", (context, unit) -> {
                    throw fatal;
                }))
                .build()
                .run(TestUnit.single("fatal"), AnalysisCache.create(TestUnit::id), fatalDiagnostics);

        assertAll(
                () -> assertThat(budgetResult.failure()).isSameAs(budget),
                () -> assertThat(budgetDiagnostics.snapshot()).isEmpty(),
                () -> assertThat(fatalResult.failure()).isSameAs(fatal),
                () -> assertThat(fatalDiagnostics.snapshot()).hasSize(1),
                () -> assertThat(fatalDiagnostics.snapshot().get(0).message().toPlainString())
                        .isEqualTo("fatal"));
    }

    @Test
    @DisplayName("cancellation between passes names the pass that was about to start")
    void cancelsBetweenPasses() {
        final CancellationSource source = CancellationSource.create();
        final PassPipeline<TestUnit> pipeline = PassPipeline.<TestUnit>builder()
                .add(pass("first", (context, unit) -> {
                    source.cancel();
                    return PreservedAnalyses.all();
                }))
                .add(pass("second", (context, unit) -> PreservedAnalyses.all()))
                .build();

        final PassRunResult result = pipeline.run(
                TestUnit.single("main"),
                AnalysisCache.create(TestUnit::id),
                Diagnostics.create(),
                source.token());
        source.close();

        assertAll(
                () -> assertThat(result.completed()).isFalse(),
                () -> assertThat(result.cancelled()).isTrue(),
                () -> assertThat(result.failedPass()).isEqualTo("second"),
                () -> assertThat(result.failure()).isInstanceOf(CancelledException.class),
                () -> assertThat(result.timings()).extracting(timing -> timing.phase())
                        .containsExactly("first"));
    }

    @Test
    @DisplayName("cancellation raised inside a pass records a timing and no AN0551")
    void cancelsInsidePass() {
        final Diagnostics diagnostics = Diagnostics.create();
        final PassPipeline<TestUnit> pipeline = PassPipeline.<TestUnit>builder()
                .add(pass("cancel", (context, unit) -> {
                    throw CancelledException.shared();
                }))
                .build();

        final PassRunResult result = pipeline.run(
                TestUnit.single("main"), AnalysisCache.create(TestUnit::id), diagnostics);

        assertAll(
                () -> assertThat(result.cancelled()).isTrue(),
                () -> assertThat(result.failedPass()).isEqualTo("cancel"),
                () -> assertThat(result.timings()).hasSize(1),
                () -> assertThat(diagnostics.snapshot()).isEmpty());
    }

    @Test
    @DisplayName("cancellation inside a pass closes the instrumentation event pair")
    void closesInstrumentationAfterCancellationInsidePass() {
        final RecordingInstrumentation instrumentation = new RecordingInstrumentation();
        final PassPipeline<TestUnit> pipeline = PassPipeline.<TestUnit>builder()
                .add(pass("cancel", (context, unit) -> {
                    throw CancelledException.shared();
                }))
                .instrumentation(instrumentation)
                .build();

        final PassRunResult result = pipeline.run(
                TestUnit.single("main"), AnalysisCache.create(TestUnit::id), Diagnostics.create());

        assertAll(
                () -> assertThat(result.cancelled()).isTrue(),
                () -> assertThat(instrumentation.events())
                        .containsExactly("beforePass:cancel", "afterPassFailed:cancel"));
    }

    @Test
    @DisplayName("a positive structural verifier count stops without AN0551 and clears analyses")
    void stopsOnStructuralVerification() {
        final AnalysisCache<TestUnit> cache = AnalysisCache.create(TestUnit::id);
        final TestUnit unit = TestUnit.single("main");
        cache.get(new CountingAnalysis("count"), unit);
        final Diagnostics diagnostics = Diagnostics.create();
        final PassPipeline<TestUnit> pipeline = PassPipeline.<TestUnit>builder()
                .add(pass("mutate", (context, current) -> PreservedAnalyses.all()))
                .verifyAfterEachPass((current, collector) -> 1)
                .build();

        final PassRunResult result = pipeline.run(unit, cache, diagnostics);

        assertAll(
                () -> assertThat(result.completed()).isFalse(),
                () -> assertThat(result.failedPass()).isEqualTo("mutate"),
                () -> assertThat(result.failure()).isNull(),
                () -> assertThat(cache.cachedResults()).isZero(),
                () -> assertThat(diagnostics.snapshot()).isEmpty());
    }

    @Test
    @DisplayName("null and negative structural verifier counts fail the completed pass")
    void rejectsInvalidStructuralVerifierCounts() {
        final Diagnostics nullDiagnostics = Diagnostics.create();
        final Diagnostics negativeDiagnostics = Diagnostics.create();
        final PassRunResult nullResult = PassPipeline.<TestUnit>builder()
                .add(pass("null-verifier", (context, unit) -> PreservedAnalyses.all()))
                .verifyAfterEachPass((current, collector) -> null)
                .build()
                .run(TestUnit.single("null"), AnalysisCache.create(TestUnit::id), nullDiagnostics);
        final PassRunResult negativeResult = PassPipeline.<TestUnit>builder()
                .add(pass("negative-verifier", (context, unit) -> PreservedAnalyses.all()))
                .verifyAfterEachPass((current, collector) -> -3)
                .build()
                .run(TestUnit.single("negative"), AnalysisCache.create(TestUnit::id), negativeDiagnostics);

        assertAll(
                () -> assertThat(nullResult.failure()).isInstanceOf(IllegalStateException.class)
                        .hasMessage("the verifier of pass null-verifier returned null"),
                () -> assertThat(nullDiagnostics.snapshot().get(0).message().toPlainString()).isEqualTo(
                        "pass `null-verifier` threw `java.lang.IllegalStateException`: "
                                + "the verifier of pass null-verifier returned null"),
                () -> assertThat(negativeResult.failure()).isInstanceOf(IllegalStateException.class)
                        .hasMessage("the verifier of pass negative-verifier returned a negative count: -3"),
                () -> assertThat(negativeDiagnostics.snapshot().get(0).message().toPlainString()).isEqualTo(
                        "pass `negative-verifier` threw `java.lang.IllegalStateException`: "
                                + "the verifier of pass negative-verifier returned a negative count: -3"));
    }

    @Test
    @DisplayName("an empty pipeline completes without checking an already cancelled token")
    void allowsEmptyPipeline() {
        final CancellationSource source = CancellationSource.create();
        source.cancel();
        final PassPipeline<TestUnit> pipeline = PassPipeline.<TestUnit>builder().build();
        final AnalysisCache<TestUnit> cache = AnalysisCache.create(TestUnit::id);
        final CountingAnalysis analysis = new CountingAnalysis("count");
        final TestUnit unit = TestUnit.single("main");
        final CountingAnalysis.Value cached = cache.get(analysis, unit);

        final PassRunResult result = pipeline.run(unit, cache, Diagnostics.create(), source.token());
        source.close();

        assertAll(
                () -> assertThat(result.completed()).isTrue(),
                () -> assertThat(result.timings()).isEmpty(),
                () -> assertThat(cache.cached(analysis, unit)).isSameAs(cached));
    }

    @Test
    @DisplayName("duplicate names run twice and builder snapshots remain independent")
    void supportsDuplicateNamesAndBuilderReuse() {
        final AtomicReference<Integer> runs = new AtomicReference<>(0);
        final Pass<TestUnit> repeated = pass("repeat", (context, unit) -> {
            runs.set(runs.get() + 1);
            return PreservedAnalyses.none();
        });
        final PassPipeline.Builder<TestUnit> builder = PassPipeline.<TestUnit>builder().add(repeated);
        final PassPipeline<TestUnit> first = builder.build();
        final PassPipeline<TestUnit> second = builder.add(repeated).build();
        final TestUnit unit = TestUnit.single("main");

        final PassRunResult firstResult = first.run(
                unit, AnalysisCache.create(TestUnit::id), Diagnostics.create());
        final PassRunResult secondResult = second.run(
                unit, AnalysisCache.create(TestUnit::id), Diagnostics.create());

        assertAll(
                () -> assertThat(first.passNames()).containsExactly("repeat"),
                () -> assertThat(second.passNames()).containsExactly("repeat", "repeat"),
                () -> assertThat(firstResult.timings()).hasSize(1),
                () -> assertThat(secondResult.timings()).hasSize(2),
                () -> assertThat(runs.get()).isEqualTo(3));
    }

    @Test
    @DisplayName("a changing pass name is captured once when added")
    void capturesPassNameAtAdd() {
        final MutableNamePass pass = new MutableNamePass("captured");
        final PassPipeline<TestUnit> pipeline = PassPipeline.<TestUnit>builder().add(pass).build();
        pass.name("changed");

        final PassRunResult result = pipeline.run(
                TestUnit.single("main"), AnalysisCache.create(TestUnit::id), Diagnostics.create());

        assertAll(
                () -> assertThat(pipeline.passNames()).containsExactly("captured"),
                () -> assertThat(result.timings()).extracting(timing -> timing.phase())
                        .containsExactly("captured"));
    }

    @Test
    @DisplayName("builder add rejects null passes and invalid captured names")
    void rejectsInvalidPassNames() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> PassPipeline.builder().add(null))
                        .withMessage("pass"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> PassPipeline.<TestUnit>builder()
                                .add(pass(" ", (context, unit) -> PreservedAnalyses.none())))
                        .withMessage("pass name must not be blank"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> PassPipeline.builder().add(new NullNamePass()))
                        .withMessageContaining("returned a null name"));
    }

    @Test
    @DisplayName("a finished diagnostics collector is rejected before a pass runs")
    void rejectsFinishedDiagnostics() {
        final Diagnostics diagnostics = Diagnostics.create();
        diagnostics.finish();
        final AtomicReference<Boolean> ran = new AtomicReference<>(false);
        final PassPipeline<TestUnit> pipeline = PassPipeline.<TestUnit>builder()
                .add(pass("never", (context, unit) -> {
                    ran.set(true);
                    return PreservedAnalyses.none();
                }))
                .build();

        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> pipeline.run(
                                TestUnit.single("main"), AnalysisCache.create(TestUnit::id), diagnostics))
                        .withMessage("the supplied diagnostic collector is already finished"),
                () -> assertThat(ran.get()).isFalse());
    }

    @Test
    @DisplayName("every retained pass-context method fails after the pass returns")
    void invalidatesPassContext() {
        final AtomicReference<PassContext<TestUnit>> captured = new AtomicReference<>();
        final PassPipeline<TestUnit> pipeline = PassPipeline.<TestUnit>builder()
                .add(pass("capture", (context, unit) -> {
                    captured.set(context);
                    return PreservedAnalyses.none();
                }))
                .build();
        pipeline.run(TestUnit.single("main"), AnalysisCache.create(TestUnit::id), Diagnostics.create());
        final PassContext<TestUnit> context = captured.get();

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(context::analyses)
                        .withMessage("the pass context of capture is no longer valid"),
                () -> assertThatIllegalStateException().isThrownBy(context::diagnostics)
                        .withMessage("the pass context of capture is no longer valid"),
                () -> assertThatIllegalStateException().isThrownBy(context::cancellation)
                        .withMessage("the pass context of capture is no longer valid"),
                () -> assertThatIllegalStateException().isThrownBy(context::executor)
                        .withMessage("the pass context of capture is no longer valid"));
    }

    @Test
    @DisplayName("a retained pass context rejects access from another thread after the pass returns")
    void invalidatesPassContextAcrossThreads() throws InterruptedException {
        final AtomicReference<PassContext<TestUnit>> captured = new AtomicReference<>();
        final PassPipeline<TestUnit> pipeline = PassPipeline.<TestUnit>builder()
                .add(pass("capture", (context, unit) -> {
                    captured.set(context);
                    return PreservedAnalyses.none();
                }))
                .build();
        pipeline.run(TestUnit.single("main"), AnalysisCache.create(TestUnit::id), Diagnostics.create());
        final PassContext<TestUnit> context = captured.get();
        final AtomicReference<Throwable> observed = new AtomicReference<>();
        final Thread worker = Thread.ofPlatform().start(() -> {
            try {
                context.analyses();
            } catch (final Throwable thrown) {
                observed.set(thrown);
            }
        });

        worker.join();

        assertThat(observed.get()).isInstanceOf(IllegalStateException.class)
                .hasMessage("the pass context of capture is no longer valid");
    }

    @Test
    @DisplayName("failure instrumentation observes an already invalidated pass context")
    void invalidatesPassContextBeforeFailureInstrumentation() {
        final AtomicReference<PassContext<TestUnit>> captured = new AtomicReference<>();
        final AtomicReference<Throwable> observed = new AtomicReference<>();
        final PassInstrumentation instrumentation = new PassInstrumentation() {
            @Override
            public void afterPassFailed(@NotNull final String pass,
                    @NotNull final Object unit,
                    @NotNull final Throwable failure) {
                try {
                    captured.get().analyses();
                } catch (final Throwable thrown) {
                    observed.set(thrown);
                }
            }
        };
        final PassPipeline<TestUnit> pipeline = PassPipeline.<TestUnit>builder()
                .add(pass("failure", (context, unit) -> {
                    captured.set(context);
                    throw new IllegalStateException("boom");
                }))
                .instrumentation(instrumentation)
                .build();

        final PassRunResult result = pipeline.run(
                TestUnit.single("main"), AnalysisCache.create(TestUnit::id), Diagnostics.create());

        assertAll(
                () -> assertThat(result.failure()).isInstanceOf(IllegalStateException.class)
                        .hasMessage("boom"),
                () -> assertThat(observed.get()).isInstanceOf(IllegalStateException.class)
                        .hasMessage("the pass context of failure is no longer valid"));
    }

    @Test
    @DisplayName("an instrumentation hook failure propagates unchanged and clears analyses")
    void propagatesHookFailure() {
        final IllegalStateException hookFailure = new IllegalStateException("observer");
        final PassInstrumentation instrumentation = new PassInstrumentation() {
            @Override
            public void beforePass(@NotNull final String pass, @NotNull final Object unit) {
                throw hookFailure;
            }
        };
        final AnalysisCache<TestUnit> cache = AnalysisCache.create(TestUnit::id);
        final TestUnit unit = TestUnit.single("main");
        cache.get(new CountingAnalysis("count"), unit);
        final Diagnostics diagnostics = Diagnostics.create();
        final PassPipeline<TestUnit> pipeline = PassPipeline.<TestUnit>builder()
                .add(pass("pass", (context, current) -> PreservedAnalyses.none()))
                .instrumentation(instrumentation)
                .build();

        assertAll(
                () -> assertThatThrownBy(() -> pipeline.run(unit, cache, diagnostics)).isSameAs(hookFailure),
                () -> assertThat(cache.cachedResults()).isZero(),
                () -> assertThat(diagnostics.snapshot()).isEmpty());
    }

    /**
     * Creates a simple named pass around one test body.
     *
     * @param name stable name
     * @param body body callback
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
     * Creates one already-emitted fatal diagnostic exception.
     *
     * @param diagnostics collector that receives the fatal diagnostic
     * @return the stackless fatal exception
     */
    @NotNull
    private static FatalDiagnosticException fatal(@NotNull final Diagnostics diagnostics) {
        final Diagnostic diagnostic = Diagnostic.builder(
                        Severity.BUG,
                        MessageTemplate.of("fatal").bind())
                .build();
        return diagnostics.fatal(diagnostic);
    }

    /**
     * Executes one test pass body.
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
         * @return preservation claim, including deliberate {@code null} contract violations
         */
        @NotNull
        PreservedAnalyses run(@NotNull final PassContext<TestUnit> context, @NotNull final TestUnit unit);
    }

    /**
     * Supplies a mutable name to prove builder-time capture.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MutableNamePass implements Pass<TestUnit> {

        /**
         * Current user-visible name.
         */
        @NotNull
        private String name;

        /**
         * Creates a pass with one initial name.
         *
         * @param name initial name
         */
        private MutableNamePass(@NotNull final String name) {
            this.name = name;
        }

        /**
         * Replaces the name after a pipeline captures it.
         *
         * @param name replacement name
         */
        private void name(@NotNull final String name) {
            this.name = name;
        }

        /**
         * Returns the current mutable name.
         *
         * @return current name
         */
        @NotNull
        @Override
        public String name() {
            return this.name;
        }

        /**
         * Performs no mutation.
         *
         * @param context active context
         * @param unit current unit
         * @return all analyses preserved
         */
        @NotNull
        @Override
        public PreservedAnalyses run(@NotNull final PassContext<TestUnit> context,
                @NotNull final TestUnit unit) {
            return PreservedAnalyses.all();
        }
    }

    /**
     * Deliberately violates the non-null pass-name contract.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NullNamePass implements Pass<Object> {

        /**
         * Returns a deliberate null.
         *
         * @return {@code null}
         */
        @NotNull
        @SuppressWarnings("NullAway")
        @Override
        public String name() {
            return null;
        }

        /**
         * Provides an unreachable body.
         *
         * @param context active context
         * @param unit current unit
         * @return no analyses preserved
         */
        @NotNull
        @Override
        public PreservedAnalyses run(@NotNull final PassContext<Object> context,
                @NotNull final Object unit) {
            return PreservedAnalyses.none();
        }
    }

    /**
     * Distinguishes fatal VM propagation from ordinary pass failures.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TestVmError extends VirtualMachineError {

        /**
         * Serialization identity for the test error.
         */
        private static final long serialVersionUID = 1L;
    }
}
