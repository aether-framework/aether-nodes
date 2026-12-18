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
import de.splatgames.aether.nodes.diagnostic.DiagnosticTag;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.TraceFrame;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import de.splatgames.aether.nodes.diagnostic.render.HumanRenderer;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.SuggestionStyle;
import de.splatgames.aether.nodes.driver.report.JsonLinesDiagnosticWriter.Builder;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.LineRemap;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies JSON Lines diagnostic schema fields, locations, provenance and lifecycle.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonLinesDiagnosticWriterTest {

    @Test
    @DisplayName("writes the literal basic error record")
    void writesBasicError() {
        final SourceMap sources = ReportFixtures.basicSources();
        final StringWriter out = new StringWriter();
        final JsonLinesDiagnosticWriter writer = JsonLinesDiagnosticWriter.builder(out, sources).build();

        writer.accept(ReportFixtures.basicDiagnostic(sources));

        final String location = "{\"path\":\"main.calc\",\"unit\":0,\"start\":2,\"end\":3,"
                + "\"line\":1,\"column\":3,\"endLine\":1,\"endColumn\":4}";
        final String expected = "{\"type\":\"diagnostic\",\"version\":1,\"severity\":\"error\","
                + "\"message\":\"expected an operand\",\"location\":" + location
                + ",\"labels\":[{\"style\":\"primary\",\"message\":null,\"location\":" + location + "}]}\n";
        assertAll(
                () -> assertThat(out.toString()).isEqualTo(expected),
                () -> assertThat(writer.toString())
                        .isEqualTo("JsonLinesDiagnosticWriter[records=1, summary=false, closed=false]"));
    }

    @Test
    @DisplayName("writes formatted metadata for every argument kind")
    void writesFormattedArguments() {
        final StringWriter out = new StringWriter();
        final JsonLinesDiagnosticWriter writer = JsonLinesDiagnosticWriter.builder(out, SourceMap.create()).build();

        writer.accept(ReportFixtures.formattedDiagnostic());

        final String expected = "{\"type\":\"diagnostic\",\"version\":1,\"severity\":\"info\","
                + "\"message\":\"text plain; code `x + y`; symbol `item`; type `Int`; keyword `return`; "
                + "path src/main.calc; number 42\",\"template\":\"text {text}; code {code}; symbol {symbol}; "
                + "type {type}; keyword {keyword}; path {path}; number {number}\",\"args\":["
                + "{\"name\":\"text\",\"value\":\"plain\",\"kind\":\"text\"},"
                + "{\"name\":\"code\",\"value\":\"x + y\",\"kind\":\"code\"},"
                + "{\"name\":\"symbol\",\"value\":\"item\",\"kind\":\"symbol\"},"
                + "{\"name\":\"type\",\"value\":\"Int\",\"kind\":\"type\"},"
                + "{\"name\":\"keyword\",\"value\":\"return\",\"kind\":\"keyword\"},"
                + "{\"name\":\"path\",\"value\":\"src/main.calc\",\"kind\":\"path\"},"
                + "{\"name\":\"number\",\"value\":\"42\",\"kind\":\"number\"}],\"labels\":[]}\n";
        assertThat(out.toString()).isEqualTo(expected);
    }

    @Test
    @DisplayName("writes code labels notes tags payload and trace in model order")
    void writesStructuredDiagnostic() {
        final SourceMap sources = ReportFixtures.basicSources();
        final SourceUnit unit = sources.unit(0);
        final Message formatted = MessageTemplate.of("use {name}").bind(Arg.symbol("name", "value"));
        final Diagnostic diagnostic = Diagnostic.builder(ReportCodes.UNKNOWN_CODE, formatted)
                .label(Label.primary(unit.span(0, 1)))
                .label(Label.secondary(unit.span(2, 3), formatted))
                .child(Note.of(NoteKind.HELP, Message.text("try another value"),
                        List.of(Label.secondary(unit.span(2, 3), "defined here"))))
                .trace(new TraceFrame(Message.text("while checking expression"), unit.span(0, 3)))
                .trace(new TraceFrame(Message.text("from generated entry"), null))
                .tag(DiagnosticTag.UNNECESSARY)
                .tag(DiagnosticTag.DEPRECATED)
                .payload("payload-data")
                .build();
        final StringWriter out = new StringWriter();
        final JsonLinesDiagnosticWriter writer = JsonLinesDiagnosticWriter.builder(out, sources).build();

        writer.accept(diagnostic);

        assertThat(out.toString()).isEqualTo("{\"type\":\"diagnostic\",\"version\":1,\"severity\":\"error\","
                + "\"code\":\"AN0891\",\"codeSpace\":\"AN\",\"message\":\"use `value`\","
                + "\"template\":\"use {name}\",\"args\":[{\"name\":\"name\",\"value\":\"value\","
                + "\"kind\":\"symbol\"}],\"location\":{\"path\":\"main.calc\",\"unit\":0,\"start\":0,"
                + "\"end\":1,\"line\":1,\"column\":1,\"endLine\":1,\"endColumn\":2},\"labels\":["
                + "{\"style\":\"primary\",\"message\":null,\"location\":{\"path\":\"main.calc\","
                + "\"unit\":0,\"start\":0,\"end\":1,\"line\":1,\"column\":1,\"endLine\":1,"
                + "\"endColumn\":2}},{\"style\":\"secondary\",\"message\":\"use `value`\","
                + "\"template\":\"use {name}\",\"args\":[{\"name\":\"name\",\"value\":\"value\","
                + "\"kind\":\"symbol\"}],\"location\":{\"path\":\"main.calc\",\"unit\":0,\"start\":2,"
                + "\"end\":3,\"line\":1,\"column\":3,\"endLine\":1,\"endColumn\":4}}],\"notes\":["
                + "{\"kind\":\"help\",\"message\":\"try another value\",\"labels\":[{\"style\":"
                + "\"secondary\",\"message\":\"defined here\",\"location\":{\"path\":\"main.calc\","
                + "\"unit\":0,\"start\":2,\"end\":3,\"line\":1,\"column\":3,\"endLine\":1,"
                + "\"endColumn\":4}}]}],\"trace\":[{\"message\":\"while checking expression\",\"location\":{"
                + "\"path\":\"main.calc\",\"unit\":0,\"start\":0,\"end\":3,\"line\":1,\"column\":1,"
                + "\"endLine\":1,\"endColumn\":4}},{\"message\":\"from generated entry\"}],\"tags\":["
                + "\"unnecessary\",\"deprecated\"],\"payload\":\"payload-data\"}\n");
    }

    @Test
    @DisplayName("uses code-point columns for astral text and line-map boundary behavior")
    void usesCodePointColumns() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("unicode.calc", "a😀b\r\ncd"));
        final StringWriter out = new StringWriter();
        final JsonLinesDiagnosticWriter writer = JsonLinesDiagnosticWriter.builder(out, sources).build();

        writer.accept(Diagnostic.error(new Span(unit.id(), 2, 2), "inside pair"));
        writer.accept(Diagnostic.error(new Span(unit.id(), 5, 5), "between crlf"));

        assertThat(out.toString()).contains(
                "\"start\":2,\"end\":2,\"line\":1,\"column\":2,\"endLine\":1,\"endColumn\":2",
                "\"start\":5,\"end\":5,\"line\":1,\"column\":4,\"endLine\":1,\"endColumn\":4");
        assertThat(out.toString().lines()).hasSize(2);
    }

    @Test
    @DisplayName("escapes line separators newlines quotes and lone surrogates on one physical line")
    void escapesLineFramedText() {
        final String message = "a" + (char) 0x2028 + "b" + (char) 0x2029 + "c\n\"" + (char) 0xD800;
        final Diagnostic diagnostic = Diagnostic.builder(Severity.WARNING, Message.text(message)).build();
        final StringWriter out = new StringWriter();
        final JsonLinesDiagnosticWriter writer = JsonLinesDiagnosticWriter.builder(out, SourceMap.create()).build();

        writer.accept(diagnostic);

        assertAll(
                () -> assertThat(out.toString()).isEqualTo("{\"type\":\"diagnostic\",\"version\":1,"
                        + "\"severity\":\"warning\",\"message\":\"a\\u2028b\\u2029c\\n\\\"\\ud800\","
                        + "\"labels\":[]}\n"),
                () -> assertThat(out.toString().lines()).hasSize(1));
    }

    @Test
    @DisplayName("degrades out-of-range and unknown spans to invalid locations")
    void degradesInvalidSpans() {
        final SourceMap sources = ReportFixtures.basicSources();
        final SourceUnit unit = sources.unit(0);
        final StringWriter out = new StringWriter();
        final JsonLinesDiagnosticWriter writer = JsonLinesDiagnosticWriter.builder(out, sources).build();

        writer.accept(Diagnostic.error(new Span(unit.id(), 0, 99), "too long"));
        writer.accept(Diagnostic.error(new Span(SourceId.of(99), 4, 8), "unknown"));

        assertThat(out.toString()).contains(
                "\"location\":{\"path\":\"main.calc\",\"unit\":0,\"start\":0,\"end\":99,"
                        + "\"invalidSpan\":true}",
                "\"location\":{\"unit\":99,\"start\":4,\"end\":8,\"invalidSpan\":true}");
    }

    @Test
    @DisplayName("writes presumed locations before and after a line remap")
    void writesPresumedLocations() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("real.c", "line1\nline2\nline3\n"));
        sources.setLineRemaps(unit.id(), List.of(new LineRemap(2, 100, "virt.c")));
        final StringWriter out = new StringWriter();
        final JsonLinesDiagnosticWriter writer = JsonLinesDiagnosticWriter.builder(out, sources).build();

        writer.accept(Diagnostic.error(unit.span(0, 1), "before"));
        writer.accept(Diagnostic.error(unit.span(13, 14), "after"));

        assertThat(out.toString()).contains(
                "\"presumedPath\":\"real.c\",\"presumedLine\":1",
                "\"presumedPath\":\"virt.c\",\"presumedLine\":101");
    }

    @Test
    @DisplayName("writes relocation and origin frames in inner-to-outer order")
    void writesProvenance() {
        final ProvenanceFixture fixture = provenanceFixture();
        final StringWriter out = new StringWriter();
        final JsonLinesDiagnosticWriter writer = JsonLinesDiagnosticWriter.builder(out, fixture.sources()).build();

        writer.accept(Diagnostic.error(fixture.expanded().span(), "expanded error"));

        assertThat(out.toString()).contains(
                "\"location\":{\"path\":\"net.mc\",\"unit\":1,\"start\":2,\"end\":7",
                "\"original\":{\"unit\":2,\"start\":0,\"end\":5}",
                "\"origins\":[{\"kind\":\"expanded\",\"name\":\"F\",\"argument\":true",
                "{\"kind\":\"included\",\"name\":\"net.mc\"");
        assertThat(out.toString().indexOf("\"kind\":\"expanded\""))
                .isLessThan(out.toString().indexOf("\"kind\":\"included\""));
    }

    @Test
    @DisplayName("disabling origins retains the relocated original span")
    void suppressesOriginsOnly() {
        final ProvenanceFixture fixture = provenanceFixture();
        final StringWriter out = new StringWriter();
        final JsonLinesDiagnosticWriter writer = JsonLinesDiagnosticWriter.builder(out, fixture.sources())
                .origins(false)
                .build();

        writer.accept(Diagnostic.error(fixture.expanded().span(), "expanded error"));

        assertAll(
                () -> assertThat(out.toString()).contains("\"original\":{\"unit\":2,\"start\":0,\"end\":5}"),
                () -> assertThat(out.toString()).doesNotContain("\"origins\""));
    }

    @Test
    @DisplayName("writes mapped suggestion targets with their original model spans")
    void writesMappedSuggestions() {
        final ProvenanceFixture fixture = provenanceFixture();
        final Suggestion suggestion = Suggestion.replace(fixture.expanded().span(), "other", "replace argument")
                .withApplicability(Applicability.MACHINE_APPLICABLE)
                .withStyle(SuggestionStyle.DIFF);
        final Diagnostic diagnostic = Diagnostic.error(fixture.expanded().span(), "expanded error")
                .withSuggestions(List.of(suggestion));
        final StringWriter out = new StringWriter();
        final JsonLinesDiagnosticWriter writer = JsonLinesDiagnosticWriter.builder(out, fixture.sources()).build();

        writer.accept(diagnostic);

        assertThat(out.toString()).contains(
                "\"applicability\":\"machine-applicable\",\"style\":\"diff\",\"unmappable\":false",
                "\"edits\":[{\"location\":{\"path\":\"net.mc\",\"unit\":1,\"start\":2,\"end\":7",
                "\"original\":{\"unit\":2,\"start\":0,\"end\":5}",
                "\"replacement\":\"other\"");
    }

    @Test
    @DisplayName("marks synthesized suggestions unmappable and retains model edit locations")
    void writesUnmappableSuggestions() {
        final SourceMap sources = ReportFixtures.basicSources();
        final SourceUnit root = sources.unit(0);
        final SourceUnit synthetic = sources.beginExpansion(root.span(0, 1), "B", ExpansionKind.BUILTIN)
                .appendSynthesized("generated")
                .finish();
        final Suggestion suggestion = Suggestion.replace(synthetic.span(0, 9), "other", "replace generated");
        final Diagnostic diagnostic = Diagnostic.error(root.span(0, 1), "generated error")
                .withSuggestions(List.of(suggestion));
        final StringWriter out = new StringWriter();
        final JsonLinesDiagnosticWriter writer = JsonLinesDiagnosticWriter.builder(out, sources).build();

        writer.accept(diagnostic);

        assertThat(out.toString()).contains(
                "\"unmappable\":true",
                "\"edits\":[{\"location\":{\"path\":\"main.calc\",\"unit\":0",
                "\"original\":{\"unit\":1,\"start\":0,\"end\":9}");
    }

    @Test
    @DisplayName("custom path formatting and embedded human rendering are applied")
    void appliesOptionalRendering() {
        final SourceMap sources = ReportFixtures.basicSources();
        final StringWriter out = new StringWriter();
        final JsonLinesDiagnosticWriter writer = JsonLinesDiagnosticWriter.builder(out, sources)
                .pathFormatter(unit -> "shown/" + unit.name())
                .embedRendered(HumanRenderer.forTesting())
                .build();

        writer.accept(ReportFixtures.basicDiagnostic(sources));

        assertAll(
                () -> assertThat(out.toString()).contains("\"path\":\"shown/main.calc\""),
                () -> assertThat(out.toString()).contains("\"rendered\":"),
                () -> assertThat(out.toString()).contains("expected an operand\\n"));
    }

    @Test
    @DisplayName("a null path result and negative unit number fail with identifying messages")
    void rejectsCallbackContractViolations() {
        final SourceMap sources = ReportFixtures.basicSources();
        final Diagnostic diagnostic = ReportFixtures.basicDiagnostic(sources);
        final JsonLinesDiagnosticWriter nullPath = JsonLinesDiagnosticWriter.builder(new StringWriter(), sources)
                .pathFormatter(unit -> null)
                .build();
        final JsonLinesDiagnosticWriter negativeNumber = JsonLinesDiagnosticWriter.builder(new StringWriter(), sources)
                .unitNumbering(unit -> -7)
                .build();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> nullPath.accept(diagnostic))
                        .withMessageContaining("main.calc"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> negativeNumber.accept(diagnostic))
                        .withMessageContaining("-7")
                        .withMessageContaining("#0"));
    }

    @Test
    @DisplayName("first-appearance numbering follows unit keys in emission order")
    void numbersUnitsInEmissionOrder() {
        final SourceMap sources = SourceMap.create();
        for (int index = 0; index < 10; index++) {
            sources.addRoot(SourceText.of("u" + index, "x"));
        }
        final UnitNumbering numbering = UnitNumbering.create();
        final StringWriter out = new StringWriter();
        final JsonLinesDiagnosticWriter writer = JsonLinesDiagnosticWriter.builder(out, sources)
                .unitNumbering(numbering)
                .build();

        writer.accept(Diagnostic.error(sources.unit(5).span(), "five"));
        writer.accept(Diagnostic.error(sources.unit(2).span(), "two"));
        writer.accept(Diagnostic.error(sources.unit(5).span(), "five again"));
        writer.accept(Diagnostic.error(sources.unit(9).span(), "nine"));

        assertAll(
                () -> assertThat(numbering.find(0)).isEqualTo(SourceId.of(5)),
                () -> assertThat(numbering.find(1)).isEqualTo(SourceId.of(2)),
                () -> assertThat(numbering.find(2)).isEqualTo(SourceId.of(9)),
                () -> assertThat(out.toString()).containsSubsequence(
                        "\"path\":\"u5\",\"unit\":0",
                        "\"path\":\"u2\",\"unit\":1",
                        "\"path\":\"u5\",\"unit\":0",
                        "\"path\":\"u9\",\"unit\":2"));
    }

    @Test
    @DisplayName("a finished collector produces literal writer-owned summary counts")
    void writesSummary() {
        final SourceMap sources = ReportFixtures.basicSources();
        final StringWriter out = new StringWriter();
        final JsonLinesDiagnosticWriter writer = JsonLinesDiagnosticWriter.builder(out, sources).build();
        final Diagnostics diagnostics = Diagnostics.builder().sink(writer).retain(false).build();

        diagnostics.error(ReportCodes.UNKNOWN_CODE, null, Arg.code("code", "XX9999"));
        diagnostics.emit(Diagnostic.builder(Severity.WARNING, Message.text("warning")).build());
        diagnostics.finish();
        writer.writeSummary(diagnostics);

        assertThat(out.toString().lines().toList().getLast()).isEqualTo(
                "{\"type\":\"summary\",\"version\":1,\"errors\":1,\"warnings\":1,\"infos\":0,"
                        + "\"hints\":0,\"bugs\":0,\"hidden\":0,\"suppressed\":0,\"codes\":[\"AN0891\"]}");
        assertThat(writer.toString())
                .isEqualTo("JsonLinesDiagnosticWriter[records=3, summary=true, closed=false]");
    }

    @Test
    @DisplayName("summary reports collector-hidden errors after the configured limit")
    void writesSummaryWithHiddenErrors() {
        final SourceMap sources = SourceMap.create();
        final StringWriter out = new StringWriter();
        final JsonLinesDiagnosticWriter writer = JsonLinesDiagnosticWriter.builder(out, sources).build();
        final Diagnostics diagnostics = Diagnostics.builder()
                .policy(de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy.builder()
                        .errorLimit(1)
                        .build())
                .sink(writer)
                .retain(false)
                .build();

        diagnostics.emit(Diagnostic.builder(Severity.ERROR, Message.text("first")).build());
        diagnostics.emit(Diagnostic.builder(Severity.ERROR, Message.text("second")).build());
        diagnostics.emit(Diagnostic.builder(Severity.ERROR, Message.text("third")).build());
        diagnostics.finish();
        writer.writeSummary(diagnostics);

        assertAll(
                () -> assertThat(out.toString()).contains("\"code\":\"AN1101\""),
                () -> assertThat(out.toString().lines().toList().getLast()).contains("\"hidden\":2"));
    }

    @Test
    @DisplayName("summary requires a finished collector and is terminal")
    void enforcesSummaryLifecycle() {
        final SourceMap sources = ReportFixtures.basicSources();
        final JsonLinesDiagnosticWriter writer = JsonLinesDiagnosticWriter.builder(new StringWriter(), sources).build();
        final Diagnostics diagnostics = Diagnostics.builder().build();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> writer.writeSummary(diagnostics))
                .withMessage("collector is not finished");
        diagnostics.finish();
        writer.writeSummary(diagnostics);
        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> writer.writeSummary(diagnostics))
                        .withMessage("summary already written"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> writer.accept(ReportFixtures.basicDiagnostic(sources)))
                        .withMessage("summary already written"));
    }

    @Test
    @DisplayName("close flushes once never closes the destination and rejects later diagnostics")
    void closesIdempotently() {
        final TrackingWriter out = new TrackingWriter(0);
        final JsonLinesDiagnosticWriter writer = JsonLinesDiagnosticWriter.builder(out, SourceMap.create()).build();

        writer.close();
        writer.close();

        assertAll(
                () -> assertThat(out.flushes()).isEqualTo(1),
                () -> assertThat(out.closed()).isFalse(),
                () -> assertThat(writer.toString())
                        .isEqualTo("JsonLinesDiagnosticWriter[records=0, summary=false, closed=true]"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> writer.accept(ReportFixtures.formattedDiagnostic()))
                        .withMessage("writer is closed"));
    }

    @Test
    @DisplayName("the first destination failure is sticky and prevents later output")
    void retainsFirstIoFailure() {
        final TrackingWriter out = new TrackingWriter(1);
        final JsonLinesDiagnosticWriter writer = JsonLinesDiagnosticWriter.builder(out, SourceMap.create()).build();

        final UncheckedIOException first = catchThrowableOfType(
                () -> writer.accept(ReportFixtures.formattedDiagnostic()), UncheckedIOException.class);
        final UncheckedIOException later = catchThrowableOfType(
                () -> writer.accept(ReportFixtures.formattedDiagnostic()), UncheckedIOException.class);

        assertAll(
                () -> assertThat(first).isNotNull(),
                () -> assertThat(later).isNotNull(),
                () -> assertThat(later).isNotSameAs(first),
                () -> assertThat(later.getCause()).isSameAs(first.getCause()),
                () -> assertThat(out.writes()).isEqualTo(1));
    }

    @Test
    @DisplayName("close remains idempotent after a destination write failure")
    void closesIdempotentlyAfterWriteFailure() {
        final TrackingWriter out = new TrackingWriter(1);
        final JsonLinesDiagnosticWriter writer = JsonLinesDiagnosticWriter.builder(out, SourceMap.create()).build();

        final UncheckedIOException writeFailure = catchThrowableOfType(
                () -> writer.accept(ReportFixtures.formattedDiagnostic()), UncheckedIOException.class);
        final UncheckedIOException closeFailure = catchThrowableOfType(writer::close, UncheckedIOException.class);
        final UncheckedIOException repeatedClose = catchThrowableOfType(writer::close, UncheckedIOException.class);

        assertAll(
                () -> assertThat(writeFailure).isNotNull(),
                () -> assertThat(closeFailure).isNotNull(),
                () -> assertThat(repeatedClose).isNull(),
                () -> assertThat(writer.toString())
                        .isEqualTo("JsonLinesDiagnosticWriter[records=0, summary=false, closed=true]"));
    }

    @Test
    @DisplayName("builders are single-use and required references reject null")
    void validatesBuilderLifecycleAndNulls() {
        final SourceMap sources = SourceMap.create();
        final Builder builder = JsonLinesDiagnosticWriter.builder(new StringWriter(), sources);
        final JsonLinesDiagnosticWriter first = builder.build();

        assertAll(
                () -> assertThat(first).isNotNull(),
                () -> assertThatIllegalStateException()
                        .isThrownBy(builder::build)
                        .withMessage("builder already used"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> JsonLinesDiagnosticWriter.builder(null, sources))
                        .withMessage("out"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> JsonLinesDiagnosticWriter.builder(new StringWriter(), null))
                        .withMessage("sources"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> JsonLinesDiagnosticWriter.builder(new StringWriter(), sources)
                                .pathFormatter(null))
                        .withMessage("formatter"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> JsonLinesDiagnosticWriter.builder(new StringWriter(), sources)
                                .unitNumbering(null))
                        .withMessage("numbering"));
    }

    /**
     * Creates an expansion nested inside an included unit.
     *
     * @return source map and the expansion unit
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
        return new ProvenanceFixture(sources, expanded);
    }

    /**
     * Groups the provenance source map with its expansion unit.
     *
     * @param sources source lineage
     * @param expanded expansion unit
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ProvenanceFixture(@NotNull SourceMap sources, @NotNull SourceUnit expanded) {
    }

    /**
     * Tracks destination ownership and optionally fails one write call.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TrackingWriter extends Writer {

        /**
         * One-based write call that fails, or zero.
         */
        private final int failingWrite;

        /**
         * Stable configured failure.
         */
        @NotNull
        private final IOException failure = new IOException("write failed");

        /**
         * Number of attempted writes.
         */
        private int writes;

        /**
         * Number of flush calls.
         */
        private int flushes;

        /**
         * Whether close was called.
         */
        private boolean closed;

        /**
         * Creates a tracking destination.
         *
         * @param failingWrite one-based failing write, or zero
         */
        private TrackingWriter(final int failingWrite) {
            this.failingWrite = failingWrite;
        }

        /**
         * Counts or rejects one write.
         *
         * @param characters source characters
         * @param offset first source offset
         * @param length character count
         * @throws IOException on the configured call
         */
        @Override
        public void write(@NotNull final char[] characters, final int offset, final int length) throws IOException {
            this.writes++;
            if (this.writes == this.failingWrite) {
                throw this.failure;
            }
        }

        /**
         * Counts one flush.
         */
        @Override
        public void flush() {
            this.flushes++;
        }

        /**
         * Records an ownership violation.
         */
        @Override
        public void close() {
            this.closed = true;
        }

        /**
         * Returns attempted write count.
         *
         * @return write count
         */
        private int writes() {
            return this.writes;
        }

        /**
         * Returns flush count.
         *
         * @return flush count
         */
        private int flushes() {
            return this.flushes;
        }

        /**
         * Reports whether close was called.
         *
         * @return close state
         */
        private boolean closed() {
            return this.closed;
        }
    }
}
