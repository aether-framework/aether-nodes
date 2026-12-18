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

package de.splatgames.aether.nodes.examples.tiny;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.wasm.binary.WasmBinary;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.decode.WasmReader;
import de.splatgames.aether.nodes.wasm.validate.WasmValidator;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Replays and fuzzes tiny compilation invariants over bounded arbitrary text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TinyFuzzTest {

    @FuzzTest
    @DisplayName("all bounded tiny strings return consistent outputs, spans and valid modules")
    void compileNeverThrows(@NotNull final FuzzedDataProvider data) {
        final String text = data.consumeRemainingAsString();
        if (text.length() > 4_096) {
            return;
        }
        final TinyCompiler.Compilation compilation = TinyCompiler.compile("fuzz.tiny", text);
        final boolean hasErrors = compilation.diagnostics().hasErrors();
        assertEquals(hasErrors, compilation.wasm() == null);
        assertEquals(hasErrors, compilation.c() == null);
        for (final Diagnostic diagnostic : compilation.diagnostics()) {
            for (final Label label : diagnostic.labels()) {
                assertTrue(label.span().start() >= 0);
                assertTrue(label.span().end() >= label.span().start());
                assertTrue(label.span().end() <= text.length());
            }
        }
        final String rendered = compilation.render();
        assertTrue(rendered.isEmpty() || rendered.endsWith("\n"));
        final WasmBinary binary = compilation.wasm();
        if (binary != null) {
            final DecodedModule module = WasmReader.read(binary.bytes(), WasmFeatures.wasm2()).moduleOrThrow();
            assertEquals(java.util.List.of(), WasmValidator.validate(module, WasmFeatures.wasm2()));
        }
    }
}
