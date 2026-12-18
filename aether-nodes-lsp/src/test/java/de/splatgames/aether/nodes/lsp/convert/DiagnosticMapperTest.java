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
package de.splatgames.aether.nodes.lsp.convert;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticTag;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.ide.diagnostics.RelatedLocation;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.ClientCapabilities;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspDiagnostic;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies diagnostic mapping, include mirroring and publication preparation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiagnosticMapperTest {

    /**
     * First fixture file.
     */
    @NotNull
    private static final FileId FILE_0 = new FileId(0);

    /**
     * Second fixture file.
     */
    @NotNull
    private static final FileId FILE_1 = new FileId(1);

    /**
     * Third fixture file.
     */
    @NotNull
    private static final FileId FILE_2 = new FileId(2);

    /**
     * Stable fixture URI map.
     */
    @NotNull
    private static final Map<FileId, String> URIS = Map.of(
            FILE_0, "file:///ws/a.tiny",
            FILE_1, "file:///ws/b.tiny",
            FILE_2, "file:///ws/c.tiny");

    @Test
    @DisplayName("maps every framework severity and prefixes bug headlines")
    void mapsSeverityAndBugHeadline() {
        final DiagnosticMapper mapper = DiagnosticMapper.of(ClientCapabilities.empty(), "tiny");
        final List<Severity> severities = List.of(
                Severity.HINT, Severity.INFO, Severity.WARNING, Severity.ERROR, Severity.BUG);
        final List<Integer> expected = List.of(4, 3, 2, 1, 1);
        final Map<FileId, PositionConverter> positions = positions(Map.of(FILE_0, "x"));

        for (int index = 0; index < severities.size(); index++) {
            final Diagnostic original = Diagnostic.builder(severities.get(index), Message.text("problem")).build();
            final LspDiagnostic mapped = mapper.map(fileDiagnostic(FILE_0, TextRange.of(0, 1), original),
                    URIS::get, positions::get);
            assertThat(mapped.severity()).as(severities.get(index).name()).isEqualTo(expected.get(index));
            assertThat(mapped.message()).as(severities.get(index).name())
                    .isEqualTo(severities.get(index) == Severity.BUG ? "internal error: problem" : "problem");
        }
    }

    @Test
    @DisplayName("uses the code space source and gates code-description links")
    void mapsCodesAndSources() {
        final Diagnostic coded = Diagnostic.builder(MiniCode.WARNING, Message.text("coded")).build();
        final Diagnostic uncoded = Diagnostic.builder(Severity.WARNING, Message.text("uncoded")).build();
        final Map<FileId, PositionConverter> positions = positions(Map.of(FILE_0, "x"));

        final LspDiagnostic enabled = DiagnosticMapper.of(capabilities("""
                {"textDocument":{"publishDiagnostics":{"codeDescriptionSupport":true}}}
                """), "tiny").map(fileDiagnostic(FILE_0, TextRange.of(0, 1), coded), URIS::get, positions::get);
        final LspDiagnostic disabled = DiagnosticMapper.of(ClientCapabilities.empty(), "tiny")
                .map(fileDiagnostic(FILE_0, TextRange.of(0, 1), coded), URIS::get, positions::get);
        final LspDiagnostic plain = DiagnosticMapper.of(ClientCapabilities.empty(), "tiny")
                .map(fileDiagnostic(FILE_0, TextRange.of(0, 1), uncoded), URIS::get, positions::get);

        assertAll(
                () -> assertThat(enabled.code()).isEqualTo("MI0001"),
                () -> assertThat(enabled.codeDescriptionHref())
                        .isEqualTo("https://example.com/codes/MI0001"),
                () -> assertThat(enabled.source()).isEqualTo("Mini"),
                () -> assertThat(disabled.codeDescriptionHref()).isNull(),
                () -> assertThat(plain.code()).isNull(),
                () -> assertThat(plain.source()).isEqualTo("tiny"));
    }

    @Test
    @DisplayName("uses UTF-16 columns, clamps stale ranges and falls back when positions are unavailable")
    void mapsPrimaryRanges() {
        final DiagnosticMapper mapper = DiagnosticMapper.of(ClientCapabilities.empty(), "tiny");
        final Diagnostic original = Diagnostic.builder(Severity.WARNING, Message.text("problem")).build();
        final Map<FileId, PositionConverter> positions = positions(Map.of(FILE_0, "a😀b"));

        final LspDiagnostic astral = mapper.map(
                fileDiagnostic(FILE_0, TextRange.of(3, 4), original), URIS::get, positions::get);
        final LspDiagnostic clamped = mapper.map(
                fileDiagnostic(FILE_0, TextRange.of(2, 99), original), URIS::get, positions::get);
        final LspDiagnostic missing = mapper.map(
                fileDiagnostic(FILE_1, TextRange.of(2, 99), original), URIS::get, positions::get);

        assertAll(
                () -> assertThat(astral.range()).isEqualTo(range(0, 3, 0, 4)),
                () -> assertThat(clamped.range()).isEqualTo(range(0, 2, 0, 4)),
                () -> assertThat(missing.range()).isEqualTo(range(0, 0, 0, 0)));
    }

    @Test
    @DisplayName("maps notes, supported tags and deterministic private data")
    void mapsNotesTagsAndData() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("fixture", "x"));
        final Note located = Note.of(NoteKind.NOTE, Message.text("located"),
                List.of(Label.secondary(unit.span(0, 1), "location")));
        final Diagnostic original = Diagnostic.builder(Severity.WARNING, Message.text("problem"))
                .child(Note.note("context"))
                .child(Note.help("repair"))
                .child(located)
                .tag(DiagnosticTag.DEPRECATED)
                .tag(DiagnosticTag.UNNECESSARY)
                .payload("payload")
                .build();
        final DiagnosticMapper mapper = DiagnosticMapper.of(capabilities("""
                {"textDocument":{"publishDiagnostics":{"tagSupport":{"valueSet":[2,99,1]}}}}
                """), "tiny");
        final Map<FileId, PositionConverter> positions = positions(Map.of(FILE_0, "x"));

        final LspDiagnostic withoutKey = mapper.map(
                fileDiagnostic(FILE_0, TextRange.of(0, 1), original), URIS::get, positions::get);
        final LspDiagnostic withKey = mapper.map(
                fileDiagnostic(FILE_0, TextRange.of(0, 1), original), 7, 3, URIS::get, positions::get);

        assertAll(
                () -> assertThat(withoutKey.message()).isEqualTo("problem\nnote: context\nhelp: repair"),
                () -> assertThat(withoutKey.tags()).containsExactly(1, 2),
                () -> assertThat(withoutKey.data().toString()).isEqualTo("{\"an\":1,\"payload\":\"payload\"}"),
                () -> assertThat(withKey.data().toString())
                        .isEqualTo("{\"an\":1,\"key\":\"7/3\",\"payload\":\"payload\"}"));
    }

    @Test
    @DisplayName("keeps only diagnostic tags listed by the client value set")
    void filtersTags() {
        final Diagnostic original = Diagnostic.builder(Severity.WARNING, Message.text("problem"))
                .tag(DiagnosticTag.UNNECESSARY)
                .tag(DiagnosticTag.DEPRECATED)
                .build();
        final FileDiagnostic diagnostic = fileDiagnostic(FILE_0, TextRange.of(0, 1), original);
        final Map<FileId, PositionConverter> positions = positions(Map.of(FILE_0, "x"));

        final LspDiagnostic onlyDeprecated = DiagnosticMapper.of(capabilities("""
                {"textDocument":{"publishDiagnostics":{"tagSupport":{"valueSet":[2]}}}}
                """), "tiny").map(diagnostic, URIS::get, positions::get);
        final LspDiagnostic emptySet = DiagnosticMapper.of(capabilities("""
                {"textDocument":{"publishDiagnostics":{"tagSupport":{"valueSet":[]}}}}
                """), "tiny").map(diagnostic, URIS::get, positions::get);
        final LspDiagnostic emptyObject = DiagnosticMapper.of(capabilities("""
                {"textDocument":{"publishDiagnostics":{"tagSupport":{}}}}
                """), "tiny").map(diagnostic, URIS::get, positions::get);

        assertThat(onlyDeprecated.tags()).containsExactly(2);
        assertThat(emptySet.tags()).isEmpty();
        assertThat(emptyObject.tags()).isEmpty();
    }

    @Test
    @DisplayName("emits related information when supported and preserves include-chain order")
    void mapsRelatedInformation() {
        final Diagnostic original = Diagnostic.builder(Severity.WARNING, Message.text("problem")).build();
        final List<RelatedLocation> related = List.of(
                new RelatedLocation(new FileRange(FILE_1, TextRange.of(3, 4)), "secondary"),
                new RelatedLocation(new FileRange(FILE_2, TextRange.of(0, 1)), "dropped"));
        final FileDiagnostic diagnostic = new FileDiagnostic(FILE_0, TextRange.of(0, 1), original, related,
                List.of(new FileRange(FILE_1, TextRange.of(1, 2))));
        final DiagnosticMapper mapper = DiagnosticMapper.of(capabilities("""
                {"textDocument":{"publishDiagnostics":{"relatedInformation":true}}}
                """), "tiny");
        final Map<FileId, PositionConverter> positions = positions(Map.of(
                FILE_0, "x", FILE_1, "a😀b"));

        final LspDiagnostic mapped = mapper.map(diagnostic, URIS::get, positions::get);

        assertThat(mapped.relatedInformation()).hasSize(2);
        assertThat(mapped.relatedInformation()).extracting(item -> item.message())
                .containsExactly("secondary", "in file included from here");
        assertThat(mapped.relatedInformation().getFirst().location().uri()).isEqualTo("file:///ws/b.tiny");
        assertThat(mapped.relatedInformation().getFirst().location().range()).isEqualTo(range(0, 3, 0, 4));
    }

    @Test
    @DisplayName("appends related locations with one-based code-point positions when unsupported")
    void appendsRelatedInformation() {
        final Diagnostic original = Diagnostic.builder(Severity.WARNING, Message.text("problem")).build();
        final FileDiagnostic diagnostic = new FileDiagnostic(FILE_0, TextRange.of(0, 1), original,
                List.of(new RelatedLocation(new FileRange(FILE_1, TextRange.of(3, 4)), "secondary"),
                        new RelatedLocation(new FileRange(FILE_2, TextRange.of(0, 1)), "dropped")),
                List.of(new FileRange(FILE_1, TextRange.of(0, 1))));
        final Map<FileId, PositionConverter> positions = positions(Map.of(
                FILE_0, "x", FILE_1, "a😀b"));

        final LspDiagnostic mapped = DiagnosticMapper.of(ClientCapabilities.empty(), "tiny")
                .map(diagnostic, URIS::get, positions::get);

        assertThat(mapped.relatedInformation()).isEmpty();
        assertThat(mapped.message()).isEqualTo("""
                problem
                file:///ws/b.tiny:1:3: secondary
                file:///ws/b.tiny:1:1: in file included from here""");
    }

    @Test
    @DisplayName("encodes a complete mapped diagnostic in protocol member order")
    void encodesProtocolLiteral() {
        final Diagnostic original = Diagnostic.builder(MiniCode.WARNING, Message.text("coded"))
                .tag(DiagnosticTag.DEPRECATED)
                .build();
        final DiagnosticMapper mapper = DiagnosticMapper.of(capabilities("""
                {"textDocument":{"publishDiagnostics":{"codeDescriptionSupport":true,
                "tagSupport":{"valueSet":[2]}}}}
                """), "tiny");

        final Map<FileId, PositionConverter> positions = positions(Map.of(FILE_0, "x"));
        final LspDiagnostic mapped = mapper.map(fileDiagnostic(FILE_0, TextRange.of(0, 1), original),
                7, 3, URIS::get, positions::get);

        assertThat(Json.write(LspDiagnostic.CODEC.encode(mapped))).isEqualTo(
                "{\"range\":{\"start\":{\"line\":0,\"character\":0},"
                        + "\"end\":{\"line\":0,\"character\":1}},\"severity\":2,\"code\":\"MI0001\","
                        + "\"codeDescription\":{\"href\":\"https://example.com/codes/MI0001\"},"
                        + "\"source\":\"Mini\",\"message\":\"coded\",\"tags\":[2],"
                        + "\"data\":{\"an\":1,\"key\":\"7/3\"}}");
    }

    @Test
    @DisplayName("validates mapper construction and mapping arguments")
    void validatesArguments() {
        final DiagnosticMapper mapper = DiagnosticMapper.of(ClientCapabilities.empty(), "tiny");
        final FileDiagnostic diagnostic = fileDiagnostic(FILE_0, TextRange.of(0, 0),
                Diagnostic.builder(Severity.INFO, Message.text("x")).build());
        final Map<FileId, PositionConverter> positions = positions(Map.of(FILE_0, ""));

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> DiagnosticMapper.of(null, "tiny"))
                        .withMessage("client"),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> DiagnosticMapper.of(ClientCapabilities.empty(), null)).withMessage("source"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> DiagnosticMapper.of(ClientCapabilities.empty(), " \t"))
                        .withMessage("source must not be blank"),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> mapper.map(null, URIS::get, positions::get)).withMessage("diagnostic"),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> mapper.map(diagnostic, null, positions::get)).withMessage("uris"),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> mapper.map(diagnostic, URIS::get, null)).withMessage("positions"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> mapper.map(diagnostic, -1, 0, URIS::get, positions::get))
                        .withMessage("generation must not be negative: -1"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> mapper.map(diagnostic, 0, -1, URIS::get, positions::get))
                        .withMessage("index must not be negative: -1"),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> mapper.map(diagnostic, ignored -> null, positions::get))
                        .withMessage("uris returned null for file 0"));
    }

    @Test
    @DisplayName("groups mapped diagnostics by target in first-appearance order with indexed keys")
    void groupsMappedDiagnostics() {
        final Diagnostic one = Diagnostic.builder(Severity.WARNING, Message.text("one")).build();
        final Diagnostic two = Diagnostic.builder(Severity.ERROR, Message.text("two")).build();
        final DiagnosticMapper mapper = DiagnosticMapper.of(ClientCapabilities.empty(), "tiny");
        final Map<FileId, PositionConverter> positions = positions(Map.of(FILE_0, "x", FILE_1, "x"));

        final Map<FileId, List<LspDiagnostic>> grouped = mapper.mapAll(List.of(
                        fileDiagnostic(FILE_1, TextRange.of(0, 1), one),
                        fileDiagnostic(FILE_0, TextRange.of(0, 1), two)),
                5, false, URIS::get, positions::get);

        assertThat(grouped.keySet()).containsExactly(FILE_1, FILE_0);
        assertThat(grouped.get(FILE_1).getFirst().data().toString()).isEqualTo("{\"an\":1,\"key\":\"5/0\"}");
        assertThat(grouped.get(FILE_0).getFirst().data().toString()).isEqualTo("{\"an\":1,\"key\":\"5/1\"}");
        assertThatThrownBy(grouped::clear).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> grouped.get(FILE_0).clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("mirrors nested include errors at each directive and caps related errors at ten")
    void mirrorsNestedIncludeErrors() {
        final DiagnosticMapper mapper = DiagnosticMapper.of(capabilities("""
                {"textDocument":{"publishDiagnostics":{"relatedInformation":true}}}
                """), "tiny");
        final FileRange inB = new FileRange(FILE_1, TextRange.of(1, 2));
        final FileRange inRoot = new FileRange(FILE_0, TextRange.of(2, 3));
        final ArrayList<FileDiagnostic> errors = new ArrayList<>();
        for (int index = 0; index < 11; index++) {
            final Diagnostic error = Diagnostic.builder(Severity.ERROR, Message.text("error " + index)).build();
            errors.add(new FileDiagnostic(FILE_2, TextRange.of(0, 1), error, List.of(), List.of(inB, inRoot)));
        }
        final Map<FileId, PositionConverter> positions = positions(Map.of(
                FILE_0, "abc", FILE_1, "abc", FILE_2, "x"));

        final Map<FileId, List<LspDiagnostic>> grouped = mapper.mapAll(
                errors, 2, true, URIS::get, positions::get);

        final LspDiagnostic bMirror = grouped.get(FILE_1).getFirst();
        final LspDiagnostic rootMirror = grouped.get(FILE_0).getFirst();
        assertAll(
                () -> assertThat(bMirror.code()).isEqualTo("AN0991"),
                () -> assertThat(bMirror.message()).isEqualTo("included file file:///ws/c.tiny has 11 errors"),
                () -> assertThat(bMirror.relatedInformation()).hasSize(10),
                () -> assertThat(rootMirror.message()).isEqualTo("included file file:///ws/b.tiny has 11 errors"),
                () -> assertThat(rootMirror.relatedInformation()).hasSize(10),
                () -> assertThat(grouped.get(FILE_2)).hasSize(11));
    }

    @Test
    @DisplayName("does not mirror when disabled and drops directives without positions")
    void gatesIncludeMirroring() {
        final Diagnostic error = Diagnostic.builder(Severity.ERROR, Message.text("error")).build();
        final FileDiagnostic diagnostic = new FileDiagnostic(FILE_1, TextRange.of(0, 1), error, List.of(),
                List.of(new FileRange(FILE_0, TextRange.of(0, 1))));
        final DiagnosticMapper mapper = DiagnosticMapper.of(ClientCapabilities.empty(), "tiny");
        final Map<FileId, PositionConverter> positions = positions(Map.of(FILE_1, "x"));

        final Map<FileId, List<LspDiagnostic>> disabled = mapper.mapAll(
                List.of(diagnostic), 0, false, URIS::get, positions::get);
        final Map<FileId, List<LspDiagnostic>> unavailable = mapper.mapAll(
                List.of(diagnostic), 0, true, URIS::get, positions::get);

        assertThat(disabled).containsOnlyKeys(FILE_1);
        assertThat(unavailable).containsOnlyKeys(FILE_1);
    }

    @Test
    @DisplayName("deduplicates while ignoring data and keeps the first diagnostic")
    void deduplicatesForPublication() {
        final DiagnosticMapper mapper = DiagnosticMapper.of(ClientCapabilities.empty(), "tiny");
        final LspDiagnostic first = lsp(range(0, 0, 0, 1), 2, "W1", "same", "first");
        final LspDiagnostic duplicate = lsp(range(0, 0, 0, 1), 2, "W1", "same", "second");

        final List<LspDiagnostic> result = mapper.forPublication(List.of(first, duplicate), 10);

        assertThat(result).containsExactly(first);
    }

    @Test
    @DisplayName("keeps higher severities under the limit and reports the omitted count")
    void limitsForPublication() {
        final DiagnosticMapper mapper = DiagnosticMapper.of(ClientCapabilities.empty(), "tiny");
        final List<LspDiagnostic> diagnostics = List.of(
                lsp(range(0, 5, 0, 6), 2, "W3", "warning three", null),
                lsp(range(0, 4, 0, 5), 1, "E3", "error three", null),
                lsp(range(0, 3, 0, 4), 2, "W2", "warning two", null),
                lsp(range(0, 2, 0, 3), 1, "E2", "error two", null),
                lsp(range(0, 1, 0, 2), 2, "W1", "warning one", null),
                lsp(range(0, 0, 0, 1), 1, "E1", "error one", null));

        final List<LspDiagnostic> result = mapper.forPublication(diagnostics, 4);

        assertThat(result).extracting(LspDiagnostic::message).containsExactly(
                "2 more diagnostics not shown in this file (limit 4)",
                "error one", "error two", "error three", "warning three");
        assertThat(result.getFirst().code()).isEqualTo("AN0990");
    }

    @Test
    @DisplayName("uses singular omission wording and emits no marker at the exact limit")
    void handlesPublicationBoundary() {
        final DiagnosticMapper mapper = DiagnosticMapper.of(ClientCapabilities.empty(), "tiny");
        final LspDiagnostic first = lsp(range(0, 1, 0, 2), 1, "E1", "one", null);
        final LspDiagnostic second = lsp(range(0, 2, 0, 3), 2, "W1", "two", null);

        assertThat(mapper.forPublication(List.of(first), 1)).containsExactly(first);
        assertThat(mapper.forPublication(List.of(first, second), 1)).extracting(LspDiagnostic::message)
                .containsExactly("1 more diagnostic not shown in this file (limit 1)", "one");
    }

    @Test
    @DisplayName("reports one hundred omissions for six hundred diagnostics and a five hundred limit")
    void handlesDefaultScaleLimit() {
        final DiagnosticMapper mapper = DiagnosticMapper.of(ClientCapabilities.empty(), "tiny");
        final ArrayList<LspDiagnostic> diagnostics = new ArrayList<>();
        for (int index = 0; index < 600; index++) {
            final int severity = index < 300 ? 2 : 1;
            diagnostics.add(lsp(range(index / 100, index % 100, index / 100, index % 100 + 1),
                    severity, "C" + index, "message " + index, null));
        }

        final List<LspDiagnostic> result = mapper.forPublication(diagnostics, 500);

        assertThat(result).hasSize(501);
        assertThat(result.getFirst().message())
                .isEqualTo("100 more diagnostics not shown in this file (limit 500)");
        assertThat(result.subList(1, result.size())).filteredOn(value -> value.severity() == 1).hasSize(300);
    }

    @Test
    @DisplayName("validates list mapping and publication bounds")
    void validatesListOperations() {
        final DiagnosticMapper mapper = DiagnosticMapper.of(ClientCapabilities.empty(), "tiny");
        final List<FileDiagnostic> withNull = new ArrayList<>();
        withNull.add(null);
        final List<LspDiagnostic> lspWithNull = new ArrayList<>();
        lspWithNull.add(null);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(
                        () -> mapper.mapAll(null, 0, false, URIS::get, ignored -> null))
                        .withMessage("diagnostics"),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> mapper.mapAll(withNull, 0, false, URIS::get, ignored -> null))
                        .withMessage("diagnostics[0]"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> mapper.mapAll(List.of(), -1, false, URIS::get, ignored -> null))
                        .withMessage("generation must not be negative: -1"),
                () -> assertThatNullPointerException().isThrownBy(() -> mapper.forPublication(null, 1))
                        .withMessage("diagnostics"),
                () -> assertThatNullPointerException().isThrownBy(() -> mapper.forPublication(lspWithNull, 1))
                        .withMessage("diagnostics[0]"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> mapper.forPublication(List.of(), 0)).withMessage("limit must be in [1, 1000000]: 0"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> mapper.forPublication(List.of(), 1_000_001))
                        .withMessage("limit must be in [1, 1000000]: 1000001"));
    }

    @Test
    @DisplayName("sorts publications by location, severity, null-first code and message")
    void sortsForPublication() {
        final DiagnosticMapper mapper = DiagnosticMapper.of(ClientCapabilities.empty(), "tiny");
        final List<LspDiagnostic> diagnostics = List.of(
                lsp(range(1, 0, 1, 1), 1, "A", "later", null),
                lsp(range(0, 0, 0, 1), 2, "B", "warning", null),
                lsp(range(0, 0, 0, 1), 1, "A", "zeta", null),
                lsp(range(0, 0, 0, 1), 1, null, "alpha", null),
                lsp(range(0, 0, 0, 1), null, null, "none", null));

        assertThat(mapper.forPublication(diagnostics, 10)).extracting(LspDiagnostic::message)
                .containsExactly("alpha", "zeta", "warning", "none", "later");
    }

    @Test
    @DisplayName("bounds the configured source in the mapper description")
    void boundsToString() {
        final DiagnosticMapper mapper = DiagnosticMapper.of(ClientCapabilities.empty(), "x".repeat(1_000_000));

        assertThat(mapper.toString()).startsWith("DiagnosticMapper[source=").endsWith(
                ", relatedInformation=false, tags=[], codeDescription=false]").hasSizeLessThan(220);
    }

    /**
     * Creates one file diagnostic without related or include provenance.
     *
     * @param file target file
     * @param range target range
     * @param diagnostic original diagnostic
     * @return mapped fixture value
     */
    @NotNull
    private static FileDiagnostic fileDiagnostic(@NotNull final FileId file, @NotNull final TextRange range,
                                                 @NotNull final Diagnostic diagnostic) {
        return new FileDiagnostic(file, range, diagnostic, List.of());
    }

    /**
     * Creates converters from literal file texts while preserving caller map order.
     *
     * @param texts file-to-text map
     * @return immutable converter map
     */
    @NotNull
    private static Map<FileId, PositionConverter> positions(@NotNull final Map<FileId, String> texts) {
        final LinkedHashMap<FileId, PositionConverter> result = new LinkedHashMap<>();
        for (final Map.Entry<FileId, String> entry : texts.entrySet()) {
            result.put(entry.getKey(), PositionConverter.of(SourceText.of(URIS.get(entry.getKey()), entry.getValue())));
        }
        return Map.copyOf(result);
    }

    /**
     * Creates an LSP range fixture.
     *
     * @param startLine start line
     * @param startCharacter start UTF-16 character
     * @param endLine end line
     * @param endCharacter end UTF-16 character
     * @return range value
     */
    @NotNull
    private static LspRange range(final int startLine, final int startCharacter,
                                  final int endLine, final int endCharacter) {
        return new LspRange(
                new LspPosition(startLine, startCharacter), new LspPosition(endLine, endCharacter));
    }

    /**
     * Creates an LSP diagnostic fixture for publication tests.
     *
     * @param range range
     * @param severity optional severity
     * @param code optional code
     * @param message message
     * @param key optional data key
     * @return diagnostic value
     */
    @NotNull
    private static LspDiagnostic lsp(@NotNull final LspRange range, @Nullable final Integer severity,
                                     @Nullable final String code, @NotNull final String message,
                                     @Nullable final String key) {
        final JsonObject data = key == null ? null : JsonObject.builder().put("key", key).build();
        return new LspDiagnostic(range, severity, code, null, "test", message, List.of(), List.of(), data);
    }

    /**
     * Parses one client-capability object.
     *
     * @param json object JSON
     * @return capability view
     */
    @NotNull
    private static ClientCapabilities capabilities(@NotNull final String json) {
        return ClientCapabilities.of(JsonFields.requireObject(Json.parse(json)));
    }

    /**
     * Minimal custom code space with a documentation base.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum MiniCode implements DiagnosticCode {

        /**
         * Fixture warning code.
         */
        WARNING;

        /**
         * Immutable custom code space.
         */
        @NotNull
        private static final CodeSpace SPACE = CodeSpace.numeric("MI")
                .displayName("Mini")
                .documentationBase(URI.create("https://example.com/codes/"))
                .range(1, 1, "test")
                .build();

        /**
         * Reusable message template.
         */
        @NotNull
        private static final MessageTemplate TEMPLATE = MessageTemplate.of("coded warning");

        /**
         * Returns the fixture id.
         *
         * @return {@code MI0001}
         */
        @NotNull
        @Override
        public String id() {
            return "MI0001";
        }

        /**
         * Returns the fixture code space.
         *
         * @return custom numeric space
         */
        @NotNull
        @Override
        public CodeSpace space() {
            return SPACE;
        }

        /**
         * Returns warning severity.
         *
         * @return {@link Severity#WARNING}
         */
        @NotNull
        @Override
        public Severity defaultSeverity() {
            return Severity.WARNING;
        }

        /**
         * Returns the fixture summary.
         *
         * @return lower-case summary
         */
        @NotNull
        @Override
        public String summary() {
            return "coded warning";
        }

        /**
         * Returns the fixture template.
         *
         * @return reusable template
         */
        @NotNull
        @Override
        public MessageTemplate template() {
            return TEMPLATE;
        }
    }
}
