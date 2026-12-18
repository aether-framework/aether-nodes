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

package de.splatgames.aether.nodes.examples.snippets.testkit;

import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.testkit.diagnostic.DiagnosticExpectations;
import de.splatgames.aether.nodes.testkit.diagnostic.DiagnosticSnapshots;
import de.splatgames.aether.nodes.testkit.diagnostic.FixApplier;
import de.splatgames.aether.nodes.testkit.diagnostic.FixResult;
import de.splatgames.aether.nodes.testkit.fixture.Fixture;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.List;

/**
 * Contains compiled examples for runner-independent diagnostic testing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DiagnosticTestingSnippets {

    /**
     * Prevents example-container instantiation.
     */
    private DiagnosticTestingSnippets() {
    }

    /**
     * Parses annotated source and verifies its diagnostic.
     *
     * @return the verified expectations
     */
    @NotNull
    public static DiagnosticExpectations diagnosticExpectations() {
        // @formatter:off
        // @start region="diagnosticExpectations"
        final DiagnosticExpectations expected = DiagnosticExpectations.parse("""
                port = eighty
                       ^^^^^^ error: expected an integer
                """);
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", expected.strippedText()));
        final Diagnostic diagnostic = Diagnostic.error(unit.span(7, 13), "expected an integer");
        expected.assertMatches(DiagnosticList.of(List.of(diagnostic)), sources, unit.id());
        // @end region="diagnosticExpectations"
        // @formatter:on
        return expected;
    }

    /**
     * Parses a fixture and verifies its diagnostic annotation.
     *
     * @return the verified fixture
     */
    @NotNull
    public static Fixture fixtureExpectations() {
        // @formatter:off
        // @start region="fixtureExpectations"
        final Fixture fixture = Fixture.parse("""
                value
                  ^ error: invalid value
                """);
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", fixture.single().text()));
        final Diagnostic diagnostic = Diagnostic.error(unit.span(2, 3), "invalid value");
        DiagnosticExpectations.assertMatches(
                fixture, sources, DiagnosticList.of(List.of(diagnostic)));
        // @end region="fixtureExpectations"
        // @formatter:on
        return fixture;
    }

    /**
     * Applies a machine-applicable replacement to source text.
     *
     * @return fixed source text
     */
    @NotNull
    public static String machineApplicableFixes() {
        // @formatter:off
        // @start region="machineApplicableFixes"
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", "eighty"));
        final Suggestion fix = Suggestion.of(
                Message.text("replace with a number"),
                Applicability.MACHINE_APPLICABLE,
                List.of(TextEdit.replace(unit.span(), "80")));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("expected an integer"))
                .primary(unit.span(), null)
                .suggest(fix)
                .build();
        final FixResult result = FixApplier.applyMachineApplicable(
                DiagnosticList.of(List.of(diagnostic)), sources);
        // "80"
        final String fixed = result.texts().get(unit.id());
        // @end region="machineApplicableFixes"
        // @formatter:on
        return fixed;
    }

    /**
     * Applies the same machine fix within documentation-page width.
     *
     * <p>Shows the same fix application as {@link #machineApplicableFixes()} with the diagnostic builder on its own
     * line.
     *
     * @return fixed source text
     */
    @NotNull
    public static String applyMachineFixes() {
        // @formatter:off
        // @start region="applyMachineFixes"
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", "eighty"));
        final Suggestion fix = Suggestion.of(
                Message.text("replace with a number"),
                Applicability.MACHINE_APPLICABLE,
                List.of(TextEdit.replace(unit.span(), "80")));
        final Diagnostic diagnostic =
                Diagnostic.builder(Severity.ERROR, Message.text("expected an integer"))
                        .primary(unit.span(), null)
                        .suggest(fix)
                        .build();
        final FixResult result = FixApplier.applyMachineApplicable(
                DiagnosticList.of(List.of(diagnostic)), sources);
        final String fixed = result.texts().get(unit.id());
        // @end
        // @formatter:on
        return fixed;
    }

    /**
     * Verifies deterministic human rendering against a committed golden.
     *
     * @return rendered diagnostic text
     */
    @NotNull
    public static String diagnosticGolden() {
        // @formatter:off
        // @start region="diagnosticGolden"
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", "bad\n"));
        final DiagnosticList diagnostics = DiagnosticList.of(
                List.of(Diagnostic.error(unit.span(0, 3), "invalid input")));
        DiagnosticSnapshots.assertHuman(
                Path.of("src/test/resources/diagnostics/human/portExample.txt"),
                diagnostics,
                sources);
        // @end region="diagnosticGolden"
        // @formatter:on
        return DiagnosticSnapshots.human(diagnostics, sources);
    }
}
