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
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.net.URI;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies SARIF log structure, rule binding, messages, locations, fixes, notifications and lifecycle.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SarifLogWriterTest {

    /**
     * Compact options used for literal assertions.
     */
    @NotNull
    private static final SarifOptions COMPACT = SarifOptions.builder()
            .prettyPrint(false)
            .fingerprints(false)
            .build();

    @Test
    @DisplayName("empty compact log has one complete literal run")
    void writesLiteralEmptyLog() {
        final String text = write(SourceMap.create(), COMPACT, List.of(), null);

        assertThat(text).isEqualTo("{\"$schema\":\"https://docs.oasis-open.org/sarif/sarif/"
                + "v2.1.0/errata01/os/schemas/sarif-schema-2.1.0.json\",\"version\":\"2.1.0\","
                + "\"runs\":[{\"tool\":{\"driver\":{\"name\":\"aether\",\"version\":\"0.1.0\","
                + "\"informationUri\":\"https://example.test/aether\",\"rules\":[]}},\"invocations\":[{"
                + "\"executionSuccessful\":true}],\"columnKind\":\"utf16CodeUnits\",\"results\":[],"
                + "\"properties\":{\"aetherNodesSchema\":1}}]}\n");
    }

    @Test
    @DisplayName("located result freezes UTF-16 region snippet properties and fingerprint before sweep")
    void freezesLocatedResultBeforeSweep() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("main.calc", "a😀b\n"));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.WARNING, Message.text("problem"))
                .label(Label.primary(unit.span(1, 4)))
                .tag(DiagnosticTag.DEPRECATED)
                .payload("data")
                .build();
        final StringWriter out = new StringWriter();
        final SarifLogWriter writer = SarifLogWriter.create(
                out, sources, tool(), SarifOptions.builder().prettyPrint(false).build());
        writer.accept(diagnostic);
        final int removed = sources.sweep(ignored -> false);

        writer.close();

        assertAll(
                () -> assertThat(removed).isEqualTo(1),
                () -> assertThat(out.toString()).contains(
                        "\"startLine\":1,\"startColumn\":2,\"endLine\":1,\"endColumn\":5,"
                                + "\"charOffset\":1,\"charLength\":3,\"snippet\":{\"text\":\"😀b\"}"),
                () -> assertThat(out.toString()).contains(
                        "\"properties\":{\"aetherVirtual\":true}",
                        "\"partialFingerprints\":{\"aetherNodes/v1\":\""),
                () -> assertThat(out.toString()).contains(
                        "\"aetherSeverity\":\"warning\",\"tags\":[\"deprecated\"],"
                                + "\"payload\":\"data\"}"));
    }

    @Test
    @DisplayName("fingerprint remains stable when the same anchor line shifts downward")
    void keepsFingerprintAcrossLineShift() {
        final String first = fingerprintFor("headline\n", 0, 8);
        final String shifted = fingerprintFor("\nheadline\n", 1, 9);

        assertThat(shifted).isEqualTo(first);
    }

    @Test
    @DisplayName("driver rules sort by id and framework rules use extension-local references")
    void sortsRulesAndSeparatesFrameworkComponent() {
        final CodeSpace space = CodeSpace.numeric("MC").build();
        final DiagnosticCode later = space.declare("MC2002", Severity.WARNING, "later rule");
        final DiagnosticCode earlier = space.declare("MC0001", Severity.ERROR, "earlier rule");
        final List<Diagnostic> diagnostics = List.of(
                Diagnostic.builder(later, Message.text("later")).build(),
                Diagnostic.builder(earlier, Message.text("earlier")).build(),
                Diagnostic.builder(ReportCodes.UNKNOWN_CODE, Message.text("framework")).build());

        final String text = write(SourceMap.create(), COMPACT, diagnostics, null);

        assertAll(
                () -> assertThat(text.indexOf("\"id\":\"MC0001\""))
                        .isLessThan(text.indexOf("\"id\":\"MC2002\"")),
                () -> assertThat(text).contains(
                        "\"ruleId\":\"MC2002\",\"ruleIndex\":1",
                        "\"ruleId\":\"MC0001\",\"ruleIndex\":0",
                        "\"extensions\":[{\"name\":\"aether-nodes\",\"rules\":[{\"id\":\"AN0891\""),
                () -> assertThat(text).contains(
                        "\"ruleId\":\"AN0891\",\"rule\":{\"id\":\"AN0891\",\"index\":0,"
                                + "\"toolComponent\":{\"index\":0}}"));
    }

    @Test
    @DisplayName("result message appends unlocated notes and orders arguments by template")
    void writesPlainMarkdownAndArguments() {
        final Message message = MessageTemplate.of("use {first} after {second}").bind(
                Arg.text("second", "a*b"), Arg.code("first", "`x`"));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.INFO, message)
                .child(Note.of(NoteKind.HELP, Message.text("read [docs]"), List.of()))
                .build();
        final SarifOptions options = COMPACT.toBuilder().markdownMessages(true).build();

        final String text = write(SourceMap.create(), options, List.of(diagnostic), null);

        assertThat(text).contains("\"message\":{\"text\":\"use ``x`` after a*b\\nhelp: read [docs]\","
                + "\"markdown\":\"use `` `x` `` after a\\\\*b\\nhelp: read \\\\[docs\\\\]\","
                + "\"arguments\":[\"`x`\",\"a*b\"]}");
    }

    @Test
    @DisplayName("message braces are escaped without interpreting rendered arguments as placeholders")
    void escapesSarifMessageBraces() {
        final Message message = MessageTemplate.of("unknown field {name} in {owner}").bind(
                Arg.code("name", "{1}"), Arg.type("owner", "Point"));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, message)
                .child(Note.of(NoteKind.NOTE, Message.text("expected `}` after block"), List.of()))
                .build();

        final String text = write(SourceMap.create(), COMPACT, List.of(diagnostic), null);

        assertThat(text).contains("\"text\":\"unknown field `{{1}}` in `Point`\\nnote: expected `}}` after block\"",
                "\"arguments\":[\"{1}\",\"Point\"]");
    }

    @Test
    @DisplayName("related notifications stack frames and fixes escape literal braces")
    void escapesEverySarifMessageTextField() {
        final SourceMap sources = ReportFixtures.basicSources();
        final SourceUnit unit = sources.unit(0);
        final Diagnostic diagnostic = Diagnostic.builder(Severity.BUG, Message.text("headline {"))
                .label(Label.primary(unit.span(0, 1)))
                .label(Label.secondary(unit.span(2, 3), "label }"))
                .suggest(Suggestion.replace(unit.span(0, 1), "x", "fix {"))
                .trace(new TraceFrame(Message.text("frame }"), unit.span(0, 1)))
                .build();

        final String text = write(sources, COMPACT, List.of(diagnostic), null);

        assertAll(
                () -> assertThat(text).contains("\"text\":\"headline {{\""),
                () -> assertThat(text).contains("\"message\":{\"text\":\"label }}\"}"),
                () -> assertThat(text).contains("\"message\":{\"text\":\"frame }}\"}"),
                () -> assertThat(text).contains("\"description\":{\"text\":\"fix {{\"}"),
                () -> assertThat(text).contains("\"toolExecutionNotifications\":[{\"level\":\"error\","
                        + "\"message\":{\"text\":\"headline {{\"}}]"));
    }

    @Test
    @DisplayName("invalid anchors do not leave include relationships targeting a missing location zero")
    void omitsIncludeRelationshipsWithoutAnchorLocation() {
        final ProvenanceFixture fixture = provenanceFixture();
        final Diagnostic diagnostic = Diagnostic.error(
                new de.splatgames.aether.nodes.source.Span(fixture.included().id(), 0, 999), "bad span");

        final String text = write(fixture.sources(), COMPACT, List.of(diagnostic), null);

        assertAll(
                () -> assertThat(text).doesNotContain("\"locations\""),
                () -> assertThat(text).doesNotContain("\"included from here\""),
                () -> SarifStructure.assertValid(text));
    }

    @Test
    @DisplayName("provenance creates expansion and include related locations with relationships")
    void writesProvenanceRelationships() {
        final ProvenanceFixture fixture = provenanceFixture();
        final Diagnostic diagnostic = Diagnostic.builder(
                        Severity.ERROR, Message.text("expanded"))
                .label(Label.primary(fixture.expanded().span()))
                .label(Label.secondary(fixture.included().span(0, 1), "secondary"))
                .build();

        final String text = write(fixture.sources(), COMPACT, List.of(diagnostic), null);

        assertAll(
                () -> assertThat(text).contains(
                        "\"message\":{\"text\":\"in this expansion of `F`\"}",
                        "\"message\":{\"text\":\"included from here\"}"),
                () -> assertThat(text).contains(
                        "\"target\":3,\"kinds\":[\"isIncludedBy\"]",
                        "\"target\":0,\"kinds\":[\"includes\"]"));
    }

    @Test
    @DisplayName("mapped suggestions become fixes and traces preserve model order")
    void writesFixesAndStack() {
        final SourceMap sources = ReportFixtures.basicSources();
        final SourceUnit unit = sources.unit(0);
        final Suggestion suggestion = Suggestion.replace(unit.span(0, 1), "", "remove value")
                .withApplicability(Applicability.MACHINE_APPLICABLE);
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("problem"))
                .label(Label.primary(unit.span(0, 1)))
                .suggest(suggestion)
                .trace(new TraceFrame(Message.text("inner"), unit.span(0, 1)))
                .trace(new TraceFrame(Message.text("outer"), null))
                .build();

        final String text = write(sources, COMPACT, List.of(diagnostic), null);

        assertAll(
                () -> assertThat(text).contains(
                        "\"stacks\":[{\"message\":{\"text\":\"evaluation backtrace\"},\"frames\":[",
                        "\"message\":{\"text\":\"inner\"}",
                        "\"location\":{\"message\":{\"text\":\"outer\"}}"),
                () -> assertThat(text).contains(
                        "\"description\":{\"text\":\"remove value\"}",
                        "\"deletedRegion\":{\"startLine\":1",
                        "\"properties\":{\"applicability\":\"machine-applicable\"}"),
                () -> assertThat(text).doesNotContain("\"insertedContent\""));
    }

    @Test
    @DisplayName("crosswise mapped suggestion edits retain their replacements in SARIF fixes")
    void writesCrosswiseMappedSuggestionEdits() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("macro.calc", "F(ab,cd)"));
        final SourceUnit expanded = sources.beginExpansion(
                        root.span(), "F", ExpansionKind.FUNCTION_MACRO)
                .appendCopied(root.span(5, 7), SegmentRole.ARGUMENT)
                .appendCopied(root.span(2, 4), SegmentRole.ARGUMENT)
                .finish();
        final Suggestion suggestion = Suggestion.of(
                Message.text("replace arguments"),
                Applicability.MACHINE_APPLICABLE,
                List.of(TextEdit.replace(expanded.span(0, 2), "X"), TextEdit.replace(expanded.span(2, 4), "Y")));
        final Diagnostic diagnostic = Diagnostic.error(root.span(0, 1), "macro error")
                .withSuggestions(List.of(suggestion));

        final String text = write(sources, COMPACT, List.of(diagnostic), null);

        assertThat(text).contains(
                "\"deletedRegion\":{\"startLine\":1,\"startColumn\":3,"
                        + "\"endLine\":1,\"endColumn\":5,\"charOffset\":2,\"charLength\":2},"
                        + "\"insertedContent\":{\"text\":\"Y\"}",
                "\"deletedRegion\":{\"startLine\":1,\"startColumn\":6,"
                        + "\"endLine\":1,\"endColumn\":8,\"charOffset\":5,\"charLength\":2},"
                        + "\"insertedContent\":{\"text\":\"X\"}");
    }

    @Test
    @DisplayName("full descriptions use only the first paragraph and isolate source failures")
    void writesAvailableFullDescriptions() {
        final CodeSpace describedSpace = CodeSpace.numeric("MC")
                .explanations(code -> "# " + code.id() + "\n\nFirst line\ncontinued.\n\nIgnored")
                .build();
        final CodeSpace failingSpace = CodeSpace.numeric("XX")
                .explanations(code -> {
                    throw new IllegalStateException("broken explanations");
                })
                .build();
        final DiagnosticCode described = describedSpace.declare("MC0001", Severity.WARNING, "described");
        final DiagnosticCode failing = failingSpace.declare("XX0001", Severity.WARNING, "failing");
        final SarifOptions options = COMPACT.toBuilder().fullDescriptions(true).build();

        final String text = write(SourceMap.create(), options, List.of(
                Diagnostic.builder(described, Message.text("one")).build(),
                Diagnostic.builder(failing, Message.text("two")).build()), null);

        assertAll(
                () -> assertThat(text).contains(
                        "\"fullDescription\":{\"text\":\"First line continued.\"}"),
                () -> assertThat(text).doesNotContain("Ignored", "broken explanations"));
    }

    @Test
    @DisplayName("BUG and explicit abort notifications make the last exit invocation unsuccessful")
    void writesNotificationsAndLastExitCode() {
        final Diagnostic bug = Diagnostic.builder(Severity.BUG, Message.text("internal failure"))
                .child(Note.of(NoteKind.NOTE, Message.text("extra detail"), List.of()))
                .build();
        final String text = write(SourceMap.create(), COMPACT, List.of(bug), writer -> {
            writer.markAborted("cancelled once");
            writer.markAborted("cancelled twice");
            writer.exitCode(1);
            writer.exitCode(4);
        });

        assertThat(text).contains("\"executionSuccessful\":false,\"exitCode\":4,"
                + "\"toolExecutionNotifications\":[{\"level\":\"error\","
                + "\"message\":{\"text\":\"internal failure\"}},{\"level\":\"error\","
                + "\"message\":{\"text\":\"cancelled once\"}},{\"level\":\"error\","
                + "\"message\":{\"text\":\"cancelled twice\"}}]");
    }

    @Test
    @DisplayName("close is idempotent rejects later mutation and never closes the destination")
    void enforcesLifecycleAndOwnership() {
        final TrackingWriter out = new TrackingWriter(false);
        final SarifLogWriter writer = SarifLogWriter.create(out, SourceMap.create(), tool(), COMPACT);
        writer.close();
        final String once = out.text();
        writer.close();

        assertAll(
                () -> assertThat(out.text()).isEqualTo(once),
                () -> assertThat(out.closed()).isFalse(),
                () -> assertThat(writer.toString())
                        .isEqualTo("SarifLogWriter[results=0, notifications=0, closed=true]"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> writer.accept(
                                Diagnostic.builder(Severity.INFO, Message.text("late")).build()))
                        .withMessage("SARIF writer is closed"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> writer.markAborted("late"))
                        .withMessage("SARIF writer is closed"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> writer.exitCode(1))
                        .withMessage("SARIF writer is closed"));
    }

    @Test
    @DisplayName("I/O failure is unchecked and a second close does not retry")
    void isolatesIoFailureWithoutRetry() {
        final TrackingWriter out = new TrackingWriter(true);
        final SarifLogWriter writer = SarifLogWriter.create(out, SourceMap.create(), tool(), COMPACT);

        assertThatThrownBy(writer::close)
                .isInstanceOf(UncheckedIOException.class)
                .hasCause(out.failure());
        final int writes = out.writes();
        writer.close();
        assertThat(out.writes()).isEqualTo(writes);
    }

    @Test
    @DisplayName("factory rejects null arguments by name")
    void validatesFactoryArguments() {
        final SourceMap sources = SourceMap.create();
        final ToolDescriptor tool = tool();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SarifLogWriter.create(null, sources, tool, COMPACT))
                        .withMessage("out"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SarifLogWriter.create(new StringWriter(), null, tool, COMPACT))
                        .withMessage("sources"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SarifLogWriter.create(new StringWriter(), sources, null, COMPACT))
                        .withMessage("tool"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SarifLogWriter.create(new StringWriter(), sources, tool, null))
                        .withMessage("options"));
    }

    /**
     * Writes and extracts one location fingerprint.
     *
     * @param source source text
     * @param start anchor start
     * @param end anchor end
     * @return 32-character fingerprint
     */
    @NotNull
    private static String fingerprintFor(@NotNull final String source,
            final int start,
            final int end) {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("main.calc", source));
        final String text = write(sources, SarifOptions.builder().prettyPrint(false).build(),
                List.of(Diagnostic.error(unit.span(start, end), "problem")), null);
        final String marker = "\"aetherNodes/v1\":\"";
        final int valueStart = text.indexOf(marker) + marker.length();
        return text.substring(valueStart, valueStart + 32);
    }

    /**
     * Writes diagnostics with optional mutations before close.
     *
     * @param sources source map
     * @param options output options
     * @param diagnostics diagnostics in acceptance order
     * @param mutation optional writer mutation
     * @return complete SARIF text
     */
    @NotNull
    private static String write(@NotNull final SourceMap sources,
            @NotNull final SarifOptions options,
            @NotNull final List<Diagnostic> diagnostics,
            @org.jetbrains.annotations.Nullable final java.util.function.Consumer<SarifLogWriter> mutation) {
        final StringWriter out = new StringWriter();
        try (SarifLogWriter writer = SarifLogWriter.create(out, sources, tool(), options)) {
            for (final Diagnostic diagnostic : diagnostics) {
                writer.accept(diagnostic);
            }
            if (mutation != null) {
                mutation.accept(writer);
            }
        }
        return out.toString();
    }

    /**
     * Returns the fixed tool identity used by literal tests.
     *
     * @return tool descriptor
     */
    @NotNull
    private static ToolDescriptor tool() {
        return new ToolDescriptor("aether", "0.1.0", URI.create("https://example.test/aether"));
    }

    /**
     * Creates an expansion nested inside an included unit.
     *
     * @return source lineage fixture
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
     * Groups provenance source units.
     *
     * @param sources complete source map
     * @param included editable include unit
     * @param expanded synthetic expansion unit
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ProvenanceFixture(@NotNull SourceMap sources,
            @NotNull SourceUnit included,
            @NotNull SourceUnit expanded) {
    }

    /**
     * Tracks destination ownership and optionally fails its first write.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TrackingWriter extends Writer {

        /**
         * Stable configured failure.
         */
        @NotNull
        private final IOException failure = new IOException("write failed");

        /**
         * Whether the first write fails.
         */
        private final boolean failing;

        /**
         * Captured successful text.
         */
        @NotNull
        private final StringBuilder text = new StringBuilder();

        /**
         * Number of write attempts.
         */
        private int writes;

        /**
         * Whether caller ownership was violated.
         */
        private boolean closed;

        /**
         * Creates one tracking destination.
         *
         * @param failing whether writing fails
         */
        private TrackingWriter(final boolean failing) {
            this.failing = failing;
        }

        /**
         * Captures or rejects one write.
         *
         * @param buffer source buffer
         * @param offset first source character
         * @param length character count
         * @throws IOException when configured to fail
         */
        @Override
        public void write(@NotNull final char[] buffer, final int offset, final int length) throws IOException {
            this.writes++;
            if (this.failing) {
                throw this.failure;
            }
            this.text.append(buffer, offset, length);
        }

        /**
         * Performs no buffered work.
         */
        @Override
        public void flush() {
        }

        /**
         * Records an ownership violation.
         */
        @Override
        public void close() {
            this.closed = true;
        }

        /**
         * Returns captured text.
         *
         * @return captured text
         */
        @NotNull
        private String text() {
            return this.text.toString();
        }

        /**
         * Returns configured failure identity.
         *
         * @return failure
         */
        @NotNull
        private IOException failure() {
            return this.failure;
        }

        /**
         * Returns write-attempt count.
         *
         * @return attempts
         */
        private int writes() {
            return this.writes;
        }

        /**
         * Reports whether close was called.
         *
         * @return closed flag
         */
        private boolean closed() {
            return this.closed;
        }
    }
}
