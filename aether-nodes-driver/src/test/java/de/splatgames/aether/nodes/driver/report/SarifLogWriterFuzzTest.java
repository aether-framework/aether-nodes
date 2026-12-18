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
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticTag;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.TraceFrame;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringWriter;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes deterministic SARIF serialization with bounded byte-directed diagnostic models.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SarifLogWriterFuzzTest {

    /**
     * Maximum diagnostics generated from one input.
     */
    private static final int MAX_DIAGNOSTICS = 4;

    /**
     * Locationless model shape.
     */
    private static final int LOCATIONLESS = 0;

    /**
     * Root-anchored model shape.
     */
    private static final int ROOT = 1;

    /**
     * Expansion-anchored model shape.
     */
    private static final int EXPANDED = 2;

    /**
     * Coded structured expansion model shape.
     */
    private static final int STRUCTURED = 3;

    @FuzzTest
    void write(@NotNull final byte @NotNull [] data) {
        assertDeterministic(generate(data));
    }

    @Test
    @DisplayName("committed SARIF seeds reach locationless expansion structured and option shapes")
    void committedSeedsReachIntendedShapes() throws IOException {
        final GeneratedCase locationless = generate(readSeed("locationless"));
        final GeneratedCase expanded = generate(readSeed("expanded"));
        final GeneratedCase structured = generate(readSeed("structured"));
        final GeneratedCase options = generate(readSeed("options"));

        assertDeterministic(locationless);
        assertDeterministic(expanded);
        assertDeterministic(structured);
        assertDeterministic(options);

        final String expandedText = serialize(expanded);
        final String structuredText = serialize(structured);
        assertAll(
                () -> assertThat(locationless.shapes()).containsExactly(LOCATIONLESS),
                () -> assertThat(serialize(locationless)).doesNotContain("\"locations\""),
                () -> assertThat(expanded.shapes()).containsExactly(EXPANDED),
                () -> assertThat(expandedText).contains("\"relatedLocations\""),
                () -> assertThat(structured.shapes()).containsExactly(STRUCTURED),
                () -> assertThat(structuredText).contains(
                        "\"extensions\"", "\"fixes\"", "\"stacks\"", "\"tags\""),
                () -> assertThat(options.options().snippets()).isTrue(),
                () -> assertThat(options.options().markdownMessages()).isTrue(),
                () -> assertThat(options.options().fingerprints()).isTrue(),
                () -> assertThat(options.options().prettyPrint()).isTrue());
    }

    /**
     * Applies parse, structure and byte-determinism oracles.
     *
     * @param generated generated model and options
     */
    private static void assertDeterministic(@NotNull final GeneratedCase generated) {
        final String first = serialize(generated);
        final String second = serialize(generated);

        assertAll(
                () -> assertThat(Json.read(first).isSuccess()).isTrue(),
                () -> assertThat(SarifStructure.errors(first)).isEmpty(),
                () -> assertThat(second).isEqualTo(first));
    }

    /**
     * Serializes one generated case.
     *
     * @param generated generated model and options
     * @return complete SARIF log
     */
    @NotNull
    private static String serialize(@NotNull final GeneratedCase generated) {
        final StringWriter out = new StringWriter();
        try (SarifLogWriter writer = SarifLogWriter.create(
                out,
                generated.fixture().sources(),
                new ToolDescriptor("fuzz-tool", "1", URI.create("https://example.test/fuzz")),
                generated.options())) {
            for (final Diagnostic diagnostic : generated.diagnostics()) {
                writer.accept(diagnostic);
            }
        }
        return out.toString();
    }

    /**
     * Generates bounded output options and diagnostics over fixed provenance.
     *
     * @param data raw model choices
     * @return generated case
     */
    @NotNull
    private static GeneratedCase generate(@NotNull final byte @NotNull [] data) {
        final FuzzBytes bytes = new FuzzBytes(data);
        final SarifOptions options = SarifOptions.builder()
                .snippets(bytes.nextBoolean())
                .markdownMessages(bytes.nextBoolean())
                .fingerprints(bytes.nextBoolean())
                .prettyPrint(bytes.nextBoolean())
                .build();
        final FuzzFixture fixture = fixture();
        final int count = 1 + bytes.nextInt(MAX_DIAGNOSTICS);
        final List<Diagnostic> diagnostics = new ArrayList<>(count);
        final List<Integer> shapes = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            final int shape = bytes.nextInt(STRUCTURED + 1);
            shapes.add(shape);
            diagnostics.add(diagnostic(bytes, fixture, shape));
        }
        return new GeneratedCase(fixture, options, List.copyOf(diagnostics), List.copyOf(shapes));
    }

    /**
     * Generates one bounded diagnostic shape.
     *
     * @param bytes remaining model choices
     * @param fixture fixed source lineage
     * @param shape selected shape constant
     * @return generated diagnostic
     */
    @NotNull
    private static Diagnostic diagnostic(@NotNull final FuzzBytes bytes,
            @NotNull final FuzzFixture fixture,
            final int shape) {
        final Severity severity = Severity.values()[bytes.nextInt(Severity.values().length)];
        final Message message = Message.text("fuzz " + bytes.nextAscii(24));
        if (shape == LOCATIONLESS) {
            return Diagnostic.builder(severity, message).build();
        }
        final SourceUnit anchorUnit = shape == ROOT ? fixture.root() : fixture.expanded();
        final Span anchor = span(bytes, anchorUnit);
        if (shape != STRUCTURED) {
            return Diagnostic.builder(severity, message).label(Label.primary(anchor)).build();
        }
        final Span rootSpan = span(bytes, fixture.root());
        final Span includeSpan = span(bytes, fixture.included());
        return Diagnostic.builder(ReportCodes.UNKNOWN_CODE, message)
                .label(Label.primary(anchor))
                .label(Label.secondary(rootSpan, "root context"))
                .child(Note.of(NoteKind.HELP, Message.text("included context"),
                        List.of(Label.secondary(includeSpan, "included here"))))
                .suggest(Suggestion.replace(anchor, "replacement " + bytes.nextAscii(12), "replace expansion"))
                .trace(new TraceFrame(Message.text("entered root"), rootSpan))
                .tag(DiagnosticTag.DEPRECATED)
                .payload("payload " + bytes.nextAscii(12))
                .build();
    }

    /**
     * Chooses a valid span inside one unit.
     *
     * @param bytes remaining choices
     * @param unit source unit
     * @return valid span
     */
    @NotNull
    private static Span span(@NotNull final FuzzBytes bytes, @NotNull final SourceUnit unit) {
        final int start = bytes.nextInt(unit.length() + 1);
        final int end = start + bytes.nextInt(unit.length() - start + 1);
        return unit.span(start, end);
    }

    /**
     * Creates root, include and expansion units.
     *
     * @return fixed source lineage
     */
    @NotNull
    private static FuzzFixture fixture() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("root.mc", "#include \"net.mc\"\nroot value\n"));
        final SourceUnit included = sources.addIncluded(
                root.span(0, 17), SourceText.of("net.mc", "F(argument)\nsecond\n"), ResourceId.virtual("net.mc"));
        final SourceUnit expanded = sources.beginExpansion(
                        included.span(0, 11), "F", ExpansionKind.FUNCTION_MACRO)
                .appendCopied(included.span(2, 10), SegmentRole.ARGUMENT)
                .finish();
        return new FuzzFixture(sources, root, included, expanded);
    }

    /**
     * Reads one committed writer seed.
     *
     * @param name seed file name
     * @return raw bytes
     * @throws IOException if the resource cannot be read
     */
    private static byte @NotNull [] readSeed(@NotNull final String name) throws IOException {
        final String resource = "SarifLogWriterFuzzTestInputs/write/" + name;
        final InputStream opened = SarifLogWriterFuzzTest.class.getResourceAsStream(resource);
        try (InputStream input = Objects.requireNonNull(opened, resource)) {
            return input.readAllBytes();
        }
    }

    /**
     * Groups fixed source units.
     *
     * @param sources complete source map
     * @param root root source
     * @param included included source
     * @param expanded expansion output
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record FuzzFixture(@NotNull SourceMap sources,
            @NotNull SourceUnit root,
            @NotNull SourceUnit included,
            @NotNull SourceUnit expanded) {
    }

    /**
     * Groups generated source, options, diagnostics and shape choices.
     *
     * @param fixture fixed source lineage
     * @param options generated output options
     * @param diagnostics generated diagnostics
     * @param shapes selected shape constants
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record GeneratedCase(@NotNull FuzzFixture fixture,
            @NotNull SarifOptions options,
            @NotNull List<Diagnostic> diagnostics,
            @NotNull List<Integer> shapes) {
    }
}
