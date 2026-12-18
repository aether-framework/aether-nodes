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
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies greedy indexed matching and large per-line inputs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiagnosticMatcherTest {

    @Test
    @DisplayName("one expectation claims only the first identical diagnostic")
    void claimsFirstIdenticalDiagnostic() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", "x"));
        final Diagnostic diagnostic = Diagnostic.error(unit.span(), "failure");
        final ExpectedDiagnostic expected = new ExpectedDiagnostic(
                Severity.ERROR, null, "failure", new LocationRule.AnyLocation(), List.of(),
                "/main", "<none>", 0);

        final DiagnosticMatcher.Result result = DiagnosticMatcher.match(
                List.of(expected), DiagnosticList.of(List.of(diagnostic, diagnostic)), sources,
                EnumSet.of(Severity.ERROR));

        assertThat(result.missing()).isEmpty();
        assertThat(result.unexpected()).singleElement().extracting(ActualDiagnostic::index).isEqualTo(1);
    }

    @Test
    @DisplayName("matches two thousand exact expectations through per-line buckets")
    void matchesLargeIndexedInput() {
        final int count = 2_000;
        final StringBuilder text = new StringBuilder(count * 2);
        final List<Integer> starts = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            starts.add(text.length());
            text.append('x').append('\n');
        }
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", text.toString()));
        final List<Diagnostic> diagnostics = new ArrayList<>(count);
        final List<ExpectedDiagnostic> expectations = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            diagnostics.add(Diagnostic.error(unit.span(starts.get(index), starts.get(index) + 1),
                    "failure " + index));
            expectations.add(new ExpectedDiagnostic(Severity.ERROR, null, "failure " + index,
                    new LocationRule.AtLine(List.of(unit.id()), index + 1, 1, index + 1, 2),
                    List.of(), "/main", "/main:" + (index + 1) + ":1-" + (index + 1) + ":2", 0));
        }

        final DiagnosticMatcher.Result result = DiagnosticMatcher.match(
                expectations, DiagnosticList.of(diagnostics), sources, EnumSet.of(Severity.ERROR));

        assertThat(result.matches()).isTrue();
        assertThat(result.actuals()).hasSize(count);
    }
}
