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

package de.splatgames.aether.nodes.wasm.decode;

import de.splatgames.aether.nodes.wasm.code.MemoryOp;
import de.splatgames.aether.nodes.wasm.code.NumericOp;
import de.splatgames.aether.nodes.wasm.code.SimdOp;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedInstruction;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.List;

import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.bytes;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.concat;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.functionModule;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.u32;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies complete enum-backed opcode mapping and representative non-enum instruction names.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class OpcodeCoverageTest {

    @Test
    @DisplayName("every numeric operation maps back to its exact enum constant and canonical name")
    void mapsEveryNumericOperation() {
        for (final NumericOp operation : NumericOp.values()) {
            final byte[] opcode = operation.prefix() == 0
                    ? bytes(operation.code())
                    : concat(bytes(operation.prefix()), u32(operation.code()));
            final DecodedInstruction decoded = decode(concat(opcode, bytes(0x0B)));

            assertThat(decoded.numericOp()).as(operation.name()).isSameAs(operation);
            assertThat(decoded.name()).as(operation.name()).isEqualTo(operation.watName());
            assertThat(decoded.prefix()).as(operation.name()).isEqualTo(operation.prefix());
            assertThat(decoded.code()).as(operation.name()).isEqualTo(operation.code());
            assertThat(decoded.immediates()).as(operation.name()).isEmpty();
        }
    }

    @Test
    @DisplayName("every scalar memory operation maps back with one normalized memory argument")
    void mapsEveryMemoryOperation() {
        for (final MemoryOp operation : MemoryOp.values()) {
            final DecodedInstruction decoded = decode(bytes(operation.code(), operation.naturalAlign(), 0, 0x0B));

            assertThat(decoded.memoryOp()).as(operation.name()).isSameAs(operation);
            assertThat(decoded.name()).as(operation.name()).isEqualTo(operation.watName());
            assertThat(decoded.immediates()).as(operation.name())
                    .containsExactly(operation.naturalAlign(), 0, 0);
        }
    }

    @Test
    @DisplayName("every SIMD operation maps back with the immediate shape declared by its enum")
    void mapsEverySimdOperation() {
        for (final SimdOp operation : SimdOp.values()) {
            final DecodedInstruction decoded = decode(simdExpression(operation));

            assertThat(decoded.simdOp()).as(operation.name()).isSameAs(operation);
            assertThat(decoded.name()).as(operation.name()).isEqualTo(operation.watName());
            assertThat(decoded.prefix()).as(operation.name()).isEqualTo(0xFD);
            assertThat(decoded.code()).as(operation.name()).isEqualTo(operation.code());
            switch (operation.immediate()) {
                case NONE -> assertThat(decoded.immediates()).as(operation.name()).isEmpty();
                case LANE -> assertThat(decoded.immediates()).as(operation.name()).containsExactly(7);
                case MEMORY -> assertThat(decoded.immediates()).as(operation.name())
                        .containsExactly(operation.naturalAlign(), 0, 0);
                case MEMORY_LANE -> assertThat(decoded.immediates()).as(operation.name())
                        .containsExactly(operation.naturalAlign(), 0, 0, 7);
                case SHUFFLE -> assertThat(decoded.immediates()).as(operation.name())
                        .containsExactly(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15);
            }
        }
    }

    @Test
    @DisplayName("control, reference, exception, GC and bulk-memory opcodes expose literal canonical names")
    void mapsRepresentativeNonEnumOpcodes() {
        final List<NamedOpcode> cases = List.of(
                new NamedOpcode(bytes(0x00, 0x0B), "unreachable"),
                new NamedOpcode(bytes(0x01, 0x0B), "nop"),
                new NamedOpcode(bytes(0x02, 0x40, 0x0B, 0x0B), "block"),
                new NamedOpcode(bytes(0x03, 0x40, 0x0B, 0x0B), "loop"),
                new NamedOpcode(bytes(0x04, 0x40, 0x0B, 0x0B), "if"),
                new NamedOpcode(bytes(0x08, 0, 0x0B), "throw"),
                new NamedOpcode(bytes(0x0A, 0x0B), "throw_ref"),
                new NamedOpcode(bytes(0x0C, 0, 0x0B), "br"),
                new NamedOpcode(bytes(0x10, 0, 0x0B), "call"),
                new NamedOpcode(bytes(0x11, 0, 0, 0x0B), "call_indirect"),
                new NamedOpcode(bytes(0x14, 0, 0x0B), "call_ref"),
                new NamedOpcode(bytes(0x15, 0, 0x0B), "return_call_ref"),
                new NamedOpcode(bytes(0x1C, 0, 0x0B), "select"),
                new NamedOpcode(bytes(0x20, 0, 0x0B), "local.get"),
                new NamedOpcode(bytes(0x25, 0, 0x0B), "table.get"),
                new NamedOpcode(bytes(0xD0, 0x70, 0x0B), "ref.null"),
                new NamedOpcode(bytes(0xD1, 0x0B), "ref.is_null"),
                new NamedOpcode(bytes(0xD2, 0, 0x0B), "ref.func"),
                new NamedOpcode(bytes(0xD3, 0x0B), "ref.eq"),
                new NamedOpcode(bytes(0xD4, 0x0B), "ref.as_non_null"),
                new NamedOpcode(bytes(0xD5, 0, 0x0B), "br_on_null"),
                new NamedOpcode(bytes(0xFB, 0, 0, 0x0B), "struct.new"),
                new NamedOpcode(bytes(0xFB, 15, 0x0B), "array.len"),
                new NamedOpcode(bytes(0xFB, 26, 0x0B), "any.convert_extern"),
                new NamedOpcode(bytes(0xFC, 15, 0, 0x0B), "table.grow"));

        for (final NamedOpcode entry : cases) {
            assertThat(decode(entry.expression()).name()).as(entry.name()).isEqualTo(entry.name());
        }
    }

    /**
     * Builds one complete SIMD expression with literal representative immediates.
     *
     * @param operation the enum descriptor
     * @return bytes ending in the expression end
     */
    private static byte @NotNull [] simdExpression(@NotNull final SimdOp operation) {
        final ByteArrayOutputStream expression = new ByteArrayOutputStream();
        expression.write(0xFD);
        expression.writeBytes(u32(operation.code()));
        switch (operation.immediate()) {
            case NONE -> {
            }
            case LANE -> expression.write(7);
            case MEMORY -> {
                expression.write(operation.naturalAlign());
                expression.write(0);
            }
            case MEMORY_LANE -> {
                expression.write(operation.naturalAlign());
                expression.write(0);
                expression.write(7);
            }
            case SHUFFLE -> {
                for (int lane = 0; lane < 16; lane++) {
                    expression.write(lane);
                }
            }
        }
        expression.write(0x0B);
        return expression.toByteArray();
    }

    /**
     * Decodes the first instruction from one body expression.
     *
     * @param expression instructions including the final end
     * @return the first instruction
     */
    @NotNull
    private static DecodedInstruction decode(@NotNull final byte @NotNull [] expression) {
        return WasmReader.read(functionModule(expression), WasmFeatures.wasm3())
                .moduleOrThrow().functions().getFirst().body().iterator().next();
    }

    /**
     * Pairs one exact instruction expression with its canonical expected name.
     *
     * @param expression instructions including the final end
     * @param name literal canonical name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record NamedOpcode(byte @NotNull [] expression, @NotNull String name) {
    }
}
