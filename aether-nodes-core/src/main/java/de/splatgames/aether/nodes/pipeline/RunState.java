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

import de.splatgames.aether.nodes.control.BudgetExceededException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.ControlCodes;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.FatalDiagnosticException;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Centralizes mutable state and terminal failure mapping shared by both pipeline runners.
 *
 * <p>One run thread owns an instance. Unit workers use only the immutable options, cancellation token, seed snapshot
 * and diagnostics forks arranged by their caller; terminal fields and listener dispatch stay on the run thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RunState {

    /**
     * Resolved open root collector.
     */
    @NotNull
    final Diagnostics diagnostics;

    /**
     * Whether finishing rather than snapshotting the collector is required.
     */
    final boolean ownsDiagnostics;

    /**
     * Run cancellation token.
     */
    @NotNull
    final Cancellation cancellation;

    /**
     * Failure-isolating listener dispatcher.
     */
    @NotNull
    final ListenerGroup listeners;

    /**
     * Validated immutable options for the run.
     */
    @NotNull
    final RunOptions options;

    /**
     * Immutable run-wide seed snapshot.
     */
    @NotNull
    final Map<ArtifactKey<?>, Object> seeds;

    /**
     * Mutable started-phase timing prefix.
     */
    @NotNull
    private final List<PhaseTiming> timings = new ArrayList<>();

    /**
     * Terminal status set on exactly one execution path.
     */
    @Nullable
    PipelineStatus status;

    /**
     * Final completed output before generic result construction.
     */
    @Nullable
    Object output;

    /**
     * Phase that stopped or would have continued the run.
     */
    @Nullable
    String stoppedAt;

    /**
     * Terminal cancellation, abort or unexpected throwable.
     */
    @Nullable
    Throwable failure;

    /**
     * Value handed to an unexpectedly failing linear phase.
     */
    @Nullable
    Object failedInput;

    /**
     * Stores resolved collaborators after collector validation.
     *
     * @param diagnostics the open root collector
     * @param ownsDiagnostics whether the runner created the collector
     * @param options the immutable run options
     */
    private RunState(@NotNull final Diagnostics diagnostics, final boolean ownsDiagnostics,
                     @NotNull final RunOptions options) {
        this.diagnostics = diagnostics;
        this.ownsDiagnostics = ownsDiagnostics;
        this.cancellation = options.cancellation();
        this.listeners = new ListenerGroup(options.listeners(), diagnostics);
        this.options = options;
        this.seeds = Collections.unmodifiableMap(new LinkedHashMap<>(options.seeds()));
    }

    /**
     * Resolves and validates the run collector without firing callbacks.
     *
     * @param options the already API-validated options
     * @return new mutable state owned by the run thread
     * @throws NullPointerException if {@code options} is {@code null}
     * @throws IllegalStateException if a supplied collector is finished or has already been joined
     */
    @NotNull
    @Contract("_ -> new")
    static RunState start(@NotNull final RunOptions options) {
        Objects.requireNonNull(options, "options");
        final Diagnostics supplied = options.diagnostics();
        final boolean ownsDiagnostics = supplied == null;
        final Diagnostics diagnostics = ownsDiagnostics
                ? Diagnostics.create(options.diagnosticPolicy())
                : supplied;
        if (!ownsDiagnostics && diagnostics.isFinished()) {
            throw new IllegalStateException("the supplied diagnostic collector is already finished");
        }
        // The baseline read also rejects a child collector that has already been joined.
        diagnostics.errorCount();
        return new RunState(diagnostics, ownsDiagnostics, options);
    }

    /**
     * Adds one started-phase timing in execution order.
     *
     * @param phase the phase name
     * @param nanos the non-negative function duration
     * @param units the non-negative fan-out size, or zero for whole-input work
     */
    void addTiming(@NotNull final String phase, final long nanos, final int units) {
        this.timings.add(new PhaseTiming(phase, nanos, units));
    }

    /**
     * Maps an abrupt phase exit to terminal state and any required diagnostic before notifying listeners.
     *
     * @param phaseName the abruptly ending phase
     * @param thrown the phase throwable
     * @param errorsBefore the accepted error count before invocation
     * @param failedInput the linear input to retain for an unexpected failure, or {@code null} for a graph run
     */
    void handleFailure(@NotNull final String phaseName, @NotNull final Throwable thrown,
                       final int errorsBefore, @Nullable final Object failedInput) {
        this.stoppedAt = phaseName;
        this.failure = thrown;
        if (thrown instanceof CancelledException) {
            this.status = PipelineStatus.CANCELLED;
        } else if (thrown instanceof FatalDiagnosticException) {
            this.status = PipelineStatus.ABORTED;
        } else if (thrown instanceof BudgetExceededException exceeded) {
            this.status = PipelineStatus.ABORTED;
            if (this.diagnostics.errorCount() == errorsBefore) {
                final String originalLabel = exceeded.label();
                final boolean needsPhaseLabel = originalLabel == null || originalLabel.isBlank();
                final BudgetExceededException argumentsSource = needsPhaseLabel
                        ? new BudgetExceededException(exceeded.dimension(), exceeded.limit(), phaseName)
                        : exceeded;
                final List<Arg> arguments = ControlCodes.arguments(argumentsSource);
                this.diagnostics.report(ControlCodes.of(exceeded.dimension()), null,
                        arguments.toArray(new Arg[0]));
            }
        } else {
            this.status = PipelineStatus.FAILED;
            this.failedInput = failedInput;
            this.diagnostics.report(PipelineCodes.PHASE_FAILED, null,
                    PipelineCodes.phaseFailure(phaseName, thrown));
        }
        this.listeners.afterPhaseFailed(phaseName, thrown);
    }

    /**
     * Writes one validated requested dump and converts non-fatal dumper failures to warnings.
     *
     * @param phaseName the successful phase name
     * @param dumper the phase dumper, or {@code null} when none was registered
     * @param artifact the non-null phase output
     * @throws NullPointerException if a requested dump has no validated dumper
     * @throws VirtualMachineError if the dumper raises one
     */
    void dump(@NotNull final String phaseName, @Nullable final ArtifactDumper<?> dumper,
              @NotNull final Object artifact) {
        final Appendable target = this.options.dumpTarget(phaseName);
        if (target == null) {
            return;
        }
        try {
            invokeDumper(Objects.requireNonNull(dumper, "validated dumper"), artifact, target);
        } catch (final Throwable thrown) {
            if (thrown instanceof VirtualMachineError fatal) {
                throw fatal;
            }
            this.diagnostics.report(PipelineCodes.DUMP_FAILED, null,
                    PipelineCodes.dumpFailure(phaseName, thrown));
        }
    }

    /**
     * Captures diagnostics, constructs the immutable terminal result and invokes final listeners.
     *
     * @param <O> public output type
     * @param completedOutput the completed output, or {@code null} for an unsuccessful run
     * @return the immutable result
     */
    @NotNull
    <O> PipelineResult<O> finish(@Nullable final O completedOutput) {
        final DiagnosticList diagnosticList = this.ownsDiagnostics
                ? this.diagnostics.finish()
                : this.diagnostics.snapshot();
        final PipelineResult<O> result = new PipelineResult<>(
                Objects.requireNonNull(this.status, "status"), completedOutput, this.stoppedAt,
                this.failure, this.failedInput, diagnosticList, this.timings);
        this.listeners.afterPipeline(result);
        return result;
    }

    /**
     * Invokes one erased dumper whose runtime artifact comes from its owning phase.
     *
     * @param dumper the validated phase dumper
     * @param artifact the phase output
     * @param target the configured destination
     * @throws Throwable if the dumper fails
     */
    @SuppressWarnings("unchecked") // A descriptor accepts only a dumper for its own output key or output type.
    private static void invokeDumper(@NotNull final ArtifactDumper<?> dumper, @NotNull final Object artifact,
                                     @NotNull final Appendable target) throws Throwable {
        final ArtifactDumper<Object> typed = (ArtifactDumper<Object>) dumper;
        typed.dump(artifact, target);
    }
}
