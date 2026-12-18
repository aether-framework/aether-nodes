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

package de.splatgames.aether.nodes.driver.build.internal;

import de.splatgames.aether.nodes.driver.ExitCode;
import de.splatgames.aether.nodes.driver.build.BuildReport;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Carries the complete execution report, process classification, cancellation state, and optional cache explanation.
 *
 * <p>The result is immutable and thread-safe. Output finishing remains a caller operation and is allowed only when
 * execution completed without cancellation or an environment-or-worse failure.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ExecutionResult {

    /**
     * Completed build report.
     */
    @NotNull
    private final BuildReport report;

    /**
     * Worst planning or execution status.
     */
    @NotNull
    private final ExitCode exitCode;

    /**
     * Whether execution observed cancellation.
     */
    private final boolean cancelled;

    /**
     * Deterministic cache explanation text.
     */
    @NotNull
    private final String explainCache;

    /**
     * Creates an immutable result.
     *
     * @param report completed report
     * @param exitCode worst status
     * @param cancelled cancellation flag
     * @param explainCache cache explanation text
     * @throws NullPointerException if a reference argument is {@code null}
     */
    ExecutionResult(@NotNull final BuildReport report,
            @NotNull final ExitCode exitCode,
            final boolean cancelled,
            @NotNull final String explainCache) {
        this.report = Objects.requireNonNull(report, "report");
        this.exitCode = Objects.requireNonNull(exitCode, "exitCode");
        this.cancelled = cancelled;
        this.explainCache = Objects.requireNonNull(explainCache, "explainCache");
    }

    /**
     * Returns the completed build report.
     *
     * @return immutable report
     */
    @NotNull
    public BuildReport report() {
        return this.report;
    }

    /**
     * Returns the worst planning or execution status.
     *
     * @return process status
     */
    @NotNull
    public ExitCode exitCode() {
        return this.exitCode;
    }

    /**
     * Indicates whether execution was cancelled.
     *
     * @return cancellation flag
     */
    public boolean cancelled() {
        return this.cancelled;
    }

    /**
     * Indicates whether the caller may finish its output target.
     *
     * @return {@code true} when execution was not cancelled and has no environment or internal failure
     */
    public boolean mayFinishOutputs() {
        return !this.cancelled
                && this.exitCode != ExitCode.ENVIRONMENT
                && this.exitCode != ExitCode.INTERNAL_ERROR;
    }

    /**
     * Returns deterministic cache-key explanation text.
     *
     * @return empty text when cache explanation was disabled
     */
    @NotNull
    public String explainCache() {
        return this.explainCache;
    }

    /**
     * Returns a bounded count-oriented description.
     *
     * @return status, cancellation, and report summary
     */
    @NotNull
    @Override
    public String toString() {
        return "ExecutionResult[exitCode=" + this.exitCode + ", cancelled=" + this.cancelled
                + ", units=" + this.report.units().size() + ']';
    }
}
