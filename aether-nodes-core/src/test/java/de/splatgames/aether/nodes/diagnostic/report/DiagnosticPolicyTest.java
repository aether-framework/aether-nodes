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

package de.splatgames.aether.nodes.diagnostic.report;

import de.splatgames.aether.nodes.diagnostic.report.ReportingEnumsTest.FixtureCode;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies policy presets, validation, selector precedence and immutable builder snapshots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiagnosticPolicyTest {

    @Test
    @DisplayName("default preset is unlimited with exact deduplication")
    void definesDefaultPreset() {
        final DiagnosticPolicy policy = DiagnosticPolicy.DEFAULT;

        assertAll(
                () -> assertThat(policy.errorLimit()).isZero(),
                () -> assertThat(policy.warningLimit()).isZero(),
                () -> assertThat(policy.deduplication()).isEqualTo(Deduplication.EXACT),
                () -> assertThat(policy.warningsAsErrors()).isFalse(),
                () -> assertThat(policy.minimumSeverity()).isEqualTo(Severity.HINT),
                () -> assertThat(policy.trackCreationSites()).isFalse(),
                () -> assertThat(policy.suppressions()).isSameAs(SuppressionProvider.none()),
                () -> assertThat(policy.configuredLevel("missing")).isNull());
    }

    @Test
    @DisplayName("command-line preset limits both visible ledgers to one hundred")
    void definesCommandLinePreset() {
        final DiagnosticPolicy policy = DiagnosticPolicy.COMMAND_LINE;

        assertAll(
                () -> assertThat(policy.errorLimit()).isEqualTo(100),
                () -> assertThat(policy.warningLimit()).isEqualTo(100),
                () -> assertThat(policy.deduplication()).isEqualTo(Deduplication.EXACT),
                () -> assertThat(policy.warningsAsErrors()).isFalse(),
                () -> assertThat(policy.minimumSeverity()).isEqualTo(Severity.HINT),
                () -> assertThat(policy.trackCreationSites()).isFalse(),
                () -> assertThat(policy.suppressions()).isSameAs(SuppressionProvider.none()));
    }

    @Test
    @DisplayName("testing preset is unlimited and keeps duplicate diagnostics")
    void definesTestingPreset() {
        final DiagnosticPolicy policy = DiagnosticPolicy.TESTING;

        assertAll(
                () -> assertThat(policy.errorLimit()).isZero(),
                () -> assertThat(policy.warningLimit()).isZero(),
                () -> assertThat(policy.deduplication()).isEqualTo(Deduplication.NONE),
                () -> assertThat(policy.warningsAsErrors()).isFalse(),
                () -> assertThat(policy.minimumSeverity()).isEqualTo(Severity.HINT),
                () -> assertThat(policy.trackCreationSites()).isFalse(),
                () -> assertThat(policy.suppressions()).isSameAs(SuppressionProvider.none()));
    }

    @Test
    @DisplayName("toBuilder round trips every setting and code overload stores by id")
    void roundTripsEverySetting() {
        final SuppressionProvider provider = (lint, anchor) -> LintLevel.WARN;
        final DiagnosticPolicy original = DiagnosticPolicy.builder()
                .errorLimit(7)
                .warningLimit(9)
                .deduplication(Deduplication.NONE)
                .warningsAsErrors(true)
                .minimumSeverity(Severity.INFO)
                .trackCreationSites(true)
                .suppressions(provider)
                .level(FixtureCode.LINT_WARN, LintLevel.DENY)
                .build();
        final DiagnosticPolicy rebuilt = original.toBuilder().build();

        assertAll(
                () -> assertThat(rebuilt.errorLimit()).isEqualTo(7),
                () -> assertThat(rebuilt.warningLimit()).isEqualTo(9),
                () -> assertThat(rebuilt.deduplication()).isEqualTo(Deduplication.NONE),
                () -> assertThat(rebuilt.warningsAsErrors()).isTrue(),
                () -> assertThat(rebuilt.minimumSeverity()).isEqualTo(Severity.INFO),
                () -> assertThat(rebuilt.trackCreationSites()).isTrue(),
                () -> assertThat(rebuilt.suppressions()).isSameAs(provider),
                () -> assertThat(rebuilt.configuredLevel("ZZ0004")).isEqualTo(LintLevel.DENY));
    }

    @Test
    @DisplayName("built policies are independent from later reusable-builder changes")
    void copiesMutableBuilderState() {
        final DiagnosticPolicy.Builder builder = DiagnosticPolicy.builder().level("x", LintLevel.WARN);
        final DiagnosticPolicy first = builder.build();
        final DiagnosticPolicy second = builder.level("x", LintLevel.DENY).level("y", LintLevel.ALLOW).build();

        assertAll(
                () -> assertThat(first.configuredLevel("x")).isEqualTo(LintLevel.WARN),
                () -> assertThat(first.configuredLevel("y")).isNull(),
                () -> assertThat(second.configuredLevel("x")).isEqualTo(LintLevel.DENY),
                () -> assertThat(second.configuredLevel("y")).isEqualTo(LintLevel.ALLOW));
    }

    @Test
    @DisplayName("forbid selectors are sticky while other selectors use the last value")
    void keepsForbidSticky() {
        final DiagnosticPolicy policy = DiagnosticPolicy.builder()
                .level("forbidden", LintLevel.FORBID)
                .level("forbidden", LintLevel.WARN)
                .level("replaceable", LintLevel.WARN)
                .level("replaceable", LintLevel.ALLOW)
                .build();

        assertAll(
                () -> assertThat(policy.configuredLevel("forbidden")).isEqualTo(LintLevel.FORBID),
                () -> assertThat(policy.configuredLevel("replaceable")).isEqualTo(LintLevel.ALLOW));
    }

    @Test
    @DisplayName("limits severities selectors and reference arguments are validated")
    void validatesBuilderArguments() {
        final DiagnosticPolicy.Builder builder = DiagnosticPolicy.builder();

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> builder.errorLimit(-1))
                        .withMessageContaining("error limit"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> builder.warningLimit(-1))
                        .withMessageContaining("warning limit"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> builder.minimumSeverity(Severity.ERROR)).withMessageContaining("WARNING"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> builder.minimumSeverity(Severity.BUG)).withMessageContaining("WARNING"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> builder.level("  ", LintLevel.WARN))
                        .withMessageContaining("blank"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.deduplication(null))
                        .withMessageContaining("mode"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.minimumSeverity(null))
                        .withMessageContaining("severity"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.suppressions(null))
                        .withMessageContaining("provider"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.level((String) null, LintLevel.WARN))
                        .withMessageContaining("codeIdLintNameOrGroup"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.level("x", null))
                        .withMessageContaining("level"),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> builder.level((de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode) null,
                                LintLevel.WARN)).withMessageContaining("code"),
                () -> assertThatNullPointerException().isThrownBy(() -> DiagnosticPolicy.DEFAULT.configuredLevel(null))
                        .withMessageContaining("codeIdLintNameOrGroup"));
    }

    @Test
    @DisplayName("toString is bounded and summarizes selectors without exposing their values")
    void rendersBoundedSummary() {
        final DiagnosticPolicy policy = DiagnosticPolicy.builder()
                .errorLimit(4)
                .warningLimit(5)
                .level("secret-selector", LintLevel.DENY)
                .build();

        assertThat(policy.toString())
                .isEqualTo("DiagnosticPolicy[errorLimit=4, warningLimit=5, deduplication=EXACT, "
                        + "warningsAsErrors=false, minimumSeverity=HINT, trackCreationSites=false, levels=1]")
                .doesNotContain("secret-selector");
    }
}
