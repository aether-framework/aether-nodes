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
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Dispatches one run's listener stack while permanently isolating failed listeners.
 *
 * <p>Indexed array loops avoid iterator and callback allocation on every hook. The closed flag prevents a final-hook
 * failure from mutating diagnostics after the result has captured them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ListenerGroup {

    /**
     * Listener instances in registration order, including repeated identities.
     */
    @NotNull
    private final PipelineListener[] listeners;

    /**
     * Per-registration disable flags, so repeated registrations fail independently.
     */
    @NotNull
    private final boolean[] disabled;

    /**
     * Collector used for hook-failure diagnostics before result construction.
     */
    @NotNull
    private final Diagnostics diagnostics;

    /**
     * Whether the result's diagnostic list has already been captured.
     */
    private boolean closed;

    /**
     * Snapshots registrations for one run.
     *
     * @param listeners the unmodifiable registration list
     * @param diagnostics the resolved run collector
     * @throws NullPointerException if an argument or listener is {@code null}
     */
    ListenerGroup(@NotNull final @Unmodifiable List<PipelineListener> listeners,
                  @NotNull final Diagnostics diagnostics) {
        Objects.requireNonNull(listeners, "listeners");
        this.listeners = listeners.toArray(new PipelineListener[0]);
        for (int index = 0; index < this.listeners.length; index++) {
            this.listeners[index] = Objects.requireNonNull(this.listeners[index], "listener");
        }
        this.disabled = new boolean[this.listeners.length];
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
    }

    /**
     * Invokes pipeline-start hooks in registration order.
     *
     * @param phases the pipeline's unmodifiable phase-name list
     * @throws NullPointerException if {@code phases} is {@code null}
     */
    void beforePipeline(@NotNull final @Unmodifiable List<String> phases) {
        Objects.requireNonNull(phases, "phases");
        for (int index = 0; index < this.listeners.length; index++) {
            if (!this.disabled[index]) {
                try {
                    this.listeners[index].beforePipeline(phases);
                } catch (final Throwable failure) {
                    this.failed(index, "beforePipeline", failure);
                }
            }
        }
    }

    /**
     * Invokes phase-start hooks in registration order.
     *
     * @param phase the phase name
     * @throws NullPointerException if {@code phase} is {@code null}
     */
    void beforePhase(@NotNull final String phase) {
        Objects.requireNonNull(phase, "phase");
        for (int index = 0; index < this.listeners.length; index++) {
            if (!this.disabled[index]) {
                try {
                    this.listeners[index].beforePhase(phase);
                } catch (final Throwable failure) {
                    this.failed(index, "beforePhase", failure);
                }
            }
        }
    }

    /**
     * Invokes unit-start hooks in registration order on the run thread.
     *
     * @param phase the phase name
     * @param unit the zero-based element index
     * @throws NullPointerException if {@code phase} is {@code null}
     */
    void beforeUnit(@NotNull final String phase, final int unit) {
        Objects.requireNonNull(phase, "phase");
        for (int index = 0; index < this.listeners.length; index++) {
            if (!this.disabled[index]) {
                try {
                    this.listeners[index].beforeUnit(phase, unit);
                } catch (final Throwable failure) {
                    this.failed(index, "beforeUnit", failure);
                }
            }
        }
    }

    /**
     * Invokes successful-unit hooks in reverse registration order on the run thread.
     *
     * @param phase the phase name
     * @param unit the zero-based element index
     * @param nanos the measured unit-function duration
     * @throws NullPointerException if {@code phase} is {@code null}
     */
    void afterUnit(@NotNull final String phase, final int unit, final long nanos) {
        Objects.requireNonNull(phase, "phase");
        for (int index = this.listeners.length - 1; index >= 0; index--) {
            if (!this.disabled[index]) {
                try {
                    this.listeners[index].afterUnit(phase, unit, nanos);
                } catch (final Throwable failure) {
                    this.failed(index, "afterUnit", failure);
                }
            }
        }
    }

    /**
     * Invokes successful-phase hooks in reverse registration order.
     *
     * @param phase the phase name
     * @param artifact the phase output
     * @param nanos the measured function duration
     * @throws NullPointerException if {@code phase} or {@code artifact} is {@code null}
     */
    void afterPhase(@NotNull final String phase, @NotNull final Object artifact, final long nanos) {
        Objects.requireNonNull(phase, "phase");
        Objects.requireNonNull(artifact, "artifact");
        for (int index = this.listeners.length - 1; index >= 0; index--) {
            if (!this.disabled[index]) {
                try {
                    this.listeners[index].afterPhase(phase, artifact, nanos);
                } catch (final Throwable failure) {
                    this.failed(index, "afterPhase", failure);
                }
            }
        }
    }

    /**
     * Invokes failed-phase hooks in reverse registration order.
     *
     * @param phase the phase name
     * @param throwable the phase failure
     * @throws NullPointerException if {@code phase} or {@code throwable} is {@code null}
     */
    void afterPhaseFailed(@NotNull final String phase, @NotNull final Throwable throwable) {
        Objects.requireNonNull(phase, "phase");
        Objects.requireNonNull(throwable, "throwable");
        for (int index = this.listeners.length - 1; index >= 0; index--) {
            if (!this.disabled[index]) {
                try {
                    this.listeners[index].afterPhaseFailed(phase, throwable);
                } catch (final Throwable failure) {
                    this.failed(index, "afterPhaseFailed", failure);
                }
            }
        }
    }

    /**
     * Closes diagnostic reporting and invokes final hooks in reverse registration order.
     *
     * @param result the exact result about to be returned
     * @throws NullPointerException if {@code result} is {@code null}
     */
    void afterPipeline(@NotNull final PipelineResult<?> result) {
        Objects.requireNonNull(result, "result");
        this.closed = true;
        for (int index = this.listeners.length - 1; index >= 0; index--) {
            if (!this.disabled[index]) {
                try {
                    this.listeners[index].afterPipeline(result);
                } catch (final Throwable failure) {
                    this.failed(index, "afterPipeline", failure);
                }
            }
        }
    }

    /**
     * Disables one registration and reports its first non-fatal hook failure while diagnostics remain open.
     *
     * @param index the registration index
     * @param hook the exact callback name
     * @param failure the callback throwable
     * @throws VirtualMachineError if the callback raised one
     */
    private void failed(final int index, @NotNull final String hook, @NotNull final Throwable failure) {
        if (failure instanceof VirtualMachineError fatal) {
            throw fatal;
        }
        this.disabled[index] = true;
        if (!this.closed) {
            this.diagnostics.report(PipelineCodes.LISTENER_FAILED, null,
                    PipelineCodes.listenerFailure(this.listeners[index], failure, hook));
        }
    }
}
