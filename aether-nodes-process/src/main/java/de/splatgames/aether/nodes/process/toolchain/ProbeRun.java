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

package de.splatgames.aether.nodes.process.toolchain;

import de.splatgames.aether.nodes.process.exec.ExecOutcome;
import de.splatgames.aether.nodes.process.exec.ExecResult;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Carries the subset of process results needed by discovery and its in-memory fakes.
 *
 * @param status stable outcome class
 * @param exitCode direct-child exit code for {@link Status#EXITED}, otherwise {@code -1}
 * @param stdout UTF-8 decoded bounded standard output
 * @param stderr UTF-8 decoded bounded standard error
 * @param detail launch-failure detail, otherwise empty
 * @author Erik Pförtner
 * @since 0.1.0
 */
record ProbeRun(@NotNull Status status, int exitCode, @NotNull String stdout, @NotNull String stderr,
                @NotNull String detail) {

    /**
     * Rejects absent textual components.
     *
     * @throws NullPointerException if a reference component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    ProbeRun {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(stdout, "stdout");
        Objects.requireNonNull(stderr, "stderr");
        Objects.requireNonNull(detail, "detail");
    }

    /**
     * Converts the public execution result without retaining its command or diagnostics.
     *
     * @param result settled execution result
     * @return immutable probe result
     * @throws NullPointerException if {@code result} is {@code null}
     */
    @NotNull
    static ProbeRun from(@NotNull final ExecResult result) {
        Objects.requireNonNull(result, "result");
        final ExecOutcome outcome = result.outcome();
        final Status status;
        final int exitCode;
        final String detail;
        if (outcome instanceof ExecOutcome.Exited exited) {
            status = Status.EXITED;
            exitCode = exited.code();
            detail = "";
        } else if (outcome instanceof ExecOutcome.FailedToStart failed) {
            status = Status.FAILED_TO_START;
            exitCode = -1;
            detail = failed.detail();
        } else if (outcome instanceof ExecOutcome.TimedOut) {
            status = Status.TIMED_OUT;
            exitCode = -1;
            detail = "";
        } else if (outcome instanceof ExecOutcome.OutputLimitExceeded) {
            status = Status.OUTPUT_LIMIT;
            exitCode = -1;
            detail = "";
        } else {
            status = Status.CANCELLED;
            exitCode = -1;
            detail = "";
        }
        return new ProbeRun(status, exitCode, result.stdout().utf8(), result.stderr().utf8(), detail);
    }

    /**
     * Classifies process outcomes without exposing construction of {@link ExecResult} to tests.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Status {

        /**
         * Direct child exited with an available code.
         */
        EXITED,

        /**
         * Process could not be started.
         */
        FAILED_TO_START,

        /**
         * Per-run timeout expired.
         */
        TIMED_OUT,

        /**
         * Combined output crossed the configured cap.
         */
        OUTPUT_LIMIT,

        /**
         * Cancellation or interruption ended the run.
         */
        CANCELLED
    }
}
