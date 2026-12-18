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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.driver.cli.OptionSet;
import de.splatgames.aether.nodes.driver.cli.ParseOutcome;
import de.splatgames.aether.nodes.driver.cli.ParsedOptions;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies command-line lint occurrence ordering and forbid alias closure.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class LintLevelsTest {

    @Test
    @DisplayName("last non-forbidden level wins and lower-case code ids normalize")
    void appliesLevelsInOccurrenceOrder() {
        final DiagnosticPolicy.Builder policy = DiagnosticPolicy.COMMAND_LINE.toBuilder();
        final List<Diagnostic> diagnostics = LintLevels.apply(
                parsed("-W", "unused", "-D", "unused", "-A", "tc0001"),
                FacadeFixtures.CODES,
                policy);
        final DiagnosticPolicy result = policy.build();

        assertAll(
                () -> assertThat(diagnostics).isEmpty(),
                () -> assertThat(result.configuredLevel("unused")).isEqualTo(LintLevel.DENY),
                () -> assertThat(result.configuredLevel("TC0001")).isEqualTo(LintLevel.ALLOW));
    }

    @Test
    @DisplayName("forbid blocks lowering through lint and group aliases")
    void preservesForbidAcrossAliases() {
        final DiagnosticPolicy.Builder direct = DiagnosticPolicy.COMMAND_LINE.toBuilder();
        final List<Diagnostic> directDiagnostics = LintLevels.apply(
                parsed("-F", "unused", "-A", "unused"),
                FacadeFixtures.CODES,
                direct);
        final DiagnosticPolicy.Builder grouped = DiagnosticPolicy.COMMAND_LINE.toBuilder();
        final List<Diagnostic> groupDiagnostics = LintLevels.apply(
                parsed("-F", "style", "-A", "unused"),
                FacadeFixtures.CODES,
                grouped);

        assertAll(
                () -> assertThat(ids(directDiagnostics)).containsExactly("AN0894"),
                () -> assertThat(direct.build().configuredLevel("unused")).isEqualTo(LintLevel.FORBID),
                () -> assertThat(ids(groupDiagnostics)).containsExactly("AN0894"),
                () -> assertThat(grouped.build().configuredLevel("style")).isEqualTo(LintLevel.FORBID));
    }

    @Test
    @DisplayName("forbidding one lint member leaves its group siblings configurable")
    void allowsSiblingAfterForbiddingMember() {
        final DiagnosticPolicy.Builder policy = DiagnosticPolicy.COMMAND_LINE.toBuilder();
        final List<Diagnostic> diagnostics = LintLevels.apply(
                parsed("-F", "TC0001", "-W", "TC0003"), FacadeFixtures.CODES, policy);
        final DiagnosticPolicy result = policy.build();

        assertAll(
                () -> assertThat(diagnostics).isEmpty(),
                () -> assertThat(result.configuredLevel("TC0001")).isEqualTo(LintLevel.FORBID),
                () -> assertThat(result.configuredLevel("TC0003")).isEqualTo(LintLevel.WARN));
    }

    @Test
    @DisplayName("reports unknown selectors without changing policy")
    void reportsUnknownSelectors() {
        final DiagnosticPolicy.Builder policy = DiagnosticPolicy.COMMAND_LINE.toBuilder();
        final List<Diagnostic> diagnostics = LintLevels.apply(
                parsed("-W", "nosuch"), FacadeFixtures.CODES, policy);

        assertAll(
                () -> assertThat(ids(diagnostics)).containsExactly("AN0893"),
                () -> assertThat(policy.build().configuredLevel("nosuch")).isNull());
    }

    /**
     * Parses standard lint arguments into a successful option value.
     *
     * @param arguments option arguments
     * @return parsed options
     */
    @NotNull
    private static ParsedOptions parsed(@NotNull final String @NotNull ... arguments) {
        final ParseOutcome outcome = OptionSet.standard().parse(
                List.of(arguments), Map.of(), Path.of("."), null);
        return ((ParseOutcome.Parsed) outcome).options();
    }

    /**
     * Returns diagnostic ids in delivery order.
     *
     * @param diagnostics diagnostics to inspect
     * @return ids in order
     */
    @NotNull
    private static List<String> ids(@NotNull final List<Diagnostic> diagnostics) {
        return diagnostics.stream()
                .map(Diagnostic::code)
                .map(code -> code == null ? "" : code.id())
                .toList();
    }
}
