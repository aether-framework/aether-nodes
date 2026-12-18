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

package de.splatgames.aether.nodes.wasm.text;

import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.decode.WasmReader;
import de.splatgames.aether.nodes.wasm.testing.UncheckedModuleWriter;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the WAT local cap when a valid function type has more parameters than the cap.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WatPrinterLocalCapTest {

    @Test
    @DisplayName("prints every parameter and applies the local cap after them")
    void printsParametersBeforeCappingLocals() {
        final UncheckedModuleWriter type = UncheckedModuleWriter.fragment().u32(1).u8(0x60).u32(50_001);
        for (int index = 0; index < 50_001; index++) {
            type.u8(0x7F);
        }
        type.u32(0);
        final byte[] function = UncheckedModuleWriter.fragment().u32(1).u32(0).toBytes();
        final byte[] body = UncheckedModuleWriter.fragment().u32(1).u32(2).u8(0x7F).u8(0x0B).toBytes();
        final byte[] code = UncheckedModuleWriter.fragment().u32(1).u32(body.length).raw(body).toBytes();
        final DecodedModule module = decode(UncheckedModuleWriter.create()
                .section(1, type.toBytes())
                .section(3, function)
                .section(10, code)
                .toBytes());
        final String text = WatPrinter.toString(module, WatOptions.defaults());

        assertAll(
                () -> assertThat(occurrences(text, "(param i32)")).isEqualTo(50_001),
                () -> assertThat(text).contains(";; 2 more locals not shown"));
    }

    /**
     * Counts non-overlapping literal occurrences.
     *
     * @param text text to inspect
     * @param needle non-empty literal to count
     * @return non-negative occurrence count
     */
    private static int occurrences(@NotNull final String text, @NotNull final String needle) {
        int count = 0;
        int offset = 0;
        while ((offset = text.indexOf(needle, offset)) >= 0) {
            count++;
            offset += needle.length();
        }
        return count;
    }

    /**
     * Decodes one module under the complete feature set.
     *
     * @param bytes complete module bytes
     * @return successful decoded module
     */
    @NotNull
    private static DecodedModule decode(@NotNull final byte[] bytes) {
        return WasmReader.read(bytes, WasmFeatures.wasm3()).moduleOrThrow();
    }
}
