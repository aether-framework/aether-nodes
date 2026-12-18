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
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that large WAT fields reach an appendable incrementally.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WatPrinterStreamingTest {

    /**
     * Largest accepted text unit: one escaped 4,096-byte literal plus fixed punctuation.
     */
    private static final int MAX_APPEND = 12_400;

    @Test
    @DisplayName("streams large data payloads in bounded escaped-literal chunks")
    void streamsDataPayload() throws IOException {
        final byte[] data = new byte[8_192];
        java.util.Arrays.fill(data, (byte) 0xFF);
        final DecodedModule module = decode(UncheckedModuleWriter.create()
                .section(11, UncheckedModuleWriter.fragment().u32(1).u8(1).u32(data.length).raw(data).toBytes())
                .toBytes());
        final LargestAppendable out = new LargestAppendable();

        WatPrinter.print(module, WatOptions.defaults(), out);

        assertThat(out.largest()).isLessThanOrEqualTo(MAX_APPEND);
    }

    @Test
    @DisplayName("streams structural fields and function headers without a field-sized buffer")
    void streamsTypesAndFunctionHeaders() throws IOException {
        final UncheckedModuleWriter struct = UncheckedModuleWriter.fragment().u32(1).u8(0x5F).u32(5_000);
        for (int index = 0; index < 5_000; index++) {
            struct.u8(0x7F).u8(0);
        }
        final LargestAppendable typeOut = new LargestAppendable();
        WatPrinter.print(decode(UncheckedModuleWriter.create().section(1, struct.toBytes()).toBytes()),
                WatOptions.defaults(), typeOut);

        final UncheckedModuleWriter functionType = UncheckedModuleWriter.fragment().u32(1).u8(0x60).u32(5_000);
        for (int index = 0; index < 5_000; index++) {
            functionType.u8(0x7F);
        }
        functionType.u32(0);
        final byte[] function = UncheckedModuleWriter.fragment().u32(1).u32(0).toBytes();
        final byte[] code = UncheckedModuleWriter.fragment().u32(1).u32(2).u8(0).u8(0x0B).toBytes();
        final LargestAppendable functionOut = new LargestAppendable();
        WatPrinter.print(decode(UncheckedModuleWriter.create()
                .section(1, functionType.toBytes())
                .section(3, function)
                .section(10, code)
                .toBytes()), WatOptions.defaults(), functionOut);

        assertThat(typeOut.largest()).isLessThanOrEqualTo(MAX_APPEND);
        assertThat(functionOut.largest()).isLessThanOrEqualTo(MAX_APPEND);
    }

    @Test
    @DisplayName("streams element items and custom payloads without field-sized appends")
    void streamsElementsAndCustomSections() throws IOException {
        final UncheckedModuleWriter elements = UncheckedModuleWriter.fragment().u32(1).u8(1).u8(0).u32(5_000);
        for (int index = 0; index < 5_000; index++) {
            elements.u8(0);
        }
        final LargestAppendable elementOut = new LargestAppendable();
        WatPrinter.print(decode(UncheckedModuleWriter.create().section(9, elements.toBytes()).toBytes()),
                WatOptions.defaults(), elementOut);

        final byte[] customBytes = new byte[8_192];
        java.util.Arrays.fill(customBytes, (byte) 0xFF);
        final LargestAppendable customOut = new LargestAppendable();
        WatPrinter.print(decode(UncheckedModuleWriter.create()
                .section(0, UncheckedModuleWriter.fragment().name("large").raw(customBytes).toBytes())
                .toBytes()), WatOptions.defaults(), customOut);

        assertThat(elementOut.largest()).isLessThanOrEqualTo(MAX_APPEND);
        assertThat(customOut.largest()).isLessThanOrEqualTo(MAX_APPEND);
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

    /**
     * Discards output while recording the greatest text unit received in one append call.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class LargestAppendable implements Appendable {

        /**
         * Greatest accepted sequence length.
         */
        private int largest;

        /**
         * Accepts one character sequence.
         *
         * @param csq accepted text, with {@code null} represented as {@code "null"}
         * @return this output
         */
        @NotNull
        @Override
        public Appendable append(@Nullable final CharSequence csq) {
            this.largest = Math.max(this.largest, csq == null ? 4 : csq.length());
            return this;
        }

        /**
         * Accepts one range of a character sequence.
         *
         * @param csq accepted text, with {@code null} represented as {@code "null"}
         * @param start first included character
         * @param end first excluded character
         * @return this output
         */
        @NotNull
        @Override
        public Appendable append(@Nullable final CharSequence csq, final int start, final int end) {
            this.largest = Math.max(this.largest, end - start);
            return this;
        }

        /**
         * Accepts one character.
         *
         * @param character accepted character
         * @return this output
         */
        @NotNull
        @Override
        public Appendable append(final char character) {
            this.largest = Math.max(this.largest, 1);
            return this;
        }

        /**
         * Returns the greatest sequence length observed.
         *
         * @return non-negative sequence length
         */
        private int largest() {
            return this.largest;
        }
    }
}
