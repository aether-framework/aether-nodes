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
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Describes the terminal status, diagnostics and timing prefix of one pipeline run.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=pipelineFailure :
 * final PipelineResult<Integer> result = Pipeline
 *         .<String, Integer>start("parse", (context, input) -> Integer.parseInt(input))
 *         .run("42");
 * final String summary = switch (result.status()) {
 *     case COMPLETED -> "value=" + result.output();
 *     case STOPPED_ON_ERRORS, ABORTED, FAILED -> "stopped=" + result.stoppedAt();
 *     case CANCELLED -> "cancelled=" + result.stoppedAt();
 * };
 * try {
 *     result.outputOrThrow();
 * } catch (final PipelineException exception) {
 *     return summary + ":" + exception.result().status();
 * }
 * return summary;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Value matrix</h2>
 * Output is non-null exactly for {@link PipelineStatus#COMPLETED}. The stopped phase is null exactly for completion.
 * Failure is non-null for cancellation, abort and failure. Failed input is retained only for
 * {@link PipelineStatus#FAILED}, allowing replay without pinning successful or intentionally aborted artifacts.
 * Cancellation observed between phases names the phase that was not started; cancellation thrown inside a phase names
 * that phase.
 *
 * <p>Timings are in execution order and include every started phase, including one that ended abruptly. A phase that
 * did not start contributes no timing. Diagnostics are the finished list of a pipeline-owned collector or a snapshot
 * of a caller-owned collector. A non-retaining collector may therefore yield an empty list even when the status is
 * {@link PipelineStatus#STOPPED_ON_ERRORS}.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe once returned. The output and failed input retain caller or phase values;
 * their own thread safety is not strengthened.
 *
 * @param <O> completed output type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see #outputOrThrow()
 */
public final class PipelineResult<O> {

    /**
     * Terminal run classification.
     */
    @NotNull
    private final PipelineStatus status;

    /**
     * Completed output, present only for completion.
     */
    @Nullable
    private final O output;

    /**
     * Phase that stopped or would have continued the run.
     */
    @Nullable
    private final String stoppedAt;

    /**
     * Cancellation, abort or failure throwable.
     */
    @Nullable
    private final Throwable failure;

    /**
     * Input handed to an unexpectedly failing linear phase, or null for graph runs.
     */
    @Nullable
    private final Object failedInput;

    /**
     * Immutable retained diagnostics at the result boundary.
     */
    @NotNull
    private final DiagnosticList diagnostics;

    /**
     * Immutable timing prefix in execution order.
     */
    @NotNull
    private final List<PhaseTiming> timings;

    /**
     * Stores one internally validated result and snapshots its timing list.
     *
     * @param status the terminal classification
     * @param output the completed output, or {@code null}
     * @param stoppedAt the stopping phase, or {@code null}
     * @param failure the terminal throwable, or {@code null}
     * @param failedInput the replayable failing input, or {@code null}
     * @param diagnostics the final diagnostic value
     * @param timings the started-phase timing prefix
     * @throws NullPointerException if {@code status}, {@code diagnostics} or {@code timings} is {@code null}
     */
    PipelineResult(@NotNull final PipelineStatus status, @Nullable final O output,
                   @Nullable final String stoppedAt, @Nullable final Throwable failure,
                   @Nullable final Object failedInput, @NotNull final DiagnosticList diagnostics,
                   @NotNull final List<PhaseTiming> timings) {
        this.status = Objects.requireNonNull(status, "status");
        this.output = output;
        this.stoppedAt = stoppedAt;
        this.failure = failure;
        this.failedInput = failedInput;
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.timings = List.copyOf(Objects.requireNonNull(timings, "timings"));
    }

    /**
     * Returns the terminal run classification.
     *
     * @return the status that selected all nullable accessors
     */
    @NotNull
    @Contract(pure = true)
    public PipelineStatus status() {
        return this.status;
    }

    /**
     * Reports whether every phase returned normally.
     *
     * @return {@code true} exactly when {@link #status()} is {@link PipelineStatus#COMPLETED}
     */
    @Contract(pure = true)
    public boolean isCompleted() {
        return this.status == PipelineStatus.COMPLETED;
    }

    /**
     * Returns the final artifact only for a completed run.
     *
     * @return the non-null completed output, or {@code null} for every other status
     */
    @Nullable
    @Contract(pure = true)
    public O output() {
        return this.output;
    }

    /**
     * Returns completed output or converts the terminal condition at a fail-fast boundary.
     *
     * <p>Cancellation rethrows the original {@link CancelledException} instance. Stop-on-error, abort and unexpected
     * failure create a {@link PipelineException} carrying this exact result.
     *
     * @return the completed non-null output
     * @throws CancelledException if the run was cancelled
     * @throws PipelineException if the run stopped on errors, aborted or failed
     */
    @NotNull
    public O outputOrThrow() {
        return switch (this.status) {
            case COMPLETED -> Objects.requireNonNull(this.output, "completed output");
            case CANCELLED -> throw (CancelledException) Objects.requireNonNull(this.failure, "cancellation failure");
            case STOPPED_ON_ERRORS, ABORTED, FAILED -> throw new PipelineException(this);
        };
    }

    /**
     * Returns the phase that stopped the run or was skipped by cancellation.
     *
     * @return {@code null} exactly for completion, otherwise the relevant phase name
     */
    @Nullable
    @Contract(pure = true)
    public String stoppedAt() {
        return this.stoppedAt;
    }

    /**
     * Returns the throwable that caused cancellation, abort or unexpected failure.
     *
     * @return the terminal throwable for cancellation, abort or failure; otherwise {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public Throwable failure() {
        return this.failure;
    }

    /**
     * Returns the value handed to an unexpectedly failing linear phase.
     *
     * <p>A graph run has no single phase input and therefore returns {@code null}, including when its status is
     * {@link PipelineStatus#FAILED}.
     *
     * @return the failing linear phase input for {@link PipelineStatus#FAILED}, otherwise {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public Object failedInput() {
        return this.failedInput;
    }

    /**
     * Returns diagnostics captured after the last started phase.
     *
     * @return the immutable retained diagnostic list
     */
    @NotNull
    @Contract(pure = true)
    public DiagnosticList diagnostics() {
        return this.diagnostics;
    }

    /**
     * Returns one timing per started phase in execution order.
     *
     * @return the pre-built unmodifiable timing prefix
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<PhaseTiming> timings() {
        return this.timings;
    }

    /**
     * Returns a bounded summary without rendering output, failures or failing input.
     *
     * @return status, stopped phase, started-phase count and diagnostic count
     */
    @NotNull
    @Override
    public String toString() {
        return "PipelineResult[status=" + this.status + ", stoppedAt=" + this.stoppedAt
                + ", phases=" + this.timings.size() + ", diagnostics=" + this.diagnostics.size() + "]";
    }
}
