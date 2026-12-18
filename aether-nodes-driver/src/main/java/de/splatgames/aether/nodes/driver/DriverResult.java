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

package de.splatgames.aether.nodes.driver;

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.driver.build.BuildReport;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Describes the complete outcome of one compiler-driver run.
 *
 * <p>The exit status is the worst observed category according to {@link ExitCode#worst(ExitCode)}. Diagnostics are in
 * deterministic delivery order and omit messages hidden by diagnostic limits. A diagnostics-destination failure may add
 * a final {@code AN0890} after collector completion. The report is present even when execution did not start and then
 * contains no unit reports. {@link #iceReport()} names the first successfully written internal-error report, if any.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CompilerDriver#run(DriverInvocation)
 */
public final class DriverResult {

    /**
     * Stores the folded process-compatible exit category.
     */
    @NotNull
    private final ExitCode exitCode;

    /**
     * Stores every delivered diagnostic in order.
     */
    @NotNull
    private final DiagnosticList diagnostics;

    /**
     * Stores the plan, unit reports, elapsed duration and cache statistics.
     */
    @NotNull
    private final BuildReport report;

    /**
     * Stores the first report path written for an internal error.
     */
    @Nullable
    private final Path iceReport;

    /**
     * Creates the immutable facade outcome.
     *
     * @param exitCode folded run status
     * @param diagnostics delivered diagnostics
     * @param report build report, including for runs that stopped before execution
     * @param iceReport first internal-error report path, or {@code null}
     * @throws NullPointerException if a non-null argument is {@code null}
     */
    DriverResult(@NotNull final ExitCode exitCode,
            @NotNull final DiagnosticList diagnostics,
            @NotNull final BuildReport report,
            @Nullable final Path iceReport) {
        this.exitCode = Objects.requireNonNull(exitCode, "exitCode");
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.report = Objects.requireNonNull(report, "report");
        this.iceReport = iceReport;
    }

    /**
     * Returns the worst status observed during the run.
     *
     * @return process-compatible exit category
     */
    @NotNull
    public ExitCode exitCode() {
        return this.exitCode;
    }

    /**
     * Returns diagnostics delivered by the run in delivery order.
     *
     * @return immutable diagnostic list, possibly ending in destination failure {@code AN0890}
     */
    @NotNull
    public DiagnosticList diagnostics() {
        return this.diagnostics;
    }

    /**
     * Returns planning and execution details, including cache statistics.
     *
     * @return immutable build report; unit reports are empty when execution did not start
     */
    @NotNull
    public BuildReport report() {
        return this.report;
    }

    /**
     * Returns the first internal-error report file written during the run.
     *
     * @return report path, or {@code null} when no report was written
     */
    @Nullable
    public Path iceReport() {
        return this.iceReport;
    }

    /**
     * Returns a bounded summary that counts diagnostics and units without rendering their contents.
     *
     * @return exit status, diagnostic count, unit-report count and optional report path
     */
    @NotNull
    @Override
    public String toString() {
        return "DriverResult[exitCode=" + this.exitCode
                + ", diagnostics=" + this.diagnostics.size()
                + ", units=" + this.report.units().size()
                + ", iceReport=" + this.iceReport + ']';
    }
}
