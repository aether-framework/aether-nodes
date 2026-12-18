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

package de.splatgames.aether.nodes.driver.build.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.code.CodeRegistry;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.driver.DriverCodes;
import de.splatgames.aether.nodes.driver.input.ScannedUnit;
import de.splatgames.aether.nodes.driver.input.SourceRoot;
import de.splatgames.aether.nodes.driver.input.UnitId;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies diagnostics cache framing, exact trial replay, source restoration, and corruption handling.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiagnosticsBlobTest {

    /**
     * Registry containing the driver diagnostic declarations used by the fixtures.
     */
    @NotNull
    private static final CodeRegistry CODES = CodeRegistry.builder()
            .addAll(List.of(DriverCodes.values()))
            .build();

    @Test
    @DisplayName("writes and replays the canonical empty blob")
    void writesEmptyGolden(@NotNull @TempDir final Path directory) {
        final SourceMap sources = SourceMap.create();
        final RecordingResolver resolver = resolver(directory);

        final byte[] blob = DiagnosticsBlob.write(
                DiagnosticList.empty(), sources, Map.of(), resolver, CODES, Cancellation.NONE);
        final DiagnosticsBlob.Replay replay = DiagnosticsBlob.replay(
                blob, SourceMap.create(), Map.of(), resolver, CODES, Cancellation.NONE);

        assertAll(
                () -> assertThat(blob).asString(StandardCharsets.UTF_8).isEqualTo(
                        "{\"type\":\"cache-units\",\"version\":1,\"units\":[]}\n"),
                () -> assertThat(replay.exact()).isTrue(),
                () -> assertThat(replay.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("restores an included resource and its anchored coded warning")
    void restoresIncludedSource(@NotNull @TempDir final Path directory) throws IOException {
        final Path mainFile = directory.resolve("main.calc");
        final Path includeFile = directory.resolve("included.calc");
        Files.writeString(mainFile, "i");
        Files.writeString(includeFile, "included");
        final UnitId unitId = new UnitId("src", "main.calc");
        final SourceMap original = SourceMap.create();
        final SourceUnit main = original.addRoot(SourceText.of("main.calc", "i"), ResourceId.file(mainFile));
        final RecordingResolver resolver = resolver(directory);
        final LoadResult.Loaded loadedInclude = (LoadResult.Loaded) resolver.load(
                ResourceId.file(includeFile), Cancellation.NONE);
        final SourceUnit included = original.addIncluded(
                main.span(0, 1), loadedInclude.text(), ResourceId.file(includeFile));
        final Diagnostic warning = codedWarning(included);
        final byte[] blob = DiagnosticsBlob.write(
                DiagnosticList.of(List.of(warning)), original, Map.of(main.id(), unitId),
                resolver, CODES, Cancellation.NONE);

        final SourceMap restored = SourceMap.create();
        final SourceUnit restoredMain = restored.addRoot(
                SourceText.of("main.calc", "i"), ResourceId.file(mainFile));
        final LoadedUnit loaded = new LoadedUnit(new ScannedUnit(unitId, mainFile));
        loaded.loaded(restoredMain, TextDigest.of(restoredMain.text(), Cancellation.NONE));
        final DiagnosticsBlob.Replay replay = DiagnosticsBlob.replay(
                blob, restored, Map.of(unitId, loaded), resolver, CODES, Cancellation.NONE);

        assertAll(
                () -> assertThat(blob).asString(StandardCharsets.UTF_8)
                        .contains("\"kind\":\"included\"")
                        .contains("\"kind\":\"unit\"")
                        .endsWith("\n"),
                () -> assertThat(replay.exact()).isTrue(),
                () -> assertThat(replay.diagnostics()).containsExactly(warning),
                () -> assertThat(restored.units()).hasSize(2));
    }

    @Test
    @DisplayName("refuses ad-hoc codes and payloads before cache publication")
    void refusesLossyDiagnostics(@NotNull @TempDir final Path directory) {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main", "x"), null);
        final Diagnostic adHoc = Diagnostic.warning(root.span(), "ad hoc");
        final Diagnostic payload = Diagnostic.builder(
                        DriverCodes.CORRUPT_CACHE_ENTRY,
                        DriverCodes.CORRUPT_CACHE_ENTRY.template().bind(
                                Arg.path("unit", "src:main.calc"), Arg.text("detail", "detail")))
                .payload("not replayable")
                .build();
        final RecordingResolver resolver = resolver(directory);

        assertAll(
                () -> assertThat(DiagnosticsBlob.write(
                        DiagnosticList.of(List.of(adHoc)), sources, Map.of(),
                        resolver, CODES, Cancellation.NONE)).isNull(),
                () -> assertThat(DiagnosticsBlob.write(
                        DiagnosticList.of(List.of(payload)), sources, Map.of(),
                        resolver, CODES, Cancellation.NONE)).isNull());
    }

    @Test
    @DisplayName("degrades malformed UTF-8, tables, and unknown planned units to corruption")
    void rejectsCorruptBlobs(@NotNull @TempDir final Path directory) {
        final RecordingResolver resolver = resolver(directory);
        final DiagnosticsBlob.Replay utf8 = DiagnosticsBlob.replay(
                new byte[]{(byte) 0xC0}, SourceMap.create(), Map.of(), resolver, CODES, Cancellation.NONE);
        final DiagnosticsBlob.Replay table = DiagnosticsBlob.replay(
                "{}\n".getBytes(StandardCharsets.UTF_8), SourceMap.create(), Map.of(),
                resolver, CODES, Cancellation.NONE);
        final byte[] unknown = ("{\"type\":\"cache-units\",\"version\":1,\"units\":["
                + "{\"number\":0,\"kind\":\"unit\",\"unit\":\"src:missing.calc\"}]}\n")
                .getBytes(StandardCharsets.UTF_8);
        final DiagnosticsBlob.Replay unit = DiagnosticsBlob.replay(
                unknown, SourceMap.create(), Map.of(), resolver, CODES, Cancellation.NONE);

        assertAll(
                () -> assertThat(utf8.detail()).isEqualTo("malformed UTF-8"),
                () -> assertThat(table.detail()).isEqualTo("missing or malformed unit table"),
                () -> assertThat(unit.detail()).isEqualTo("unrestorable unit 0"));
    }

    @Test
    @DisplayName("propagates proved cancellation from write and replay")
    void propagatesCancellation(@NotNull @TempDir final Path directory) {
        final CancellationSource source = CancellationSource.create();
        source.cancel();
        final RecordingResolver resolver = resolver(directory);
        final byte[] blob = "{\"type\":\"cache-units\",\"version\":1,\"units\":[]}\n"
                .getBytes(StandardCharsets.UTF_8);

        assertAll(
                () -> assertThatThrownBy(() -> DiagnosticsBlob.write(
                        DiagnosticList.of(List.of(BuildDiagnostics.compilationCancelled())),
                        SourceMap.create(), Map.of(), resolver, CODES, source.token()))
                        .isSameAs(CancelledException.shared()),
                () -> assertThatThrownBy(() -> DiagnosticsBlob.replay(
                        blob, SourceMap.create(), Map.of(), resolver, CODES, source.token()))
                        .isSameAs(CancelledException.shared()));
    }

    /**
     * Creates a coded warning anchored in a source.
     *
     * @param source source to anchor
     * @return warning
     */
    @NotNull
    private static Diagnostic codedWarning(@NotNull final SourceUnit source) {
        return Diagnostic.builder(
                        DriverCodes.CORRUPT_CACHE_ENTRY,
                        DriverCodes.CORRUPT_CACHE_ENTRY.template().bind(
                                Arg.path("unit", "src:main.calc"), Arg.text("detail", "fixture")))
                .label(Label.primary(source.span(0, 1), "included"))
                .build();
    }

    /**
     * Creates a file resolver with one logical source root.
     *
     * @param directory source directory
     * @return recording resolver
     */
    @NotNull
    private static RecordingResolver resolver(@NotNull final Path directory) {
        return new RecordingResolver(
                ResourceResolvers.directory(directory.toAbsolutePath()),
                List.of(new SourceRoot("src", directory, List.of(), List.of())),
                directory.toAbsolutePath(), Map.of(), new InputRecorder());
    }
}
