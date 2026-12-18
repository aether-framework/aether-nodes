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

package de.splatgames.aether.nodes.examples.snippets.wasm;

import de.splatgames.aether.nodes.testkit.Golden;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.decode.WasmReader;
import de.splatgames.aether.nodes.wasm.text.WatOptions;
import de.splatgames.aether.nodes.wasm.text.WatPrinter;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies the literal outcomes claimed by compiled WebAssembly snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WasmSnippetsTest {

    @Test
    @DisplayName("WebAssembly snippets produce their documented values")
    void snippetsProduceDocumentedValues() {
        assertAll(
                () -> assertEquals("true false 9", WasmSnippets.wasmFeaturePresets()),
                () -> assertEquals(
                        "(func (param i32 i32) (result i64)) | (func (param funcref))",
                        WasmSnippets.wasmFunctionType()),
                () -> assertEquals("true answer 1", WasmSnippets.wasmReader()),
                () -> assertEquals("true true", WasmSnippets.wasmValidator()),
                () -> assertEquals("true true", WasmSnippets.wasmValidatorNarrow()),
                () -> assertEquals(
                        "demo run demo.wasm.map [Entry[name=Tiny, version=1.0]] 16",
                        WasmSnippets.wasmDebugOptions()),
                () -> assertEquals(
                        "{\"version\":3,\"file\":\"f.wasm\",\"sources\":[\"a.tiny\"],"
                                + "\"names\":[],\"mappings\":\"uBAAA,CACA,E\"}",
                        WasmSnippets.wasmSourceMap()),
                () -> assertEquals(
                        "(module\n  (global (;0;) i32 i32.const 42)\n"
                                + "  (export \"answer\" (global 0))\n)\n",
                        WasmSnippets.wasmWatPrinter()),
                () -> assertEquals(
                        "0061736d0100000001040160000003020107 false AN0750",
                        WasmSnippets.wasmUncheckedModule()),
                () -> assertEquals(
                        "i64 0 18446744073709551615 true",
                        WasmSnippets.wasmUnsignedLimits()),
                () -> assertEquals(
                        "(struct (field (mut i8)) (field anyref))",
                        WasmSnippets.wasmGcTypes()),
                () -> assertEquals("95", WasmSnippets.wasmRecGroup()),
                () -> assertEquals(
                        "00 61 73 6d 01 00 00 00 01 09 02 5f 01 7f 01 60 00 01 7f 03 02 01 01 07 0d 01 09 69 6e "
                                + "63 72 65 6d 65 6e 74 00 00 0a 23 01 21 01 01 64 00 41 29 fb 00 00 21 00 20 00 "
                                + "20 00 fb 02 00 00 41 01 6a fb 05 00 00 20 00 fb 02 00 00 0b",
                        WasmSnippets.wasmGcInstructions()),
                () -> assertEquals(
                        "00 61 73 6d 01 00 00 00 06 06 01 7f 00 41 2a 0b 07 0a 01 06 61 6e 73 77 65 72 03 00",
                        WasmSnippets.wasmModuleBuilder()),
                () -> assertEquals(
                        "35 31..35 #0:4..9",
                        WasmSnippets.wasmDeferredFunction()),
                () -> assertEquals(
                        "00 61 73 6d 01 00 00 00 01 06 01 60 01 7f 01 7f 03 02 01 00 07 07 01 03 73 75 6d 00 00 "
                                + "0a 23 01 21 01 01 7f 02 40 03 40 20 00 45 0d 01 20 01 20 00 6a 21 01 20 00 "
                                + "41 01 6b 21 00 0c 00 0b 0b 20 01 0b",
                        WasmSnippets.wasmCodeBuilder()),
                () -> assertEquals(
                        "00 61 73 6d 01 00 00 00 01 07 01 60 02 7f 7f 01 7f 03 02 01 00 07 07 01 03 6d 61 78 00 "
                                + "00 0a 11 01 0f 00 20 00 20 01 4a 04 7f 20 00 05 20 01 0b 0b",
                        WasmSnippets.wasmBeginIf()),
                () -> assertEquals(
                        "00 61 73 6d 01 00 00 00 01 0a 02 60 01 7f 00 60 01 7f 01 7f 03 02 01 01 0d 03 01 00 00 "
                                + "07 09 01 05 63 68 65 63 6b 00 00 0a 14 01 12 00 02 7f 1f 40 01 00 00 00 20 00 "
                                + "08 00 0b 41 00 0b 0b",
                        WasmSnippets.wasmTryTable()),
                () -> assertEquals(WasmSnippets.wasmTryTable(), WasmSnippets.wasmThrowCatch()),
                () -> assertEquals(
                        "operand stack underflow (function $broken, offset 2, instruction i32.add, "
                                + "expected [i32 i32], actual [i32])",
                        WasmSnippets.wasmStackMismatch()),
                () -> assertEquals(
                        "00 61 73 6d 01 00 00 00 01 07 01 60 02 7e 7e 01 7e 03 02 01 00 07 07 01 03 73 75 6d 00 "
                                + "00 0a 19 01 17 00 20 00 50 04 7e 20 01 05 20 00 42 01 7d 20 01 20 00 7c 12 00 "
                                + "0b 0b",
                        WasmSnippets.wasmTailCall()),
                () -> assertEquals(
                        "00 61 73 6d 01 00 00 00 01 06 01 60 01 7f 01 7f 03 02 01 00 07 0c 01 08 63 6c 61 73 73 "
                                + "69 66 79 00 00 00 20 19 6d 65 74 61 64 61 74 61 2e 63 6f 64 65 2e 62 72 61 "
                                + "6e 63 68 5f 68 69 6e 74 01 00 01 05 01 00 0a 10 01 0e 00 02 40 20 00 0d 00 41 "
                                + "01 0f 0b 41 02 0b",
                        WasmSnippets.wasmBranchHint()));
    }

    @Test
    @DisplayName("WebAssembly module snippets have stable text representations")
    void moduleSnippetsHaveStableTextRepresentations() {
        final Path root = Path.of("src/test/resources/examples/snippets/wasm");
        assertAll(
                () -> Golden.assertMatches(root.resolve("sum.wat"), render(WasmSnippets.wasmCodeBuilder())),
                () -> Golden.assertMatches(root.resolve("max.wat"), render(WasmSnippets.wasmBeginIf())),
                () -> Golden.assertMatches(root.resolve("tail-call.wat"), render(WasmSnippets.wasmTailCall())),
                () -> Golden.assertMatches(root.resolve("exceptions.wat"), render(WasmSnippets.wasmThrowCatch())),
                () -> Golden.assertMatches(root.resolve("gc.wat"), render(WasmSnippets.wasmGcInstructions())),
                () -> Golden.assertMatches(
                        root.resolve("imports-memory.wat"), render(WasmSnippets.wasmImportsAndMemory())));
    }

    /**
     * Decodes and renders one space-delimited WebAssembly binary.
     *
     * @param hex the space-delimited binary
     * @return deterministic WebAssembly text
     * @throws NullPointerException if {@code hex} is {@code null}
     */
    @NotNull
    private static String render(@NotNull final String hex) {
        final byte[] bytes = HexFormat.ofDelimiter(" ").parseHex(hex);
        final DecodedModule module = WasmReader.read(bytes, WasmFeatures.wasm3()).moduleOrThrow();
        return WatPrinter.toString(module, WatOptions.defaults());
    }
}
