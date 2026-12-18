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

package de.splatgames.aether.nodes.pipeline;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies helping joins, executor edge cases, cancellation and deterministic parallel merge order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("concurrency")
class ForEachConcurrencyTest {

    /**
     * Number of units used by the reverse-completion scenario.
     */
    private static final int REVERSE_UNITS = 64;

    /**
     * Number of deterministic failure-order repetitions.
     */
    private static final int FAILURE_STABILITY_RUNS = 32;

    @Test
    @DisplayName("virtual-thread completion order does not change output or diagnostic order")
    void mergesVirtualThreadResultsInElementOrder() throws InterruptedException {
        final CountDownLatch[] gates = new CountDownLatch[REVERSE_UNITS];
        final List<Integer> input = new ArrayList<>(REVERSE_UNITS);
        for (int index = 0; index < REVERSE_UNITS; index++) {
            gates[index] = new CountDownLatch(index == REVERSE_UNITS - 1 ? 0 : 1);
            input.add(index);
        }
        final Phase<List<Integer>, List<Integer>> phase = Phase
                .<Integer, Integer>forEach("reverse", (context, value) -> {
                    await(gates[value]);
                    context.diagnostics().error("unit " + value);
                    if (value > 0) {
                        gates[value - 1].countDown();
                    }
                    return value * 2;
                })
                .withErrorPolicy(ErrorPolicy.CONTINUE);
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final PipelineResult<List<Integer>> result = Pipeline.start(phase).run(
                    input, RunOptions.defaults().withExecutor(executor));

            assertAll(
                    () -> assertThat(result.status()).isSameAs(PipelineStatus.COMPLETED),
                    () -> assertThat(result.output()).containsExactlyElementsOf(
                            input.stream().map(value -> value * 2).toList()),
                    () -> assertThat(result.diagnostics().all())
                            .extracting(diagnostic -> diagnostic.message().toPlainString())
                            .containsExactlyElementsOf(input.stream().map(value -> "unit " + value).toList()));
        }
    }

    @Test
    @DisplayName("a one-thread platform pool completes with every unit executed exactly once")
    void helpsOneThreadPool() {
        final AtomicIntegerArray counts = new AtomicIntegerArray(100);
        final Pipeline<List<Integer>, List<Integer>> pipeline = countingPipeline(counts);
        try (ExecutorService executor = Executors.newFixedThreadPool(1)) {
            final PipelineResult<List<Integer>> result = pipeline.run(
                    indices(100), RunOptions.defaults().withExecutor(executor));

            assertAll(
                    () -> assertThat(result.status()).isSameAs(PipelineStatus.COMPLETED),
                    () -> assertEachRanOnce(counts));
        }
    }

    @Test
    @DisplayName("rejected submissions stay claimable by the joining thread")
    void recoversRejectedSubmissions() throws InterruptedException {
        final CountDownLatch blockerStarted = new CountDownLatch(1);
        final CountDownLatch releaseBlocker = new CountDownLatch(1);
        final AtomicInteger rejections = new AtomicInteger();
        try (ThreadPoolExecutor executor = new ThreadPoolExecutor(
                1, 1, 0L, TimeUnit.SECONDS, new ArrayBlockingQueue<>(1),
                (command, rejectedExecutor) -> {
                    rejections.incrementAndGet();
                    throw new RejectedExecutionException("saturated");
                })) {
            executor.execute(() -> {
                blockerStarted.countDown();
                await(releaseBlocker);
            });
            blockerStarted.await();
            executor.execute(() -> { });
            final AtomicIntegerArray counts = new AtomicIntegerArray(32);
            final PipelineResult<List<Integer>> result;
            try {
                result = countingPipeline(counts).run(
                        indices(32), RunOptions.defaults().withExecutor(executor));
            } finally {
                releaseBlocker.countDown();
            }

            assertAll(
                    () -> assertThat(result.status()).isSameAs(PipelineStatus.COMPLETED),
                    () -> assertThat(rejections).hasPositiveValue(),
                    () -> assertEachRanOnce(counts));
        }
    }

    @Test
    @DisplayName("an executor that drops every command cannot lose or hang a unit")
    void helpsDroppedTasks() {
        final AtomicIntegerArray counts = new AtomicIntegerArray(16);
        final Executor dropping = command -> { };

        final PipelineResult<List<Integer>> result = countingPipeline(counts).run(
                indices(16), RunOptions.defaults().withExecutor(dropping));

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.COMPLETED),
                () -> assertEachRanOnce(counts));
    }

    @Test
    @DisplayName("an executor that runs commands inline remains legal")
    void supportsDirectExecutor() {
        final AtomicIntegerArray counts = new AtomicIntegerArray(8);

        final PipelineResult<List<Integer>> result = countingPipeline(counts).run(
                indices(8), RunOptions.defaults().withExecutor(Runnable::run));

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.COMPLETED),
                () -> assertEachRanOnce(counts));
    }

    @Test
    @DisplayName("nested fan-out completes on the same one-thread pool")
    void supportsNestedFanOutOnBoundedPool() {
        try (ExecutorService executor = Executors.newFixedThreadPool(1)) {
            final RunOptions options = RunOptions.defaults().withExecutor(executor);
            final Pipeline<List<Integer>, List<List<Integer>>> outer = Pipeline.start(
                    Phase.forEach("outer", (context, outerValue) -> {
                        final Pipeline<List<Integer>, List<Integer>> inner = Pipeline.start(
                                Phase.forEach("inner", (innerContext, innerValue) -> outerValue + innerValue));
                        return inner.run(List.of(0, 1, 2, 3), options).outputOrThrow();
                    }));

            final PipelineResult<List<List<Integer>>> result = outer.run(List.of(0, 10, 20, 30), options);

            assertAll(
                    () -> assertThat(result.status()).isSameAs(PipelineStatus.COMPLETED),
                    () -> assertThat(result.output()).containsExactly(
                            List.of(0, 1, 2, 3), List.of(10, 11, 12, 13),
                            List.of(20, 21, 22, 23), List.of(30, 31, 32, 33)));
        }
    }

    @Test
    @DisplayName("a unit failure cancels siblings but remains the selected phase failure")
    void cancelsSiblingsAfterUnitFailure() {
        final CountDownLatch zeroStarted = new CountDownLatch(1);
        final CountDownLatch siblingStarted = new CountDownLatch(1);
        final CountDownLatch releaseZero = new CountDownLatch(1);
        final CountDownLatch failureCaptured = new CountDownLatch(1);
        final AtomicBoolean observedCancellation = new AtomicBoolean();
        final AtomicInteger submissions = new AtomicInteger();
        final IllegalStateException expected = new IllegalStateException("unit 0 failed");
        final Executor executor = command -> {
            if (submissions.getAndIncrement() == 0) {
                Thread.ofVirtual().start(() -> {
                    command.run();
                    failureCaptured.countDown();
                });
                await(zeroStarted);
            } else {
                Thread.ofVirtual().start(command);
                await(siblingStarted);
                releaseZero.countDown();
            }
        };
        final Pipeline<List<Integer>, List<Integer>> pipeline = Pipeline.start(
                Phase.forEach("check", (context, value) -> {
                    if (value == 0) {
                        zeroStarted.countDown();
                        await(releaseZero);
                        throw expected;
                    }
                    siblingStarted.countDown();
                    await(failureCaptured);
                    observedCancellation.set(context.cancellation().isCancelled());
                    context.checkCancelled();
                    return value;
                }));

        final PipelineResult<List<Integer>> result = pipeline.run(
                List.of(0, 1), RunOptions.defaults().withExecutor(executor));

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.FAILED),
                () -> assertThat(result.stoppedAt()).isEqualTo("check"),
                () -> assertThat(result.failure()).isSameAs(expected),
                () -> assertThat(observedCancellation).isTrue());
    }

    @Test
    @DisplayName("two entered unit failures select the lower index and retain diagnostic order")
    void selectsLowerConcurrentFailure() {
        final CountDownLatch allStarted = new CountDownLatch(3);
        final IllegalStateException first = new IllegalStateException("first failure");
        final IllegalArgumentException second = new IllegalArgumentException("second failure");
        final Phase<List<Integer>, List<Integer>> phase = Phase.forEach("fail", (context, value) -> {
            context.diagnostics().error("unit " + value);
            allStarted.countDown();
            await(allStarted);
            if (value == 1) {
                throw first;
            }
            if (value == 2) {
                throw second;
            }
            return value;
        });
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final PipelineResult<List<Integer>> result = Pipeline.start(phase).run(
                    List.of(0, 1, 2), RunOptions.defaults().withExecutor(executor));

            assertAll(
                    () -> assertThat(result.status()).isSameAs(PipelineStatus.FAILED),
                    () -> assertThat(result.failure()).isSameAs(first),
                    () -> assertThat(result.failure().getSuppressed()).isEmpty(),
                    () -> assertThat(result.diagnostics().codeIds()).doesNotContain("AN1114"),
                    () -> assertThat(result.diagnostics().all())
                            .extracting(diagnostic -> diagnostic.message().toPlainString())
                            .startsWith("unit 0", "unit 1", "unit 2"));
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
            final Phase<List<Integer>, List<Integer>> phase = Phase.forEach("stable-failure", (context, value) -> {
                if (value == 0) {
                    lowerStarted.countDown();
                    await(higherFailureCaptured);
                    context.checkCancelled();
                    throw lower;
                }
                if (value == 1) {
                    throw higher;
                }
                context.checkCancelled();
                return value;
            });

            final PipelineResult<List<Integer>> result = Pipeline.start(phase).run(
                    List.of(0, 1, 2), RunOptions.defaults().withExecutor(executor));

            assertThat(result.failure()).as("repetition %s", repetition).isSameAs(lower);
        }
    }

    @Test
    @DisplayName("external cancellation outranks an entered ordinary unit failure")
    void prioritizesExternalCancellationOverUnitFailure() {
        final AtomicBoolean parentCancelled = new AtomicBoolean();
        final Cancellation cancellation = parentCancelled::get;
        final CountDownLatch allStarted = new CountDownLatch(3);
        final CountDownLatch cancellationSet = new CountDownLatch(1);
        final IllegalStateException ordinary = new IllegalStateException("ordinary failure");
        final Pipeline<List<Integer>, List<Integer>> pipeline = Pipeline.start(
                Phase.forEach("race", (context, value) -> {
                    allStarted.countDown();
                    await(allStarted);
                    if (value == 2) {
                        parentCancelled.set(true);
                        cancellationSet.countDown();
                        throw ordinary;
                    }
                    await(cancellationSet);
                    context.checkCancelled();
                    return value;
                }));
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final PipelineResult<List<Integer>> result = pipeline.run(
                    List.of(0, 1, 2), RunOptions.defaults()
                            .withExecutor(executor)
                            .withCancellation(cancellation));

            assertAll(
                    () -> assertThat(result.status()).isSameAs(PipelineStatus.CANCELLED),
                    () -> assertThat(result.failure()).isInstanceOf(
                            de.splatgames.aether.nodes.control.CancelledException.class),
                    () -> assertThat(result.failure()).isNotSameAs(ordinary));
        }
    }

    @Test
    @DisplayName("a virtual machine error outranks external cancellation")
    void prioritizesVirtualMachineErrorOverExternalCancellation() {
        final CountDownLatch allStarted = new CountDownLatch(2);
        final CountDownLatch virtualMachineErrorThrown = new CountDownLatch(1);
        final StackOverflowError expected = new StackOverflowError("higher virtual machine error");
        try (CancellationSource source = CancellationSource.create();
             ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Pipeline<List<Integer>, List<Integer>> pipeline = Pipeline.start(
                    Phase.forEach("race", (context, value) -> {
                        allStarted.countDown();
                        if (value == 0) {
                            await(virtualMachineErrorThrown);
                            context.checkCancelled();
                            return value;
                        }
                        await(allStarted);
                        source.cancel();
                        virtualMachineErrorThrown.countDown();
                        throw expected;
                    }));

            assertThatThrownBy(() -> pipeline.run(
                    List.of(0, 1), RunOptions.defaults()
                            .withExecutor(executor)
                            .withCancellation(source.token())))
                    .isSameAs(expected);
        }
    }

    @Test
    @DisplayName("a lower-index ordinary failure outranks a higher-index virtual machine error")
    void selectsLowerFailureBeforeHigherVirtualMachineError() {
        final IllegalStateException lower = new IllegalStateException("lower failure");
        final StackOverflowError higher = new StackOverflowError("higher failure");
        final AtomicInteger submissions = new AtomicInteger();
        final Executor executor = command -> {
            if (submissions.getAndIncrement() != 0) {
                command.run();
            }
        };
        final Pipeline<List<Integer>, List<Integer>> pipeline = Pipeline.start(
                Phase.forEach("fail", (context, value) -> {
                    if (value == 0) {
                        throw lower;
                    }
                    throw higher;
                }));

        final PipelineResult<List<Integer>> result = pipeline.run(
                List.of(0, 1), RunOptions.defaults().withExecutor(executor));

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.FAILED),
                () -> assertThat(result.failure()).isSameAs(lower));
    }

    @Test
    @DisplayName("a virtual machine error from an executor child propagates unchanged at the run boundary")
    void propagatesVirtualMachineError() {
        final OutOfMemoryError expected = new OutOfMemoryError("test boundary");
        final Pipeline<List<Integer>, List<Integer>> pipeline = Pipeline.start(
                Phase.forEach("fail", (context, value) -> {
                    throw expected;
                }));
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            assertThatThrownBy(() -> pipeline.run(
                    List.of(0), RunOptions.defaults().withExecutor(executor)))
                    .isSameAs(expected);
        }
    }

    @Test
    @DisplayName("a virtual machine error child outranks an executor submission error")
    void prioritizesVirtualMachineErrorOverExecutorSubmissionError() {
        final OutOfMemoryError expected = new OutOfMemoryError("child failure");
        final LinkageError dispatchFailure = new LinkageError("submission failure");
        final AtomicInteger submissions = new AtomicInteger();
        final Executor executor = command -> {
            if (submissions.getAndIncrement() == 0) {
                command.run();
                return;
            }
            throw dispatchFailure;
        };
        final Pipeline<List<Integer>, List<Integer>> pipeline = Pipeline.start(
                Phase.forEach("fail", (context, value) -> {
                    if (value == 0) {
                        throw expected;
                    }
                    return value;
                }));

        assertThatThrownBy(() -> pipeline.run(List.of(0, 1), RunOptions.defaults().withExecutor(executor)))
                .isSameAs(expected);
    }

    @Test
    @DisplayName("an executor submission error cancels every unstarted unit body")
    void cancelsUnstartedUnitsAfterExecutorSubmissionError() {
        final OutOfMemoryError expected = new OutOfMemoryError("submission failure");
        final AtomicInteger bodies = new AtomicInteger();
        final Executor executor = command -> {
            throw expected;
        };
        final Pipeline<List<Integer>, List<Integer>> pipeline = Pipeline.start(
                Phase.forEach("fail", (context, value) -> {
                    bodies.incrementAndGet();
                    return value;
                }));

        assertThatThrownBy(() -> pipeline.run(
                indices(100), RunOptions.defaults().withExecutor(executor))).isSameAs(expected);

        assertThat(bodies).hasValue(0);
    }

    @Test
    @DisplayName("external cancellation stops every unit and joins every diagnostics fork")
    void externalCancellationStopsEveryUnitAndJoinsForks() throws Exception {
        final CountDownLatch allStarted = new CountDownLatch(8);
        final CountDownLatch releaseUnits = new CountDownLatch(1);
        final AtomicInteger stopped = new AtomicInteger();
        final Pipeline<List<Integer>, List<Integer>> pipeline = Pipeline.start(
                Phase.forEach("poll", (context, value) -> {
                    allStarted.countDown();
                    try {
                        await(releaseUnits);
                        context.checkCancelled();
                        return value;
                    } finally {
                        stopped.incrementAndGet();
                    }
                }));
        try (CancellationSource source = CancellationSource.create();
             ExecutorService units = Executors.newVirtualThreadPerTaskExecutor();
             ExecutorService caller = Executors.newSingleThreadExecutor()) {
            final RunOptions options = RunOptions.defaults()
                    .withExecutor(units)
                    .withCancellation(source.token());
            final Future<PipelineResult<List<Integer>>> future =
                    caller.submit(() -> pipeline.run(indices(8), options));
            allStarted.await();

            source.cancel();
            releaseUnits.countDown();
            final PipelineResult<List<Integer>> result = future.get();

            assertAll(
                    () -> assertThat(result.status()).isSameAs(PipelineStatus.CANCELLED),
                    () -> assertThat(result.failure()).isInstanceOf(
                            de.splatgames.aether.nodes.control.CancelledException.class),
                    () -> assertThat(stopped).hasValue(8),
                    () -> assertThat(result.diagnostics().codeIds()).doesNotContain("AN1114"));
        }
    }

    /**
     * Builds an integer fan-out that increments one execution count per index.
     *
     * @param counts indexed execution counters
     * @return a new one-phase pipeline
     */
    @NotNull
    private static Pipeline<List<Integer>, List<Integer>> countingPipeline(@NotNull final AtomicIntegerArray counts) {
        return Pipeline.start(Phase.forEach("count", (context, value) -> {
            counts.incrementAndGet(value);
            return value;
        }));
    }

    /**
     * Creates the literal range {@code [0, size)}.
     *
     * @param size list size
     * @return a new immutable index list
     */
    @NotNull
    private static List<Integer> indices(final int size) {
        final List<Integer> values = new ArrayList<>(size);
        for (int index = 0; index < size; index++) {
            values.add(index);
        }
        return List.copyOf(values);
    }

    /**
     * Asserts that every indexed unit ran exactly once.
     *
     * @param counts indexed execution counters
     */
    private static void assertEachRanOnce(@NotNull final AtomicIntegerArray counts) {
        for (int index = 0; index < counts.length(); index++) {
            assertThat(counts.get(index)).as("unit %s", index).isEqualTo(1);
        }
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
}
