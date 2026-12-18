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

package de.splatgames.aether.nodes.process.isolation.internal.host;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.process.isolation.IsolationCodes;
import de.splatgames.aether.nodes.process.isolation.IsolationResult;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerFailure;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;

/**
 * Builds stable locationless diagnostics from settled isolation outcomes.
 *
 * <p>Standard-error notes are delegated to {@code StderrText} so public results and raw connections use the same
 * bounded rendering. The explicit failure mapping keeps caller configuration errors separate from worker bugs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class IsolationDiagnostics {

    /**
     * Prevents construction of the static utility.
     */
    private IsolationDiagnostics() {
    }

    /**
     * Converts one result without copying diagnostic lists already carried by guest outcomes.
     *
     * @param result settled result
     * @return deterministic diagnostics for the result
     * @throws NullPointerException if {@code result} is {@code null}
     */
    @NotNull
    public static DiagnosticList of(@NotNull final IsolationResult<?> result) {
        Objects.requireNonNull(result, "result");
        return switch (result) {
            case IsolationResult.Completed<?> completed -> completed.diagnostics();
            case IsolationResult.GuestFailure<?> failed -> failed.diagnostics();
            case IsolationResult.BudgetExceeded<?> exceeded -> exceeded.diagnostics();
            case IsolationResult.LimitExceeded<?> exceeded -> one(limitExceeded(exceeded));
            case IsolationResult.Cancelled<?> _ -> DiagnosticList.empty();
            case IsolationResult.WorkerFailed<?> failed -> one(workerFailed(failed));
        };
    }

    /**
     * Builds the hard-limit diagnostic and appends a non-blank detail note.
     *
     * @param result hard-limit outcome
     * @return locationless {@code AN0793} diagnostic
     */
    @NotNull
    private static Diagnostic limitExceeded(@NotNull final IsolationResult.LimitExceeded<?> result) {
        final Diagnostic.Builder builder = Diagnostic.builder(
                IsolationCodes.LIMIT_EXCEEDED,
                IsolationCodes.LIMIT_EXCEEDED.template().bind(Arg.text("limit", result.limit().label())));
        final Diagnostic.Builder withNote = result.detail().isBlank() ? builder : builder.note(result.detail());
        return withNote.build();
    }

    /**
     * Chooses the failure code and includes a bounded standard-error note where appropriate.
     *
     * @param result worker failure outcome
     * @return one locationless worker diagnostic
     */
    @NotNull
    private static Diagnostic workerFailed(@NotNull final IsolationResult.WorkerFailed<?> result) {
        final WorkerFailure failure = result.failure();
        final Diagnostic.Builder builder = switch (failure) {
            case LAUNCH_FAILED, START_TIMEOUT, TASK_LOAD_FAILED -> Diagnostic.builder(
                    IsolationCodes.WORKER_START_FAILED,
                    IsolationCodes.WORKER_START_FAILED.template().bind(Arg.text("detail", result.detail())));
            case CLASS_NOT_FOUND -> Diagnostic.builder(
                    IsolationCodes.CLASS_NOT_LOADABLE,
                    IsolationCodes.CLASS_NOT_LOADABLE.template().bind(Arg.code("class", result.detail())));
            case PROTOCOL_VIOLATION -> Diagnostic.builder(
                    IsolationCodes.PROTOCOL_VIOLATION,
                    IsolationCodes.PROTOCOL_VIOLATION.template().bind(Arg.text("detail", result.detail())));
            default -> Diagnostic.builder(
                    IsolationCodes.WORKER_FAILED,
                    IsolationCodes.WORKER_FAILED.template().bind(
                            Arg.text("failure", failure.label()),
                            Arg.text("detail", result.detail())));
        };
        if (failure == WorkerFailure.CLASS_NOT_FOUND) {
            return builder.build();
        }
        final String note = StderrText.note(result.stderrTail());
        return (note.isEmpty() ? builder : builder.note(note)).build();
    }

    /**
     * Wraps one diagnostic in the immutable diagnostic-list value.
     *
     * @param diagnostic diagnostic to retain
     * @return one-element list
     */
    @NotNull
    private static DiagnosticList one(@NotNull final Diagnostic diagnostic) {
        return DiagnosticList.of(List.of(diagnostic));
    }
}
