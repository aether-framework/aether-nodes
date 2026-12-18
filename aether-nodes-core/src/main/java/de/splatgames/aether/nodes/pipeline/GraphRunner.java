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

import de.splatgames.aether.nodes.control.CancelledException;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Executes a prevalidated artifact graph sequentially in its topological order.
 *
 * <p>The production map preserves successful produce-call order. Each phase receives a separate immutable visibility
 * view, preventing reads of products it did not declare while keeping all run seeds visible.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class GraphRunner {

    /**
     * Prevents construction of the stateless graph runner.
     */
    private GraphRunner() {
    }

    /**
     * Validates run options, executes all phases and constructs one terminal result.
     *
     * @param order the precomputed execution-order descriptors
     * @param orderNames the precomputed execution-order names
     * @param nameSet the graph phase-name membership set
     * @param seedKeys the declared seeds in declaration order
     * @param options the immutable run settings
     * @return the immutable terminal result
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a dump name is unknown or a declared seed value is absent
     * @throws IllegalStateException if a requested phase has no dumper or a collector is unusable
     * @throws VirtualMachineError if a phase, dumper or listener raises one
     */
    @NotNull
    static PipelineResult<ArtifactSet> run(@NotNull final GraphPhase[] order,
            @NotNull final @Unmodifiable List<String> orderNames,
            @NotNull final Set<String> nameSet,
            @NotNull final @Unmodifiable List<ArtifactKey<?>> seedKeys,
            @NotNull final RunOptions options) {
        Objects.requireNonNull(order, "order");
        Objects.requireNonNull(orderNames, "orderNames");
        Objects.requireNonNull(nameSet, "nameSet");
        Objects.requireNonNull(seedKeys, "seedKeys");
        Objects.requireNonNull(options, "options");
        validateDumps(order, nameSet, options);
        validateSeeds(seedKeys, options);
        final RunState state = RunState.start(options);
        return execute(order, orderNames, seedKeys, state);
    }

    /**
     * Runs every graph phase and preserves only completed output.
     *
     * @param order the precomputed execution-order descriptors
     * @param orderNames the precomputed execution-order names
     * @param seedKeys the declared seed identities
     * @param state the initialized mutable run state
     * @return the immutable terminal result
     * @throws IllegalStateException if validated graph state is inconsistent
     * @throws VirtualMachineError if a phase, dumper or listener raises one
     */
    @NotNull
    private static PipelineResult<ArtifactSet> execute(@NotNull final GraphPhase[] order,
            @NotNull final List<String> orderNames,
            @NotNull final List<ArtifactKey<?>> seedKeys,
            @NotNull final RunState state) {
        state.listeners.beforePipeline(orderNames);
        final Map<ArtifactKey<?>, Object> products = new LinkedHashMap<>();
        boolean ranAll = true;

        for (final GraphPhase phase : order) {
            try {
                state.cancellation.checkCancelled();
            } catch (final CancelledException cancelled) {
                state.status = PipelineStatus.CANCELLED;
                state.stoppedAt = phase.name();
                state.failure = cancelled;
                ranAll = false;
                break;
            }

            state.listeners.beforePhase(phase.name());
            final int errorsBefore = state.diagnostics.errorCount();
            final ArtifactView view = viewFor(phase, products, state.seeds);
            final Set<ArtifactKey<?>> producedHere = new LinkedHashSet<>();
            int units = 0;
            final long started = System.nanoTime();
            final long nanos;
            final int errorsAfter;
            try {
                if (phase.isPerUnit()) {
                    final ArtifactKey<?> inputKey = Objects.requireNonNull(phase.unitInput(), "unit input");
                    final Object input = view.find(inputKey);
                    if (input == null) {
                        throw new IllegalStateException(GraphPhaseContext.unavailable(phase.name(), inputKey));
                    }
                    if (input instanceof List<?> list) {
                        units = list.size();
                    }
                    final List<?> result = UnitFanOut.run(
                            phase.name(), Objects.requireNonNull(phase.unitFunction(), "unit function"),
                            input, state, view);
                    final ArtifactKey<?> outputKey = Objects.requireNonNull(phase.unitOutput(), "unit output");
                    products.put(outputKey, result);
                    producedHere.add(outputKey);
                } else {
                    final GraphPhaseContext context = new GraphPhaseContext(
                            phase.name(), state.diagnostics, state.cancellation, view, phase.produces(), products);
                    try {
                        Objects.requireNonNull(phase.action(), "action").run(context);
                    } finally {
                        context.invalidate();
                    }
                    producedHere.addAll(context.producedHere());
                }
                nanos = System.nanoTime() - started;
                errorsAfter = state.diagnostics.errorCount();
            } catch (final Throwable thrown) {
                if (thrown instanceof VirtualMachineError fatal) {
                    throw fatal;
                }
                state.addTiming(phase.name(), System.nanoTime() - started, units);
                state.handleFailure(phase.name(), thrown, errorsBefore, null);
                ranAll = false;
                break;
            }

            ArtifactKey<?> firstMissing = null;
            for (final ArtifactKey<?> key : phase.produces()) {
                if (!producedHere.contains(key)) {
                    if (firstMissing == null) {
                        firstMissing = key;
                    }
                    state.diagnostics.report(PipelineCodes.ARTIFACT_NOT_PRODUCED, null,
                            PipelineCodes.missingArtifact(phase.name(), key));
                }
            }
            if (firstMissing != null) {
                final IllegalStateException missing = new IllegalStateException("phase \"" + phase.name()
                        + "\" completed without producing artifact \"" + firstMissing.name() + "\"");
                state.status = PipelineStatus.FAILED;
                state.stoppedAt = phase.name();
                state.failure = missing;
                state.failedInput = null;
                state.addTiming(phase.name(), nanos, units);
                state.listeners.afterPhaseFailed(phase.name(), missing);
                ranAll = false;
                break;
            }

            state.addTiming(phase.name(), nanos, units);
            for (final Map.Entry<ArtifactKey<?>, ArtifactDumper<?>> entry : phase.dumpers().entrySet()) {
                state.dump(phase.name(), entry.getValue(),
                        Objects.requireNonNull(products.get(entry.getKey()), "produced artifact"));
            }
            final Map<ArtifactKey<?>, Object> phaseValues = new LinkedHashMap<>();
            for (final ArtifactKey<?> key : producedHere) {
                phaseValues.put(key, Objects.requireNonNull(products.get(key), "produced artifact"));
            }
            final ArtifactSet phaseArtifacts = new ArtifactSet(phaseValues);
            state.listeners.afterPhase(phase.name(), phaseArtifacts, nanos);
            if (phase.errorPolicy() == ErrorPolicy.STOP_ON_ERROR && errorsAfter > errorsBefore) {
                state.status = PipelineStatus.STOPPED_ON_ERRORS;
                state.stoppedAt = phase.name();
                ranAll = false;
                break;
            }
        }

        ArtifactSet completed = null;
        if (ranAll) {
            state.status = PipelineStatus.COMPLETED;
            final Map<ArtifactKey<?>, Object> values = new LinkedHashMap<>();
            for (final ArtifactKey<?> key : seedKeys) {
                values.put(key, Objects.requireNonNull(state.seeds.get(key), "validated seed"));
            }
            values.putAll(products);
            completed = new ArtifactSet(values);
            state.output = completed;
        }
        return state.finish(completed);
    }

    /**
     * Resolves exactly the declared requirements and keeps all run seeds as fallback values.
     *
     * @param phase the active descriptor
     * @param products the prior production map
     * @param seeds the run-wide seed snapshot
     * @return a new immutable visibility view
     */
    @NotNull
    private static ArtifactView viewFor(@NotNull final GraphPhase phase,
                                        @NotNull final Map<ArtifactKey<?>, Object> products,
                                        @NotNull final Map<ArtifactKey<?>, Object> seeds) {
        final Map<ArtifactKey<?>, Object> resolved = new LinkedHashMap<>();
        for (final ArtifactKey<?> key : phase.requires()) {
            final Object product = products.get(key);
            if (product != null) {
                resolved.put(key, product);
            } else {
                final Object seed = seeds.get(key);
                if (seed != null) {
                    resolved.put(key, seed);
                }
            }
        }
        return ArtifactView.fromSnapshots(resolved, seeds);
    }

    /**
     * Validates dump requests in registration order before collector creation.
     *
     * @param order the execution-order descriptors
     * @param nameSet the phase-name membership set
     * @param options the run options
     * @throws IllegalArgumentException if a requested name is absent
     * @throws IllegalStateException if the requested phase has no registered dumper
     */
    private static void validateDumps(@NotNull final GraphPhase[] order,
                                      @NotNull final Set<String> nameSet,
                                      @NotNull final RunOptions options) {
        if (options.dumpedPhases().isEmpty()) {
            return;
        }
        final Map<String, GraphPhase> phasesByName = new LinkedHashMap<>();
        for (final GraphPhase phase : order) {
            phasesByName.put(phase.name(), phase);
        }
        for (final String name : options.dumpedPhases()) {
            if (!nameSet.contains(name)) {
                throw new IllegalArgumentException("no phase named \"" + name + "\" exists in this graph");
            }
            final GraphPhase phase = Objects.requireNonNull(phasesByName.get(name), "graph name index");
            if (phase.dumpers().isEmpty()) {
                throw new IllegalStateException("phase \"" + name
                        + "\" has no dumper; call GraphPhase.Builder.dumper before requesting a dump");
            }
        }
    }

    /**
     * Validates every declared seed in declaration order before collector creation.
     *
     * @param seedKeys the declared seed identities
     * @param options the run options
     * @throws IllegalArgumentException if a declared seed has no supplied value
     */
    private static void validateSeeds(@NotNull final List<ArtifactKey<?>> seedKeys,
                                      @NotNull final RunOptions options) {
        for (final ArtifactKey<?> key : seedKeys) {
            if (!options.seeds().containsKey(key)) {
                throw new IllegalArgumentException("no value was supplied for the declared seed \"" + key.name()
                        + "\"; call RunOptions.withSeed");
            }
        }
    }
}
