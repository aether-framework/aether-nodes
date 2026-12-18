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

import de.splatgames.aether.nodes.control.BudgetDimension;
import de.splatgames.aether.nodes.control.BudgetExceededException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.report.FatalDiagnosticException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies inline per-unit ordering, diagnostics, listener hooks and failure mapping.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ForEachPhaseTest {

    @Test
    @DisplayName("inline fan-out returns an unmodifiable list in element order")
    void preservesElementOrder() {
        final Pipeline<List<Integer>, List<String>> pipeline = Pipeline.start(
                Phase.forEach("format", (context, input) -> "v" + input));

        final PipelineResult<List<String>> result = pipeline.run(List.of(4, 1, 3, 2, 0));

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.COMPLETED),
                () -> assertThat(result.output()).containsExactly("v4", "v1", "v3", "v2", "v0"),
                () -> assertThat(result.timings()).singleElement()
                        .satisfies(timing -> assertThat(timing.units()).isEqualTo(5)),
                () -> assertThatThrownBy(() -> result.output().add("later"))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("fan-out snapshots the input list before unit work starts")
    void snapshotsInputBeforeUnitWork() {
        final List<String> input = new ArrayList<>(List.of("zero", "one", "two"));
        final Pipeline<List<String>, List<String>> pipeline = Pipeline.start(
                Phase.forEach("snapshot", (context, value) -> {
                    if (context.unitIndex() == 0) {
                        input.set(1, "changed");
                    }
                    return value;
                }));

        final PipelineResult<List<String>> result = pipeline.run(input);

        assertAll(
                () -> assertThat(result.output()).containsExactly("zero", "one", "two"),
                () -> assertThat(input).containsExactly("zero", "changed", "two"));
    }

    @Test
    @DisplayName("an empty input records zero units and fires no unit hooks")
    void handlesEmptyInput() {
        final List<String> events = new ArrayList<>();
        final Pipeline<List<String>, List<Integer>> pipeline = Pipeline.start(
                Phase.forEach("length", (context, input) -> input.length()));
        final RunOptions options = RunOptions.defaults().withListener(unitEvents("listener", events));

        final PipelineResult<List<Integer>> result = pipeline.run(List.of(), options);

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.COMPLETED),
                () -> assertThat(result.output()).isEmpty(),
                () -> assertThat(result.timings().getFirst().units()).isZero(),
                () -> assertThat(events).isEmpty());
    }

    @Test
    @DisplayName("a null input element fails before any unit body starts")
    void rejectsNullElementBeforeWork() {
        final AtomicInteger calls = new AtomicInteger();
        final Pipeline<List<String>, List<String>> pipeline = Pipeline.start(
                Phase.forEach("check", (context, input) -> {
                    calls.incrementAndGet();
                    return input;
                }));
        final List<String> input = Arrays.asList("a", null, "c");

        final PipelineResult<List<String>> result = pipeline.run(input);

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.FAILED),
                () -> assertThat(result.failure()).isInstanceOf(NullPointerException.class)
                        .hasMessage("element 1 of the input of phase \"check\" is null"),
                () -> assertThat(result.timings().getFirst().units()).isEqualTo(3),
                () -> assertThat(calls).hasValue(0),
                () -> assertThat(result.diagnostics().codeIds()).containsExactly("AN0500"));
    }

    @Test
    @DisplayName("a null unit result fails with the element index and full phase unit count")
    void rejectsNullUnitResult() {
        final Pipeline<List<String>, List<String>> pipeline = Pipeline.start(
                Phase.forEach("map", (context, input) -> input.equals("bad") ? null : input));

        final PipelineResult<List<String>> result = pipeline.run(List.of("ok", "bad", "later"));

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.FAILED),
                () -> assertThat(result.failure()).isInstanceOf(NullPointerException.class)
                        .hasMessage("the unit function of phase \"map\" returned null for element 1"),
                () -> assertThat(result.timings().getFirst().units()).isEqualTo(3));
    }

    @Test
    @DisplayName("the first failing inline unit determines the result without suppressed failures")
    void selectsFirstInlineFailure() {
        final IllegalStateException expected = new IllegalStateException("first");
        final Pipeline<List<Integer>, List<Integer>> pipeline = Pipeline.start(
                Phase.forEach("check", (context, input) -> {
                    if (input == 1) {
                        throw expected;
                    }
                    if (input == 2) {
                        throw new IllegalArgumentException("second");
                    }
                    return input;
                }));

        final PipelineResult<List<Integer>> result = pipeline.run(List.of(0, 1, 2));

        assertAll(
                () -> assertThat(result.failure()).isSameAs(expected),
                () -> assertThat(result.failure().getSuppressed()).isEmpty(),
                () -> assertThat(result.status()).isSameAs(PipelineStatus.FAILED));
    }

    @Test
    @DisplayName("unit diagnostics join in element order")
    void joinsDiagnosticsInElementOrder() {
        final Phase<List<String>, List<String>> phase = Phase
                .<String, String>forEach("check", (context, input) -> {
                    context.diagnostics().error("error " + input);
                    return input;
                })
                .withErrorPolicy(ErrorPolicy.CONTINUE);

        final PipelineResult<List<String>> result = Pipeline.start(phase).run(List.of("zero", "one", "two"));

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.COMPLETED),
                () -> assertThat(result.diagnostics().all())
                        .extracting(diagnostic -> diagnostic.message().toPlainString())
                        .containsExactly("error zero", "error one", "error two"));
    }

    @Test
    @DisplayName("before-unit hooks precede all bodies and after-unit hooks use stack order")
    void ordersUnitHooks() {
        final List<String> events = new ArrayList<>();
        final Pipeline<List<Integer>, List<Integer>> pipeline = Pipeline.start(
                Phase.forEach("phase", (context, input) -> {
                    events.add("body." + input);
                    return input;
                }));
        final RunOptions options = RunOptions.defaults()
                .withListener(unitEvents("a", events))
                .withListener(unitEvents("b", events));

        final PipelineResult<List<Integer>> result = pipeline.run(List.of(0, 1), options);

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.COMPLETED),
                () -> assertThat(events).containsExactly(
                        "a.before.0", "b.before.0", "a.before.1", "b.before.1",
                        "body.0", "body.1",
                        "b.after.0", "a.after.0", "b.after.1", "a.after.1"));
    }

    @Test
    @DisplayName("a throwing before-unit listener is diagnosed once and disabled before work")
    void isolatesBeforeUnitListenerFailure() {
        final AtomicInteger calls = new AtomicInteger();
        final PipelineListener listener = new PipelineListener() {
            // Fails every invocation if listener isolation is broken.
            @SuppressWarnings("RequireJavadocPresent")
            @Override
            public void beforeUnit(@NotNull final String phase, final int unit) {
                calls.incrementAndGet();
                throw new IllegalStateException("listener failed");
            }
        };
        final Pipeline<List<Integer>, List<Integer>> pipeline = Pipeline.start(
                Phase.forEach("phase", (context, input) -> input));

        final PipelineResult<List<Integer>> result = pipeline.run(
                List.of(0, 1, 2), RunOptions.defaults().withListener(listener));

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.STOPPED_ON_ERRORS),
                () -> assertThat(result.stoppedAt()).isEqualTo("phase"),
                () -> assertThat(calls).hasValue(1),
                () -> assertThat(result.diagnostics().codeIds()).containsExactly("AN0502"));
    }

    @Test
    @DisplayName("a throwing after-unit listener is diagnosed once and disabled")
    void isolatesAfterUnitListenerFailure() {
        final AtomicInteger calls = new AtomicInteger();
        final PipelineListener listener = new PipelineListener() {
            // Fails every invocation if listener isolation is broken.
            @SuppressWarnings("RequireJavadocPresent")
            @Override
            public void afterUnit(@NotNull final String phase, final int unit, final long nanos) {
                calls.incrementAndGet();
                throw new IllegalStateException("listener failed");
            }
        };
        final Pipeline<List<Integer>, List<Integer>> pipeline = Pipeline.start(
                Phase.forEach("phase", (context, input) -> input));

        final PipelineResult<List<Integer>> result = pipeline.run(
                List.of(0, 1, 2), RunOptions.defaults().withListener(listener));

        assertAll(
                () -> assertThat(calls).hasValue(1),
                () -> assertThat(result.diagnostics().codeIds()).containsExactly("AN0502"));
    }

    @Test
    @DisplayName("a fatal diagnostic from a unit is joined before the phase aborts")
    void preservesFatalUnitDiagnostic() {
        final Diagnostic fatal = Diagnostic.builder(
                Severity.ERROR, Message.text("fatal unit failure")).build();
        final Pipeline<List<Integer>, List<Integer>> pipeline = Pipeline.start(
                Phase.forEach("fatal", (context, input) -> {
                    throw context.diagnostics().fatal(fatal);
                }));

        final PipelineResult<List<Integer>> result = pipeline.run(
                List.of(0), RunOptions.defaults().withExecutor(Runnable::run));

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.ABORTED),
                () -> assertThat(result.failure()).isInstanceOf(FatalDiagnosticException.class),
                () -> assertThat(result.diagnostics().all()).containsExactly(fatal));
    }

    @Test
    @DisplayName("a blank unit budget label falls back to the phase name after joins")
    void labelsUnitBudgetAbortWithPhaseName() {
        final BudgetExceededException expected =
                new BudgetExceededException(BudgetDimension.STEPS, 64L, "   ");
        final Pipeline<List<Integer>, List<Integer>> pipeline = Pipeline.start(
                Phase.forEach("budget", (context, input) -> {
                    throw expected;
                }));

        final PipelineResult<List<Integer>> result = pipeline.run(
                List.of(0), RunOptions.defaults().withExecutor(Runnable::run));

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.ABORTED),
                () -> assertThat(result.failure()).isSameAs(expected),
                () -> assertThat(result.diagnostics().codeIds()).containsExactly("AN0600"),
                () -> assertThat(result.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("step limit of 64 exceeded in budget"));
    }

    @Test
    @DisplayName("raw use with a non-list input becomes a failed phase")
    @SuppressWarnings({"rawtypes", "unchecked"})
    void mapsRawNonListInputToFailure() {
        final Pipeline raw = Pipeline.start(Phase.forEach("phase", (context, input) -> input));

        final PipelineResult<?> result = raw.run("not-a-list");

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.FAILED),
                () -> assertThat(result.failure()).isInstanceOf(ClassCastException.class),
                () -> assertThat(result.diagnostics().codeIds()).containsExactly("AN0500"));
    }

    /**
     * Creates a listener recording unit hooks without retaining artifacts.
     *
     * @param name event prefix
     * @param events shared ordered event list
     * @return a new listener
     */
    @NotNull
    private static PipelineListener unitEvents(@NotNull final String name,
                                               @NotNull final List<String> events) {
        return new PipelineListener() {
            // Records one planned unit.
            @SuppressWarnings("RequireJavadocPresent")
            @Override
            public void beforeUnit(@NotNull final String phase, final int unit) {
                events.add(name + ".before." + unit);
            }

            // Records one successful unit.
            @SuppressWarnings("RequireJavadocPresent")
            @Override
            public void afterUnit(@NotNull final String phase, final int unit, final long nanos) {
                events.add(name + ".after." + unit);
            }
        };
    }
}
