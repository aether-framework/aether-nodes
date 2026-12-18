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

import de.splatgames.aether.nodes.control.CancellationSource;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies graph execution, validation, diagnostics, listeners, dumps and cancellation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PhaseGraphRunTest {

    @Test
    @DisplayName("a seeded two-phase graph produces ordered artifacts and phase-local listener views")
    void runsSeededGraph() {
        final ArtifactKey<String> options = ArtifactKey.of("options");
        final ArtifactKey<String> ast = ArtifactKey.of("ast");
        final ArtifactKey<Integer> symbols = ArtifactKey.of("symbols");
        final List<String> execution = new ArrayList<>();
        final List<List<ArtifactKey<?>>> listenerKeys = new ArrayList<>();
        final GraphPhase parse = GraphPhase.builder("parse")
                .requires(options)
                .produces(ast)
                .action(context -> {
                    execution.add("parse:" + context.require(options));
                    context.produce(ast, "tree");
                })
                .build();
        final GraphPhase resolve = GraphPhase.builder("resolve")
                .requires(ast)
                .produces(symbols)
                .action(context -> {
                    execution.add("resolve:" + context.require(ast));
                    context.produce(symbols, 3);
                })
                .build();
        final PhaseGraph graph = PhaseGraph.builder().seed(options).add(resolve).add(parse).build();
        final RunOptions runOptions = RunOptions.defaults()
                .withSeed(options, "strict")
                .withListener(new PipelineListener() {
                    // Records exactly the products of one phase.
                    @SuppressWarnings("RequireJavadocPresent")
                    @Override
                    public void afterPhase(@NotNull final String phase,
                                           @NotNull final Object artifact,
                                           final long nanos) {
                        listenerKeys.add(((ArtifactSet) artifact).keys());
                    }
                });

        final PipelineResult<ArtifactSet> result = graph.run(runOptions);
        final ArtifactSet output = result.output();

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.COMPLETED),
                () -> assertThat(graph.order()).containsExactly("parse", "resolve"),
                () -> assertThat(execution).containsExactly("parse:strict", "resolve:tree"),
                () -> assertThat(output).isNotNull(),
                () -> assertThat(output.keys()).containsExactly(options, ast, symbols),
                () -> assertThat(output.get(options)).isEqualTo("strict"),
                () -> assertThat(output.get(ast)).isEqualTo("tree"),
                () -> assertThat(output.get(symbols)).isEqualTo(3),
                () -> assertThat(listenerKeys).containsExactly(List.of(ast), List.of(symbols)));
    }

    @Test
    @DisplayName("an after-phase listener failure does not stop a completed graph")
    void isolatesAfterPhaseListenerFailure() {
        final ArtifactKey<String> output = ArtifactKey.of("output");
        final GraphPhase phase = GraphPhase.builder("p")
                .produces(output)
                .action(context -> context.produce(output, "value"))
                .build();
        final PipelineListener listener = new PipelineListener() {
            // Raises an observer failure after the phase has produced its artifact.
            @SuppressWarnings("RequireJavadocPresent")
            @Override
            public void afterPhase(@NotNull final String phaseName,
                                   @NotNull final Object artifact,
                                   final long nanos) {
                throw new IllegalStateException("listener boom");
            }
        };

        final PipelineResult<ArtifactSet> result = PhaseGraph.builder().add(phase).build().run(
                RunOptions.defaults().withListener(listener));

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.COMPLETED),
                () -> assertThat(result.output()).isNotNull(),
                () -> assertThat(result.output().get(output)).isEqualTo("value"),
                () -> assertThat(result.diagnostics().codeIds()).containsExactly("AN0502"));
    }

    @Test
    @DisplayName("an executor-backed graph unit failure records all units without publishing output")
    void recordsExecutorBackedPerUnitFailureTiming() {
        final ArtifactKey<List<Integer>> input = ArtifactKey.of("input");
        final ArtifactKey<List<Integer>> output = ArtifactKey.of("output");
        final IllegalStateException expected = new IllegalStateException("unit 2");
        final GraphPhase phase = GraphPhase.forEach("fan", input, output, (context, value) -> {
            if (value == 2) {
                throw expected;
            }
            return value;
        });
        final PhaseGraph graph = PhaseGraph.builder().seed(input).add(phase).build();

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final PipelineResult<ArtifactSet> result = graph.run(RunOptions.defaults()
                    .withSeed(input, List.of(0, 1, 2, 3))
                    .withExecutor(executor));

            assertAll(
                    () -> assertThat(result.status()).isSameAs(PipelineStatus.FAILED),
                    () -> assertThat(result.stoppedAt()).isEqualTo("fan"),
                    () -> assertThat(result.failure()).isSameAs(expected),
                    () -> assertThat(result.output()).isNull(),
                    () -> assertThat(result.timings()).singleElement()
                            .satisfies(timing -> assertThat(timing.units()).isEqualTo(4)));
        }
    }

    @Test
    @DisplayName("a graph per-unit producer supplies its list artifact to a downstream consumer")
    void suppliesPerUnitOutputToDownstreamConsumer() {
        final ArtifactKey<List<Integer>> input = ArtifactKey.of("input");
        final ArtifactKey<List<String>> formatted = ArtifactKey.of("formatted");
        final ArtifactKey<Integer> count = ArtifactKey.of("count");
        final GraphPhase format = GraphPhase.forEach(
                "format", input, formatted, (context, value) -> "v" + value);
        final GraphPhase measure = GraphPhase.builder("measure")
                .requires(formatted)
                .produces(count)
                .action(context -> context.produce(count, context.require(formatted).size()))
                .build();
        final PhaseGraph graph = PhaseGraph.builder().seed(input).add(measure).add(format).build();

        final PipelineResult<ArtifactSet> result = graph.run(
                RunOptions.defaults().withSeed(input, List.of(3, 1, 2)));

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.COMPLETED),
                () -> assertThat(graph.order()).containsExactly("format", "measure"),
                () -> assertThat(result.output().keys()).containsExactly(input, formatted, count),
                () -> assertThat(result.output().get(formatted)).containsExactly("v3", "v1", "v2"),
                () -> assertThat(result.output().get(count)).isEqualTo(3));
    }

    @Test
    @DisplayName("a graph per-unit phase publishes an ordered immutable list artifact")
    void runsPerUnitGraphPhase() {
        final ArtifactKey<List<Integer>> input = ArtifactKey.of("input");
        final ArtifactKey<List<String>> output = ArtifactKey.of("output");
        final GraphPhase format = GraphPhase.forEach(
                "format", input, output, (context, value) -> "v" + value);
        final PhaseGraph graph = PhaseGraph.builder().seed(input).add(format).build();

        final PipelineResult<ArtifactSet> result = graph.run(
                RunOptions.defaults().withSeed(input, List.of(3, 1, 2)));
        final List<String> values = result.output().get(output);

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.COMPLETED),
                () -> assertThat(result.output().keys()).containsExactly(input, output),
                () -> assertThat(values).containsExactly("v3", "v1", "v2"),
                () -> assertThat(result.timings()).singleElement()
                        .satisfies(timing -> assertThat(timing.units()).isEqualTo(3)),
                () -> assertThatThrownBy(() -> values.add("later"))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("dump validation precedes declared seed validation")
    void validatesDumpsBeforeSeeds() {
        final ArtifactKey<String> seed = ArtifactKey.of("seed");
        final ArtifactKey<String> output = ArtifactKey.of("output");
        final PhaseGraph graph = PhaseGraph.builder().seed(seed)
                .add(GraphPhase.builder("phase").produces(output)
                        .action(context -> context.produce(output, "value")).build())
                .build();
        final RunOptions bothInvalid = RunOptions.defaults().withDumpAfter("phase", new StringBuilder());

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(() -> graph.run(bothInvalid))
                        .withMessage("phase \"phase\" has no dumper; call GraphPhase.Builder.dumper before "
                                + "requesting a dump"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> graph.run(
                                RunOptions.defaults().withDumpAfter("missing", new StringBuilder())))
                        .withMessage("no phase named \"missing\" exists in this graph"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> graph.run(RunOptions.defaults()))
                        .withMessage("no value was supplied for the declared seed \"seed\"; "
                                + "call RunOptions.withSeed"));
    }

    @Test
    @DisplayName("stop-on-error stops while continue permits later graph phases")
    void appliesErrorPolicies() {
        final ArtifactKey<String> checked = ArtifactKey.of("checked");
        final ArtifactKey<String> completed = ArtifactKey.of("completed");
        final AtomicBoolean stoppedTail = new AtomicBoolean();
        final AtomicBoolean continuedTail = new AtomicBoolean();
        final GraphPhase stoppedCheck = errorPhase(checked, ErrorPolicy.STOP_ON_ERROR);
        final GraphPhase continuedCheck = errorPhase(checked, ErrorPolicy.CONTINUE);
        final GraphPhase stoppedLast = tailPhase(checked, completed, stoppedTail);
        final GraphPhase continuedLast = tailPhase(checked, completed, continuedTail);

        final PipelineResult<ArtifactSet> stopped = PhaseGraph.builder()
                .add(stoppedCheck).add(stoppedLast).build().run(RunOptions.defaults());
        final PipelineResult<ArtifactSet> continued = PhaseGraph.builder()
                .add(continuedCheck).add(continuedLast).build().run(RunOptions.defaults());

        assertAll(
                () -> assertThat(stopped.status()).isSameAs(PipelineStatus.STOPPED_ON_ERRORS),
                () -> assertThat(stopped.stoppedAt()).isEqualTo("check"),
                () -> assertThat(stoppedTail).isFalse(),
                () -> assertThat(continued.status()).isSameAs(PipelineStatus.COMPLETED),
                () -> assertThat(continuedTail).isTrue(),
                () -> assertThat(continued.output().get(completed)).isEqualTo("done"));
    }

    @Test
    @DisplayName("missing declared products emit AN0503 in declaration order without AN0500")
    void diagnosesMissingProducts() {
        final ArtifactKey<String> first = ArtifactKey.of("first");
        final ArtifactKey<String> second = ArtifactKey.of("second");
        final GraphPhase phase = GraphPhase.builder("broken")
                .produces(first, second)
                .action(context -> { })
                .build();

        final PipelineResult<ArtifactSet> result =
                PhaseGraph.builder().add(phase).build().run(RunOptions.defaults());

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.FAILED),
                () -> assertThat(result.stoppedAt()).isEqualTo("broken"),
                () -> assertThat(result.failedInput()).isNull(),
                () -> assertThat(result.failure()).isInstanceOf(IllegalStateException.class)
                        .hasMessage("phase \"broken\" completed without producing artifact \"first\""),
                () -> assertThat(result.diagnostics().codeIds()).containsExactly("AN0503"),
                () -> assertThat(result.diagnostics().all())
                        .extracting(diagnostic -> diagnostic.message().toPlainString())
                        .containsExactly(
                                "phase `broken` completed without producing artifact `first`",
                                "phase `broken` completed without producing artifact `second`"));
    }

    @Test
    @DisplayName("producing one declared key twice fails with AN0500")
    void diagnosesDuplicateProduction() {
        final ArtifactKey<String> output = ArtifactKey.of("output");
        final GraphPhase phase = GraphPhase.builder("duplicate")
                .produces(output)
                .action(context -> {
                    context.produce(output, "first");
                    context.produce(output, "second");
                })
                .build();

        final PipelineResult<ArtifactSet> result =
                PhaseGraph.builder().add(phase).build().run(RunOptions.defaults());

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.FAILED),
                () -> assertThat(result.failure()).isInstanceOf(IllegalStateException.class)
                        .hasMessage("phase \"duplicate\" already produced artifact \"output\""),
                () -> assertThat(result.diagnostics().codeIds()).containsExactly("AN0500"));
    }

    @Test
    @DisplayName("producing an undeclared key fails with AN0500")
    void diagnosesUndeclaredProduction() {
        final ArtifactKey<String> declared = ArtifactKey.of("declared");
        final ArtifactKey<String> undeclared = ArtifactKey.of("undeclared");
        final GraphPhase phase = GraphPhase.builder("invalid")
                .produces(declared)
                .action(context -> context.produce(undeclared, "value"))
                .build();

        final PipelineResult<ArtifactSet> result =
                PhaseGraph.builder().add(phase).build().run(RunOptions.defaults());

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.FAILED),
                () -> assertThat(result.failure()).isInstanceOf(IllegalStateException.class)
                        .hasMessage("phase \"invalid\" may not produce artifact \"undeclared\": "
                                + "declare it with produces(...)"),
                () -> assertThat(result.diagnostics().codeIds()).containsExactly("AN0500"));
    }

    @Test
    @DisplayName("cancellation before the first phase names that unstarted phase")
    void cancelsBeforeFirstPhase() {
        final ArtifactKey<String> output = ArtifactKey.of("output");
        final GraphPhase phase = GraphPhase.builder("first")
                .produces(output)
                .action(context -> context.produce(output, "never"))
                .build();
        try (CancellationSource source = CancellationSource.create()) {
            source.cancel();

            final PipelineResult<ArtifactSet> result = PhaseGraph.builder().add(phase).build().run(
                    RunOptions.defaults().withCancellation(source.token()));

            assertAll(
                    () -> assertThat(result.status()).isSameAs(PipelineStatus.CANCELLED),
                    () -> assertThat(result.stoppedAt()).isEqualTo("first"),
                    () -> assertThat(result.timings()).isEmpty());
        }
    }

    @Test
    @DisplayName("cancellation after one phase names the next phase that did not start")
    void cancelsBeforeNextPhase() {
        final ArtifactKey<String> first = ArtifactKey.of("first");
        final ArtifactKey<String> second = ArtifactKey.of("second");
        try (CancellationSource source = CancellationSource.create()) {
            final GraphPhase cancel = GraphPhase.builder("cancel")
                    .produces(first)
                    .action(context -> {
                        context.produce(first, "value");
                        source.cancel();
                    })
                    .build();
            final GraphPhase skipped = GraphPhase.builder("skipped")
                    .requires(first).produces(second)
                    .action(context -> context.produce(second, "never"))
                    .build();
            final PhaseGraph graph = PhaseGraph.builder().add(cancel).add(skipped).build();

            final PipelineResult<ArtifactSet> result = graph.run(
                    RunOptions.defaults().withCancellation(source.token()));

            assertAll(
                    () -> assertThat(result.status()).isSameAs(PipelineStatus.CANCELLED),
                    () -> assertThat(result.stoppedAt()).isEqualTo("skipped"),
                    () -> assertThat(result.output()).isNull(),
                    () -> assertThat(result.timings()).extracting(PhaseTiming::phase).containsExactly("cancel"));
        }
    }

    @Test
    @DisplayName("completed artifacts preserve production-call order within a phase")
    void preservesProductionCallOrder() {
        final ArtifactKey<String> declaredFirst = ArtifactKey.of("declared-first");
        final ArtifactKey<String> producedFirst = ArtifactKey.of("produced-first");
        final GraphPhase phase = GraphPhase.builder("emit")
                .produces(declaredFirst, producedFirst)
                .action(context -> {
                    context.produce(producedFirst, "one");
                    context.produce(declaredFirst, "two");
                })
                .build();

        final PipelineResult<ArtifactSet> result =
                PhaseGraph.builder().add(phase).build().run(RunOptions.defaults());

        assertThat(result.output().keys()).containsExactly(producedFirst, declaredFirst);
    }

    @Test
    @DisplayName("multiple product dumpers share one target without an inserted separator")
    void dumpsProductsInRegistrationOrder() {
        final ArtifactKey<String> first = ArtifactKey.of("first");
        final ArtifactKey<Integer> second = ArtifactKey.of("second");
        final GraphPhase phase = GraphPhase.builder("emit")
                .produces(first, second)
                .dumper(first, (artifact, out) -> out.append(artifact))
                .dumper(second, (artifact, out) -> out.append(Integer.toString(artifact)))
                .action(context -> {
                    context.produce(first, "a");
                    context.produce(second, 2);
                })
                .build();
        final StringBuilder dumped = new StringBuilder();

        final PipelineResult<ArtifactSet> result = PhaseGraph.builder().add(phase).build().run(
                RunOptions.defaults().withDumpAfter("emit", dumped));

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.COMPLETED),
                () -> assertThat(dumped).hasToString("a2"));
    }

    @Test
    @DisplayName("extra seeds are readable during a run but excluded from completed keys")
    void readsButExcludesUndeclaredSeeds() {
        final ArtifactKey<String> extra = ArtifactKey.of("extra");
        final ArtifactKey<String> output = ArtifactKey.of("output");
        final GraphPhase phase = GraphPhase.builder("phase").produces(output)
                .action(context -> context.produce(output, context.require(extra)))
                .build();

        final PipelineResult<ArtifactSet> result = PhaseGraph.builder().add(phase).build().run(
                RunOptions.defaults().withSeed(extra, "visible"));

        assertAll(
                () -> assertThat(result.output().get(output)).isEqualTo("visible"),
                () -> assertThat(result.output().keys()).containsExactly(output));
    }

    @Test
    @DisplayName("an empty graph completes with declared seeds only")
    void runsEmptyGraph() {
        final ArtifactKey<String> seed = ArtifactKey.of("seed");
        final PhaseGraph graph = PhaseGraph.builder().seed(seed).build();

        final PipelineResult<ArtifactSet> result = graph.run(RunOptions.defaults().withSeed(seed, "value"));

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.COMPLETED),
                () -> assertThat(result.output().keys()).containsExactly(seed),
                () -> assertThat(result.output().get(seed)).isEqualTo("value"),
                () -> assertThat(result.timings()).isEmpty());
    }

    @Test
    @DisplayName("run rejects a null options value by parameter name")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullOptions() {
        assertThatNullPointerException().isThrownBy(() -> PhaseGraph.builder().build().run(null))
                .withMessage("options");
    }

    /**
     * Creates a graph phase that reports one error and publishes its marker.
     *
     * @param output marker output key
     * @param policy successful-phase error policy
     * @return a new check phase
     */
    @NotNull
    private static GraphPhase errorPhase(@NotNull final ArtifactKey<String> output,
                                         @NotNull final ErrorPolicy policy) {
        return GraphPhase.builder("check").produces(output).errorPolicy(policy)
                .action(context -> {
                    context.diagnostics().error("invalid");
                    context.produce(output, "checked");
                })
                .build();
    }

    /**
     * Creates a tail phase that records execution and publishes a marker.
     *
     * @param input required marker key
     * @param output produced marker key
     * @param ran execution flag
     * @return a new tail phase
     */
    @NotNull
    private static GraphPhase tailPhase(@NotNull final ArtifactKey<String> input,
                                        @NotNull final ArtifactKey<String> output,
                                        @NotNull final AtomicBoolean ran) {
        return GraphPhase.builder("tail").requires(input).produces(output)
                .action(context -> {
                    ran.set(true);
                    context.produce(output, "done");
                })
                .build();
    }
}
