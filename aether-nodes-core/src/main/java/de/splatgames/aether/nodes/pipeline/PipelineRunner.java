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
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Executes one linear run while confining erased generic invocation to the package implementation.
 *
 * <p>The phase chain is type-safe by construction through {@link Pipeline#then(Phase)}. Whole-input and per-unit
 * descriptors share terminal-state mapping, diagnostics ownership and listener isolation through {@link RunState}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PipelineRunner {

    /**
     * Prevents construction of the stateless runner.
     */
    private PipelineRunner() {
    }

    /**
     * Validates API-facing inputs and executes one isolated run.
     *
     * @param <I> pipeline input type
     * @param <O> pipeline output type
     * @param phases the pipeline phase array
     * @param phaseNames the pipeline name list
     * @param nameSet the pipeline name membership set
     * @param input the first phase input
     * @param options the run options
     * @return the immutable terminal result
     * @throws NullPointerException if {@code input} or {@code options} is {@code null}
     * @throws IllegalArgumentException if a requested dump phase is absent
     * @throws IllegalStateException if a dump phase has no dumper or the supplied collector is unusable
     * @throws VirtualMachineError if a phase, dumper or listener raises one
     */
    @NotNull
    static <I, O> PipelineResult<O> run(@NotNull final Phase<?, ?>[] phases,
                                        @NotNull final @Unmodifiable List<String> phaseNames,
                                        @NotNull final Set<String> nameSet,
                                        @NotNull final I input,
                                        @NotNull final RunOptions options) {
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(options, "options");
        validateDumps(phases, nameSet, options);
        final RunState state = RunState.start(options);
        return execute(phases, phaseNames, input, state);
    }

    /**
     * Runs phases in order and constructs the one terminal result.
     *
     * @param <O> public pipeline output type
     * @param phases the immutable execution-order descriptors
     * @param phaseNames the immutable execution-order names
     * @param input the non-null first input
     * @param state the initialized mutable run state
     * @return the immutable terminal result
     * @throws NullPointerException internally when a whole-input phase returns {@code null}; the run catches this
     *         signal and represents it as a failed result
     * @throws VirtualMachineError if a phase, dumper or listener raises one
     */
    @NotNull
    private static <O> PipelineResult<O> execute(@NotNull final Phase<?, ?>[] phases,
                                                  @NotNull final List<String> phaseNames,
                                                  @NotNull final Object input,
                                                  @NotNull final RunState state) {
        state.listeners.beforePipeline(phaseNames);
        final ArtifactView artifacts = ArtifactView.of(state.seeds);
        Object current = input;
        boolean ranAll = true;

        for (final Phase<?, ?> phase : phases) {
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
            final int units = phase.isPerUnit() && current instanceof List<?> list ? list.size() : 0;
            final long started = System.nanoTime();
            final Object produced;
            final int errorsAfter;
            final long nanos;
            try {
                if (phase.isPerUnit()) {
                    produced = UnitFanOut.run(
                            phase.name(), phase.unitFunction(), current, state, artifacts);
                } else {
                    final RunPhaseContext context = new RunPhaseContext(
                            phase.name(), -1, state.diagnostics, state.cancellation, artifacts);
                    try {
                        produced = invoke(phase, context, current);
                    } finally {
                        context.invalidate();
                    }
                    if (produced == null) {
                        throw new NullPointerException("the phase function returned null");
                    }
                }
                errorsAfter = state.diagnostics.errorCount();
                nanos = System.nanoTime() - started;
            } catch (final Throwable thrown) {
                if (thrown instanceof VirtualMachineError fatal) {
                    throw fatal;
                }
                state.addTiming(phase.name(), System.nanoTime() - started, units);
                state.handleFailure(phase.name(), thrown, errorsBefore, current);
                ranAll = false;
                break;
            }
            state.addTiming(phase.name(), nanos, units);
            current = produced;
            state.dump(phase.name(), phase.dumper(), produced);
            state.listeners.afterPhase(phase.name(), produced, nanos);
            if (phase.errorPolicy() == ErrorPolicy.STOP_ON_ERROR && errorsAfter > errorsBefore) {
                state.status = PipelineStatus.STOPPED_ON_ERRORS;
                state.stoppedAt = phase.name();
                ranAll = false;
                break;
            }
        }

        if (ranAll) {
            state.status = PipelineStatus.COMPLETED;
            state.output = current;
        }
        @SuppressWarnings("unchecked") // The final phase output parameter is O before array erasure.
        final O output = (O) state.output;
        return state.finish(output);
    }

    /**
     * Invokes one erased whole-input function whose types were linked by the public append signature.
     *
     * @param phase the current descriptor
     * @param context the active phase context
     * @param input the preceding phase output
     * @return the callback result, including {@code null} for contract checking
     */
    @Nullable
    @SuppressWarnings("unchecked") // Pipeline.then proves adjacent generic compatibility before array erasure.
    private static Object invoke(@NotNull final Phase<?, ?> phase,
                                 @NotNull final PhaseContext context,
                                 @NotNull final Object input) {
        final PhaseFunction<Object, Object> function =
                (PhaseFunction<Object, Object>) phase.function();
        return function.apply(context, input);
    }

    /**
     * Validates requested dump names and dumper presence in registration order without creating run state.
     *
     * @param phases the pipeline phase array
     * @param nameSet the pipeline name membership set
     * @param options the requested dump settings
     * @throws IllegalArgumentException if a requested phase does not exist
     * @throws IllegalStateException if a requested phase has no dumper or pipeline state is inconsistent
     */
    private static void validateDumps(@NotNull final Phase<?, ?>[] phases,
                                      @NotNull final Set<String> nameSet,
                                      @NotNull final RunOptions options) {
        if (options.dumpedPhases().isEmpty()) {
            return;
        }
        final Map<String, Phase<?, ?>> phasesByName = new HashMap<>(phases.length);
        for (final Phase<?, ?> phase : phases) {
            phasesByName.put(phase.name(), phase);
        }
        for (final String name : options.dumpedPhases()) {
            if (!nameSet.contains(name)) {
                throw new IllegalArgumentException("no phase named \"" + name + "\" exists in this pipeline");
            }
            final Phase<?, ?> phase = phasesByName.get(name);
            if (phase == null) {
                throw new IllegalStateException("pipeline name index is inconsistent for phase " + name);
            }
            if (phase.dumper() == null) {
                throw new IllegalStateException("phase \"" + name
                        + "\" has no dumper; call Phase.withDumper before requesting a dump");
            }
        }
    }
}
