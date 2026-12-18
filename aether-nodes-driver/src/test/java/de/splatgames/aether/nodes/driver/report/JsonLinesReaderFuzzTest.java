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

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.DiagnosticTag;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.TraceFrame;
import de.splatgames.aether.nodes.diagnostic.code.CodeRegistry;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonParseResult;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.source.ExpansionKind;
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
import java.io.InputStream;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes hostile JSON Lines input and byte-directed diagnostic round trips through the public report APIs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonLinesReaderFuzzTest {

    /**
     * Maximum number of diagnostics produced from one round-trip input.
     */
    private static final int MAX_DIAGNOSTICS = 4;

    /**
     * Registered report codes used to verify code identity during round trips.
     */
    @NotNull
    private static final CodeRegistry REPORT_CODES = CodeRegistry.builder()
            .addAll(List.of(ReportCodes.values()))
            .build();

    /**
     * Model shape with no source location.
     */
    private static final int LOCATIONLESS = 0;

    /**
     * Model shape anchored in the root source.
     */
    private static final int ROOT = 1;

    /**
     * Model shape anchored in the included source.
     */
    private static final int INCLUDED = 2;

    /**
     * Model shape anchored in expansion output.
     */
    private static final int EXPANDED = 3;

    /**
     * Expansion-anchored model carrying every nested location category.
     */
    private static final int STRUCTURED = 4;

    @FuzzTest
    void read(@NotNull final byte @NotNull [] data) {
        final String text = new String(data, StandardCharsets.UTF_8);
        final SourceMap sources = fixedReaderSources();
        final JsonLinesReadResult result = JsonLinesDiagnosticReader.read(
                new StringReader(text), sources, CodeRegistry.empty(), SourceId::of, Cancellation.NONE);
        final int classified = result.diagnostics().size()
                + result.droppedDiagnostics()
                + result.malformedRecords()
                + result.skippedRecords();

        assertThat(classified).isEqualTo(nonEmptyLineCount(text));
        assertRestorable(result.diagnostics(), sources);
    }

    @FuzzTest
    void roundTrip(@NotNull final byte @NotNull [] data) {
        assertRoundTrip(generate(data));
    }

    @Test
    @DisplayName("committed reader seeds reach valid malformed skipped and CRLF record shapes")
    void committedReadSeedsReachRecordShapes() throws IOException {
        final byte[] diagnostic = readSeed("read", "diagnostic");
        final byte[] malformed = readSeed("read", "malformed");
        final byte[] skipped = readSeed("read", "skipped");
        final byte[] crlf = readSeed("read", "crlf");

        final JsonLinesReadResult diagnosticResult = readResult(diagnostic);
        final JsonLinesReadResult malformedResult = readResult(malformed);
        final JsonLinesReadResult skippedResult = readResult(skipped);
        final JsonLinesReadResult crlfResult = readResult(crlf);
        this.read(diagnostic);
        this.read(malformed);
        this.read(skipped);
        this.read(crlf);

        assertAll(
                () -> assertThat(diagnosticResult.diagnostics()).hasSize(1),
                () -> assertThat(diagnosticResult.isExact()).isTrue(),
                () -> assertThat(malformedResult.malformedRecords()).isEqualTo(1),
                () -> assertThat(skippedResult.skippedRecords()).isEqualTo(1),
                () -> assertThat(crlfResult.skippedRecords()).isEqualTo(1),
                () -> assertThat(crlfResult.malformedRecords()).isZero());
    }

    @Test
    @DisplayName("committed round-trip seeds reach locationless include expansion and structured shapes")
    void committedRoundTripSeedsReachModelShapes() throws IOException {
        final GeneratedCase locationless = generate(readSeed("roundTrip", "locationless"));
        final GeneratedCase included = generate(readSeed("roundTrip", "included"));
        final GeneratedCase expanded = generate(readSeed("roundTrip", "expanded"));
        final GeneratedCase structured = generate(readSeed("roundTrip", "structured"));

        assertRoundTrip(locationless);
        assertRoundTrip(included);
        assertRoundTrip(expanded);
        assertRoundTrip(structured);

        assertAll(
                () -> assertThat(locationless.shapes()).containsExactly(LOCATIONLESS),
                () -> assertThat(locationless.diagnostics().getFirst().anchorSpan()).isNull(),
                () -> assertThat(included.shapes()).containsExactly(INCLUDED),
                () -> assertThat(included.diagnostics().getFirst().anchorSpan().unit())
                        .isEqualTo(included.fixture().included().id()),
                () -> assertThat(expanded.shapes()).containsExactly(EXPANDED),
                () -> assertThat(expanded.diagnostics().getFirst().anchorSpan().unit())
                        .isEqualTo(expanded.fixture().expanded().id()),
                () -> assertThat(structured.shapes()).containsExactly(STRUCTURED),
                () -> assertThat(structured.diagnostics().getFirst().notes()).hasSize(1),
                () -> assertThat(structured.diagnostics().getFirst().suggestions()).hasSize(1),
                () -> assertThat(structured.diagnostics().getFirst().trace()).hasSize(1));
    }

    /**
     * Applies all round-trip oracles to one generated case.
     *
     * @param generated diagnostics and their source lineage
     */
    private static void assertRoundTrip(@NotNull final GeneratedCase generated) {
        final StringWriter out = new StringWriter();
        final UnitNumbering numbering = UnitNumbering.create();
        try (JsonLinesDiagnosticWriter writer = JsonLinesDiagnosticWriter
                .builder(out, generated.fixture().sources())
                .unitNumbering(numbering)
                .build()) {
            for (final Diagnostic diagnostic : generated.diagnostics()) {
                writer.accept(diagnostic);
            }
        }

        final int emittedUnits = assertEmissionOrderUnitNumbering(out.toString());
        final JsonLinesReadResult restored = JsonLinesDiagnosticReader.read(
                new StringReader(out.toString()), generated.fixture().sources(), REPORT_CODES, numbering::find);

        assertAll(
                () -> assertThat(countLf(out.toString())).isEqualTo(generated.diagnostics().size()),
                () -> assertThat(numbering.size()).isEqualTo(emittedUnits),
                () -> assertThat(restored.diagnostics())
                        .isEqualTo(DiagnosticList.of(generated.diagnostics())),
                () -> assertThat(restored.isExact()).isTrue());
    }

    /**
     * Parses emitted lines and verifies first-appearance wire numbers in output-key order.
     *
     * @param text complete JSON Lines output
     * @return number of distinct units emitted
     */
    private static int assertEmissionOrderUnitNumbering(@NotNull final String text) {
        final List<Integer> firstAppearances = new ArrayList<>();
        for (final String line : text.lines().toList()) {
            final JsonParseResult parsed = Json.read(line);
            assertThat(parsed.isSuccess()).isTrue();
            collectUnitNumbers(parsed.value(), firstAppearances);
        }
        for (int index = 0; index < firstAppearances.size(); index++) {
            assertThat(firstAppearances.get(index)).isEqualTo(index);
        }
        return firstAppearances.size();
    }

    /**
     * Traverses one JSON value in serialization order and records first unit-number appearances.
     *
     * @param value parsed output value
     * @param firstAppearances mutable first-appearance number list
     */
    private static void collectUnitNumbers(@NotNull final JsonValue value,
            @NotNull final List<Integer> firstAppearances) {
        if (value instanceof final JsonObject object) {
            for (final java.util.Map.Entry<String, JsonValue> entry : object.members().entrySet()) {
                if (entry.getKey().equals("unit")) {
                    assertThat(entry.getValue()).isInstanceOf(JsonNumber.class);
                    final int unit = ((JsonNumber) entry.getValue()).intValueExact();
                    if (!firstAppearances.contains(unit)) {
                        firstAppearances.add(unit);
                    }
                }
                collectUnitNumbers(entry.getValue(), firstAppearances);
            }
        } else if (value instanceof final JsonArray array) {
            for (int index = 0; index < array.size(); index++) {
                collectUnitNumbers(array.get(index), firstAppearances);
            }
        }
    }

    /**
     * Generates a bounded diagnostic sequence over root, include and expansion units.
     *
     * @param data raw model choices
     * @return generated case
     */
    @NotNull
    private static GeneratedCase generate(@NotNull final byte @NotNull [] data) {
        final FuzzBytes bytes = new FuzzBytes(data);
        final RoundTripFixture fixture = roundTripFixture();
        final int count = 1 + bytes.nextInt(MAX_DIAGNOSTICS);
        final List<Diagnostic> diagnostics = new ArrayList<>(count);
        final List<Integer> shapes = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            final int shape = bytes.nextInt(STRUCTURED + 1);
            shapes.add(shape);
            diagnostics.add(generateDiagnostic(bytes, fixture, shape));
        }
        return new GeneratedCase(fixture, List.copyOf(diagnostics), List.copyOf(shapes));
    }

    /**
     * Generates one diagnostic model shape.
     *
     * @param bytes remaining model choices
     * @param fixture available source lineage
     * @param shape selected shape constant
     * @return generated diagnostic
     */
    @NotNull
    private static Diagnostic generateDiagnostic(@NotNull final FuzzBytes bytes,
            @NotNull final RoundTripFixture fixture,
            final int shape) {
        final Severity severity = Severity.values()[bytes.nextInt(Severity.values().length)];
        final Message message = Message.text("fuzz " + unicodeFragment(bytes) + bytes.nextAscii(24));
        final Diagnostic.Builder builder = bytes.nextBoolean()
                ? Diagnostic.builder(severity, message).code(ReportCodes.UNKNOWN_CODE)
                : Diagnostic.builder(severity, message);
        if (shape == LOCATIONLESS) {
            return builder.build();
        }

        final SourceUnit anchorUnit = switch (shape) {
            case ROOT -> fixture.root();
            case INCLUDED -> fixture.included();
            case EXPANDED, STRUCTURED -> fixture.expanded();
            default -> throw new IllegalArgumentException("unknown shape: " + shape);
        };
        final Span anchor = generatedSpan(bytes, anchorUnit);
        final Diagnostic.Builder anchored = builder.label(Label.primary(anchor));
        if (shape != STRUCTURED) {
            return anchored.build();
        }

        final Span rootSpan = generatedSpan(bytes, fixture.root());
        final Span includedSpan = generatedSpan(bytes, fixture.included());
        final Diagnostic.Builder structured = anchored.label(Label.secondary(rootSpan, "root context"))
                .child(Note.of(NoteKind.HELP, Message.text("included context"),
                        List.of(Label.secondary(includedSpan, "included here"))))
                .trace(new TraceFrame(Message.text("entered root"), rootSpan))
                .tag(DiagnosticTag.UNNECESSARY)
                .payload("payload " + bytes.nextAscii(12));
        return structured.build().withSuggestions(List.of(
                Suggestion.replace(anchor, "replacement " + bytes.nextAscii(12), "replace expansion")
                        .withApplicability(Applicability.MAYBE_INCORRECT)));
    }

    /**
     * Chooses an escaped-line separator or a lone surrogate for a generated message.
     *
     * @param bytes remaining model choices
     * @return empty text or one selected UTF-16 character
     */
    @NotNull
    private static String unicodeFragment(@NotNull final FuzzBytes bytes) {
        return switch (bytes.nextInt(4)) {
            case 0 -> "";
            case 1 -> String.valueOf((char) 0x2028);
            case 2 -> String.valueOf((char) 0x2029);
            case 3 -> String.valueOf((char) 0xD800);
            default -> throw new IllegalStateException("unreachable unicode fragment");
        };
    }

    /**
     * Chooses a valid span within one live source unit.
     *
     * @param bytes remaining model choices
     * @param unit source unit
     * @return valid span
     */
    @NotNull
    private static Span generatedSpan(@NotNull final FuzzBytes bytes, @NotNull final SourceUnit unit) {
        final int start = bytes.nextInt(unit.length() + 1);
        final int end = start + bytes.nextInt(unit.length() - start + 1);
        return unit.span(start, end);
    }

    /**
     * Creates the two live units available to arbitrary reader input.
     *
     * @return fixed source map
     */
    @NotNull
    private static SourceMap fixedReaderSources() {
        final SourceMap sources = SourceMap.create();
        sources.addRoot(SourceText.of("first.calc", "abcdef\n"));
        sources.addRoot(SourceText.of("second.calc", "uvwxyz\n"));
        return sources;
    }

    /**
     * Creates root, include and expansion units for exact round trips.
     *
     * @return fixed source lineage
     */
    @NotNull
    private static RoundTripFixture roundTripFixture() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("root.mc", "#include \"net.mc\"\nroot value\n"));
        final SourceUnit included = sources.addIncluded(
                root.span(0, 17), SourceText.of("net.mc", "F(argument)\nsecond\n"), ResourceId.virtual("net.mc"));
        final SourceUnit expanded = sources.beginExpansion(
                        included.span(0, 11), "F", ExpansionKind.FUNCTION_MACRO)
                .appendCopied(included.span(2, 10), SegmentRole.ARGUMENT)
                .finish();
        return new RoundTripFixture(sources, root, included, expanded);
    }

    /**
     * Verifies that serializing every restored span produces no invalid location.
     *
     * @param diagnostics restored diagnostics
     * @param sources source map used to restore them
     */
    private static void assertRestorable(@NotNull final DiagnosticList diagnostics,
            @NotNull final SourceMap sources) {
        final StringWriter rendered = new StringWriter();
        try (JsonLinesDiagnosticWriter writer = JsonLinesDiagnosticWriter.builder(rendered, sources).build()) {
            for (final Diagnostic diagnostic : diagnostics) {
                writer.accept(diagnostic);
            }
        }
        assertThat(rendered.toString()).doesNotContain("\"invalidSpan\":true");
    }

    /**
     * Reads one byte seed through the reader target's fixed environment.
     *
     * @param data raw input
     * @return read summary
     */
    @NotNull
    private static JsonLinesReadResult readResult(@NotNull final byte @NotNull [] data) {
        return JsonLinesDiagnosticReader.read(
                new StringReader(new String(data, StandardCharsets.UTF_8)),
                fixedReaderSources(), CodeRegistry.empty(), SourceId::of);
    }

    /**
     * Reads one committed fuzz seed.
     *
     * @param target fuzz-method corpus directory
     * @param name seed file name
     * @return seed bytes
     * @throws IOException if the resource cannot be read
     */
    private static byte @NotNull [] readSeed(@NotNull final String target,
            @NotNull final String name) throws IOException {
        final String resource = "JsonLinesReaderFuzzTestInputs/" + target + '/' + name;
        final InputStream opened = JsonLinesReaderFuzzTest.class.getResourceAsStream(resource);
        try (InputStream input = Objects.requireNonNull(opened, resource)) {
            return input.readAllBytes();
        }
    }

    /**
     * Counts non-empty records under the reader's LF and terminal-CR framing rules.
     *
     * @param text decoded input text
     * @return non-empty physical record count
     */
    private static int nonEmptyLineCount(@NotNull final String text) {
        int count = 0;
        int start = 0;
        for (int index = 0; index < text.length(); index++) {
            if (text.charAt(index) == '\n') {
                count += isNonEmptyRecord(text, start, index) ? 1 : 0;
                start = index + 1;
            }
        }
        if (start < text.length()) {
            count += isNonEmptyRecord(text, start, text.length()) ? 1 : 0;
        }
        return count;
    }

    /**
     * Reports whether one physical record remains non-empty after a terminal CR is stripped.
     *
     * @param text complete input
     * @param start inclusive record start
     * @param end exclusive record end before LF or end of input
     * @return whether content remains
     */
    private static boolean isNonEmptyRecord(@NotNull final String text,
            final int start,
            final int end) {
        final int strippedEnd = end > start && text.charAt(end - 1) == '\r' ? end - 1 : end;
        return strippedEnd > start;
    }

    /**
     * Counts physical LF delimiters in writer output.
     *
     * @param text writer output
     * @return LF count
     */
    private static int countLf(@NotNull final String text) {
        int count = 0;
        for (int index = 0; index < text.length(); index++) {
            if (text.charAt(index) == '\n') {
                count++;
            }
        }
        return count;
    }

    /**
     * Groups the source lineage used by byte-directed round-trip models.
     *
     * @param sources complete source map
     * @param root editable root unit
     * @param included editable included unit
     * @param expanded synthetic expansion unit
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record RoundTripFixture(@NotNull SourceMap sources,
            @NotNull SourceUnit root,
            @NotNull SourceUnit included,
            @NotNull SourceUnit expanded) {
    }

    /**
     * Groups generated diagnostics with their model-shape choices and source map.
     *
     * @param fixture source lineage
     * @param diagnostics generated diagnostics in stream order
     * @param shapes selected shape constants in diagnostic order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record GeneratedCase(@NotNull RoundTripFixture fixture,
            @NotNull List<Diagnostic> diagnostics,
            @NotNull List<Integer> shapes) {
    }
}
