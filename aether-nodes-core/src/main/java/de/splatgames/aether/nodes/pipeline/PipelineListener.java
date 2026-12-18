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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Observes pipeline, phase and per-unit boundaries for tracing, metrics and lightweight instrumentation.
 *
 * <h2>Ordering and failure isolation</h2>
 * Before hooks run in listener registration order. After and failed hooks run in reverse order, providing stack
 * discipline. Every hook, including per-unit hooks, executes on the thread that called {@link Pipeline#run(Object)} or
 * {@link PhaseGraph#run(RunOptions)}. A throwable other than {@link VirtualMachineError} emits
 * {@link PipelineCodes#LISTENER_FAILED} and disables that registration for the rest of the run. A failure from
 * {@link #afterPipeline(PipelineResult)} is discarded because the result and its diagnostic list are already final.
 *
 * <p>{@link #beforeUnit(String, int)} fires in index order for every input element before any unit function starts.
 * After all units finish successfully, {@link #afterUnit(String, int, long)} fires in index order for each unit whose
 * function returned normally. A fan-out that ends abruptly fires no after-unit hooks and one
 * {@link #afterPhaseFailed(String, Throwable)} hook for the phase.
 *
 * <p>{@link #afterPhase(String, Object, long)} receives a successful phase output. {@link #afterPhaseFailed(String,
 * Throwable)} receives phases that ended abruptly through cancellation, a fatal diagnostic, budget exhaustion or an
 * unexpected failure; it does not run when a completed phase merely stops on errors. Each enabled listener receives
 * {@link #afterPipeline(PipelineResult)} exactly once for a run that returns a result.
 *
 * <h2>Implementation contract</h2>
 * Hooks must be cheap and must not retain the phase-name list or artifact beyond the run unless the implementation
 * deliberately owns that retention cost. Every method is default by design, so the listener has no abstract method
 * and cannot be implemented as a lambda whose generated class name is unstable across runs.
 *
 * <h2>Thread safety</h2>
 * Hooks of one run are serialized on its calling thread. A listener registered in options shared by concurrent runs
 * may receive concurrent calls and provides any synchronization its state requires.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see RunOptions#withListener(PipelineListener)
 */
@ApiStatus.OverrideOnly
public interface PipelineListener {

    /**
     * Observes a validated run before cancellation is checked for the first phase.
     *
     * @param phases the unmodifiable phase names in execution order
     */
    default void beforePipeline(@NotNull final @Unmodifiable List<String> phases) {
    }

    /**
     * Observes one phase after its cancellation precheck and before its function runs.
     *
     * @param phase the phase name
     */
    default void beforePhase(@NotNull final String phase) {
    }

    /**
     * Observes one planned unit before any unit body in that phase starts.
     *
     * @param phase the phase name
     * @param unit the zero-based input element index
     */
    default void beforeUnit(@NotNull final String phase,
                            @Range(from = 0, to = Integer.MAX_VALUE) final int unit) {
    }

    /**
     * Observes one normally returned unit after every unit in that phase has finished.
     *
     * @param phase the phase name
     * @param unit the zero-based input element index
     * @param nanos the non-negative unit-function duration in nanoseconds
     */
    default void afterUnit(@NotNull final String phase,
                           @Range(from = 0, to = Integer.MAX_VALUE) final int unit,
                           final long nanos) {
    }

    /**
     * Observes one successful phase after any requested dump.
     *
     * @param phase the phase name
     * @param artifact the non-null phase output
     * @param nanos the non-negative function duration in nanoseconds
     */
    default void afterPhase(@NotNull final String phase, @NotNull final Object artifact, final long nanos) {
    }

    /**
     * Observes one phase that ended abruptly.
     *
     * @param phase the phase name
     * @param failure the throwable that determined the terminal status
     */
    default void afterPhaseFailed(@NotNull final String phase, @NotNull final Throwable failure) {
    }

    /**
     * Observes the exact final result immediately before it is returned when this listener remains enabled.
     *
     * <p>A listener disabled by an earlier hook receives no final callback. A throwable from this callback is discarded
     * and cannot add a diagnostic because the result is already built.
     *
     * @param result the immutable result returned by the run
     */
    default void afterPipeline(@NotNull final PipelineResult<?> result) {
    }
}
