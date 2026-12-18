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

package de.splatgames.aether.nodes.testkit.diagnostic;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies bounded mismatch report formatting.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MatchReportTest {

    @Test
    @DisplayName("caps a missing section and always appends actual diagnostics")
    void capsMissingSection() {
        final List<ExpectedDiagnostic> missing = new ArrayList<>();
        for (int index = 0; index < DiagnosticExpectations.MAX_REPORTED_ENTRIES + 5; index++) {
            missing.add(new ExpectedDiagnostic(Severity.ERROR, null, "missing " + index,
                    new LocationRule.AnyLocation(), List.of(), "/main", "<none>", 0));
        }
        final DiagnosticMatcher.Result result = new DiagnosticMatcher.Result(missing, List.of(), List.of());

        final String report = MatchReport.format("/main", result, SourceMap.create());

        assertThat(report).startsWith("diagnostic expectations not met in /main\nmissing:\n")
                .contains("  ... and 5 more\n")
                .endsWith("actual diagnostics:\n");
        assertThat(report.split("missing ", -1)).hasSize(DiagnosticExpectations.MAX_REPORTED_ENTRIES + 1);
    }

    @Test
    @DisplayName("caps the raw appendix independently of mismatch sections")
    void capsRawAppendix() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", "x"));
        final List<ActualDiagnostic> actuals = new ArrayList<>();
        for (int index = 0; index < 250; index++) {
            actuals.add(ActualDiagnostic.resolve(index,
                    Diagnostic.error(unit.span(0, 1), "actual " + index), sources));
        }
        final DiagnosticMatcher.Result result = new DiagnosticMatcher.Result(List.of(), List.of(), actuals);

        final String report = MatchReport.format("/main", result, sources);

        assertThat(report.split(": error - \"actual ", -1))
                .hasSize(DiagnosticExpectations.MAX_REPORTED_DIAGNOSTICS + 1);
        assertThat(report).contains("... and 50 more diagnostics\n");
    }

    @Test
    @DisplayName("renders an invalid display span in an unexpected entry")
    void rendersInvalidDisplaySpan() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", "x"));
        final ActualDiagnostic actual = ActualDiagnostic.resolve(0,
                Diagnostic.error(Span.of(unit.id(), 0, 9), "invalid"), sources);
        final DiagnosticMatcher.Result result = new DiagnosticMatcher.Result(
                List.of(), List.of(actual), List.of(actual));

        assertThat(MatchReport.format("/main", result, sources))
                .contains("  /main:(invalid span 0..9) error \"invalid\"\n");
    }

    @Test
    @DisplayName("formats an empty actual appendix without special sentinels")
    void formatsEmptyActualAppendix() {
        final ExpectedDiagnostic expected = new ExpectedDiagnostic(
                Severity.WARNING, null, "x\n", new LocationRule.AnyLocation(), List.of(),
                "/main", "<none>", 0);
        final DiagnosticMatcher.Result result = new DiagnosticMatcher.Result(
                List.of(expected), List.of(), List.of());

        assertThat(MatchReport.format(null, result, SourceMap.create()))
                .contains("<none> warning \"x\\n\"")
                .endsWith("actual diagnostics:\n");
    }
}
