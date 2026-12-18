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

package de.splatgames.aether.nodes.maven.plugin;

import de.splatgames.aether.nodes.driver.DriverResult;
import de.splatgames.aether.nodes.driver.ExitCode;
import de.splatgames.aether.nodes.driver.build.UnitReport;
import de.splatgames.aether.nodes.driver.build.UnitStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Stores the driver facts needed by Maven outcome mapping, publication, and success logging.
 *
 * <p>The value is immutable and thread-safe. It contains only Maven-independent driver data so both in-process and
 * worker-JVM executions can construct it without duplicating report counting.
 *
 * @param exitCode driver exit status
 * @param errors number of error and bug diagnostics
 * @param iceReport internal-error report path, or {@code null} when absent
 * @param units number of reported units
 * @param compiled number of compiled units
 * @param cached number of cached units
 * @author Erik Pförtner
 * @since 0.1.0
 */
record CompileOutcome(@NotNull ExitCode exitCode,
        int errors,
        @Nullable Path iceReport,
        int units,
        int compiled,
        int cached) {

    /**
     * Counts the unit statuses and extracts the Maven-visible facts from one driver result.
     *
     * @param result completed driver result
     * @return immutable Maven outcome shape
     * @throws NullPointerException if {@code result} is {@code null}
     */
    @NotNull
    static CompileOutcome of(@NotNull final DriverResult result) {
        final DriverResult value = Objects.requireNonNull(result, "result");
        int compiled = 0;
        int cached = 0;
        final List<UnitReport> units = value.report().units();
        for (final UnitReport unit : units) {
            final UnitStatus status = unit.status();
            if (status == UnitStatus.COMPILED) {
                compiled++;
            } else if (status == UnitStatus.CACHED) {
                cached++;
            }
        }
        return new CompileOutcome(
                value.exitCode(),
                value.diagnostics().errors().size(),
                value.iceReport(),
                units.size(),
                compiled,
                cached);
    }
}
