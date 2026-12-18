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

package de.splatgames.aether.nodes.wasm;

import de.splatgames.aether.nodes.wasm.internal.ByteSink;
import de.splatgames.aether.nodes.wasm.internal.body.GcInstructionsTest;
import de.splatgames.aether.nodes.wasm.type.AbsHeapType;
import de.splatgames.aether.nodes.wasm.type.Mutability;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.PackedType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Cross-checks hand-assembled primitive encodings with wasm-tools validation and Chicory execution.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EncodingOracleTest {

    /**
     * Export name used by scalar modules.
     */
    @NotNull
    private static final String VALUE_EXPORT = "value";

    @Test
    @DisplayName("minimal signed i32 constants and every GC instruction module validate and execute")
    void validatesAndExecutesI32AndGcInstructions() {
        final int[] values = {Integer.MIN_VALUE, -1, 0, 63, 64, Integer.MAX_VALUE};
        for (final int value : values) {
            final ByteSink instructions = new ByteSink().u8(0x41).s32(value);
            final byte[] module = functionModule(NumType.I32, VALUE_EXPORT, instructions);

            assertThat(ChicoryOracle.validationError(module)).as("value %s", value).isNull();
            assertThat(ChicoryOracle.run(module, VALUE_EXPORT)).containsExactly(value);
        }

        assertThat(ChicoryOracle.validationError(GcInstructionsTest.everyGcMemberModule())).isNull();
    }

    @Test
    @DisplayName("minimal signed i64 constants validate and execute with the same values")
    void executesI64Constants() {
        final long[] values = {Long.MIN_VALUE, -1, Long.MAX_VALUE};
        for (final long value : values) {
            final ByteSink instructions = new ByteSink().u8(0x42).s64(value);
            final byte[] module = functionModule(NumType.I64, VALUE_EXPORT, instructions);

            assertThat(ChicoryOracle.validationError(module)).as("value %s", value).isNull();
            assertThat(ChicoryOracle.run(module, VALUE_EXPORT)).containsExactly(value);
        }
    }

    @Test
    @DisplayName("raw floating-point NaN bits survive validation and reinterpretation")
    void preservesRawFloatBits() {
        final int signallingFloat = 0x7F80_0001;
        final int payloadFloat = 0x7FC0_0001;
        final long signallingDouble = 0x7FF0_0000_0000_0001L;
        final byte[] first = functionModule(
                NumType.I32,
                VALUE_EXPORT,
                new ByteSink().u8(0x43).f32Bits(signallingFloat).u8(0xBC));
        final byte[] second = functionModule(
                NumType.I32,
                VALUE_EXPORT,
                new ByteSink().u8(0x43).f32Bits(payloadFloat).u8(0xBC));
        final byte[] third = functionModule(
                NumType.I64,
                VALUE_EXPORT,
                new ByteSink().u8(0x44).f64Bits(signallingDouble).u8(0xBD));

        assertAll(
                () -> assertThat(ChicoryOracle.validationError(first)).isNull(),
                () -> assertThat(ChicoryOracle.run(first, VALUE_EXPORT)).containsExactly(signallingFloat),
                () -> assertThat(ChicoryOracle.validationError(second)).isNull(),
                () -> assertThat(ChicoryOracle.run(second, VALUE_EXPORT)).containsExactly(payloadFloat),
                () -> assertThat(ChicoryOracle.validationError(third)).isNull(),
                () -> assertThat(ChicoryOracle.run(third, VALUE_EXPORT)).containsExactly(signallingDouble));
    }

    @Test
    @DisplayName("an unsigned-style five-byte i32 constant is rejected")
    void rejectsUnsignedStyleI32Constant() {
        final ByteSink instructions = new ByteSink().bytes(bytes(0x41, 0xFF, 0xFF, 0xFF, 0xFF, 0x0F));
        final byte[] module = functionModule(NumType.I32, VALUE_EXPORT, instructions);

        assertThat(ChicoryOracle.validationError(module)).isNotNull();
    }

    @Test
    @DisplayName("a multiscalar UTF-8 export name validates and resolves exactly")
    void resolvesUnicodeExportName() {
        final String name = "fü€𝄞";
        final byte[] module = functionModule(NumType.I32, name, new ByteSink().u8(0x41).s32(7));

        assertAll(
                () -> assertThat(ChicoryOracle.validationError(module)).isNull(),
                () -> assertThat(ChicoryOracle.run(module, name)).containsExactly(7L));
    }

    @Test
    @DisplayName("recursive GC type bytes match the independent wasm-tools result")
    void writesRecursiveGcTypeSection() {
        final ByteSink payload = new ByteSink()
                .u32(3)
                .u8(0x4E).u32(2)
                .u8(0x5F).u32(2)
                .u8(PackedType.I8.byteCode()).u8(Mutability.VAR.ordinal())
                .u8(0x63).s33(1).u8(Mutability.CONST.ordinal())
                .u8(0x50).u32(0)
                .u8(0x5E).u8(PackedType.I16.byteCode()).u8(Mutability.VAR.ordinal())
                .u8(0x4F).u32(1).s33(1)
                .u8(0x5E).u8(PackedType.I16.byteCode()).u8(Mutability.VAR.ordinal())
                .u8(0x60).u32(1).u8(NumType.I32.byteCode()).u32(0);
        final ByteSink section = new ByteSink();
        appendSection(section, 1, payload);
        final ByteSink module = moduleHeader().append(section);

        assertAll(
                () -> assertThat(section.toByteArray()).containsExactly(bytes(
                        0x01, 0x19, 0x03, 0x4E, 0x02, 0x5F, 0x02, 0x78, 0x01,
                        0x63, 0x01, 0x00, 0x50, 0x00, 0x5E, 0x77, 0x01,
                        0x4F, 0x01, 0x01, 0x5E, 0x77, 0x01, 0x60, 0x01, 0x7F, 0x00)),
                () -> assertThat(ChicoryOracle.validationError(module.toByteArray())).isNull());
    }

    @Test
    @DisplayName("every abstract heap type validates in a nullable global and ref-null initializer")
    void validatesEveryAbstractHeapType() {
        for (final AbsHeapType heapType : AbsHeapType.values()) {
            final ByteSink globals = new ByteSink()
                    .u32(1)
                    .u8(0x63).u8(heapType.byteCode())
                    .u8(Mutability.CONST.ordinal())
                    .u8(0xD0).u8(heapType.byteCode()).u8(0x0B);
            final ByteSink module = moduleHeader();
            appendSection(module, 6, globals);

            assertThat(ChicoryOracle.validationError(module.toByteArray())).as(heapType.toString()).isNull();
        }
    }

    /**
     * Builds a no-parameter exported function around already encoded instructions.
     *
     * @param resultType the one function result type
     * @param exportName the exact export name
     * @param instructions the body instructions before {@code end}
     * @return the complete binary module
     */
    private static byte @NotNull [] functionModule(@NotNull final NumType resultType,
                                                    @NotNull final String exportName,
                                                    @NotNull final ByteSink instructions) {
        final ByteSink module = moduleHeader();
        final ByteSink types = new ByteSink()
                .u32(1)
                .u8(0x60).u32(0).u32(1).u8(resultType.byteCode());
        appendSection(module, 1, types);
        appendSection(module, 3, new ByteSink().u32(1).u32(0));
        appendSection(module, 7, new ByteSink().u32(1).name(exportName).u8(0x00).u32(0));

        final ByteSink body = new ByteSink().u32(0).append(instructions).u8(0x0B);
        appendSection(module, 10, new ByteSink().u32(1).sizedBytes(body.toByteArray()));
        return module.toByteArray();
    }

    /**
     * Creates a sink containing the WebAssembly magic and version bytes.
     *
     * @return a new module prefix sink
     */
    @NotNull
    private static ByteSink moduleHeader() {
        return new ByteSink().bytes(bytes(0x00, 0x61, 0x73, 0x6D, 0x01, 0x00, 0x00, 0x00));
    }

    /**
     * Appends a section id, unsigned payload size and payload bytes.
     *
     * @param module the module under construction
     * @param id the section id
     * @param payload the complete section payload
     */
    private static void appendSection(@NotNull final ByteSink module, final int id,
                                      @NotNull final ByteSink payload) {
        module.u8(id).sizedBytes(payload.toByteArray());
    }

    /**
     * Converts unsigned byte literals to a byte array.
     *
     * @param values values from zero through 255
     * @return a new byte array containing the low eight bits of each value
     */
    @NotNull
    private static byte[] bytes(@NotNull final int @NotNull ... values) {
        final byte[] result = new byte[values.length];
        for (int index = 0; index < values.length; index++) {
            result[index] = (byte) values[index];
        }
        return result;
    }
}
