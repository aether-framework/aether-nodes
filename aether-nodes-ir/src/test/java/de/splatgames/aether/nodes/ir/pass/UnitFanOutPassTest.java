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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.ir.IrCodes;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Phaser;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies fan-out ordering, cache isolation, executor fallback and deterministic failure selection.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class UnitFanOutPassTest {

    /**
     * Number of deterministic failure-order repetitions.
     */
    private static final int FAILURE_STABILITY_RUNS = 32;

    @Test
    @DisplayName("sequential fan-out runs every inner unit in list order and preserves no outer analysis")
    void runsSequentiallyInUnitOrder() {
        final ArrayList<String> order = new ArrayList<>();
        final PassPipeline<TestUnit> inner = PassPipeline.<TestUnit>builder()
                .add(pass("inner", (context, unit) -> {
                    order.add(unit.id());
                    return PreservedAnalyses.all();
                }))
                .build();
        final AnalysisCache<TestUnit> innerCache = AnalysisCache.create(TestUnit::id);
        final Pass<Module> fanOut = PassPipeline.forEachUnit(
                "optimize-module", Module::units, inner, innerCache);
        final Module module = module("module", 3);
        final AnalysisCache<Module> outerCache = AnalysisCache.create(Module::name);
        final Analysis<Module, Integer> outerAnalysis = moduleSizeAnalysis();
        outerCache.get(outerAnalysis, module);
        final PassPipeline<Module> outer = PassPipeline.<Module>builder().add(fanOut).build();

        final PassRunResult result = outer.run(module, outerCache, Diagnostics.create());

        assertAll(
                () -> assertThat(result.completed()).isTrue(),
                () -> assertThat(order).containsExactly("u0", "u1", "u2"),
                () -> assertThat(outerCache.cached(outerAnalysis, module)).isNull());
    }

    @Test
    @DisplayName("null unit lists and elements fail while an empty list is a completed no-op")
    void handlesNullAndEmptyUnitLists() {
        final PassPipeline<TestUnit> inner = PassPipeline.<TestUnit>builder().build();
        final AnalysisCache<TestUnit> innerCache = AnalysisCache.create(TestUnit::id);
        final Module module = module("module", 0);
        final PassRunResult nullList = runFanOut(
                PassPipeline.forEachUnit("null-list", ignored -> null, inner, innerCache), module);
        final PassRunResult nullElement = runFanOut(
                PassPipeline.forEachUnit("null-element", ignored -> listWithNull(), inner, innerCache), module);
        final PassRunResult empty = runFanOut(
                PassPipeline.forEachUnit("empty", ignored -> List.of(), inner, innerCache), module);

        assertAll(
                () -> assertThat(nullList.failure()).isInstanceOf(IllegalStateException.class)
                        .hasMessage("the unit function of pass null-list returned null"),
                () -> assertThat(nullElement.failure()).isInstanceOf(IllegalStateException.class)
                        .hasMessage("the unit function of pass null-element returned null at index 1"),
                () -> assertThat(empty.completed()).isTrue());
    }

    @Test
    @DisplayName("fan-out copies a list through its iterator rather than indexed access")
    void copiesUnitListsThroughTheirIterator() {
        final AtomicInteger runs = new AtomicInteger();
        final List<TestUnit> units = new IteratorOnlyList<>(List.of(
                TestUnit.single("first"), TestUnit.single("second")));
        final PassPipeline<TestUnit> inner = PassPipeline.<TestUnit>builder()
                .add(pass("inner", (context, unit) -> {
                    runs.incrementAndGet();
                    return PreservedAnalyses.none();
                }))
                .build();
        final Pass<List<TestUnit>> fanOut = PassPipeline.forEachUnit(
                "fan-out", current -> current, inner, AnalysisCache.create(TestUnit::id));
        final PassRunResult result = PassPipeline.<List<TestUnit>>builder()
                .add(fanOut)
                .build()
                .run(units, AnalysisCache.create(ignored -> "outer"), Diagnostics.create());

        assertAll(
                () -> assertThat(result.completed()).isTrue(),
                () -> assertThat(runs).hasValue(2));
    }

    @Test
    @DisplayName("duplicate stable ids are rejected before any inner pass starts")
    void rejectsDuplicateUnitIdsBeforeRunning() {
        final AtomicInteger runs = new AtomicInteger();
        final PassPipeline<TestUnit> inner = PassPipeline.<TestUnit>builder()
                .add(pass("inner", (context, unit) -> {
                    runs.incrementAndGet();
                    return PreservedAnalyses.none();
                }))
                .build();
        final Module module = new Module("module", List.of(
                TestUnit.single("same"),
                TestUnit.diamond("other"),
                TestUnit.loop("same")));
        final Pass<Module> fanOut = PassPipeline.forEachUnit(
                "optimize-module", Module::units, inner, AnalysisCache.create(TestUnit::id));

        final PassRunResult result = runFanOut(fanOut, module);

        assertAll(
                () -> assertThat(result.failure()).isInstanceOf(IllegalStateException.class)
                        .hasMessage("pass optimize-module received two units with the id \"same\" at indexes 0 and 2"),
                () -> assertThat(runs).hasValue(0));
    }

    @Test
    @DisplayName("an inner failure stops later sequential units and is reported by inner and outer passes")
    void propagatesSequentialInnerFailure() {
        final ArrayList<String> order = new ArrayList<>();
        final PassPipeline<TestUnit> inner = PassPipeline.<TestUnit>builder()
                .add(pass("inner", (context, unit) -> {
                    order.add(unit.id());
                    if (unit.id().equals("u7")) {
                        throw new IllegalStateException("unit seven");
                    }
                    return PreservedAnalyses.none();
                }))
                .build();
        final Module module = module("module", 10);
        final Pass<Module> fanOut = PassPipeline.forEachUnit(
                "optimize-module", Module::units, inner, AnalysisCache.create(TestUnit::id));
        final Diagnostics diagnostics = Diagnostics.create();
        final PassRunResult result = PassPipeline.<Module>builder().add(fanOut).build().run(
                module, AnalysisCache.create(Module::name), diagnostics);

        assertAll(
                () -> assertThat(order).containsExactly(
                        "u0", "u1", "u2", "u3", "u4", "u5", "u6", "u7"),
                () -> assertThat(result.failure()).isInstanceOf(IllegalStateException.class)
                        .hasMessage("unit seven"),
                () -> assertThat(diagnostics.snapshot())
                        .extracting(value -> value.code())
                        .containsExactly(IrCodes.PASS_FAILED, IrCodes.PASS_FAILED),
                () -> assertThat(diagnostics.snapshot())
                        .extracting(value -> value.message().toPlainString())
                        .containsExactly(
                                "pass `inner` threw `java.lang.IllegalStateException`: unit seven",
                                "pass `optimize-module` threw `java.lang.IllegalStateException`: unit seven"));
    }

    @Test
    @DisplayName("reverse executor completion still joins diagnostics in unit-index order")
    void joinsConcurrentDiagnosticsInIndexOrder() {
        final PassPipeline<TestUnit> inner = PassPipeline.<TestUnit>builder()
                .add(pass("report", (context, unit) -> {
                    context.diagnostics().error("from " + unit.id());
                    return PreservedAnalyses.none();
                }))
                .build();
        final Module module = module("module", 3);
        final Pass<Module> fanOut = PassPipeline.forEachUnit(
                "fan-out", Module::units, inner, AnalysisCache.create(TestUnit::id));
        final Diagnostics diagnostics = Diagnostics.create();
        final PassPipeline<Module> outer = PassPipeline.<Module>builder()
                .add(fanOut)
                .executor(new ShuffledExecutor(3))
                .build();

        final PassRunResult result = outer.run(module, AnalysisCache.create(Module::name), diagnostics);

        assertAll(
                () -> assertThat(result.completed()).isTrue(),
                () -> assertThat(diagnostics.snapshot())
                        .extracting(value -> value.message().toPlainString())
                        .containsExactly("from u0", "from u1", "from u2"));
    }

    @Test
    @DisplayName("the lowest-index ordinary concurrent failure is selected after all tasks finish")
    void selectsLowestIndexConcurrentFailure() {
        final Phaser barrier = new Phaser(3);
        final AtomicInteger completed = new AtomicInteger();
        final PassPipeline<TestUnit> inner = PassPipeline.<TestUnit>builder()
                .add(pass("fail", (context, unit) -> {
                    barrier.arriveAndAwaitAdvance();
                    completed.incrementAndGet();
                    throw new IllegalStateException("failure " + unit.id());
                }))
                .build();
        final Module module = module("module", 3);
        final Pass<Module> fanOut = PassPipeline.forEachUnit(
                "fan-out", Module::units, inner, AnalysisCache.create(TestUnit::id));

        try (ExecutorService executor = Executors.newFixedThreadPool(3)) {
            final PassRunResult result = PassPipeline.<Module>builder()
                    .add(fanOut)
                    .executor(executor)
                    .build()
                    .run(module, AnalysisCache.create(Module::name), Diagnostics.create());

            assertAll(
                    () -> assertThat(result.failure()).isInstanceOf(IllegalStateException.class)
                            .hasMessage("failure u0"),
                    () -> assertThat(completed).hasValue(3));
        }
    }

    @Test
    @DisplayName("a lower-index failure remains selected after a higher-index sibling triggers cancellation")
    void selectsLowerFailureAfterHigherSiblingCancellation() {
        for (int repetition = 0; repetition < FAILURE_STABILITY_RUNS; repetition++) {
            final CountDownLatch lowerStarted = new CountDownLatch(1);
            final CountDownLatch higherFailureCaptured = new CountDownLatch(1);
            final AtomicInteger submissions = new AtomicInteger();
            final IllegalStateException lower = new IllegalStateException("lower " + repetition);
            final IllegalArgumentException higher = new IllegalArgumentException("higher " + repetition);
            final Executor executor = command -> {
                final int submission = submissions.getAndIncrement();
                if (submission == 0) {
                    Thread.ofVirtual().start(command);
                    await(lowerStarted);
                } else if (submission == 1) {
                    command.run();
                    higherFailureCaptured.countDown();
                } else {
                    command.run();
                }
            };
            final PassPipeline<TestUnit> inner = PassPipeline.<TestUnit>builder()
                    .add(pass("fail", (context, unit) -> {
                        if (unit.id().equals("u0")) {
                            lowerStarted.countDown();
                            await(higherFailureCaptured);
                            context.cancellation().checkCancelled();
                            throw lower;
                        }
                        if (unit.id().equals("u1")) {
                            throw higher;
                        }
                        context.cancellation().checkCancelled();
                        return PreservedAnalyses.none();
                    }))
                    .build();
            final Pass<Module> fanOut = PassPipeline.forEachUnit(
                    "fan-out", Module::units, inner, AnalysisCache.create(TestUnit::id));

            final PassRunResult result = PassPipeline.<Module>builder()
                    .add(fanOut)
                    .executor(executor)
                    .build()
                    .run(module("module", 3), AnalysisCache.create(Module::name), Diagnostics.create());

            assertThat(result.failure()).as("repetition %s", repetition).isSameAs(lower);
        }
    }

    @Test
    @DisplayName("a lower-index ordinary failure outranks a higher-index virtual machine error")
    void selectsLowerFailureBeforeHigherVirtualMachineError() {
        final TestVmError higher = new TestVmError();
        final AtomicInteger submissions = new AtomicInteger();
        final Executor executor = command -> {
            if (submissions.getAndIncrement() != 0) {
                command.run();
            }
        };
        final PassPipeline<TestUnit> inner = PassPipeline.<TestUnit>builder()
                .add(pass("fail", (context, unit) -> {
                    if (unit.id().equals("u0")) {
                        throw new IllegalStateException("lower failure");
                    }
                    throw higher;
                }))
                .build();
        final Pass<Module> fanOut = PassPipeline.forEachUnit(
                "fan-out", Module::units, inner, AnalysisCache.create(TestUnit::id));
        final PassPipeline<Module> outer = PassPipeline.<Module>builder()
                .add(fanOut)
                .executor(executor)
                .build();

        final PassRunResult result = outer.run(
                module("module", 2), AnalysisCache.create(Module::name), Diagnostics.create());

        assertThat(result.failure()).isInstanceOf(IllegalStateException.class).hasMessage("lower failure");
    }

    @Test
    @DisplayName("a concurrent task failure preserves an interruption of the submitting thread")
    void preservesInterruptionWhenConcurrentTaskFails() throws InterruptedException {
        final CountDownLatch entered = new CountDownLatch(3);
        final CountDownLatch release = new CountDownLatch(1);
        final CountDownLatch returned = new CountDownLatch(1);
        final Semaphore claimed = new Semaphore(0);
        final AtomicReference<PassRunResult> result = new AtomicReference<>();
        final AtomicReference<Boolean> interrupted = new AtomicReference<>();
        final AtomicReference<Throwable> runnerFailure = new AtomicReference<>();
        final PassPipeline<TestUnit> inner = PassPipeline.<TestUnit>builder()
                .add(pass("fail", (context, unit) -> {
                    entered.countDown();
                    claimed.release();
                    try {
                        release.await();
                    } catch (final InterruptedException unexpected) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError("worker was interrupted", unexpected);
                    }
                    if (unit.id().equals("u0")) {
                        throw new IllegalStateException("unit zero");
                    }
                    return PreservedAnalyses.none();
                }))
                .build();
        final Pass<Module> fanOut = PassPipeline.forEachUnit(
                "fan-out", Module::units, inner, AnalysisCache.create(TestUnit::id));
        final Executor executor = command -> {
            Thread.ofPlatform().start(command);
            claimed.acquireUninterruptibly();
        };
        final Thread runner = Thread.ofPlatform().unstarted(() -> {
            try {
                result.set(PassPipeline.<Module>builder()
                        .add(fanOut)
                        .executor(executor)
                        .build()
                        .run(module("module", 3), AnalysisCache.create(Module::name), Diagnostics.create()));
                interrupted.set(Thread.currentThread().isInterrupted());
            } catch (final Throwable thrown) {
                runnerFailure.set(thrown);
            } finally {
                returned.countDown();
            }
        });

        runner.start();
        try {
            assertThat(entered.await(60, TimeUnit.SECONDS)).isTrue();
            runner.interrupt();
            release.countDown();

            assertThat(returned.await(60, TimeUnit.SECONDS)).isTrue();
            assertAll(
                    () -> assertThat(runnerFailure).hasValue(null),
                    () -> assertThat(result.get().failure()).isInstanceOf(IllegalStateException.class)
                            .hasMessage("unit zero"),
                    () -> assertThat(interrupted).hasValue(true));
        } finally {
            release.countDown();
            runner.interrupt();
            returned.await(60, TimeUnit.SECONDS);
        }
    }

    @Test
    @DisplayName("a diagnostics join failure is reported before a completed inner failure")
    void reportsDiagnosticsJoinFailureBeforeInnerFailure() {
        final Diagnostics diagnostics = Diagnostics.create();
        final PassPipeline<TestUnit> inner = PassPipeline.<TestUnit>builder()
                .add(pass("fail", (context, unit) -> {
                    throw new IllegalStateException("inner failure");
                }))
                .build();
        final Pass<Module> fanOut = PassPipeline.forEachUnit(
                "fan-out", Module::units, inner, AnalysisCache.create(TestUnit::id));
        final Executor executor = command -> {
            diagnostics.finish();
            command.run();
        };
        final RunPassContext<Module> context = new RunPassContext<>(
                AnalysisCache.create(Module::name),
                diagnostics,
                Cancellation.NONE,
                executor,
                null,
                null,
                "fan-out");

        assertThatThrownBy(() -> fanOut.run(context, module("module", 1)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("diagnostics collector is not open: finished");
    }

    @Test
    @DisplayName("the inner and outer analysis caches must be different objects")
    void rejectsOneCacheForBothFanOutLevels() {
        final AnalysisCache<TestUnit> shared = AnalysisCache.create(TestUnit::id);
        final Pass<TestUnit> fanOut = PassPipeline.forEachUnit(
                "fan-out",
                unit -> List.of(unit),
                PassPipeline.<TestUnit>builder().build(),
                shared);

        final PassRunResult result = PassPipeline.<TestUnit>builder()
                .add(fanOut)
                .build()
                .run(TestUnit.single("main"), shared, Diagnostics.create());

        assertThat(result.failure()).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the inner and outer analysis caches of pass fan-out must be different objects");
    }

    @Test
    @DisplayName("a saturated single-thread executor cannot deadlock fan-out")
    void completesInlineOnSaturatedExecutor() throws InterruptedException {
        final CountDownLatch blockerStarted = new CountDownLatch(1);
        final CountDownLatch releaseBlocker = new CountDownLatch(1);
        final AtomicInteger runs = new AtomicInteger();
        final Module module = module("module", 4);

        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            executor.execute(() -> {
                blockerStarted.countDown();
                try {
                    releaseBlocker.await();
                } catch (final InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            });
            blockerStarted.await();
            try {
                final PassRunResult result = concurrentCountRun(module, executor, runs);
                assertAll(
                        () -> assertThat(result.completed()).isTrue(),
                        () -> assertThat(runs).hasValue(4));
            } finally {
                releaseBlocker.countDown();
            }
        }
    }

    @Test
    @DisplayName("rejected submissions and synchronous execution both complete every unit")
    void fallsBackInlineAndSupportsSynchronousExecutors() {
        final AtomicInteger rejectedRuns = new AtomicInteger();
        final AtomicInteger synchronousRuns = new AtomicInteger();
        final Module module = module("module", 4);
        final Executor rejecting = command -> {
            throw new RejectedExecutionException("full");
        };
        final PassRunResult rejected = concurrentCountRun(module, rejecting, rejectedRuns);
        final PassRunResult synchronous = concurrentCountRun(module, Runnable::run, synchronousRuns);

        assertAll(
                () -> assertThat(rejected.completed()).isTrue(),
                () -> assertThat(rejectedRuns).hasValue(4),
                () -> assertThat(synchronous.completed()).isTrue(),
                () -> assertThat(synchronousRuns).hasValue(4));
    }

    @Test
    @DisplayName("an executor submission error cancels every unstarted fan-out unit body")
    void cancelsUnstartedUnitsAfterExecutorSubmissionError() {
        final OutOfMemoryError expected = new OutOfMemoryError("submission failure");
        final AtomicInteger bodies = new AtomicInteger();
        final PassPipeline<TestUnit> inner = PassPipeline.<TestUnit>builder()
                .add(pass("count", (context, unit) -> {
                    bodies.incrementAndGet();
                    return PreservedAnalyses.none();
                }))
                .build();
        final Pass<Module> fanOut = PassPipeline.forEachUnit(
                "fan-out", Module::units, inner, AnalysisCache.create(TestUnit::id));
        assertThatThrownBy(() -> PassPipeline.<Module>builder()
                .add(fanOut)
                .executor(command -> {
                    throw expected;
                })
                .build()
                .run(module("module", 100), AnalysisCache.create(Module::name), Diagnostics.create()))
                .isSameAs(expected);

        assertThat(bodies).hasValue(0);
    }

    @Test
    @DisplayName("external cancellation stops every concurrent fan-out unit")
    void externalCancellationStopsEveryFanOutUnit() throws Exception {
        final CountDownLatch allStarted = new CountDownLatch(5);
        final CountDownLatch releaseUnits = new CountDownLatch(1);
        final AtomicInteger stopped = new AtomicInteger();
        final PassPipeline<TestUnit> inner = PassPipeline.<TestUnit>builder()
                .add(pass("inner", (context, unit) -> {
                    allStarted.countDown();
                    try {
                        await(releaseUnits);
                        context.cancellation().checkCancelled();
                        return PreservedAnalyses.none();
                    } finally {
                        stopped.incrementAndGet();
                    }
                }))
                .build();
        final Module module = module("module", 5);
        final Pass<Module> fanOut = PassPipeline.forEachUnit(
                "fan-out", Module::units, inner, AnalysisCache.create(TestUnit::id));
        try (CancellationSource source = CancellationSource.create();
             ExecutorService units = Executors.newVirtualThreadPerTaskExecutor();
             ExecutorService caller = Executors.newSingleThreadExecutor()) {
            final PassPipeline<Module> outer = PassPipeline.<Module>builder()
                    .add(fanOut)
                    .executor(units)
                    .build();
            final Future<PassRunResult> future = caller.submit(() -> outer.run(
                    module, AnalysisCache.create(Module::name), Diagnostics.create(), source.token()));
            allStarted.await();

            source.cancel();
            releaseUnits.countDown();
            final PassRunResult result = future.get();

            assertAll(
                    () -> assertThat(result.cancelled()).isTrue(),
                    () -> assertThat(result.failedPass()).isEqualTo("fan-out"),
                    () -> assertThat(stopped).hasValue(5));
        }
    }

    @Test
    @DisplayName("inner passes read cached outer facts while top-level and foreign-cache reads return null")
    void exposesOnlyCachedOuterFacts() {
        final Analysis<Module, Integer> outerAnalysis = moduleSizeAnalysis();
        final Analysis<Module, Integer> uncached = moduleSizeAnalysis();
        final AtomicReference<Integer> nestedValue = new AtomicReference<>();
        final AtomicReference<Integer> nestedMiss = new AtomicReference<>(-1);
        final AtomicReference<Integer> topLevelValue = new AtomicReference<>(-1);
        final PassPipeline<TestUnit> inner = PassPipeline.<TestUnit>builder()
                .add(pass("read-outer", (context, unit) -> {
                    nestedValue.set(context.outerCached(outerAnalysis));
                    nestedMiss.set(context.outerCached(uncached));
                    return PreservedAnalyses.none();
                }))
                .build();
        final Module module = module("module", 1);
        final AnalysisCache<Module> outerCache = AnalysisCache.create(Module::name);
        outerCache.get(outerAnalysis, module);
        final Pass<Module> fanOut = PassPipeline.forEachUnit(
                "fan-out", Module::units, inner, AnalysisCache.create(TestUnit::id));
        final Pass<Module> topLevel = modulePass("top-level", (context, unit) -> {
            topLevelValue.set(context.outerCached(outerAnalysis));
            return PreservedAnalyses.of(outerAnalysis);
        });
        final PassPipeline<Module> outer = PassPipeline.<Module>builder()
                .add(topLevel)
                .add(fanOut)
                .build();

        outer.run(module, outerCache, Diagnostics.create());

        assertAll(
                () -> assertThat(topLevelValue.get()).isNull(),
                () -> assertThat(nestedValue.get()).isEqualTo(1),
                () -> assertThat(nestedMiss.get()).isNull());
    }

    /**
     * Awaits a test coordination latch while preserving interruption as a test failure.
     *
     * @param latch coordination latch
     */
    private static void await(@NotNull final CountDownLatch latch) {
        try {
            latch.await();
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError("test interrupted", exception);
        }
    }

    /**
     * Runs one fan-out pass in a minimal outer pipeline.
     *
     * @param pass fan-out pass
     * @param module outer unit
     * @return terminal result
     */
    @NotNull
    private static PassRunResult runFanOut(@NotNull final Pass<Module> pass, @NotNull final Module module) {
        return PassPipeline.<Module>builder().add(pass).build().run(
                module, AnalysisCache.create(Module::name), Diagnostics.create());
    }

    /**
     * Creates a module with sequentially named one-block units.
     *
     * @param name module id
     * @param count inner unit count
     * @return the test module
     */
    @NotNull
    private static Module module(@NotNull final String name, final int count) {
        final ArrayList<TestUnit> units = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            units.add(TestUnit.single("u" + index));
        }
        return new Module(name, units);
    }

    /**
     * Creates a deliberately null-containing list without {@link List#copyOf} validation.
     *
     * @return a list whose second element is null
     */
    @NotNull
    private static List<TestUnit> listWithNull() {
        final ArrayList<TestUnit> result = new ArrayList<>();
        result.add(TestUnit.single("valid"));
        result.add(null);
        return result;
    }

    /**
     * Runs a counting fan-out with one configured executor.
     *
     * @param module outer module
     * @param executor executor under test
     * @param runs run counter
     * @return terminal outer result
     */
    @NotNull
    private static PassRunResult concurrentCountRun(@NotNull final Module module,
            @NotNull final Executor executor,
            @NotNull final AtomicInteger runs) {
        final PassPipeline<TestUnit> inner = PassPipeline.<TestUnit>builder()
                .add(pass("count", (context, unit) -> {
                    runs.incrementAndGet();
                    return PreservedAnalyses.none();
                }))
                .build();
        final Pass<Module> fanOut = PassPipeline.forEachUnit(
                "fan-out", Module::units, inner, AnalysisCache.create(TestUnit::id));
        return PassPipeline.<Module>builder()
                .add(fanOut)
                .executor(executor)
                .build()
                .run(module, AnalysisCache.create(Module::name), Diagnostics.create());
    }

    /**
     * Creates a named inner-unit pass.
     *
     * @param name stable name
     * @param body pass body
     * @return the pass
     */
    @NotNull
    private static Pass<TestUnit> pass(@NotNull final String name, @NotNull final UnitBody body) {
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
     * Creates a named outer-module pass.
     *
     * @param name stable name
     * @param body pass body
     * @return the pass
     */
    @NotNull
    private static Pass<Module> modulePass(@NotNull final String name, @NotNull final ModuleBody body) {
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
            public PreservedAnalyses run(@NotNull final PassContext<Module> context,
                    @NotNull final Module unit) {
                return body.run(context, unit);
            }
        };
    }

    /**
     * Creates an outer analysis returning the module's unit count.
     *
     * @return the analysis
     */
    @NotNull
    private static Analysis<Module, Integer> moduleSizeAnalysis() {
        return new Analysis<>() {
            /**
             * Returns the stable test name.
             *
             * @return the stable name
             */
            @NotNull
            @Override
            public String name() {
                return "module-size";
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
            public Integer compute(@NotNull final AnalysisContext<Module> context,
                    @NotNull final Module unit) {
                return unit.units().size();
            }
        };
    }

    /**
     * Executes one inner-unit pass body.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface UnitBody {

        /**
         * Runs the body.
         *
         * @param context active context
         * @param unit inner unit
         * @return preservation claim
         */
        @NotNull
        PreservedAnalyses run(@NotNull final PassContext<TestUnit> context, @NotNull final TestUnit unit);
    }

    /**
     * Executes one outer-module pass body.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface ModuleBody {

        /**
         * Runs the body.
         *
         * @param context active context
         * @param unit outer module
         * @return preservation claim
         */
        @NotNull
        PreservedAnalyses run(@NotNull final PassContext<Module> context, @NotNull final Module unit);
    }

    /**
     * Supplies one outer unit with a deterministic inner list.
     *
     * @param name stable module id
     * @param units immutable inner units
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Module(@NotNull String name, @NotNull List<TestUnit> units) {

        /**
         * Copies the unit list before exposure.
         *
         * @throws NullPointerException if a component or unit is null
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Module {
            units = List.copyOf(units);
        }
    }

    /**
     * Supplies an immutable list that permits traversal only through its iterator.
     *
     * @param <E> element type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class IteratorOnlyList<E> extends AbstractList<E> {

        /**
         * Values exposed by the iterator.
         */
        @NotNull
        private final List<E> values;

        /**
         * Copies the traversal values.
         *
         * @param values values to expose
         */
        IteratorOnlyList(@NotNull final List<E> values) {
            this.values = List.copyOf(values);
        }

        /**
         * Rejects indexed access so callers must use the linear traversal API.
         *
         * @param index requested index
         * @return never returns
         */
        @NotNull
        @Override
        public E get(final int index) {
            throw new AssertionError("fan-out must not use indexed list access");
        }

        /**
         * Returns the number of values available to traverse.
         *
         * @return value count
         */
        @Override
        public int size() {
            return this.values.size();
        }

        /**
         * Returns the supported linear traversal over the values.
         *
         * @return value iterator
         */
        @NotNull
        @Override
        public Iterator<E> iterator() {
            return this.values.iterator();
        }
    }

    /**
     * Distinguishes VM-fatal precedence from ordinary indexed failures.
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
