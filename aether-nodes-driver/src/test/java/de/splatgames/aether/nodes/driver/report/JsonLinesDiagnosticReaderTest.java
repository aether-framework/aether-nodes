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

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeRegistry;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies JSON Lines framing, diagnostic restoration, degradation and cancellation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonLinesDiagnosticReaderTest {

    /**
     * Minimal valid locationless diagnostic record.
     */
    @NotNull
    private static final String VALID = "{\"type\":\"diagnostic\",\"version\":1,\"severity\":\"warning\","
            + "\"message\":\"m\",\"labels\":[]}";

    @Test
    @DisplayName("writer output round trips exactly with default source-index numbering")
    void roundTripsWithDefaultNumbering() {
        final SourceMap sources = ReportFixtures.basicSources();
        final Message formatted = MessageTemplate.of("unknown {code}").bind(Arg.code("code", "MC0001"));
        final Diagnostic structured = Diagnostic.builder(Severity.WARNING, formatted)
                .label(Label.primary(sources.unit(0).span(0, 1), "here"))
                .suggest(Suggestion.replace(sources.unit(0).span(0, 1), "2", "replace value"))
                .payload("payload")
                .build();
        final DiagnosticList expected = DiagnosticList.of(List.of(
                ReportFixtures.basicDiagnostic(sources),
                ReportFixtures.formattedDiagnostic(),
                structured));
        final String text = write(sources, expected, SourceId::index);

        final JsonLinesReadResult result = JsonLinesDiagnosticReader.read(
                new StringReader(text), sources, CodeRegistry.empty(), SourceId::of);

        assertAll(
                () -> assertThat(result.diagnostics()).isEqualTo(expected),
                () -> assertThat(result.isExact()).isTrue(),
                () -> assertThat(result.skippedRecords()).isZero());
    }

    @Test
    @DisplayName("line separators and lone surrogates survive a JSON Lines round trip")
    void roundTripsLineSeparatorsAndLoneSurrogates() {
        final String message = "a" + (char) 0x2028 + "b" + (char) 0x2029 + "c" + (char) 0xD800 + "d";
        final DiagnosticList expected = DiagnosticList.of(List.of(
                Diagnostic.builder(Severity.ERROR, Message.text(message)).build()));
        final SourceMap sources = SourceMap.create();
        final String text = write(sources, expected, SourceId::index);

        final JsonLinesReadResult result = JsonLinesDiagnosticReader.read(
                new StringReader(text), sources, CodeRegistry.empty(), SourceId::of);

        assertAll(
                () -> assertThat(text).contains("\\u2028", "\\u2029", "\\ud800"),
                () -> assertThat(text).doesNotContain(String.valueOf((char) 0x2028), String.valueOf((char) 0x2029)),
                () -> assertThat(result.diagnostics()).isEqualTo(expected),
                () -> assertThat(result.isExact()).isTrue());
    }

    @Test
    @DisplayName("crosswise mapped suggestion edits retain their model replacements on replay")
    void restoresCrosswiseMappedSuggestionEdits() {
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
        final DiagnosticList expected = DiagnosticList.of(List.of(
                Diagnostic.error(root.span(0, 1), "macro error").withSuggestions(List.of(suggestion))));
        final String text = write(sources, expected, SourceId::index);

        final JsonLinesReadResult result = JsonLinesDiagnosticReader.read(
                new StringReader(text), sources, CodeRegistry.empty(), SourceId::of);

        assertAll(
                () -> assertThat(text).contains(
                        "\"unit\":0,\"start\":5,\"end\":7",
                        "\"original\":{\"unit\":1,\"start\":0,\"end\":2}",
                        "\"replacement\":\"X\"",
                        "\"unit\":0,\"start\":2,\"end\":4",
                        "\"original\":{\"unit\":1,\"start\":2,\"end\":4}",
                        "\"replacement\":\"Y\""),
                () -> assertThat(text.indexOf("\"replacement\":\"X\""))
                        .isLessThan(text.indexOf("\"replacement\":\"Y\"")),
                () -> assertThat(result.diagnostics()).isEqualTo(expected),
                () -> assertThat(result.isExact()).isTrue());
    }

    @Test
    @DisplayName("first-appearance numbering round trips through its inverse")
    void roundTripsWithUnitNumbering() {
        final SourceMap sources = SourceMap.create();
        for (int index = 0; index < 10; index++) {
            sources.addRoot(SourceText.of("u" + index, "x"));
        }
        final DiagnosticList expected = DiagnosticList.of(List.of(
                Diagnostic.error(sources.unit(5).span(), "five"),
                Diagnostic.error(sources.unit(2).span(), "two"),
                Diagnostic.error(sources.unit(5).span(), "five again"),
                Diagnostic.error(sources.unit(9).span(), "nine")));
        final UnitNumbering numbering = UnitNumbering.create();
        final String text = write(sources, expected, numbering);

        final JsonLinesReadResult result = JsonLinesDiagnosticReader.read(
                new StringReader(text), sources, CodeRegistry.empty(), numbering::find);

        assertAll(
                () -> assertThat(result.diagnostics()).isEqualTo(expected),
                () -> assertThat(result.isExact()).isTrue());
    }

    @Test
    @DisplayName("CRLF blank lines and an unterminated final line preserve framing")
    void readsPhysicalLineFraming() {
        final String input = "\r\n" + VALID + "\r\n{bad\rjson}\n" + VALID;

        final JsonLinesReadResult result = JsonLinesDiagnosticReader.read(
                new StringReader(input), SourceMap.create(), CodeRegistry.empty(), SourceId::of);

        assertAll(
                () -> assertThat(result.diagnostics().size()).isEqualTo(2),
                () -> assertThat(result.malformedRecords()).isEqualTo(1),
                () -> assertThat(result.skippedRecords()).isZero());
    }

    @Test
    @DisplayName("the exact line limit is accepted and one extra character discards only that line")
    void enforcesInjectedLineLimit() {
        final String input = VALID + '\n' + VALID + " \n" + VALID;

        final JsonLinesReadResult result = JsonLinesDiagnosticReader.read(
                new StringReader(input),
                SourceMap.create(),
                CodeRegistry.empty(),
                SourceId::of,
                Cancellation.NONE,
                VALID.length());

        assertAll(
                () -> assertThat(result.diagnostics().size()).isEqualTo(2),
                () -> assertThat(result.malformedRecords()).isEqualTo(1));
    }

    @Test
    @DisplayName("CRLF and terminal CR framing do not consume the exact line limit")
    void acceptsExactLineLimitWithCarriageReturnFraming() {
        final JsonLinesReadResult crlf = JsonLinesDiagnosticReader.read(
                new StringReader(VALID + "\r\n"),
                SourceMap.create(),
                CodeRegistry.empty(),
                SourceId::of,
                Cancellation.NONE,
                VALID.length());
        final JsonLinesReadResult terminalCr = JsonLinesDiagnosticReader.read(
                new StringReader(VALID + '\r'),
                SourceMap.create(),
                CodeRegistry.empty(),
                SourceId::of,
                Cancellation.NONE,
                VALID.length());

        assertAll(
                () -> assertThat(crlf.diagnostics()).hasSize(1),
                () -> assertThat(crlf.malformedRecords()).isZero(),
                () -> assertThat(terminalCr.diagnostics()).hasSize(1),
                () -> assertThat(terminalCr.malformedRecords()).isZero());
    }

    @Test
    @DisplayName("cancellation interrupts blank and overlong physical lines")
    void observesCancellationWhileScanningEveryPhysicalLine() {
        final CancellationSource source = CancellationSource.create();
        source.cancel();

        assertAll(
                () -> assertThatThrownBy(() -> JsonLinesDiagnosticReader.read(
                        new StringReader("\n".repeat(1_000)),
                        SourceMap.create(),
                        CodeRegistry.empty(),
                        SourceId::of,
                        source.token()))
                        .isInstanceOf(CancelledException.class),
                () -> assertThatThrownBy(() -> JsonLinesDiagnosticReader.read(
                        new StringReader("x".repeat(1_000)),
                        SourceMap.create(),
                        CodeRegistry.empty(),
                        SourceId::of,
                        source.token(),
                        1))
                        .isInstanceOf(CancelledException.class));
    }

    @Test
    @DisplayName("well-formed non-diagnostic records are skipped without version checks")
    void skipsOtherRecordTypes() {
        final String input = """
                {"type":"summary","version":99}
                {"type":"artifact"}
                {"type":"unit"}
                {"type":"timing"}
                {"type":"exit"}
                {"type":"future-event"}
                """;

        final JsonLinesReadResult result = JsonLinesDiagnosticReader.read(
                new StringReader(input), SourceMap.create(), CodeRegistry.empty(), SourceId::of);

        assertAll(
                () -> assertThat(result.skippedRecords()).isEqualTo(6),
                () -> assertThat(result.malformedRecords()).isZero(),
                () -> assertThat(result.isExact()).isTrue());
    }

    @Test
    @DisplayName("bad JSON shapes enums and diagnostic versions are malformed independently")
    void countsMalformedRecords() {
        final String input = """
                not-json
                []
                {}
                {"type":1}
                {"type":"diagnostic","version":2,"severity":"warning","message":"m","labels":[]}
                {"type":"diagnostic","version":1,"severity":"loud","message":"m","labels":[]}
                {"type":"diagnostic","version":1,"severity":"warning","message":"m"}
                """;

        final JsonLinesReadResult result = JsonLinesDiagnosticReader.read(
                new StringReader(input), SourceMap.create(), CodeRegistry.empty(), SourceId::of);

        assertAll(
                () -> assertThat(result.malformedRecords()).isEqualTo(7),
                () -> assertThat(result.diagnostics()).isEqualTo(DiagnosticList.empty()),
                () -> assertThat(result.isExact()).isFalse());
    }

    @Test
    @DisplayName("invalid anchor units and non-integral numbers drop their diagnostics")
    void dropsUnrestorableAnchors() {
        final SourceMap sources = ReportFixtures.basicSources();
        final String invalid = "{\"type\":\"diagnostic\",\"version\":1,\"severity\":\"error\","
                + "\"message\":\"bad\",\"location\":{\"unit\":-1,\"start\":0,\"end\":1},"
                + "\"labels\":[{\"style\":\"primary\",\"message\":null,\"location\":{\"unit\":0,"
                + "\"start\":0,\"end\":1}}]}";
        final String fractional = invalid.replace("\"unit\":-1", "\"unit\":1.5");
        final String unknown = invalid.replace("\"unit\":-1", "\"unit\":99");

        final JsonLinesReadResult result = JsonLinesDiagnosticReader.read(
                new StringReader(invalid + '\n' + fractional + '\n' + unknown),
                sources,
                CodeRegistry.empty(),
                SourceId::of);

        assertAll(
                () -> assertThat(result.droppedDiagnostics()).isEqualTo(3),
                () -> assertThat(result.malformedRecords()).isZero(),
                () -> assertThat(result.diagnostics()).isEqualTo(DiagnosticList.empty()));
    }

    @Test
    @DisplayName("only the first unrestorable primary accounts for the dropped diagnostic")
    void countsLaterLocationsOnDroppedDiagnostic() {
        final String input = "{\"type\":\"diagnostic\",\"version\":1,\"severity\":\"error\","
                + "\"message\":\"bad\",\"labels\":[{\"style\":\"primary\",\"message\":null,"
                + "\"location\":{\"unit\":-1,\"start\":0,\"end\":1}},{\"style\":\"primary\","
                + "\"message\":\"extra\",\"location\":{\"unit\":-1,\"start\":0,\"end\":1}}]}";

        final JsonLinesReadResult result = JsonLinesDiagnosticReader.read(
                new StringReader(input), SourceMap.create(), CodeRegistry.empty(), SourceId::of);

        assertAll(
                () -> assertThat(result.droppedDiagnostics()).isEqualTo(1),
                () -> assertThat(result.droppedLocations()).isEqualTo(1),
                () -> assertThat(result.malformedRecords()).isZero());
    }

    @Test
    @DisplayName("unrestorable later labels are dropped while the diagnostic remains")
    void dropsSecondaryLocations() {
        final SourceMap sources = ReportFixtures.basicSources();
        final String input = "{\"type\":\"diagnostic\",\"version\":1,\"severity\":\"error\","
                + "\"message\":\"bad\",\"location\":{\"unit\":0,\"start\":0,\"end\":1},\"labels\":["
                + "{\"style\":\"primary\",\"message\":null,\"location\":{\"unit\":0,\"start\":0,"
                + "\"end\":1}},{\"style\":\"primary\",\"message\":\"extra\",\"location\":{\"unit\":-1,"
                + "\"start\":0,\"end\":1}}]}";

        final JsonLinesReadResult result = JsonLinesDiagnosticReader.read(
                new StringReader(input), sources, CodeRegistry.empty(), SourceId::of);

        assertAll(
                () -> assertThat(result.diagnostics().size()).isEqualTo(1),
                () -> assertThat(result.diagnostics().all().getFirst().labels()).hasSize(1),
                () -> assertThat(result.droppedLocations()).isEqualTo(1),
                () -> assertThat(result.malformedRecords()).isZero());
    }

    @Test
    @DisplayName("invalid note suggestion and trace locations degrade independently")
    void degradesNestedLocations() {
        final SourceMap sources = ReportFixtures.basicSources();
        final String input = "{\"type\":\"diagnostic\",\"version\":1,\"severity\":\"warning\","
                + "\"message\":\"m\",\"labels\":[],\"notes\":[{\"kind\":\"note\",\"message\":\"n\","
                + "\"labels\":[{\"style\":\"secondary\",\"message\":\"there\",\"location\":{\"unit\":-1,"
                + "\"start\":0,\"end\":1}}]}],\"suggestions\":[{\"message\":\"fix\","
                + "\"applicability\":\"unspecified\",\"style\":\"auto\",\"unmappable\":false,\"edits\":[{"
                + "\"location\":{\"unit\":-1,\"start\":0,\"end\":1},\"replacement\":\"x\"}]}],"
                + "\"trace\":[{\"message\":\"frame\",\"location\":{\"unit\":-1,\"start\":0,\"end\":1}}]}";

        final JsonLinesReadResult result = JsonLinesDiagnosticReader.read(
                new StringReader(input), sources, CodeRegistry.empty(), SourceId::of);
        final Diagnostic restored = result.diagnostics().all().getFirst();

        assertAll(
                () -> assertThat(result.droppedLocations()).isEqualTo(3),
                () -> assertThat(restored.notes().getFirst().labels()).isEmpty(),
                () -> assertThat(restored.suggestions()).isEmpty(),
                () -> assertThat(restored.trace().getFirst().span()).isNull(),
                () -> assertThat(result.malformedRecords()).isZero());
    }

    @Test
    @DisplayName("registered codes retain identity while unknown codes become ad hoc")
    void resolvesCodes() {
        final CodeRegistry registry = CodeRegistry.builder().addAll(List.of(ReportCodes.values())).build();
        final String registered = "{\"type\":\"diagnostic\",\"version\":1,\"severity\":\"error\","
                + "\"code\":\"AN0891\",\"codeSpace\":\"AN\",\"message\":\"m\",\"labels\":[]}";
        final String unknown = "{\"type\":\"diagnostic\",\"version\":1,\"severity\":\"warning\","
                + "\"code\":\"MC0001\",\"codeSpace\":\"MC\",\"message\":\"m\",\"labels\":[]}";

        final JsonLinesReadResult result = JsonLinesDiagnosticReader.read(
                new StringReader(registered + '\n' + unknown), SourceMap.create(), registry, SourceId::of);

        assertAll(
                () -> assertThat(result.diagnostics().all().get(0).code()).isSameAs(ReportCodes.UNKNOWN_CODE),
                () -> assertThat(result.diagnostics().all().get(1).code().id()).isEqualTo("MC0001"),
                () -> assertThat(result.adHocCodes()).isEqualTo(1),
                () -> assertThat(result.isExact()).isFalse());
    }

    @Test
    @DisplayName("cancellation observed before the second line propagates")
    void propagatesCancellationBetweenLines() {
        final CancellationSource source = CancellationSource.create();
        final CancellingReader reader = new CancellingReader(VALID + '\n', VALID, source);

        assertThatThrownBy(() -> JsonLinesDiagnosticReader.read(
                reader, SourceMap.create(), CodeRegistry.empty(), SourceId::of, source.token()))
                .isInstanceOf(CancelledException.class);
        assertThat(reader.closed()).isFalse();
    }

    @Test
    @DisplayName("reader I/O failures become unchecked and input ownership remains with the caller")
    void wrapsIoFailureAndDoesNotClose() {
        final FailingReader reader = new FailingReader();

        assertThatThrownBy(() -> JsonLinesDiagnosticReader.read(
                reader, SourceMap.create(), CodeRegistry.empty(), SourceId::of))
                .isInstanceOf(UncheckedIOException.class)
                .hasCause(reader.failure());
        assertThat(reader.closed()).isFalse();
    }

    @Test
    @DisplayName("required public arguments and injected line bounds are validated")
    void validatesArguments() {
        final SourceMap sources = SourceMap.create();
        final CodeRegistry codes = CodeRegistry.empty();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> JsonLinesDiagnosticReader.read(null, sources, codes, SourceId::of))
                        .withMessage("in"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> JsonLinesDiagnosticReader.read(
                                new StringReader(""), null, codes, SourceId::of))
                        .withMessage("sources"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> JsonLinesDiagnosticReader.read(
                                new StringReader(""), sources, null, SourceId::of))
                        .withMessage("codes"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> JsonLinesDiagnosticReader.read(new StringReader(""), sources, codes, null))
                        .withMessage("units"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> JsonLinesDiagnosticReader.read(
                                new StringReader(""), sources, codes, SourceId::of, Cancellation.NONE, 0))
                        .withMessageContaining("positive"));
    }

    /**
     * Writes an immutable list with the requested numbering.
     *
     * @param sources source lineage
     * @param diagnostics diagnostics in output order
     * @param numbering numbering callback
     * @return complete JSON Lines text
     */
    @NotNull
    private static String write(@NotNull final SourceMap sources,
            @NotNull final DiagnosticList diagnostics,
            @NotNull final java.util.function.ToIntFunction<SourceId> numbering) {
        final StringWriter out = new StringWriter();
        final JsonLinesDiagnosticWriter writer = JsonLinesDiagnosticWriter.builder(out, sources)
                .unitNumbering(numbering)
                .build();
        for (final Diagnostic diagnostic : diagnostics.all()) {
            writer.accept(diagnostic);
        }
        return out.toString();
    }

    /**
     * Supplies two chunks and cancels before exposing the second.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CancellingReader extends Reader {

        /**
         * First chunk ending in a line feed.
         */
        @NotNull
        private final String first;

        /**
         * Second chunk observed only after cancellation.
         */
        @NotNull
        private final String second;

        /**
         * Source cancelled before the second chunk.
         */
        @NotNull
        private final CancellationSource source;

        /**
         * Current chunk index.
         */
        private int chunk;

        /**
         * Whether close was called.
         */
        private boolean closed;

        /**
         * Creates a coordinated reader.
         *
         * @param first first chunk
         * @param second second chunk
         * @param source cancellation source
         */
        private CancellingReader(@NotNull final String first,
                @NotNull final String second,
                @NotNull final CancellationSource source) {
            this.first = first;
            this.second = second;
            this.source = source;
        }

        /**
         * Returns one whole configured chunk per call.
         *
         * @param buffer destination buffer
         * @param offset first destination index
         * @param length maximum characters
         * @return chunk length or {@code -1}
         */
        @Override
        public int read(@NotNull final char[] buffer, final int offset, final int length) {
            if (this.chunk == 0) {
                this.chunk++;
                return copy(this.first, buffer, offset, length);
            }
            if (this.chunk == 1) {
                this.chunk++;
                this.source.cancel();
                return copy(this.second, buffer, offset, length);
            }
            return -1;
        }

        /**
         * Records an ownership violation.
         */
        @Override
        public void close() {
            this.closed = true;
        }

        /**
         * Reports whether close was called.
         *
         * @return close state
         */
        private boolean closed() {
            return this.closed;
        }

        /**
         * Copies one chunk into the caller's buffer.
         *
         * @param value chunk text
         * @param buffer destination buffer
         * @param offset first destination index
         * @param length maximum characters
         * @return copied length
         */
        private static int copy(@NotNull final String value,
                @NotNull final char[] buffer,
                final int offset,
                final int length) {
            final int count = Math.min(value.length(), length);
            value.getChars(0, count, buffer, offset);
            return count;
        }
    }

    /**
     * Fails every read and records caller ownership.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FailingReader extends Reader {

        /**
         * Stable I/O failure.
         */
        @NotNull
        private final IOException failure = new IOException("read failed");

        /**
         * Whether close was called.
         */
        private boolean closed;

        /**
         * Fails the read.
         *
         * @param buffer destination buffer
         * @param offset first destination index
         * @param length maximum characters
         * @return never returns
         * @throws IOException always
         */
        @Override
        public int read(@NotNull final char[] buffer, final int offset, final int length) throws IOException {
            throw this.failure;
        }

        /**
         * Records an ownership violation.
         */
        @Override
        public void close() {
            this.closed = true;
        }

        /**
         * Returns the configured failure.
         *
         * @return stable failure
         */
        @NotNull
        private IOException failure() {
            return this.failure;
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
