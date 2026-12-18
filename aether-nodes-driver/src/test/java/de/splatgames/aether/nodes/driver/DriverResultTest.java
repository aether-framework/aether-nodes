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
import de.splatgames.aether.nodes.driver.build.BuildPlan;
import de.splatgames.aether.nodes.driver.build.BuildReport;
import de.splatgames.aether.nodes.driver.cache.CacheStats;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the immutable facade result holder.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class DriverResultTest {

    @Test
    @DisplayName("exposes values and bounded count-oriented text")
    void exposesValues() {
        final DiagnosticList diagnostics = DiagnosticList.empty();
        final BuildReport report = emptyReport();
        final Path ice = Path.of("ice.txt");
        final DriverResult result = new DriverResult(ExitCode.INTERNAL_ERROR, diagnostics, report, ice);

        assertAll(
                () -> assertThat(result.exitCode()).isEqualTo(ExitCode.INTERNAL_ERROR),
                () -> assertThat(result.diagnostics()).isSameAs(diagnostics),
                () -> assertThat(result.report()).isSameAs(report),
                () -> assertThat(result.iceReport()).isEqualTo(ice),
                () -> assertThat(result.toString()).isEqualTo(
                        "DriverResult[exitCode=INTERNAL_ERROR, diagnostics=0, units=0, iceReport=ice.txt]"));
    }

    @Test
    @DisplayName("rejects missing required values")
    void rejectsMissingRequiredValues() {
        final DiagnosticList diagnostics = DiagnosticList.empty();
        final BuildReport report = emptyReport();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(
                        () -> new DriverResult(null, diagnostics, report, null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> new DriverResult(ExitCode.SUCCESS, null, report, null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> new DriverResult(ExitCode.SUCCESS, diagnostics, null, null)));
    }

    /**
     * Returns a report that did not reach planning or execution.
     *
     * @return empty report
     */
    @org.jetbrains.annotations.NotNull
    private static BuildReport emptyReport() {
        return new BuildReport(
                new BuildPlan(List.of()),
                List.of(),
                Duration.ZERO,
                new CacheStats(0L, 0L, 0L, 0L));
    }
}
