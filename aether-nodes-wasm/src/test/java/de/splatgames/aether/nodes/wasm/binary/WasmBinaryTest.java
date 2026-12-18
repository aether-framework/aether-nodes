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

package de.splatgames.aether.nodes.wasm.binary;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.emit.sourcemap.SourceMapV3Options;
import de.splatgames.aether.nodes.emit.sourcemap.SourceMapV3Result;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HexFormat;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable binary access, source lookup and metadata validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WasmBinaryTest {

    @Test
    @DisplayName("copies bytes on access and exposes immutable metadata")
    void copiesAndProtectsContents() {
        final Span span = Span.of(0, 4, 9);
        final FunctionLayout layout = new FunctionLayout(0, "run", 31, 35, List.of(new OffsetMark(3, span)));
        final Diagnostic warning = Diagnostic.builder(Severity.WARNING, Message.text("warning")).build();
        final WasmBinary binary = new WasmBinary(goldenModule(), 29, List.of(layout), List.of(warning));
        final byte[] first = binary.bytes();
        first[0] = 1;

        assertAll(
                () -> assertThat(binary.bytes()).containsExactly(goldenModule()),
                () -> assertThat(binary.size()).isEqualTo(35),
                () -> assertThat(binary.codeSectionPayloadStart()).isEqualTo(29),
                () -> assertThat(binary.functions()).containsExactly(layout),
                () -> assertThat(binary.warnings()).containsExactly(warning),
                () -> assertThatThrownBy(() -> binary.functions().add(layout))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> binary.warnings().add(warning))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThat(binary).hasToString("WasmBinary[size=35, functions=1, warnings=1]"));
    }

    @Test
    @DisplayName("finds the latest mark at or before an offset inside a body")
    void findsSpans() {
        final Span first = Span.of(0, 1, 2);
        final Span second = Span.of(0, 4, 9);
        final FunctionLayout layout = new FunctionLayout(
                0,
                "run",
                31,
                35,
                List.of(new OffsetMark(3, first), new OffsetMark(3, second)));
        final WasmBinary binary = new WasmBinary(goldenModule(), 29, List.of(layout), List.of());

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> binary.spanAt(-1))
                        .withMessage("module offset must not be negative: -1"),
                () -> assertThat(binary.spanAt(30)).isNull(),
                () -> assertThat(binary.spanAt(31)).isNull(),
                () -> assertThat(binary.spanAt(33)).isNull(),
                () -> assertThat(binary.spanAt(34)).isSameAs(second),
                () -> assertThat(binary.spanAt(35)).isNull());
    }

    @Test
    @DisplayName("rejects inconsistent bytes and layout metadata")
    void rejectsInconsistentMetadata() {
        final FunctionLayout indexOne = new FunctionLayout(1, "a", 20, 21, List.of());
        final FunctionLayout indexZeroLater = new FunctionLayout(0, "b", 22, 23, List.of());
        final FunctionLayout laterIndexEarlierBody = new FunctionLayout(2, "c", 19, 20, List.of());
        final FunctionLayout beyond = new FunctionLayout(0, "d", 31, 36, List.of());

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new WasmBinary(new byte[7], 0, List.of(), List.of()))
                        .withMessage("a WebAssembly module needs at least its 8-byte header"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new WasmBinary(new byte[8], -1, List.of(), List.of()))
                        .withMessage("code section payload start -1 lies outside a module of 8 bytes"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new WasmBinary(new byte[8], 9, List.of(), List.of()))
                        .withMessage("code section payload start 9 lies outside a module of 8 bytes"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new WasmBinary(
                                goldenModule(), 29, List.of(indexOne, indexZeroLater), List.of()))
                        .withMessage("function index 0 does not follow 1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new WasmBinary(
                                goldenModule(), 29, List.of(indexOne, laterIndexEarlierBody), List.of()))
                        .withMessage("body start 19 does not follow 20"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new WasmBinary(goldenModule(), 29, List.of(beyond), List.of()))
                        .withMessage("function 0 ends at 36 beyond a module of 35 bytes"));
    }

    @Test
    @DisplayName("source-map export uses module byte offsets and closes marked bodies")
    void exportsSourceMapGolden() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("a.tiny", "ab\ncd"));
        final FunctionLayout layout = new FunctionLayout(
                0,
                "f",
                23,
                26,
                List.of(new OffsetMark(0, unit.span(0, 1)), new OffsetMark(1, unit.span(3, 4))));
        final WasmBinary binary = new WasmBinary(new byte[26], 20, List.of(layout), List.of());

        assertAll(
                () -> assertThat(binary.sourceMapV3("f.wasm", sources, SourceMapV3Options.defaults()))
                        .isEqualTo("{\"version\":3,\"file\":\"f.wasm\",\"sources\":[\"a.tiny\"],"
                                + "\"names\":[],\"mappings\":\"uBAAA,CACA,E\"}"),
                () -> assertThat(binary.sourceMapV3(
                        "f.wasm", sources, SourceMapV3Options.defaults().withSourcesContent(true)))
                        .contains("\"sourcesContent\":[\"ab\\ncd\"]"));
    }

    @Test
    @DisplayName("source-map export separates two marked function bodies")
    void exportsTwoFunctionSourceMap() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("a.tiny", "ab\ncd"));
        final FunctionLayout first = new FunctionLayout(
                0, "a", 23, 26, List.of(new OffsetMark(0, unit.span(0, 1))));
        final FunctionLayout second = new FunctionLayout(
                1, "b", 30, 34, List.of(new OffsetMark(1, unit.span(3, 4))));
        final WasmBinary binary = new WasmBinary(new byte[34], 20, List.of(first, second), List.of());

        assertThat(binary.sourceMapV3("f.wasm", sources, SourceMapV3Options.defaults()))
                .isEqualTo("{\"version\":3,\"file\":\"f.wasm\",\"sources\":[\"a.tiny\"],"
                        + "\"names\":[],\"mappings\":\"uBAAA,G,KACA,G\"}");
    }

    @Test
    @DisplayName("equal-offset marks keep the later span and an unmarked module has an empty map")
    void resolvesDuplicateMarksAndEmptyMaps() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("a.tiny", "ab\ncd"));
        final FunctionLayout duplicate = new FunctionLayout(
                0,
                "f",
                23,
                26,
                List.of(new OffsetMark(0, unit.span(0, 1)), new OffsetMark(0, unit.span(3, 4))));
        final WasmBinary withMarks = new WasmBinary(new byte[26], 20, List.of(duplicate), List.of());
        final WasmBinary empty = new WasmBinary(new byte[8], 0, List.of(), List.of());

        assertAll(
                () -> assertThat(withMarks.sourceMapV3("f.wasm", sources, SourceMapV3Options.defaults()))
                        .isEqualTo("{\"version\":3,\"file\":\"f.wasm\",\"sources\":[\"a.tiny\"],"
                                + "\"names\":[],\"mappings\":\"uBACA,G\"}"),
                () -> assertThat(empty.sourceMapV3("f.wasm", sources, SourceMapV3Options.defaults()))
                        .isEqualTo("{\"version\":3,\"file\":\"f.wasm\",\"sources\":[],"
                                + "\"names\":[],\"mappings\":\"\"}"));
    }

    @Test
    @DisplayName("source-map reports spans absent from the supplied source map")
    void reportsOmittedMappings() {
        final SourceMap source = SourceMap.create();
        final SourceUnit foreign = source.addRoot(SourceText.of("other.tiny", "x"));
        final FunctionLayout layout = new FunctionLayout(
                0, "f", 23, 26, List.of(new OffsetMark(0, foreign.span(0, 1))));
        final WasmBinary binary = new WasmBinary(new byte[26], 20, List.of(layout), List.of());
        final SourceMapV3Result result = binary.sourceMapV3WithReport(
                "f.wasm", SourceMap.create(), SourceMapV3Options.defaults());

        assertAll(
                () -> assertThat(result.omittedMappings()).isEqualTo(1),
                () -> assertThat(result.toDiagnostic("f.wasm").code().id()).isEqualTo("AN0702"),
                () -> assertThat(result.json()).contains("\"mappings\":\"uB,G\""));
    }

    @Test
    @DisplayName("source-map export rejects every null argument")
    @SuppressWarnings("NullAway")
    void sourceMapRejectsNulls() {
        final WasmBinary binary = new WasmBinary(new byte[8], 0, List.of(), List.of());
        final SourceMap sources = SourceMap.create();
        final SourceMapV3Options options = SourceMapV3Options.defaults();

        assertAll(
                () -> assertThatThrownBy(() -> binary.sourceMapV3(null, sources, options))
                        .isInstanceOf(NullPointerException.class).hasMessage("wasmFileName"),
                () -> assertThatThrownBy(() -> binary.sourceMapV3("f.wasm", null, options))
                        .isInstanceOf(NullPointerException.class).hasMessage("sources"),
                () -> assertThatThrownBy(() -> binary.sourceMapV3("f.wasm", sources, null))
                        .isInstanceOf(NullPointerException.class).hasMessage("options"));
    }

    /**
     * Returns the literal 35-byte module containing one exported function and one i32 local.
     *
     * @return a fresh array with the golden module bytes
     */
    private static byte @NotNull [] goldenModule() {
        return HexFormat.of().parseHex(
                "0061736d01000000010401600000030201000707010372756e00000a06010401017f0b");
    }
}
