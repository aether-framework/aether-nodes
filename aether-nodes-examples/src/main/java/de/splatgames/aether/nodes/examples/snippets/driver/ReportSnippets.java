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

package de.splatgames.aether.nodes.examples.snippets.driver;

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.code.CodeRegistry;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.driver.ExitCode;
import de.splatgames.aether.nodes.driver.build.RebuildReason;
import de.splatgames.aether.nodes.driver.build.UnitReport;
import de.splatgames.aether.nodes.driver.input.UnitId;
import de.splatgames.aether.nodes.driver.output.OutputKind;
import de.splatgames.aether.nodes.driver.output.OutputPath;
import de.splatgames.aether.nodes.driver.report.BuildEventWriter;
import de.splatgames.aether.nodes.driver.report.ExplainCommand;
import de.splatgames.aether.nodes.driver.report.JsonLinesDiagnosticReader;
import de.splatgames.aether.nodes.driver.report.JsonLinesDiagnosticWriter;
import de.splatgames.aether.nodes.driver.report.JsonLinesReadResult;
import de.splatgames.aether.nodes.driver.report.SarifLogWriter;
import de.splatgames.aether.nodes.driver.report.SarifOptions;
import de.splatgames.aether.nodes.driver.report.ToolDescriptor;
import de.splatgames.aether.nodes.parse.ParseCodes;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.net.URI;
import java.time.Duration;
import java.util.List;

/**
 * Supplies complete machine-readable reporting examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ReportSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private ReportSnippets() {
    }

    /**
     * Writes one JSON Lines diagnostic and summary.
     *
     * @return complete two-record stream
     */
    @NotNull
    public static String jsonLinesWriter() {
        // @formatter:off
        // @start region="jsonLinesWriter"
        final StringWriter out = new StringWriter();
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("main.calc", "1 +"));
        try (JsonLinesDiagnosticWriter writer = JsonLinesDiagnosticWriter.builder(out, sources).build()) {
            final Diagnostics diagnostics = Diagnostics.builder().sink(writer).build();
            diagnostics.error(unit.span(2, 3), "expected an operand");
            diagnostics.finish();
            writer.writeSummary(diagnostics);
        }
        return out.toString();
        // @end
        // @formatter:on
    }

    /**
     * Writes and restores one diagnostic record.
     *
     * @return count, exactness and restored message
     */
    @NotNull
    public static String readDiagnostics() {
        // @formatter:off
        // @start region="readDiagnostics"
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("main.calc", "1 +"));
        final StringWriter out = new StringWriter();
        try (JsonLinesDiagnosticWriter writer = JsonLinesDiagnosticWriter.builder(out, sources).build()) {
            writer.accept(de.splatgames.aether.nodes.diagnostic.Diagnostic.error(
                    unit.span(2, 3), "expected an operand"));
        }
        final JsonLinesReadResult result = JsonLinesDiagnosticReader.read(
                new StringReader(out.toString()), sources, CodeRegistry.empty(), SourceId::of);
        return result.diagnostics().size() + ":" + result.isExact() + ":"
                + result.diagnostics().all().getFirst().message().toPlainString();
        // @end
        // @formatter:on
    }

    /**
     * Writes one compact SARIF log.
     *
     * @return complete SARIF 2.1.0 text
     */
    @NotNull
    public static String sarifLog() {
        // @formatter:off
        // @start region="sarifLog"
        final StringWriter out = new StringWriter();
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("main.calc", "1 +"));
        final SarifOptions options = SarifOptions.builder()
                .prettyPrint(false)
                .fingerprints(false)
                .build();
        try (SarifLogWriter writer = SarifLogWriter.create(
                out,
                sources,
                new ToolDescriptor("example-compiler", "1.0", URI.create("https://example.test/compiler")),
                options)) {
            writer.accept(de.splatgames.aether.nodes.diagnostic.Diagnostic.error(
                    unit.span(2, 3), "expected an operand"));
        }
        return out.toString();
        // @end
        // @formatter:on
    }

    /**
     * Resolves and returns the packaged AN0203 explanation.
     *
     * @return Markdown explanation with final LF
     * @throws IOException if writing the explanation fails
     */
    @NotNull
    public static String explainCode() throws IOException {
        // @formatter:off
        // @start region="runExplainCommand"
        final CodeRegistry registry = CodeRegistry.builder()
                .addAll(List.of(ParseCodes.values()))
                .build();
        final Diagnostics diagnostics = Diagnostics.builder().build();
        final StringBuilder out = new StringBuilder();
        final int exit = ExplainCommand.run("an0203", registry, out, diagnostics);
        final DiagnosticList reported = diagnostics.finish();
        if (exit != 0 || !reported.isEmpty()) {
            return "explanation unavailable";
        }
        return out.toString();
        // @end
        // @formatter:on
    }

    /**
     * Writes fixed artifact, unit, timing and exit events.
     *
     * @return four-record JSON Lines stream
     */
    @NotNull
    public static String buildEvents() {
        // @formatter:off
        // @start region="buildEvents"
        final StringWriter out = new StringWriter();
        final BuildEventWriter events = BuildEventWriter.of(out);
        final UnitId unit = new UnitId("src", "Main.calc");
        events.artifact(OutputPath.of("classes/Main.class"), unit, OutputKind.CLASS);
        events.unit(new UnitReport(
                unit,
                de.splatgames.aether.nodes.driver.build.UnitStatus.COMPILED,
                java.util.List.of(new RebuildReason.NoEntry()),
                Duration.ZERO));
        events.timing("compile", Duration.ofNanos(25_000L));
        events.exit(ExitCode.SUCCESS);
        return out.toString();
        // @end
        // @formatter:on
    }
}
