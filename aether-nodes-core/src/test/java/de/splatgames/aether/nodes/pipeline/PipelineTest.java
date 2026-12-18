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

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies typed chain construction, ordinary execution, immutability and concurrent reuse.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PipelineTest {

    @Test
    @DisplayName("a three-phase chain produces its typed output in order")
    void runsTypedChain() {
        final Pipeline<String, String> pipeline = Pipeline
                .<String, String>start("trim", (context, input) -> input.trim())
                .then("upper", (context, input) -> input.toUpperCase(java.util.Locale.ROOT))
                .then("decorate", (context, input) -> '[' + input + ']');

        final PipelineResult<String> result = pipeline.run("  source  ");

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.COMPLETED),
                () -> assertThat(result.output()).isEqualTo("[SOURCE]"),
                () -> assertThat(pipeline.phaseNames()).containsExactly("trim", "upper", "decorate"),
                () -> assertThat(pipeline.toString())
                        .isEqualTo("Pipeline[phases=[trim, upper, decorate]]"),
                () -> assertThat(result.timings()).extracting(PhaseTiming::phase)
                        .containsExactly("trim", "upper", "decorate"),
                () -> assertThat(result.timings()).allSatisfy(timing -> {
                    assertThat(timing.nanos()).isGreaterThanOrEqualTo(0L);
                    assertThat(timing.units()).isZero();
                }));
    }

    @Test
    @DisplayName("single-phase chains expose one name and one timing")
    void runsSinglePhase() {
        final Pipeline<String, String> pipeline = Pipeline.start(
                Phase.of("identity", (context, input) -> input));
        final PipelineResult<String> result = pipeline.run("value");

        assertAll(
                () -> assertThat(pipeline.phaseNames()).containsExactly("identity"),
                () -> assertThat(result.timings()).hasSize(1),
                () -> assertThat(result.timings().get(0).phase()).isEqualTo("identity"));
    }

    @Test
    @DisplayName("default and explicit default options produce equivalent ordinary results")
    void defaultOverloadsAreEquivalent() {
        final Pipeline<String, Integer> pipeline =
                Pipeline.<String, Integer>start("length", (context, input) -> input.length());

        final PipelineResult<Integer> implicit = pipeline.run("value");
        final PipelineResult<Integer> explicit = pipeline.run("value", RunOptions.defaults());

        assertAll(
                () -> assertThat(implicit.status()).isSameAs(explicit.status()),
                () -> assertThat(implicit.output()).isEqualTo(explicit.output()),
                () -> assertThat(implicit.timings()).extracting(PhaseTiming::phase)
                        .containsExactlyElementsOf(explicit.timings().stream().map(PhaseTiming::phase).toList()),
                () -> assertThat(implicit.diagnostics().all()).isEqualTo(explicit.diagnostics().all()));
    }

    @Test
    @DisplayName("appending any duplicate name fails without changing the receiver")
    void rejectsDuplicateNamesWithoutMutation() {
        final Pipeline<String, String> original = Pipeline.<String, String>start("a", (context, input) -> input);
        final Phase<String, String> duplicate = Phase.of("a", (context, input) -> input);

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> original.then(duplicate))
                        .withMessage("a phase named \"a\" already exists in this pipeline"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> original.then("a", (context, input) -> input))
                        .withMessage("a phase named \"a\" already exists in this pipeline"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> original.then("a", ErrorPolicy.CONTINUE, (context, input) -> input))
                        .withMessage("a phase named \"a\" already exists in this pipeline"),
                () -> assertThat(original.phaseNames()).containsExactly("a"),
                () -> assertThat(original.run("value").output()).isEqualTo("value"));
    }

    @Test
    @DisplayName("construction and execution reject null arguments by parameter name")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullArguments() {
        final Pipeline<String, String> pipeline = Pipeline.<String, String>start("p", (context, input) -> input);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> Pipeline.start(null)).withMessage("first"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Pipeline.start(null, (context, input) -> input)).withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Pipeline.<String, String>start("p", null)).withMessage("function"),
                () -> assertThatNullPointerException().isThrownBy(() -> pipeline.then(null)).withMessage("next"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> pipeline.then("n", (PhaseFunction<String, String>) null))
                        .withMessage("function"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> pipeline.then("n", null, (context, input) -> input)).withMessage("policy"),
                () -> assertThatNullPointerException().isThrownBy(() -> pipeline.run(null)).withMessage("input"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> pipeline.run("value", null)).withMessage("options"));
    }

    @Test
    @DisplayName("construction rejects blank names and accepts a non-breaking space")
    void validatesNames() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Pipeline.<String, String>start(" \t", (context, input) -> input))
                        .withMessage("phase name must not be blank"),
                () -> assertThat(Pipeline.<String, String>start(" ", (context, input) -> input).phaseNames())
                        .containsExactly(" "));
    }

    @Test
    @DisplayName("phase names and result timings are unmodifiable")
    void returnsUnmodifiableLists() {
        final Pipeline<String, String> pipeline = Pipeline.<String, String>start("p", (context, input) -> input);
        final PipelineResult<String> result = pipeline.run("value");

        assertAll(
                () -> assertThatThrownBy(() -> pipeline.phaseNames().add("q"))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> result.timings().add(new PhaseTiming("q", 0L, 0)))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("two platform threads run the same immutable pipeline with isolated results")
    void supportsConcurrentRuns() throws InterruptedException {
        final CountDownLatch entered = new CountDownLatch(2);
        final CountDownLatch release = new CountDownLatch(1);
        final Diagnostics firstDiagnostics = Diagnostics.create();
        final Diagnostics secondDiagnostics = Diagnostics.create();
        final Pipeline<Integer, Integer> pipeline = Pipeline.<Integer, Integer>start("increment", (context, input) -> {
            entered.countDown();
            await(release);
            return input + 1;
        });
        final AtomicReference<PipelineResult<Integer>> first = new AtomicReference<>();
        final AtomicReference<PipelineResult<Integer>> second = new AtomicReference<>();
        final RunOptions firstOptions = RunOptions.defaults().withDiagnostics(firstDiagnostics);
        final RunOptions secondOptions = RunOptions.defaults().withDiagnostics(secondDiagnostics);
        final Thread firstThread = Thread.ofPlatform().start(() -> first.set(pipeline.run(10, firstOptions)));
        final Thread secondThread = Thread.ofPlatform().start(() -> second.set(pipeline.run(20, secondOptions)));
        entered.await();
        release.countDown();
        firstThread.join();
        secondThread.join();

        assertAll(
                () -> assertThat(first.get()).isNotSameAs(second.get()),
                () -> assertThat(first.get().output()).isEqualTo(11),
                () -> assertThat(second.get().output()).isEqualTo(21),
                () -> assertThat(firstDiagnostics).isNotSameAs(secondDiagnostics),
                () -> assertThat(firstDiagnostics.isFinished()).isFalse(),
                () -> assertThat(secondDiagnostics.isFinished()).isFalse());
    }

    /**
     * Waits for deterministic test coordination while preserving interruption as a test failure.
     *
     * @param latch the latch to await
     * @throws AssertionError if the test thread is interrupted
     */
    private static void await(@NotNull final CountDownLatch latch) {
        try {
            latch.await();
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError("test thread interrupted", interrupted);
        }
    }
}
