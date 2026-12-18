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

package de.splatgames.aether.nodes.driver.report;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.driver.ExitCode;
import de.splatgames.aether.nodes.driver.input.UnitId;
import de.splatgames.aether.nodes.driver.output.OutputKind;
import de.splatgames.aether.nodes.driver.output.OutputPath;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.LineRemap;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.testkit.Golden;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.StringWriter;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

/**
 * Pins complete JSON Lines files for representative diagnostic streams.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonLinesGoldenTest {

    /**
     * Root directory containing JSON Lines goldens.
     */
    @NotNull
    private static final Path ROOT = Path.of("src/test/resources/diagnostics/json");

    @Test
    @DisplayName("basic JSON Lines diagnostic matches its golden")
    void matchesBasicGolden() {
        final SourceMap sources = ReportFixtures.basicSources();
        assertGolden("basic.jsonl", write(sources, List.of(ReportFixtures.basicDiagnostic(sources))));
    }

    @Test
    @DisplayName("formatted JSON Lines diagnostic matches its golden")
    void matchesFormattedGolden() {
        assertGolden("formatted.jsonl", write(SourceMap.create(), List.of(ReportFixtures.formattedDiagnostic())));
    }

    @Test
    @DisplayName("provenance JSON Lines diagnostic matches its golden")
    void matchesProvenanceGolden() {
        final ProvenanceFixture fixture = provenanceFixture();
        assertGolden("provenance.jsonl", write(fixture.sources(),
                List.of(Diagnostic.error(fixture.expanded().span(), "expanded error"))));
    }

    @Test
    @DisplayName("presumed JSON Lines diagnostics match their golden")
    void matchesPresumedGolden() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("real.c", "line1\nline2\nline3\n"));
        sources.setLineRemaps(unit.id(), List.of(new LineRemap(2, 100, "virt.c")));
        assertGolden("presumed.jsonl", write(sources, List.of(
                Diagnostic.error(unit.span(0, 1), "before remap"),
                Diagnostic.error(unit.span(13, 14), "after remap"))));
    }

    @Test
    @DisplayName("mapped and unmappable JSON Lines suggestions match their golden")
    void matchesSuggestionsGolden() {
        final ProvenanceFixture fixture = provenanceFixture();
        final Suggestion mapped = Suggestion.replace(fixture.expanded().span(), "other", "replace argument");
        final SourceUnit synthetic = fixture.sources()
                .beginExpansion(fixture.included().span(0, 1), "B", ExpansionKind.BUILTIN)
                .appendSynthesized("generated")
                .finish();
        final Suggestion unmappable = Suggestion.replace(synthetic.span(), "other", "replace generated");
        final Diagnostic first = Diagnostic.error(fixture.expanded().span(), "mapped suggestion")
                .withSuggestions(List.of(mapped));
        final Diagnostic second = Diagnostic.error(fixture.included().span(0, 1), "unmappable suggestion")
                .withSuggestions(List.of(unmappable));
        assertGolden("suggestions.jsonl", write(fixture.sources(), List.of(first, second)));
    }

    @Test
    @DisplayName("invalid JSON Lines locations match their golden")
    void matchesInvalidSpansGolden() {
        final SourceMap sources = ReportFixtures.basicSources();
        final Diagnostic outOfRange = Diagnostic.error(new Span(SourceId.of(0), 0, 99), "out of range");
        final Diagnostic unknown = Diagnostic.error(new Span(SourceId.of(99), 4, 8), "unknown unit");
        assertGolden("invalid-spans.jsonl", write(sources, List.of(outOfRange, unknown)));
    }

    @Test
    @DisplayName("interleaved diagnostics summaries and build events match their golden")
    void matchesStreamGolden() {
        final SourceMap sources = ReportFixtures.basicSources();
        final StringWriter out = new StringWriter();
        final JsonLinesDiagnosticWriter diagnosticsWriter = JsonLinesDiagnosticWriter.builder(out, sources).build();
        final BuildEventWriter events = BuildEventWriter.of(out);
        final Diagnostics diagnostics = Diagnostics.builder().sink(diagnosticsWriter).build();

        diagnostics.error(sources.unit(0).span(2, 3), "expected an operand");
        events.artifact(OutputPath.of("classes/Main.class"), new UnitId("src", "Main.calc"), OutputKind.CLASS);
        diagnostics.emit(Diagnostic.builder(Severity.WARNING, Message.text("unused value")).build());
        diagnostics.finish();
        diagnosticsWriter.writeSummary(diagnostics);
        events.timing("compile", Duration.ofNanos(25_000L));
        events.exit(ExitCode.COMPILATION_FAILED);

        assertGolden("stream.jsonl", out.toString());
    }

    /**
     * Writes diagnostics in order without a summary.
     *
     * @param sources source lineage
     * @param diagnostics diagnostics to write
     * @return complete JSON Lines text
     */
    @NotNull
    private static String write(@NotNull final SourceMap sources, @NotNull final List<Diagnostic> diagnostics) {
        final StringWriter out = new StringWriter();
        final JsonLinesDiagnosticWriter writer = JsonLinesDiagnosticWriter.builder(out, sources).build();
        for (final Diagnostic diagnostic : diagnostics) {
            writer.accept(diagnostic);
        }
        writer.close();
        return out.toString();
    }

    /**
     * Compares one exact text with its named golden file.
     *
     * @param name file name below the JSON golden root
     * @param actual complete actual text
     */
    private static void assertGolden(@NotNull final String name, @NotNull final String actual) {
        Golden.assertMatches(ROOT.resolve(name), actual);
    }

    /**
     * Creates an include containing an argument-derived expansion.
     *
     * @return source map and relevant units
     */
    @NotNull
    private static ProvenanceFixture provenanceFixture() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("root.mc", "#include \"net.mc\""));
        final SourceUnit included = sources.addIncluded(
                root.span(0, 17), SourceText.of("net.mc", "F(value)"), ResourceId.virtual("net.mc"));
        final SourceUnit expanded = sources.beginExpansion(
                        included.span(0, 8), "F", ExpansionKind.FUNCTION_MACRO)
                .appendCopied(included.span(2, 7), SegmentRole.ARGUMENT)
                .finish();
        return new ProvenanceFixture(sources, included, expanded);
    }

    /**
     * Groups source-map state used by provenance goldens.
     *
     * @param sources source lineage
     * @param included included editable unit
     * @param expanded derived expansion unit
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ProvenanceFixture(@NotNull SourceMap sources,
            @NotNull SourceUnit included,
            @NotNull SourceUnit expanded) {
    }
}
