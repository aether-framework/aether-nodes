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

import de.splatgames.aether.nodes.wasm.code.MemoryOp;
import de.splatgames.aether.nodes.wasm.code.NumericOp;
import de.splatgames.aether.nodes.wasm.code.SimdOp;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.ValType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Cross-checks public opcode metadata against independently compiled WebAssembly text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class OpcodeTableOracleTest {

    /**
     * Maximum number of functions compiled in one oracle module.
     */
    private static final int BATCH_SIZE = 40;

    @Test
    @DisplayName("wasm-tools accepts every numeric operation with its declared signature and opcode")
    void verifiesNumericOperations() {
        final NumericOp[] operations = NumericOp.values();
        for (int start = 0; start < operations.length; start += BATCH_SIZE) {
            final int end = Math.min(operations.length, start + BATCH_SIZE);
            final NumericOp[] batch = Arrays.copyOfRange(operations, start, end);
            final StringBuilder wat = new StringBuilder("(module\n");
            for (final NumericOp operation : batch) {
                appendFunction(wat, operation.signature(), operation.watName(), null);
            }
            final byte[] binary = ChicoryOracle.wat(wat.append(")").toString());

            for (final NumericOp operation : batch) {
                assertThat(contains(binary, numericNeedle(operation)))
                        .as("encoded bytes of %s", operation.watName())
                        .isTrue();
            }
        }
    }

    @Test
    @DisplayName("wasm-tools accepts every scalar memory operation with its declared width and opcode")
    void verifiesMemoryOperations() {
        final StringBuilder wat = new StringBuilder("(module (memory 1)\n");
        for (final MemoryOp operation : MemoryOp.values()) {
            final FuncType signature = operation.isLoad()
                    ? FuncType.of(List.of(NumType.I32), List.of(operation.valueType()))
                    : FuncType.of(List.of(NumType.I32, operation.valueType()), List.of());
            appendFunction(wat, signature, operation.watName(), 1 << operation.naturalAlign());
        }
        final byte[] binary = ChicoryOracle.wat(wat.append(")").toString());

        for (final MemoryOp operation : MemoryOp.values()) {
            assertThat(contains(binary, memoryNeedle(operation)))
                    .as("encoded bytes of %s", operation.watName())
                    .isTrue();
        }
    }

    @Test
    @DisplayName("wasm-tools accepts every SIMD operation with its declared metadata")
    void verifiesSimdOperations() {
        final SimdOp[] operations = SimdOp.values();
        for (int start = 0; start < operations.length; start += BATCH_SIZE) {
            final int end = Math.min(operations.length, start + BATCH_SIZE);
            final SimdOp[] batch = Arrays.copyOfRange(operations, start, end);
            final StringBuilder wat = new StringBuilder("(module (memory 1)\n");
            for (final SimdOp operation : batch) {
                final List<ValType> params = new ArrayList<>();
                if (operation.immediate() == SimdOp.Immediate.MEMORY
                        || operation.immediate() == SimdOp.Immediate.MEMORY_LANE) {
                    params.add(NumType.I32);
                }
                params.addAll(operation.signature().params());
                appendFunction(
                        wat,
                        FuncType.of(params, operation.signature().results()),
                        simdWat(operation),
                        null);
            }
            final byte[] binary = ChicoryOracle.wat(wat.append(")").toString());

            for (final SimdOp operation : batch) {
                assertThat(contains(binary, simdNeedle(operation)))
                        .as("encoded bytes of %s", operation.watName())
                        .isTrue();
            }
        }
    }

    /**
     * Appends one identifier-free function whose parameters feed one instruction.
     *
     * @param wat module text under construction
     * @param signature operation stack signature
     * @param instruction canonical instruction name
     * @param alignment optional memory alignment in bytes
     */
    private static void appendFunction(@NotNull final StringBuilder wat,
            @NotNull final FuncType signature,
            @NotNull final String instruction,
            @Nullable final Integer alignment) {
        wat.append("(func");
        if (!signature.params().isEmpty()) {
            wat.append(" (param");
            for (final ValType parameter : signature.params()) {
                wat.append(' ').append(parameter);
            }
            wat.append(')');
        }
        if (!signature.results().isEmpty()) {
            wat.append(" (result");
            for (final ValType result : signature.results()) {
                wat.append(' ').append(result);
            }
            wat.append(')');
        }
        for (int index = 0; index < signature.params().size(); index++) {
            wat.append(" local.get ").append(index);
        }
        wat.append(' ').append(instruction);
        if (alignment != null) {
            wat.append(" align=").append(alignment);
        }
        wat.append(")\n");
    }

    /**
     * Builds the instruction-tail bytes expected for one numeric operation.
     *
     * @param operation operation descriptor
     * @return local reads, opcode and final function end
     */
    private static byte @NotNull [] numericNeedle(@NotNull final NumericOp operation) {
        final ByteArrayOutputStream bytes = localReads(operation.signature().params().size());
        if (operation.prefix() != 0) {
            bytes.write(operation.prefix());
        }
        bytes.write(operation.code());
        bytes.write(0x0B);
        return bytes.toByteArray();
    }

    /**
     * Builds the instruction-tail bytes expected for one scalar memory operation.
     *
     * @param operation operation descriptor
     * @return local reads, opcode, memarg and final function end
     */
    private static byte @NotNull [] memoryNeedle(@NotNull final MemoryOp operation) {
        final int parameters = operation.isLoad() ? 1 : 2;
        final ByteArrayOutputStream bytes = localReads(parameters);
        bytes.write(operation.code());
        bytes.write(operation.naturalAlign());
        bytes.write(0);
        bytes.write(0x0B);
        return bytes.toByteArray();
    }

    /**
     * Returns the complete text-format instruction including representative immediates.
     *
     * @param operation operation descriptor
     * @return instruction text accepted by the independent oracle
     */
    @NotNull
    private static String simdWat(@NotNull final SimdOp operation) {
        return switch (operation.immediate()) {
            case NONE -> operation.watName();
            case LANE -> operation.watName() + " 1";
            case MEMORY -> operation.watName() + " align=" + (1 << operation.naturalAlign());
            case MEMORY_LANE -> operation.watName() + " align=" + (1 << operation.naturalAlign()) + " 1";
            case SHUFFLE -> operation.watName() + " 31 30 29 28 27 26 25 24 23 22 21 20 19 18 17 16";
        };
    }

    /**
     * Builds the instruction-tail bytes expected for one SIMD operation.
     *
     * @param operation operation descriptor
     * @return local reads, prefixed opcode, immediates and final function end
     */
    private static byte @NotNull [] simdNeedle(@NotNull final SimdOp operation) {
        final boolean memory = operation.immediate() == SimdOp.Immediate.MEMORY
                || operation.immediate() == SimdOp.Immediate.MEMORY_LANE;
        final int parameters = operation.signature().params().size() + (memory ? 1 : 0);
        final ByteArrayOutputStream bytes = localReads(parameters);
        bytes.write(0xFD);
        writeU32(bytes, operation.code());
        switch (operation.immediate()) {
            case NONE -> {
            }
            case LANE -> bytes.write(1);
            case MEMORY -> {
                bytes.write(operation.naturalAlign());
                bytes.write(0);
            }
            case MEMORY_LANE -> {
                bytes.write(operation.naturalAlign());
                bytes.write(0);
                bytes.write(1);
            }
            case SHUFFLE -> {
                for (int lane = 31; lane >= 16; lane--) {
                    bytes.write(lane);
                }
            }
        }
        bytes.write(0x0B);
        return bytes.toByteArray();
    }

    /**
     * Appends a minimal unsigned 32-bit LEB value used by SIMD sub-opcodes.
     *
     * @param bytes destination stream
     * @param value non-negative value
     */
    private static void writeU32(@NotNull final ByteArrayOutputStream bytes, final int value) {
        int remaining = value;
        do {
            final int low = remaining & 0x7F;
            remaining >>>= 7;
            bytes.write(remaining == 0 ? low : low | 0x80);
        } while (remaining != 0);
    }

    /**
     * Encodes local reads for parameters zero through {@code count - 1}.
     *
     * @param count parameter count, at most two in these tables
     * @return mutable stream containing the local reads
     */
    @NotNull
    private static ByteArrayOutputStream localReads(final int count) {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        for (int index = 0; index < count; index++) {
            bytes.write(0x20);
            bytes.write(index);
        }
        return bytes;
    }

    /**
     * Tests whether a binary contains one exact contiguous byte sequence.
     *
     * @param binary complete module binary
     * @param needle expected instruction tail
     * @return whether the sequence occurs
     */
    private static boolean contains(@NotNull final byte @NotNull [] binary,
            @NotNull final byte @NotNull [] needle) {
        for (int start = 0; start <= binary.length - needle.length; start++) {
            boolean equal = true;
            for (int index = 0; index < needle.length; index++) {
                if (binary[start + index] != needle[index]) {
                    equal = false;
                    break;
                }
            }
            if (equal) {
                return true;
            }
        }
        return false;
    }
}
